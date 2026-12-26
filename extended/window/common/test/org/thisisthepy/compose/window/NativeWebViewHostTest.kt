package org.thisisthepy.compose.window

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * [NativeWebViewHost] over a backend that records what a system's C would be told and plays
 * what it would say. The C itself is each system's probe (win32_webview_probe.c,
 * x11_webview_probe.c).
 */
class NativeWebViewHostTest {
    private companion object {
        const val POST = "s => native(s)"
    }


    private class FakeNative : NativeWebViewCalls {
        val calls = mutableListOf<String>()
        var source: String? = null

        override fun navigate(url: String) { calls += "navigate $url" }
        override fun loadHtml(html: String, baseUrl: String?) { calls += "html $baseUrl" }
        override fun reload() { calls += "reload" }
        override fun stop() { calls += "stop" }
        override fun goBack() { calls += "back" }
        override fun goForward() { calls += "forward" }
        override fun source(): String? = source
        override fun evaluate(script: String, id: Long) { calls += "evaluate $id $script" }
        override fun setZoom(factor: Double) { calls += "zoom $factor" }
        override fun focus(direction: Int) { calls += "focus $direction" }
        override fun respond(id: Long, status: Int, headers: String, body: ByteArray) {
            calls += "respond $id $status [$headers] ${body.decodeToString()}"
        }
        override fun respondFile(id: Long, status: Int, headers: String, path: String) {
            calls += "file $id $status [$headers] $path"
        }
        override fun fail(id: Long) { calls += "fail $id" }
        override fun destroy() { calls += "destroy" }
    }

    private class FakeBackend(val ok: Boolean = true) : NativeWebViewBackend {
        val native = FakeNative()
        var settings: NativeWebViewSettings? = null
        var sink: NativeWebViewSink? = null
        var parent = 0L

        override fun available() = ok to (if (ok) "131.0" else "the WebView2 runtime is not installed")

        override fun create(parent: Long, settings: NativeWebViewSettings, sink: NativeWebViewSink): NativeWebViewCalls? {
            if (parent == 0L) return null
            this.parent = parent
            this.settings = settings
            this.sink = sink
            return native
        }
    }

    private class Heard : WebViewListener {
        val events = mutableListOf<String>()

        /** The state changes and the events that follow them, in order. */
        val states = mutableListOf<String>()
        var ready: WebView? = null
        var whenReady: (WebView) -> Unit = {}
        override fun onStateChanged(state: WebViewState) { states += "state $state" }
        override fun onReady(view: WebView) { ready = view; events += "ready"; states += "ready"; whenReady(view) }
        override fun onFailed(reason: String) { events += "failed $reason"; states += "failed" }
        override fun onNavigationStarting(url: String, isMainFrame: Boolean, userInitiated: Boolean): NavigationDecision {
            events += "navigate $url $isMainFrame $userInitiated"
            return if (url.endsWith("/denied")) NavigationDecision.Deny else NavigationDecision.Allow
        }
        override fun onNewWindowRequested(url: String) { events += "new window $url" }
        override fun onLoadFinished(url: String, success: Boolean) { events += "loaded $url $success" }
        override fun onTitleChanged(title: String) { events += "title $title" }
        override fun onMessage(json: String) { events += "message $json" }
        override fun onFocusLeaving(direction: WebFocusDirection) { events += "leaving $direction" }
        override fun onProcessGone(reason: String) { events += "gone $reason"; states += "gone" }
    }

    private val failing = WebResourceHandler { _, reply -> reply.fail() }

    private fun make(config: WebViewConfig): Triple<FakeBackend, WebView, Heard> {
        val backend = FakeBackend()
        val heard = Heard()
        val view = NativeWebViewHost(0x1234, backend, POST).create(config, heard)
        return Triple(backend, view, heard)
    }

