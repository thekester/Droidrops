package com.readrops.app.item.view

import android.annotation.SuppressLint
import android.view.ActionMode
import android.view.KeyEvent
import android.content.Context
import android.view.Menu
import android.view.MenuItem
import android.text.SpannedString
import android.util.AttributeSet
import android.view.View
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.net.Uri
import android.os.Build
import androidx.webkit.WebViewAssetLoader
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.text.HtmlCompat
import androidx.core.text.layoutDirection
import com.readrops.app.R
import com.readrops.app.util.KeyboardShortcuts
import com.readrops.app.util.Utils
import com.readrops.db.pojo.ItemWithFeed
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.json.JSONTokener
import java.util.Locale

@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class ItemWebView(
    context: Context,
    private val onUrlClick: (String) -> Unit,
    private val onLoadFullArticle: () -> Unit,
    private val onImageClick: (List<String>, String) -> Unit,
    onImageLongPress: (String) -> Unit,
    private val onLinkLongPress: (String) -> Unit,
    private val onShareSelectedText: (String) -> Unit,
    private val onContentLoaded: () -> Unit,
    attrs: AttributeSet? = null,
    private val onContentReadyToDraw: () -> Unit = {},
) : WebView(context, attrs) {

    private var documentLoaded = false
    private var documentId = 0L
    private var visualStateRequested = false
    private var appearanceInDocument: ArticleAppearance? = null
    private var articleAppearance = ArticleAppearance("#000000", "#000000", "#FFFFFF", false)

    private data class ArticleAppearance(
        val accent: String,
        val text: String,
        val background: String,
        val monochrome: Boolean
    )

    // Serving the bundled assets over https gives the page a real web origin.
    // A file:// origin makes embedded players refuse to start: YouTube answers
    // "Error 153, video player configuration error" and nothing ever plays.
    private val assetLoader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()

    init {
        settings.javaScriptEnabled = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        isVerticalScrollBarEnabled = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY

        webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView?, url: String?) {
                prepareFirstDraw()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                prepareFirstDraw()
                onContentLoaded()
            }

            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                url?.let(::handleUrl)
                return true
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                request?.url?.toString()?.let(::handleUrl)
                return true
            }

            // the WebView takes every key while focused; those the page ignored come back here
            override fun onUnhandledKeyEvent(view: WebView?, event: KeyEvent?) {
                if (event == null || !KeyboardShortcuts.dispatch(event)) {
                    super.onUnhandledKeyEvent(view, event)
                }
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
        }

        setOnLongClickListener {
            val result = hitTestResult
            val type = result.type
            if (type == HitTestResult.IMAGE_TYPE || type == HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                result.extra?.let { onImageLongPress(it) }
                true
            } else if (type == HitTestResult.SRC_ANCHOR_TYPE) {
                result.extra?.let { onLinkLongPress(it) }
                true
            } else {
                false
            }
        }
    }

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? {
        if (type != ActionMode.TYPE_FLOATING) return super.startActionMode(callback, type)

        val wrappedCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                if (!callback.onCreateActionMode(mode, menu)) return false
                menu.add(Menu.NONE, SHARE_SELECTION_ACTION_ID, menu.size(),
                    context.getString(R.string.share_selection_with_reference))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
                callback.onPrepareActionMode(mode, menu)

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId != SHARE_SELECTION_ACTION_ID) {
                    return callback.onActionItemClicked(mode, item)
                }

                evaluateJavascript("window.getSelection().toString()") { encodedText ->
                    val selectedText = runCatching {
                        JSONTokener(encodedText).nextValue() as? String
                    }.getOrNull()
                    selectedText?.takeIf(String::isNotBlank)?.let(onShareSelectedText)
                }
                mode.finish()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = callback.onDestroyActionMode(mode)
        }

        return super.startActionMode(wrappedCallback, type)
    }

    private fun handleUrl(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme == IMAGE_VIEWER_SCHEME && uri.host == IMAGE_VIEWER_HOST) {
            val imageUrl = uri.getQueryParameter(IMAGE_VIEWER_QUERY)
            if (imageUrl?.let { Uri.parse(it).scheme in setOf("http", "https") } == true) {
                val images = runCatching {
                    val json = org.json.JSONArray(uri.getQueryParameter(IMAGE_VIEWER_IMAGES).orEmpty())
                    buildList {
                        for (index in 0 until json.length()) {
                            val candidate = json.optString(index)
                            if (Uri.parse(candidate).scheme in setOf("http", "https") && candidate !in this) {
                                add(candidate)
                            }
                        }
                    }
                }.getOrDefault(emptyList())
                onImageClick((images + imageUrl).distinct(), imageUrl)
            }
        } else if (uri.scheme == FULL_ARTICLE_SCHEME && uri.host == FULL_ARTICLE_HOST) {
            onLoadFullArticle()
        } else {
            onUrlClick(url)
        }
    }

    fun loadText(
        itemWithFeed: ItemWithFeed,
        accentColor: Color,
        backgroundColor: Color,
        onBackgroundColor: Color,
        openVideosInYoutube: Boolean = false,
        articleFontSize: String = "normal",
        monochromeReader: Boolean = false,
        fullContentHtml: String? = null
    ) {
        articleAppearance = articleAppearance(
            accentColor,
            backgroundColor,
            onBackgroundColor,
            monochromeReader
        )
        documentLoaded = false
        documentId++
        visualStateRequested = false
        appearanceInDocument = articleAppearance
        val direction = if (Locale.getDefault().layoutDirection == LAYOUT_DIRECTION_LTR) {
            "ltr"
        } else {
            "rtl"
        }

        val string = context.getString(
            R.string.webview_html_template,
            Utils.getCssColor(accentColor.toArgb()),
            Utils.getCssColor(onBackgroundColor.toArgb()),
            Utils.getCssColor(backgroundColor.toArgb()),
            direction,
            formatText(itemWithFeed, openVideosInYoutube, fullContentHtml),
            articleFontCssSize(articleFontSize),
            if (monochromeReader) "monochrome" else ""
        )

        loadDataWithBaseURL(
            ASSETS_BASE_URL,
            string,
            "text/html; charset=utf-8",
            "UTF-8",
            null
        )
    }

    /** Updates reader colors without reloading the article document or resetting its scroll. */
    fun updateArticleAppearance(
        accentColor: Color,
        backgroundColor: Color,
        onBackgroundColor: Color,
        monochromeReader: Boolean
    ) {
        articleAppearance = articleAppearance(
            accentColor,
            backgroundColor,
            onBackgroundColor,
            monochromeReader
        )
        if (documentLoaded) applyArticleAppearance()
    }

    private fun articleAppearance(
        accentColor: Color,
        backgroundColor: Color,
        onBackgroundColor: Color,
        monochromeReader: Boolean
    ) = ArticleAppearance(
        accent = Utils.getCssColor(accentColor.toArgb()),
        text = Utils.getCssColor(onBackgroundColor.toArgb()),
        background = Utils.getCssColor(backgroundColor.toArgb()),
        monochrome = monochromeReader
    )

    private fun applyArticleAppearance() {
        val appearance = articleAppearance
        if (appearanceInDocument == appearance) return
        appearanceInDocument = appearance
        evaluateJavascript(
            """(function() {
                var root = document.documentElement;
                root.style.setProperty('--article-accent-color', '${appearance.accent}');
                root.style.setProperty('--article-text-color', '${appearance.text}');
                root.style.setProperty('--article-background-color', '${appearance.background}');
                if (document.body) document.body.classList.toggle('monochrome', ${appearance.monochrome});
            })();""",
            null
        )
    }

    private fun prepareFirstDraw() {
        if (documentId == 0L || visualStateRequested) return
        visualStateRequested = true
        documentLoaded = true
        applyArticleAppearance()
        postVisualStateCallback(documentId, object : VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (requestId == documentId) onContentReadyToDraw()
            }
        })
    }

    /**
     * The title attribute of an image is hover text, which webcomics use to carry a second
     * punchline. A touch screen has no hover, so it was simply unreachable. It is surfaced
     * as a caption under the image, styled apart from the body text.
     */
    private fun revealImageHoverText(body: Element) = body.revealImageHoverText()

    /**
     * Swaps the embedded player for a thumbnail linking to YouTube. Readers with the app
     * installed, or a Premium account, get their own player instead of the web one.
     */
    private fun replaceVideoEmbeds(body: Element) {
        body.select("iframe").forEach { iframe ->
            val videoId = YOUTUBE_EMBED.find(iframe.attr("src"))?.groupValues?.get(1)
                ?: return@forEach

            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val label = context.getString(R.string.watch_on_youtube)
            val thumbnail = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"

            iframe.replaceWith(
                Jsoup.parseBodyFragment(
                    "<p><a href=\"$watchUrl\"><img src=\"$thumbnail\" alt=\"$label\"></a>" +
                            "<br><a href=\"$watchUrl\">$label</a></p>"
                ).body().child(0)
            )
        }
    }

    private fun hasNoProse(body: Element): Boolean {
        // an image or a player is content of its own: a webcomic entry is not an empty entry
        if (body.selectFirst("img, video, iframe, audio") != null) return false

        val wholeText = body.text().trim()
        if (wholeText.isEmpty()) return true

        val textInsideLinks = body.select("a").sumOf { it.text().length }
        return wholeText.length - textInsideLinks < PROSE_THRESHOLD
    }

    private fun emptyContentNotice(itemWithFeed: ItemWithFeed): String {
        val notice = Element("p")
        notice.appendElement("em")
            .text(context.getString(R.string.feed_provides_no_content))
        val link = itemWithFeed.item.link
            ?.takeIf { Uri.parse(it).scheme in setOf("http", "https") }

        if (link != null) {
            notice.appendElement("br")
            notice.appendElement("a")
                .attr("href", FULL_ARTICLE_URI)
                .text(context.getString(R.string.load_full_article))
            notice.appendElement("br")
            notice.appendElement("a")
                .attr("href", link)
                .text(context.getString(R.string.open_original_article))
        }

        return notice.outerHtml()
    }

    private fun formatText(
        itemWithFeed: ItemWithFeed,
        openVideosInYoutube: Boolean,
        fullContentHtml: String? = null
    ): String {
        val text = fullContentHtml ?: itemWithFeed.item.text ?: return emptyContentNotice(itemWithFeed)
        // extracted web pages are already well-formed HTML, unlike some feed entries
        val unescapedText = if (fullContentHtml != null) text else Parser.unescapeEntities(text, false)
        val document = if (itemWithFeed.websiteUrl != null) {
            Jsoup.parse(unescapedText, itemWithFeed.websiteUrl!!)
        } else {
            Jsoup.parse(unescapedText)
        }
        // If body has no tags or all tags are unknown (and therefore likely not HTML tags at all),
        // treat the whole thing as plain text and convert it to HTML turning newlines into <br>/<p> tags
        val body = document.body()
        revealImageHoverText(body)
        makeImagesZoomable(body)
        if (openVideosInYoutube) replaceVideoEmbeds(body)
        val isPlainText = body.stream().skip(1).allMatch { !it.tag().isKnownTag }
        val html = if (isPlainText) {
            HtmlCompat.toHtml(SpannedString(unescapedText), HtmlCompat.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE)
        } else {
            body.select("div,span").forEach { it.clearAttributes() }
            body.html()
        }

        return if (fullContentHtml == null && hasNoProse(body)) {
            html + emptyContentNotice(itemWithFeed)
        } else {
            html
        }
    }

    /** Route image taps to the standalone image viewer instead of zooming the whole article. */
    private fun makeImagesZoomable(body: Element) {
        body.select("img[src]").forEach { image ->
            image.attr(
                "onclick",
                "event.preventDefault(); event.stopPropagation(); " +
                    "window.location.href='$IMAGE_VIEWER_URI?url=' + " +
                    "encodeURIComponent(this.currentSrc || this.src) + '&images=' + " +
                    "encodeURIComponent(JSON.stringify(Array.from(document.images, image => image.currentSrc || image.src))); " +
                    "return false;"
            )
            image.attr("style", (image.attr("style") + ";cursor:zoom-in").trimStart(';'))
        }
    }

    companion object {
        // Entries with only brief labels and metadata outside their links (for example a
        // Hacker News item with URLs, points and comments) do not contain the article prose.
        private const val PROSE_THRESHOLD = 120

        // matches the path handler above, so the relative asset urls of the template resolve here
        private const val ASSETS_BASE_URL = "https://appassets.androidplatform.net/assets/"
        private const val IMAGE_VIEWER_SCHEME = "droidrops-image"
        private const val IMAGE_VIEWER_HOST = "open"
        private const val IMAGE_VIEWER_QUERY = "url"
        private const val IMAGE_VIEWER_IMAGES = "images"
        private const val FULL_ARTICLE_SCHEME = "droidrops"
        private const val FULL_ARTICLE_HOST = "load-full-article"
        private const val FULL_ARTICLE_URI = "$FULL_ARTICLE_SCHEME://$FULL_ARTICLE_HOST"
        private const val SHARE_SELECTION_ACTION_ID = 0xD701
        private const val IMAGE_VIEWER_URI = "$IMAGE_VIEWER_SCHEME://$IMAGE_VIEWER_HOST"

        private val YOUTUBE_EMBED =
            Regex("""(?:youtube(?:-nocookie)?\.com/embed/|youtu\.be/)([A-Za-z0-9_-]{6,})""")
    }
}

internal fun articleFontCssSize(preference: String): String = when (preference) {
    "small" -> "0.9em"
    "large" -> "1.15em"
    "extra_large" -> "1.3em"
    else -> "1em"
}
