package org.thisisthepy.compose.window.apple.webview

import org.thisisthepy.compose.window.NavigationDecision
import org.thisisthepy.compose.window.WebFocusDirection
import org.thisisthepy.compose.window.WebResourceHandler
import org.thisisthepy.compose.window.WebResourceReply
import org.thisisthepy.compose.window.WebView
import org.thisisthepy.compose.window.WebViewAvailability
import org.thisisthepy.compose.window.WebViewConfig
import org.thisisthepy.compose.window.WebViewFolder
import org.thisisthepy.compose.window.WebViewListener
import kotlinx.cinterop.interpretObjCPointerOrNull
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.CPointed
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskTitled
import platform.Foundation.NSClassFromString
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSFileManager
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRunLoop
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import platform.Foundation.writeToFile
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.RTLD_NOLOAD
import platform.posix.RTLD_NOW
import platform.posix.dlclose
import platform.posix.dlopen
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The macOS backend of the webview host, on the system's WebKit in a real window: the §9
 * probes of extended/window/docs/webview-host.md that need no screen capture (load, JavaScript,
 * messages both ways, allowed origins, a local folder, a custom scheme answered later,
 * navigation, focus, destroy).
 */
class AppleWebViewMacosTest {
    private val window = NSWindow(
        contentRect = NSMakeRect(100.0, 100.0, 400.0, 300.0),
        styleMask = NSWindowStyleMaskTitled,
        backing = NSBackingStoreBuffered,
        defer = false,
    )
    private val views = mutableListOf<WebView>()

