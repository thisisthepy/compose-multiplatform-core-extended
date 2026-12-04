# windows-shared

The Windows window: one C implementation, linked by both ways of shipping a Compose
application for Windows without a JVM.

- `c/win32_window.c`: Win32, Direct3D 12 frames shown through DirectComposition, IMM32
  composition, UI Automation, the clipboard, file drops and the live resize.
  `c/win32_dcomp.cpp` (with `c/win32_dcomp.h`) is its DirectComposition half, the one C++ file. `c/win32_file_dialog.c`: the file open and save
  dialogs. `c/win32_notifications.c`: toasts.
  `c/win32_resize.h`, `c/win32_ime_text.h`, `c/win32_buttons.h`, `c/win32_wheel.h` (the wheel's scroll
  direction), `c/win32_dpi.h` (the size a window keeps across a change of DPI) and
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
`c/win32_dcomp.cpp`, the window's DirectComposition calls, is the one C++ file: it is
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

## How frames reach the screen

The window has one route, DirectComposition. It says so on standard error
(`compose-rust: dcomp: route dcomp ...`), and its memory lines end in `route=dcomp`.

### DirectComposition is the only route

**Minimum.** The window supports Windows 10 version 1809 (build 17763) and later, the minimum
the fork's packaging declares (`extended/packaging`, `min_windows` = `10.0.17763.0`), on
Windows Server 2019 and later with the Desktop Experience. What the DirectComposition route
needs is older than that: `DCompositionCreateDevice2`, `IDCompositionDesktopDevice` and
`IDCompositionVisual2` (Windows 8.1), `WS_EX_NOREDIRECTIONBITMAP` and layered child windows
(Windows 8). The window itself already needs Windows 10 1703 for per-monitor DPI awareness v2.
So no supported Windows lacks DirectComposition. The synchronized commit is Windows 11's
(build 22000) and has its own fallback to plain commits (below); that is not a route.