    private fun FakeBackend.say(kind: Int, url: String? = null, text: String? = null, success: Boolean = false, id: Long = 0, handle: Long = 0) =
        sink!!.event(NativeWebViewEvent(kind, success = success, id = id, handle = handle, url = url, text = text))

    @Test
    fun availabilityIsTheRuntimes() {
        assertEquals(WebViewAvailability.Available, NativeWebViewHost(1, FakeBackend(ok = true), POST).availability)
        assertEquals(
            WebViewAvailability.Unavailable("the WebView2 runtime is not installed"),
            NativeWebViewHost(1, FakeBackend(ok = false), POST).availability,
        )
    }

    @Test
    fun theViewIsMadeInTheParentWithTheBridgeScriptFirst() {
        val (backend, _, _) = make(WebViewConfig(url = "app://x/", schemes = mapOf("app" to failing), documentStartScripts = listOf("mine()"), userAgentSuffix = "Ember/1", devTools = true, runtimeDirectory = "C:\\apps\\ember\\webview2"))
        assertEquals(0x1234, backend.parent)
        val settings = backend.settings!!
        assertEquals(listOf("app"), settings.schemes)
        assertEquals(2, settings.scripts.size)
        assertTrue("const post = ($POST);" in settings.scripts[0])
        assertEquals("mine()", settings.scripts[1])
        assertEquals("Ember/1", settings.userAgentSuffix)
        assertEquals("C:\\apps\\ember\\webview2", settings.runtimeDirectory)
        assertTrue(settings.devTools)
        assertFailsWith<IllegalArgumentException> { NativeWebViewHost(0, FakeBackend(), POST).create(WebViewConfig(), Heard()) }
    }

    @Test
    fun nothingIsCalledBeforeReadyAndTheFirstPageLoadsAfterIt() {
        val (backend, view, heard) = make(WebViewConfig(url = "app://x/index.html", schemes = mapOf("app" to failing)))
        view.loadUrl("app://x/early")
        view.evaluateJavaScript("1") { }
        assertEquals(0L, view.handle)
        assertEquals(emptyList(), backend.native.calls)
        backend.say(NativeWebViewEvent.READY, handle = 0x99)
        assertEquals(0x99L, view.handle)
        assertSame(view, heard.ready)
        assertEquals(listOf("navigate app://x/index.html"), backend.native.calls)
    }

    @Test
    fun eventsReachTheListener() {
        val (backend, _, heard) = make(WebViewConfig())
        backend.say(NativeWebViewEvent.READY, handle = 1)
        backend.say(NativeWebViewEvent.LOAD_FINISHED, url = "https://a.example/", success = true)
        backend.say(NativeWebViewEvent.TITLE_CHANGED, text = "A")
        backend.say(NativeWebViewEvent.NEW_WINDOW, url = "https://b.example/")
        assertEquals(listOf("ready", "loaded https://a.example/ true", "title A", "new window https://b.example/"), heard.events)
        assertEquals(true, backend.sink!!.navigationStarting("https://a.example/next", mainFrame = true, userInitiated = true))
        assertEquals(false, backend.sink!!.navigationStarting("https://a.example/denied", mainFrame = false, userInitiated = false))
        assertTrue("navigate https://a.example/denied false false" in heard.events)
        backend.say(NativeWebViewEvent.PROCESS_GONE, text = "the web content process ended")
        assertEquals("gone the web content process ended", heard.events.last())
    }

