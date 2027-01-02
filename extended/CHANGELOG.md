# Changes in the fork's own modules (`extended/`)

The upstream changelogs under `compose/` stay upstream's. This one is for the modules this fork
adds: the window modules, the design systems, the skiko scripts and the packaging templates.

## Unreleased

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** A Windows window makes one Direct3D 11 device, not two (compose-rust#59). The D3D11On12
  device is for a machine where the native one cannot be made, and every window made it as well,
  with a wrapper around its draw texture that nothing read. `DXC_METRICS` has a line after the
  device, so what it costs can be read.
- **Fix.** A Windows window at rest holds memory for its own size, not its monitor's
  (compose-rust#59). The texture a frame is drawn into had at least the monitor's size, 33 MB on a
  4K monitor for a window of any size, and never shrank. It now follows the window. The bitmap the
  frames of a resize are drawn into is given back once the window stops changing size.

## 1.13.0-ext.2

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** Korean typed into a macOS window is whole from the first word (compose-rust#1291). The
  input method tries an application out: it inserts a letter, asks where the caret went and
  replaces the letter with the longer syllable. Both macOS windows answered that there was no caret
  and dropped the range, so the first word came out as `ㅎㅏㄴ글`. They answer now with the text near
  the field's caret (`WindowPlatform.setFieldText`), except for a password's, and a text event
  carries the range it replaces (`WindowEvent.replacement`). Backspace goes to the input method
  before the field. An accent picked by holding a key replaces the letter it is for.
- **Fix.** A window closed with the focus in a field tells its platform that the field is gone. The
  session was only cancelled, and a closed window takes no turn that would finish the cancellation,
  so the input method could read a closed window's text in the next one. Text still being composed
  there is let go of as well.
- **Added.** A list tells a reader how many rows it has, those out of sight included, and an item
  which one it is (#506). `AccessibleElement` has `rowCount` and `rowIndex`, filled from
  `CollectionInfo` and `CollectionItemInfo`. macOS reports them as `AXRowCount` and `AXIndex`,
  Windows as the Grid pattern's row count and as position in set and size of set, Linux as the
  object attributes `rowcount`, `posinset` and `setsize`. A grid of several rows and columns gives
  no count.
- **Change.** A Kotlin/Native macOS window that did not ask to be transparent has no
  `NSVisualEffectView` (#507). Every window had one as its content view, switched off and covered
  by the drawing. The content view is now a plain view, and a transparent window has the effect
  view as the lowest view in it. Code that takes the content view for an `NSVisualEffectView` has
  to look for it there.
- **Fixed.** `wake()` ends the wait in `pump` on both macOS windows, as it does on Linux (#464). It
  did nothing there, so work another thread handed over waited until the wait ran out.
- **Breaking.** `MacosTextToolbar` is gone (#464). No window ever provided it, so it was never shown;
  a right click on text puts up the system's menu without it.
- **Fixed.** The caption buttons answer for the top 32 dp of a taller title bar only, as Windows' own
  do, and the strip below them moves the window. The maximise button's Snap Layouts area was as
  tall as the strip (compose-rust#1413).

### Design systems

- **Breaking.** The neutral components of `org.thisisthepy.compose.adaptive` have material3's names
  (compose-rust#39): `AdaptiveButton` is `Button`, `AdaptiveText` is `Text` and `AdaptiveSurface` is
  `Surface`. `AdaptiveDivider` is two, as in material3: `HorizontalDivider`, and `VerticalDivider` for
  what was `vertical = true`. The old names are gone. A file that also imports material3's own needs
  an alias for one of the two.
- **Added.** `CaptionStyle.buttonsAtTop`, true for Fluent, says that the buttons sit at the top of a
  caption taller than they are (compose-rust#1413).
- **Breaking.** `CaptionTitlePlacement` and `CaptionStyle.titlePlacement` are gone. A top app bar draws
  its title on every platform, macOS included, because a macOS window with a bar of its own shows no
  system title (compose-rust#1412). Code that read or set the value drops it.

## 1.13.0-ext.1 (2027-01-02)

### Base and coordinates

- **Change.** The fork is on JetBrains' stable `v1.13.0` (upstream `81dc27113bb`; Jetpack Compose
  1.13.0 and Material 3 1.5.0 redirects, Kotlin 2.4.20 and skiko 0.156.1 unchanged from rc01), and
  everything publishes as `1.13.0-ext.1` (#350). The rc line ends at `1.13.0-rc01-ext.3`: there is
  no rc-to-stable compatibility layer and the rc versions are not republished. A consumer moves its
  one version.
- **Removed.** Upstream's stable drops Material 3's experimental `ComponentStyles` and
  `ComponentProperties` (androidx material3 1.5.0); code that used them from rc01 no longer compiles.

### Compose modules (`org.thisisthepy.compose`)

- **Fix.** In `ui-test` on skiko targets (desktop, native, web), `cancel()` in
  `performTouchInput` and `performMouseInput` cancels the gesture in the content as Android's
  `ACTION_CANCEL` does: the pressed pointers end with a consumed up, so `tryAwaitRelease()` returns
  false and no tap fires. It was a no-op. A mouse event after the cancel is not pressed. (#196)

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** The Kotlin/Native macOS window calls `MacosWindow.onElements` again, with the whole
  element list each time the reader is given one; it had been declared and never called (#228).
- **Feature.** The macOS windows set the pointer by CSS cursor keyword (#301): the Kotlin/Native
  `MacosWindow.setCursorShape(CursorShape)` and the GraalVM `setPointerShape(CursorShape)`
  (C `dxc_native_set_cursor_appkit`) set the `NSCursor` that `CursorShape.appKit` names, vertical
  I-beam, contextual menu, drag copy and link, not-allowed and the one-sided resizes included, and
  hide the pointer for `None`. The six-shape `setPointerShape(Int)` is unchanged for its callers.
- **Feature.** The GraalVM Linux and Windows windows set the pointer by CSS cursor keyword
  (#283): `X11Window.setCursorShape(CursorShape)` sets the X cursor font glyph
  `CursorShape.x11Font` names through the new C `dxc_native_set_cursor_font`, and
  `Win32GraalWindow.setCursorShape(CursorShape)` the system cursor `CursorShape.win32Idc` names
  through `dxc_native_set_cursor_id`, the tables and calls the Kotlin/Native windows use. Every
  keyword has its shape, and `None` hides the pointer. The six-shape `setCursor(Int)` is
  unchanged for its callers.
- **Feature.** A webview says whether it takes calls: `WebView.state` is `WebViewState.Creating`,
  `Ready` or `Gone`, and `WebViewListener.onStateChanged` reports each change before `onReady`,
  `onFailed` or `onProcessGone`. Calls other than `focus` and `destroy` do nothing unless Ready,
  and `evaluateJavaScript` then fails at once; a script still running when the page's process
  ends fails with why. A view whose process ended is Gone for good on every system: destroy it
  and create another. WebView2 no longer reports an iframe's, the GPU's or a helper process's
  ending as `onProcessGone`, since the page stays. A `focus` asked for while Creating is done once
  the view is Ready, after `onReady`; `focus(Next)` and `focus(Previous)` put the page's first or
  last element in focus on every system. `WebView` has a new member, `state`: an implementation
  outside the fork adds it. See `window/docs/webview-host.md` §4.1 and §5. (#360)
- **Feature.** The webview host takes `WebViewConfig.allowedOrigins` (#357): the origins whose
  pages talk to the host, as `scheme://host[:port]`. A message from any other page never reaches
  `onMessage`, and `postMessage` sends it nothing. Null, the default, keeps the application's own
  origins as before; a set is the whole list. A malformed origin fails the config.
- **Fix.** A page's `fetch` or `XMLHttpRequest` to the application's own scheme is settled on Windows.
  WebView2 left it waiting for ever, with no error, because the host answered without a reason
  phrase; only documents loaded. Local folders (`WebViewConfig.folder`) are read this way too (#359).
- **Feature.** The webview host serves a local folder, `WebViewConfig.folder =
  WebViewFolder(path, origin)` (#359), at a custom origin such as `site://app`, never as `file://`:
  only files under the folder, to GET, with a `Content-Type` from the extension; a folder, a
  missing file or a path that leaves it is 404, with no listing. The C contract adds
  `dxc_webview_respond_file`, which every backend and the native image implement, and
  `NativeWebViewCalls` adds `respondFile`: an implementation of its own must add it.
- **Fix.** A drag that starts on a button in a caption bar no longer moves a macOS window and
  presses the button as well, on the Kotlin/Native and the GraalVM window (#432). Both windows now
  move only by a press the scene gives them with `startMove()`. The window moves once the pointer
  goes, with the pressed point under it, and the second press of a double click does what the user
  chose for title bars in System Settings. The scene hears the press end when the system takes the
  pointer. `dxc_native_window_begin_drag(0)` does the same on the GraalVM window, where it did
  nothing.
- **Feature.** `native/windows` (new module, `org.thisisthepy.compose.window:native-windows`,
  `mingwX64`): the Compose scene on the Kotlin/Native Win32 window of `windows-shared`.
  `windowsWindowSurface` draws with Skia over Direct3D 12 on the window's swapchain, and on the
  CPU into the window's bitmap while an edge is dragged; `runWindowsWindow` opens and runs a
  window as `runMacosWindow` does. `scene` gains `mingwX64`, and `Win32WindowPlatform.nativeWindow`
  gives the opened `Win32NativeWindow`. The "Extended publish" workflow publishes `native-windows`
  and `windows-shared` from a new `windows` job (windows-2022) and requires both in the bundle.
  See `window/docs/native-windows.md`. (#343)
- **Fix.** On the Windows window, a new size whose draw texture could not be made is asked for
  again by the next frames (three in a row at most) instead of being dropped until the window is
  given another size. The branch of `dxc_native_frame_begin` that handled a refused swapchain
  refit, which the one DirectComposition route never takes, and its log are removed.

### Building the fork

- **Check.** The full public API check (`check-public-api.yml`, ci.yml's `check_public_api`)
  checks every target's klib dump, Windows (`mingwX64`) included: it builds skiko's Kotlin half
  for mingwX64 (`extended/skiko/build-skiko-mingw.sh --kotlin-only`) and then runs `jbApiCheck`
  with no target turned off. The modules with a mingwX64 target are collection, runtime,
  runtime-annotation, runtime-saveable, runtime-retain, runtime-test-utils, ui, ui-backhandler,
  ui-geometry, ui-graphics, ui-skiko, ui-test, ui-text, ui-tooling-preview, ui-unit, ui-util,
  animation, animation-core, foundation, foundation-layout, material, material-icons-core,
  material-ripple, material3, material3-ripple, and the lifecycle, navigationevent and
  navigation3 modules built here; each klib dump (`api/*.klib.api`) lists `mingwX64`. Material's
  navigation, the adaptive family, the navigation suite, material3-window-size-class,
  animation-graphics and navigation-compose have none, as they have no Linux target (f6cc96d):
  they ask for artifacts with no Windows variant. `extended/compose/tests/public-api-mingw.test.sh`
  keeps it so, and the check runs it first (#120).

### Design systems (`org.thisisthepy.compose.designsystem`)

- **New.** Every design system is published for `mingwX64`, the fork's Windows target, beside the
  targets it had. Until now a Windows Kotlin/Native application could not resolve one, although the
  window and Compose under it were there. The adaptive theme picks Fluent on Windows.

### Publishing

- **Fixed.** Code shared by the desktop and a native target sees `org.jetbrains.skia` through
  `ui-graphics`, with no skiko dependency of its own (#436). The desktop modules named the fork's
  `skiko-awt` and the others JetBrains' `skiko`, and shared code sees only what every target takes
  from one module. Every module now names `org.thisisthepy.compose.skiko:skiko`, a root that sends
  the desktop to the fork's `skiko-awt`, `mingwX64` to its `skiko-mingwx64` and every other target
  to JetBrains' klib. The POMs of the `mingwX64` modules also name that `skiko-mingwx64` instead of
  one JetBrains does not publish.
- **Added.** Releases on Maven Central carry tvOS and watchOS (`tvosArm64`, `tvosSimulatorArm64`,
  `watchosArm64`, `watchosArm32`, `watchosSimulatorArm64`) of `runtime`, `runtime-saveable`,
  `navigation-common` and `navigation-runtime`, as upstream does (#434).

## 1.13.0-rc01-ext.3 (2026-12-28)

This version is published to local Maven repositories only, not to Maven Central. The design systems
below do not fit code written against `1.13.0-rc01-ext.2`.

### Compose modules (`org.thisisthepy.compose`)

- **Changed.** A font made from Skia data is `SkiaDataFont(identity, getData, weight, style,
  variationSettings)` in ui-skiko, in place of `Font(identity, data, weight, style)`. It asks for
  the data each time a typeface is loaded and keeps none, so its owner can let go of the file while
  Compose's caches still hold the font, and it takes the settings of a variable font
  (compose-rust#1042).

### Design systems (`org.thisisthepy.compose.designsystem`)

- **Added.** Every module is published for Linux arm64 (`linuxArm64`) and Windows (`mingwX64`) as
  well (compose-rust#39). `designsystem-adaptive` picks Fluent on Windows.
- **Changed (breaking).** A `DesignSystem` holds one scheme's tokens and its `rules`; how a control
  looks is answered by `ComponentRules`, which reads a `DesignTheme` (compose-rust#39).
  `system.button(variant)` is `system.rules.button(variant, SystemTheme(system))`, and the material,
  motion, badge, split pane and code editor moved the same way. `ButtonStyle` names a `Shape`
  rather than a role, a missing border is a width of zero rather than null, and a ripple is
  `rules.press(theme)`. `rules.elevation` returns a `Modifier`.

  Old and new names, compared from the public API of the `1.13.0-rc01-ext.2` jars and of this
  version. The table holds for the `DesignSystem` interface and for all six systems that `ext.2`
  had (Material 3, Cupertino, Fluent, GNOME, Breeze, Deepin): their members were the same and
  changed the same way. `theme` is a `DesignTheme`, and `SystemTheme(system)` makes one.

  | `ext.2` | `ext.3` | |
  |---|---|---|
  | `id` | `id` | unchanged |
  | `isDark` | `isDark` | unchanged |
  | `color(ColorRole)` | `color(ColorRole)` | unchanged |
  | `type(TypeRole)` | `type(TypeRole)` | unchanged |
  | `shape(ShapeRole)` | `shape(ShapeRole)` | unchanged |
  | `space(SpaceRole)` | `space(SpaceRole)` | unchanged |
  | none | `rules` | new |
  | `button(ButtonVariant)` | `rules.button(ButtonVariant, theme)` | moved; `ButtonStyle` has other fields |
  | `badge()` | `rules.badge(theme)` | moved; `BadgeStyle` has other fields |
  | `codeEditor()` | `rules.codeEditor(theme)` | moved; `CodeEditorStyle` has other fields |
  | `splitPane(WidthClass)` | `rules.splitPane(WidthClass, theme)` | moved; `SplitPaneStyle` has other fields |
  | `motion` | `rules.motion` | moved; `Motion` has more fields |
  | `elevation(Dp, Color)` | `rules.elevation(Modifier, Dp, Shape, theme)` | moved; returns a `Modifier`, not an `ElevationStyle` |
  | `material(ColorRole)` | `rules.material(MaterialRole, theme)` | moved; takes `Thin`, `Regular`, `Thick` or `Chrome` |
  | `control(ControlKind)`, `progress(Boolean)`, `divider()` | `rules.controls(theme)` | moved into one `ControlsStyle` |
  | `field()` | `rules.field(theme)` | moved |
  | `scroll()` | `rules.scroll(theme)` | moved |
  | `icons()` | `rules.icon(IconRole, theme)` | moved; asked for each icon |
  | `picker(PickerKind)` | `rules.pickers` | moved |
  | `overlay(OverlayKind)` | `rules.container(ContainerRole, theme)`, `rules.sheet(WidthClass, theme)`, `rules.overlayMotion(OverlayKind, theme)` | split |
  | `navigation(NavigationKind)` | `rules.navigation(WidthClass, theme)`, `rules.tabs(theme)` | split |

  The companion objects keep their names and signatures:

  | System | `Companion`, `Light`, `Dark` | `of(isDark)` |
  |---|---|---|
  | `Material3DesignSystem` | unchanged | none, as before |
  | `CupertinoDesignSystem` | unchanged | none, as before |
  | `FluentDesignSystem` | unchanged | none, as before |
  | `GnomeDesignSystem` | unchanged | unchanged |
  | `BreezeDesignSystem` | unchanged | unchanged |
  | `DeepinDesignSystem` | unchanged | unchanged |
  | `LiquidGlassDesignSystem` | new | new |

  `cupertino.shape(ShapeRole.Medium)` is called as before. The material is called like this, and a
  role that names no material of its own is still `cupertino.color(role)`:

  ```kotlin
  // ext.2
  cupertino.material(ColorRole.Surface)
  // ext.3: Thick and Chrome for what Surface and SurfaceContainer were, Thin and Regular for SurfaceVariant
  cupertino.rules.material(MaterialRole.Thick, SystemTheme(cupertino))
  ```

  Also gone: `LocalDesignSystem` (now `LocalDesignTheme`), `ElevationStyle`, `ControlKind`,
  `ControlStyle`, `NavigationKind`, `OverlayStyle`, `OverlayPresentation`, `OverscrollBehaviour`,
  `PickerKind`, `PickerPresentation`, `PickerStyle`, `SplitHandleStyle` (now `SplitHandle`),
  `TabIndicator`, `TitleAlignment`, `IconRole.Remove`, `IconRole.Copy`, `IconRole.Paste`,
  Cupertino's `CupertinoSurface`, `cupertinoInsetSurface`, `cupertinoShadow` and the constants of
  `CupertinoDesignSystem`, and Fluent's `fluentSurface`.

- **Added.** `ComponentRules` also answers containers, sheets, navigation, tabs, chips, the floating
  action, messages, fields, pickers, captions, menus and overlay motion, and `ControlWidgets` draws
  the controls. Liquid Glass is a system of its own, `LiquidGlassDesignSystem`, and is the default
  on macOS and iOS, in place of Cupertino. The default on the web is Fluent, in place of
  Material 3.
- **Changed.** The tokens are the ones compose-rust's renderer draws with. Cupertino's controls are
  cornered at 10 dp, Fluent's spacing starts at 2 dp, and Material 3 cuts its corners on the
  expressive ladder. Acrylic is Fluent's material, and Cupertino's glass comes in four thicknesses.

### Window modules (`org.thisisthepy.compose.window`)

- **Change.** A Kotlin/Native macOS window that has drawn nothing for five seconds makes its layer's
  surfaces exactly its own size. While the size changes they are still rounded up to 256 pixels,
  so that a drag makes few of them. The layer keeps three, so by calculation a 1440 by 900 window
  holds 14.8 MB of them in place of 18.0. It takes one frame after each new size, and Skia's GPU
  cache is emptied at the next rest.
- **Fix.** A macOS window that closes as the application's loop ends leaves the screen (#491). AppKit
  fades it out and only the run loop draws the fade, so it stayed for as long as the process went
  on. An application that runs in `NSApplication.run()` calls the new `MacosApplicationLoop.run()`
  instead.
- **Fix.** A Kotlin/Native macOS window reports files dragged over it, leaving it and dropped on it
  (`FILES_ENTERED`, `FILES_EXITED`, `FILES_DROPPED`), as the other windows do (#489). It took the
  drop and told nobody. The files are read as file URLs, one for each file.
- **Fix.** An icon of any size can be given to an X11 window (#493). It is sent at 256 pixels a
  side at most, where it went to the server at full size for every window, and one of 2048 pixels
  was longer than a request may be, which ends the process. `X11Window.setIcon(rgba, width,
  height)` is new on Kotlin/Native; the GraalVM window's call stays as it was.

- **Fix.** On macOS a drag read after its button came up still says the button was held, and a move
  read after a later press says none was (#483). The scene was told what the system had down when
  the event was read, so it made a release or a press of its own in the wrong place.

- **Feature.** With `COMPOSE_WINDOW_POINTER_LOG=1` a Kotlin/Native macOS window writes a line on
  standard error for each mouse event: what AppKit sent, the buttons the system has down, and what
  the scene was given. It writes places, buttons and times, and no text (dioxus-compose#374).

- **Feature.** A macOS window takes the height of the bar the application draws under the title bar
  (compose-rust#1302): `WindowConfig.titleBarHeight`, `MacosWindow.setTitleBarHeight(points)` on
  Kotlin/Native and `NativeWindow.setTitleBarHeight(points)` on GraalVM. The window buttons are
  centred in it, the caption is that high, and both hold through resizes, a new title or
  appearance and full screen. The height is held between 28 points and the system's own bar.
  Without it nothing changes.

- **Fix.** A request to quit a macOS application makes its loop return, so what the application does
  after the loop is done; AppKit's own answer ends the process inside the loop (compose-rust#1308).
  It covers the Dock, a logout, a shutdown and Quit (Command-Q) in the application menu. On
  Kotlin/Native an application that runs in `NSApplication.run()` calls the new
  `MacosApplicationLoop.install()` first, which also gives it a menu with Hide and Quit, and
  `quitRequested` tells a quit from a last window closed. On GraalVM `isWindowClosed()` answers true.
  `installApplicationMenu()` without a name uses the application's.
- **Fix.** Screen readers on Windows, Linux and macOS hear which option an editable combobox points
  at. The windows matched the option by the combobox's value, which in an editable one is what was
  typed; they now follow its id, `AccessibleElement.activeOptionId`. `struct dxc_element` ends in
  `active_option_id` and is 504 bytes (compose-rust#942).
- **Fix.** `common` compiles as a module for the JVM alone (#441). `Win32Idc` is internal now, in
  place of the annotation that kept it out of an Objective-C header and that Kotlin accepts in
  common sources only; read a cursor's number from `CursorShape.win32Idc`.

- **Fix.** Every window module and design system klib has a short name (`window-common`,
  `window-apple-webview`, `designsystem-cupertino`). Without one, an iOS application or framework
  whose public Kotlin mentions one of their types got the Maven coordinates, colon and all, into
  its generated Objective-C header, which then did not compile (compose-rust#1233).

- **Fix.** A Kotlin/Native macOS window tells a listening reader where things are after the last
  frame of a live resize too. Only the display clock's frames did, so a window that drew nothing
  afterwards left the reader with the old places (compose-rust#1148).

- **Feature.** `WindowSteps.listener` (`org.thisisthepy.compose.window.scene`) hears each step a window
  finishes until its first frame is on the screen: the GPU device, queue and context, the window, the
  scene, the drawable, the drawing, Skia's flush, the GPU finishing, the present. The GPU, window,
  drawable and scheduling steps come from the Kotlin/Native macOS window only (compose-rust#1250).
- **Feature.** `SceneFramePhases.listener` (`androidx.compose.ui.scene`, internal API) is told where
  each phase of a frame starts and ends: recomposition, layout, drawing and, on the desktop windows,
  handing the buffer to the display. It works for every window the toolkit draws, iOS and the web
  included (compose-rust#1146).

- **Removed.** The GraalVM macOS window no longer reads `DXC_LEGACY_RESIZE`, which brought back
  the way it drew a resize before the picture stopped being stretched. Nothing set it.

- **Fixed.** The GraalVM macOS window hides its empty toolbar in full screen, as the Kotlin/Native
  window does, so no opaque band covers the top of the content. It reports no title bar until full
  screen ends or AppKit cannot enter it (compose-rust#1170).
- **Feature.** The macOS windows report the plain title bar's height with their caption:
  `WindowCaption.plainHeight` (common and Kotlin/Native) and `TitleBarMetrics.plainHeight`
  (GraalVM), the bar of a titled window with no toolbar as AppKit frames it on the running
  release (`NSWindow.frameRectForContentRect:styleMask:`), so content that clears only the bar
  can start below it under a unified toolbar too (compose-rust#1223, FR-19.10). It is measured,
  not a constant; it is null on Windows and Linux. `dxc_native_window_title_bar` now fills seven
  floats, the seventh this height: a caller's buffer must hold seven.

- **Fix.** A Kotlin/Native macOS window draws its first frame as it opens
  (`MacosWindow.setContent`), not on its display clock's first tick, so it is never blank
  until the clock first fires; embedders no longer call `ComposeWindowHost.drawFrame()` after
  `setContent` themselves (compose-rust t32c, `docs/frame-clock.md`).

- **Fix.** On the Kotlin/Native macOS window, a native view's frame and visible region set
  before the view is attached are kept and applied when it is attached
  (`MacosNativeViews.attach`). They were dropped, so a view attached after the scene had laid
  out stayed unplaced while the scene stood still.

- **Breaking.** The Windows window has one route, DirectComposition; the GDI route and its
  `DXC_DCOMP` switch are removed (compose-rust #1175). On the GDI route a size change reached
  DWM as two updates, the rectangle and then the copy, and about one drag step in a hundred
  showed a frame of the previous size (compose-rust#926); a DirectComposition step commits its
  frame and size together. The fork's minimum, Windows 10 1809, has everything the route needs
  (Windows 8.1). Where DirectComposition cannot be set up, `dxc_native_window_open` now fails
  with 13 and an error on standard error (`compose-rust: dcomp: error: ...`) instead of opening a
  GDI window, on the Kotlin/Native and GraalVM paths alike. `DXC_RESIZE_SWAPCHAIN`,
  `DXC_RESIZE_HIDE_EARLY`, `DXC_SURFACE_RETURN` and `DXC_PREDRAW_FLUSH`, which named the GDI
  route's swapchain child, are gone too. The resize probe's gates the GDI route had (the bounds
  judge, the judged drags at 2 %, every drag settling within 2 px) are now DirectComposition's.

- **Fix.** A maximise, restore or snap on the Windows window no longer shows a frame of
  another size (#319). Windows hands out the resize token that binds a commit to the window's
  rectangle only inside the size-move loop; every other size change reached DWM as two
  changes, the commit and the rectangle, a composition apart (run 47352794065: on windows-2025
  the new frame cut to the old rectangle, on windows-2022 the old picture at the new origin).
  Now every size change, edge drags included, is painted into the window's GDI redirection
  surface in `WM_SIZE`, which DWM resizes together with the window (the old GDI route measured
  0 and 1 of 114 maximise and restore frames wrong, run 47307919692); at rest frames go to the
  DirectComposition visual. The handoffs show the same picture at the same size on both sides:
  to the redirection surface before the window takes the size, back to the visual in the
  commit of a frame of the new size. Outside a drag that happens before the window takes the
  size, in `WM_NCCALCSIZE`: the frame is drawn, written into the composition surface, DWM is
  waited for once (`DwmFlush`), and the visual comes back in a commit that is not waited for,
  issued from build 22000 8 ms before DWM's next composition and below it right after the
  `DwmFlush` (run 48247728480: 0 wrong of 96 each way on its own build, 5 and 9 the other way).
  The rectangle follows in about 1.5 ms, so the commit cannot land in the old rectangle and is
  on its way when DWM first composes the new one, which DWM otherwise showed with the old
  picture (run 48230774346, states
  runs: 0 of 96 size changes wrong on windows-2022 and 5 of 96 on windows-2025, against 5 and
  19 of 192 with the visual back after `WM_SIZE`). The posted return to the visual is gone. The window keeps its redirection bitmap. The
  one-colour backing behind the frame (`DXC_DCOMP_BACKING`) is gone; it hid part of the fault
  from the probe and was not its cause. `DXC_DCOMP_COMMIT`, `DXC_DCOMP_SHRINK_WAIT`,
  `DXC_DCOMP_DRAG`, `DXC_DCOMP_DRAG_NO_TAKEN_WAIT` and `DXC_DCOMP_DRAG_RULE`, the commit orders
  this replaces, are gone. The synchronized commit (the interop compositor's device, the resize
  token, `DXC_DCOMP_SYNC`) is gone too: a size change commits nothing, so it had nothing left to
  carry. The probe gates the frames at each handoff. Below build 22000 (Server 2022, Windows
  10) about one handoff to the visual in 200 still shows a wrong frame with the immediate commit
  (9 of 1898 over four windows-2022 runs; any deliberate delay was 25 to 40 times worse,
  probe-11), which is accepted: there the gate allows at most 1 wrong frame and 1 wrong handoff
  in each states run, by the build the window logs, and the strip and bounds gates do not count
  that frame again; from build 22000 it allows none (README, "What remains below build 22000").

- **Breaking.** The Windows window has one drawing path: no environment variable chooses how it
  draws, commits or waits. `DXC_DCOMP_COMMIT`, `DXC_DCOMP_SHRINK_WAIT`, `DXC_DCOMP_DRAG`,
  `DXC_DCOMP_SURFACES`, `DXC_DCOMP_UPLOAD`, `DXC_DCOMP_BACKING`, `DXC_DCOMP_DRAG_RULE`,
  `DXC_DCOMP_DRAG_NO_TAKEN_WAIT`, `DXC_DCOMP_SYNC`, `DXC_DRAG_FLUSH`, `DXC_DRAG_PREDRAW`,
  `DXC_RESIZE_PREDRAW`, `DXC_RESIZE_PRIORITY` and `DXC_D3D12_WARP` are no longer read, and their non-default ways
  (the hold of a shrinking drag step among them) are deleted; each default is the path, so a
  window that set none of them draws as before. The window logs the path once it opens
  (`compose-rust: dcomp: one path:`). The remaining
  variables only log, measure or drive the probe (README, "One path, no switches").
  Resize frames are always drawn on the CPU: `dxc_native_set_raster_resize` and Kotlin's
  `Win32Loop.setRasterResize` (and the GraalVM window's `setRasterResize`) are deleted with the
  GPU way of drawing a size change, which a renderer that never called them took. On probe-8
  (run 48623975010) that way showed the old picture in 7 of 47 and 18 of 58 frames on
  windows-2025 and 11 of 40 and 20 of 61 on windows-2022; the CPU frames, gated in the same run,
  took a median 0.9 ms and at most 16.4 ms to draw (README, "One path, no switches").
  The Direct3D 12 adapter is chosen on its own: a hardware one where any makes a device, WARP
  otherwise (a VM or a machine with no GPU, which before needed `DXC_D3D12_WARP=1` and
  otherwise failed to open), logged as `compose-rust: d3d12: adapter: ...`. The Microsoft
  Basic Render Driver, which the GitHub Windows runners list without the software flag, counts
  as no hardware adapter.

- **Feature.** A combobox, its list box and its options reach every screen reader with the
  active option: UIA `ComboBox` / `List` / `ListItem` with a `SelectionItem_ElementSelected` event
  on the active option, AT-SPI `ROLE_COMBO_BOX` / `ROLE_LIST_BOX` / `ROLE_LIST_ITEM` with
  `active-descendant-changed`, web `role="combobox"` / `listbox` / `option` with
  `aria-expanded` and `aria-activedescendant`, and macOS `AXSelectedChildren` and
  `AXLinkedUIElements` in both macOS windows. One rule in common (`activeOptionIndex`) decides the option from the
  combobox's value; see `window/docs/combobox-accessibility.md` (#419, DarkPyonix/compose-rust#942).
  On Windows a UI Automation client reads a real window's combobox, list box and options and
  the `SelectionItem_ElementSelected` event in CI (`win32_uia_combobox_gate`).

- **Fix.** `MacosWindow.onFrameRendered` has one meaning on every path: the scene's frame, from
  the canvas handed to the scene to its drawing flushed and submitted. A display-clock frame used
  to count from before `nextDrawable` to after the present, the compositor's wait included
  (2.6-17.6 ms medians against 0.06-0.37 ms for the same scene), so numbers from the two paths
  could not be compared. (compose-rust fork ask t32b)

- **Feature.** A masked text field is treated as one (#416; its accessibility is #392). The scene
  reads `ImeOptions.keyboardType` (Password or NumberPassword) when a field's input session starts
  and calls the new `WindowPlatform.setMaskedTextInput(true)`, then `false` when it ends. The
  macOS windows (Kotlin/Native and GraalVM) turn on `EnableSecureEventInput` and keep the input
  method off (ASCII-capable sources only, no marked text) while it is on, and the GraalVM
  window's Edit > Cut and Copy are disabled. The Windows edit menu takes `DXC_EDIT_MENU_MASKED`
  (`EditMenuState(masked = true)`), which greys Cut and Copy. See
  `window/docs/masked-text-field.md`.

### Building the fork

- **Fix.** The fork's scripts download from Maven Central through the mirror the build names,
  like its Gradle and Kotlin toolchain builds: `skiko/build-skiko-mingw.sh` takes skiko's root
  files from `COMPOSE_MAVEN_MIRROR`, and `window/kotlin` and `window/kotlin.bat` take the
  Kotlin/Native prebuilt from `KOTLIN_DEFAULT_MAVEN_CENTRAL_URL`, each falling back to
  repo1.maven.org only when it is not set. repo1 answered compose-rust TRAIN 32's Windows
  static kit with 429. The mirror holds every file these ask for.

### Design systems (`org.thisisthepy.compose.designsystem`)

- **New.** `ColorRole.StackFrameHighlight` and `ColorRole.FocusedStackFrameHighlight` (compose-rust's 47 and
  48, ordinals 46 and 47, after `HoverHighlight`), the see-through highlight behind a debugger's paused stack frame line
  and its focused frame (compose-rust #1082). Every system takes Code-OSS's own
  `editor.stackFrameHighlightBackground` (`0x33FFFF66` light, `0x33FFFF00` dark) and
  `editor.focusedStackFrameHighlightBackground` (`0x73CEE7CE` light, `0x4D7ABD7A` dark), as
  ARGB. Liquid Glass takes Cupertino's. (#415)

### Publishing

- **Changed.** `extended/publish-local-all.sh` publishes a version only from the commit tagged with
  it, because any other build would replace that release in the local repository, or be taken for
  it, under the same number. `--dev` publishes it as `<version>-dev`. The "Extended publish local"
  workflow chooses `--dev` by itself then.
- **Changed.** Pushing a release tag no longer starts the upload to Maven Central. A dispatch that
  names the tag does.
- **Fix.** Releases on Maven Central carry Kotlin/JS again (#325). 1.11.1-ext.6 left `js` out
  (`CENTRAL_SKIP_TARGETS`), so a Kotlin/JS consumer of the fork got "No matching variant", and
  the Gradle plugin's 12 JS integration tests failed. The fork is a drop-in for upstream Compose
  Multiplatform, so `extended/publish/check_skip_targets.py` now fails the publish workflow's
  plan when a release would leave out a target upstream publishes the UI stack for (desktop,
  macosArm64, iosArm64, iosSimulatorArm64, js, wasmJs). tvOS and watchOS stay left out.

## 1.13.0-rc01-ext.2 (2026-12-05)

### Compose modules (`org.thisisthepy.compose`)

- **Fix.** Opening a link on the desktop no longer reaches `java.awt.Desktop` when the toolkit is
  off. `createPlatformUriHandler()` returns `DesktopUriHandler` only when
  `ExtendedAwt.available`; otherwise `CommandUriHandler`, which runs `xdg-open`, `open` or
  `rundll32 url.dll,FileProtocolHandler`. A GraalVM native image built with `-Dcompose.awt=false`
  no longer fails on Linux (`ParsingError` in `Desktop.isDesktopSupported`) or on macOS
  (forbidden `java.awt.Component`) when a text link is clicked. (#403, DarkPyonix/compose-rust#1176)
- **Feature.** An embedder can scroll by the mouse wheel as a scrollable does:
  `mouseWheelScrollDelta(event, bounds)` gives the delta and `MouseWheelScrollRun(node, dispatch)`
  runs a wheel run to its end, both `@InternalFoundationApi` (#371, #377).
- **Fix.** A trackpad pull at a scrollable's edge reaches nested scroll (`onPostScroll`) and the
  `OverscrollEffect`, as a touch drag does; the wheel is unchanged (#372, #378,
  DarkPyonix/compose-rust#1116).

### Window modules (`org.thisisthepy.compose.window`)

- **Feature.** A trackpad scroll is a pan with a lift: the macOS windows (Kotlin/Native and
  GraalVM) and the Windows window send `WindowEvent.PAN_START`, `PAN_MOVE` and `PAN_END` (25, 26,
  27) instead of `SCROLL`, and the scene hands them to Compose as `PanStart`, `PanMove` and
  `PanEnd` at the pointer, so a scrollable moves with the fingers and flings on the lift. macOS
  reads NSEvent's `phase` and drops the momentum after the lift (it no longer scrolls a second
  time); the decision is common's `appKitScroll`, used by both windows (the GraalVM window's
  queue carries a raw `scrollWheel:` record, kind 64, decided at drain). Windows reads a precision
  touchpad through DirectManipulation (`c/win32_direct_manipulation.cpp`, `c/win32_pan.h`); DirectManipulation is on every supported Windows, so a failure to set it up is an error: the window
  logs `compose-rust: error: DirectManipulation <call> failed hr=0x<hr>; trackpad stays SCROLL` once, and the touchpad stays `SCROLL`. A mouse wheel is `SCROLL` as before, and Linux X11 is unchanged. Consumers that link
  `dxc_win32_window.lib` themselves add `win32_direct_manipulation.obj`. See
  `window/docs/trackpad-pan.md`. (#401, DarkPyonix/compose-rust#1116)

- **Feature.** The Windows window has the system media transport controls: the media keys and
  the Now Playing flyout (`c/win32_media_controls.c`, `dxc_media_controls_*`), for both the
  Kotlin/Native cinterop and the GraalVM image (`Win32MediaControls`, `@InternalWindowApi`).
  The application starts them once its window is shown, gives them what plays, and drains
  play, pause, seek and skip presses on its UI thread after the wake it registered with
  `dxc_media_controls_set_wake`. Nothing changes for an application that does not call them.
  (DarkPyonix/compose-rust#1168)

- **Feature.** The Windows window says when it cannot be seen: `WindowEvent.WINDOW_HIDDEN` when it
  is minimised or its session is locked, and `WindowEvent.WINDOW_SHOWN` when it is restored or
  maximised and unlocked again, with the reasons (`HIDDEN_MINIMISED`, `HIDDEN_SESSION_LOCKED`) in
  `keyCode`. Both the Kotlin/Native and the GraalVM window send them, from the one C window. It reports
  the window's state only: under FR-96 a desktop player keeps playing while its window is hidden
  or minimised (only iOS and Android pause in the background). The session lock comes from `WTSRegisterSessionNotification`, loaded from
  `wtsapi32.dll` by name (nothing new to link) and unregistered when the window is destroyed (#387).
- **Fix.** The Kotlin/Native X11 window's `pump(ms)` also waits on the default GLib main
  context and dispatches what it has ready in the same call, after the X read and before
  delivery, so a WebKitGTK view's events (load finished, script messages) are no longer a turn
  late (#358). GLib is found with `dlopen(RTLD_NOLOAD)` and used only when the process has
  loaded it; it is not linked, and without it the pump is unchanged. A pump from inside a GLib
  callback does not iterate GLib again, and a context another thread owns is left alone. An
  application that links `native-linux` links `-ldl -lpthread` (empty on glibc 2.34 and later).
- **Feature.** Both X11 windows, Kotlin/Native and GraalVM, take
  `pump(timeoutMillis, extraDescriptors: IntArray)`: the descriptors join the same poll as the X
  connection with `POLLIN`, a readable one ends the wait, and the pump never reads them. This is
  what an app loop waits on a WebView host's `pollDescriptors()` with (compose-rust #1127).
  `pump(timeoutMillis)` is the same call with no descriptors. The GraalVM C library exports
  `dxc_native_pump_fds(double, int32_t *fds, int32_t count)`, which `dxc_native_pump` now
  delegates to; its wait is a `poll` rather than a `select`, so a descriptor above
  `FD_SETSIZE` is waited on too.
- **Feature.** The GraalVM X11 window places native views, as the Kotlin/Native one does:
  `X11Window.nativeViews`, over linux-shared's `x11_native_views.c` bound with `@CFunction`
  (#362). A native image with `graalvm-linux` compiles that file in and links `-lXext` beside
  `-lX11 -lGL`; `-lXext` is required, for the SHAPE calls, and the server needs SHAPE 1.1, as on
  Kotlin/Native. Focus is what the server says: a view taking the focus no longer unfocuses the
  window, and `onFocusChanged` and `isKey` follow the top-level window. `close` detaches every
  view, in the order attached, before the window closes, and `parentHandle` is 0 after it.
- **New.** The OS webview host (`docs/webview-host.md`, #332). `common` has `WebViewHost`,
  `WebView` and the page's bridge script (`window.darkpyonix.postMessage` and its `message`
  event). The new module `apple-webview` (`apple-webview`) has `AppleWebViewHost`,
  the system's WKWebView, one body of Kotlin for macOS and iOS. Its view goes in a native view slot with `NativeViews.attach`. Custom
  schemes may be answered later, from any thread, and the bridge works only for the
  application's own origins.
- **New.** `windows-webview` (`org.thisisthepy.compose.window:windows-webview`): the webview
  host on Windows, `WindowsWebViewHost`, on WebView2 in a child window that goes in a native view
  slot. Its C++ is linked with `WebView2LoaderStatic.lib` (`fetch-webview2-sdk.sh`), so no
  loader DLL ships beside the application. Tab out of a page and its title are now taken from
  any page; messages still only from the application's own.
- **New.** Android in the webview host: `android-webview` (`AndroidWebViewHost`), the
  android.webkit.WebView under the same `NativeWebViewHost`, with androidx.webkit 1.17.1;
  `common` builds for Android too.
- **New.** The webview host on the native image: `graalvm/graalvm-webview`
  (`org.thisisthepy.compose.window:graalvm-webview`), `GraalWebViewHost`, calls every system's
  webview C by name. The three systems now share one C contract, `dxc_webview.h` (with a view tag
  in every callback, and `pump`/`poll_fds` everywhere), and WKWebView is Objective-C
  (`apple_webview.m`) under common's `NativeWebViewHost` on Kotlin/Native too.
- **New.** iOS in the webview host: `apple-webview` (was `native/macos-webview`, not yet
  released) builds the same `AppleWebViewHost` (was `MacosWebViewHost`) for `iosArm64` and
  `iosSimulatorArm64`; `common` builds for both too.
- **Change.** `apple-webview` no longer links WebKit (#384, for compose-rust #1127 NFR-2): the
  first host opens it with `dlopen` and finds its classes by name, so an application on macOS
  or iOS that links the module but makes no webview never loads WebKit. If WebKit cannot be
  loaded, creating the host throws an `IllegalStateException` that says why. A native image
  that compiles `apple_webview.m` drops `-framework WebKit` from its link too.
- **New.** `linux-webview` (`org.thisisthepy.compose.window:linux-webview`): the webview host on
  Linux, `LinuxWebViewHost`, on WebKitGTK 4.1 in a GtkPlug that goes in a native view slot.
  GTK, WebKitGTK and libsoup are opened with `dlopen`; the window loop waits on
  `pollDescriptors()` and calls `pump()` while a view lives. Windows and Linux share one C
  contract and one Kotlin layer above it, common's `NativeWebViewHost`.
- **Feature.** The GraalVM Windows window places native views, as the Kotlin/Native one does:
  `Win32GraalWindow.nativeViews`, over the same `dxc_native_view_*` C. `Win32GraalWindow.close`
  detaches every view, in the order attached, before it destroys the window, and
  `parentHandle` is 0 after it (#363).
- **Fix.** Native views in the Kotlin/Native X11 window follow the common contract (#361). Each
  view sits in a container window of the window's own, which clips it without resizing it and
  is shaped around the holes, for drawing and for the pointer; placement waits for the frame
  to be presented; focus is what the server says (`XGetInputFocus`), so focus moving into a
  view no longer unfocuses the window; the pointer crossing into a view gives the scene
  `POINTER_EXIT`, and a hole gives it `POINTER_ENTER`. An X error on a view the caller
  destroyed no longer ends the process. The server needs SHAPE 1.1: without it `attach`
  refuses every view and says so once on standard error. Building the module needs
  `X11/extensions/shape.h` (libXext's development headers). `parentHandle` is 0 after `close`.
- **Change.** The X11 native views' requests and their error trap are one C file,
  `extended/window/linux-shared/c/x11_native_views.c`, which `native-linux` compiles into its klib
  and the GraalVM X11 window compiles into its image (#374). An application that links
  `native-linux` links `-lX11 -lXext`; `-lXext` is required, for the SHAPE calls. The trap is one
  X error handler per process that chains to the one before it.
- **Fix.** A Kotlin/Native X11 native view whose holes cover all of it no longer shows whole: its
  container's drawing and input shapes are empty, as the GraalVM window's are (#379). The empty
  shape now reaches `dxc_native_view_place` as a non-NULL buffer with a count of 0, which its
  header documents apart from NULL, which clears the shape.
- **Change.** The slot logic of native views is common's, `NativeViewSlots` over a small
  backend, marked `@InternalWindowApi` (an opt-in that is an error): what the platform layers
  share and do not promise. `Win32NativeWindow.nativeViews` is typed `NativeViews` (#363).
- **Removed.** `WindowsNativeViews` and `Win32NativeViewsBackend` (windows-shared), public types
  with no caller outside this repository. Use the `NativeViews` interface that
  `Win32NativeWindow.nativeViews` and `Win32GraalWindow.nativeViews` return; `attached` and
  `detachAll` are the window's own business now, done on close (#363).
- **Feature.** The GraalVM macOS window places native views, as the Kotlin/Native one does:
  `nativeViews` slots above the scene, on a plain root view that holds the Metal view (#364, #380).
- **Performance.** While a screen reader listens, the scene tells it only what changed: a
  semantics change describes that owner's tree again, a layout change only the nodes under it,
  and a frame with neither describes nothing (`WindowPlatform.updateAccessibility`).
  `AccessibilityCache` is removed, and `describeForReaders()` loses its unused `drew` argument
  (#367, #370, DarkPyonix/compose-rust#1148).
- **Fix.** The macOS Kotlin/Native window draws from one clock per window, the display's
  (`WindowPlatform.drawsOnDisplayClock`), so an animation no longer draws faster than the
  display refreshes (#365, #366, DarkPyonix/compose-rust#1144).
- **Removed.** The macOS window's own semantics walk (`NativeSemantics` and its helpers), which
  nothing called. `DeclaredElementRoles` stays (#369).
- **Fix.** The macOS vertical resize probe accepts only a full-height marker square, not a sliver
  caught mid-step (#393, #394).

### Building the fork

- **Fix.** Node comes from nodejs.org and Yarn from its GitHub releases, and from nowhere else, so
  Maven Central's `429 Too Many Requests` no longer fails the Web builds (#376, #391).
- **Fix.** `extended/skiko/build-skiko-mingw.sh` no longer overflows the stack in
  `maven-mirror.init.gradle`: the Centrals it adds back are known by identity, not name (#352).

## 1.13.0-rc01-ext.1 (2026-12-03)

### Base and coordinates

- **Change.** The fork is on JetBrains' `v1.13.0-rc01` (Jetpack Compose 1.12.0-beta01 sources,
  Kotlin 2.4.20, skiko 0.156.1), and everything publishes as `1.13.0-rc01-ext.1` (#349). A
  consumer moves its one version and builds with Kotlin 2.4.20.
- **Removed.** Lifecycle, SavedState, NavigationEvent, WindowManager and the internal annotation
  and collection libraries are no longer published under `org.thisisthepy.compose`, as JetBrains
  stopped too (#3357, #3151): take Google's `androidx.*` artifacts, which cover every target this
  fork ships, Linux and MinGW included.
- **New.** `ui-skiko` and `material3-ripple`, upstream's new modules, are published, with the
  fork's Linux and MinGW targets. `Font(identity, SkData)` lives in `ui-skiko` now.

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** A modifier key pressed or let go alone reaches the scene, and
  `LocalWindowInfo.current.keyboardModifiers` follows the keys held, with no pointer move and no
  focused field (#337, compose-rust #1089). Both macOS windows turn `flagsChanged:` into the
  key's press or release (`AppKitModifierKeys`, shared), the X11 windows number the modifier
  keysyms, and the scene's window info reads what the window heard instead of Compose's global,
  which only the AWT window set. Losing the keyboard lets go of every modifier.
- **Change.** The Win32 window's events are in the shared numbering, as the macOS and X11
  windows' are: a key as its AppKit key code and modifiers as NSEvent's bits (common's
  `Win32Keys`, applied by both readers), with Shift, Control and Alt sided. A consumer that
  mapped the raw virtual keys and the 1/2/4/8 modifier bits itself reads the shared ones now.
  The scene also knows the punctuation keys and Caps Lock.
- **Fix.** The macOS Kotlin/Native full-size window hides its toolbar and clears the caption
  in full screen, removing the opaque band above the content. It restores the previous toolbar
  visibility and windowed caption when full screen ends or AppKit cannot enter it. (#323)

### Design systems (`org.thisisthepy.compose.designsystem`)

- **New.** `ColorRole.HoverHighlight`, the see-through highlight behind a hovered or found range
  in a code editor (compose-rust #1090). Each system's accent at Code-OSS's 15 % (light) and
  25 % (dark); Fluent takes Code-OSS's own `editor.hoverHighlightBackground`. Liquid Glass
  takes Cupertino's.

### Packaging templates (`extended/packaging`)

- **Change.** The templates now hold what compose-rust's packagers ship, because those packagers
  fill them (compose-rust FR-22.6 criterion 11) and may only add to what a template renders.
  `metadata-map.md` says the rule.
  - `flatpak-manifest.json.in` is the part every Flathub manifest has: no `dir` sources, which
    Flathub refuses. The payload (archives by URL and SHA-256, a patchelf module, the window's
    socket, the icons) is the packager's addition. The runtime default is 25.08.
  - `application.manifest.in` carries `asInvoker` beside the DPI awareness and no
    identity or description: it is the one manifest every Windows executable built on
    compose-rust carries, so it has no placeholder.
  - `AppxManifest.xml.in` takes `{{identity_name}}` (the Store's reserved name),
    `{{arch}}`, `{{language}}` and `{{background_color}}` (default `transparent`).
  - `app.metainfo.xml.in` takes `{{summary}}`, `{{developer_id}}` and
    `{{metadata_license}}`; `app.desktop.in`'s `Comment=` is `{{summary}}`.

### Publishing

- **Fix.** The fork's jars keep their license under the coordinate they are published as
  (`META-INF/org/thisisthepy/compose/<library>/LICENSE.txt`), not under the library's androidx
  group. A module that redirects to androidx (`runtime-desktop`, which holds only that license
  and depends on `androidx.compose.runtime:runtime`) put the same entry on the classpath as
  Google's jar, and ProGuard and uber jars met it twice. `extended/compose/check-local.py`
  now fails on a fork jar with anything under `META-INF/androidx/`. (#315)

- **Fix.** A desktop application gets one skiko-awt, this fork's. JetBrains' natives
  (`org.jetbrains.skiko:skiko-awt-runtime-<target>`), which `desktop-jvm-<target>` and the fork's
  skiko-awt name, each depend on `org.jetbrains.skiko:skiko-awt`, so the same classes were on
  every desktop class path twice: ProGuard and uber jars stopped on the duplicates, and a JVM
  loaded whichever came first. Every dependency on the natives now excludes it, in the `.module`
  and the `.pom` (`repoint-desktop-skiko.py` for every module, `republish-skiko-awt.py` for
  skiko-awt itself). (#317)

## 1.11.1-ext.6 (2026-11-23)

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** On Windows 11, the Windows window's DirectComposition route (`DXC_DCOMP=1`) brings an
  edge drag's rectangle and its frame to the screen in one composition. The route's device is
  now an interop compositor's. Each size change's frame is committed with the window's resize
  token (`SynchronizedCommit`, user32's private resize synchronization, as fork #175's spike and
  Windows' own XAML do), so DWM holds the new rectangle until the frame of its size comes. Before,
  the two were separate changes to DWM and could land a composition apart. Windows hands out the
  token for a drag's size-move loop only; a maximise or a restore gets none, so those still reach
  the screen as before (#319).
  Every piece is private and looked up at run time. Where one is missing, or on Windows 10 and
  Server 2022, the route commits plainly as before, and the log says why
  (`compose-rust: dcomp: synchronized commit off because ...`). `DXC_DCOMP_SYNC=0` asks for the
  plain commits. (#223)

- **Feature.** Entry menus as Windows' own popup menu (compose-rust FR-33.2, the Windows part):
  `dxc_native_popup_menu` builds a Win32 menu from common's `encodePopupMenu` lines
  (`win32_popup_menu.h`) and puts it up with `TrackPopupMenuEx` below the anchor, keeping the anchor
  uncovered (`TPMPARAMS.rcExclude`), and answers the chosen path; `dxc_native_popup_menu_close` takes
  it down (`EndMenu`). The shortcut is text after a tab, which Windows lines up itself, never an
  accelerator; an ampersand is shown, not a mnemonic; pictures are 32-bit premultiplied bitmaps.
  Reached from the Kotlin/Native window as `Win32PopupMenu.show`/`close` and from the GraalVM window
  as `Win32GraalWindow.showPopupMenu`/`closePopupMenu`, the same C on both paths.

- **Feature.** Entry menus as the operating system's own on macOS (compose-rust FR-33.2): common
  `PopupMenuEntry` (item with label, shortcut text, enabled, checked and an optional picture;
  separator; submenu) and the line form both macOS paths read (`encodePopupMenu`). The Kotlin/Native
  window builds and pops up an `NSMenu` under the anchor with `MacosPopupMenu.show` (answers the
  chosen path; `close` takes it down); the GraalVM window does the same from the lines
  (`dxc_native_popup_menu`, `showPopupMenu`). A shortcut is text at a right-aligned tab stop, never a
  key equivalent; enabled state is the entry's (`autoenablesItems` off). Both paths describe their
  `NSMenu` the same way (`describePopupMenu`), and their tests compare it.

- **Fix.** On the Windows window's DirectComposition route (`DXC_DCOMP=1`), every step of an
  edge drag now waits for DWM to take the step before, writes the frame, waits for a
  composition, then takes the rectangle and commits in `WM_SIZE`; nothing is committed before
  the rectangle. Before, a step that shrank was committed first and waited for. The surface sits
  at the window's top left and the rectangle is not part of a commit, so on a drag of the left
  or top edge the new frame showed at the old origin on every step that shrank, on the right or
  bottom edge the smaller picture showed inside the larger window, and a step that grew showed
  the window see-through beyond the old picture when a composition fell between the rectangle
  and the commit. The rectangle and the commit are still two changes to DWM, so this lowers how
  often they split; it does not remove it. A backing of one colour (the frame's edge pixel) now
  sits behind the frame, so a grown rectangle composed before its frame shows that colour, not
  the desktop (`DXC_DCOMP_BACKING=0` leaves it out). `DXC_DCOMP_DRAG=order` keeps the earlier
  order. The GDI route stays the default. (#223)

- **Fix.** On the Kotlin/Native macOS window, the accessibility frame of every control was
  flipped top to bottom inside the window: a control drawn 10 points under the window's top was
  reported 10 points above its bottom, so VoiceOver's cursor and a reader's hit test landed on
  the wrong place. The reader tree's parent became the window's backdrop, which is not flipped,
  while the frames were still converted through it as if it were (f436d43). The frame is now
  the content's rectangle on the screen with the control placed from its top
  (`axScreenRect`), whatever the parent view's flip. The GraalVM window converts through its
  own flipped view and was right. (DarkPyonix/compose-rust#937)

- **Change.** The Windows window's toasts no longer call `compose_rust_renderer_request_frame`,
  a renderer's symbol every application had to define (EXT-WIN-13). An application gives
  `dxc_notify_set_wake` the function to call when an answer arrives, from any thread; nothing is
  called until it does. compose-rust registers its frame request there when it moves to this
  release.
- **Feature.** The pointer's shape can be any of the 36 CSS `cursor` keywords (`CursorShape`, in
  common, numbered as compose-rust's `Cursor` property; FR-47.1). Each has the closest shape on
  every desktop window: `win32Idc` (Windows `IDC_*`), `x11Font` (the X cursor font) and `appKit`
  (`NSCursor`), with `None` hiding the pointer; Windows has no magnifier, so the zoom keywords
  are the crosshair, and grab and grabbing are the hand. The Windows window sets them with
  `dxc_native_set_cursor_id` (`Win32Loop.setCursorShape`) and the X11 window with
  `X11Window.setCursorShape`. The six-shape `setCursor` calls are unchanged.
- **Feature.** The Windows window's caption strip is as tall as its title bar mode asks (FR-19.7): a
  `TitleBarStyle.Normal` window's strip is taller (`Win32Chrome.NORMAL_CAPTION_HEIGHT`, 44 points)
  than a `Simple` one's (the platform's 32), and the system's hit test answers for the same strip.
  `dxc_native_window_configure_caption_height` (`Win32NativeWindow.captionHeight`) tells the next
  window its height, so a renderer whose design system says another one is answered for it too;
  `Win32NativeWindow.open(config)` configures it from `Win32Chrome`. The buttons stay three of 46
  points at the trailing end. `Chrome::System` is unchanged.
- **Fix.** On the Windows window's GDI route (the default), a restore from maximised can show
  the top left of the maximised picture at the restored size for one composition (2 of 96 size
  changes at 200 % on windows-2025, DarkPyonix/compose-rust#926). The swapchain's child, hidden
  for the size change, is shown in place and then presented to, and DWM composes a child shown
  again with the last picture it took from it until the new present lands. `DXC_SURFACE_RETURN=parked`
  brings the child back parked outside the client area, presents to it there, and moves it into
  place once DWM has taken the present; it stays opt-in until a run shows that present taken by
  frame statistics, and the log says "assumed taken" when no statistics answered. A step of an edge
  drag now also waits for one composition before the window takes its size on every Windows
  build, not only on Windows 10: one shrinking step in 24 drags still showed the wider picture
  cut by the narrower window on windows-2025. A drag step then paces at one composition, as the
  GPU path does; the `drag pace` log line gives the steps per second (`DXC_DRAG_FLUSH=0` keeps
  the earlier pace).

- **Fix.** The Windows window (`windows-shared`) opens on the GDI route by default again;
  `DXC_DCOMP=1` asks for the DirectComposition route. On a real GPU, with a real application
  dragged by hand, the DirectComposition route left a see-through strip inside the border on
  a fast drag that grows the window, and the picture slid on a drag of the left or top edge;
  the GDI route showed neither. The probe saw neither (it drags the right edge, and takes a
  see-through margin for a smaller window). Before this, the route was DirectComposition
  unless `DXC_DCOMP=0`. (#223)

- **Fix.** The Windows window (`windows-shared`) shows its frames through DirectComposition.
  On restore, maximise and snap it showed the new size with the old picture now and then: the
  rectangle and the picture reached DWM in separate steps (#223). The window now has no GDI
  surface (`WS_EX_NOREDIRECTIONBITMAP`); its frames are written into two virtual surfaces that
  take turns, with a Direct3D 11 device of their own, and each frame, its size and its clip
  reach DWM in one commit. A frame that shrinks is committed and taken by DWM before the window
  shrinks; one that grows is committed after the window grew; a snap draws one more frame, of
  the size both rectangles hold. In CI (WARP), faulty frames in 247 size changes went from 11
  and 81 (windows-2022, windows-2025) to 0 and 4, drags stayed at 0, and the window holds about
  2 MB less at rest. A drag trails the pointer by about one composition more than before on
  WARP (16 px median against 0); a real GPU is still to be measured, with
  `c/test/run-lag-probe.ps1`. `DXC_DCOMP=0` keeps the previous route, which is also the
  fallback where DirectComposition is missing. Applications that compile the window now also
  compile `c/win32_dcomp.cpp` (`cl /c /std:c++17 /GR- /EHs-c-`); `dcomp.dll` is loaded at run
  time. (#223, #245)

- **Performance.** On the Kotlin/Native macOS window, a native view that moves without
  changing size (a scroll) is now moved with `setFrameOrigin:` rather than `setFrame:`, and one
  that only changes size with `setFrameSize:`. Four views moved with their size kept cost 69 to
  71 µs a frame together with the Core Animation commit after it through `setFrame:`, and 51 to
  61 µs through `setFrameOrigin:` (medians of 400 frames). Where each view ends is unchanged.
  (DarkPyonix/compose-rust#855)

- **Feature.** The Windows window (`windows-shared`) places native views: `nativeViews` on
  `Win32NativeWindow` and `Win32WindowPlatform` (`WindowsNativeViews`, over the new C calls
  `dxc_native_view_*`). An HWND the application made against the window is put in a child
  window of the window's own above the frame and above every view attached before it, cut to
  its clip, with rounded holes cut out of it by a window region, given its place with the next
  frame after it is presented, and taken out (hidden, never destroyed) when it is detached or
  the window closes. Focus moving into, out of and between views, and the window's activation,
  arrive as `NATIVE_VIEW_FOCUS_IN` and `_OUT`; the pointer leaving the scene for a view and
  coming back as `POINTER_EXIT` and `_ENTER`; over a view the cursor is the view's. On the GDI
  route the swapchain's child window clips its siblings once a view is attached, and the copies
  into the window during a resize leave the views out. On the DirectComposition route the
  visual is now made below the window's child windows (`CreateTargetForHwnd` with topmost
  false), which changes nothing for a window without one, and a view's container is a layered
  child window. (DarkPyonix/compose-rust#932)

- **Fix.** The Windows window (`windows-shared`, so the Kotlin/Native and the GraalVM windows
  both) did not keep its size in points when its DPI changed. It applied the rectangle
  `WM_DPICHANGED` suggests, which Windows scales from the old outer rectangle without knowing
  this window's frame, so a window of 320x240 points, 640x480 pixels at 200 %, came out
  398x297 pixels at 125 % instead of 400x300. The window now remembers its size (in points
  where the application gave it, in pixels at their DPI where the user dragged it,
  `win32_dpi.h`) and gives the client area that size at the new DPI, a half pixel rounded up as
  on X11, at the top left Windows suggests and never under the minimum size. It answers
  `WM_GETDPISCALEDSIZE` with the same size, so the rectangle Windows suggests is already right,
  and measures the client area afterwards and corrects the outer size once should the frame
  differ. Changes back and forth come back to the same size with no drift. A maximised,
  minimised or snapped window keeps the place it fills and gets its size back when it is
  restored. (DarkPyonix/compose-rust FR-82)

### Publishing

- Releases on Maven Central leave out tvOS, watchOS and Kotlin/JS (`CENTRAL_SKIP_TARGETS`; a
  dispatch with `all_targets` publishes them) and write only the `.md5` and `.sha1` checksums
  Central requires. On 1.11.1-ext.5's bundle that is 9,356 files instead of 17,844. Wasm, iOS,
  macOS, Linux, Windows, the desktop JVM and Android stay.
- No branch push, pull request or schedule starts a workflow that uploads:
  `extended/publish/check_publish_triggers.py` fails the publish plan otherwise. The dev builds on
  GitHub Packages, which nothing had started since 2026-11-14, are gone from the workflow.

## 1.11.1-ext.5 (2026-11-16)

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** The mouse wheel scrolled the wrong way on the Kotlin/Native Windows and Linux
  windows, and too far. The windows send a scroll's travel in lines with a positive y asking
  for what is below, as AWT's wheel rotation, and desktop Compose (which the GraalVM windows go
  through) negates it. Foundation's `WindowsScrollConfig` (mingwX64) and `LinuxScrollConfig`
  (linuxX64, linuxArm64) did not. On Windows the sign had been right until #169 negated the
  window's vertical delta for the GraalVM path, which reached the Kotlin/Native config as well;
  that config also counted the lines a notch moves a second time, three times too far at the
  default. On Linux the config had the wrong sign from the start and moved 64 dp a line, 192 dp
  a notch. Both now answer as desktop Compose does on the same system, with its line: a
  twentieth of the scrolled side on Windows, the square root of it on Linux. The windows are
  unchanged, so the GraalVM path is not negated twice. `WindowEvent.SCROLL` holds a table of
  what each window sends and what each config makes of it. This changes foundation.
- **Fix.** Nothing scrolled on the Kotlin/Native macOS window, with a wheel or a trackpad. Two
  things were wrong. The scene sent every scroll to the top left corner of the window, because
  the window's scroll record carries the travel where a pointer event carries its place, and
  Compose hit-tests a scroll at its position; only what lay under the corner could scroll. And
  Compose's macOS scroll distance (`MacOsScrollConfig` in foundation) was worked out from the
  `NSEvent` alone, which this window does not hand the scene, so every scroll came to zero. The
  scene now remembers where the last move, press, release or enter put the pointer and sends the
  scroll there, and the macOS window tells it where the pointer is before a scroll that came
  before any move. Foundation's macOS config, given no `NSEvent`, now reads the travel from the
  pointer change: a line is 10 dp, NSScrollView's line, and ten trackpad points are a line, so a
  trackpad moves the content as far as the fingers went. A scroll with an `NSEvent` is worked out
  as before. `WindowEvent.SCROLL` documents the units and the sign every window layer sends. This
  changes foundation, so a consumer needs a Compose build from this commit on.
- **Fix.** On the Kotlin/Native macOS window, a native view moved during an animated scroll was
  a frame ahead of the content drawn under it. `MacosNativeViews` placed each slot inside a Core
  Animation transaction of its own, which, with no transaction open around it, went to the
  window server at once, in the middle of the frame, while the drawable of that frame went with
  the run loop's transaction at the end of the turn. The slot is now placed in the thread's
  transaction, so the view and the frame reach the screen in the same composition. A test reads
  what the window server composited through ScreenCaptureKit: 31 to 44 of about 112 pictures of
  a moving slot had the two apart before, none after. (#233)
- **Fix.** On the Kotlin/Native macOS window, a native view could still reach the screen a
  frame ahead of the frame drawn under it in a key window. The window's content view is an
  `NSVisualEffectView` that follows the window's active state, and in a key window its blur of
  what is behind the window is live; while it is, the window server does not always composite
  the layer tree and the Metal drawable of one commit together. The slot test had passed
  because its window was never key. `MacosNativeViews` now holds the effect view inactive while
  any slot is shown, and hands it back to the window's active state when none is, so a window
  with a native view shows the material as a window that is not key does. The same-frame test
  now runs in a key window, without a scene, with an idle scene and with a scene that places
  the view itself: 1 to 7 of 82 to 94 pictures had the two apart before, none of 77 to 94
  after. (#233)
- **Fix.** Placing a macOS native view cost the same whether anything changed or not.
  `MacosNativeViews.setFrame` and `setVisibleRegion` each placed the slot from scratch, set both
  frames, `masksToBounds` and the mask again, and made a new `CAShapeLayer` and `CGPath` for any
  clipped slot, holes or not. A placing now returns at once for the input it last placed with,
  sets a frame only when it differs, makes no mask for a clip with no hole inside it (the
  container's bounds are the clip), and makes a mask again only when what it cuts changed,
  reusing the previous one when a frame and then a region put the same cut back. New:
  `NativeViews.setFrameAndVisibleRegion`, both in one call and one placing; the two calls stay.
  Four clipped views told their frame and region every frame, in a debug build: 46 µs a call
  scrolling and 60 µs standing still before, 30 µs and 10 µs after, 39 µs a view through the
  combined call. (#233)
- **Fix.** A restore or a snap of the Kotlin/Native Windows window showed one frame at the wrong
  size almost every time. The frame drawn ahead is now presented through the swapchain and shown
  once the window has taken its new size, after DWM has read the windows; the probe allows at
  most 10 % of size changes a faulty frame, and a few in a hundred remain until a surface takes
  size and picture in one step (#223). (#232)
- **New.** A Windows window can give its caption strip to the application:
  `dxc_native_window_configure_app_caption` (`Win32NativeWindow.appCaption`) makes the strip's
  empty part client area, so the application's own buttons there get a press, and
  `dxc_native_window_begin_drag` (`Win32NativeWindow.beginDrag`) starts the system's move or
  resize loop from a strip or drag region the application chose. (#236)
- **New.** An application can declare a node's accessible role to the Kotlin/Native macOS window
  (`DeclaredElementRoles`), for roles Compose does not name (a group, a list, a tab list, a
  dialog). A node with a declared role is described even with nothing to read out, so VoiceOver
  reaches the buttons inside a labelled container. (#234)

### Publishing

- The "Extended publish" workflow stopped at "Decide the mode" because the plan job did not check
  out `extended/skiko`, which the bundle tool's test runs. (#229)
- The publish workflows' required inputs are booleans again, so a dispatch takes them. (#237)

## 1.11.1-ext.4 (2026-11-14)

### Window modules (`org.thisisthepy.compose.window`)

- **Fix.** A right click in a text field of a macOS window put up two menus. On Kotlin/Native,
  `MacosWindowPlatform` put up an edit menu of its own beside the `NSMenu` Compose already puts
  up there; `nativeEditMenu` is now off by default, as `MacosWindow.editMenuOnRightClick` was.
  On the GraalVM window, `AppKitWindowPlatform` put up its own menu and the scene then drew
  Compose's menu as well; the window now sets no menu of its own and says its menus are the
  system's (`WindowPlatform.systemContextMenu`, new, false by default), and a JVM scene hands
  such a platform what Compose's menu holds through `LocalContextMenuRepresentation`, entries
  and greying as the field says, and draws none. On both, an application that gives its own
  menu (a dropdown or toolbar provider on Kotlin/Native, `LocalContextMenuRepresentation` or
  `LocalTextContextMenu` on the JVM) shows that one alone. Tests on real windows count the menus
  that come up, and cover the editing shortcuts, the Control letters, the minimum size, the Dock
  icon, dark mode followed while open and the clipboard. `MacosWindowPlatform.close()` on a
  platform made with its own content no longer closes the scene twice, which threw.
  (DarkPyonix/compose-rust#180, #146, FR-33.1)
- **Fix.** After a change of scale (`Xft.dpi` rewritten in the root window's resources) the X11
  windows kept their size in pixels, so a 640x480 window at a scale of 1 was 320x240 points at
  2. Both X11 layers (Kotlin/Native and GraalVM) now keep the size in points, as the macOS and
  Windows windows do: the window is resized to its size in points times the new scale
  (`X11Scale.sizeAtScale` in `common`, `dxc_pixels_at_scale` in `x11_window.c`), its top left
  staying put, its size hints are told again in the new pixels, and it measures at the new size
  and scale before the frame it asks for. A fullscreen window keeps the screen's size.
  (DarkPyonix/compose-rust#18, FR-82)
- **Fix.** A right click in a text field of a scene with no menu of its own (the X11 windows)
  put up two menus: Compose's own text context menu and one the scene drew beside it with
  every entry enabled. The scene's is gone; the menu is Compose's, with the entries the field
  allows, in the platform's language. The scene adds the keyboard's way to it: the Menu key or
  Shift and F10 over a focused field open the field's menu at the caret, keeping the selection
  (on the JVM through the menu's own state, on Kotlin/Native by a secondary press inside the
  selection). Escape closes a popup or a menu (the scene's own back dispatcher), and on
  Kotlin/Native, whose menu moves only with Tab, the arrow keys step through an open menu.
  (DarkPyonix/compose-rust#142)
- **New.** The Windows window has a text edit menu of its own, the system's popup menu, for an
  application that hosts Compose on it: `Win32WindowPlatform.setEditMenu` and
  `Win32GraalWindow.setEditMenu` (`dxc_native_set_edit_menu`) turn it on while a text field has
  focus, with what the field allows (`EditMenuState` in `common`). A right click, the Menu
  key or Shift and F10 put up Cut, Copy, Paste and Select All, greyed where they cannot run,
  labelled by the system's edit control, at the pointer or at the caret; the entry chosen
  arrives as Control and X, C, V or A. (DarkPyonix/compose-rust#142)
- **Fix.** The JVM classes of `common`, `scene`, `graalvm-macos` and `graalvm-windows` are Java 11
  (class major 55) again, as the fork's Compose is; 1.11.1-ext.3 shipped them at Java 21 (65).
  `graalvm-linux` is Java 17 (61): its D-Bus connection uses `UnixDomainSocketAddress`.

### Design systems (`org.thisisthepy.compose.designsystem`)

- **Fix.** The JVM and Android classes are Java 11 (class major 55). 1.11.1-ext.3 shipped them at
  Java 25 (69), which a JDK 17 or 21 consumer cannot load (`UnsupportedClassVersionError`) and
  ASM 9.7 cannot read.

### Publishing

- `central_bundle.py validate` refuses a release whose jars or aars hold a class file above
  major 55, except the modules listed in `CLASS_MAJOR_EXCEPTIONS` (`graalvm-linux`, 61).

## 1.11.1-ext.3 (2026-11-13)

### Window modules (`org.thisisthepy.compose.window`, 0.1.0)

- **Fix.** A double click after a slow frame counted as two single clicks: the scene gave
  Compose each pointer event at the time it read it, not when it happened, and Compose's 300 ms
  `doubleTapTimeoutMillis` instead of the system's interval. `WindowEvent` now carries
  `timeMillis`, the platform's own event time (`NSEvent.timestamp` on macOS, `GetMessageTime`
  on Windows, the X server's time on X11, in both the Kotlin/Native and GraalVM layers), which
  `EventClock` puts on the scene's clock and the scene passes to `sendPointerEvent`; an event
  with no time is timed on arrival as before. `WindowPlatform.doubleClickMillis` (default
  500) is the system's interval (`NSEvent.doubleClickInterval`, `GetDoubleClickTime`, GNOME's
  `double-click` or KDE's `DoubleClickInterval` on Linux) and the scene's
  `ViewConfiguration.doubleTapTimeoutMillis`. The C event record grows by the time, to 136
  bytes. (DarkPyonix/compose-rust Ember editor double click)
- **Fix.** On KDE Plasma (X11), text was scaled twice whenever fonts DPI was forced, which
  Plasma's display settings also do themselves at any global scale other than 100%: Plasma
  writes `forceFontDPI` from `kcmfonts` into `Xft.dpi`, the X11 windows took their scale from
  that, and they reported `forceFontDPI` / 96 as the text scale on top (so 100% with fonts at
  120 DPI was 1.25 x 1.25, and 200% without forcing anything was 2 x 2). The text scale is now
  `forceFontDPI` / (96 x the global scale of `kdeglobals` `[KScreen] ScaleFactor`), and both X11
  windows take it out of `Xft.dpi` with the GNOME rule of `X11Scale.withoutTextScale`, given
  that global scale, so the window scale is Plasma's global scale (fractional ones too) and
  text is scaled once. On a KDE session (`XDG_CURRENT_DESKTOP`) KDE's setting now comes before
  `gsettings`, which is often installed there and answers its default. `GDK_SCALE` still wins.
  (#210, DarkPyonix/compose-rust#18)
- **Fix.** On GNOME, text was scaled twice by any text size other than 100%: the settings
  daemon writes `Xft.dpi` as 96 x the window scaling factor x `text-scaling-factor`, the X11
  windows took their scale from that, and they report `text-scaling-factor` as the text scale
  (`Density.fontScale`) on top. Both X11 windows (Kotlin/Native and GraalVM) now take the
  factor out of `Xft.dpi` where that DPI is a whole multiple of 96 x the factor, so the window
  scale is the desktop's scaling factor and only text grows by the text size, as on macOS and
  Windows. `GDK_SCALE`, desktops without GNOME's factor and DPIs it does not divide read as
  before. The rule is `X11Scale.withoutTextScale` in `common`. (#156, #205,
  DarkPyonix/compose-rust#18)
- **Fix.** The Kotlin/Native X11 window drew at a scale of 1 whatever the display: it now
  measures at `Xft.dpi` / 96 from the root window's `RESOURCE_MANAGER` (or `GDK_SCALE`, as the
  GraalVM window reads it), opens at its size in points times that, takes and reports positions
  and sizes in points, and follows a change of the resources with `onScaleChanged` and a frame.
  The parsing is `X11Scale` in `common`. (DarkPyonix/compose-rust#18)
- **Fix.** The GraalVM X11 window read `Xft.dpi` once, from Xlib's copy of the resources taken
  when the connection opened: it now asks the root window for them and reads them again when
  they change, so the scale it measures (and reports through `onScaleChanged`) follows the
  desktop's setting. (DarkPyonix/compose-rust#18)
- **Fix.** The Windows mouse wheel scrolled in reverse on both the GraalVM and Kotlin/Native
  paths: `WM_MOUSEWHEEL` now negates its delta, because Win32 counts a turn away from the reader
  as positive and Compose reads a positive `scrollDelta.y` as a scroll down. (#169)
- **Fix.** On Windows, a refused `ResizeBuffers` lost the new size, so the old frame stayed
  stretched over the new client area (`DXGI_SCALING_STRETCH`) until the window was given
  another size. The frame is still skipped, and the size is now asked for again by the next
  frame, which is asked for at once, up to three refusals in a row. (DarkPyonix/compose-rust#18)
- **Breaking default.** `WindowConfig` gains `chrome` and `titleBar`, defaulting to
  `WindowChrome.Modern` and `TitleBarStyle.Normal`: the content runs to the top of the window.
  On Linux that means no system title bar; the scene draws the caption and its buttons. Pass
  `chrome = WindowChrome.System` to keep the platform's title bar. (#144, #146)
- `WindowPlatform` gains `caption()`, `setAccessibility(elements)`, `accessibilityActive`,
  `startMove()`, `startResize(edge)` and `performCaptionAction(action)`, each with a default; an
  implementation that already had a `setAccessibility(List<AccessibleElement>)` now marks it
  `override`. (#144)
- `AccessibleElement` gains `id`, `parentId`, `value`, `hint`, `states`, `actions` and a range,
  and `WindowListener.onAccessibilityAction(id, action, argument)` carries a reader's request
  back. (#144)
- `scene`: `LocalWindowCaption`, `Modifier.windowCaptionPadding()`, the caption buttons it draws
  where the platform has none, and the semantics it hands to the platform while a reader listens.
  `ComposeWindowHost` and `runComposeWindow` take `padContentForCaption` before `content`; a call
  that passed `content` fourth by position names it. The module gains `linuxX64` and
  `linuxArm64`. (#146)
- `scene`: Compose's main-thread work runs on a dispatcher every host shares, so it keeps running
  while any window is open. (#142, #143)
- `graalvm-windows`: the Win32 window for a native image (`Win32GraalWindow`, `Win32Frames`, and the
  upcall a resize draws through), moved from compose-rust. `frameTimeNanos()` reads a
  `FrameClock` on the monotonic clock, so a frame is timed by the wall clock and not by a count
  of 16 ms steps.
- `graalvm-macos` and `graalvm-linux`: `appKitWindowSurface` and `x11WindowSurface`, the surfaces
  `runComposeWindow` draws into. (#138)
- `native/linux` and `graalvm-linux`: the chrome API. Under `WindowChrome.Modern` (the default)
  the window has no window manager frame, `decorated = true` included; `caption()` reports the
  scene's strip (46 points for `Normal`, 32 for `Simple`); `startMove`, `startResize` and
  `performCaptionAction` go through `_NET_WM_MOVERESIZE` and `_NET_WM_STATE`, and a double click
  in the caption maximises or restores. `chrome = WindowChrome.System` keeps the window
  manager's frame. (#149)
- `native/linux` and `graalvm-linux`: AT-SPI is published from the scene's `AccessibleElement`
  records. `AtspiSemanticsSource`, `NodeFacts`, `describeFacts` and graalvm-linux's
  `X11Accessibility` are removed, and `AtspiActions` is `perform(id, action, argument)` and
  `windowOrigin()`. (#149)
- `native/linux-scene` (new, `org.thisisthepy.compose.window:native-linux-scene`): `x11WindowSurface`,
  where `ComposeWindowHost` draws on the Kotlin/Native X11 window, through the window's new
  `makeCurrent()` and `resizePainter`. (#149)
