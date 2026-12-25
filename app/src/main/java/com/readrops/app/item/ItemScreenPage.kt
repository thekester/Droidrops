package com.readrops.app.item

import android.widget.RelativeLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.children
import com.readrops.app.item.components.BackgroundTitle
import com.readrops.app.item.components.BottomBarState
import com.readrops.app.item.components.ItemScreenBottomBar
import com.readrops.app.item.components.SimpleTitle
import com.readrops.app.item.components.rememberBottomBarNestedScrollConnection
import com.readrops.app.item.view.ItemNestedScrollView
import com.readrops.app.item.view.ItemWebView
import com.readrops.app.util.extensions.displayColor
import com.readrops.db.pojo.ItemWithFeed
import androidx.compose.ui.res.stringResource
import com.readrops.app.R
import kotlinx.coroutines.delay

@Composable
fun ItemScreenPage(
    itemWithFeed: ItemWithFeed,
    snackbarHostState: SnackbarHostState,
    onOpenUrl: (String) -> Unit,
    onShareItem: () -> Unit,
    onShareSelectedText: (String) -> Unit,
    onSetReadState: (Boolean) -> Unit,
    onSetStarState: (Boolean) -> Unit,
    onOpenImageViewer: (List<String>, String) -> Unit,
    onOpenImageDialog: (String) -> Unit,
    onOpenLinkDialog: (String) -> Unit,
    onPop: () -> Unit,
    openVideosInYoutube: Boolean,
    articleFontSize: String = "normal",
    monochromeReader: Boolean = false,
    useFeedColors: Boolean = true,
    modifier: Modifier = Modifier,
    fullContent: FullContentState? = null,
    onToggleFullContent: () -> Unit = {}
) {
    val item = itemWithFeed.item

    val themeBackgroundColor = MaterialTheme.colorScheme.background
    val themeTextColor = MaterialTheme.colorScheme.onBackground
    val backgroundColor = if (monochromeReader) {
        if (themeBackgroundColor.luminance() >= 0.5f) Color.White else Color.Black
    } else {
        themeBackgroundColor
    }
    val onBackgroundColor = if (monochromeReader) {
        if (backgroundColor == Color.White) Color.Black else Color.White
    } else {
        themeTextColor
    }
    val accentColor = when {
        monochromeReader -> onBackgroundColor
        useFeedColors -> itemWithFeed.displayColor(backgroundColor.toArgb())
        else -> MaterialTheme.colorScheme.primary
    }

    val nestedScrollConnection = rememberBottomBarNestedScrollConnection()
    val density = LocalDensity.current
    var isScrollable by remember { mutableStateOf(true) }
    val fullContentHtml = fullContent.shownHtml
    var displayedRenderKey by remember { mutableStateOf<ArticleRenderKey?>(null) }
    // An eInk reader must never depend on an invisible WebView drawing its first frame.
    var showArticle by remember(item.id, monochromeReader) { mutableStateOf(monochromeReader) }
    var showProgress by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id, showArticle) {
        if (!showArticle) {
            delay(200)
            showProgress = true
            // Keep the header and its actions available if the renderer stalls.
            delay(2800)
            showArticle = true
        }
    }

    Scaffold(
        containerColor = backgroundColor,
        modifier = modifier.nestedScroll(nestedScrollConnection)
            .navigationBarsPadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val hiddenHeight = if (isScrollable) {
                with(density) { nestedScrollConnection.bottomBarOffset.toDp() }
            } else {
                0.dp
            }
            val visibleHeight = visibleBottomBarSlotHeight(
                bottomBarHeight = nestedScrollConnection.bottomBarHeight,
                bottomBarOffset = hiddenHeight,
                isScrollable = isScrollable
            )

            // Shrink the Scaffold slot as the bar moves off-screen. Otherwise Scaffold keeps
            // reserving the full bar height and the article view cannot receive gestures there.
            Box(Modifier.fillMaxWidth().height(visibleHeight)) {
                ItemScreenBottomBar(
                    state = BottomBarState(
                        isRead = itemWithFeed.isRead,
                        isStarred = itemWithFeed.isStarred,
                        isOpenUrlVisible = !item.link.isNullOrEmpty(),
                        isFullContentShown = fullContentHtml != null,
                        isFullContentLoading = fullContent is FullContentState.Loading
                    ),
                    onToggleFullContent = onToggleFullContent,
                    accentColor = accentColor,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(nestedScrollConnection.bottomBarHeight)
                        .offset {
                            if (isScrollable) {
                                IntOffset(
                                    x = 0,
                                    y = -nestedScrollConnection.bottomBarOffset
                                )
                            } else {
                                IntOffset(0, 0)
                            }
                        },
                    onShare = onShareItem,
                    onOpenUrl = { onOpenUrl(item.link!!) },
                    onChangeReadState = onSetReadState,
                    onChangeStarState = onSetStarState
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier.padding(paddingValues).fillMaxSize()
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize().alpha(if (showArticle) 1f else 0f),
                factory = { context ->
                    ItemNestedScrollView(
                        context = context,
                        articleId = item.id,
                        useBackgroundTitle = item.imageLink != null,
                        onLoadFullArticle = onToggleFullContent,
                        onGlobalLayoutListener = { viewHeight, contentHeight ->
                            isScrollable = viewHeight - contentHeight < 0
                        },
                        onUrlClick = { url -> onOpenUrl(url) },
                        onImageClick = { imageUrls, selectedUrl ->
                            onOpenImageViewer(imageUrls, selectedUrl)
                        },
                        onImageLongPress = { url -> onOpenImageDialog(url) },
                        onLinkLongPress = { url -> onOpenLinkDialog(url) },
                        onShareSelectedText = onShareSelectedText,
                        onContentReadyToDraw = { showArticle = true }
                    ) {
                        if (item.imageLink != null) {
                            BackgroundTitle(
                                itemWithFeed = itemWithFeed,
                                accentColor = accentColor,
                                monochrome = monochromeReader,
                                onClickBack = onPop
                            )
                        } else {
                            Box {
                                IconButton(
                                    onClick = onPop,
                                    modifier = Modifier
                                        .statusBarsPadding()
                                        .align(Alignment.TopStart)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Default.ArrowBack,
                                        contentDescription = stringResource(R.string.back),
                                    )
                                }

                                SimpleTitle(
                                    itemWithFeed = itemWithFeed,
                                    titleColor = accentColor,
                                    onBackgroundColor = onBackgroundColor,
                                    accentColor = accentColor,
                                    monochrome = monochromeReader,
                                    bottomPadding = true
                                )
                            }
                        }
                    }
                },
                update = { nestedScrollView ->
                    val renderKey = ArticleRenderKey(
                        itemId = item.id,
                        itemText = item.text,
                        itemLink = item.link,
                        websiteUrl = itemWithFeed.websiteUrl,
                        openVideosInYoutube = openVideosInYoutube,
                        articleFontSize = articleFontSize,
                        fullContentHtml = fullContentHtml
                    )

                    val relativeLayout = nestedScrollView.children.toList().first() as RelativeLayout
                    val webView = relativeLayout.children.toList()[1] as ItemWebView

                    if (displayedRenderKey != renderKey) {
                        webView.loadText(
                            itemWithFeed = itemWithFeed,
                            accentColor = accentColor,
                            backgroundColor = backgroundColor,
                            onBackgroundColor = onBackgroundColor,
                            openVideosInYoutube = openVideosInYoutube,
                            articleFontSize = articleFontSize,
                            monochromeReader = monochromeReader,
                            fullContentHtml = fullContentHtml
                        )

                        displayedRenderKey = renderKey
                    } else {
                        webView.updateArticleAppearance(
                            accentColor = accentColor,
                            backgroundColor = backgroundColor,
                            onBackgroundColor = onBackgroundColor,
                            monochromeReader = monochromeReader
                        )
                    }
                }
            )
            if (!showArticle) {
                IconButton(
                    onClick = onPop,
                    modifier = Modifier.statusBarsPadding().align(Alignment.TopStart)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Default.ArrowBack,
                        contentDescription = stringResource(R.string.back)
                    )
                }
                if (showProgress) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
            }
        }
    }
}

/** Values used to build the WebView document, excluding read/star state changes. */
private data class ArticleRenderKey(
    val itemId: Int,
    val itemText: String?,
    val itemLink: String?,
    val websiteUrl: String?,
    val openVideosInYoutube: Boolean,
    val articleFontSize: String,
    val fullContentHtml: String?
)
