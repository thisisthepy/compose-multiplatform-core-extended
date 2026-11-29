@file:OptIn(
    androidx.compose.ui.InternalComposeUiApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package org.thisisthepy.compose.window.scene

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.platform.PlatformArchitectureComponentsOwner
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import org.thisisthepy.compose.window.DoubleClick
import org.thisisthepy.compose.window.HeldModifiers
import org.thisisthepy.compose.window.ModifierKeys
import org.thisisthepy.compose.window.WindowEvent

/**
 * The window a scene is in, as far as Compose needs to know.
 *
 * Focus starts as held and tracks [org.thisisthepy.compose.window.WindowListener.onFocusChanged],
 * so a window that loses focus hides its text caret and one that never sends focus notices
 * keeps drawing it.
 */
internal class SceneWindowInfo(
    private val size: () -> IntSize,
    private val focused: () -> Boolean = { true },
    private val modifiers: () -> PointerKeyboardModifiers = { PointerKeyboardModifiers() },
) : WindowInfo {
    override val isWindowFocused: Boolean get() = focused()
    override val containerSize: IntSize get() = size()

    /**
     * The modifier keys held, from what the window heard ([SceneModifiers]), so a code editor
     * with no focused field still sees Alt go down and up (fork #337). Without this it reads
     * Compose's global, which only the AWT window sets.
     */
    override val keyboardModifiers: PointerKeyboardModifiers get() = modifiers()
}

/**
 * The modifier keys a window's scene sees held, as snapshot state, so what reads
 * `LocalWindowInfo.current.keyboardModifiers` recomposes when one changes. Every event the
 * window hears passes through [heard]; losing the keyboard lets go of everything.
 */
internal class SceneModifiers {
    private val held = HeldModifiers()
    var value: PointerKeyboardModifiers by mutableStateOf(PointerKeyboardModifiers())
        private set

    fun heard(event: WindowEvent) {
        val before = held.bits
        if (held.heard(event) != before) value = pointerModifiersOf(held.bits)
    }

    fun clear() {
        held.clear()
        value = PointerKeyboardModifiers()
    }
}

/** Compose's modifier state for the shared modifier bits. */
internal fun pointerModifiersOf(bits: Int): PointerKeyboardModifiers = PointerKeyboardModifiers(
    isShiftPressed = bits and ModifierKeys.SHIFT_BIT != 0,
    isCtrlPressed = bits and ModifierKeys.CONTROL_BIT != 0,
    isAltPressed = bits and ModifierKeys.OPTION_BIT != 0,
    isMetaPressed = bits and ModifierKeys.COMMAND_BIT != 0,
)

/** Pointer or keyboard, which decides whether focus is drawn. */
internal class SceneInputModeManager : InputModeManager {
    override val inputMode: InputMode get() = InputMode.Keyboard

    override fun requestInputMode(inputMode: InputMode): Boolean =
        inputMode == InputMode.Keyboard || inputMode == InputMode.Touch
}

/**
 * Compose's defaults with the operating system's double-click interval in place of its own
 * 300 ms, which is shorter than any desktop's: a double click at the pace the user set their
 * system to would otherwise count as two single clicks. The shortest gap between the two
 * presses stays Compose's.
 */
internal class SceneViewConfiguration(
    override val doubleTapTimeoutMillis: Long,
) : ViewConfiguration by PlatformContext.DefaultViewConfiguration

/**
 * Escape as the back gesture, which is what closes a popup, a menu or a dialog in Compose.
 *
 * A key reaches it only after the scene left it alone, as on Compose's desktop window: a field
 * or a popup that does something with Escape keeps it.
 */
internal class SceneBackInput : NavigationEventInput() {
    /** Answers whether [event] was the back gesture, and if so goes back. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown || event.key != Key.Escape) return false
        dispatchOnBackCompleted()
        return true
    }
}

/**
 * Compose's defaults for the lifecycle, the view models and the saved state, with a back
 * dispatcher of this window's own. The default one is shared by every scene in the process, so
 * Escape in one window would go back in whichever window registered last.
 */
internal class SceneArchitectureComponents(
    back: SceneBackInput,
    defaults: PlatformArchitectureComponentsOwner = PlatformContext.Empty().architectureComponentsOwner,
) : PlatformArchitectureComponentsOwner by defaults {
    override val navigationEventDispatcherOwner: NavigationEventDispatcherOwner =
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(back) }
        }
}

/**
 * The platform, as the scene sees it, answered without a toolkit.
 *
 * A field asks to be typed into through `startInputMethod`, and until something answers
 * that, a field can be focused and clicked and stay empty however much is typed at it. Key
 * events are not how text arrives in Compose; an input session is. Everything not
 * overridden has a default that suits a window we own.
 */
internal class ScenePlatformContext(
    size: () -> IntSize,
    private val textInput: SceneTextInput,
    /** Hears every change to the scene's semantics, for the window's accessibility. */
    override val semanticsOwnerListener: PlatformContext.SemanticsOwnerListener? = null,
    /** The operating system's double-click interval, [org.thisisthepy.compose.window.WindowPlatform.doubleClickMillis]. */
    doubleClickMillis: Long = DoubleClick.DEFAULT_MILLIS,
    /** Where Escape goes when the scene did not take it. */
    back: SceneBackInput = SceneBackInput(),
    /** Whether the host window currently holds keyboard focus. */
    focused: () -> Boolean = { true },
    /** The modifier keys held, [SceneModifiers.value]. */
    keyboardModifiers: () -> PointerKeyboardModifiers = { PointerKeyboardModifiers() },
) : PlatformContext {
    override val architectureComponentsOwner: PlatformArchitectureComponentsOwner = SceneArchitectureComponents(back)
    override val viewConfiguration: ViewConfiguration = SceneViewConfiguration(doubleClickMillis)
    override val windowInfo: WindowInfo = SceneWindowInfo(size, focused, keyboardModifiers)
    override val inputModeManager: InputModeManager = SceneInputModeManager()

    override suspend fun startInputMethod(request: PlatformTextInputMethodRequest): Nothing =
        textInput.run(request)
}