**Why the GDI route is gone** (compose-rust #1175). On the GDI route a size change reached DWM
as two updates, the window's rectangle and then the copy of its frame. Waiting for a
composition (`DwmFlush`) put both at the start of one composition interval but could not join
them, so about one drag step in a hundred still showed a frame of the previous size: a picture
cut by a smaller window, or the border a pixel from the picture (CI runs 47269849662 and
47289373960; `win32_resize.h`, compose-rust#926). The DirectComposition route commits each
step's frame and size together, and on Windows 11 with the window's rectangle as well. Keeping
GDI as a silent fallback would have hidden a broken machine behind that fault rate, so there is
none, and the `DXC_DCOMP` switch is gone with it.

**Known limit before Windows 11.** On Windows 10 and Server 2022 (below build 22000) every
commit is plain: the window's rectangle (USER32) and the commit of its frame are two changes to
DWM, which usually land in the same composition and now and then do not. On a step that moves
the window's origin (a drag of the left or top edge) such a split shows the picture slid by the
step for one composition. Measured at 1 split in 79 origin-moving steps (run 44985517612,
windows-2025's compositor before the synchronized commit existed, which is the commit Windows 10
gets). It cannot be fixed on those versions: the only way to bind the rectangle to the commit
is the synchronized commit (`SynchronizedCommit` with the window's resize token,
`dxc_comp_sync_start`), and Windows offers it from build 22000 only. The probe gates the limit
at 2 % of origin-moving steps (`c/test/split-gate.sh`, self-tested by `split-gate-test.sh`):
the measured 1.3 % passes, a doubled rate does not. The border judges that see a split need
build 22000, so windows-2022 cannot measure it; the gate runs on windows-2025 with
`DXC_TEST_ONLY_PLAIN_COMMIT=1`, a test instrument that makes every commit plain (below). With the synchronized commit (Windows 11, Server 2025) the judged drags'
strict gate applies.

**A maximise has no DWM transition (#319).** On windows-2025 a maximise showed frames the
window never drew: in run 46310166567, about 30 ms after the maximised frame was committed, a
composition showed the old 624x472 picture in a rectangle part-way grown (edges at 638 and 478,
between 631/471 before and 1023/719 after). That is DWM's maximise animation, built from its own
copy of the window. It is not the order of the commit and the rectangle: #320 tried every order
and timing, and each one kept or worsened the fault (run 45939620888). Windows gives a maximise
no resize token, so the synchronized commit cannot hold it either. windows-2022 showed none. The
window therefore turns DWM's transitions off for itself as it opens
(`DWMWA_TRANSITIONS_FORCEDISABLED`). It then has no minimise, maximise or restore animation, and
every frame of a size change is one it drew. The window logs whether DWM took the attribute and
whether the system animates a maximise. The shared test checks the attribute was taken
(`dcomp_window_has_no_dwm_transitions`). The probe gates a maximise on its own: at most 5 %
wrong frames by the bounds judge, on both runners.

**When it cannot be had.** Where the composition device or its surface and visual cannot be set
up (no `dcomp.dll`, no Direct3D 11 device, a session without DWM), `dxc_native_window_open`
fails with 13 (`DXC_OPEN_COMP_FAILED`), leaves no window, and says why on standard error
(`compose-rust: dcomp: error: ...`). There is no GDI window instead. The shared test checks this
through a test seam (`dcomp_failure_fails_the_open`).

### The DirectComposition route

The window is made with `WS_EX_NOREDIRECTIONBITMAP`, so it has no GDI surface. One
DirectComposition visual on it shows a virtual surface, and every frame is written into a
surface and committed. The frame, its size and the visual's clip reach DWM in that one commit,
which a swapchain cannot do: a present reaches DWM on its own, a composition before or after
the commit that sizes it (issue #223).

- Two virtual surfaces take turns. A frame goes into the one the visual does not show, and the
  visual is given it in the commit that shows the frame.
- The surfaces are written with a Direct3D 11 device of their own on the window's adapter. A
  CPU frame is one `UpdateSubresource`. A GPU frame reaches that device through the draw
  texture, shared from Direct3D 12, and a shared fence, so nothing waits on the CPU. Written
  with the D3D11On12 device instead, each write drained the Direct3D 12 queue first (42 ms a
  drag step on WARP).
- The swapchain made on this route is never shown. It is the handle the renderer passes back
  with each frame.

A size change (maximise, restore, snap, Win and an arrow, a change of DPI, a step of an edge
drag) has its frame drawn on the CPU in `WM_NCCALCSIZE`, before the window takes the new
rectangle. For a size given in one step (not a drag, see "A step of a drag"): A commit reaches the screen with that rectangle or a composition after it, never
reliably with it. A frame smaller than its window then leaves a margin inside the window's
border for one composition, which shows nothing wrong; a frame larger than its window is cut
by it. So the frames are committed in this order:

- A size that only grows: the new frame is committed in `WM_SIZE`, after the rectangle.
- A size that only shrinks: the new frame is committed in `WM_NCCALCSIZE` and waited for until
  DWM has taken it (`WaitForCommitCompletion`), before the window takes the smaller rectangle.
- A size that grows one side and shrinks the other (a snap to a half, and back): one more frame
  is drawn, of the size both rectangles hold (the smaller width and the smaller height), and
  committed and waited for first; the new frame follows in `WM_SIZE`.


#### A step of a drag

Every step of an edge drag reaches the screen the same way, whichever edge moves and whether
it grows or shrinks:

1. In `WM_NCCALCSIZE` the frame for the new size is drawn into the bitmap.
2. DWM is waited for until it has taken the step before's commit
   (`WaitForCommitCompletion`), so the surface about to be written is no longer on screen.
3. The frame is written into that surface.
4. One composition is waited for (`DwmFlush`), last, and the message returns: the window
   takes its rectangle.
5. `WM_SIZE` commits, a millisecond later.

The composition is waited for after the write because a write can itself wait for one
(`BeginDraw` does on WARP), which would put the rectangle and the commit at a random point of
an interval. Nothing is committed before the rectangle. The rectangle (USER32) and the commit
are still two changes to DWM, so they usually land in the same composition, not always: this
lowers a rate and does not remove the split. Only a commit that carries the rectangle with the
frame (the private synchronized commit, the #175 spike, on Windows 11) removes it.

**The backing.** The tree's root holds a visual of one colour (an 8x8 surface scaled to 32768
px) behind the frame's visual. Where a grown rectangle is composed before its frame, DWM shows
that colour instead of the desktop behind the window. The colour is the frame's bottom-right
pixel, filled again only when it changes. A split on a step that moves the top left still
slides the picture: the backing hides see-through, not the slide.

Until 2026-11-22 a step that shrank with the top left where it was was committed first and
waited for (c2b384d9). That showed the smaller picture inside the larger window for a
composition on every such step, a see-through strip the width of the step: 9 of the 11 faulty
frames in run 44985517612 (11 of 226 judged, above the 2 % limit) followed such a step. The
probe of the time judged the right edge only with a strip judge that reads a smaller picture
with see-through beside it as a smaller window, so it could not see that fault. #278 judges
the right and bottom edges and every corner against the window's border.

The earlier order for every step, by size alone, is deleted: on a drag of the left or top
edge what should stay still on the right moved by the step on every step that shrank, and a
step that grew showed the larger window see-through beyond the old picture when a composition
fell between the rectangle and the commit (run 44971407875: 86 of 198 judged frames faulty on
the left, top, corner and fast drags).

### One path, no switches

The window has one drawing path; no environment variable chooses how it draws, commits or
waits (fix/dcomp-one-path). Each switch that once did is deleted and its default is the path:
two surfaces taking turns; the surfaces written with a native Direct3D 11 device (D3D11On12
only where the native one cannot be made); a shrink outside a drag committed ahead and waited
for until DWM has taken it, a growth committed in `WM_SIZE`, a snap through the frame of the
size both rectangles hold; every drag step as above, the composition waited for; the backing
behind the frame; frames drawn ahead in `WM_NCCALCSIZE` inside and outside a drag; the UI
thread above normal during a drag and a high priority command queue, the GPU thread priority
untouched. The window logs it once it opens (`compose-rust: dcomp: one path:`), and
`c/test/one-path-check.sh` fails CI while a deleted name is in the window's C or the workflows,
or the window reads a variable that is not one of the instruments below.

Deleted: `DXC_DCOMP_COMMIT`, `DXC_DCOMP_SHRINK_WAIT`, `DXC_DCOMP_DRAG`, `DXC_DCOMP_SURFACES`,
`DXC_DCOMP_UPLOAD`, `DXC_DCOMP_BACKING`, `DXC_DCOMP_DRAG_RULE`, `DXC_DCOMP_DRAG_NO_TAKEN_WAIT`,
`DXC_DCOMP_SYNC`, `DXC_DRAG_FLUSH`, `DXC_DRAG_PREDRAW`, `DXC_RESIZE_PREDRAW` and
`DXC_RESIZE_PRIORITY`, and `DXC_D3D12_WARP` (the window takes a hardware adapter where one
makes a device and WARP otherwise, and logs `compose-rust: d3d12: adapter: ...`), and before them `DXC_DCOMP`, `DXC_DCOMP_GROW`, `DXC_DCOMP_TRANSITIONS`,
`DXC_RESIZE_SWAPCHAIN`, `DXC_RESIZE_HIDE_EARLY`, `DXC_SURFACE_RETURN` and `DXC_PREDRAW_FLUSH`.

Instruments that remain. They log, measure or drive the probe, and do not change how a frame
reaches the screen, except the one marked test-only:

| Variable | What it does |
|---|---|
| `DXC_REPORT_LATENCY` | Each resize step and each drag print where their time went. The drag step lines also carry the window's left and top (`left= top=`), the edge dragged (`edge=`) and whether the step's frame was `committed first` (before the rectangle) or `committed in WM_SIZE`. |
| `DXC_RESIZE_TRACE`, `DXC_METRICS`, `DXC_FILE_DIALOG_TRACE` | Trace and memory lines. |
| `DXC_REAL_DRAG`, `DXC_CAPTURE_CHECK`, `DXC_CAPTURE_PACE` | Read only by `dxc_native_debug_resize`, the probe's drag driver. |
| `DXC_TEST_ONLY_PLAIN_COMMIT` | Test only: `1` makes every commit plain where the synchronized commit exists, for the Windows 10 split gate. No product sets it. |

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
topmost false), so DWM composes the slots above the frame. The window has no GDI surface, so a
container is a layered child window (Windows 8 and later, as the application's manifest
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