    @Test
    fun aMessageIsTakenOnlyFromTheApplicationsOwnPageButFocusAndTitleFromAny() {
        val (backend, view, heard) = make(WebViewConfig(url = "https://ide.local/", schemes = mapOf("app" to failing)))
        backend.say(NativeWebViewEvent.READY, handle = 1)
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://ide.local/workbench", text = "m{\"a\":1}")
        backend.say(NativeWebViewEvent.BRIDGE, url = "app://x/page", text = "m2")
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://elsewhere.example/", text = "m3")
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://elsewhere.example/", text = "fnext")
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://elsewhere.example/", text = "garbage")
        assertEquals(listOf("ready", "message {\"a\":1}", "message 2", "leaving Next"), heard.events)

        // Host → page: only to a page that is the application's own.
        backend.native.source = "https://elsewhere.example/"
        view.postMessage("{\"secret\":1}")
        assertTrue(backend.native.calls.none { it.startsWith("evaluate 0") })
        backend.native.source = "https://ide.local/workbench"
        view.postMessage("{\"n\":1}")
        assertEquals("evaluate 0 window.darkpyonix && window.darkpyonix.__receive(\"{\\\"n\\\":1}\");", backend.native.calls.last())
    }

    @Test
    fun withAllowedOriginsOnlyTheirPagesTalkToTheHost() {
        val (backend, view, heard) = make(
            WebViewConfig(url = "https://ide.local/", schemes = mapOf("app" to failing), allowedOrigins = setOf("https://ide.example")),
        )
        backend.say(NativeWebViewEvent.READY, handle = 1)
        // Neither the URL the application loaded nor its custom scheme is allowed by being one.
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://ide.local/", text = "m1")
        backend.say(NativeWebViewEvent.BRIDGE, url = "app://x/page", text = "m2")
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://ide.example/workbench", text = "m3")
        // Tab out is not a message: it comes from any page.
        backend.say(NativeWebViewEvent.BRIDGE, url = "https://ide.local/", text = "fprevious")
        assertEquals(listOf("ready", "message 3", "leaving Previous"), heard.events)

        backend.native.source = "https://ide.local/"
        view.postMessage("{\"secret\":1}")
        assertTrue(backend.native.calls.none { it.startsWith("evaluate 0") })
        backend.native.source = "https://ide.example/"
        view.postMessage("1")
        assertEquals("evaluate 0 ${WebViewBridge.deliverScript("1")}", backend.native.calls.last())
    }

    @Test
    fun aFolderIsAnsweredByPathThroughTheC() {
        val (backend, _, heard) = make(WebViewConfig(url = "site://app/", folder = WebViewFolder("/srv/site", "site://app"), schemes = mapOf("app" to failing)))
        assertEquals(listOf("app", "site"), backend.settings!!.schemes)
        backend.say(NativeWebViewEvent.READY, handle = 1)
        assertEquals("navigate site://app/", backend.native.calls.last())
        fun ask(id: Long, url: String, method: String = "GET") =
            backend.sink!!.event(NativeWebViewEvent(NativeWebViewEvent.RESOURCE, id = id, url = url, method = method))
        ask(1, "site://app/")
        ask(2, "site://app/js/main.js?v=1")
        ask(3, "site://app/../secret")
        ask(4, "site://other/x")
        ask(5, "site://app/form", method = "POST")
        assertEquals(
            listOf(
                "file 1 200 [Content-Type: text/html; charset=utf-8] /srv/site/index.html",
                "file 2 200 [Content-Type: text/javascript; charset=utf-8] /srv/site/js/main.js",
                "respond 3 404 [] ",
                "respond 4 404 [] ",
                "respond 5 405 [Allow: GET] ",
            ),
            backend.native.calls.drop(1),
        )
        // The folder is the application's own by default, so its pages talk to the host.
        backend.say(NativeWebViewEvent.BRIDGE, url = "site://app/index.html", text = "m1")
        assertEquals(listOf("ready", "message 1"), heard.events)
    }

    @Test
    fun aFoldersPagesTalkToTheHostOnlyIfAllowedWhenTheOriginsAreNamed() {
        val (backend, _, heard) = make(
            WebViewConfig(folder = WebViewFolder("/srv/site", "site://app"), allowedOrigins = setOf("site://other")),
        )
        backend.say(NativeWebViewEvent.READY, handle = 1)
        backend.sink!!.event(NativeWebViewEvent(NativeWebViewEvent.RESOURCE, id = 1, url = "site://app/a.css", method = "GET"))
        assertEquals("file 1 200 [Content-Type: text/css; charset=utf-8] /srv/site/a.css", backend.native.calls.last())
        backend.say(NativeWebViewEvent.BRIDGE, url = "site://app/", text = "m1")
        assertEquals(listOf("ready"), heard.events)
    }

