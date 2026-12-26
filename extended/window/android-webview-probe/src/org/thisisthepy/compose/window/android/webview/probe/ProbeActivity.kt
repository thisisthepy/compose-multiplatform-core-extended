package org.thisisthepy.compose.window.android.webview.probe

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import org.thisisthepy.compose.window.WebResourceHandler
import org.thisisthepy.compose.window.WebResourceReply
import org.thisisthepy.compose.window.WebView as HostWebView
import org.thisisthepy.compose.window.WebViewAvailability
import org.thisisthepy.compose.window.WebViewConfig
import org.thisisthepy.compose.window.WebViewFolder
import org.thisisthepy.compose.window.WebViewListener
import org.thisisthepy.compose.window.NavigationDecision
import org.thisisthepy.compose.window.WebFocusDirection
import org.thisisthepy.compose.window.WebViewState
import org.thisisthepy.compose.window.android.webview.AndroidWebViewHost
import java.io.File

/**
 * The §9 probes of docs/webview-host.md for Android, on the device's WebView: the WebView is
 * found; ready comes after create returns and the handle names a WebView; a page from a base URL
 * posts to the host and has its title; scripts answer as JSON, undefined as null and a thrown
 * error as a failure; the user agent suffix; a custom scheme answered from another thread, once;
 * a request the page gave up on is cancelled; a denied navigation does not happen; window.open
 * from script and a target=_blank link each ask for a new window with their URL and open none, and
 * a bare window.open() opens none and asks for nothing; the state from Creating to Ready to
 * Gone; focus from either direction gives the WebView the keyboard and the page's first or last
 * element; destroy; a page outside the allowed origins does not reach the host and one inside does;
 * a local folder is served at its origin, a folder, a missing file and a path above it answered 404.
 *
 * Each check writes "webview probe: ..." to logcat under DxcWebViewProbe, and the last line is
 * "webview probe: ok" or "webview probe: N failed".
 */
class ProbeActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var failures = 0
    private lateinit var frame: FrameLayout
    private lateinit var host: AndroidWebViewHost
    private var view: HostWebView? = null

    // What the listener heard.
    private val heard = mutableListOf<String>()
    private var ready = false
    private var title = ""
    private var message = ""
    private var loads = 0
    private var cancelled = 0
    private var slow: WebResourceReply? = null
    private var denySuffix = ""
    private val newWindows = mutableListOf<String>()

    private fun log(line: String) = Log.i(TAG, "webview probe: $line")

    private fun check(ok: Boolean, what: String) {
        if (!ok) {
            failures++
            log("FAIL: $what")
        }
    }

    private val listener = object : WebViewListener {
        override fun onReady(view: HostWebView) {
            ready = true
            heard += "ready"
        }

        override fun onFailed(reason: String) {
            heard += "failed $reason"
        }

        override fun onLoadFinished(url: String, success: Boolean) {
            heard += "loaded $url $success"
            if (success) loads++
        }

        override fun onNewWindowRequested(url: String) {
            heard += "new window $url"
            newWindows += url
        }

        override fun onTitleChanged(title: String) {
            this@ProbeActivity.title = title
        }

        override fun onMessage(json: String) {
            message = json
        }

        override fun onNavigationStarting(url: String, isMainFrame: Boolean, userInitiated: Boolean): NavigationDecision =
            if (denySuffix.isNotEmpty() && url.endsWith(denySuffix)) NavigationDecision.Deny else NavigationDecision.Allow
    }

    private val handler = WebResourceHandler { request, reply ->
        when {
            request.url.endsWith("/slow") -> {
                slow = reply
                request.onCancelled = { cancelled++ }
            }
            else -> Thread {
                SystemClock.sleep(200)
                reply.respond(200, mapOf("Content-Type" to "text/html; charset=utf-8"),
                    "<!doctype html><title>Served</title><p id=p>from the handler</p>".encodeToByteArray())
                reply.respond(500, emptyMap(), ByteArray(0)) // dropped: one answer per request
            }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        frame = FrameLayout(this)
        setContentView(frame)
        host = AndroidWebViewHost(this)
        main.post { start() }
    }

    /** Waits on the main thread until [done] or [seconds] pass, then goes on with [next]. */
    private fun waitFor(what: String, seconds: Double = 30.0, done: () -> Boolean, next: () -> Unit) {
        val end = SystemClock.uptimeMillis() + (seconds * 1000).toLong()
        fun poll() {
            when {
                done() -> next()
                SystemClock.uptimeMillis() > end -> {
                    check(false, "timed out waiting for $what; heard $heard")
                    next()
                }
                else -> main.postDelayed(::poll, 50)
            }
        }
        poll()
    }

    private fun eval(script: String, next: (Result<String>) -> Unit) {
        var result: Result<String>? = null
        view!!.evaluateJavaScript(script) { result = it }
        waitFor("the value of $script", done = { result != null }) { next(result ?: Result.failure(Exception("none"))) }
    }

    private fun start() {
        val availability = host.availability
        log("available: $availability")
        if (availability != WebViewAvailability.Available) {
            check(false, "no usable WebView: $availability")
            return finish()
        }
        val page = "<!doctype html><title>First</title><style>html,body{background:#ff0000}</style>" +
            "<script>window.darkpyonix.postMessage('hello');</script>"
        view = host.create(
            WebViewConfig(
                html = page,
                baseUrl = "app://probe/",
                schemes = mapOf("app" to handler),
                userAgentSuffix = "DxcProbe/1",
            ),
            listener,
        )
        check(!ready, "ready inside create")
        check(view!!.handle == 0L, "a handle before ready")
        check(view!!.state == WebViewState.Creating, "the state before ready is ${view!!.state}")
        waitFor("ready", done = { ready }) {
            check(view!!.state == WebViewState.Ready, "the state after ready is ${view!!.state}")
            val webView = host.viewOf(view!!.handle)
            check(webView is WebView, "the handle names no WebView")
            frame.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600))
            waitFor("the first page", done = { loads >= 1 }) { firstPage() }
        }
    }

    private fun firstPage() {
        // What the page sees, for a failure below to be read against.
        eval("JSON.stringify([location.origin, typeof window.darkpyonix, typeof darkpyonixHost])") { seen ->
            log("the page sees origin, bridge, host: $seen")
            firstPageChecks()
        }
    }

    private fun firstPageChecks() {
        waitFor("the page's message", seconds = 10.0, done = { message.isNotEmpty() }) {
            check(message == "\"hello\"", "the page's message: '$message'")
            waitFor("the title", seconds = 10.0, done = { title.isNotEmpty() }) {
                check(title == "First", "the title: '$title'")
                scripts()
            }
        }
    }

    private fun scripts() {
        eval("1+1") { two ->
            check(two.getOrNull() == "2", "1+1 gave $two")
            eval("({a: [1, 'x']})") { obj ->
                check(obj.getOrNull() == "{\"a\":[1,\"x\"]}", "an object gave $obj")
                eval("undefined") { none ->
                    check(none.getOrNull() == "null", "undefined gave $none")
                    eval("navigator.userAgent.endsWith(' DxcProbe/1')") { agent ->
                        check(agent.getOrNull() == "true", "the user agent suffix: $agent")
                        eval("throw new Error('no')") { thrown ->
                            check(thrown.isFailure, "a thrown error gave $thrown")
                            customScheme()
                        }
                    }
                }
            }
        }
    }

    private fun customScheme() {
        val before = loads
        view!!.loadUrl("app://probe/index.html")
        waitFor("the served page", done = { loads > before }) {
            eval("document.getElementById('p').textContent") { text ->
                check(text.getOrNull() == "\"from the handler\"", "the served page says $text")
                cancellation()
            }
        }
    }

    private fun cancellation() {
        // Relative: on Android the page is on the scheme's https host (docs §6.4).
        eval("fetch('slow'); 0") {
            waitFor("the slow request", done = { slow != null }) {
                view!!.loadHtml("<p>elsewhere", "app://other/")
                waitFor("the cancellation", done = { cancelled == 1 }) {
                    slow?.respond(200, emptyMap(), ByteArray(0)) // dropped
                    denied()
                }
            }
        }
    }

    private fun denied() {
        denySuffix = "/denied"
        eval("location.href = 'denied'; 0") {
            main.postDelayed({
                eval("location.pathname") { path ->
                    check(path.getOrNull() == "\"/\"", "after a denied navigation the page is at $path")
                    windowOpen()
                }
            }, 1000)
        }
    }

    /** window.open() from script, with no gesture: the URL is asked for and no window opens. */
    private fun windowOpen() {
        eval("window.open('https://example.test/x'); 0") {
            waitFor("the new window from window.open", seconds = 10.0, done = { newWindows.isNotEmpty() }) {
                main.postDelayed({
                    check(newWindows == listOf("https://example.test/x"), "window.open asked for $newWindows")
                    noWindowOpened("window.open") { blankLink() }
                }, 500)
            }
        }
    }

    /** A target=_blank link clicked by script: the same, and hitTestResult knows nothing of it. */
    private fun blankLink() {
        newWindows.clear()
        val script = "var a = document.createElement('a'); a.href = 'https://example.test/x'; " +
            "a.target = '_blank'; a.textContent = 'x'; document.body.appendChild(a); a.click(); 0"
        eval(script) {
            waitFor("the new window from a target=_blank link", seconds = 10.0, done = { newWindows.isNotEmpty() }) {
                main.postDelayed({
                    check(newWindows == listOf("https://example.test/x"), "the target=_blank link asked for $newWindows")
                    noWindowOpened("the target=_blank link") { bareWindowOpen() }
                }, 500)
            }
        }
    }

    /** A bare window.open(), no URL: no window opens and nothing is reported. */
    private fun bareWindowOpen() {
        newWindows.clear()
        eval("window.open(); 0") {
            main.postDelayed({
                check(newWindows.isEmpty(), "a bare window.open() asked for $newWindows")
                noWindowOpened("a bare window.open()") { focus() }
            }, 2000)
        }
    }

    /** The page is still the one it was, and the frame holds only the probe's WebView. */
    private fun noWindowOpened(what: String, next: () -> Unit) {
        check(frame.childCount == 1, "$what left ${frame.childCount} views in the frame")
        eval("location.host + location.pathname") { at ->
            check(at.getOrNull() == "\"other.app.localhost/\"", "after $what the page is at $at")
            next()
        }
    }

    /** Tab and Shift+Tab into the view: the WebView takes the keyboard, the page its first or last element. */
    private fun focus() {
        val before = loads
        view!!.loadHtml("<!doctype html><button id=first>1</button><button id=last>2</button>", "app://focus/")
        waitFor("the page with two buttons", done = { loads > before }) {
            val webView = host.viewOf(view!!.handle)!!
            webView.clearFocus()
            view!!.focus(WebFocusDirection.Next)
            check(webView.hasFocus(), "focus(Next) did not give the WebView the keyboard")
            eval("document.activeElement.id") { first ->
                check(first.getOrNull() == "\"first\"", "focus(Next) focused $first")
                webView.clearFocus()
                view!!.focus(WebFocusDirection.Previous)
                check(webView.hasFocus(), "focus(Previous) did not give the WebView the keyboard")
                eval("document.activeElement.id") { last ->
                    check(last.getOrNull() == "\"last\"", "focus(Previous) focused $last")
                    destroy()
                }
            }
        }
    }

    private fun destroy() {
        val handle = view!!.handle
        frame.removeAllViews()
        view!!.destroy()
        check(host.viewOf(handle) == null, "the WebView outlived destroy")
        check(view!!.handle == 0L, "a handle after destroy")
        check(view!!.state == WebViewState.Gone, "the state after destroy is ${view!!.state}")
        allowedOrigins()
    }

    /** Makes another view with [config], placed as the first was, and waits for its first page. */
    private fun another(config: WebViewConfig, next: () -> Unit) {
        ready = false
        loads = 0
        message = ""
        view = host.create(config, listener)
        waitFor("ready", done = { ready }) {
            frame.addView(host.viewOf(view!!.handle), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600))
            waitFor("the first page", done = { loads >= 1 }) { next() }
        }
    }

    private fun takeDown() {
        frame.removeAllViews()
        view!!.destroy()
    }

    /** A page outside allowedOrigins does not reach the host, though its scheme is the application's. */
    private fun allowedOrigins() {
        val page = "<!doctype html><script>window.darkpyonix.postMessage('hello');</script>"
        another(WebViewConfig(html = page, baseUrl = "app://probe/", schemes = mapOf("app" to handler), allowedOrigins = setOf("app://other"))) {
            main.postDelayed({
                check(message.isEmpty(), "a page outside the allowed origins said '$message'")
                val before = loads
                view!!.loadHtml(page, "app://other/")
                waitFor("the allowed page's message", seconds = 10.0, done = { loads > before && message.isNotEmpty() }) {
                    check(message == "\"hello\"", "the allowed page's message: '$message'")
                    takeDown()
                    folder()
                }
            }, 1000)
        }
    }

    /** Evaluates [script] until its value is not null, for a value a promise sets later. */
    private fun settled(script: String, next: (String?) -> Unit) {
        val end = SystemClock.uptimeMillis() + 10_000
        fun again() {
            eval(script) { value ->
                if (value.getOrNull() == "null" && SystemClock.uptimeMillis() < end) main.postDelayed(::again, 100) else next(value.getOrNull())
            }
        }
        again()
    }

    /** A local folder at its origin: its files, and 404 for a folder, nothing, or anything above it. */
    private fun folder() {
        val dir = File(cacheDir, "probe-folder").apply { deleteRecursively() }
        File(dir, "site/sub").mkdirs()
        File(dir, "site/index.html").writeText("<!doctype html><title>Folder</title><p id=p>from the folder</p>")
        File(dir, "site/sub/a.txt").writeText("a")
        File(dir, "secret.txt").writeText("secret")
        another(WebViewConfig(url = "site://app/", folder = WebViewFolder(File(dir, "site").path, "site://app"))) {
            eval("document.getElementById('p').textContent") { text ->
                check(text.getOrNull() == "\"from the folder\"", "the folder's page says $text")
                val cases = listOf("sub/a.txt" to "\"200 a\"", "sub" to "\"404 \"", "missing.txt" to "\"404 \"", "..%5Csecret.txt" to "\"404 \"")
                fun case(i: Int) {
                    if (i == cases.size) {
                        takeDown()
                        dir.deleteRecursively()
                        log(if (failures == 0) "ok" else "$failures failed")
                        finish()
                        return
                    }
                    val (path, expected) = cases[i]
                    eval("window.__s = null; fetch('$path').then(r => r.text().then(t => window.__s = r.status + ' ' + t), e => window.__s = 'error ' + e); 0") {
                        settled("window.__s") { value ->
                            check(value == expected, "$path was answered $value")
                            case(i + 1)
                        }
                    }
                }
                case(0)
            }
        }
    }

    private companion object {
        const val TAG = "DxcWebViewProbe"
    }
}