    init {
        NSApplication.sharedApplication().setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyAccessory)
        window.releasedWhenClosed = false
    }

    @AfterTest
    fun close() {
        views.forEach { it.destroy() }
        window.close()
    }

    /** What the listener heard, in order. */
    private class Heard : WebViewListener {
        val events = mutableListOf<String>()
        var ready: WebView? = null
        var deny: (String) -> Boolean = { false }

        override fun onReady(view: WebView) {
            ready = view
            events += "ready"
        }

        override fun onFailed(reason: String) {
            events += "failed $reason"
        }

        override fun onNavigationStarting(url: String, isMainFrame: Boolean, userInitiated: Boolean): NavigationDecision {
            events += "navigate $url main=$isMainFrame"
            return if (deny(url)) NavigationDecision.Deny else NavigationDecision.Allow
        }

        override fun onLoadFinished(url: String, success: Boolean) {
            events += "loaded $url $success"
        }

        override fun onTitleChanged(title: String) {
            events += "title $title"
        }

        override fun onMessage(json: String) {
            events += "message $json"
        }

        override fun onFocusLeaving(direction: WebFocusDirection) {
            events += "leaving $direction"
        }
    }

    private fun pumpUntil(what: String, seconds: Double = 20.0, done: () -> Boolean) {
        val start = TimeSource.Monotonic.markNow()
        while (!done()) {
            check(start.elapsedNow().inWholeMilliseconds < seconds * 1000) { "timed out waiting for $what" }
            NSRunLoop.currentRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.02))
        }
    }

    /** Makes a webview, puts it in the window and waits for its first page. */
    private fun open(config: WebViewConfig, heard: Heard = Heard()): Pair<WebView, Heard> {
        val view = AppleWebViewHost().create(config, heard)
        views += view
        assertEquals(0L, view.handle, "no handle before onReady")
        assertTrue(heard.events.isEmpty(), "nothing is reported before create returns")
        pumpUntil("onReady") { heard.ready != null }
        // WKWebView is named only at run time: the module links no WebKit (#384).
        val webView = interpretObjCPointerOrNull<NSView>(view.handle.toCPointer<CPointed>()!!.rawValue)
        assertNotNull(webView, "the handle is a view")
        assertTrue(webView.isKindOfClass(NSClassFromString("WKWebView")), "the handle is the WKWebView")
        webView.setFrame(NSMakeRect(0.0, 0.0, 400.0, 300.0))
        window.contentView!!.addSubview(webView)
        pumpUntil("the first page") { heard.events.any { it.startsWith("loaded ") } }
        return view to heard
    }

    private fun WebView.eval(script: String): Result<String> {
        var result: Result<String>? = null
        evaluateJavaScript(script) { result = it }
        pumpUntil("the value of $script") { result != null }
        return result!!
    }

    private val page = """<!doctype html><title>First</title><button id="b">B</button>
        <script>window.darkpyonix.addEventListener('message', e => window.darkpyonix.postMessage({ echo: e.data }));</script>"""

    /** Whether WebKit is among the process's images, asked without loading it. */
    private fun webKitLoaded(): Boolean {
        val handle = dlopen("/System/Library/Frameworks/WebKit.framework/WebKit", RTLD_NOW or RTLD_NOLOAD) ?: return false
        dlclose(handle)
        return true
    }

    // The process with no host at all is checked outside Kotlin's test runner, whose order puts
    // other hosts first: cinterop/test/lazy_webkit_test.m in extended-window-macos.yml (#384).
    @Test
    fun webKitIsLoadedByTheFirstHostAndTheHostWorks() {
        val (view, heard) = open(WebViewConfig(html = page, baseUrl = "app://test/"))
        assertTrue(webKitLoaded(), "a host loaded WebKit")
        assertTrue(heard.events.any { it.startsWith("loaded ") }, "the host loads a page")
        assertTrue(view.handle != 0L)
    }

    @Test
    fun theWebViewIsAlwaysAvailable() {
        assertEquals(WebViewAvailability.Available, AppleWebViewHost().availability)
    }

    @Test
    fun aPageLoadsAndScriptsReturnTheirValueAsJson() {
        val (view, heard) = open(WebViewConfig(html = page, baseUrl = "app://test/", schemes = mapOf("app" to WebResourceHandler { _, r -> r.fail() })))
        assertTrue("loaded app://test/ true" in heard.events, heard.events.toString())
        pumpUntil("the title") { "title First" in heard.events }
        assertEquals("2", view.eval("1+1").getOrThrow())
        assertEquals("{\"a\":[1,\"x\"]}", view.eval("({a: [1, 'x']})").getOrThrow())
        assertEquals("null", view.eval("undefined").getOrThrow())
        assertEquals("\"a/<b\"", view.eval("'a/<b'").getOrThrow())
        assertTrue(view.eval("throw new Error('no')").isFailure)
    }

    @Test
    fun messagesGoBothWaysThroughTheShim() {
        val (view, heard) = open(WebViewConfig(html = page, baseUrl = "app://test/", schemes = mapOf("app" to WebResourceHandler { _, r -> r.fail() })))
        view.postMessage("{\"n\":5,\"s\":\"1);alert(1)//\"}")
        pumpUntil("the echo") { heard.events.any { it.startsWith("message ") } }
        assertEquals("message {\"echo\":{\"n\":5,\"s\":\"1);alert(1)//\"}}", heard.events.first { it.startsWith("message ") })
    }

    @Test
    fun aPageThatIsNotTheApplicationsOwnHasNoBridge() {
        // html with no base URL is about:blank, an origin the application did not load.
        val (view, heard) = open(WebViewConfig(html = page))
        view.eval("window.darkpyonix.postMessage({ from: 'blank' })")
        view.postMessage("{\"n\":1}")
        view.eval("1")
        assertTrue(heard.events.none { it.startsWith("message ") }, heard.events.toString())
    }

    @Test
    fun aPageOutsideTheAllowedOriginsHasNoBridge() {
        val failing = WebResourceHandler { _, r -> r.fail() }
        val (view, heard) = open(
            WebViewConfig(html = page, baseUrl = "app://test/", schemes = mapOf("app" to failing), allowedOrigins = setOf("app://other")),
        )
        // app://test is a custom scheme the application loaded, and still not allowed.
        view.eval("window.darkpyonix.postMessage({ from: 'test' })")
        view.postMessage("{\"n\":1}")
        view.eval("1")
        assertTrue(heard.events.none { it.startsWith("message ") }, heard.events.toString())
        // The same page at the allowed origin talks both ways.
        view.loadHtml(page, baseUrl = "app://other/")
        pumpUntil("the allowed page") { "loaded app://other/ true" in heard.events }
        view.postMessage("{\"n\":2}")
        pumpUntil("the echo") { heard.events.any { it.startsWith("message ") } }
        assertEquals(listOf("message {\"echo\":{\"n\":2}}"), heard.events.filter { it.startsWith("message ") })
    }

    private fun write(path: String, text: String) {
        @Suppress("CAST_NEVER_SUCCEEDS")
        val written = (text as NSString).writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
        assertTrue(written, "cannot write $path")
    }

    @Test
    fun aFolderIsServedAtItsOriginWithNoListingAndNothingAboveIt() {
        val temp = NSTemporaryDirectory().trimEnd('/')
        val dir = "$temp/dxc-webview-folder-${NSUUID().UUIDString}"
        val files = NSFileManager.defaultManager
        assertTrue(files.createDirectoryAtPath("$dir/site/sub", withIntermediateDirectories = true, attributes = null, error = null))
        write("$dir/site/index.html", "<!doctype html><title>Folder</title><p id=p>from the folder</p>")
        write("$dir/site/sub/a.txt", "a")
        write("$dir/secret.txt", "secret")
        try {
            val (view, heard) = open(WebViewConfig(url = "site://app/", folder = WebViewFolder("$dir/site", "site://app")))
            assertTrue("loaded site://app/ true" in heard.events, heard.events.toString())
            assertEquals("\"from the folder\"", view.eval("document.getElementById('p').textContent").getOrThrow())
            fun fetched(path: String, method: String = "GET"): String {
                view.eval(
                    "window.__s = null; fetch('$path', { method: '$method' })" +
                        ".then(r => r.text().then(t => window.__s = r.status + ' ' + t), e => window.__s = 'error ' + e); 0",
                )
                var value = "null"
                pumpUntil("the answer for $path") {
                    value = view.eval("window.__s").getOrThrow()
                    value != "null"
                }
                return value
            }
            assertEquals("\"200 a\"", fetched("sub/a.txt"))
            assertEquals("\"404 \"", fetched("sub"), "a folder has no listing")
            assertEquals("\"404 \"", fetched("missing.txt"))
            assertEquals("\"404 \"", fetched("..%5Csecret.txt"))
            assertEquals("\"405 \"", fetched("sub/a.txt", method = "POST"))
            // The folder is a custom scheme of the application's: its page talks to the host.
            view.eval("window.darkpyonix.postMessage('folder')")
            pumpUntil("the folder's message") { "message \"folder\"" in heard.events }
        } finally {
            files.removeItemAtPath(dir, error = null)
        }
    }

    @Test
    fun aCustomSchemeIsAnsweredLaterFromAnotherThread() {
        val asked = mutableListOf<String>()
        val handler = WebResourceHandler { request, reply ->
            asked += "${request.method} ${request.url}"
            dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
                reply.respond(200, mapOf("Content-Type" to "text/html"), "<!doctype html><title>Served</title><p id=p>from the handler</p>".encodeToByteArray())
                reply.respond(500, emptyMap(), ByteArray(0)) // ignored: a request is answered once
            }
        }
        val (view, heard) = open(WebViewConfig(url = "app://test/index.html", schemes = mapOf("app" to handler)))
        assertEquals(listOf("GET app://test/index.html"), asked)
        assertTrue("loaded app://test/index.html true" in heard.events, heard.events.toString())
        assertEquals("\"from the handler\"", view.eval("document.getElementById('p').textContent").getOrThrow())
    }

    @Test
    fun aRequestThePageGaveUpOnIsCancelledAndItsLateAnswerIgnored() {
        var slow: WebResourceReply? = null
        var cancelled = 0
        val handler = WebResourceHandler { request, reply ->
            if (request.url.endsWith("/slow")) {
                slow = reply
                request.onCancelled = { cancelled++ }
            } else {
                reply.respond(200, mapOf("Content-Type" to "text/html"), "<p>index".encodeToByteArray())
            }
        }
        val (view, _) = open(WebViewConfig(url = "app://test/index.html", schemes = mapOf("app" to handler)))
        view.eval("fetch('app://test/slow'); 0")
        pumpUntil("the slow request") { slow != null }
        view.loadHtml("<p>elsewhere", baseUrl = "app://other/")
        pumpUntil("the cancellation") { cancelled == 1 }
        slow!!.respond(200, emptyMap(), ByteArray(0))
        view.eval("1")
        assertEquals(1, cancelled)
    }

    @Test
    fun aDeniedNavigationDoesNotHappen() {
        val heard = Heard().apply { deny = { it.endsWith("/denied") } }
        val (view, _) = open(
            WebViewConfig(html = page, baseUrl = "app://test/", schemes = mapOf("app" to WebResourceHandler { _, r -> r.fail() })),
            heard,
        )
        view.eval("location.href = 'app://test/denied'; 0")
        pumpUntil("the question") { "navigate app://test/denied main=true" in heard.events }
        view.eval("1")
        assertEquals("\"app://test/\"", view.eval("location.href").getOrThrow())
    }

    @Test
    fun focusGoesToThePagesEndsAndTabPastThemLeaves() {
        val (view, heard) = open(WebViewConfig(html = page, baseUrl = "app://test/", schemes = mapOf("app" to WebResourceHandler { _, r -> r.fail() })))
        view.focus(WebFocusDirection.Next)
        assertEquals("\"b\"", view.eval("document.activeElement.id").getOrThrow())
        view.eval("document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true })); 0")
        pumpUntil("leaving next") { "leaving Next" in heard.events }
        view.eval("document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', shiftKey: true, bubbles: true })); 0")
        pumpUntil("leaving previous") { "leaving Previous" in heard.events }
    }

    @Test
    fun aDestroyedViewHasNoHandleAndIgnoresCalls() {
        val (view, heard) = open(WebViewConfig(html = page, baseUrl = "app://test/", schemes = mapOf("app" to WebResourceHandler { _, r -> r.fail() })))
        val webView = interpretObjCPointerOrNull<NSView>(view.handle.toCPointer<CPointed>()!!.rawValue)!!
        webView.removeFromSuperview()
        view.destroy()
        assertEquals(0L, view.handle)
        val before = heard.events.size
        view.loadUrl("app://test/again")
        view.postMessage("{}")
        view.destroy()
        assertEquals(before, heard.events.size)
    }
}
