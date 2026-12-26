package org.thisisthepy.compose.window.graalvm.webview

import org.graalvm.nativeimage.CurrentIsolate
import org.graalvm.nativeimage.IsolateThread
import org.graalvm.nativeimage.UnmanagedMemory
import org.graalvm.nativeimage.c.function.CEntryPoint
import org.graalvm.nativeimage.c.function.CEntryPointLiteral
import org.graalvm.nativeimage.c.function.CFunction
import org.graalvm.nativeimage.c.function.CFunctionPointer
import org.graalvm.nativeimage.c.type.CCharPointer
import org.graalvm.nativeimage.c.type.CIntPointer
import org.graalvm.nativeimage.c.type.CTypeConversion
import org.graalvm.word.Pointer
import org.graalvm.word.PointerBase
import org.graalvm.word.WordFactory
import org.thisisthepy.compose.window.NativeWebViewBackend
import org.thisisthepy.compose.window.NativeWebViewCalls
import org.thisisthepy.compose.window.NativeWebViewHost
import org.thisisthepy.compose.window.NativeWebViewSettings
import org.thisisthepy.compose.window.NativeWebViewSink

/**
 * The [org.thisisthepy.compose.window.WebViewHost] of the native image, on every desktop: the
 * system's webview C (`dxc_webview.h`), called by name, under common's [NativeWebViewHost]. The
 * image links one system's C: windows-webview's on Windows, apple-webview's on macOS,
 * linux-webview's on Linux (README.md). [parentHandle] is the window's
 * `NativeViews.parentHandle`.
 *
 * On Linux the window loop runs GTK: it waits on [pollDescriptors] and calls [pump] while a
 * view lives. Both do nothing on Windows and macOS.
 */
class GraalWebViewHost(parentHandle: Long) :
    NativeWebViewHost(parentHandle, GraalWebViewBackend, bridgePostFor(System.getProperty("os.name") ?: "")) {

    /** Runs what the webview's loop has ready and returns; never waits. */
    fun pump() = nativePump()

    /** The descriptors to wait on beside the window's own, and the longest wait in milliseconds. */
    fun pollDescriptors(): Pair<IntArray, Int> {
        val fds = UnmanagedMemory.calloc<CIntPointer>(4 * MAX_FDS)
        val timeout = UnmanagedMemory.calloc<CIntPointer>(4)
        try {
            val count = nativePollFds(fds, MAX_FDS, timeout)
            return IntArray(count) { fds.read(it) } to timeout.read()
        } finally {
            UnmanagedMemory.free(fds)
            UnmanagedMemory.free(timeout)
        }
    }

    private companion object {
        const val MAX_FDS = 32
    }
}

/** [NativeWebViewBackend] over the webview C, called by name. */
internal object GraalWebViewBackend : NativeWebViewBackend {
    override fun available(): Pair<Boolean, String> {
        val text = UnmanagedMemory.calloc<CCharPointer>(256)
        try {
            val ok = nativeAvailable(text, 256) != 0
            return ok to readCString(text.rawValue())
        } finally {
            UnmanagedMemory.free(text)
        }
    }

    override fun create(parent: Long, settings: NativeWebViewSettings, sink: NativeWebViewSink): NativeWebViewCalls? {
        val tag = GraalWebViewSinks.add(sink)
        val strings = ArrayList<CTypeConversion.CCharPointerHolder>()
        fun cString(value: String?): Long =
            if (value == null) 0L else CTypeConversion.toCString(value).also { strings += it }.get().rawValue()
        val schemes = UnmanagedMemory.calloc<Pointer>(8 * settings.schemes.size.coerceAtLeast(1))
        val scripts = UnmanagedMemory.calloc<Pointer>(8 * settings.scripts.size.coerceAtLeast(1))
        val config = UnmanagedMemory.calloc<Pointer>(WebViewLayout.CONFIG_SIZE)
        val callbacks = UnmanagedMemory.calloc<Pointer>(WebViewLayout.CALLBACKS_SIZE)
        try {
            settings.schemes.forEachIndexed { i, s -> schemes.writeLong(8 * i, cString(s)) }
            settings.scripts.forEachIndexed { i, s -> scripts.writeLong(8 * i, cString(s)) }
            config.writeLong(WebViewLayout.CONFIG_PROFILE, cString(settings.profileDirectory))
            config.writeLong(WebViewLayout.CONFIG_SCHEMES, schemes.rawValue())
            config.writeInt(WebViewLayout.CONFIG_SCHEME_COUNT, settings.schemes.size)
            config.writeLong(WebViewLayout.CONFIG_SCRIPTS, scripts.rawValue())
            config.writeInt(WebViewLayout.CONFIG_SCRIPT_COUNT, settings.scripts.size)
            config.writeInt(WebViewLayout.CONFIG_DEV_TOOLS, if (settings.devTools) 1 else 0)
            config.writeLong(WebViewLayout.CONFIG_USER_AGENT_SUFFIX, cString(settings.userAgentSuffix))
            config.writeLong(WebViewLayout.CONFIG_RUNTIME_DIRECTORY, cString(settings.runtimeDirectory))
            // `user` is this isolate thread, which the entry points need to be entered at all;
            // `tag` names the view's sink.
            callbacks.writeLong(WebViewLayout.CALLBACKS_USER, CurrentIsolate.getCurrentThread().rawValue())
            callbacks.writeLong(WebViewLayout.CALLBACKS_TAG, tag)
            callbacks.writeLong(WebViewLayout.CALLBACKS_EVENT, GraalWebViewUpcalls.EVENT.functionPointer.rawValue())
            callbacks.writeLong(WebViewLayout.CALLBACKS_NAVIGATION, GraalWebViewUpcalls.NAVIGATION.functionPointer.rawValue())
            val view = nativeCreate(parent, config, callbacks)
            if (view.isNull) {
                GraalWebViewSinks.remove(tag)
                return null
            }
            return GraalView(view.rawValue(), tag)
        } finally {
            strings.forEach { it.close() }
            UnmanagedMemory.free(schemes)
            UnmanagedMemory.free(scripts)
            UnmanagedMemory.free(config)
            UnmanagedMemory.free(callbacks)
        }
    }
}

