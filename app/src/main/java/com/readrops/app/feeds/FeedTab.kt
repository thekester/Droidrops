package com.readrops.app.feeds

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.koin.koinScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.Tab
import cafe.adriel.voyager.navigator.tab.TabOptions
import com.readrops.app.MainActivity
import com.readrops.app.R
import com.readrops.app.feeds.components.FeedItem
import com.readrops.app.feeds.components.FolderExpandableItem
import com.readrops.app.feeds.dialogs.FeedDialogs
import com.readrops.app.feeds.newfeed.NewFeedScreen
import com.readrops.app.util.components.CenteredProgressIndicator
import com.readrops.app.util.components.DropMascot
import com.readrops.app.util.components.ErrorMessage
import com.readrops.app.util.theme.spacing
import com.readrops.db.entities.Feed
import com.readrops.db.entities.Folder
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.readrops.app.util.extensions.isValidFeedUrl
import com.readrops.app.util.extensions.MouseWheelRefreshDetector
import com.readrops.app.util.extensions.mouseWheelPullToRefresh

object FeedTab : Tab {

    private val addFeedDialogChannel = Channel<String>()

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 2u,
            title = stringResource(R.string.feeds)
        )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val haptic = LocalHapticFeedback.current
        val uriHandler = LocalUriHandler.current
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current

        val screenModel = koinScreenModel<FeedScreenModel>()
        val state by screenModel.feedsState.collectAsStateWithLifecycle()
        val compactFeedList = state.feedListDensity == "compact"

        val snackbarHostState = remember { SnackbarHostState() }
        val feedListState = rememberLazyListState()
        val mouseWheelRefreshDetector = remember { MouseWheelRefreshDetector() }
        val topAppBarScrollBehavior =
            TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

        // remove splash screen when opening the app from <new feed> intent
        LaunchedEffect(Unit) {
            (context as MainActivity).ready = true
        }

        LaunchedEffect(state.error) {
            if (state.error != null) {
                snackbarHostState.showSnackbar((state.error!!))
                screenModel.resetException()
            }
        }

        LaunchedEffect(Unit) {
            addFeedDialogChannel.receiveAsFlow()
                .collect { url ->
                    if (url.isBlank() || url.isValidFeedUrl()) {
                        navigator.push(NewFeedScreen(url.takeIf { it.isNotBlank() }))
                    }
                }
        }

        FeedDialogs(
            state = state,
            screenModel = screenModel
        )

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(text = stringResource(R.string.feeds)) },
                    actions = {
                        IconButton(
                            onClick = { screenModel.setFolderExpandState(state.areFoldersExpanded.not()) }
                        ) {
                            Icon(
                                painter = painterResource(
                                    id = if (state.areFoldersExpanded)
                                        R.drawable.ic_unfold_less
                                    else
                                        R.drawable.ic_unfold_more
                                ),
                                contentDescription = stringResource(
                                    if (state.areFoldersExpanded) R.string.collapse_all_folders
                                    else R.string.expand_all_folders
                                )
                            )
                        }
                    },
                    scrollBehavior = topAppBarScrollBehavior
                )
            },
            floatingActionButton = {
                Column {
                    if (state.config?.canCreateFolder == true) {
                        SmallFloatingActionButton(
                            modifier = Modifier
                                .padding(
                                    start = MaterialTheme.spacing.veryShortSpacing,
                                    bottom = MaterialTheme.spacing.shortSpacing
                                ),
                            onClick = { screenModel.openDialog(DialogState.AddFolder) }
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_new_folder),
                                contentDescription = stringResource(R.string.add_folder),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    if (state.config?.canCreateFeed == true) {
                        FloatingActionButton(
                            onClick = { navigator.push(NewFeedScreen()) }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.add_feed)
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { paddingValues ->
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = { screenModel.refreshFeeds() },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                    .mouseWheelPullToRefresh(
                        canScrollBackward = feedListState.canScrollBackward,
                        isRefreshing = state.isRefreshing,
                        detector = mouseWheelRefreshDetector,
                        onRefresh = { screenModel.refreshFeeds() }
                    )
            ) {
                when (state.foldersAndFeeds) {
                    is FolderAndFeedsState.LoadedState -> {
                        val foldersAndFeeds =
                            (state.foldersAndFeeds as FolderAndFeedsState.LoadedState).values

                        if (foldersAndFeeds.isNotEmpty()) {
                            // Keep the scroll container as tall as the pull-to-refresh area.
                            // Without this, a short feed list leaves dead space below its last
                            // row where a pull gesture cannot reach PullToRefreshBox.
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                state = feedListState
                            ) {
                                items(
                                    items = foldersAndFeeds.toList()
                                ) { folderWithFeeds ->
                                    fun onFeedClick(feed: Feed) {
                                        (feed.siteUrl ?: feed.url)?.let(uriHandler::openUri)
                                    }

                                    fun onFeedLongClick(feed: Feed, folder: Folder?) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        screenModel.openDialog(
                                            DialogState.FeedSheet(
                                                feed = feed,
                                                folder = folder,
                                                config = state.config!!
                                            )
                                        )
                                    }

                                    if (folderWithFeeds.first != null) {
                                        val folder = folderWithFeeds.first!!

                                        FolderExpandableItem(
                                            folder = folder,
                                            feeds = folderWithFeeds.second,
                                            isExpanded = state.areFoldersExpanded,
                                            onFeedClick = ::onFeedClick,
                                            onFeedLongClick = { feed -> onFeedLongClick(feed, folder) },
                                            onUpdateFolder = {
                                                screenModel.openDialog(
                                                    DialogState.UpdateFolder(folder)
                                                )
                                            },
                                            onDeleteFolder = {
                                                screenModel.openDialog(
                                                    DialogState.DeleteFolder(folder)
                                                )
                                            },
                                            displayThreeDotsMenu = state.displayThreeDotsMenu,
                                            compact = compactFeedList
                                        )
                                    } else {
                                        val feeds = folderWithFeeds.second

                                        for (feed in feeds) {
                                            FeedItem(
                                                feed = feed,
                                                onClick = { onFeedClick(feed) },
                                                onLongClick = { onFeedLongClick(feed, null) },
                                                displayDivider = false,
                                                compact = compactFeedList
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                DropMascot(Modifier.size(132.dp))
                                Text(
                                    text = stringResource(R.string.no_feed),
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(top = MaterialTheme.spacing.shortSpacing)
                                )
                            }
                        }
                    }

                    is FolderAndFeedsState.InitialState -> {
                        CenteredProgressIndicator()
                    }

                    is FolderAndFeedsState.ErrorState -> {
                        val exception =
                            (state.foldersAndFeeds as FolderAndFeedsState.ErrorState).exception
                        ErrorMessage(
                            exception = exception,
                            titleRes = R.string.could_not_load_feeds
                        )
                    }
                }
            }
        }
    }


    suspend fun openAddFeedDialog(url: String) {
        addFeedDialogChannel.send(url)
    }
}
