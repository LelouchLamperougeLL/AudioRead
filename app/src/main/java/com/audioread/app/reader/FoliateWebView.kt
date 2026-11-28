package com.audioread.app.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    val pageTotal: Int = 0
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
    private val onExternalLinkCallback: (String) -> Unit = {}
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
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FoliateWebView(
    epubUrl: String,
    initialCfi: String?,
    settings: ReaderWebSettings,
    controller: FoliateController,
    reloadNonce: Int = 0,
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
    onWebViewDetached: () -> Unit = {},
    onRenderProcessCrashed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var loadedBookKey by remember { mutableStateOf<String?>(null) }
    var bridgeInitialized by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val bridge = remember(controller) {
        FoliateBridge(
            onBridgeReadyCallback = {
                controller.markBridgeReady()
                bridgeInitialized = true
            },
            onBookReadyCallback = onBookReady,
            onTocLoadedCallback = onTocLoaded,
            onRelocateCallback = onRelocate,
            onCenterTapCallback = onCenterTap,
            onErrorCallback = onError,
            onBookMetadataCallback = onBookMetadata,
            onAutoScrollStoppedCallback = onAutoScrollStopped,
            onFootnoteClickedCallback = onFootnoteClicked,
            onLoadErrorCallback = onLoadError,
            onExternalLinkCallback = onExternalLink
        )
    }

    val requestedBookKey = "$epubUrl#$reloadNonce"
    LaunchedEffect(requestedBookKey, bridgeInitialized) {
        if (bridgeInitialized && epubUrl.isNotBlank() && loadedBookKey != requestedBookKey) {
            loadedBookKey = requestedBookKey
            controller.openBook(epubUrl, initialCfi, settings)
        }
    }

    LaunchedEffect(settings, bridgeInitialized) {
        if (bridgeInitialized && loadedBookKey != null) {
            controller.applySettings(settings)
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
                onExternalLink = { url -> mainHandler.post { onExternalLink(url) } },
                onRenderProcessGoneCallback = {
                    mainHandler.post {
                        controller.webView = null
                        controller.isBridgeReady = false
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
            onWebViewDetached()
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

    return WebView(context).apply {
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
