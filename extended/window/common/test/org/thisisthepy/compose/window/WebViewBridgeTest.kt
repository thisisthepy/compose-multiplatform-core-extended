package org.thisisthepy.compose.window

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The webview host's common part (extended/window/docs/webview-host.md): what the page's script
 * sends, whose page the bridge talks to, and how one custom-scheme request is answered.
 */
class WebViewBridgeTest {

    @Test
    fun thePagesMessagesAreTaggedAndAnythingElseIsDropped() {
        assertEquals(BridgeMessage.Message("{\"a\":1}"), BridgeMessage.parse("m{\"a\":1}"))
        assertEquals(BridgeMessage.Message("null"), BridgeMessage.parse("mnull"))
        assertEquals(BridgeMessage.FocusLeaving(WebFocusDirection.Next), BridgeMessage.parse("fnext"))
        assertEquals(BridgeMessage.FocusLeaving(WebFocusDirection.Previous), BridgeMessage.parse("fprevious"))
        assertEquals(BridgeMessage.Title("A page"), BridgeMessage.parse("tA page"))
        assertEquals(BridgeMessage.Title(""), BridgeMessage.parse("t"))
        assertNull(BridgeMessage.parse("fsideways"))
        assertNull(BridgeMessage.parse(""))
        assertNull(BridgeMessage.parse("{\"a\":1}"))
    }

    @Test
    fun aStringLiteralCannotEndTheScriptItIsIn() {
        assertEquals("\"plain\"", WebViewBridge.jsStringLiteral("plain"))
        assertEquals("\"a\\\"b\\\\c\\nd\"", WebViewBridge.jsStringLiteral("a\"b\\c\nd"))
        // </script> and the two line separators JavaScript reads as line ends.
        assertEquals("\"\\u003c/script\\u003e\\u2028\\u2029\\u0001\"", WebViewBridge.jsStringLiteral("</script>\u2028\u2029\u0001"))
    }

    @Test
    fun deliveringPassesTheJsonAsOneStringTheScriptParses() {
        assertEquals(
            "window.darkpyonix && window.darkpyonix.__receive(\"{\\\"x\\\":\\\"1);alert(1)//\\\"}\");",
            WebViewBridge.deliverScript("{\"x\":\"1);alert(1)//\"}"),
        )
    }

    @Test
    fun theDocumentStartScriptPostsThroughTheBackendsFunction() {
        val script = WebViewBridge.documentStartScript("s => native(s)")
        assertTrue("const post = (s => native(s));" in script)
        assertTrue("Object.defineProperty(window, 'darkpyonix'" in script)
        assertTrue("if (false) {" in script)
        assertTrue("if (true) {" in WebViewBridge.documentStartScript("s => native(s)", reportTitle = true))
        assertNull(WebViewBridge.focusScript(WebFocusDirection.Programmatic))
        assertEquals("window.darkpyonix && window.darkpyonix.__focus(true);", WebViewBridge.focusScript(WebFocusDirection.Previous))
    }

    @Test
    fun anOriginIsSchemeHostAndPortWithoutTheDefaultPort() {
        assertEquals("https://example.com", WebViewOrigins.originOf("https://Example.com:443/a?b#c"))
        assertEquals("http://example.com:8080", WebViewOrigins.originOf("http://user:pw@example.com:8080"))
        assertEquals("app://ember", WebViewOrigins.originOf("app://ember/index.html"))
        assertNull(WebViewOrigins.originOf("about:blank"))
        assertNull(WebViewOrigins.originOf("data:text/html,hi"))
        assertNull(WebViewOrigins.originOf("file:///tmp/a.html"))
        assertNull(WebViewOrigins.originOf(null))
    }

    @Test
    fun thePagesTheApplicationLoadedAreItsOwnAndThoseItNavigatedToAreNot() {
        val origins = WebViewOrigins(schemes = setOf("app"))
        assertTrue(origins.isOwn("app://anything/page"))
        assertFalse(origins.isOwn("https://vscode.local/"))
        origins.loadedByApplication("https://vscode.local:443/workbench")
        assertTrue(origins.isOwn("https://vscode.local/other"))
        assertFalse(origins.isOwn("https://vscode.local:8443/"))
        assertFalse(origins.isOwn("https://elsewhere.example/"))
        assertFalse(origins.isOwn("about:blank"))
    }

    @Test
    fun withAllowedOriginsExactlyThoseTalkToTheHost() {
        val origins = WebViewOrigins(schemes = setOf("app"), allowed = setOf("https://ide.example", "app://probe"))
        assertTrue(origins.isOwn("https://ide.example/workbench?x#y"))
        assertTrue(origins.isOwn("https://IDE.example:443/"))
        assertTrue(origins.isOwn("app://probe/index.html"))
        // A custom scheme is not allowed by being one, nor a URL by being loaded by the application.
        assertFalse(origins.isOwn("app://other/"))
        origins.loadedByApplication("https://loaded.example/")
        assertFalse(origins.isOwn("https://loaded.example/"))
        assertFalse(origins.isOwn("https://ide.example:8443/"))
        assertFalse(origins.isOwn("http://ide.example/"))
        assertFalse(origins.isOwn("about:blank"))
        assertFalse(WebViewOrigins(schemes = setOf("app"), allowed = emptySet()).isOwn("app://probe/"))
    }

