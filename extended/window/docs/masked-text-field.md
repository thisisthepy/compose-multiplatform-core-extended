# A masked text field on the windows (#416, compose-rust #1165)

A field whose text is masked (a password) is treated as one by the windows. Item 1 of #416,
the field's Password semantics for accessibility on every window, is PR #392; this page covers
the rest.

## How a window learns a field is masked

One path, no switches. A focused field opens an input session through `startInputMethod`, and
the request carries the field's `ImeOptions`. A field whose `keyboardType` is
`KeyboardType.Password` or `KeyboardType.NumberPassword` is masked (`isMaskedKeyboard`, scene).
`SceneTextInput` reads it when the session starts and tells `ComposeWindow`, which calls
`WindowPlatform.setMaskedTextInput(true)`; when the session ends (the field lost focus or went
away) it calls `setMaskedTextInput(false)`. The default does nothing, for a window with no
secure input or input method.

`PasswordVisualTransformation` alone does not reach the window: the field that masks its text
also says `KeyboardOptions(keyboardType = KeyboardType.Password)`, as Compose's own password
fields do, and that is what the window reads.

## macOS (Kotlin/Native `native/macos` and GraalVM `graalvm-macos`)

While a masked field has focus:

- **Secure input is on.** `EnableSecureEventInput()`, so no other process reads the keys
  typed. `DisableSecureEventInput()` when it loses focus, so the calls stay balanced; the
  window closing while a masked field is focused turns it off too.
- **The input method is off.** What is being composed is discarded, and the view's input
  context allows only ASCII-capable input sources
  (`allowedInputSourceLocales = [NSAllRomanInputSourcesLocaleIdentifier]`), so no marked text
  is made. The allowed sources are restored (`nil`) on blur.
- **Its text is not handed out.** A macOS window answers an input method with the text near the
  focused field's caret (`WindowPlatform.setFieldText`); for a masked field it is never told any.
- **Edit > Cut and Copy are disabled** in the menu bar the GraalVM window installs
  (`validateMenuItem:` answers NO for `cut:` and `copy:`), and Cut and Copy of the window's own
  right-click text menu likewise. Paste and Select All stay. The Kotlin/Native window installs
  no menu bar of its own; its view does not answer `cut:` or `copy:`, so an application's Edit
  menu finds no target there.

The GraalVM window's C entry is `dxc_native_set_secure_text_input(int32_t on)`, and
`dxc_native_secure_text_input()` answers what it was last set to, for the test.

## Windows (`windows-shared`, used by the Kotlin/Native and GraalVM Win32 windows)

`dxc_native_set_edit_menu` takes one more flag, `DXC_EDIT_MENU_MASKED` (32). With it the edit
menu shows Cut and Copy greyed, whatever the selection, instead of the field having to hide its
selection; Paste and Select All are judged as before. In Kotlin it is
`EditMenuState(masked = true)`, which `win32EditMenuFlags` turns into the flag.

## Tests

- `windows-shared/c/test/win32_shared_test.c`: with `DXC_EDIT_MENU_MASKED`, Cut and Copy are
  disabled even with a selection, also for an undescribed field; Paste and Select All unchanged.
- `common/test/.../LogicTest.kt`: `win32EditMenuFlags(EditMenuState(masked = true))` sets 32.
- `scene/test/.../MaskedTextInputTest.kt`: a focused password field makes the scene call
  `setMaskedTextInput(true)`, and `false` after blur; a plain field calls nothing; `isMaskedKeyboard`
  is true for Password and NumberPassword only.
- `graalvm-macos/native/appkit_window_test.m`: after `dxc_native_set_secure_text_input(1)`
  secure input is on (`IsSecureEventInputEnabled`), the view has no marked text, its input
  context allows only Roman sources and Edit > Copy and Cut validate NO; after `(0)` all three
  are back.
