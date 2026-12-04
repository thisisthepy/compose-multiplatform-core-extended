package org.thisisthepy.compose.window

/**
 * Makes the operating system's webview for one window (WKWebView, WebView2, WebKitGTK), to be
 * placed in a native view slot with [NativeViews.attach]. A webview is one widget inside a
 * native window; no application UI is built out of one (extended/window/docs/webview-host.md).
 *
 * Nothing is loaded until the first [create]. Every call and every callback is on the thread
 * that pumps the window, as with [NativeViews].
 */
interface WebViewHost {
    /** Whether this system has a usable webview now. */
    val availability: WebViewAvailability

    /**
     * Starts making a webview for [config]. The view arrives in [WebViewListener.onReady], or
     * [WebViewListener.onFailed] says why not, always after this returns: creation is
     * asynchronous on Windows, and every backend reports the same way.
     */
    fun create(config: WebViewConfig, listener: WebViewListener): WebView
}

sealed interface WebViewAvailability {
    data object Available : WebViewAvailability

    /** [reason] names what is missing, such as the WebView2 runtime or libwebkit2gtk-4.1. */
    data class Unavailable(val reason: String) : WebViewAvailability
}

/**
 * What a webview starts with. [url] or [html] is loaded first; neither loads `about:blank`.
 *
 * [schemes] answers requests for custom schemes (`app://…`) by scheme name, without the colon.
 * [documentStartScripts] run in the main frame before the page's own scripts. [profileDirectory]
 * keeps cookies and storage between runs; null keeps them for this webview only.
 * [allowedOrigins] names the pages that talk to the host, [folder] serves local files
 * (extended/window/docs/webview-host.md §8).
 */
data class WebViewConfig(
    val url: String? = null,
    val html: String? = null,
    val baseUrl: String? = null,
    val schemes: Map<String, WebResourceHandler> = emptyMap(),
    val documentStartScripts: List<String> = emptyList(),
    val profileDirectory: String? = null,
    val devTools: Boolean = false,
    val userAgentSuffix: String? = null,
    /**
     * Windows only: the folder of a Fixed Version WebView2 runtime the application ships. Null
     * takes the installed Evergreen runtime. A folder without a runtime fails creation through
     * [WebViewListener.onFailed], never inside [WebViewHost.create]. Ignored elsewhere, where the
     * webview is the system's.
     */
    val runtimeDirectory: String? = null,
    /**
     * The origins whose pages talk to the host: a message from any other page never reaches
     * [WebViewListener.onMessage], and [WebView.postMessage] sends it nothing. Each is
     * `scheme://host[:port]` as [WebViewOrigins.originOf] writes it (`https://ide.example`,
     * `app://probe`), with no path and no wildcard. Null takes the application's own origins:
     * the custom schemes, the [folder]'s, and every URL the application loads. A set is the
     * whole list, those included.
     */
    val allowedOrigins: Set<String>? = null,
    /** A local folder served at a custom origin; null serves none. Never as `file://` URLs. */
    val folder: WebViewFolder? = null,
) {
    init {
        require(url == null || html == null) { "url or html, not both" }
        for (scheme in schemes.keys) {
            require(isCustomScheme(scheme)) { "\"$scheme\" is not a scheme a webview lets an application answer" }
        }
        for (origin in allowedOrigins.orEmpty()) {
            require(WebViewOrigins.isOrigin(origin)) {
                "\"$origin\" is not an origin: write it as scheme://host[:port], lower case, with no path or default port" +
                    (WebViewOrigins.originOf(origin)?.let { " (\"$it\")" } ?: "")
            }
        }
        if (folder != null) {
            require(folder.scheme !in schemes) { "\"${folder.scheme}\" is the folder's scheme and a handler's: give it one of them" }
        }
    }
}

/**
 * A folder of local files served at [origin], `scheme://host` of a custom scheme
 * (extended/window/docs/webview-host.md §8.2): `origin/a/b.html` is the file `a/b.html` under
 * [path], and a path ending in `/` is that folder's `index.html`. Only files under the folder are
 * served, only to GET; anything else, a folder among them, is 404, so there is no listing.
 */
