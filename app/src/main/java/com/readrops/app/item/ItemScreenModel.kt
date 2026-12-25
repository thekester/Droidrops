package com.readrops.app.item

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.core.content.FileProvider
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.readrops.app.R
import com.readrops.app.item.fullcontent.FullArticleFetcher
import com.readrops.app.repositories.BaseRepository
import com.readrops.app.util.Preferences
import com.readrops.app.util.Utils
import com.readrops.app.util.diagnostics.DiagnosticLog
import com.readrops.db.Database
import com.readrops.db.entities.Item
import com.readrops.db.entities.account.Account
import com.readrops.db.entities.account.AccountType
import com.readrops.db.filters.QueryFilters
import com.readrops.db.pojo.ItemWithFeed
import com.readrops.db.queries.ItemSelectionQueryBuilder
import com.readrops.db.queries.ItemsQueryBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    private lateinit var account: Account
    private lateinit var repository: BaseRepository
    private val visitedItems = mutableSetOf<Int>()

    private val useCustomShareIntentTpl = preferences.useCustomShareIntentTpl.flow.stateIn(
        screenModelScope, SharingStarted.Eagerly, false
    )
    private val customShareIntentTpl = preferences.customShareIntentTpl.flow.stateIn(
        screenModelScope, SharingStarted.Eagerly, ""
    )

    init {
        screenModelScope.launch(dispatcher) {
            try {
                account = requireNotNull(database.accountDao().selectCurrentAccount().first())
                if (account.type == AccountType.FEVER) {
                    get<SharedPreferences>().apply {
                        account.login = getString(account.loginKey, null)
                        account.password = getString(account.passwordKey, null)
                    }
                }
                repository = get { parametersOf(account) }

                // Pin the order for this reader session. Marking an article read can remove
                // it from an unread query, but must never remove the page being displayed.
                val ids = if (itemIndex < 0) emptyList() else {
                    val filters = queryFilters.copy(
                        recentlyReadItemIds = (queryFilters.recentlyReadItemIds + itemId).distinct()
                    )
                    database.itemDao().selectItemIds(
                        ItemsQueryBuilder.buildItemIdsQuery(filters, account.config.useSeparateState)
                    )
                }
                val pages = readerPages(ids, itemId)
                mutableState.update { it.copy(pages = pages) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                get<DiagnosticLog>().warning("Reader", "Could not open article list", e)
                mutableState.update { it.copy(openFailed = true) }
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
                        displayReady = true,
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

    private data class ItemDisplayPreferences(
        val openLinksWith: String,
        val theme: String,
        val openVideosInYoutube: Boolean,
        val swipeBetweenArticles: Boolean,
        val articleFontSize: String,
        val monochromeArticleReader: Boolean,
        val useFeedColorsInArticleReader: Boolean
    )

    // Only composed pages observe their article. A read/star change updates the toolbar
    // without replacing the pager or clearing a previously loaded WebView.
    fun article(id: Int): Flow<ReaderArticle> {
        val query = ItemSelectionQueryBuilder.buildQuery(id, account.config.useSeparateState)
        return database.itemDao().selectItemById(query)
            .distinctUntilChanged()
            .map { row ->
                if (row == null) ReaderArticle.Unavailable else {
                    row.item.tags = database.tagDao().selectAllByItem(id)
                    ReaderArticle.Loaded(row)
                }
            }
            .catch { error ->
                get<DiagnosticLog>().warning("Reader", "Could not load article", error)
                emit(ReaderArticle.Unavailable)
            }
    }

    fun onArticleSettled(row: ItemWithFeed) {
        // Respect a manual mark-unread even when the page is composed again.
        if (visitedItems.add(row.item.id) && !row.isRead) setItemReadState(row.item, true)
    }

    fun setItemReadState(item: Item, read: Boolean) = saveState {
        repository.setItemReadState(item.copy(isRead = read))
    }

    fun setItemStarState(item: Item, starred: Boolean) = saveState {
        repository.setItemStarState(item.copy(isStarred = starred))
    }

    private fun saveState(write: suspend () -> Unit) {
        screenModelScope.launch {
            // Finish this single write even if Back immediately disposes the reader.
            withContext(dispatcher + NonCancellable) {
                try {
                    write()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    get<DiagnosticLog>().warning("Reader", "Could not save article state", e)
                    mutableState.update { it.copy(saveFailed = true) }
                }
            }
        }
    }

    fun consumeSaveError() = mutableState.update { it.copy(saveFailed = false) }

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

}

sealed interface ReaderArticle {
    data object Loading : ReaderArticle
    data object Unavailable : ReaderArticle
    data class Loaded(val row: ItemWithFeed) : ReaderArticle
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
    val displayReady: Boolean = false,
    val pages: ReaderPages? = null,
    val openFailed: Boolean = false,
    val saveFailed: Boolean = false,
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
