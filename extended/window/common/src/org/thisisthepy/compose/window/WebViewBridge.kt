package org.thisisthepy.compose.window

/**
 * The page side of a webview that every backend injects the same way, so a page has one API
 * on every system:
 *
 * ```js
 * window.darkpyonix.postMessage(value)                       // page → host: WebViewListener.onMessage
 * window.darkpyonix.addEventListener('message', e => e.data) // host → page: WebView.postMessage
 * ```
 *
 * The script also reports Tab past the page's ends ([WebViewListener.onFocusLeaving]) and
 * focuses the page's first or last element ([WebView.focus]). Every message it sends the host
 * is one string, a tag then its text: [BridgeMessage.parse] reads it.
 */
object WebViewBridge {
    /** The name the script posts through: the WKScriptMessageHandler, the WebKitGTK handler. */
    const val HANDLER_NAME: String = "darkpyonix"

    /**
     * The document-start script for the main frame. [nativePost] is a JavaScript function
     * expression that takes one string and hands it to the host, such as
     * `s => window.webkit.messageHandlers.darkpyonix.postMessage(s)`. With [reportTitle] the
     * script also posts the document's title whenever it changes, for a backend whose webview
     * has no title event Kotlin can reach (WKWebView's is key-value observing).
     */
    fun documentStartScript(nativePost: String, reportTitle: Boolean = false): String = """
(() => {
  if (window.darkpyonix) return;
  const post = ($nativePost);
  const target = new EventTarget();
  const focusable = () => {
    const all = Array.from(document.querySelectorAll(
      'a[href],area[href],button,input,select,textarea,iframe,summary,[tabindex],[contenteditable]:not([contenteditable="false"])'))
      .filter(el => el.tabIndex >= 0 && !el.disabled && !(el.type === 'hidden') && el.getClientRects().length > 0);
    const ordered = all.filter(el => el.tabIndex > 0).sort((a, b) => a.tabIndex - b.tabIndex);
    return ordered.concat(all.filter(el => el.tabIndex === 0));
  };
  document.addEventListener('keydown', e => {
    if (e.key !== 'Tab' || e.altKey || e.ctrlKey || e.metaKey || e.defaultPrevented) return;
    const list = focusable();
    const edge = e.shiftKey ? list[0] : list[list.length - 1];
    if (list.length === 0 || document.activeElement === edge) {
      e.preventDefault();
      post('f' + (e.shiftKey ? 'previous' : 'next'));
    }
  }, true);
  Object.defineProperty(window, 'darkpyonix', { configurable: false, writable: false, value: Object.freeze({
    postMessage: value => post('m' + JSON.stringify(value === undefined ? null : value)),
    addEventListener: (type, listener, options) => target.addEventListener(type, listener, options),
    removeEventListener: (type, listener, options) => target.removeEventListener(type, listener, options),
    __receive: text => target.dispatchEvent(new MessageEvent('message', { data: JSON.parse(text) })),
    __focus: last => {
      const list = focusable();
      const el = last ? list[list.length - 1] : list[0];
      if (el) el.focus(); else if (document.body) { document.body.tabIndex = -1; document.body.focus(); }
    },
  }) });
  if ($reportTitle) {
    let last = null;
    const title = () => { if (document.title !== last) { last = document.title; post('t' + last); } };
    const watch = () => {
      title();
      new MutationObserver(title).observe(document.head || document.documentElement, { subtree: true, childList: true, characterData: true });
    };
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', watch); else watch();
  }
})();
""".trimStart()

    /** The script that delivers [json] to the page's `message` listeners. */
    fun deliverScript(json: String): String =
        "window.darkpyonix && window.darkpyonix.__receive(${jsStringLiteral(json)});"

    /** The script that focuses the page's first element, or its last for [WebFocusDirection.Previous]. */
    fun focusScript(direction: WebFocusDirection): String? = when (direction) {
        WebFocusDirection.Next -> "window.darkpyonix && window.darkpyonix.__focus(false);"
        WebFocusDirection.Previous -> "window.darkpyonix && window.darkpyonix.__focus(true);"
        WebFocusDirection.Programmatic -> null
    }

    /** [text] as a JavaScript string literal, safe to put in any script. */
    fun jsStringLiteral(text: String): String {
        val out = StringBuilder(text.length + 2).append('"')
        for (c in text) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '<', '>', ' ', ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> if (c < ' ') out.append("\\u").append(c.code.toString(16).padStart(4, '0')) else out.append(c)
            }
        }
        return out.append('"').toString()
    }
}

/** One message from the page's script. */
sealed interface BridgeMessage {
    data class Message(val json: String) : BridgeMessage

    data class FocusLeaving(val direction: WebFocusDirection) : BridgeMessage

