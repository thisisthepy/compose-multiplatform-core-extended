package org.thisisthepy.compose.window

/**
 * Where a platform layer sends what it hears.
 *
 * Everything arrives on the thread that runs [WindowPlatform.pump], which is the Renderer
 * UI thread. Nothing is queued across threads and nothing needs a lock.
 */
interface WindowListener {
    /** One input or lifecycle event, in the order the operating system produced it. */
    fun onEvent(event: WindowEvent)

    /**
     * The window's display ticked and a frame was asked for: draw it now. Called only by a
     * platform whose [WindowPlatform.drawsOnDisplayClock] is true (docs/frame-clock.md).
     */
    fun onDisplayTick() {}

    /** The system appearance changed. */
    fun onThemeChanged(theme: SystemTheme) {}

    /** The window moved to a display with another scale, or the scale changed. */
    fun onScaleChanged(scale: Float) {}

    /** The operating system's text size changed to [scale] times the default. */
    fun onTextScaleChanged(scale: Float) {}

    /** The user chose [id] from a menu opened by [WindowPlatform.showContextMenu]; -1 if dismissed. */
    fun onContextMenuChosen(id: Int) {}

    /** The window manager asked the window to close. Return true to let it close. */
    fun onCloseRequested(): Boolean = true

    /**
     * A reader asked a control to do something: [id] is the [AccessibleElement.id] it was given,
     * [action] one [AccessibleAction] value, [argument] the new value for
     * [AccessibleAction.SET_VALUE] and null otherwise. Arrives on the thread that pumps, from
     * [WindowPlatform.pump]. Returns whether the scene did it, which the platform reports back
     * to the system where it asks.
     */
    fun onAccessibilityAction(id: Int, action: Int, argument: String? = null): Boolean = false

    /** The window became the key window (receives keyboard input) or lost that place. */
    fun onFocusChanged(focused: Boolean) {}

    /**
     * The window's outer frame moved or changed size, by the user or by [WindowPlatform.setPosition],
     * in screen points. At most once per [WindowPlatform.pump] turn however many steps the move took.
     */
    fun onMoved(bounds: WindowBounds) {}

    /**
     * A [WindowPlatform.followPointer] ended: the primary button was released ([cancelled] false),
     * or the system took the press away or the user pressed Escape ([cancelled] true).
     */
    fun onFollowEnded(cancelled: Boolean) {}
}

/**
 * The operating system layer under one window.
 *
 * Both paths implement it: `native/<os>` through Kotlin/Native interop and `graalvm/<os>`
 * through C and `@CFunction` wrappers. The platform does the OS work (create, pump, present,
 * clipboard, input method position); the common module decides policy. A platform never
 * calls the policy rules the other way round: it reports and applies.
 *
 * The interface is pull-friendly for the GraalVM path and push-friendly for Kotlin/Native.
 * A GraalVM layer reads its C event queue inside [pump] and forwards each record to the
 * listener; a Kotlin/Native layer forwards from its own callbacks inside [pump]. In both
 * cases [pump] is the one place the operating system is read, and [WindowEventLog.read]
 * guards it against being re-entered from a frame drawn inside a resize.
 */
interface WindowPlatform {
    /** A short name for logs and parity tables, such as `macos-native` or `x11-graalvm`. */
    val name: String

    /** Creates and shows the window. Returns false if the operating system refused. */
    fun open(config: WindowConfig, listener: WindowListener): Boolean

    /**
     * Reads whatever the operating system has, waiting at most [timeoutMillis].
     *
     * It returns as soon as there is work: an event, a [wake], and on the Kotlin/Native X11
     * window also the default GLib main context when the process has loaded GLib (a WebKitGTK
     * view does), whose ready sources it dispatches before it returns.
     */
    fun pump(timeoutMillis: Long)

    /**
     * Ends a wait in [pump] early. Any thread may call it, at any time.
     *
     * Work for the window's thread that arrives from another one would otherwise wait for
     * the rest of the frame's wait before the loop noticed it. The default does nothing,
     * for a platform whose [pump] does not wait or is woken by its own event loop.
     */
    fun wake() {}

    /** The drawable's size and scale right now. */
    fun measure(): WindowMeasurement

    /** Asks for one frame. Any number of calls before the frame coalesce into one. */
    fun requestFrame()

