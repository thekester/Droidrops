package com.readrops.app.item

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.core.content.FileProvider
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.cachedIn
import androidx.paging.map
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.readrops.app.R
import com.readrops.app.item.fullcontent.FullArticleFetcher
import com.readrops.app.repositories.BaseRepository
import com.readrops.app.util.PAGING_PAGE_SIZE
import com.readrops.app.util.PAGING_PREFETCH_DISTANCE
import com.readrops.app.util.Preferences
import com.readrops.app.util.Utils
import com.readrops.app.util.diagnostics.DiagnosticLog
import com.readrops.db.Database
import com.readrops.db.entities.Item
import com.readrops.db.entities.account.Account
import com.readrops.db.entities.account.AccountType
import com.readrops.db.filters.MainFilter
import com.readrops.db.filters.QueryFilters
import com.readrops.db.pojo.ItemWithFeed
import com.readrops.db.queries.ItemSelectionQueryBuilder
import com.readrops.db.queries.ItemsQueryBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.parameter.parametersOf
import java.io.File
import java.net.URI

class ItemScreenModel(
    private val itemId: Int,
    private val itemIndex: Int,
    private val queryFilters: QueryFilters,
    private val database: Database,
    private val preferences: Preferences,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val fullArticleFetcher: FullArticleFetcher = FullArticleFetcher()
) : StateScreenModel<ItemState>(ItemState()), KoinComponent {

    //TODO Is <lateinit var> really the best solution?
    private lateinit var account: Account
    private lateinit var repository: BaseRepository
    private lateinit var pagingSource: PagingSource<Int, ItemWithFeed>

    private val useCustomShareIntentTpl = preferences.useCustomShareIntentTpl.flow.stateIn(
        screenModelScope, SharingStarted.Eagerly, false
    )
    private val customShareIntentTpl = preferences.customShareIntentTpl.flow.stateIn(
        screenModelScope, SharingStarted.Eagerly, ""
    )

    private val useStateChanges = itemIndex > -1 && (queryFilters.mainFilter != MainFilter.ALL
            || !queryFilters.showReadItems)

    private val activeItemFlow = MutableStateFlow<Flow<PagingData<ItemWithFeed>>>(
        flowOf(
            PagingData.empty(
                sourceLoadStates = LoadStates(
                    refresh = LoadState.Loading,
                    prepend = LoadState.Loading,
                    append = LoadState.Loading
                )
            )
        )
    )

    // Keep one stable Flow for Compose to collect while switching from the initial placeholder
    // to the account-backed pager once the current account has been loaded.
    @OptIn(ExperimentalCoroutinesApi::class)
    val itemState: Flow<PagingData<ItemWithFeed>> = activeItemFlow.flatMapLatest { it }

    init {
        screenModelScope.launch(dispatcher) {
            database.accountDao().selectCurrentAccount()
                .collect { account ->
                    this@ItemScreenModel.account = account!!

                    // With Fever, we notify directly the server about state changes
                    // so we need account credentials
                    if (account.type == AccountType.FEVER) {
                        get<SharedPreferences>().apply {
                            account.login = getString(account.loginKey, null)
                            account.password = getString(account.passwordKey, null)
                        }
                    }

                    repository = get { parametersOf(account) }

                    if (itemIndex > -1) {
                        val currentItemIndex = findCurrentItemIndex(account.config.useSeparateState)
                        mutableState.update { it.copy(initialPage = currentItemIndex) }
                        activeItemFlow.value = buildPager(currentItemIndex)
                    } else {
                        val query = ItemSelectionQueryBuilder.buildQuery(
                            itemId = itemId,
                            separateState = account.config.useSeparateState
                        )

                        activeItemFlow.value = database.itemDao().selectItemById(query)
                            .map { itemWithFeed -> PagingData.from(listOf(itemWithFeed)) }
                    }
                }
        }

        screenModelScope.launch(dispatcher) {
            preferences.fullContentFeeds.flow.collect { ids ->
                mutableState.update {
                    it.copy(fullContentFeedIds = ids.mapNotNull(String::toIntOrNull).toSet())
                }
            }
        }

        screenModelScope.launch(dispatcher) {
            combine(
                listOf<Flow<Any>>(
                    preferences.openLinksWith.flow,
                    preferences.theme.flow,
                    preferences.openVideosInYoutube.flow,
                    preferences.swipeBetweenArticles.flow,
                    preferences.articleFontSize.flow,
                    preferences.monochromeArticleReader.flow,
                    preferences.useFeedColorsInArticleReader.flow
                )
            ) { values ->
                ItemDisplayPreferences(
                    openLinksWith = values[0] as String,
                    theme = values[1] as String,
                    openVideosInYoutube = values[2] as Boolean,
                    swipeBetweenArticles = values[3] as Boolean,
                    articleFontSize = values[4] as String,
                    monochromeArticleReader = values[5] as Boolean,
                    useFeedColorsInArticleReader = values[6] as Boolean
                )
            }.collect { displayPreferences ->
                mutableState.update {
                    it.copy(
                        openInExternalBrowser = when (displayPreferences.openLinksWith) {
                            "external_navigator" -> true
                            else -> false
                        },
                        theme = displayPreferences.theme,
                        openVideosInYoutube = displayPreferences.openVideosInYoutube,
                        swipeBetweenArticles = displayPreferences.swipeBetweenArticles,
                        articleFontSize = displayPreferences.articleFontSize,
                        monochromeArticleReader = displayPreferences.monochromeArticleReader,
                        useFeedColorsInArticleReader = displayPreferences.useFeedColorsInArticleReader
                    )
                }
            }
        }
    }

    private fun createPagingSource(): PagingSource<Int, ItemWithFeed> {
        val query = ItemsQueryBuilder.buildItemsQuery(
            queryFilters = queryFilters,
            separateState = account.config.useSeparateState
        )

        return database.itemDao().selectAll(query).apply {
            pagingSource = this
        }
    }

    private data class ItemDisplayPreferences(
        val openLinksWith: String,
        val theme: String,
        val openVideosInYoutube: Boolean,
        val swipeBetweenArticles: Boolean,
        val articleFontSize: String,
        val monochromeArticleReader: Boolean,
        val useFeedColorsInArticleReader: Boolean
    )

    private suspend fun findCurrentItemIndex(separateState: Boolean): Int {
        // The selected item can move when a sync inserts newer articles while the app is in the
        // background. Include it in the unread session filter, then resolve its current position
        // from IDs only so large article bodies are never read just to find the pager anchor.
        val anchoredFilters = queryFilters.copy(
            recentlyReadItemIds = (queryFilters.recentlyReadItemIds + itemId).distinct()
        )
        val ids = database.itemDao().selectItemIds(
            ItemsQueryBuilder.buildItemIdsQuery(anchoredFilters, separateState)
        )
        return ids.indexOf(itemId).takeIf { it >= 0 } ?: itemIndex
    }

    private fun buildPager(initialIndex: Int): Flow<PagingData<ItemWithFeed>> {
        val anchor = itemPagerAnchor(initialIndex)

        return Pager(
            config = PagingConfig(
                initialLoadSize = PAGING_PAGE_SIZE,
                pageSize = PAGING_PAGE_SIZE,
                prefetchDistance = PAGING_PREFETCH_DISTANCE
            ),
            initialKey = anchor.initialKey,
            pagingSourceFactory = { createPagingSource() }
        )
            .flow
            .map {
                it.map { itemWithFeed ->
                    itemWithFeed.item.tags = database.tagDao().selectAllByItem(itemWithFeed.item.id)

                    val stateChange = state.value.stateChanges
                        .firstOrNull { stateChange -> stateChange.itemId == itemWithFeed.item.id }

                    if (stateChange != null) {
                        itemWithFeed.copy(
                            isRead = if (stateChange.readChange) {
                                !itemWithFeed.isRead
                            } else {
                                itemWithFeed.isRead
                            },
                            isStarred = if (stateChange.starChange) {
                                !itemWithFeed.isStarred
                            } else {
                                itemWithFeed.isStarred
                            },
                        )
                    } else {
                        itemWithFeed
                    }
                }
            }
            .cachedIn(screenModelScope)
    }

    // TODO this must be tested one way or another
    private fun updateStateChange(item: Item, readChange: Boolean) {
        val stateChange = state.value.stateChanges.firstOrNull { it.itemId == item.id }

        if (stateChange != null) {
            val newStateChange = if (readChange) {
                stateChange.copy(readChange = !stateChange.readChange)
            } else {
                stateChange.copy(starChange = !stateChange.starChange)
            }

            if (!newStateChange.readChange && !newStateChange.starChange) {
                mutableState.update {
                    it.copy(stateChanges = it.stateChanges.filterNot { stateChange -> stateChange.itemId == item.id })
                }
            } else {
                mutableState.update {
                    it.copy(stateChanges = it.stateChanges.map { mapStateChange ->
                        if (mapStateChange.itemId == item.id) {
                            newStateChange
                        } else {
                            mapStateChange
                        }
                    })
                }
            }
        } else {
            mutableState.update {
                it.copy(
                    stateChanges = it.stateChanges + if (readChange) {
                        StateChange(
                            item = item,
                            readChange = true
                        )
                    } else {
                        StateChange(
                            item = item,
                            starChange = true
                        )
                    }
                )
            }
        }
    }

    fun setItemRead(itemWithFeed: ItemWithFeed) {
        val item = itemWithFeed.item

        if (!itemWithFeed.isRead && !state.value.stateChanges.any { it.item.id == item.id }) {
            setItemReadState(item)
        }
    }

    fun setItemReadState(item: Item) {
        if (useStateChanges) {
            updateStateChange(item, readChange = true)
            pagingSource.invalidate()
        } else {
            screenModelScope.launch(dispatcher) {
                repository.setItemReadState(item.apply { isRead = !isRead })
            }
        }
    }

    fun setItemStarState(item: Item) {
        if (useStateChanges) {
            updateStateChange(item, readChange = false)
            pagingSource.invalidate()
        } else {
            screenModelScope.launch(dispatcher) {
                repository.setItemStarState(item.apply { isStarred = !isStarred })
            }
        }
    }

    /**
     * Shows the full web article instead of the feed entry, or back. The extracted page is
     * kept for this reader session only: the stored entry is never overwritten, so a poor
     * extraction can always be dismissed and the next sync is unaffected.
     */
    fun toggleFullContent(item: Item, context: Context) {
        val current = state.value.fullContents[item.id]

        when (current) {
            is FullContentState.Loading -> return
            is FullContentState.Loaded -> {
                updateFullContent(item.id, current.copy(isShown = !current.isShown))
                return
            }

            null -> Unit
        }

        loadFullContent(item, context, reportErrors = true)
    }

    /**
     * Called for articles of feeds set to always show the full article. A failure is silent:
     * the feed content simply stays, and the reader bar still allows a manual retry.
     */
    fun loadFullContentAutomatically(item: Item, context: Context) {
        if (state.value.fullContents[item.id] == null) {
            loadFullContent(item, context, reportErrors = false)
        }
    }

    private fun loadFullContent(item: Item, context: Context, reportErrors: Boolean) {
        val link = item.link ?: return
        updateFullContent(item.id, FullContentState.Loading)
        if (reportErrors) mutableState.update { it.copy(error = null) }

        screenModelScope.launch(dispatcher) {
            val error = when (val result = fullArticleFetcher.fetch(link)) {
                is FullArticleFetcher.Result.Success -> {
                    updateFullContent(item.id, FullContentState.Loaded(result.html, isShown = true))
                    null
                }

                FullArticleFetcher.Result.NoContentFound -> R.string.full_article_not_found
                FullArticleFetcher.Result.Failed -> R.string.full_article_failed
            }

            if (error != null) {
                updateFullContent(item.id, null)
                if (reportErrors) mutableState.update { it.copy(error = context.getString(error)) }
            }
        }
    }

    private fun updateFullContent(itemId: Int, fullContent: FullContentState?) = mutableState.update {
        it.copy(
            fullContents = if (fullContent == null) {
                it.fullContents - itemId
            } else {
                it.fullContents + (itemId to fullContent)
            }
        )
    }

    fun openImageDialog(url: String) = mutableState.update { it.copy(imageDialogUrl = url) }

    fun closeImageDialog() = mutableState.update { it.copy(imageDialogUrl = null) }

    fun downloadImage(url: String, context: Context) {
        screenModelScope.launch(dispatcher) {
            try {
                val bitmap = getImage(url, context)
                    ?: throw IllegalStateException("Image could not be decoded")
                ImageDownloadStorage.save(bitmap, url, context)
                mutableState.update { it.copy(fileDownloadedEvent = true, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                get<DiagnosticLog>().warning("Image", "Image download failed", e)
                mutableState.update {
                    it.copy(error = context.getString(R.string.error_image_download))
                }
            }
        }
    }

    fun consumeFileDownloadedEvent() = mutableState.update { it.copy(fileDownloadedEvent = false) }

    fun reportImageDownloadError(context: Context) {
        mutableState.update { it.copy(error = context.getString(R.string.error_image_download)) }
    }

    fun shareImage(url: String, context: Context) {
        screenModelScope.launch(dispatcher) {
            val bitmap = getImage(url, context)
            if (bitmap == null) {
                mutableState.update { it.copy(error = context.getString(R.string.error_image_download)) }
                return@launch
            }

            val uri = saveImageInCache(bitmap, url, context)

            Intent().apply {
                action = Intent.ACTION_SEND

                clipData = ClipData.newRawUri(null, uri)
                putExtra(Intent.EXTRA_STREAM, uri)

                type = "image/*"
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            }.also {
                context.startActivity(Intent.createChooser(it, null))
            }
        }
    }

    private suspend fun getImage(url: String, context: Context): Bitmap? {
        val downloader = context.imageLoader

        val image = downloader.execute(
            ImageRequest.Builder(context)
                .data(url)
                .allowHardware(false)
                .build()
        ).image

        return image?.toBitmap()
    }

    private fun saveImageInCache(bitmap: Bitmap, url: String, context: Context): Uri {
        val imagesFolder = File(context.cacheDir.absolutePath, "images")
        if (!imagesFolder.exists()) imagesFolder.mkdirs()

        val name = URI.create(url).path.substringAfterLast('/')
        val image = File(imagesFolder, name).apply {
            outputStream().apply {
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, this)
                flush()
                close()
            }
        }

        return FileProvider.getUriForFile(context, context.packageName, image)
    }

    fun shareItem(itemWithFeed: ItemWithFeed, context: Context) = Utils.shareItem(
        itemWithFeed, context, useCustomShareIntentTpl.value, customShareIntentTpl.value
    )

    @OptIn(DelicateCoroutinesApi::class)
    override fun onDispose() {
        // Use GlobalScope instead of NonCancellable
        // It seems that NonCancellable is not is sufficiently non cancellable
        // I ran multiple times into very frustrating situations where items were not set read
        // The risk of leak here is mitigated by the fact that only one shot operations are performed
        // If the coroutine is cancelled for whatever reason, only items state will be lost, which is not a big deal
        // and should happen very rarely
        GlobalScope.launch(dispatcher) {
            // a read change records a toggle, not a direction: an item that was already read
            // has been switched to unread and must not be pushed through setItemsRead
            val (becameRead, becameUnread) = state.value.stateChanges
                .filter { it.readChange }
                .map { it.item }
                .partition { !it.isRead }

            if (becameRead.isNotEmpty()) {
                repository.setItemsRead(becameRead)
            }

            becameUnread.forEach { repository.setItemReadState(it.apply { isRead = false }) }

            state.value.stateChanges
                .filter { it.starChange }
                .forEach {
                    repository.setItemStarState(it.item.apply {
                        isStarred = !isStarred
                    })
                }

        }
    }
}

@Stable
data class ItemState(
    val imageDialogUrl: String? = null,
    val fileDownloadedEvent: Boolean = false,
    val openInExternalBrowser: Boolean = false,
    val theme: String? = "",
    val openVideosInYoutube: Boolean = false,
    val articleFontSize: String = "normal",
    val monochromeArticleReader: Boolean = false,
    val useFeedColorsInArticleReader: Boolean = true,
    val swipeBetweenArticles: Boolean = true,
    val error: String? = null,
    val initialPage: Int = 0,
    val stateChanges: List<StateChange> = listOf(),
    val fullContents: Map<Int, FullContentState> = mapOf(),
    val fullContentFeedIds: Set<Int> = emptySet()
)

@Stable
sealed interface FullContentState {
    data object Loading : FullContentState
    data class Loaded(val html: String, val isShown: Boolean) : FullContentState
}

/** The HTML that replaces the feed entry in the reader, when the full article is shown. */
val FullContentState?.shownHtml: String?
    get() = (this as? FullContentState.Loaded)?.takeIf { it.isShown }?.html

@Stable
data class StateChange(
    val item: Item,
    val starChange: Boolean = false,
    val readChange: Boolean = false
) {

    val itemId: Int
        get() = item.id
}
