package com.audioread.app.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.audioread.app.BuildConfig
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature
import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.prefs.ReaderFontFamily
import com.audioread.app.data.prefs.ReaderFlowMode
import com.audioread.app.data.prefs.ReaderPageAnimation
import com.audioread.app.data.prefs.ReaderTextAlign
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.ui.reader.HighlightAnnotationJs
import com.audioread.app.ui.reader.ReaderSelection
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.File

@Serializable
data class FootnotePayload(
    val label: String = "",
    val text: String = "",
    val href: String = ""
)

@Serializable
data class EpubBookMetadata(
    val title: String = "",
    val author: String = "",
    val publisher: String = "",
    val language: String = "",
    val published: String = "",
    val description: String = ""
)

@Serializable
data class RelocatePayload(
    val cfi: String = "",
    val fraction: Float = 0f,
    val tocHref: String = "",
    val tocLabel: String = "",
    val pageCurrent: Int = 0,
    val pageTotal: Int = 0,
    val sectionIndex: Int = -1,
    val sectionHref: String = ""
)

@Serializable
data class ReadAloudSentenceJs(
    val id: String = "",
    val text: String = ""
)

/** Reply of AudioReadHost.raSegment: the sentences of one EPUB section for text-to-speech. */
@Serializable
data class ReadAloudSegments(
    val requestId: Int = 0,
    val ok: Boolean = false,
    val error: String? = null,
    val sectionIndex: Int = -1,
    val href: String = "",
    val sentences: List<ReadAloudSentenceJs> = emptyList(),
    val firstVisible: Int = 0,
    val nextIndex: Int = -1
)

/** Reply of AudioReadHost.raLocate: the narration sentence on screen / under the selection. */
@Serializable
data class ReadAloudLocated(
    val requestId: Int = 0,
    val ok: Boolean = false,
    val href: String = "",
    val sectionHref: String = "",
    val id: String = ""
)

@Serializable
data class ReaderWebSettings(
    val background: String,
    val foreground: String,
    val fontSize: Int,
    val lineHeight: Float,
    val fontFamily: String,
    val flow: String,
    val marginPx: Int,
    val isDark: Boolean,
    val paragraphSpacingEm: Float = 0.65f,
    val textAlign: String = "initial",
    val hyphenation: Boolean = true,
    val pageAnimation: String = "page_flip"
) {
    companion object {
        fun from(
            theme: ReaderTheme,
            fontSizeSp: Int,
            lineHeight: Float,
            fontFamily: ReaderFontFamily,
            flowMode: ReaderFlowMode,
            marginPx: Int,
            paragraphSpacingEm: Float = 0.65f,
            textAlign: ReaderTextAlign = ReaderTextAlign.PUBLISHER,
            hyphenation: Boolean = true,
            pageAnimation: ReaderPageAnimation = ReaderPageAnimation.PAGE_FLIP
        ): ReaderWebSettings {
            return ReaderWebSettings(
                background = theme.backgroundHex,
                foreground = theme.foregroundHex,
                fontSize = fontSizeSp,
                lineHeight = lineHeight,
                fontFamily = fontFamily.cssValue,
                flow = flowMode.id,
                marginPx = marginPx,
                isDark = theme.isDark,
                paragraphSpacingEm = paragraphSpacingEm,
                textAlign = textAlign.cssValue,
                hyphenation = hyphenation,
                pageAnimation = pageAnimation.id
            )
        }
    }
}