/** One view of the C. Its address is kept as a number: a word may not be stored in an object. */
private class GraalView(private val address: Long, private val tag: Long) : NativeWebViewCalls {
    private var live = true
    private val view: PointerBase get() = WordFactory.pointer(address)

    private inline fun <T> withString(value: String?, body: (CCharPointer) -> T): T {
        if (value == null) return body(WordFactory.nullPointer())
        CTypeConversion.toCString(value).use { return body(it.get()) }
    }

    override fun navigate(url: String) = withString(url) { nativeNavigate(view, it) }
    override fun loadHtml(html: String, baseUrl: String?) =
        withString(html) { h -> withString(baseUrl) { b -> nativeLoadHtml(view, h, b) } }
    override fun reload() = nativeReload(view)
    override fun stop() = nativeStop(view)
    override fun goBack() = nativeGoBack(view)
    override fun goForward() = nativeGoForward(view)

    override fun source(): String? {
        val text = UnmanagedMemory.calloc<CCharPointer>(4096)
        try {
            return if (nativeSource(view, text, 4096) != 0) readCString(text.rawValue()) else null
        } finally {
            UnmanagedMemory.free(text)
        }
    }

    override fun evaluate(script: String, id: Long) = withString(script) { nativeEvaluate(view, it, id) }
    override fun setZoom(factor: Double) = nativeSetZoom(view, factor)
    override fun focus(direction: Int) = nativeFocus(view, direction)

    override fun respond(id: Long, status: Int, headers: String, body: ByteArray) {
        val bytes = UnmanagedMemory.calloc<CCharPointer>(body.size.coerceAtLeast(1))
        try {
            for (i in body.indices) bytes.write(i, body[i])
            withString(headers) { nativeRespond(view, id, status, it, bytes, body.size.toLong()) }
        } finally {
            UnmanagedMemory.free(bytes)
        }
    }

    override fun respondFile(id: Long, status: Int, headers: String, path: String) =
        withString(headers) { h -> withString(path) { p -> nativeRespondFile(view, id, status, h, p) } }

    override fun fail(id: Long) = nativeFail(view, id)

    override fun destroy() {
        if (!live) return
        live = false
        nativeDestroy(view)
        GraalWebViewSinks.remove(tag)
    }
}

/** The sinks of the views alive, by the tag their C carries back. */
internal object GraalWebViewSinks {
    private val sinks = HashMap<Long, NativeWebViewSink>()
    private var last = 0L

    @Synchronized
    fun add(sink: NativeWebViewSink): Long {
        last += 1
        sinks[last] = sink
        return last
    }

    @Synchronized
    fun remove(tag: Long) {
        sinks.remove(tag)
    }

    @Synchronized
    fun get(tag: Long): NativeWebViewSink? = sinks[tag]
}

/** A NUL-terminated UTF-8 string at [address], read byte by byte. */
private fun readCString(address: Long): String {
    if (address == 0L) return ""
    val pointer = WordFactory.pointer<CCharPointer>(address)
    var length = 0
    while (pointer.read(length) != 0.toByte()) length++
    return ByteArray(length) { pointer.read(it) }.toString(Charsets.UTF_8)
}