data class WebViewFolder(val path: String, val origin: String) {
    init {
        require(path.isNotEmpty()) { "the folder has no path" }
        require(WebViewOrigins.isOrigin(origin) && isCustomScheme(origin.substringBefore("://"))) {
            "\"$origin\" is not the origin of a custom scheme, scheme://host with no path, such as site://app"
        }
    }

    /** The custom scheme the folder is served with. */
    val scheme: String get() = origin.substringBefore("://")

    /**
     * The file under [path] that [url] names, or null for none: another origin, or a path part
     * that is empty, `.` or `..`, or that holds `/`, `\`, `:` or a control character once
     * percent-decoded (nothing above the folder, no alternate data stream or device). The query
     * and fragment are ignored. Whether the file is there, and a regular file, is the backend's
     * to find when it reads it.
     */
    fun fileFor(url: String): String? {
        if (WebViewOrigins.originOf(url) != origin) return null
        val afterScheme = url.indexOf("://") + 3
        val pathStart = url.indexOfAny(charArrayOf('/', '?', '#'), afterScheme).let { if (it < 0) url.length else it }
        var urlPath = url.substring(pathStart).substringBefore('#').substringBefore('?')
        if (urlPath.isEmpty() || urlPath.endsWith('/')) urlPath += "index.html"
        val parts = urlPath.removePrefix("/").split('/').map { percentDecoded(it) ?: return null }
        for (part in parts) {
            if (part.isEmpty() || part == "." || part == ".." ||
                part.any { it == '/' || it == '\\' || it == ':' || it < ' ' || it == '\u007f' }
            ) {
                return null
            }
        }
        return path.trimEnd('/', '\\') + "/" + parts.joinToString("/")
    }

    companion object {
        /** The `Content-Type` of a file by its extension; `application/octet-stream` for one not known. */
        fun contentTypeOf(file: String): String {
            val name = file.substringAfterLast('/').substringAfterLast('\\')
            val extension = if ('.' in name) name.substringAfterLast('.').lowercase() else ""
            return contentTypes[extension] ?: "application/octet-stream"
        }

        private val contentTypes = mapOf(
            "html" to "text/html; charset=utf-8",
            "htm" to "text/html; charset=utf-8",
            "css" to "text/css; charset=utf-8",
            "js" to "text/javascript; charset=utf-8",
            "mjs" to "text/javascript; charset=utf-8",
            "json" to "application/json",
            "map" to "application/json",
            "txt" to "text/plain; charset=utf-8",
            "xml" to "application/xml",
            "svg" to "image/svg+xml",
            "png" to "image/png",
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "gif" to "image/gif",
            "webp" to "image/webp",
            "avif" to "image/avif",
            "ico" to "image/x-icon",
            "wasm" to "application/wasm",
            "woff" to "font/woff",
            "woff2" to "font/woff2",
            "ttf" to "font/ttf",
            "otf" to "font/otf",
            "mp3" to "audio/mpeg",
            "wav" to "audio/wav",
            "ogg" to "audio/ogg",
            "mp4" to "video/mp4",
            "webm" to "video/webm",
            "pdf" to "application/pdf",
        )

        /** [text] with its `%XX` escapes decoded as UTF-8; null for a broken escape or bytes that are not UTF-8. */
        private fun percentDecoded(text: String): String? {
            if ('%' !in text) return text
            val out = ArrayList<Byte>(text.length)
            var i = 0
            while (i < text.length) {
                if (text[i] == '%') {
                    if (i + 2 >= text.length) return null
                    val high = text[i + 1].digitToIntOrNull(16) ?: return null
                    val low = text[i + 2].digitToIntOrNull(16) ?: return null
                    out += ((high shl 4) or low).toByte()
                    i += 3
                } else {
                    val next = text.indexOf('%', i).let { if (it < 0) text.length else it }
                    text.substring(i, next).encodeToByteArray().forEach { out += it }
                    i = next
                }
            }
            return try {
                out.toByteArray().decodeToString(throwOnInvalidSequence = true)
            } catch (e: CharacterCodingException) {
                null
            }
        }
    }
}