class FoliateBridge(
    private val onBridgeReadyCallback: () -> Unit,
    private val onBookReadyCallback: () -> Unit,
    private val onTocLoadedCallback: (List<EpubTocItem>) -> Unit,
    private val onRelocateCallback: (RelocatePayload) -> Unit,
    private val onCenterTapCallback: () -> Unit,
    private val onErrorCallback: (String) -> Unit,
    private val dispatchToMain: ((() -> Unit) -> Unit)? = null,
    private val onBookMetadataCallback: (EpubBookMetadata) -> Unit = {},
    private val onAutoScrollStoppedCallback: () -> Unit = {},
    private val onFootnoteClickedCallback: (FootnotePayload) -> Unit = {},
    private val onLoadErrorCallback: (String) -> Unit = onErrorCallback,
    private val onExternalLinkCallback: (String) -> Unit = {},
    private val onTextSelectedCallback: (ReaderSelection) -> Unit = {},
    private val onSelectionClearedCallback: () -> Unit = {},
    private val onAnnotationTappedCallback: (String) -> Unit = {},
    private val onReadAloudSegmentsCallback: (ReadAloudSegments) -> Unit = {},
    private val onReadAloudLocatedCallback: (ReadAloudLocated) -> Unit = {}
) {
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun postToMain(block: () -> Unit) {
        val custom = dispatchToMain
        if (custom != null) {
            custom(block)
        } else {
            mainHandler.post(block)
        }
    }

    @JavascriptInterface
    fun onBridgeInitialized() {
        postToMain { onBridgeReadyCallback.invoke() }
    }

    @JavascriptInterface
    fun onBookReady() {
        postToMain { onBookReadyCallback.invoke() }
    }

    @JavascriptInterface
    fun onTocLoaded(tocJson: String) {
        val parsed = runCatching { json.decodeFromString<List<EpubTocItem>>(tocJson) }
            .getOrDefault(emptyList())
        postToMain { onTocLoadedCallback.invoke(parsed) }
    }

    @JavascriptInterface
    fun onRelocate(payloadJson: String) {
        val parsed = runCatching { json.decodeFromString<RelocatePayload>(payloadJson) }
            .getOrNull() ?: return
        postToMain { onRelocateCallback.invoke(parsed) }
    }

    @JavascriptInterface
    fun onCenterTap() {
        postToMain { onCenterTapCallback.invoke() }
    }

    @JavascriptInterface
    fun onBookMetadata(metaJson: String) {
        val parsed = runCatching { json.decodeFromString<EpubBookMetadata>(metaJson) }
            .getOrNull() ?: return
        postToMain { onBookMetadataCallback.invoke(parsed) }
    }

    @JavascriptInterface
    fun onAutoScrollStopped() {
        postToMain { onAutoScrollStoppedCallback.invoke() }
    }

    @JavascriptInterface
    fun onFootnoteClicked(payloadJson: String) {
        val parsed = runCatching { json.decodeFromString<FootnotePayload>(payloadJson) }
            .getOrNull() ?: return
        postToMain { onFootnoteClickedCallback.invoke(parsed) }
    }

    @JavascriptInterface
    fun onError(message: String) {
        postToMain { onErrorCallback.invoke(message) }
    }

    @JavascriptInterface
    fun onLoadError(message: String) {
        postToMain { onLoadErrorCallback.invoke(message) }
    }

    @JavascriptInterface
    fun onExternalLink(url: String) {
        postToMain { onExternalLinkCallback.invoke(url) }
    }

    @JavascriptInterface
    fun onTextSelected(selectionJson: String) {
        val parsed = runCatching { json.decodeFromString<ReaderSelection>(selectionJson) }
            .getOrNull() ?: return
        if (parsed.cfi.isBlank() || parsed.text.isBlank()) return
        postToMain { onTextSelectedCallback.invoke(parsed) }
    }

    @JavascriptInterface
    fun onSelectionCleared() {
        postToMain { onSelectionClearedCallback.invoke() }
    }

    @JavascriptInterface
    fun onAnnotationTapped(cfi: String) {
        if (cfi.isBlank()) return
        postToMain { onAnnotationTappedCallback.invoke(cfi) }
    }

    // Read-aloud replies complete suspended requests; no main-thread hop needed.
    @JavascriptInterface
    fun onReadAloudSegments(payloadJson: String) {
        val parsed = runCatching { json.decodeFromString<ReadAloudSegments>(payloadJson) }.getOrNull() ?: return
        onReadAloudSegmentsCallback.invoke(parsed)
    }

    @JavascriptInterface
    fun onReadAloudLocated(payloadJson: String) {
        val parsed = runCatching { json.decodeFromString<ReadAloudLocated>(payloadJson) }.getOrNull() ?: return
        onReadAloudLocatedCallback.invoke(parsed)
    }
}

class FoliateController {
    internal var webView: WebView? = null
    internal var isBridgeReady: Boolean = false
    private val json = Json { encodeDefaults = true }

