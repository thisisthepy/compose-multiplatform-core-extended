@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package org.thisisthepy.compose.window.macos

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import org.thisisthepy.compose.window.scene.PlatformCompositionLocals
import kotlinx.cinterop.useContents
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.ContextMenuItem
import org.thisisthepy.compose.window.DoubleClick
import org.thisisthepy.compose.window.FieldText
import org.thisisthepy.compose.window.FramePresentLog
import org.thisisthepy.compose.window.FramePresentRecord
import org.thisisthepy.compose.window.SystemTheme
import org.thisisthepy.compose.window.ScreenPointer
import org.thisisthepy.compose.window.WindowBounds
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.WindowListener
import org.thisisthepy.compose.window.WindowMeasurement
import org.thisisthepy.compose.window.WindowPlatform
import org.thisisthepy.compose.window.WindowVisibility
import org.thisisthepy.compose.window.systemEditMenu
import org.thisisthepy.compose.window.scene.ComposeWindowHost
import org.thisisthepy.compose.window.scene.runComposeWindow
import platform.AppKit.NSApplication
import platform.AppKit.NSEvent
import platform.AppKit.currentEvent
import platform.AppKit.NSMenu
import platform.AppKit.NSMenuItem
import platform.AppKit.NSWindowStyleMaskFullScreen
import platform.CoreGraphics.CGPointMake
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSMakeSize
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode

/** Where [WindowConfig] asks the window to open, when it gives both coordinates. */
private fun WindowConfig.topLeft(): Pair<Int, Int>? {
    val left = x ?: return null
    val top = y ?: return null
    return left to top
}

/** The virtual key code of Escape. */
private const val KEY_ESCAPE = 53

private val EMPTY_CONTENT: @Composable () -> Unit = {}

/**
 * The [WindowPlatform] of the Kotlin/Native macOS window.
 *
 * An operating system layer around [MacosWindow]: it opens the window, pumps the run loop,
 * reads the size and scale, and presents.
 *
 * Input events reach the Compose scene via [ComposeWindowHost] through [WindowListener.onEvent].
 * Theme changes, the close request and context menu choices are reported through the listener.
 */