    /**
     * True when the window is drawn on its display's clock (docs/frame-clock.md): [requestFrame]
     * schedules one frame on the next display tick, and on that tick the platform calls the
     * host's `drawFrame`. The host's turn then never draws; it asks for a frame instead. False,
     * the default, has the turn draw whenever there is something to draw.
     */
    val drawsOnDisplayClock: Boolean get() = false

    /**
     * When the frame about to be drawn will be on the screen, in nanoseconds on a monotonic
     * clock.
     *
     * An animation advances by the difference between two of these, so this is what makes it
     * move at the speed of the wall clock: a display refreshing at 120 Hz draws twice as many
     * frames as one at 60 Hz, and a frame drawn late covers more time than one drawn on
     * schedule. A platform that knows when the display shows its next frame answers that;
     * one that does not answers the time now. Asked once per frame, on the thread that draws.
     *
     * The default is the time now on the process's monotonic clock.
     */
    fun frameTimeNanos(): Long = monotonicNanos()

    /**
     * Hands the frame just drawn to the display. The result is what the parity resize check
     * counts: the drawn size and the window size at this moment.
     */
    fun present(drawnWidth: Int, drawnHeight: Int): FramePresentRecord

    /** The system's current appearance. */
    fun systemTheme(): SystemTheme

    /**
     * The operating system's text size as a multiplier, 1 when unchanged (see [TextScale]).
     * A platform with no such setting answers 1, as macOS does. A change is reported through
     * [WindowListener.onTextScaleChanged].
     */
    fun textScale(): Float = TextScale.DEFAULT

    /**
     * The operating system's double-click interval in milliseconds (see [DoubleClick]): how
     * long after a press another press still counts towards a double click. The scene gives
     * it to Compose as `ViewConfiguration.doubleTapTimeoutMillis`. Read when the window opens.
     * The default is [DoubleClick.DEFAULT_MILLIS], for a platform that cannot ask.
     */
    val doubleClickMillis: Long get() = DoubleClick.DEFAULT_MILLIS

    fun setTitle(title: String)

    /** Applies a minimum size, in points, to the operating system. */
    fun setMinimumSize(width: Int, height: Int)

    fun setVisibility(visibility: WindowVisibility)

    /** The text on the system clipboard, or null where there is none. */
    fun readClipboardText(): String?

    fun writeClipboardText(text: String)

    /** Where the input method puts its candidate window, in window pixels. */
    fun setImeSpot(x: Int, y: Int)

    /**
     * Makes the input method let go of what it is composing, sending nothing.
     *
     * Called when the focused field has kept the marked text as finished text on its own,
     * which the scene does when a key moves the caret away from it. The input method still
     * holds the same syllable; left alone it would go on composing it and send it again at
     * the new caret. Nothing may reach the listener for this: no commit, because the field
     * has the text already, and the empty composition some input methods send on a cancel
     * is ignored by the scene. The default does nothing, for a window with no input method.
     */
    fun endComposition() {}

    /**
     * The focused field's text near its caret, for an input method that asks the window for it,
     * or null with no field focused or with a password, which is not handed out. Said after a
     * frame, when it changed or an input method's text went in, and at once when the field's
     * session ends. The default does nothing, for a window whose input method does not ask.
     */
    fun setFieldText(field: FieldText?) {}

    /**
     * Whether the focused field is masked (a password), said when its input session starts
     * and again, false, when it ends (#416, `docs/masked-text-field.md`). A macOS window turns
     * secure event input on and keeps the input method off while it is true, and disables
     * Edit > Cut and Copy. The default does nothing, for a window with neither.
     */
    fun setMaskedTextInput(masked: Boolean) {}

    /** Shows a context menu at the pointer. The answer arrives at [WindowListener.onContextMenuChosen]. */
    fun showContextMenu(items: List<ContextMenuItem>)

    /**
     * True for a platform whose context menus are the system's own, put up through
     * [showContextMenu]. A scene on the JVM then hands the platform what Compose's menu holds
     * (a text field's Cut, Copy, Paste and Select All, as the field allows them) and draws no
     * menu of its own, so a right click puts up one menu, the system's. An application that
     * gives its own `LocalContextMenuRepresentation` or `LocalTextContextMenu` keeps its menu
     * and the system's is not put up. False by default, for a platform with no menu of its
     * own, where Compose draws the menu.
     */
    val systemContextMenu: Boolean get() = false