/** The fields of a `dxc_webview_event` in C memory. */
private class PointerFields(private val address: Long) : EventFields {
    private val pointer: Pointer get() = WordFactory.pointer(address)

    override fun int(offset: Int): Int = pointer.readInt(offset)

    override fun long(offset: Int): Long = pointer.readLong(offset)

    override fun string(offset: Int): String? {
        val at = pointer.readLong(offset)
        return if (at == 0L) null else readCString(at)
    }

    override fun bytes(offset: Int, length: Int): ByteArray? {
        val at = pointer.readLong(offset)
        if (at == 0L) return null
        val bytes = WordFactory.pointer<CCharPointer>(at)
        return ByteArray(length) { bytes.read(it) }
    }
}

/**
 * The two functions the webview C calls back. `user` is this isolate's thread, so each is
 * entered on it; the tag says which view. Nothing may unwind into C.
 */
object GraalWebViewUpcalls {
    @JvmStatic
    @CEntryPoint(name = "dxc_graal_webview_event")
    fun event(@CEntryPoint.IsolateThreadContext thread: IsolateThread, event: Pointer) {
        try {
            val read = readWebViewEvent(PointerFields(event.rawValue()))
            GraalWebViewSinks.get(event.readLong(WebViewLayout.EVENT_TAG))?.event(read)
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    @JvmStatic
    @CEntryPoint(name = "dxc_graal_webview_navigation")
    fun navigation(
        @CEntryPoint.IsolateThreadContext thread: IsolateThread,
        tag: Long,
        url: CCharPointer,
        mainFrame: Int,
        userInitiated: Int,
    ): Int =
        try {
            val sink = GraalWebViewSinks.get(tag)
            if (sink == null || sink.navigationStarting(readCString(url.rawValue()), mainFrame != 0, userInitiated != 0)) 1 else 0
        } catch (t: Throwable) {
            t.printStackTrace()
            1
        }

    internal val EVENT: CEntryPointLiteral<CFunctionPointer> = CEntryPointLiteral.create(
        GraalWebViewUpcalls::class.java,
        "event",
        IsolateThread::class.java,
        Pointer::class.java,
    )

    internal val NAVIGATION: CEntryPointLiteral<CFunctionPointer> = CEntryPointLiteral.create(
        GraalWebViewUpcalls::class.java,
        "navigation",
        IsolateThread::class.java,
        Long::class.javaPrimitiveType,
        CCharPointer::class.java,
        Int::class.javaPrimitiveType,
        Int::class.javaPrimitiveType,
    )
}

@CFunction("dxc_webview_available")
private external fun nativeAvailable(text: CCharPointer, capacity: Int): Int

@CFunction("dxc_webview_create")
private external fun nativeCreate(parent: Long, config: Pointer, callbacks: Pointer): PointerBase

@CFunction("dxc_webview_navigate")
private external fun nativeNavigate(view: PointerBase, url: CCharPointer)

@CFunction("dxc_webview_load_html")
private external fun nativeLoadHtml(view: PointerBase, html: CCharPointer, baseUrl: CCharPointer)

@CFunction("dxc_webview_reload")
private external fun nativeReload(view: PointerBase)

@CFunction("dxc_webview_stop")
private external fun nativeStop(view: PointerBase)

@CFunction("dxc_webview_go_back")
private external fun nativeGoBack(view: PointerBase)

@CFunction("dxc_webview_go_forward")
private external fun nativeGoForward(view: PointerBase)

@CFunction("dxc_webview_source")
private external fun nativeSource(view: PointerBase, text: CCharPointer, capacity: Int): Int

@CFunction("dxc_webview_evaluate")
private external fun nativeEvaluate(view: PointerBase, script: CCharPointer, id: Long)

@CFunction("dxc_webview_set_zoom")
private external fun nativeSetZoom(view: PointerBase, factor: Double)

@CFunction("dxc_webview_focus")
private external fun nativeFocus(view: PointerBase, direction: Int)

@CFunction("dxc_webview_respond")
private external fun nativeRespond(view: PointerBase, id: Long, status: Int, headers: CCharPointer, body: CCharPointer, length: Long)

@CFunction("dxc_webview_respond_file")
private external fun nativeRespondFile(view: PointerBase, id: Long, status: Int, headers: CCharPointer, path: CCharPointer)

@CFunction("dxc_webview_fail")
private external fun nativeFail(view: PointerBase, id: Long)

@CFunction("dxc_webview_destroy")
private external fun nativeDestroy(view: PointerBase)

@CFunction("dxc_webview_pump")
private external fun nativePump()

@CFunction("dxc_webview_poll_fds")
private external fun nativePollFds(fds: CIntPointer, capacity: Int, timeout: CIntPointer): Int