    @Test
    fun scriptResultsComeBackByTheirId() {
        val (backend, view, _) = make(WebViewConfig())
        backend.say(NativeWebViewEvent.READY, handle = 1)
        val results = mutableListOf<Result<String>>()
        view.evaluateJavaScript("1+1") { results += it }
        view.evaluateJavaScript("throw 1") { results += it }
        assertEquals(listOf("evaluate 1 1+1", "evaluate 2 throw 1"), backend.native.calls)
        backend.say(NativeWebViewEvent.SCRIPT_RESULT, id = 2, text = "Uncaught 1")
        backend.say(NativeWebViewEvent.SCRIPT_RESULT, id = 1, text = "2", success = true)
        backend.say(NativeWebViewEvent.SCRIPT_RESULT, id = 1, text = "again", success = true)
        assertEquals(2, results.size)
        assertEquals("Uncaught 1", results[0].exceptionOrNull()?.message)
        assertEquals("2", results[1].getOrNull())
    }

    @Test
    fun aCustomSchemeRequestGoesToItsHandlerWhichAnswersThroughTheC() {
        var kept: WebResourceReply? = null
        var asked: String? = null
        var cancelled = 0
        val handler = WebResourceHandler { request, reply ->
            asked = "${request.method} ${request.url} ${request.headers} ${request.body?.decodeToString()}"
            request.onCancelled = { cancelled++ }
            kept = reply
        }
        val (backend, _, _) = make(WebViewConfig(schemes = mapOf("app" to handler)))
        backend.say(NativeWebViewEvent.READY, handle = 1)
        backend.sink!!.event(
            NativeWebViewEvent(
                NativeWebViewEvent.RESOURCE, id = 7, url = "app://x/data", method = "POST",
                headers = "Accept: */*\nX-Thing: a: b", body = "q=1".encodeToByteArray(),
            ),
        )
        assertEquals("POST app://x/data {Accept=*/*, X-Thing=a: b} q=1", asked)
        kept!!.respond(200, mapOf("Content-Type" to "text/plain", "Bad\nName" to "x", "X-Evil" to "a\r\nSet-Cookie: s"), "ok".encodeToByteArray())
        assertEquals("respond 7 200 [Content-Type: text/plain] ok", backend.native.calls.last())
        backend.say(NativeWebViewEvent.RESOURCE_DONE, id = 7)
        backend.say(NativeWebViewEvent.RESOURCE_CANCELLED, id = 7)
        assertEquals(0, cancelled, "a request answered and done is not cancelled")

        // One the page gives up on hears it once.
        backend.sink!!.event(NativeWebViewEvent(NativeWebViewEvent.RESOURCE, id = 8, url = "app://x/slow", method = "GET"))
        backend.say(NativeWebViewEvent.RESOURCE_CANCELLED, id = 8)
        backend.say(NativeWebViewEvent.RESOURCE_CANCELLED, id = 8)
        assertEquals(1, cancelled)

        // A scheme with no handler (a base URL's document the C did not answer) fails at once.
        backend.sink!!.event(NativeWebViewEvent(NativeWebViewEvent.RESOURCE, id = 9, url = "https://x.example/", method = "GET"))
        assertEquals("fail 9", backend.native.calls.last())
    }

