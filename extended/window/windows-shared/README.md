# windows-shared

The Windows window: one C implementation, linked by both ways of shipping a Compose
application for Windows without a JVM.

- `c/win32_window.c`: Win32, Direct3D 12 frames shown through DirectComposition, IMM32
  composition, UI Automation, the clipboard, file drops and the live resize.
  `c/win32_dcomp.cpp` (with `c/win32_dcomp.h`) is its DirectComposition half, and
  `c/win32_direct_manipulation.cpp` (with `.h`) its DirectManipulation half, the C++ files. `c/win32_file_dialog.c`: the file open and save
  dialogs. `c/win32_notifications.c`: toasts. `c/win32_media_controls.c`: the media keys and
  the Now Playing flyout (see "Media transport controls" below), with its press queue in
  `c/win32_media_queue.h`.
  `c/win32_resize.h`, `c/win32_ime_text.h`, `c/win32_buttons.h`, `c/win32_wheel.h` (the wheel's scroll
  direction), `c/win32_dpi.h` (the size a window keeps across a change of DPI), `c/win32_icon.h` (the icon at the sizes Windows asks for) and
  `c/win32_file_dialog_spec.h` (a dialog's type list) and `c/win32_native_views.h` (where a native
  view slot goes and which focus changes it reports) are header-only logic that compiles without
  Windows.
  `c/win32_keys.h` decides which key messages stay the scene's (F10 and the menu key among
  them); it is header-only too and reads only the message and key names of `<windows.h>`.
  `c/win32_edit_menu.h` holds what the text edit menu offers and which keys ask for it; it
  compiles without Windows.
  `c/win32_uia.h` decides what UI Automation is told about an element: which control patterns
  it offers (Invoke, Toggle, Value, RangeValue, SelectionItem, ExpandCollapse), how the
  elements' parent ids make a tree, what Expand and Collapse become, and the runtime id that
  keeps a control the same element across pushes. It compiles without Windows.
- `cinterop/include/win32_window.h`: the whole surface, functions and records. It includes
  no Windows header, so cinterop and any C compiler read it.
- `cinterop/win32_window.def` and `src/`: the Kotlin/Native (`mingwX64`) layer.
  `Win32NativeWindow` opens the window and hands out frames; `Win32Loop` pumps messages and
  drains events into `common`'s `WindowEvent`; `Win32Records` reads and writes the records.
  `WindowsFileDialogs` is `common`'s `FileDialogs` for a window.
  It names no Compose type: what draws into a frame is the application's.

## Linking

The C is compiled with MSVC (`cl /c /std:c11`) and linked by MSVC, for both consumers.
`c/win32_dcomp.cpp`, the window's DirectComposition calls, and `c/win32_direct_manipulation.cpp`,
its DirectManipulation calls (a precision touchpad's pan, #401), are the C++ files: each is
compiled with `cl /c /std:c++17 /GR- /EHs-c-` and its object goes beside the others.

- GraalVM native image: the objects are passed to the image's link, and the image's Kotlin
  calls them by symbol name with `@CFunction`.
- Kotlin/Native: `mingwX64` is only the name of Kotlin/Native's Windows target. The
  application is an MSVC executable, and its final link, which puts the MSVC objects of this
  window beside the Kotlin/Native object, is MSVC's. There is no MinGW link of this window.

The application links `user32`, `gdi32`, `ole32`, `oleaut32`, `imm32`, `uiautomationcore`,
`d3d12`, `dxgi`, `dxguid`, `shell32`, `advapi32` and `runtimeobject`. `dwmapi`, `d3d11` and
`dcomp` are loaded at run time, so linking `dcomp.lib` is not needed. The toasts call the
function the application gives `dxc_notify_set_wake` when an answer arrives; the window names
no renderer symbol.

## Media transport controls

`c/win32_media_controls.c` gives the application's window the system media transport
controls (`SystemMediaTransportControls`, through
`ISystemMediaTransportControlsInterop::GetForWindow`): the media keys and the Now Playing
flyout. Like the toasts it reaches the Windows Runtime through a few vtables of its own and
links only `runtimeobject` and `ole32`.

- `dxc_media_controls_start` attaches to the process's first visible, unowned top-level
  window and answers 1, or 0 when there is none yet or the system has no controls; it can be
  called again until it answers 1.
- `dxc_media_controls_update(title, playing, position_ms, duration_ms, rate)` turns the
  controls on and sets the title (as music), playing or paused, the timeline (start 0, end and
  maximum seek the length, the position) and the rate. A length of 0 or less is a stream that
  cannot be sought. `dxc_media_controls_clear` turns them off and clears the flyout. Both do
  nothing before start. All three are UI-thread calls.
- Presses arrive on the system's threads, go on a queue (`c/win32_media_queue.h`, 64 deep, the
  oldest dropped when full) and call the function given to `dxc_media_controls_set_wake`.
  `dxc_media_controls_next_event(&value)` takes them: 1 play, 2 pause, 4 seek to `value` ms,
  5 skip by `value` ms (fast forward +15000, rewind -15000), 0 when none. 3, toggle, is never
  sent here: Windows turns its play/pause key into Play or Pause by the status last given.