    @Test
    fun anAllowedOriginIsWrittenAsOriginOfGivesIt() {
        WebViewConfig(allowedOrigins = setOf("https://ide.example", "http://localhost:8080", "app://probe"))
        for (bad in listOf("https://ide.example/", "https://ide.example:443", "HTTPS://ide.example", "https://Ide.example", "*", "https://*.example", "about:blank", "ide.example", "")) {
            assertFailsWith<IllegalArgumentException>(bad) { WebViewConfig(allowedOrigins = setOf(bad)) }
        }
    }

    @Test
    fun aFolderIsServedAtACustomOriginThatNoHandlerTakes() {
        WebViewConfig(folder = WebViewFolder("/srv/site", "site://app"))
        for (bad in listOf("https://app", "file://app", "site://app/", "site://App", "site://", "site:app")) {
            assertFailsWith<IllegalArgumentException>(bad) { WebViewFolder("/srv/site", bad) }
        }
        assertFailsWith<IllegalArgumentException> { WebViewFolder("", "site://app") }
        assertFailsWith<IllegalArgumentException> {
            WebViewConfig(folder = WebViewFolder("/srv/site", "app://x"), schemes = mapOf("app" to WebResourceHandler { _, r -> r.fail() }))
        }
    }

    @Test
    fun aFolderAnswersOnlyFilesUnderIt() {
        val folder = WebViewFolder("/srv/site/", "site://app")
        assertEquals("/srv/site/index.html", folder.fileFor("site://app"))
        assertEquals("/srv/site/index.html", folder.fileFor("site://app/"))
        assertEquals("/srv/site/index.html", folder.fileFor("site://app/?q=1#top"))
        assertEquals("/srv/site/a/b.js", folder.fileFor("site://app/a/b.js?v=2"))
        assertEquals("/srv/site/docs/index.html", folder.fileFor("site://app/docs/"))
        assertEquals("/srv/site/docs", folder.fileFor("site://app/docs"))
        assertEquals("/srv/site/a b/ü.txt", folder.fileFor("site://app/a%20b/%C3%BC.txt"))
        assertEquals("/srv/site/.well-known/x", folder.fileFor("site://app/.well-known/x"))
        assertEquals("/srv/site/x", folder.fileFor("site://APP/x"))
        // Nothing above the folder, no stream or device name, no other host and no other scheme.
        for (url in listOf(
            "site://app/../etc/passwd", "site://app/a/../../x", "site://app/%2e%2e/x", "site://app/a/./b",
            "site://app/a%2Fb", "site://app/a%5Cb", "site://app/..%5Cx", "site://app/a:b", "site://app/b.txt::%24DATA",
            "site://app//x", "site://app/a%00b", "site://app/%zz", "site://app/%C3", "site://other/x", "app://app/x",
            "site://app:1/x",
        )) {
            assertNull(folder.fileFor(url), url)
        }
        assertEquals("C:\\site/a.html", WebViewFolder("C:\\site\\", "site://app").fileFor("site://app/a.html"))
    }

    @Test
    fun aFilesTypeComesFromItsExtension() {
        assertEquals("text/html; charset=utf-8", WebViewFolder.contentTypeOf("/srv/site/index.HTML"))
        assertEquals("text/javascript; charset=utf-8", WebViewFolder.contentTypeOf("/srv/site/a.mjs"))
        assertEquals("text/css; charset=utf-8", WebViewFolder.contentTypeOf("a.css"))
        assertEquals("application/wasm", WebViewFolder.contentTypeOf("a.wasm"))
        assertEquals("image/svg+xml", WebViewFolder.contentTypeOf("a.svg"))
        assertEquals("application/octet-stream", WebViewFolder.contentTypeOf("/srv/site/data.bin"))
        assertEquals("application/octet-stream", WebViewFolder.contentTypeOf("/srv/site.d/README"))
    }

    @Test
    fun aRequestTakesItsFirstAnswerOnly() {
        val answers = mutableListOf<String>()
        val exchange = WebResourceExchange(
            WebResourceRequest("app://x/a", "GET", emptyMap(), null),
            respond = { status, _, body -> answers += "$status ${body.decodeToString()}" },
            fail = { answers += "fail" },
        )
        exchange.respond(200, emptyMap(), "one".encodeToByteArray())
        exchange.respond(200, emptyMap(), "two".encodeToByteArray())
        exchange.fail()
        assertEquals(listOf("200 one"), answers)
        assertTrue(exchange.isSettled)
    }

    @Test
    fun aRequestThePageGaveUpOnHearsItOnceAndDropsItsAnswer() {
        val answers = mutableListOf<String>()
        val request = WebResourceRequest("app://x/a", "GET", emptyMap(), null)
        var cancelled = 0
        request.onCancelled = { cancelled++ }
        val exchange = WebResourceExchange(request, respond = { _, _, _ -> answers += "respond" }, fail = { answers += "fail" })
        exchange.cancel()
        exchange.cancel()
        exchange.respond(200, emptyMap(), ByteArray(0))
        assertEquals(1, cancelled)
        assertEquals(emptyList(), answers)
    }

    @Test
    fun onlyACustomSchemeCanBeAnswered() {
        assertTrue(isCustomScheme("app"))
        assertTrue(isCustomScheme("ember-ide"))
        assertFalse(isCustomScheme("https"))
        assertFalse(isCustomScheme("file"))
        assertFalse(isCustomScheme("App"))
        assertFalse(isCustomScheme("1app"))
        assertFalse(isCustomScheme(""))
        assertFailsWith<IllegalArgumentException> { WebViewConfig(schemes = mapOf("http" to WebResourceHandler { _, r -> r.fail() })) }
        assertFailsWith<IllegalArgumentException> { WebViewConfig(url = "app://x/", html = "<p>") }
    }
}