    @Test
    fun focusAndZoomGoToTheC() {
        val (backend, view, _) = make(WebViewConfig())
        backend.say(NativeWebViewEvent.READY, handle = 1)
        view.focus(WebFocusDirection.Next)
        view.focus(WebFocusDirection.Previous)
        view.focus()
        view.setZoom(1.25)
        assertEquals(
            listOf(
                "focus 1", "evaluate 0 ${WebViewBridge.focusScript(WebFocusDirection.Next)}",
                "focus 2", "evaluate 0 ${WebViewBridge.focusScript(WebFocusDirection.Previous)}",
                "focus 0", "zoom 1.25",
            ),
            backend.native.calls,
        )
    }

    @Test
    fun aDestroyedViewIsDeafAndHasNoHandle() {
        val (backend, view, heard) = make(WebViewConfig())
        backend.say(NativeWebViewEvent.READY, handle = 1)
        view.destroy()
        view.destroy()
        assertEquals(listOf("destroy"), backend.native.calls)
        assertEquals(0L, view.handle)
        backend.say(NativeWebViewEvent.TITLE_CHANGED, text = "late")
        view.loadUrl("app://x/")
        assertEquals(listOf("ready"), heard.events)
    }

    @Test
    fun aViewIsCreatingUntilReadyWhichIsReportedBeforeOnReady() {
        val (backend, view, heard) = make(WebViewConfig())
        assertEquals(WebViewState.Creating, view.state)
        var stateInOnReady: WebViewState? = null
        heard.whenReady = { stateInOnReady = it.state }
        backend.say(NativeWebViewEvent.READY, handle = 5)
        assertEquals(WebViewState.Ready, view.state)
        assertEquals(WebViewState.Ready, stateInOnReady)
        assertEquals(listOf("state Ready", "ready"), heard.states)
    }

    @Test
    fun aFailedCreationIsGoneAndTakesNoCalls() {
        val (backend, view, heard) = make(WebViewConfig(url = "https://a.example/"))
        backend.say(NativeWebViewEvent.FAILED, text = "no runtime")
        assertEquals(WebViewState.Gone, view.state)
        assertEquals(listOf("state Gone", "failed"), heard.states)
        assertEquals(listOf("failed no runtime"), heard.events)
        assertEquals(0L, view.handle)
        view.loadUrl("https://a.example/")
        view.focus(WebFocusDirection.Next)
        assertEquals(emptyList(), backend.native.calls)
        // A READY after it (it never comes) does not bring the view back.
        backend.say(NativeWebViewEvent.READY, handle = 5)
        assertEquals(WebViewState.Gone, view.state)
        assertEquals(0L, view.handle)
        view.destroy()
        assertEquals(listOf("destroy"), backend.native.calls)
    }

    @Test
    fun theProcessEndingMakesTheViewGoneAndEveryCallButDestroyDoNothing() {
        val (backend, view, heard) = make(WebViewConfig())
        backend.say(NativeWebViewEvent.READY, handle = 5)
        val results = mutableListOf<Result<String>>()
        view.evaluateJavaScript("slow()") { results += it }
        backend.native.calls.clear()

        backend.say(NativeWebViewEvent.PROCESS_GONE, text = "the web content process ended")
        assertEquals(WebViewState.Gone, view.state)
        assertEquals(listOf("state Ready", "ready", "state Gone", "gone"), heard.states)
        assertEquals(0L, view.handle)
        // The script still running fails now, with why, and a late answer is dropped.
        assertEquals(1, results.size)
        assertEquals("the web content process ended", results[0].exceptionOrNull()?.message)
        backend.say(NativeWebViewEvent.SCRIPT_RESULT, id = 1, text = "2", success = true)
        assertEquals(1, results.size)

        view.loadUrl("https://a.example/")
        view.loadHtml("<p>", null)
        view.reload()
        view.stop()
        view.goBack()
        view.goForward()
        backend.native.source = "https://a.example/"
        view.postMessage("{}")
        view.setZoom(2.0)
        view.focus(WebFocusDirection.Previous)
        view.evaluateJavaScript("1") { results += it }
        assertEquals(emptyList(), backend.native.calls)
        assertEquals(2, results.size)
        assertTrue(results[1].isFailure, "a script on a view that is gone fails at once")

        // Reported once, and nothing brings it back.
        backend.say(NativeWebViewEvent.PROCESS_GONE, text = "again")
        backend.say(NativeWebViewEvent.READY, handle = 6)
        assertEquals(listOf("state Ready", "ready", "state Gone", "gone"), heard.states)
        assertEquals(WebViewState.Gone, view.state)

        view.destroy()
        assertEquals(listOf("destroy"), backend.native.calls)
    }