The GraalVM image calls them through `Win32MediaControls` in graalvm-windows; Kotlin/Native
through this module's cinterop.

## A precision touchpad (#401)

A two-finger scroll on a precision touchpad is a pan with a lift: `PAN_START`, `PAN_MOVE` (this
step in client pixels, the sign of `SCROLL`) and `PAN_END`, and the scene flings on the lift.
`DM_POINTERHITTEST` hands a `PT_TOUCHPAD` contact to the window's DirectManipulation viewport
(`c/win32_direct_manipulation.cpp`), which is updated once a turn while the gesture is live; what
its status changes and content updates become is `c/win32_pan.h`, tested in
`win32_shared_test.c`. DirectManipulation is on every supported Windows, so a failure to
set it up is an error: the window logs `compose-rust: error: DirectManipulation <call> failed hr=0x<hr>; trackpad stays SCROLL` once, and the
touchpad stays `SCROLL`, from the wheel messages Windows synthesizes. A mouse wheel is `SCROLL` either way.

Windows cannot inject touchpad input, so this is checked by hand on a precision touchpad: the
scroll direction follows the system setting both ways, the lift flings, and nothing scrolls a
second time after the lift. Not yet recorded.

## How frames reach the screen

The window has one route, DirectComposition. It says so on standard error
(`compose-rust: dcomp: route dcomp ...`), and its memory lines end in `route=dcomp`. At rest
every frame goes to the composition visual; for the length of a size change the frames are
painted into the window's GDI redirection surface instead ("A size change" below, #319).

### DirectComposition is the only route

**Minimum.** The window supports Windows 10 version 1809 (build 17763) and later, the minimum
the fork's packaging declares (`extended/packaging`, `min_windows` = `10.0.17763.0`), on
Windows Server 2019 and later with the Desktop Experience. What the DirectComposition route
needs is older than that: `DCompositionCreateDevice2`, `IDCompositionDesktopDevice` and
`IDCompositionVisual2` (Windows 8.1) and layered child windows (Windows 8). The window itself
already needs Windows 10 1703 for per-monitor DPI awareness v2. So no supported Windows lacks
DirectComposition. The window keeps its GDI redirection surface (it is not made with
`WS_EX_NOREDIRECTIONBITMAP`): every Windows has one, and size changes are painted into it.