    /**
     * The window's caption as it is now, in points: what the content steps clear of, and whether
     * the scene draws the buttons. Read by the scene before each frame, so a change of style,
     * scale or full screen reaches the content on the next one. The default is no caption.
     */
    fun caption(): WindowCaption = WindowCaption.None

    /**
     * What the window tells a reader who cannot see it: the scene's semantics, flattened, in
     * window points, the whole list. The platform answers the system's questions from the last
     * list it was given. The scene sends changes through [updateAccessibility], whose default
     * calls this. The default keeps nothing, for a platform with no accessibility bridge yet.
     */
    fun setAccessibility(elements: List<AccessibleElement>) {}

    /**
     * What changed in what a reader is told, sent by the scene after a frame in which something
     * did (docs/accessibility-deltas.md): [changed] holds the elements that are new or differ, in
     * the tree's order, [removed] the ids of those that went away, and [all] the whole list after
     * the change. The default hands [all] to [setAccessibility], for a platform that takes whole
     * lists; one that can update its tree element by element overrides this.
     */
    fun updateAccessibility(changed: List<AccessibleElement>, removed: List<Int>, all: List<AccessibleElement>) {
        setAccessibility(all)
    }

    /**
     * Whether a reader is listening: a screen reader or another accessibility client has asked
     * this window something, or the system says one is running. Describing the scene costs about
     * a third of a frame, so the scene describes and pushes only while this is true, and a live
     * resize with nobody listening pays nothing. Read by the scene before each frame; when it
     * turns true the scene describes on the next one. The default is false, for a platform with
     * no accessibility bridge.
     */
    val accessibilityActive: Boolean get() = false

    /**
     * Starts moving the window under the pointer, from a press in an empty part of a caption
     * the scene draws. Returns false where the platform moves the window itself or cannot.
     */
    fun startMove(): Boolean = false

    /** Starts resizing the window from [edge], from a press at that edge. False where the platform does it itself. */
    fun startResize(edge: WindowEdge): Boolean = false

    /** Does what a caption button the scene drew asks: minimise, maximise or restore, close. */
    fun performCaptionAction(action: CaptionAction) {}

    // ---- several windows in one process --------------------------------------------------------
    //
    // Each window is its own WindowPlatform. What the operating system gives the process once
    // (the run loop, the display connection, the message queue) is shared by every instance, and
    // [pump] on any one of them services all of them: events reach the listener of the window
    // they belong to. A caller with several windows pumps once per turn, on one of them.

    /** Whether this platform can have more than one window open at a time. */
    val supportsMultipleWindows: Boolean get() = false

    /** Moves the window's outer frame so its top left corner is at ([x], [y]) screen points. */
    fun setPosition(x: Int, y: Int) {}

    /** Sets the size of the window's content to [width] by [height] points, keeping its top left corner. */
    fun setContentSize(width: Int, height: Int) {}

    /** The window's outer frame in screen points, or null where the platform cannot say. */
    fun bounds(): WindowBounds? = null

    /**
     * Brings the window to the front and makes it the key window. A platform that refuses to let
     * a process take focus (Windows' foreground lock, some X11 window managers) flashes the window
     * instead and reports no [WindowListener.onFocusChanged].
     */
    fun focus() {}

    /** Whether the window is the key window now. */
    val isKey: Boolean get() = false

    /** Where the pointer is on the screen and whether its primary button is held, or null where unknown. */
    fun pointerOnScreen(): ScreenPointer? = null

    /**
     * Moves the window under the pointer on every [pump] turn until the primary button is
     * released, keeping the point ([anchorX], [anchorY]) of the window's content, in points from
     * its top left, under the pointer. Ends with [WindowListener.onFollowEnded]. Returns false
     * where the platform cannot do it or the button is not held now, and then nothing follows.
     */
    fun followPointer(anchorX: Float, anchorY: Float): Boolean = false

    /**
     * The platform views placed in this window, such as a web view the caller made, or null on
     * a platform that cannot place one yet.
     */
    val nativeViews: NativeViews? get() = null

    /** Destroys the window and everything the layer holds for it. */
    fun close()
}