    @Test
    fun aScriptAskedForWhileCreatingFailsAtOnce() {
        val (backend, view, _) = make(WebViewConfig())
        var result: Result<String>? = null
        view.evaluateJavaScript("1+1") { result = it }
        assertTrue(result?.isFailure == true, "the script failed at once")
        assertEquals(emptyList(), backend.native.calls)
    }

    @Test
    fun destroyMakesTheViewGoneWithoutTellingTheListener() {
        val (backend, view, heard) = make(WebViewConfig())
        backend.say(NativeWebViewEvent.READY, handle = 5)
        view.destroy()
        assertEquals(WebViewState.Gone, view.state)
        assertEquals(listOf("state Ready", "ready"), heard.states)

        // Destroyed while still Creating: Gone, and its READY is not heard.
        val (other, creating, heardOther) = make(WebViewConfig())
        creating.destroy()
        assertEquals(WebViewState.Gone, creating.state)
        other.say(NativeWebViewEvent.READY, handle = 6)
        assertEquals(emptyList(), heardOther.states)
        assertEquals(listOf("destroy"), other.native.calls)
    }

    @Test
    fun focusAskedForWhileCreatingIsDoneOnceReadyAfterTheFirstPageStarts() {
        val (backend, view, heard) = make(WebViewConfig(url = "https://a.example/"))
        view.focus(WebFocusDirection.Next)
        view.focus(WebFocusDirection.Previous)
        assertEquals(emptyList(), backend.native.calls)
        var callsInOnReady: List<String>? = null
        heard.whenReady = { callsInOnReady = backend.native.calls.toList() }
        backend.say(NativeWebViewEvent.READY, handle = 5)
        // The widget attaches the view in onReady, before the system is asked to focus it.
        assertEquals(emptyList(), callsInOnReady)
        assertEquals(
            listOf(
                "navigate https://a.example/",
                "focus 2", "evaluate 0 ${WebViewBridge.focusScript(WebFocusDirection.Previous)}",
            ),
            backend.native.calls,
        )
        // Done once: a later event does not focus again.
        backend.say(NativeWebViewEvent.LOAD_FINISHED, url = "https://a.example/", success = true)
        assertEquals(3, backend.native.calls.size)
    }

    @Test
    fun focusAskedForWhileCreatingIsDroppedWhenTheViewNeverBecomesReady() {
        val (backend, view, _) = make(WebViewConfig())
        view.focus(WebFocusDirection.Next)
        backend.say(NativeWebViewEvent.FAILED, text = "no runtime")
        assertEquals(emptyList(), backend.native.calls)

        val (other, destroyed, _) = make(WebViewConfig())
        destroyed.focus()
        destroyed.destroy()
        other.say(NativeWebViewEvent.READY, handle = 5)
        assertEquals(listOf("destroy"), other.native.calls)
    }

    @Test
    fun headersCrossTheCAsLines() {
        assertEquals(mapOf("A" to "1", "B" to "x: y"), parseWebViewHeaders("A: 1\nB: x: y\nnot a header\n"))
        assertEquals(emptyMap(), parseWebViewHeaders(null))
        assertEquals("A: 1\nB: 2", formatWebViewHeaders(linkedMapOf("A" to "1", "B" to "2")))
        assertEquals("", formatWebViewHeaders(mapOf("A:B" to "1", "C" to "x\ny")))
        assertNull(parseWebViewHeaders("").entries.firstOrNull())
    }
}
