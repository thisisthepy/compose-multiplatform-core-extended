package org.thisisthepy.compose.window.apple.webview

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import cnames.structs.dxc_webview
import org.thisisthepy.compose.window.NativeWebViewBackend
import org.thisisthepy.compose.window.NativeWebViewCalls
import org.thisisthepy.compose.window.NativeWebViewEvent
import org.thisisthepy.compose.window.NativeWebViewSettings
import org.thisisthepy.compose.window.NativeWebViewSink
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_available
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_callbacks
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_config
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_create
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_destroy
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_evaluate
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_event
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_fail
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_focus
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_go_back
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_go_forward
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_load_html
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_navigate
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_reload
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_respond
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_respond_file
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_set_zoom
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_source
import org.thisisthepy.compose.window.apple.webview.c.dxc_webview_stop

/** [NativeWebViewBackend] over `apple_webview.m`, compiled into this klib through cinterop. */
internal object AppleCWebViewBackend : NativeWebViewBackend {
    override fun available(): Pair<Boolean, String> = memScoped {
        val text = allocArray<ByteVar>(256)
        val ok = dxc_webview_available(text, 256) != 0
        ok to text.toKString()
    }

    override fun create(parent: Long, settings: NativeWebViewSettings, sink: NativeWebViewSink): NativeWebViewCalls? {
        val ref = StableRef.create(sink)
        // The callbacks record lives as long as the view: the C keeps a copy of it, but the
        // StableRef it points at is let go only on destroy.
        val view = memScoped {
            val schemes = allocArray<CPointerVar<ByteVar>>(settings.schemes.size.coerceAtLeast(1))
            settings.schemes.forEachIndexed { i, s -> schemes[i] = s.cstr.ptr }
            val scripts = allocArray<CPointerVar<ByteVar>>(settings.scripts.size.coerceAtLeast(1))
            settings.scripts.forEachIndexed { i, s -> scripts[i] = s.cstr.ptr }
            val config = alloc<dxc_webview_config>().apply {
                profile_directory = settings.profileDirectory?.cstr?.ptr
                this.schemes = schemes
                scheme_count = settings.schemes.size
                this.scripts = scripts
                script_count = settings.scripts.size
                dev_tools = if (settings.devTools) 1 else 0
                user_agent_suffix = settings.userAgentSuffix?.cstr?.ptr
            }
            val callbacks = alloc<dxc_webview_callbacks>().apply {
                user = ref.asCPointer()
                // The sink is `user`; the tag is for a caller with one `user` for every view.
                tag = 0
                event = staticCFunction(::onEvent)
                navigation_starting = staticCFunction(::onNavigation)
            }
            dxc_webview_create(parent, config.ptr, callbacks.ptr)
        }
        if (view == null) {
            ref.dispose()
            // WebKit is loaded by the first host (#384); if it could not be, that is the error.
            val (ok, why) = available()
            check(ok) { why }
            return null
        }
        return CView(view, ref)
    }

    private class CView(private val view: CPointer<dxc_webview>, private val ref: StableRef<NativeWebViewSink>) :
        NativeWebViewCalls {
        private var live = true

        override fun navigate(url: String) = dxc_webview_navigate(view, url)
        override fun loadHtml(html: String, baseUrl: String?) = dxc_webview_load_html(view, html, baseUrl)
        override fun reload() = dxc_webview_reload(view)
        override fun stop() = dxc_webview_stop(view)
        override fun goBack() = dxc_webview_go_back(view)
        override fun goForward() = dxc_webview_go_forward(view)

        override fun source(): String? = memScoped {
            val text = allocArray<ByteVar>(4096)
            if (dxc_webview_source(view, text, 4096) != 0) text.toKString() else null
        }

        override fun evaluate(script: String, id: Long) = dxc_webview_evaluate(view, script, id)
        override fun setZoom(factor: Double) = dxc_webview_set_zoom(view, factor)
        override fun focus(direction: Int) = dxc_webview_focus(view, direction)

        override fun respond(id: Long, status: Int, headers: String, body: ByteArray) {
            if (body.isEmpty()) {
                dxc_webview_respond(view, id, status, headers, null, 0)
            } else {
                body.usePinned { dxc_webview_respond(view, id, status, headers, it.addressOf(0).reinterpret(), body.size.toLong()) }
            }
        }

        override fun respondFile(id: Long, status: Int, headers: String, path: String) =
            dxc_webview_respond_file(view, id, status, headers, path)

        override fun fail(id: Long) = dxc_webview_fail(view, id)

        override fun destroy() {
            if (!live) return
            live = false
            dxc_webview_destroy(view)
            ref.dispose()
        }
    }
}

private fun onEvent(user: COpaquePointer?, event: CPointer<dxc_webview_event>?) {
    val sink = user?.asStableRef<NativeWebViewSink>()?.get() ?: return
    val e = event?.pointed ?: return
    val length = e.body_length
    sink.event(
        NativeWebViewEvent(
            kind = e.kind,
            success = e.success != 0,
            id = e.id,
            handle = e.handle,
            url = e.url?.toKString(),
            text = e.text?.toKString(),
            method = e.method?.toKString(),
            headers = e.headers?.toKString(),
            body = e.body?.takeIf { length > 0 }?.readBytes(length.toInt()),
        ),
    )
}

private fun onNavigation(user: COpaquePointer?, tag: Long, url: CPointer<ByteVar>?, mainFrame: Int, userInitiated: Int): Int {
    val sink = user?.asStableRef<NativeWebViewSink>()?.get() ?: return 1
    return if (sink.navigationStarting(url?.toKString() ?: "", mainFrame != 0, userInitiated != 0)) 1 else 0
}