    private var pendingOpenCall: (() -> Unit)? = null

    fun openBook(epubUrl: String, lastCfi: String?, settings: ReaderWebSettings) {
        val action = {
            val urlLit = JSONObject.quote(epubUrl)
            val cfiLit = JSONObject.quote(lastCfi.orEmpty())
            val settingsLit = JSONObject.quote(json.encodeToString(settings))
            webView?.evaluateJavascript(
                "window.AudioReadHost && window.AudioReadHost.openBook($urlLit, $cfiLit, $settingsLit);",
                null
            )
            Unit
        }
        if (isBridgeReady && webView != null) {
            action()
        } else {
            pendingOpenCall = action
        }
    }

    internal fun markBridgeReady() {
        isBridgeReady = true
        pendingOpenCall?.invoke()
        pendingOpenCall = null
    }

    fun goTo(target: String) {
        val targetLit = JSONObject.quote(target)
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.goTo($targetLit);",
            null
        )
    }

    fun goToFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.goToFraction($clamped);",
            null
        )
    }

    fun prevSection() {
        webView?.evaluateJavascript("window.AudioReadHost && window.AudioReadHost.prevSection();", null)
    }

    fun nextSection() {
        webView?.evaluateJavascript("window.AudioReadHost && window.AudioReadHost.nextSection();", null)
    }

    fun applySettings(settings: ReaderWebSettings) {
        val settingsLit = JSONObject.quote(json.encodeToString(settings))
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.applySettings($settingsLit);",
            null
        )
    }

    fun nextPage() {
        webView?.evaluateJavascript("window.AudioReadHost && window.AudioReadHost.nextPage();", null)
    }

    fun prevPage() {
        webView?.evaluateJavascript("window.AudioReadHost && window.AudioReadHost.prevPage();", null)
    }

    fun startAutoScroll(pxPerSec: Int) {
        val clamped = pxPerSec.coerceIn(10, 200)
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.startAutoScroll($clamped);",
            null
        )
    }

    fun stopAutoScroll() {
        webView?.evaluateJavascript("window.AudioReadHost && window.AudioReadHost.stopAutoScroll(false);", null)
    }

    fun setAnnotations(annotations: List<HighlightAnnotationJs>) {
        val payloadLit = JSONObject.quote(json.encodeToString(annotations))
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.setAnnotations($payloadLit);",
            null
        )
    }

    fun addHighlight(cfi: String, style: String, color: String) {
        val cfiLit = JSONObject.quote(cfi)
        val styleLit = JSONObject.quote(style)
        val colorLit = JSONObject.quote(color)
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.addHighlight($cfiLit, $styleLit, $colorLit);",
            null
        )
    }

    fun removeHighlight(cfi: String) {
        val cfiLit = JSONObject.quote(cfi)
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.removeHighlight($cfiLit);",
            null
        )
    }

    fun clearSelection(notifyHost: Boolean = false) {
        webView?.evaluateJavascript(
            "window.AudioReadHost && window.AudioReadHost.clearSelection($notifyHost);",
            null
        )
    }

    // ---------------- Read aloud (narration sync + TTS) ----------------

    private val mainHandler = Handler(Looper.getMainLooper())
    private val requestIds = java.util.concurrent.atomic.AtomicInteger(1)
    private val pendingSegments = java.util.concurrent.ConcurrentHashMap<Int, kotlinx.coroutines.CompletableDeferred<ReadAloudSegments>>()
    private val pendingLocates = java.util.concurrent.ConcurrentHashMap<Int, kotlinx.coroutines.CompletableDeferred<ReadAloudLocated>>()

    val isAttached: Boolean get() = webView != null && isBridgeReady

    private fun evalOnMain(script: String) {
        mainHandler.post { webView?.evaluateJavascript(script, null) }
    }

    fun readAloudSetSentences(href: String, sentences: List<ReadAloudSentenceJs>) {
        val hrefLit = JSONObject.quote(href)
        val listLit = JSONObject.quote(json.encodeToString(sentences))
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raSetSentences($hrefLit, $listLit);")
    }

    /** [mode]: "follow" (turn pages while the reader follows along), "force", or "quiet". */
    fun readAloudHighlight(href: String, id: String, mode: String = "follow") {
        val hrefLit = JSONObject.quote(href)
        val idLit = JSONObject.quote(id)
        val modeLit = JSONObject.quote(mode)
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raHighlight($hrefLit, $idLit, $modeLit);")
    }

    fun readAloudClear() {
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raClear();")
    }

    fun readAloudFollowNext() {
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raFollowNext();")
    }

    fun readAloudSetHighlightColor(cssColor: String) {
        val lit = JSONObject.quote(cssColor)
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raSetHighlightColor($lit);")
    }

    /** Sentences of section [sectionIndex] (or of the section on screen when negative). */
    suspend fun readAloudSegment(sectionIndex: Int, language: String? = null, timeoutMs: Long = 15_000L): ReadAloudSegments? {
        if (!isAttached) return null
        val id = requestIds.getAndIncrement()
        val deferred = kotlinx.coroutines.CompletableDeferred<ReadAloudSegments>()
        pendingSegments[id] = deferred
        val langLit = JSONObject.quote(language.orEmpty())
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raSegment($id, $sectionIndex, $langLit);")
        return try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            pendingSegments.remove(id)
        }
    }

    /** The narration sentence at the top of the page, or under the text selection. */
    suspend fun readAloudLocate(href: String, useSelection: Boolean, timeoutMs: Long = 5_000L): ReadAloudLocated? {
        if (!isAttached) return null
        val id = requestIds.getAndIncrement()
        val deferred = kotlinx.coroutines.CompletableDeferred<ReadAloudLocated>()
        pendingLocates[id] = deferred
        val hrefLit = JSONObject.quote(href)
        evalOnMain("window.AudioReadHost && window.AudioReadHost.raLocate($id, $hrefLit, $useSelection);")
        return try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            pendingLocates.remove(id)
        }
    }

    internal fun deliverSegments(reply: ReadAloudSegments) {
        pendingSegments[reply.requestId]?.complete(reply)
    }

    internal fun deliverLocated(reply: ReadAloudLocated) {
        pendingLocates[reply.requestId]?.complete(reply)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FoliateWebView(
    epubUrl: String,
    initialCfi: String?,
    settings: ReaderWebSettings,
    controller: FoliateController,
    reloadNonce: Int = 0,
    annotations: List<HighlightAnnotationJs> = emptyList(),
    onBookReady: () -> Unit,
    onTocLoaded: (List<EpubTocItem>) -> Unit,
    onRelocate: (RelocatePayload) -> Unit,
    onCenterTap: () -> Unit,
    onError: (String) -> Unit,
    onLoadError: (String) -> Unit = onError,
    onBookMetadata: (EpubBookMetadata) -> Unit = {},
    onAutoScrollStopped: () -> Unit = {},
    onFootnoteClicked: (FootnotePayload) -> Unit = {},
    onExternalLink: (String) -> Unit = {},
    onTextSelected: (ReaderSelection) -> Unit = {},
    onSelectionCleared: () -> Unit = {},
    onAnnotationTapped: (String) -> Unit = {},
    onWebViewDetached: () -> Unit = {},
    onRenderProcessCrashed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var loadedBookKey by remember { mutableStateOf<String?>(null) }
    var bridgeInitialized by remember { mutableStateOf(false) }
    var bookReadyForAnnotations by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val latestOnBookReady by rememberUpdatedState(onBookReady)
    val latestOnTocLoaded by rememberUpdatedState(onTocLoaded)
    val latestOnRelocate by rememberUpdatedState(onRelocate)
    val latestOnCenterTap by rememberUpdatedState(onCenterTap)
    val latestOnError by rememberUpdatedState(onError)
    val latestOnLoadError by rememberUpdatedState(onLoadError)
    val latestOnBookMetadata by rememberUpdatedState(onBookMetadata)
    val latestOnAutoScrollStopped by rememberUpdatedState(onAutoScrollStopped)
    val latestOnFootnoteClicked by rememberUpdatedState(onFootnoteClicked)
    val latestOnExternalLink by rememberUpdatedState(onExternalLink)
    val latestOnTextSelected by rememberUpdatedState(onTextSelected)
    val latestOnSelectionCleared by rememberUpdatedState(onSelectionCleared)
    val latestOnAnnotationTapped by rememberUpdatedState(onAnnotationTapped)

    val bridge = remember(controller) {
        FoliateBridge(
            onBridgeReadyCallback = {
                controller.markBridgeReady()
                bridgeInitialized = true
            },
            onBookReadyCallback = {
                bookReadyForAnnotations = true
                latestOnBookReady()
            },
            onTocLoadedCallback = { latestOnTocLoaded(it) },
            onRelocateCallback = { latestOnRelocate(it) },
            onCenterTapCallback = { latestOnCenterTap() },
            onErrorCallback = { latestOnError(it) },
            onBookMetadataCallback = { latestOnBookMetadata(it) },
            onAutoScrollStoppedCallback = { latestOnAutoScrollStopped() },
            onFootnoteClickedCallback = { latestOnFootnoteClicked(it) },
            onLoadErrorCallback = { latestOnLoadError(it) },
            onExternalLinkCallback = { latestOnExternalLink(it) },
            onTextSelectedCallback = { latestOnTextSelected(it) },
            onSelectionClearedCallback = { latestOnSelectionCleared() },
            onAnnotationTappedCallback = { latestOnAnnotationTapped(it) },
            onReadAloudSegmentsCallback = { controller.deliverSegments(it) },
            onReadAloudLocatedCallback = { controller.deliverLocated(it) }
        )
    }

    val requestedBookKey = "$epubUrl#$reloadNonce"
    LaunchedEffect(requestedBookKey, bridgeInitialized) {
        if (bridgeInitialized && epubUrl.isNotBlank() && loadedBookKey != requestedBookKey) {
            loadedBookKey = requestedBookKey
            bookReadyForAnnotations = false
            controller.openBook(epubUrl, initialCfi, settings)
        }
    }

    LaunchedEffect(settings, bridgeInitialized) {
        if (bridgeInitialized && loadedBookKey != null) {
            controller.applySettings(settings)
        }
    }

    LaunchedEffect(annotations, bookReadyForAnnotations, bridgeInitialized) {
        if (bridgeInitialized && bookReadyForAnnotations) {
            controller.setAnnotations(annotations)
        }
    }

    val bgColorInt = remember(settings.background) {
        runCatching { Color.parseColor(settings.background) }.getOrDefault(Color.WHITE)
    }
    var lastAppliedBg by remember { mutableIntStateOf(bgColorInt) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            createConfiguredWebView(
                context = ctx,
                bridge = bridge,
                bgColorInt = bgColorInt,
                onExternalLink = { url -> mainHandler.post { latestOnExternalLink(url) } },
                onRenderProcessGoneCallback = {
                    mainHandler.post {
                        controller.webView = null
                        controller.isBridgeReady = false
                        bookReadyForAnnotations = false
                        onRenderProcessCrashed()
                    }
                }
            ).also { wv ->
                lastAppliedBg = bgColorInt
                controller.webView = wv
                wv.loadUrl("https://appassets.androidplatform.net/assets/reader/index.html")
            }
        },
        update = { wv ->
            if (lastAppliedBg != bgColorInt) {
                lastAppliedBg = bgColorInt
                wv.setBackgroundColor(bgColorInt)
            }
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            controller.webView?.apply {
                removeJavascriptInterface("AndroidBridge")
                stopLoading()
                destroy()
            }
            controller.webView = null
            controller.isBridgeReady = false
            bookReadyForAnnotations = false
            onWebViewDetached()
        }
    }
}

