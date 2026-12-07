package com.readrops.app.feeds.newfeed

import android.content.Context
import android.content.SharedPreferences
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import com.readrops.api.localfeed.LocalRSSDataSource
import com.readrops.api.localfeed.FeedUrlChecker
import com.readrops.api.localfeed.FeedUrlCheckResult
import com.readrops.api.localfeed.FeedUrlCheckStatus
import com.readrops.api.services.Credentials
import com.readrops.api.utils.ApiUtils
import com.readrops.api.utils.AuthInterceptor
import com.readrops.api.utils.HtmlParser
import com.readrops.app.R
import com.readrops.app.repositories.BaseRepository
import com.readrops.app.util.accounterror.AccountError
import com.readrops.app.util.components.TextFieldError
import com.readrops.app.util.diagnostics.DiagnosticLog
import com.readrops.app.util.extensions.isConnected
import com.readrops.db.Database
import com.readrops.db.entities.Feed
import com.readrops.db.entities.Folder
import com.readrops.db.entities.account.Account
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.parameter.parametersOf
import com.readrops.app.util.extensions.isValidFeedUrl
import okhttp3.Headers
import okhttp3.OkHttpClient

class NewFeedScreenModel(
    private val database: Database,
    private val dataSource: LocalRSSDataSource,
    private val context: Context,
    url: String?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : StateScreenModel<State>(State(url = url.orEmpty())), KoinComponent {

    private val selectedAccountState = MutableStateFlow(state.value.selectedAccount)

    private lateinit var accountError: AccountError

    init {
        screenModelScope.launch(dispatcher) {
            database.accountDao()
                .selectAllAccounts()
                .map { it.filter { account -> account.config.canCreateFeed } }
                .collect { accounts ->
                    val selectedAccount = accounts.find { it.isCurrentAccount }
                        ?: accounts.firstOrNull()

                    if (selectedAccount != null) {
                        accountError = AccountError.from(selectedAccount, context)
                    }
                    selectedAccountState.update { selectedAccount }

                    mutableState.update { newFeedState ->
                        newFeedState.copy(
                            accounts = accounts,
                            selectedAccount = selectedAccount,
                            hasLoadedAccounts = true
                        )
                    }
                }
        }

        screenModelScope.launch(dispatcher) {
            selectedAccountState.collect { selectedAccount ->
                if (selectedAccount != null) {
                    val folders = if (selectedAccount.config.addNoFolder) {
                        database.folderDao().selectFolders(selectedAccount.id).first() +
                                Folder(name = context.resources.getString(R.string.no_folder))
                    } else {
                        database.folderDao().selectFolders(selectedAccount.id).first()
                    }.sortedWith(
                        compareByDescending<Folder> { it.name?.startsWith("_") }
                            .then(Folder::compareTo)
                    )

                    val newParsingResults = mutableState.value.parsingResults.map {
                        it.copy(folder = folders.firstOrNull())
                    }

                    mutableState.update {
                        it.copy(
                            folders = folders,
                            selectedFolder = folders.firstOrNull(),
                            parsingResults = newParsingResults
                        )
                    }
                }
            }
        }
    }

    fun validate() {
        if (!context.isConnected()) {
            mutableState.update { it.copy(error = context.getString(R.string.no_network)) }
            return
        }

        if (state.value.selectedAccount == null) {
            mutableState.update { it.copy(error = context.getString(R.string.no_account_can_add_feeds)) }
            return
        }

        val url = mutableState.value.actualUrl

        if (state.value.selectedFeedCount > 0) {
            mutableState.update {
                it.copy(
                    error = null,
                    isLoading = true,
                    parsingResults = state.value.parsingResults.map { parsingResult ->
                        parsingResult.copy(error = null)
                    }
                )
            }

            screenModelScope.launch(dispatcher) {
                val directoryFeeds = FeedDirectory.items
                    .filter { it.url in state.value.selectedDirectoryFeedUrls }
                    .map {
                        Feed(
                            url = it.url,
                            folderId = state.value.folderId,
                            remoteFolderId = state.value.selectedFolder?.remoteId
                        )
                    }
                insertFeeds(directoryFeeds + state.value.parsingResults
                    .filter { it.isSelected }
                    .map {
                        Feed(
                            url = it.url,
                            folderId = it.folderId,
                            remoteFolderId = it.folder?.remoteId
                        )
                    })
            }
        } else {
            when {
                url.isEmpty() -> {
                    mutableState.update {
                        it.copy(urlError = TextFieldError.EmptyField)
                    }
                    return
                }

                !url.isValidFeedUrl() -> {
                    mutableState.update {
                        it.copy(urlError = TextFieldError.BadUrl)
                    }
                    return
                }

                else -> loadFeeds()
            }
        }
    }

    fun diagnoseUrl() {
        val url = mutableState.value.actualUrl
        if (url.isBlank() || !url.isValidFeedUrl()) {
            mutableState.update { it.copy(urlError = if (url.isBlank()) TextFieldError.EmptyField else TextFieldError.BadUrl) }
            return
        }

        screenModelScope.launch(dispatcher) {
            mutableState.update { it.copy(isDiagnosing = true, feedUrlCheck = null) }
            // Avoid reporting an offline DNS lookup as a bad server address. The request has
            // not reached the server, so explain that directly and leave server checks pending.
            val result = if (context.isConnected()) {
                FeedUrlChecker(get<OkHttpClient>()).check(url.withScheme(), authHeaders())
            } else {
                FeedUrlCheckResult(
                    status = FeedUrlCheckStatus.NO_NETWORK,
                    host = url.withScheme().substringAfter("://").substringBefore('/'),
                    isHttps = url.withScheme().startsWith("https://", ignoreCase = true),
                    detail = "No connected network",
                )
            }
            get<DiagnosticLog>().info(
                "Feed check",
                "Feed URL check: ${result.status}; HTTP ${result.httpCode ?: "none"}; " +
                        "content-type=${result.contentType.ifBlank { "unknown" }}; " +
                        "DNS addresses=${result.resolvedAddresses.size}; discovered feeds=${result.discoveredFeeds.size}; " +
                        "nearby feeds=${result.nearbyFeeds.size}; TLS=${result.tlsProblem ?: "none"}; " +
                        "plain HTTP=${result.plainHttpAvailable}; allow=${result.allowedMethods ?: "none"}; " +
                        "auth scheme=${result.authScheme ?: "none"}; credentials sent=${result.credentialsSent}; " +
                        "${result.durationMs} ms"
            )
            mutableState.update { it.copy(isDiagnosing = false, feedUrlCheck = result) }
        }
    }

    /** Offered only after the check found a plain HTTP server on the port the user typed. */
    fun switchToPlainHttp() {
        val url = mutableState.value.actualUrl.withScheme().replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "http://")
        mutableState.update { it.copy(url = url, urlError = null, feedUrlCheck = null) }
        diagnoseUrl()
    }

    // the field invites pasting a bare website address, so give it a scheme
    // before parsing: OkHttp rejects a schemeless url
    private fun String.withScheme(): String =
        if (startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)) this else "https://$this"

    /**
     * Some feeds sit behind HTTP authentication. The credentials typed on this screen are used
     * for the discovery request itself, otherwise such a feed could never be added, and are
     * stored once the feed exists.
     */
    private fun authHeaders(): Headers? {
        val login = state.value.login
        val password = state.value.password

        return if (login.isNotEmpty() && password.isNotEmpty()) {
            Headers.Builder()
                .add("Authorization", okhttp3.Credentials.basic(login, password))
                .build()
        } else {
            null
        }
    }

    fun updateLogin(value: String) = mutableState.update { it.copy(login = value) }

    fun setPasswordVisibility(isVisible: Boolean) {
        mutableState.update { it.copy(isPasswordVisible = isVisible) }
    }

    fun updatePassword(value: String) = mutableState.update { it.copy(password = value) }

    private fun loadFeeds() {
        screenModelScope.launch(dispatcher) {
            mutableState.update { it.copy(error = null, isLoading = true) }
            val url = state.value.actualUrl.withScheme()

            try {
                val headers = authHeaders()

                if (dataSource.isUrlRSSResource(url, headers)) {
                    insertFeeds(
                        listOf(
                            Feed(
                                url = url,
                                folderId = state.value.folderId,
                                remoteFolderId = state.value.selectedFolder?.remoteId
                            )
                        )
                    )
                } else {
                    val rssUrls = HtmlParser.getFeedLink(url, get(), headers)

                    when {
                        rssUrls.isEmpty() -> {
                            mutableState.update {
                                it.copy(urlError = TextFieldError.NoRSSFeed, isLoading = false)
                            }
                            diagnoseUrl()
                        }

                        rssUrls.size == 1 -> insertFeeds(
                            listOf(
                                Feed(
                                    url = rssUrls.first().url,
                                    folderId = state.value.folderId,
                                    remoteFolderId = state.value.selectedFolder?.remoteId
                                )
                            )
                        )

                        else -> {
                            val parsingResults = rssUrls.map {
                                ParsingResultState(
                                    url = it.url,
                                    label = it.label,
                                    isSelected = true,
                                    folder = state.value.selectedFolder,
                                    isExpanded = false
                                )
                            }

                            mutableState.update {
                                it.copy(
                                    parsingResults = parsingResults,
                                    isLoading = false
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                get<DiagnosticLog>().warning("Feed", "Adding a feed failed", e)

                mutableState.update {
                    it.copy(
                        error = accountError.newFeedMessage(e),
                        isLoading = false
                    )
                }
                // the generic error rarely says what to do; the check explains it step by step
                diagnoseUrl()
            }
        }
    }

    private suspend fun insertFeeds(feeds: List<Feed>) {
        val selectedAccount = mutableState.value.selectedAccount

        if (selectedAccount != null && !selectedAccount.isLocal) {
            get<SharedPreferences>().apply {
                selectedAccount.login = getString(selectedAccount.loginKey, null)
                selectedAccount.password = getString(selectedAccount.passwordKey, null)
            }

            get<AuthInterceptor>().apply {
                credentials = Credentials.toCredentials(selectedAccount)
            }
        }

        val repository = get<BaseRepository> { parametersOf(selectedAccount) }

        val errors = repository.insertNewFeeds(
            newFeeds = feeds,
            onUpdate = {}
        )

        if (errors.isEmpty()) {
            storeFeedCredentials(feeds, selectedAccount)
            mutableState.update { it.copy(popScreen = true) }
        } else {
            if (state.value.selectedResultsCount > 0) {
                val newParsingResults = state.value.parsingResults.map { parsingResult ->
                    val feed = errors.keys.find { feed -> feed.url == parsingResult.url }

                    if (feed != null) {
                        val error = errors[feed]
                        parsingResult.copy(error = accountError.newFeedMessage(error!!))
                    } else {
                        parsingResult
                    }
                }

                mutableState.update {
                    it.copy(
                        parsingResults = newParsingResults,
                        isLoading = false
                    )
                }
            } else {
                mutableState.update {
                    it.copy(
                        error = accountError.newFeedMessage(errors.values.first()),
                        isLoading = false
                    )
                }
            }
        }
    }

    fun updateUrl(url: String) = mutableState.update { it.copy(url = url, urlError = null, feedUrlCheck = null) }

    fun useDiscoveredFeed(url: String) {
        mutableState.update { it.copy(url = url, urlError = null, feedUrlCheck = null, isManualEntryExpanded = true) }
        // confirms the suggestion right away, so the next step is simply to add it
        diagnoseUrl()
    }

    fun updateDirectorySearch(query: String) = mutableState.update { it.copy(directorySearch = query) }

    fun updateDirectoryCategory(category: String) = mutableState.update { it.copy(directoryCategory = category) }

    fun toggleDirectoryFeed(url: String) = mutableState.update {
        val updated = it.selectedDirectoryFeedUrls.toMutableSet()
        if (!updated.add(url)) updated.remove(url)
        it.copy(selectedDirectoryFeedUrls = updated)
    }

    fun toggleManualEntry() = mutableState.update { it.copy(isManualEntryExpanded = !it.isManualEntryExpanded) }

    fun updateAccountDropDownExpandStatus(isExpanded: Boolean) =
        mutableState.update { it.copy(isAccountDropdownExpanded = isExpanded) }

    fun updateSelectedAccount(account: Account) {
        mutableState.update {
            it.copy(
                selectedAccount = account,
                isAccountDropdownExpanded = false
            )
        }

        selectedAccountState.update { account }
    }

    fun updateFolderDropdownExpandStatus(isExpanded: Boolean) =
        mutableState.update { it.copy(isFoldersDropdownExpanded = isExpanded) }

    fun updateSelectedFolder(folder: Folder) {
        val newParsingResults = mutableState.value.parsingResults.map {
            it.copy(folder = folder)
        }

        mutableState.update {
            it.copy(
                selectedFolder = folder,
                isFoldersDropdownExpanded = false,
                parsingResults = newParsingResults
            )
        }
    }

    fun updateParsingResultCheckedState(parsingResult: ParsingResultState) {
        val newList = mutableState.value.parsingResults.map {
            if (it == parsingResult) {
                parsingResult.copy(isSelected = !parsingResult.isSelected)
            } else {
                it
            }
        }

        mutableState.update { it.copy(parsingResults = newList) }
    }

    fun updateParsingResultExpandedState(parsingResult: ParsingResultState, isExpanded: Boolean) {
        val newList = mutableState.value.parsingResults.map {
            if (it == parsingResult) {
                parsingResult.copy(isExpanded = isExpanded)
            } else {
                it
            }
        }

        mutableState.update { it.copy(parsingResults = newList) }
    }

    fun updateParsingResultFolder(parsingResult: ParsingResultState, folder: Folder) {
        val newList = mutableState.value.parsingResults.map {
            if (it == parsingResult) {
                parsingResult.copy(folder = folder, isExpanded = false)
            } else {
                it
            }
        }

        mutableState.update { it.copy(parsingResults = newList) }
    }

    /**
     * The feed id only exists once the repository has inserted it, so the freshly created rows
     * are looked up by url. Credentials go to the encrypted preferences, never to the database,
     * so they stay out of backups and out of an OPML export.
     */
    private suspend fun storeFeedCredentials(feeds: List<Feed>, account: Account?) {
        val login = state.value.login
        val password = state.value.password

        if (login.isEmpty() || password.isEmpty() || account == null) return

        val preferences = get<SharedPreferences>()

        feeds.forEach { feed ->
            val inserted = feed.url?.let { database.feedDao().selectFeedByUrl(it, account.id) }
                ?: return@forEach

            preferences.edit()
                .putString(inserted.loginKey, login)
                .putString(inserted.passwordKey, password)
                .apply()
        }
    }
}

data class State(
    private val url: String = "",
    val isPasswordVisible: Boolean = false,
    val hasLoadedAccounts: Boolean = false,
    val selectedAccount: Account? = null,
    val selectedFolder: Folder? = null,
    val accounts: List<Account> = listOf(),
    val folders: List<Folder> = listOf(),
    val isAccountDropdownExpanded: Boolean = false,
    val isFoldersDropdownExpanded: Boolean = false,
    val urlError: TextFieldError? = null,
    val error: String? = null,
    val isLoading: Boolean = false,
    val isDiagnosing: Boolean = false,
    val feedUrlCheck: FeedUrlCheckResult? = null,
    val popScreen: Boolean = false,
    val login: String = "",
    val password: String = "",
    val parsingResults: List<ParsingResultState> = listOf(),
    val directorySearch: String = "",
    val directoryCategory: String = "All",
    val selectedDirectoryFeedUrls: Set<String> = emptySet(),
    val isManualEntryExpanded: Boolean = url.isNotBlank()
) {
    val isURLError: Boolean get() = urlError != null

    val selectedResultsCount: Int get() = parsingResults.count { it.isSelected }

    val selectedFeedCount: Int get() = selectedResultsCount + selectedDirectoryFeedUrls.size

    val visibleDirectoryFeeds: List<FeedDirectoryItem>
        get() = FeedDirectory.items.filter { feed ->
            (directoryCategory == "All" || feed.category == directoryCategory) &&
                    (directorySearch.isBlank() || listOf(feed.title, feed.publisher, feed.category, feed.description)
                        .any { it.contains(directorySearch, ignoreCase = true) })
        }

    val folderId: Int? get() = selectedFolder?.id.takeUnless { it == 0 }

    /**
     * Handles known special cases where RSS source can not be deduced via standard methods but
     * methods to deduce it is known. Currently used to deduce RSS feeds from Youtube playlists
     */
    val actualUrl: String get() = ApiUtils.handleRssSpecialCases(url)
}

data class ParsingResultState(
    val url: String,
    val label: String?,
    val isSelected: Boolean,
    val folder: Folder?,
    val isExpanded: Boolean,
    val error: String? = null
) {
    val folderId: Int? get() = folder?.id.takeUnless { it == 0 }
}