class MacosWindowPlatform(
    private val content: @Composable () -> Unit = EMPTY_CONTENT,
) : WindowPlatform, PlatformCompositionLocals {
    override val name: String = "macos-kotlin-native"

    /** One record per [present], so a test can ask whether any frame was drawn at the wrong size. */
    val presentLog = FramePresentLog()

    var window: MacosWindow? = null
        private set
    private var listener: WindowListener? = null
    private var internalHost: ComposeWindowHost? = null
    private var inPump = false
    private val pasteboard = GeneralPasteboard()
    private val clipboard = MacosClipboard(pasteboard)
    @Suppress("DEPRECATION")
    private val clipboardManager = MacosClipboardManager(pasteboard)

    /**
     * Whether the window puts up an edit menu of its own (Cut, Copy, Paste, Select All) on a
     * right click. The choice is turned into the shortcut it is named after by the scene, so
     * the field that has focus receives it as it would from the keyboard and an input method's
     * composition is left where it was.
     *
     * Off by default. Compose on this platform answers a right click in a text field with the
     * system's `NSMenu` itself ([systemTextMenu]), built from what the field allows, and with
     * the application's own menu where it gives a dropdown or toolbar provider: a menu of the
     * window's own would be a second one.
     */
    var nativeEditMenu: Boolean = false

    /**
     * Whether a text field's menu is the system's `NSMenu`. Compose's foundation on macOS puts
     * one up, holding the field's own entries, on its new context menu path, and draws a menu
     * of its own on the old one; so the window turns
     * `ComposeFoundationFlags.isNewContextMenuEnabled` on when it opens, before the content is
     * composed. A right click then puts up one menu, the system's (FR-33.1). The flag is the
     * process's: set this false before [open] to leave it as the application set it.
     */
    var systemTextMenu: Boolean = true
    private val idleSoak = IdleSoak()

    /** Where the input method was last told the caret is, in points from the content's top left. */
    var imeSpot: Pair<Int, Int> = 0 to 0
        private set

    internal fun attachWindow(win: MacosWindow) {
        window = win
    }

    private var follow: Pair<Float, Float>? = null

    override val supportsMultipleWindows: Boolean get() = true

    // The interval set in System Settings, Desktop & Dock or Accessibility, Pointer Control.
    override val doubleClickMillis: Long get() = DoubleClick.fromSeconds(NSEvent.doubleClickInterval)

    override fun open(config: WindowConfig, listener: WindowListener): Boolean {
        this.listener = listener
        if (systemTextMenu) ComposeFoundationFlags.isNewContextMenuEnabled = true
        MacosProcess.install()
        var created = window
        if (created == null) {
            val minimum = if (config.minWidth > 0 || config.minHeight > 0) {
                config.minWidth.coerceAtLeast(0).toDouble() to config.minHeight.coerceAtLeast(0).toDouble()
            } else {
                null
            }
            created = MacosWindow(
                name = config.title,
                width = config.width,
                height = config.height,
                minimumSize = minimum,
                chrome = MacosWindowChrome.of(config.chrome, config.titleBar).also { macosTitleBar = it.toTitleBar() },
                topLeft = config.topLeft(),
                resizable = config.resizable,
                decorated = config.decorated,
                transparent = config.transparent,
            )
            created.initWindow()
            window = created
        }
        if (this !in MacosProcess.platforms) MacosProcess.platforms += this
        // The display clock's tick draws the host's frame, the only place one is drawn.
        created.onDisplayTick = { this.listener?.onDisplayTick() }
        created.onEvent = { event ->
            if (event.kind == WindowEvent.KEY_DOWN && event.keyCode == KEY_ESCAPE) MacosProcess.escapePressed = true
            this.listener?.onEvent(event)
            // Under NSApplication.run nobody turns the host, so what it heard is handed to
            // the scene here and a frame is asked for. Inside a turn this does nothing and
            // the turn drains the log as before.
            if (created.host?.deliverHeard() == true) created.requestFrame()
        }
        created.onContextMenu = if (nativeEditMenu) {
            { showContextMenu(systemEditMenu(clipboardHasText = pasteboard.hasText())) }
        } else {
            null
        }
        created.onClose = {
            this.listener?.onCloseRequested() ?: true
        }
        created.onFocus = { focused ->
            this.listener?.onFocusChanged(focused)
        }
        created.onScaleChanged = { scale ->
            this.listener?.onScaleChanged(scale)
        }
        idleSoak.reset()

        if (content !== EMPTY_CONTENT && internalHost == null) {
            val host = ComposeWindowHost(
                platform = this,
                config = config,
                surfaceFor = ::macosWindowSurface,
                padContentForCaption = false,
                content = content,
            )
            internalHost = host
            created.host = host
            host.open()
        }
        return true
    }

    /**
     * The clipboard and the clipboard manager Compose's text fields use, backed by the
     * general pasteboard. Provided explicitly, so whether copy, cut and paste work is this
     * window's own doing and not a default's.
     */
    @Composable
    @Suppress("DEPRECATION")
    override fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalClipboard provides clipboard,
            LocalClipboardManager provides clipboardManager,
        ) { content() }
    }

    /**
     * Services every window of the process. The run loop is the process's, so one wait serves all
     * of them: the caller pumps once per turn, on any one instance. An instance pumped after
     * another in the same turn does not wait again (see [PumpTurn]), so pumping every instance
     * each turn costs one wait, not one per window.
     */
    override fun pump(timeoutMillis: Long) {
        val wait = if (MacosProcess.turn.claim(this, uptimeNanos(), timeoutMillis)) timeoutMillis else 0L
        val host = internalHost
        if (host != null && !inPump) {
            inPump = true
            try {
                host.turn(wait)
                // The other windows' scenes get a turn that does not wait.
                for (other in MacosProcess.platforms.toList()) {
                    if (other !== this) other.turnHostWithoutWaiting()
                }
            } finally {
                inPump = false
            }
        } else {
            NSRunLoop.currentRunLoop.runMode(
                NSDefaultRunLoopMode,
                beforeDate = NSDate.dateWithTimeIntervalSinceNow(wait / 1000.0),
            )
            val current = window
            val sink = listener
            if (current != null && sink != null) {
                idleSoak.step(current, sink)
            }
        }
        for (each in MacosProcess.platforms.toList()) each.reportWindowChanges()
    }

    private fun turnHostWithoutWaiting() {
        val host = internalHost ?: return
        if (inPump) return
        inPump = true
        try {
            host.turn(0L)
        } finally {
            inPump = false
        }
    }

    /** The reports a pump turn owes this window: its move, and the follow in progress. */
    private fun reportWindowChanges() {
        val current = window ?: return
        // Every window, every turn: the check is a clock read, and a purge happens once.
        current.purgeIfIdle()
        val sink = listener ?: return
        stepFollow()
        if (current.movedPending) {
            current.movedPending = false
            bounds()?.let { sink.onMoved(it) }
        }
    }

    internal fun reportTheme() {
        listener?.onThemeChanged(systemTheme())
    }

    // ---- several windows ----------------------------------------------------------------------

    override fun setPosition(x: Int, y: Int) {
        window?.window?.setFrameTopLeftPoint(topLeftToAppKit(x.toDouble(), y.toDouble()))
    }

    override fun setContentSize(width: Int, height: Int) {
        val w = window?.window ?: return
        val left = w.frame.useContents { origin.x }
        val top = w.frame.useContents { origin.y + size.height }
        w.setContentSize(NSMakeSize(width.toDouble(), height.toDouble()))
        w.setFrameTopLeftPoint(CGPointMake(left, top))
    }

    override fun bounds(): WindowBounds? {
        val w = window?.window ?: return null
        val rect = w.frame.useContents {
            appKitRectToTopLeft(origin.x, origin.y, size.width, size.height, primaryScreenHeight())
        }
        return WindowBounds(wholePoints(rect.x), wholePoints(rect.y), wholePoints(rect.width), wholePoints(rect.height))
    }

    override fun focus() {
        val w = window?.window ?: return
        if (w.miniaturized) w.deminiaturize(null)
        w.makeKeyAndOrderFront(null)
        NSApplication.sharedApplication().activateIgnoringOtherApps(true)
    }

    override val isKey: Boolean get() = window?.window?.keyWindow == true

    /** The native views of the window, beside the scene; null until [open] made the window. */
    override val nativeViews: org.thisisthepy.compose.window.NativeViews? get() = window?.nativeViews

    override fun pointerOnScreen(): ScreenPointer? {
        val primaryHeight = primaryScreenHeight()
        val at = NSEvent.mouseLocation.useContents { flipPoint(x, y, primaryHeight) }
        return ScreenPointer(at.first.toFloat(), at.second.toFloat(), primaryButtonDown(NSEvent.pressedMouseButtons))
    }

    override fun followPointer(anchorX: Float, anchorY: Float): Boolean {
        if (window == null) return false
        if (pointerOnScreen()?.primaryDown != true) return false
        MacosProcess.escapePressed = false
        follow = anchorX to anchorY
        return true
    }

    /** One turn of a follow: end it on Escape or on release, otherwise put the anchor under the pointer. */
    private fun stepFollow() {
        val anchor = follow ?: return
        val w = window?.window
        if (w == null) {
            follow = null
            return
        }
        if (MacosProcess.escapePressed) {
            follow = null
            MacosProcess.escapePressed = false
            listener?.onFollowEnded(true)
            return
        }
        val pointer = pointerOnScreen()
        if (pointer == null || !pointer.primaryDown) {
            follow = null
            listener?.onFollowEnded(false)
            return
        }
        val titleBar = w.frame.useContents { size.height } -
            w.contentRectForFrameRect(w.frame).useContents { size.height }
        val top = followFrameTopLeft(
            pointer.x.toDouble(), pointer.y.toDouble(), anchor.first.toDouble(), anchor.second.toDouble(), titleBar,
        )
        w.setFrameTopLeftPoint(topLeftToAppKit(top.first, top.second))
    }

    override fun measure(): WindowMeasurement =
        window?.measure() ?: WindowMeasurement(0, 0, 1f)

    /** Drawn on the window's display clock: a turn asks, a tick draws (docs/frame-clock.md). */
    override val drawsOnDisplayClock: Boolean get() = true

    override fun requestFrame() {
        window?.requestFrame()
    }

    /** The time now: the window draws inside AppKit's display, which runs on the refresh. */
    override fun frameTimeNanos(): Long = window?.frameTime?.invoke() ?: uptimeNanos()

    /** Reads the window's size now, not when the frame was started, so a resize in between shows. */
    override fun present(drawnWidth: Int, drawnHeight: Int): FramePresentRecord {
        idleSoak.framesPresented++
        val now = measure()
        val record = FramePresentRecord(drawnWidth, drawnHeight, now.width, now.height)
        presentLog.record(record)
        return record
    }

    override fun systemTheme(): SystemTheme = if (systemIsDark()) SystemTheme.Dark else SystemTheme.Light

    override fun setTitle(title: String) {
        window?.window?.setTitle(title)
    }

    override fun setMinimumSize(width: Int, height: Int) {
        window?.window?.contentMinSize = NSMakeSize(width.toDouble(), height.toDouble())
    }

    override fun setVisibility(visibility: WindowVisibility) {
        val w = window?.window ?: return
        val full = (w.styleMask and NSWindowStyleMaskFullScreen) != 0uL
        if (visibility != WindowVisibility.Fullscreen && full) {
            w.toggleFullScreen(null)
        }
        when (visibility) {
            WindowVisibility.Hidden -> w.orderOut(null)
            WindowVisibility.Visible -> {
                if (w.miniaturized) w.deminiaturize(null)
                w.makeKeyAndOrderFront(null)
            }
            WindowVisibility.Minimized -> w.miniaturize(null)
            WindowVisibility.Fullscreen -> if (!full) w.toggleFullScreen(null)
        }
    }

    override fun readClipboardText(): String? = pasteboard.pasteText()

    override fun writeClipboardText(text: String) = pasteboard.copyText(text)

    override fun setImeSpot(x: Int, y: Int) {
        imeSpot = x to y
        window?.imeSpot = imeSpot
    }

    override fun setFieldText(field: FieldText?) {
        window?.setFieldText(field)
    }

    override fun endComposition() {
        window?.endComposition()
    }

    override fun setMaskedTextInput(masked: Boolean) {
        window?.setMaskedTextInput(masked)
    }

    override fun showContextMenu(items: List<ContextMenuItem>) {
        val w = window?.window
        val view = w?.contentView
        if (w == null || view == null) {
            listener?.onContextMenuChosen(-1)
            return
        }
        var chosen = -1
        val menu = NSMenu()
        menu.autoenablesItems = false
        for (entry in items) {
            val item = NSMenuItem()
            item.setTitle(entry.label)
            item.setEnabled(entry.enabled)
            item.setTarget(MenuShortcut { chosen = entry.id })
            item.setAction(platform.darwin.sel_registerName("perform"))
            menu.addItem(item)
            if (entry.separatorAfter) menu.addItem(NSMenuItem.separatorItem())
        }
        val event = NSApplication.sharedApplication().currentEvent
        val at = if (event != null) event.locationInWindow else CGPointMake(0.0, 0.0)
        menu.popUpMenuPositioningItem(null, atLocation = view.convertPoint(at, fromView = null), inView = view)
        listener?.onContextMenuChosen(chosen)
    }

    /**
     * The strip the system's buttons sit in and the radius of the window's corners, measured
     * from the window now, as the native image's window answers.
     *
     * The host asks once a turn, after the pump and outside any change of the window's frame,
     * which is when the title bar is where the frame says it is. The window used to measure
     * inside `setFrameSize` instead, against a layout rect still at the old size, and kept
     * what it read there.
     */
    override fun caption(): org.thisisthepy.compose.window.WindowCaption {
        val current = window ?: return org.thisisthepy.compose.window.WindowCaption.None
        current.measureCaption()
        return current.caption.value.toCommon()
    }

    /**
     * Gives the reader [elements] in place of what the window's own scene says, and hands
     * what the reader asks of them to [WindowListener.onAccessibilityAction].
     */
    override fun setAccessibility(elements: List<AccessibleElement>) {
        val current = window ?: return
        val sink = listener
        current.onAccessibilityAction = { id, action, argument ->
            internalHost?.onAccessibilityAction(id, action, argument)
                ?: sink?.onAccessibilityAction(id, action, argument)
                ?: false
        }
        current.describeFrom(elements)
    }

    override val accessibilityActive: Boolean get() = window?.accessibilityActive == true

    /** The title bar this window was built with, for `macosChromeFindings`. */
    var macosTitleBar: org.thisisthepy.compose.window.MacosTitleBar = org.thisisthepy.compose.window.MacosTitleBar.Normal
        private set

    /** What a reader is told about this application's windows, walked in process. */
    fun accessibilitySnapshot(): org.thisisthepy.compose.window.MacosAxSnapshot =
        org.thisisthepy.compose.window.macos.accessibilitySnapshot()

    /**
     * How the window checked each frame it presented against its size: the `dxc resize:` line
     * and the count of frames drawn at another size.
     */
    val resizeStats: org.thisisthepy.compose.window.ResizeStats? get() = window?.resizeStats

    /** The AppKit window, once [open] has made it. */
    val nativeWindow: platform.AppKit.NSWindow? get() = window?.window

    /** The elements the reader is given now, for a test that asks as a reader would. */
    val accessibilityTree: AppKitAccessibilityTree? get() = window?.reader

    override fun close() {
        follow = null
        MacosProcess.platforms.remove(this)
        MacosProcess.turn.release(this)
        // Let go of first: the host's own close closes this platform again, and a host still
        // held here would close its scene a second time.
        val host = internalHost
        internalHost = null
        host?.close()
        // A masked field focused as the window goes would leave secure input on system-wide.
        window?.setMaskedTextInput(false)
        window?.close()
        window = null
        listener = null
    }
}

/**
 * Opens a macOS window, hosts [content] via [ComposeWindowHost], and runs it until it closes.
 */
fun runMacosWindow(
    config: WindowConfig,
    padContentForCaption: Boolean = false,
    content: @Composable () -> Unit,
): Boolean {
    val platform = MacosWindowPlatform()
    return runComposeWindow(platform, config, ::macosWindowSurface, padContentForCaption, content)
}
