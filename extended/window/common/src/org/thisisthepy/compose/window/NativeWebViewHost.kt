package org.thisisthepy.compose.window


/** What one view says, as a backend's C reports it (`dxc_webview_event`). */
data class NativeWebViewEvent(
    val kind: Int,
    val success: Boolean = false,
    val id: Long = 0,
    val handle: Long = 0,
    val url: String? = null,
    val text: String? = null,
    val method: String? = null,
    val headers: String? = null,
    val body: ByteArray? = null,
) {
    companion object {
        const val READY = 1
        const val FAILED = 2
        const val NEW_WINDOW = 3
        const val LOAD_FINISHED = 4
        const val TITLE_CHANGED = 5
        const val BRIDGE = 6
        const val FOCUS_LEAVING = 7
        const val PROCESS_GONE = 8
        const val RESOURCE = 9
        const val RESOURCE_CANCELLED = 10
        const val SCRIPT_RESULT = 11
        const val RESOURCE_DONE = 12
    }
}

/** Where a view's events go: every call on the window's thread. */
interface NativeWebViewSink {
    fun event(event: NativeWebViewEvent)

    /** True lets the navigation go on. */
    fun navigationStarting(url: String, mainFrame: Boolean, userInitiated: Boolean): Boolean
}

/** What a view is made with, as `dxc_webview_config` takes it. */
data class NativeWebViewSettings(
    val profileDirectory: String?,
    val schemes: List<String>,
    val scripts: List<String>,
    val devTools: Boolean,
    val userAgentSuffix: String?,
    /** Windows: a Fixed Version runtime's folder, or null for the installed one. Ignored elsewhere. */
    val runtimeDirectory: String? = null,
)

/** One view of a backend's C (`dxc_webview_*`), or a test's own. */
interface NativeWebViewCalls {
    fun navigate(url: String)
    fun loadHtml(html: String, baseUrl: String?)
    fun reload()
    fun stop()
    fun goBack()
    fun goForward()
    fun source(): String?
    fun evaluate(script: String, id: Long)
    fun setZoom(factor: Double)

    /** 0 programmatic, 1 the first element, 2 the last. */
    fun focus(direction: Int)

    /** From any thread. */
    fun respond(id: Long, status: Int, headers: String, body: ByteArray)

    /**
     * Answers [id] with the file at [path] (a [WebViewFolder]'s), read by the system's C
     * (`dxc_webview_respond_file`): its bytes with [status] and [headers], or 404 with no body
     * when [path] is not a regular file. From any thread.
     */
    fun respondFile(id: Long, status: Int, headers: String, path: String)

    /** From any thread. */
    fun fail(id: Long)
    fun destroy()
}

/** What [NativeWebViewHost] asks of a system's webview: its C through cinterop, or a test's own. */
interface NativeWebViewBackend {
    /** True with the runtime's version, or false with why there is none. */
    fun available(): Pair<Boolean, String>

    /** Null where [parent] is not a window. */
    fun create(parent: Long, settings: NativeWebViewSettings, sink: NativeWebViewSink): NativeWebViewCalls?
}

/**
 * A [WebViewHost] over the C contract every backend speaks (`dxc_webview.h`: WebView2,
 * WKWebView and WebKitGTK): the events it reports become [WebViewListener] calls, and the
 * bridge script, the origins and the custom-scheme requests are kept here, once for every
 * system. Each system's module gives it the [backend] over its C (through cinterop on
 * Kotlin/Native, through graalvm-webview's calls in the native image) and [post], the function
 * its bridge script hands a string to the host with.
 */
open class NativeWebViewHost(
    private val parentHandle: Long,
    private val backend: NativeWebViewBackend,
    private val post: String,
) : WebViewHost {
    override val availability: WebViewAvailability
        get() {
            val (ok, text) = backend.available()
            return if (ok) WebViewAvailability.Available else WebViewAvailability.Unavailable(text)
        }

    override fun create(config: WebViewConfig, listener: WebViewListener): WebView {
        val view = NativeWebView(config, listener)
        val settings = NativeWebViewSettings(
            profileDirectory = config.profileDirectory,
            schemes = config.schemes.keys.toList() + listOfNotNull(config.folder?.scheme),
            scripts = listOf(WebViewBridge.documentStartScript(post)) + config.documentStartScripts,
            devTools = config.devTools,
            userAgentSuffix = config.userAgentSuffix,
            runtimeDirectory = config.runtimeDirectory,
        )
        view.native = requireNotNull(backend.create(parentHandle, settings, view)) {
            "$parentHandle is not a window, or the system has no webview: the host is made with the window's " +
                "NativeViews.parentHandle, after availability says Available"
        }
        return view
    }
}