interface WebView {
    /** The view to attach with [NativeViews.attach]: an `NSView*`, `HWND` or X window id. 0 until ready. */
    val handle: Long

    fun loadUrl(url: String)

    fun loadHtml(html: String, baseUrl: String? = null)

    fun reload()

    fun stop()

    fun goBack()

    fun goForward()

    /**
     * Runs [script] in the main frame. The result is the JSON of the script's completion value
     * ("null" for none); a value JSON cannot hold, a Promise or a thrown error is a failure.
     */
    fun evaluateJavaScript(script: String, onResult: (Result<String>) -> Unit)

    /**
     * Sends [json], one JSON text, to the page. It arrives as a `message` event on
     * `window.darkpyonix` with the parsed value as `data`. Nothing is sent to a page whose
     * origin is not the application's own ([WebViewOrigins]).
     */
    fun postMessage(json: String)

    fun setZoom(factor: Double)

    /** Gives the page keyboard focus: its first element for [WebFocusDirection.Next], last for Previous. */
    fun focus(direction: WebFocusDirection = WebFocusDirection.Programmatic)

    /** Takes the view down; the caller detaches it from [NativeViews] first. Calls after this do nothing. */
    fun destroy()
}

enum class WebFocusDirection { Next, Previous, Programmatic }

enum class NavigationDecision { Allow, Deny }

interface WebViewListener {
    fun onReady(view: WebView) {}

    fun onFailed(reason: String) {}

    /** Asked before every navigation, synchronously. */
    fun onNavigationStarting(url: String, isMainFrame: Boolean, userInitiated: Boolean): NavigationDecision =
        NavigationDecision.Allow

    /** A page asked for a new window (`window.open`, `target=_blank`). No webview opens one itself. */
    fun onNewWindowRequested(url: String) {}

    fun onLoadFinished(url: String, success: Boolean) {}

    fun onTitleChanged(title: String) {}

    /** [json] from `window.darkpyonix.postMessage(value)` in a page of the application's own origin. */
    fun onMessage(json: String) {}

    /** Tab went past the page's last focusable element, or Shift+Tab past its first. */
    fun onFocusLeaving(direction: WebFocusDirection) {}

    /** The web content process ended; the view shows nothing until it is loaded again. */
    fun onProcessGone(reason: String) {}
}

/**
 * Answers requests for one custom scheme. The answer may come later and from any thread: the
 * handler keeps [reply] and calls it once, when it has the bytes. A request the page gave up
 * on (it navigated away, the view was destroyed) calls [WebResourceRequest.onCancelled], and a
 * reply after that is ignored.
 */
fun interface WebResourceHandler {
    fun handle(request: WebResourceRequest, reply: WebResourceReply)
}

class WebResourceRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: ByteArray?,
) {
    /** Called on the window's thread when the page stops waiting before the reply. */
    var onCancelled: (() -> Unit)? = null
}

/** Called once, from any thread; the backend carries the answer to the view's thread. Later calls are ignored. */
interface WebResourceReply {
    fun respond(status: Int, headers: Map<String, String>, body: ByteArray)

    /** Answers with a network error. */
    fun fail()
}

/**
 * Schemes a webview hands to its page itself, which no handler may take: WebKit refuses to
 * register them, and WebView2 and WebKitGTK would shadow the web with them.
 */
private val reservedSchemes = setOf(
    "http", "https", "file", "ftp", "data", "blob", "about", "javascript", "ws", "wss", "mailto",
    "webkit", "edge", "chrome", "devtools", "view-source", "resource",
)

/** A scheme name ([RFC 3986](https://www.rfc-editor.org/rfc/rfc3986#section-3.1), lower case) that is not reserved. */
fun isCustomScheme(scheme: String): Boolean =
    scheme.isNotEmpty() &&
        scheme[0] in 'a'..'z' &&
        scheme.all { it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '-' || it == '.' } &&
        scheme !in reservedSchemes
