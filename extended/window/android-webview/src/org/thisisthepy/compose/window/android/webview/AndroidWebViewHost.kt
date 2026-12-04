package org.thisisthepy.compose.window.android.webview

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ProfileStore
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.thisisthepy.compose.window.NativeWebViewBackend
import org.thisisthepy.compose.window.NativeWebViewCalls
import org.thisisthepy.compose.window.NativeWebViewEvent
import org.thisisthepy.compose.window.NativeWebViewHost
import org.thisisthepy.compose.window.NativeWebViewSettings
import org.thisisthepy.compose.window.NativeWebViewSink
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong

/**
 * The [org.thisisthepy.compose.window.WebViewHost] of Android: an `android.webkit.WebView` made
 * with [context], under common's [NativeWebViewHost] as every system's webview is. A view's
 * handle is a number; [viewOf] gives the `View` for it, which the renderer places in its view
 * tree (`AndroidView`). Every call is made on the main thread.
 */
class AndroidWebViewHost internal constructor(private val backend: AndroidWebViewBackend) :
    NativeWebViewHost(parentHandle = 0, backend = backend, post = POST) {
    constructor(context: Context) : this(AndroidWebViewBackend(context.applicationContext ?: context, context))

    /** The `WebView` of [handle] (`WebView.handle` after `onReady`), or null once it is destroyed. */
    fun viewOf(handle: Long): View? = backend.views[handle]

    internal companion object {
        /** How the bridge script hands a string to the host: the web message listener's object. */
        const val POST = "s => darkpyonixHost.postMessage(s)"
    }
}

/** What a WebView on this device can do of what the host needs, by androidx.webkit's features. */
internal val requiredFeatures = listOf(
    WebViewFeature.DOCUMENT_START_SCRIPT,
    WebViewFeature.WEB_MESSAGE_LISTENER,
)

/** A script wrapped so that a thrown error comes back as a marked value, which `evaluateJavascript` cannot say. */
internal fun scriptReportingErrors(script: String): String =
    "try {\n$script\n} catch (e) { ({ \"$ERROR_MARK\": String(e) }) }"

/** The JSON of an error a [scriptReportingErrors] script caught, as its message, or null for a value. */
internal fun caughtError(json: String?): String? {
    if (json == null || !json.startsWith("{\"$ERROR_MARK\":")) return null
    return json.substringAfter(":").trim().removeSuffix("}").trim().removeSurrounding("\"")
}

internal const val ERROR_MARK = "dxcScriptError"

/**
 * Android's WebView treats a custom scheme as no web origin: a page on `app://probe/` has the
 * origin `app://`, and `fetch()` refuses the scheme outright. So a custom scheme is served from
 * an https host under `.localhost`, which the WebView never asks the network for (it is
 * answered in shouldInterceptRequest): `app://probe/x` is `https://probe.app.localhost/x` to the
 * WebView, and every URL the backend reports is turned back, so a handler and common's layer see
 * `app://` on Android as on every system. A page sees the https form, and reaches its own
 * scheme with relative URLs.
 */
internal class SchemeHosts(private val schemes: Set<String>) {
    /** The URL the WebView loads for [url]: the https form of a custom scheme's, any other as it is. */
    fun toWebView(url: String): String {
        val colon = url.indexOf("://")
        if (colon <= 0) return url
        val scheme = url.substring(0, colon).lowercase()
        if (scheme !in schemes) return url
        val rest = url.substring(colon + 3)
        val end = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, end)
        val host = if (authority.isEmpty()) "$scheme.$LOCALHOST" else "$authority.$scheme.$LOCALHOST"
        return "https://$host" + rest.substring(end).ifEmpty { "/" }
    }

    /** The URL the caller knows for [url], as the WebView reports it: a custom scheme's for its https form. */
    fun fromWebView(url: String): String {
        if (!url.startsWith("https://")) return url
        val rest = url.substring("https://".length)
        val end = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
        val host = rest.substring(0, end).lowercase()
        if (!host.endsWith(".$LOCALHOST")) return url
        val labels = host.removeSuffix(".$LOCALHOST")
        val scheme = labels.substringAfterLast('.')
        if (scheme !in schemes) return url
        val authority = if ('.' in labels) labels.substringBeforeLast('.') else ""
        val path = rest.substring(end)
        return "$scheme://$authority" + if (authority.isEmpty() && path == "/") "" else path
    }

    /** The scheme a WebView URL is the https form of, or null for any other URL. */
    fun schemeOf(url: String): String? {
        val back = fromWebView(url)
        return if (back == url) null else back.substringBefore("://")
    }

    private companion object {
        const val LOCALHOST = "localhost"
    }
}