class NativeWebView internal constructor(
    private val config: WebViewConfig,
    private val listener: WebViewListener,
) : WebView, NativeWebViewSink {
    internal var native: NativeWebViewCalls? = null
    private val origins = WebViewOrigins(config.schemes.keys + listOfNotNull(config.folder?.scheme), config.allowedOrigins)
    private var destroyed = false
    private var hostHandle = 0L
    private var nextScript = 0L
    private val scripts = mutableMapOf<Long, (Result<String>) -> Unit>()

    /** The custom-scheme requests the C still waits on, by id. */
    private val requests = mutableMapOf<Long, WebResourceRequest>()

    /** The last focus asked for while Creating, done once Ready. */
    private var wantedFocus: WebFocusDirection? = null

    override var state: WebViewState = WebViewState.Creating
        private set

    override val handle: Long get() = if (state == WebViewState.Ready) hostHandle else 0L

    /** The C's view while Ready, which is when calls reach it. */
    private val live: NativeWebViewCalls? get() = native?.takeIf { state == WebViewState.Ready }

    override fun event(event: NativeWebViewEvent) {
        if (destroyed) return
        if (state == WebViewState.Gone) {
            // Nothing reaches the listener any more; the C still settles its requests.
            when (event.kind) {
                NativeWebViewEvent.RESOURCE -> native?.fail(event.id)
                NativeWebViewEvent.RESOURCE_CANCELLED -> requests.remove(event.id)?.onCancelled?.invoke()
                NativeWebViewEvent.RESOURCE_DONE -> requests.remove(event.id)
            }
            return
        }
        when (event.kind) {
            NativeWebViewEvent.READY -> {
                if (state != WebViewState.Creating) return
                hostHandle = event.handle
                state = WebViewState.Ready
                listener.onStateChanged(WebViewState.Ready)
                listener.onReady(this)
                // The listener may have destroyed the view.
                if (state != WebViewState.Ready) return
                when {
                    config.url != null -> loadUrl(config.url!!)
                    config.html != null -> loadHtml(config.html!!, config.baseUrl)
                }
                // After onReady, where the widget attached the view, so the system can focus it.
                wantedFocus?.let {
                    wantedFocus = null
                    focus(it)
                }
            }
            NativeWebViewEvent.FAILED -> {
                if (state != WebViewState.Creating) return
                val reason = event.text ?: "the webview failed"
                gone()
                listener.onStateChanged(WebViewState.Gone)
                listener.onFailed(reason)
            }
            NativeWebViewEvent.NEW_WINDOW -> listener.onNewWindowRequested(event.url ?: "")
            NativeWebViewEvent.LOAD_FINISHED -> listener.onLoadFinished(event.url ?: "", event.success)
            NativeWebViewEvent.TITLE_CHANGED -> listener.onTitleChanged(event.text ?: "")
            NativeWebViewEvent.BRIDGE -> bridge(event.url, event.text ?: return)
            NativeWebViewEvent.FOCUS_LEAVING ->
                listener.onFocusLeaving(if (event.success) WebFocusDirection.Next else WebFocusDirection.Previous)
            NativeWebViewEvent.PROCESS_GONE -> {
                if (state != WebViewState.Ready) return
                val reason = event.text ?: "a webview process ended"
                val waiting = gone()
                listener.onStateChanged(WebViewState.Gone)
                listener.onProcessGone(reason)
                // A script still running fails now; the system's late answer, if any, is dropped.
                for (onResult in waiting) onResult(Result.failure(IllegalStateException(reason)))
            }
            NativeWebViewEvent.RESOURCE -> resource(event)
            NativeWebViewEvent.RESOURCE_CANCELLED -> requests.remove(event.id)?.onCancelled?.invoke()
            NativeWebViewEvent.RESOURCE_DONE -> requests.remove(event.id)
            NativeWebViewEvent.SCRIPT_RESULT -> scripts.remove(event.id)?.invoke(
                if (event.success) Result.success(event.text ?: "null")
                else Result.failure(IllegalStateException(event.text ?: "the script failed")),
            )
        }
    }

    override fun navigationStarting(url: String, mainFrame: Boolean, userInitiated: Boolean): Boolean = when {
        destroyed -> true
        // Nothing loads in a view that is gone, and the listener is not asked.
        state == WebViewState.Gone -> false
        else -> listener.onNavigationStarting(url, mainFrame, userInitiated) == NavigationDecision.Allow
    }

    /** Makes the view Gone; answers the scripts that were still running, for the caller to fail. */
    private fun gone(): List<(Result<String>) -> Unit> {
        state = WebViewState.Gone
        wantedFocus = null
        val waiting = scripts.values.toList()
        scripts.clear()
        return waiting
    }

    private fun bridge(url: String?, raw: String) {
        when (val message = BridgeMessage.parse(raw)) {
            // Title and focus are any page's; a message only the application's own page's.
            is BridgeMessage.Title -> listener.onTitleChanged(message.title)
            is BridgeMessage.FocusLeaving -> listener.onFocusLeaving(message.direction)
            is BridgeMessage.Message -> if (origins.isOwn(url)) listener.onMessage(message.json)
            null -> Unit
        }
    }

    private fun resource(event: NativeWebViewEvent) {
        val view = native ?: return
        val url = event.url ?: ""
        val scheme = url.substringBefore(':').lowercase()
        val folder = config.folder
        if (folder != null && scheme == folder.scheme) {
            val file = folder.fileFor(url)
            when {
                !(event.method ?: "GET").equals("GET", ignoreCase = true) -> view.respond(event.id, 405, "Allow: GET", ByteArray(0))
                file == null -> view.respond(event.id, 404, "", ByteArray(0))
                else -> view.respondFile(event.id, 200, "Content-Type: ${WebViewFolder.contentTypeOf(file)}", file)
            }
            return
        }
        val handler = config.schemes[scheme]
        if (handler == null) {
            view.fail(event.id)
            return
        }
        val request = WebResourceRequest(
            url = url,
            method = event.method ?: "GET",
            headers = parseWebViewHeaders(event.headers),
            body = event.body,
        )
        requests[event.id] = request
        val id = event.id
        handler.handle(
            request,
            object : WebResourceReply {
                // The C takes the answer from any thread, once, and drops it after a cancel.
                override fun respond(status: Int, headers: Map<String, String>, body: ByteArray) =
                    view.respond(id, status, formatWebViewHeaders(headers), body)

                override fun fail() = view.fail(id)
            },
        )
    }

    override fun loadUrl(url: String) {
        val view = live ?: return
        origins.loadedByApplication(url)
        view.navigate(url)
    }

    override fun loadHtml(html: String, baseUrl: String?) {
        val view = live ?: return
        origins.loadedByApplication(baseUrl)
        view.loadHtml(html, baseUrl)
    }

    override fun reload() {
        live?.reload()
    }

    override fun stop() {
        live?.stop()
    }

    override fun goBack() {
        live?.goBack()
    }

    override fun goForward() {
        live?.goForward()
    }

    override fun evaluateJavaScript(script: String, onResult: (Result<String>) -> Unit) {
        val view = live
        if (view == null) {
            val why = if (state == WebViewState.Creating) "the webview is not ready yet" else "the webview is gone"
            onResult(Result.failure(IllegalStateException(why)))
            return
        }
        val id = ++nextScript
        scripts[id] = onResult
        view.evaluate(script, id)
    }

    override fun postMessage(json: String) {
        val view = live ?: return
        if (!origins.isOwn(view.source())) return
        view.evaluate(WebViewBridge.deliverScript(json), 0)
    }

    override fun setZoom(factor: Double) {
        live?.setZoom(factor)
    }

    override fun focus(direction: WebFocusDirection) {
        if (state == WebViewState.Creating) {
            wantedFocus = direction
            return
        }
        val view = live ?: return
        view.focus(
            when (direction) {
                WebFocusDirection.Programmatic -> 0
                WebFocusDirection.Next -> 1
                WebFocusDirection.Previous -> 2
            },
        )
        // The system gives the view the keyboard; the bridge script puts it on the page's first
        // or last element, the same way on every system.
        WebViewBridge.focusScript(direction)?.let { view.evaluate(it, 0) }
    }

    override fun destroy() {
        val view = native ?: return
        // Requests still waiting are cancelled by the C, and reported here, before it returns.
        view.destroy()
        destroyed = true
        state = WebViewState.Gone
        wantedFocus = null
        native = null
        scripts.clear()
        requests.clear()
    }
}

/** "Name: value" lines joined by "\n", as the C writes them, to a map; a repeated name keeps its last value. */
fun parseWebViewHeaders(lines: String?): Map<String, String> {
    if (lines.isNullOrEmpty()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for (line in lines.split('\n')) {
        val colon = line.indexOf(':')
        if (colon <= 0) continue
        out[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
    }
    return out
}

/** A header map to the C's lines; a name or value with a line break in it is dropped, so no header is made up. */
fun formatWebViewHeaders(headers: Map<String, String>): String =
    headers.entries
        .filter { (k, v) -> k.isNotEmpty() && ':' !in k && k.none { it == '\n' || it == '\r' } && v.none { it == '\n' || it == '\r' } }
        .joinToString("\n") { (k, v) -> "$k: $v" }