@SuppressLint("ViewConstructor")
private class SelectionSuppressingWebView(context: Context) : WebView(context) {
    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        if (callback == null) return super.startActionMode(null)
        val wrapped = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            SuppressedMenuActionModeCallback2(callback)
        } else {
            SuppressedMenuActionModeCallback(callback)
        }
        return super.startActionMode(wrapped)
    }

    @RequiresApi(Build.VERSION_CODES.M)
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        if (callback == null) return super.startActionMode(null, type)
        return super.startActionMode(SuppressedMenuActionModeCallback2(callback), type)
    }
}

private class SuppressedMenuActionModeCallback(
    private val delegate: ActionMode.Callback
) : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        val created = delegate.onCreateActionMode(mode, menu)
        menu?.clear()
        return created
    }

    override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        delegate.onPrepareActionMode(mode, menu)
        menu?.clear()
        return true
    }

    override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean =
        delegate.onActionItemClicked(mode, item)

    override fun onDestroyActionMode(mode: ActionMode?) {
        delegate.onDestroyActionMode(mode)
    }
}

@RequiresApi(Build.VERSION_CODES.M)
private class SuppressedMenuActionModeCallback2(
    private val delegate: ActionMode.Callback
) : ActionMode.Callback2() {
    override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        val created = delegate.onCreateActionMode(mode, menu)
        menu?.clear()
        return created
    }

    override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        delegate.onPrepareActionMode(mode, menu)
        menu?.clear()
        return true
    }

    override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean =
        delegate.onActionItemClicked(mode, item)

    override fun onDestroyActionMode(mode: ActionMode?) {
        delegate.onDestroyActionMode(mode)
    }

    override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
        if (delegate is ActionMode.Callback2) {
            delegate.onGetContentRect(mode, view, outRect)
        } else {
            super.onGetContentRect(mode, view, outRect)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: Context,
    bridge: FoliateBridge,
    bgColorInt: Int,
    onExternalLink: (String) -> Unit,
    onRenderProcessGoneCallback: () -> Unit
): WebView {
    if (BuildConfig.DEBUG) {
        WebView.setWebContentsDebuggingEnabled(true)
    }

    val epubsDir = File(context.filesDir, "epubs").apply { mkdirs() }
    val assetLoader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .addPathHandler("/epubs/", WebViewAssetLoader.InternalStoragePathHandler(context, epubsDir))
        .build()

    return SelectionSuppressingWebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(bgColorInt)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isForceDarkAllowed = false
        }
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, false)
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                @Suppress("DEPRECATION")
                WebSettingsCompat.setForceDark(this, WebSettingsCompat.FORCE_DARK_OFF)
            }
        }
        isHorizontalScrollBarEnabled = false
        isVerticalScrollBarEnabled = false
        overScrollMode = WebView.OVER_SCROLL_NEVER

        addJavascriptInterface(bridge, "AndroidBridge")

        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                consoleMessage?.let { msg ->
                    val text = "${msg.sourceId()}:${msg.lineNumber()} ${msg.message()}"
                    when (msg.messageLevel()) {
                        ConsoleMessage.MessageLevel.ERROR -> Log.e("AudioReadWebView", text)
                        ConsoleMessage.MessageLevel.WARNING -> Log.w("AudioReadWebView", text)
                        else -> Log.d("AudioReadWebView", text)
                    }
                }
                return true
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host?.lowercase().orEmpty()
                if (host == "appassets.androidplatform.net") {
                    return false
                }
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https" || scheme == "mailto") {
                    onExternalLink(uri.toString())
                    return true
                }
                return false
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                val desc = error?.description?.toString().orEmpty()
                val url = request?.url?.toString().orEmpty()
                Log.e("AudioReadWebView", "WebView error on $url: $desc")
                if (request?.isForMainFrame == true) {
                    bridge.onLoadError("Reader WebView load error: $desc")
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                Log.e("AudioReadWebView", "WebView render process gone (didCrash=${detail?.didCrash()})")
                (view?.parent as? ViewGroup)?.removeView(view)
                runCatching { view?.destroy() }
                onRenderProcessGoneCallback()
                return true
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val response = assetLoader.shouldInterceptRequest(request.url) ?: return null
                val path = request.url.path?.lowercase().orEmpty()
                when {
                    path.endsWith(".js") || path.endsWith(".mjs") -> {
                        response.mimeType = "application/javascript"
                        response.encoding = "UTF-8"
                    }
                    path.endsWith(".html") -> {
                        response.mimeType = "text/html"
                        response.encoding = "UTF-8"
                    }
                    path.endsWith(".epub") -> {
                        response.mimeType = "application/epub+zip"
                    }
                }
                return response
            }
        }
    }
}