/** [NativeWebViewBackend] over `android.webkit.WebView`. */
internal class AndroidWebViewBackend(private val appContext: Context, private val viewContext: Context) :
    NativeWebViewBackend {
    val views = HashMap<Long, WebView>()
    private val nextHandle = AtomicLong(0)

    override fun available(): Pair<Boolean, String> {
        val webView = try {
            WebViewCompat.getCurrentWebViewPackage(appContext)
        } catch (t: Throwable) {
            null
        } ?: return false to "no WebView is installed"
        val missing = requiredFeatures.filterNot { WebViewFeature.isFeatureSupported(it) }
        if (missing.isNotEmpty()) {
            return false to "the WebView ${webView.versionName} lacks ${missing.joinToString()}"
        }
        return true to "${webView.packageName} ${webView.versionName}"
    }

    override fun create(parent: Long, settings: NativeWebViewSettings, sink: NativeWebViewSink): NativeWebViewCalls? {
        if (!available().first) return null
        val handle = nextHandle.incrementAndGet()
        val view = AndroidView(handle, viewContext, settings, sink, this)
        views[handle] = view.webView
        // Ready always comes after create returns, as on every system.
        Handler(Looper.getMainLooper()).post { view.announce() }
        return view
    }
}

/** One WebView and the requests it waits on. */
@SuppressLint("SetJavaScriptEnabled")
private class AndroidView(
    private val handle: Long,
    context: Context,
    private val settings: NativeWebViewSettings,
    private val sink: NativeWebViewSink,
    private val backend: AndroidWebViewBackend,
) : NativeWebViewCalls {
    val webView = WebView(context)
    private val main = Handler(Looper.getMainLooper())
    private var dead = false
    private var loadFailed = false
    private var zoom = 1.0

    /** A custom-scheme request a WebView worker thread is waiting on. */
    private class Waiting(val id: Long) {
        val done = CountDownLatch(1)

        @Volatile
        var response: WebResourceResponse? = null
    }

    private val pending = HashMap<Long, Waiting>()
    private val lock = Any()
    /** The throwaway WebViews new windows were handed, until each is let go; main thread only. */
    private val popups = Throwaways<WebView> {
        it.stopLoading()
        it.destroy()
    }
    private val hosts = SchemeHosts(settings.schemes.map { it.lowercase() }.toSet())

    init {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.setSupportMultipleWindows(true)
        // Without it a script's window.open() with no gesture never reaches onCreateWindow.
        webView.settings.javaScriptCanOpenWindowsAutomatically = true
        webView.settings.allowFileAccess = false
        settings.userAgentSuffix?.let { webView.settings.userAgentString = "${webView.settings.userAgentString} $it" }
        WebView.setWebContentsDebuggingEnabled(settings.devTools)
        settings.profileDirectory?.let { name ->
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getOrCreateProfile(name)
                WebViewCompat.setProfile(webView, name)
            }
        }
        for (script in settings.scripts) {
            WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
        }
        WebViewCompat.addWebMessageListener(webView, "darkpyonixHost", setOf("*")) {
                _: WebView, message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, _: JavaScriptReplyProxy ->
            // Only the main frame's, with the origin it came from, which common checks.
            if (isMainFrame) emit(NativeWebViewEvent.BRIDGE, url = hosts.fromWebView(sourceOrigin.toString()), text = message.data)
        }
        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()
    }

    fun announce() {
        if (dead) return
        sink.event(NativeWebViewEvent(NativeWebViewEvent.READY, success = true, handle = handle))
    }

    private fun emit(kind: Int, url: String? = null, text: String? = null, success: Boolean = false, id: Long = 0) {
        if (dead) return
        sink.event(NativeWebViewEvent(kind, success = success, id = id, url = url, text = text))
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    /** Every request still waiting is let go (answered as a network error) and reported. */
    private fun cancelPending() {
        val waiting = synchronized(lock) { pending.values.toList().also { pending.clear() } }
        for (request in waiting) {
            request.done.countDown()
            emit(NativeWebViewEvent.RESOURCE_CANCELLED, id = request.id)
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (dead) return true
            val allow = sink.navigationStarting(hosts.fromWebView(request.url.toString()), request.isForMainFrame, request.hasGesture())
            if (allow && request.isForMainFrame) cancelPending()
            return !allow
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            loadFailed = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (!loadFailed) emit(NativeWebViewEvent.LOAD_FINISHED, url = hosts.fromWebView(url ?: ""), success = true)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            loadFailed = true
            emit(NativeWebViewEvent.LOAD_FINISHED, url = hosts.fromWebView(request.url.toString()), success = false)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            emit(
                NativeWebViewEvent.PROCESS_GONE,
                text = if (detail.didCrash()) "the web content process crashed" else "the system ended the web content process",
            )
            // The view is unusable now; the widget destroys it and makes another.
            return true
        }

        // On a WebView worker thread, which waits here for the answer: a reply that never comes is
        // a request that hangs, as in a browser.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (hosts.schemeOf(request.url.toString()) == null) return null
            val id = NEXT_REQUEST.incrementAndGet()
            val waiting = Waiting(id)
            synchronized(lock) { pending[id] = waiting }
            main.post {
                val headers = request.requestHeaders.entries.joinToString("\n") { (k, v) -> "$k: $v" }
                if (dead) {
                    waiting.done.countDown()
                } else {
                    sink.event(
                        NativeWebViewEvent(
                            NativeWebViewEvent.RESOURCE,
                            id = id,
                            url = hosts.fromWebView(request.url.toString()),
                            method = request.method,
                            headers = headers,
                        ),
                    )
                }
            }
            waiting.done.await()
            return waiting.response
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) {
            emit(NativeWebViewEvent.TITLE_CHANGED, text = title ?: "")
        }

        // No window opens. hitTestResult is empty for window.open() and a script's target=_blank,
        // so the page's new window is a throwaway WebView whose first load names the URL; it is
        // reported once, and the WebView stopped and destroyed, never shown. A bare window.open()
        // loads no URL: its throwaway goes after POPUP_WAIT_MS, reporting nothing. Not at its
        // first onPageFinished: a blank page can finish before the real URL is asked for. Any still held go with the host's destroy().
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (dead) return false
            val popup = WebView(view.context)
            val first = PopupUrl()
            popups.add(popup)
            fun caught(url: String?): Boolean {
                val target = first.take(url) ?: return false
                emit(NativeWebViewEvent.NEW_WINDOW, url = hosts.fromWebView(target))
                main.post { popups.drop(popup) }
                return true
            }
            popup.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    caught(request.url.toString()) || popup !in popups

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    caught(url)
                }
            }
            main.postDelayed({ if (!first.taken) popups.drop(popup) }, POPUP_WAIT_MS)
            (resultMsg.obj as WebView.WebViewTransport).webView = popup
            resultMsg.sendToTarget()
            return true
        }
    }

    // A navigation the application starts asks no shouldOverrideUrlLoading, so the requests the
    // page it replaces still waits on are cancelled here.
    override fun navigate(url: String) {
        if (dead) return
        cancelPending()
        webView.loadUrl(hosts.toWebView(url))
    }

    override fun loadHtml(html: String, baseUrl: String?) {
        if (dead) return
        cancelPending()
        webView.loadDataWithBaseURL(baseUrl?.let(hosts::toWebView), html, "text/html", "utf-8", null)
    }

    override fun reload() {
        if (dead) return
        cancelPending()
        webView.reload()
    }

    override fun stop() {
        if (!dead) webView.stopLoading()
    }

    override fun goBack() {
        if (dead || !webView.canGoBack()) return
        cancelPending()
        webView.goBack()
    }

    override fun goForward() {
        if (dead || !webView.canGoForward()) return
        cancelPending()
        webView.goForward()
    }

    override fun source(): String? = if (dead) null else webView.url?.takeIf { it.isNotEmpty() }?.let(hosts::fromWebView)

    override fun evaluate(script: String, id: Long) {
        if (dead) return
        webView.evaluateJavascript(scriptReportingErrors(script)) { json ->
            if (id == 0L || dead) return@evaluateJavascript
            val error = caughtError(json)
            if (error != null) emit(NativeWebViewEvent.SCRIPT_RESULT, text = error, success = false, id = id)
            else emit(NativeWebViewEvent.SCRIPT_RESULT, text = json ?: "null", success = true, id = id)
        }
    }

    override fun setZoom(factor: Double) {
        if (dead || factor <= 0.0) return
        webView.zoomBy((factor / zoom).toFloat().coerceIn(0.01f, 100f))
        zoom = factor
    }

    override fun focus(direction: Int) {
        if (dead) return
        webView.requestFocus(if (direction == 2) View.FOCUS_UP else View.FOCUS_DOWN)
    }

    override fun respond(id: Long, status: Int, headers: String, body: ByteArray) =
        answer(id, status, headers, ByteArrayInputStream(body))

    // The WebView worker that waits for the answer reads the stream; nothing is read here.
    override fun respondFile(id: Long, status: Int, headers: String, path: String) {
        val stream = try {
            File(path).takeIf { it.isFile }?.let { FileInputStream(it) }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
        if (stream == null) answer(id, 404, "", ByteArrayInputStream(ByteArray(0))) else answer(id, status, headers, stream)
    }

    private fun answer(id: Long, status: Int, headers: String, body: InputStream) {
        val waiting = synchronized(lock) { pending.remove(id) } ?: run {
            body.close()
            return
        }
        val fields = headers.split('\n').mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null else line.substring(0, colon).trim() to line.substring(colon + 1).trim()
        }.toMap()
        val type = fields.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
        val mime = type?.substringBefore(';')?.trim() ?: "application/octet-stream"
        val charset = type?.substringAfter("charset=", "")?.trim()?.takeIf { it.isNotEmpty() }
        waiting.response = WebResourceResponse(
            mime,
            charset,
            status,
            reasonPhrase(status),
            fields,
            body,
        )
        waiting.done.countDown()
        onMain { emit(NativeWebViewEvent.RESOURCE_DONE, id = id) }
    }

    override fun fail(id: Long) {
        val waiting = synchronized(lock) { pending.remove(id) } ?: return
        waiting.done.countDown()
        onMain { emit(NativeWebViewEvent.RESOURCE_DONE, id = id) }
    }

    override fun destroy() {
        if (dead) return
        cancelPending()
        dead = true
        popups.dropAll()
        backend.views.remove(handle)
        webView.stopLoading()
        webView.destroy()
    }

    private companion object {
        val NEXT_REQUEST = AtomicLong(0)

        /** How long a throwaway popup waits for a URL before it is let go (a bare window.open()). */
        const val POPUP_WAIT_MS = 1000L
    }
}

/** A new window's URL: the first real one its throwaway WebView loads, taken once. */
internal class PopupUrl {
    var taken = false
        private set

    fun take(url: String?): String? {
        if (taken || url.isNullOrEmpty() || url == "about:blank") return null
        taken = true
        return url
    }
}

/** Things held until let go, each destroyed once: by [drop], or with the rest by [dropAll]. */
internal class Throwaways<T>(private val destroy: (T) -> Unit) {
    private val held = LinkedHashSet<T>()

    fun add(item: T) {
        held += item
    }

    operator fun contains(item: T): Boolean = item in held

    fun drop(item: T) {
        if (held.remove(item)) destroy(item)
    }

    fun dropAll() {
        val all = held.toList()
        held.clear()
        all.forEach(destroy)
    }
}

/** The reason phrase a status needs: WebResourceResponse refuses an empty one. */
internal fun reasonPhrase(status: Int): String = when (status) {
    200 -> "OK"
    201 -> "Created"
    204 -> "No Content"
    301 -> "Moved Permanently"
    302 -> "Found"
    304 -> "Not Modified"
    400 -> "Bad Request"
    403 -> "Forbidden"
    404 -> "Not Found"
    500 -> "Internal Server Error"
    else -> "Status $status"
}