**Why the GDI route is gone** (compose-rust #1175). The GDI route showed every frame through
the redirection surface and a swapchain on a child window, with a handoff between the two at
every size change; the child was a surface DWM composes on its own, and its handoffs showed
the child's old picture now and then (compose-rust#684, #926). Keeping GDI as a silent
fallback would also have hidden a broken machine. What that route had right is kept: the
redirection surface during a size change, below.

**Outside a drag a size change gets no resize token, so it is painted into the redirection surface (#319).**
A commit and the window's rectangle are two changes to DWM. Windows can bind them (the private
synchronized commit with the window's resize token, build 22000 and later), but it hands out a
token only inside the size-move loop: every maximise, restore, first show and plain
`SetWindowPos` logged `no resize token` (run 47338589144 and every later windows-2025 run), and
turning the synchronized commit off changed nothing for them (run 47307919692, windows-2025:
maximise 19 of 24 wrong frames either way). There is no supported way to put a maximise or a
shell snap inside that loop, and nothing at all before build 22000. The steps of a drag do get
one, and take it ("A drag step and its size as one change", below). A frame committed for a
size change landed a composition apart from its rectangle, in whichever order the build gave
(run 47352794065): on windows-2025 the commit first (the 1024x720 frame cut to the restored
rectangle with its invisible borders, x 8-638 y 1-478; on restore the restored frame inside the
maximised rectangle, x 0-623), on windows-2022 the rectangle first (the old picture at the
maximised origin, x 0-623). Until #319 a one-colour backing behind the frame hid part of this
from the bounds judge; it was a mask, not the cause, and it is gone. Without it the composition
route measured maximise and restore 58 of 114 wrong frames on windows-2025 and 64 on
windows-2022.

The redirection surface is resized by DWM together with the window, and a frame copied into it
before `WM_SIZE` returns lands with the new rectangle. Measured on the GDI route, whose size
changes went through it (run 47307919692, bounds judge): maximise and restore 0 of 114 on
windows-2022 and 1 of 114 on windows-2025; its edge drags 0 of 812 judged frames on
windows-2025. Snaps (left-half and back) were 4 and 50 of 114 on that route with the same
picture (x 8-503 y 1-471) as on the composition route, so that residue is not the
presentation's and is followed apart.

### A size change

One rule for every size change (maximise, restore, snap, Win and an arrow, a change of DPI,
each step of an edge drag), in `win32_route.h`, tested on any OS by `win32_shared_test.c`:

1. **Handoff to the redirection surface**, in `WM_NCCALCSIZE`, before the window takes the new
   rectangle, when frames are going to the visual: the picture at the size the window still
   has is drawn on the CPU and copied into the redirection surface (`BitBlt`, `GdiFlush`), the
   visual is taken off the window (`SetRoot(NULL)`, committed and waited for until DWM has
   taken it). Both sides of that commit show the same picture at the same size and place, so a
   composition between them shows nothing wrong.
2. **Back to the visual, ahead**, outside a drag, still in `WM_NCCALCSIZE`: the frame of the
   new size is drawn on the CPU, written into the composition surface, DWM is waited for once
   (`DwmFlush`, as before every drag step), and the visual is put back with that frame in a
   commit that is not waited for (`SetRoot(visual)`, `Commit`). Then the window takes the size.
   DWM composes the new rectangle at its first composition after the window took it, with the
   old picture (a shrink: the old picture cut, the new area see-through; DWM's own, not
   user32's copy, run 48244763761), unless the visual's commit of the new frame has been taken
   by then; it mostly holds the rectangle for that commit, not always. The rectangle follows
   `WM_NCCALCSIZE` by about 1.5 ms, so a commit issued here cannot land in the old rectangle
   and is on its way when DWM first composes the new one. When it is issued depends on the
   Windows build (run 48247728480, 96 size changes a way on each runner): from build 22000
   (Windows 11, Server 2025) 8 ms before DWM's next composition, which took windows-2025 from
   5 wrong to 0 and on a real screen (a Windows 11 VM) removed the old picture seen for about
   27 ms at a left-half snap; below it (Server 2022, Windows 10) right after the `DwmFlush`,
   where windows-2022 had 0 wrong and the 8 ms lead 9. Run 48230774346, states runs on both runners: back here after a
   `DwmFlush`, 0 of 96 size changes wrong on windows-2022 and 5 of 96 on windows-2025; with
   the `DwmFlush` and the visual back after `WM_SIZE`, 5 and 5 of 96; with neither, 5 and 19
   of 192. Writing the frame after `WM_SIZE` instead made the commit late for nearly half of
   all size changes (run 48211093663: 295 of 505). `WM_SIZE` then has nothing left to copy for
   that frame, and the frames go back to the GPU on the next turn of the message loop.
3. **Every frame of a drag, and a size with no frame ahead**, in `WM_SIZE`: drawn on the CPU
   at the new size (ahead, in `WM_NCCALCSIZE`, for a drag step) and copied into the
   redirection surface before the message returns. A drag's frames stay there until
   `WM_EXITSIZEMOVE`, which puts the visual back with a frame of the size the drag ended at.
   Outside a drag (restored from minimised, a size other than the one drawn ahead) the visual
   comes back in `WM_SIZE` itself, with that frame written into the composition surface.
   Either way both sides show the same picture at the same size.

**A drag step and its size as one change, from build 22000 (compose-rust #364).** Between a
drag step's size (`WM_NCCALCSIZE` returning) and its copy (`WM_SIZE`) the window has its new
rectangle and the old picture, 2 to 4 ms in most steps and 40 ms in one that stalled
(compose-rust #1175). A composition that falls in between shows it: 4 of 384 gated drags. A
wait before the size makes that rarer and cannot close it. So where Windows has the commit that
carries a resize token, a drag's frames stay on the visual:

- The device comes from an interop compositor, whose
  `IDCompositionDesktopDevicePartner6::SynchronizedCommit` takes the token. user32's resize
  synchronization (ordinals 2615, 2614 and 2538) is turned on for the window and for a hidden
  zero-size child, without which no token comes.
- Each step is drawn ahead in `WM_NCCALCSIZE`, takes its token in `WM_WINDOWPOSCHANGED`, is
  written into the composition surface in `WM_SIZE`, and is committed with the token from a
  message posted to itself. DWM holds the new rectangle until that commit. Nothing waits for a
  composition.
- All of this is private to Windows, so each piece is looked up at run time. Below build 22000,
  or where a piece is missing or refused, a drag goes through the redirection surface as
  described above, and the log says why (`compose-rust: dcomp: drag steps not bound because`).
  A step that gets no token ends it for the rest of its drag.

What decides is what the machine offers, never a variable. CI compares the two ways on
windows-2025, with the window held for 30, 60 and 120 ms between a step's size and its frame
(`c/test/bound-drag-gate.sh`).

The visual sits above the window's own redirection surface (`CreateTargetForHwnd` with
`topmost` FALSE puts it above the GDI content and below child windows), so at rest the
redirection surface is covered and never seen. The probe gates the switches themselves: the
frames composed around each handoff are judged by the bounds judge like every other frame
(the handoff gate in the workflow).

**What remains below build 22000 (accepted, owner decision 2026-12-11).** With the commit
issued right after the `DwmFlush` (step 2), Server 2022 and Windows 10 still show about one
wrong handoff to the visual in 200: 9 of 1898 over the four windows-2022 runs measured with the
immediate commit (probe-10's control e0 1 of 416 handoffs; fork-419 1 of 494; fork-426 2 of
494; run 48755318562 5 of 494, 19 states runs of 26 handoffs each). A run of 494 handoffs shows
5 or more at that rate about one time in eleven, so the runs agree with one rate. The wrong
frame is the old picture at the new size, presented in the first composition after the visual
comes back. Holding the commit back on purpose makes it 25 to 40 times worse on windows-2022
(probe-11: 47 of 805, 27 of 813 and 34 of 804 frames wrong for its three delays), and no
measured change does better than the immediate commit. From build 22000 (windows-2025, the
8 ms lead) the count stays 0. So the handoff gate reads the Windows build from the window's own
log (`compose-rust: dcomp: ahead commit lead ... (build N)`, from `RtlGetVersion` on the runner)
and, below 22000, allows at most 1 wrong frame at the handoffs and at most 1 wrong handoff in
each states run, the 30 ms states runs included (`c/test/handoff-gate.sh`); from build 22000 it
allows none. A run whose log names no build fails the gate. Such a frame is judged once, by the
handoff gate: below 22000 the strip gate and the bounds gate leave out the frames the handoff
gate names (`probe: HANDOFF frame ...`), which they would otherwise count again, and keep their
limits for every other frame. From build 22000 nothing is left out.

**When it cannot be had.** Where the composition device or its surface and visual cannot be set
up (no `dcomp.dll`, no Direct3D 11 device, a session without DWM), `dxc_native_window_open`
fails with 13 (`DXC_OPEN_COMP_FAILED`), leaves no window, and says why on standard error
(`compose-rust: dcomp: error: ...`). There is no GDI window instead. The shared test checks this
through a test seam (`dcomp_failure_fails_the_open`).

### The DirectComposition route

The window shows its frames at rest through one DirectComposition visual on a virtual
surface; every frame is written into a surface and committed. A swapchain cannot do that: a
present reaches DWM on its own, a composition before or after the commit that sizes it
(issue #223).

- Two virtual surfaces take turns. A frame goes into the one the visual does not show, and the
  visual is given it in the commit that shows the frame.
- The surfaces are written with a Direct3D 11 device of their own on the window's adapter. A
  CPU frame is one `UpdateSubresource`. A GPU frame reaches that device through the draw
  texture, shared from Direct3D 12, and a shared fence, so nothing waits on the CPU.
- The swapchain made on this route is never shown. It is the handle the renderer passes back
  with each frame.

### One path, no switches

The window has one drawing path; no environment variable chooses how it draws, commits or
waits (fix/dcomp-one-path). Each switch that once did is deleted and its default is the path:
every size change painted into the window's redirection surface in `WM_SIZE`, except a drag step
that Windows lets the window commit with its size, and frames at rest on the DirectComposition visual, with the handoffs above (#319);
two surfaces taking turns; the surfaces written with a native Direct3D 11 device (D3D11On12
only where the native one cannot be made); nothing in the composition past the frame; frames
drawn ahead in `WM_NCCALCSIZE` inside and outside a drag; the UI thread above normal during a
drag and a high priority command queue, the GPU thread priority untouched. The window logs it
once it opens (`compose-rust: dcomp: one path:`), and `c/test/one-path-check.sh` fails CI while
a deleted name is in the window's C or the workflows, or the window reads a variable that is not
one of the instruments below.

Resize frames are always drawn on the CPU. A renderer no longer chooses: the size changes,
drag steps included, are drawn by the application's draw callback with Skia's raster backend
into the window's bitmap, and the GPU swapchain only draws frames at rest.
`dxc_native_set_raster_resize` and Kotlin's `setRasterResize` are deleted, and so is the GPU way
of drawing a size change (a renderer that never called it took that way, so it was a path an
application could ship on). Why: probe-8 (run 48623975010) drew the same states with GPU resize
frames, ungated, and DWM showed the old picture cut by the new rectangle in every phase (restore,
left-half, back): windows-2025 7 of 47 and 18 of 58 composed frames faulty, windows-2022 11 of
40 and 20 of 61, where the CPU frames gated in the same run had 0 of 247 and 1 of 247. What the
CPU frames cost, the probe's draw callback on the runners' WARP device, frames drawn ahead of a
size change (321 per runner, the 30 ms runs left out): windows-2025 median 0.89 ms, 95th
percentile 2.10 ms, longest 16.30 ms; windows-2022 median 0.84 ms, 95th percentile 2.00 ms,
longest 16.39 ms; all within one 16.7 ms refresh. The probe draws a test pattern, not an
application, so an application's cost is its own scene on Skia raster.

Deleted: `DXC_DCOMP_COMMIT`, `DXC_DCOMP_SHRINK_WAIT`, `DXC_DCOMP_DRAG`, `DXC_DCOMP_SURFACES`,
`DXC_DCOMP_UPLOAD`, `DXC_DCOMP_BACKING`, `DXC_DCOMP_DRAG_RULE`, `DXC_DCOMP_DRAG_NO_TAKEN_WAIT`,
`DXC_DCOMP_SYNC`, `DXC_DRAG_FLUSH`, `DXC_DRAG_PREDRAW`, `DXC_RESIZE_PREDRAW` and
`DXC_RESIZE_PRIORITY`, and `DXC_D3D12_WARP` (the window takes a hardware adapter where one
makes a device and WARP otherwise, and logs `compose-rust: d3d12: adapter: ...`), and before them `DXC_DCOMP`, `DXC_DCOMP_GROW`, `DXC_DCOMP_TRANSITIONS`,
`DXC_RESIZE_SWAPCHAIN`, `DXC_RESIZE_HIDE_EARLY`, `DXC_SURFACE_RETURN` and `DXC_PREDRAW_FLUSH`. compose-rust's
`DXC_RASTER_RESIZE` has nothing left to choose; it is dropped from compose-rust when it pins the
release with this change.

Instruments that remain. They log, measure or drive the probe, and do not change how a frame
reaches the screen:

| Variable | What it does |
|---|---|
| `DXC_REPORT_LATENCY` | Each resize step and each drag print where their time went. The drag step lines also carry the window's left and top (`left= top=`), the edge dragged (`edge=`) and whether the step's frame was `committed first` (before the rectangle) or `committed in WM_SIZE`. |
| `DXC_RESIZE_TRACE`, `DXC_METRICS`, `DXC_FILE_DIALOG_TRACE` | Trace and memory lines. |
| `DXC_REAL_DRAG`, `DXC_CAPTURE_CHECK`, `DXC_CAPTURE_PACE` | Read only by `dxc_native_debug_resize`, the probe's drag driver. |

### Measured

CI run 44666182474 on the GitHub runners, which draw with WARP (software), by the resize probe
(`c/test/win32_resize_probe.c`), from when both routes existed:

| | windows-2022 DirectComposition | windows-2022 GDI | windows-2025 DirectComposition | windows-2025 GDI |
|---|---|---|---|---|
| Faulty frames in 247 maximise, restore and snap changes | 0 | 11 | 4 (maximise) | 81 |
| Faulty frames in edge drags | 0 | 0 | 0 | 0 |
| Drag lag, median / p95 / max px, longest hold | 16 / 40 / 40, 63 ms | 0 / 8 / 16, 31 ms | 16 / 40 / 48, 78 ms | 0 / 0 / 8, 31 ms |
| Same, with 30 ms frames | 24 / 48 / 56, 93 ms | 24 / 32 / 32, 93 ms | 24 / 56 / 56, 123 ms | 16 / 24 / 24, 56 ms |
| Working set at rest | 31.2 MB | 33.2 MB | 37.9 MB | 40.1 MB |

On WARP the DirectComposition route trails the GDI route in a drag by about one composition: a
drag step's `BeginDraw` waits for DWM's next composition (about 20 ms on the runners), and a
shrinking step's commit wait for DWM to take it (about 45 to 53 ms). A GDI step waits on
nothing of DWM's. That lag is the cost of DirectComposition being the only route.

## Native views

`Win32NativeWindow.nativeViews` (common's `NativeViews`, compose-rust FR-81) is common's slot
logic, `NativeViewSlots`, over `dxc_native_view_*` in `c/win32_window.c`
(`Win32CNativeViewsBackend`), with its arithmetic and focus rules in `c/win32_native_views.h`. The
application makes an HWND against `dxc_native_view_parent` (the window) and hands it over; the
window puts it in a container, a child window of its own with `WS_CLIPSIBLINGS`, above every
slot attached before it. The container is the slot's frame cut to its clip; the view inside
keeps the whole frame, so a view half scrolled out shows the half that is in. Holes are a window
region on the container, which also sends a click in a hole to the scene. Positions are client
pixels; a change of DPI needs nothing here, the caller lays out again and sends the new frames.

What is asked for during a frame is given to the windows after that frame is presented
(`dxc_native_frame_end`) or committed (`dxc_raster_copy`, during a size change), and otherwise
at the end of the next pump.

The visual's target is made below the window's child windows (`CreateTargetForHwnd` with
topmost false), so DWM composes the slots above the frame. During a size change the frame is
copied into the window's redirection surface cut around the shown slots. A container is a
layered child window (Windows 8 and later, as the application's manifest
declares) for a view that draws with GDI; where one cannot be made the window says so on
standard error.

Focus is read from the system at the end of every pump (`GetFocus`) and reported as
`NATIVE_VIEW_FOCUS_IN` and `_OUT`. A press in the scene gives the keyboard back to it;
deactivated, the window reports the slot's loss, and activated again gives the slot the
keyboard back and reports it. Over a slot the window sets no cursor and the scene hears
`POINTER_EXIT`, then `POINTER_ENTER` when the pointer comes back. A view leaves hidden, under the
message-only window, for the application to destroy; the window takes every view out this way
when it closes. The shared test runs it on a real window
(`fr81_native_views_in_a_real_window`).

## File dialogs

`dxc_native_file_dialog_show` shows the Common Item Dialog (`IFileOpenDialog`,
`IFileSaveDialog`) owned by a window and returns at once. `IFileDialog::Show` is a modal call
with a loop of its own, so each dialog runs on a thread of its own (a single threaded
apartment) with the window as its owner: the window's thread keeps pumping and drawing, and
only input to the owning window waits, which is what the owner being disabled by `Show` means.
The answer is written on a list and the asking thread is woken with a thread message; it reads
the list after its pump (`dxc_native_file_dialog_next`, `dxc_native_file_dialog_take`), so
nothing of the caller's runs on the dialog's thread. A dialog is ended early
(`dxc_native_file_dialog_cancel`, or its owner being destroyed) from a timer of the dialog's own
thread, and then answers cancelled. Every dialog that started answers exactly once.

Paths come back absolute, in UTF-8, whole (no `MAX_PATH` cut), a NUL between one and the next.
A selection that cannot be carried whole (a name with no UTF-8 form, more than 10000 paths,
more than 32 MiB) answers unavailable rather than a part of it.

In Kotlin/Native, `WindowsFileDialogs { hwnd }` implements `common`'s `FileDialogs`: requests
for one window are shown in order, and each result is delivered once on the thread that pumps,
from `Win32Loop.deliverFileDialogs()` (called by `Win32Windows.pump`; a caller that pumps with
`Win32Loop.pump` calls it after). `Win32WindowPlatform.fileDialogs` is the same for a platform
window and cancels its dialogs when the window closes.

## The caption

A window opened with `system_chrome` 0 (`dxc_native_window_configure`; `WindowChrome.Modern`
through `Win32WindowPlatform`) keeps the system's frame and gives its caption strip to the
content. Nothing here draws: the scene draws minimise, maximise or restore and close at the
trailing end of the strip, 46 by 32 points each (`common`'s `Win32Chrome`, the same numbers as
`c/win32_caption.h`, held together by `scripts/check-windows-caption-metrics.sh`).

`WM_NCHITTEST` answers for the strip (`dxc_caption_zone_at`): the top band resizes, an empty
part moves the window, minimise and close are client area and take ordinary mouse input, and
maximise is `HTMAXBUTTON`, which is the only way Windows 11 shows Snap Layouts over it. The
maximise button's non-client moves and its press are passed to the scene as pointer events at
the same point; the press captures the mouse, so its release arrives like any other. When the
pointer is over nothing the scene draws any more, the scene hears one move to (-1, -1), which
ends the hover (`dxc_caption_nc_move` and the three beside it decide when).
`dxc_native_window_is_zoomed` says which glyph the maximise button shows.

A window nobody configured keeps the system's caption.

## The text edit menu

An application that hosts Compose on this window and draws no text context menu of its own
turns the window's on with `dxc_native_set_edit_menu` (`Win32WindowPlatform.setEditMenu`,
`Win32GraalWindow.setEditMenu`) while a text field has focus, saying what the field allows.
A right click, the Menu key or Shift and F10 then put up the system's popup menu: Cut, Copy,
Paste and Select All, labelled as the system's own edit control labels them (English where the
system has no such menu), greyed where the field or the clipboard says the entry cannot run.
It opens at the pointer, or for the keyboard at the caret given to `dxc_native_set_ime_spot`.
The entry chosen is pushed as Control and X, C, V or A, pressed and let go, so the field
reads it as it reads the keyboard. `TrackPopupMenuEx` runs the menu's own loop until it
closes, which dispatches this window's messages but not the application's frame loop: the
window shows its last frame while the menu is up, as under any Windows menu.

A masked (password) field is described with `DXC_EDIT_MENU_MASKED` (`EditMenuState(masked =
true)`): Cut and Copy are then shown greyed whatever is selected, so the field need not hide its
selection to keep its text off the clipboard (#416, `docs/masked-text-field.md`).

## The live resize

While the reader drags an edge, Windows runs its own loop inside the message that began the
drag. The window draws the frame for each new size itself, on the CPU: the application's draw
callback renders it with Skia's raster backend into a DIB (`dxc_native_raster_begin`), in
`WM_NCCALCSIZE` before the window takes the size. The frame is written into a surface and
committed in the order above. Each step prints one
`resize-proof step WxH presents=N child_visible=0 blit=1 validated=1` line to standard error,
and each drag prints how many steps were drawn ahead. `DXC_METRICS` adds the memory lines
(`memory-breakdown ...`), and `DXC_CAPTURE_CHECK` compares what DWM composed, read back
through Desktop Duplication, with the frame drawn for each step.

## The resize probe's judged drags

`c/test/win32_resize_probe.c` has four modes for the faults above, which its right-edge drag
cannot see:

- `drag-left`, `drag-top`, `drag-topleft`: the left edge, the top edge and the top-left
  corner dragged in and out, twice each.
- `drag-fast`: the window grown fast by its right edge, its bottom edge, its bottom-right
  corner and its top-left corner.

The pointer moves 40 to 120 px every 4 to 8 ms (a real hand's pace on a real GPU), from a
fixed seed, so runs are comparable. The picture has an 8 px marker 16 px in from each corner
and a row of blocks spelling its width and height (`c/test/win32_probe_judge.h`, checked by
`c/test/win32_shared_test.c`). The probe has DWM draw the window's border in pure blue
(`DWMWA_BORDER_COLOR`), so each composed frame shows the window's true rectangle whatever the
picture does, and judges every frame of the drag against it:

- anchor: the right markers 16 px inside the border's right side and the bottom markers 16 px
  inside its bottom, within 1 px (both distances measured at rest first). Otherwise the frame
  is faulty, "shifted by N px".
- see-through: no backdrop pixel on 14 rows and 14 columns across the area inside the border,
  and the size the picture spells is the size inside the border. Otherwise "see-through N px
  at the right" (or another edge), or "frame of another size".

Every frame counts; there is no allowance for one frame. Each run prints
`probe: anchor <mode> judged N faulty M max shift S px ...` and
`probe: see-through <mode> judged N faulty M max P px at the <edge> ...`. The border colour
needs Windows build 22000 or later: on Windows 10 and Server 2022 the two lines say
`not available on this build` instead, and nothing is judged. The CI runners draw with WARP,
where a drag step waits for a composition in `BeginDraw`, so a step there lasts a composition
and the see-through fault shows less often than on a real GPU; the lag probe below runs the
same modes on a real machine.

## Measuring on a real GPU

`c/test/run-lag-probe.ps1` measures the drag lag and the faulty frames on the machine it runs
on, and then runs the judged drags above. CI runs it in its
short form, so it keeps working.

Without a compiler, use the prebuilt probe: the workflow's windows-2022 job uploads the
artifact `lag-probe-windows-x64`, with `win32_resize_probe.exe` (static CRT, so it needs only
the DLLs Windows ships), the script and `run-lag-probe.cmd`. Unzip it, double-click
`run-lag-probe.cmd`, leave the mouse and keyboard alone for about six minutes, and send back
the `lag-probe-summary.txt` it writes in the same folder.

To compare the two ways of a drag step on Windows 11 (compose-rust#364), use the windows-2025
job's artifact `drag-compare-windows-x64` in the same way: unzip it and double-click
`run-drag-compare.cmd`. It drags the same moves with the picture committed together with its size
and with the picture after it, turn about, for about ten minutes, and writes
`drag-compare-summary.txt`. `drag-compare-ko.txt` beside it has the steps in Korean.

To build it yourself:

1. Install Visual Studio 2022 Build Tools with "Desktop development with C++" and a Windows
   SDK.
2. Open "x64 Native Tools Command Prompt for VS 2022" and go to the repository's root.
3. Run:

   ```
   powershell -ExecutionPolicy Bypass -File extended\window\windows-shared\c\test\run-lag-probe.ps1
   ```

4. Leave the mouse and keyboard alone for about six minutes. The script builds the window
   and the probe, then moves a window and the pointer on screen: three kinds of drag, three
   times each, then the four judged drags, three times each.
5. Send back `extended\window\windows-shared\out\lag-probe\lag-probe-summary.txt`. It has
   the GPU, the Windows build and one row a run: route, faulty frames, lag median, p95 and max,
   the longest hold, and the window's memory at rest. A second table has one row a judged
   drag: route, mode, composed and judged frames, frames shifted and the largest shift, frames
   see-through and the widest strip with its edge, frames of another size, and the median time
   between pointer moves. The logs beside it have every line, the window's step lines
   (`DXC_REPORT_LATENCY`) included.

`-Runs 5` runs each drag five times; `-Fast` once.

## Checks

`.github/workflows/extended-window-windows-shared.yml` compiles the C with MSVC, links
`c/test/win32_shared_test.c` against it (record sizes, the resize and UTF-16 helpers, a file
dialog started, cancelled and answered on a real window, a UI Automation reader acting on a
real window, and that every declared symbol resolves), checks that the header and the C export the same functions,
and builds and tests the Kotlin/Native klib. On windows-2022 and windows-2025 it runs the
resize probe. It checks that the window opens on DirectComposition with `DXC_DCOMP` unset, 0
or 1, and that no source reads `DXC_DCOMP`. The job fails above 2 % faulty frames in the
maximise, restore and snap changes, on the bounds judge's limits for them, and on any faulty
frame in a drag drawn ahead. The judged drags run three times a mode and fail the job above 2 %
of their judged frames shifted, see-through or of another size, on a drag that ends more than
2 px from the pointer, and on windows-2025 when the judges are not available or judged nothing
(the gates the GDI route had before it was removed); the route's earlier orders are printed
beside it. The first run with the judges (44920692034, windows-2025, WARP) counted 1 faulty
frame of 163 on the GDI route (the window grown by its left edge and the copy not yet in it,
109 px see-through) and 79 of 201 on the DirectComposition route (shifted by up to 382 px,
see-through up to 666 px).

The reader is `c/test/win32_uia_client.cpp`, in C++ because the SDK's `UIAutomationClient.h`
defines its ids as file-scope constants: a second C file including it would define each one
again beside `win32_window.c` and fail to link.

Source: compose-rust PR #174 (`feat/win32-resize-kn`) at 2d6ad3e3, where the C is
`renderer/desktop/c/` and the Kotlin/Native window is `renderer/windows/src/Win32Window.kt`.

## What a reader can ask

UI Automation reads the tree from the last `dxc_native_set_accessibility` push: each element
carries its id and its parent's, its states and actions, its value, range and hint, in window
points. A reader's request (Invoke, Toggle, SetValue, Select, Expand, Collapse, SetFocus) is not
done in the window. It is written to the window's event queue as
`DXC_EVENT_ACCESSIBILITY_ACTION`, naming the element's id and the action, and the scene does it
when the renderer drains the queue, on the same thread as a click. A new value is kept beside
the event, because it can be longer than an event's text, and read with
`dxc_native_take_accessibility_argument`, one per SET_VALUE event, oldest first.

## Whether the window can be seen (FR-96)

The window reports when it cannot be seen. This is state only: under FR-96 a desktop player
keeps playing while its window is hidden or minimised (only iOS and Android pause in the
background). `WM_SIZE` with `SIZE_MINIMIZED` and `WM_WTSSESSION_CHANGE` with `WTS_SESSION_LOCK` each
set a reason (`DXC_HIDDEN_MINIMISED`, `DXC_HIDDEN_SESSION_LOCKED`); `SIZE_RESTORED` or
`SIZE_MAXIMIZED` and `WTS_SESSION_UNLOCK` clear it. `DXC_EVENT_WINDOW_HIDDEN` is queued when the
first reason is set and `DXC_EVENT_WINDOW_SHOWN` when the last is cleared, with the reasons still
in force in `key_code`; common's `WindowEvent.WINDOW_HIDDEN` / `WINDOW_SHOWN` carry them on. The
window asks for session changes with `WTSRegisterSessionNotification(NOTIFY_FOR_THIS_SESSION)`
when it is made and takes that back in `WM_DESTROY`; `wtsapi32.dll` is loaded by name, so there
is no import library to link. Where it cannot be loaded, a lock is not reported and minimise
still is.