    /** The document's title changed; sent only by a script made with `reportTitle`. */
    data class Title(val title: String) : BridgeMessage

    companion object {
        /** Reads what the script posted; null for anything it does not send. */
        fun parse(raw: String): BridgeMessage? = when {
            raw.startsWith("m") -> Message(raw.substring(1))
            raw == "fnext" -> FocusLeaving(WebFocusDirection.Next)
            raw == "fprevious" -> FocusLeaving(WebFocusDirection.Previous)
            raw.startsWith("t") -> Title(raw.substring(1))
            else -> null
        }
    }
}

/**
 * The origins whose pages talk to the host through the bridge (docs/webview-host.md §8.1).
 *
 * With [allowed] null, the application's own: the custom [schemes], and the origin of every URL
 * the application loaded (the config's `url` and `baseUrl`, [WebView.loadUrl], [WebView.loadHtml]'s
 * base). A page the user navigated to from there is someone else's: its messages are dropped and
 * nothing is posted to it. With [allowed] a set ([WebViewConfig.allowedOrigins]), exactly those
 * origins, and no other.
 */
class WebViewOrigins(private val schemes: Set<String>, private val allowed: Set<String>? = null) {
    private val loaded = mutableSetOf<String>()

    /** Records that the application loaded [url]. */
    fun loadedByApplication(url: String?) {
        originOf(url)?.let { loaded += it }
    }

    /** Whether a page at [url] talks to the host. */
    fun isOwn(url: String?): Boolean {
        val origin = originOf(url) ?: return false
        if (allowed != null) return origin in allowed
        return origin.substringBefore("://") in schemes || origin in loaded
    }

    companion object {
        /**
         * `scheme://host[:port]` of [url], lower case, with the default port dropped; null for
         * a URL with no host (`about:blank`, `data:`).
         */
        fun originOf(url: String?): String? {
            if (url == null) return null
            val schemeEnd = url.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = url.substring(0, schemeEnd).lowercase()
            val rest = url.substring(schemeEnd + 3)
            var authority = rest.substring(0, rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it })
            authority = authority.substringAfterLast('@').lowercase()
            if (authority.isEmpty()) return null
            val defaultPort = when (scheme) {
                "http", "ws" -> ":80"
                "https", "wss" -> ":443"
                else -> null
            }
            if (defaultPort != null && authority.endsWith(defaultPort)) authority = authority.dropLast(defaultPort.length)
            return "$scheme://$authority"
        }

        /**
         * Whether [text] is an origin as [originOf] writes it, of a host name, an IPv4 or a
         * bracketed IPv6 address and an optional port: `https://ide.example`, `app://probe`. No
         * path, no upper case, no default port, no wildcard.
         */
        fun isOrigin(text: String): Boolean {
            if (originOf(text) != text) return false
            val scheme = text.substringBefore("://")
            if (scheme.isEmpty() || scheme[0] !in 'a'..'z' ||
                !scheme.all { it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '-' || it == '.' }
            ) {
                return false
            }
            val authority = text.substringAfter("://")
            if ('@' in authority) return false
            val host: String
            val port: String?
            if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close < 0) return false
                host = authority.substring(1, close)
                if (host.isEmpty() || !host.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' }) return false
                val rest = authority.substring(close + 1)
                if (rest.isNotEmpty() && !rest.startsWith(":")) return false
                port = rest.removePrefix(":").takeIf { rest.isNotEmpty() }
            } else {
                host = authority.substringBefore(':')
                port = if (':' in authority) authority.substringAfter(':') else null
                if (host.isEmpty() || host.startsWith('.') || host.endsWith('.') || ".." in host ||
                    !host.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' }
                ) {
                    return false
                }
            }
            return port == null || (port.isNotEmpty() && port.length <= 5 && port.all { it in '0'..'9' })
        }
    }
}

/**
 * One custom-scheme request between a backend and its [WebResourceHandler], on the window's
 * thread: it takes the first answer, and none after the page gave up on the request.
 * The backend carries [WebResourceReply] calls from other threads here before calling it.
 */
class WebResourceExchange(
    val request: WebResourceRequest,
    private val respond: (status: Int, headers: Map<String, String>, body: ByteArray) -> Unit,
    private val fail: () -> Unit,
) {
    var isSettled: Boolean = false
        private set

    fun respond(status: Int, headers: Map<String, String>, body: ByteArray) {
        if (isSettled) return
        isSettled = true
        respond.invoke(status, headers, body)
    }

    fun fail() {
        if (isSettled) return
        isSettled = true
        fail.invoke()
    }

    /** The page stopped waiting: the handler hears it once, and a later answer is dropped. */
    fun cancel() {
        if (isSettled) return
        isSettled = true
        request.onCancelled?.invoke()
    }
}
