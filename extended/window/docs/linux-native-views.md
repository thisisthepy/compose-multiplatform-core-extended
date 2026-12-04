# Native views in an X11 window (#361, #362, compose-rust darkpyonix #932)

This SPEC covers both X11 windows: the Kotlin/Native one (`native/linux`, #361) and the GraalVM
one (`graalvm/graalvm-linux`, #362). It describes X requests and events, not bindings.

The slots' X requests and the error trap are one C file that both windows use,
`linux-shared/c/x11_native_views.c` with its header `x11_native_views.h`. This is how
`windows-shared/c` is shared on Windows. Neither window has a second copy of these calls:

- Kotlin/Native: `native/linux/cinterop/x11.def` lists the header (through
  `cinterop/include/dxc_x11_native_views.h`) and includes the C file after its `---`, so
  cinterop compiles it into the klib. `LinuxNativeViewsBackend` calls it.
- GraalVM: the image compiles the same file beside `c/x11_window.c`
  (`cc -c -I../../linux-shared/c ../../linux-shared/c/x11_native_views.c`), links the object and
  binds the calls with `@CFunction`.
- Linking: `-lX11 -lXext`. **`-lXext` is a requirement**, because the SHAPE calls are in libXext
  even though their header is under `X11/extensions`. Building needs libXext's development
  headers (`X11/extensions/shape.h`).

### The C surface

Every entry point takes the `Display *` and the top-level `Window` whose slot it is, and runs its
requests inside the trap (below). Calls that name a slot's windows answer
`DXC_NATIVE_VIEW_OK`, or `DXC_NATIVE_VIEW_GONE` when a `BadWindow` named the slot's child or
container. The caller then marks the slot gone. `attach` answers `DXC_NATIVE_VIEW_FAILED` after
any error.

| Call | Does |
|---|---|
| `dxc_x11_error_trap_install()` | installs the process's one handler (also done by every call below) |
| `dxc_native_view_shape_version(display, &major, &minor)` | `XShapeQueryExtension` + `XShapeQueryVersion`, 0 where there is no SHAPE |
| `dxc_native_view_has_input_shape(major, minor)` | SHAPE 1.1 or later |
| `dxc_native_view_attach(display, window, child, &container, &child_mask)` | attach steps 2–4 below |
| `dxc_native_view_place(display, window, child, container, flags, bounds…, child rect…, rects, count)` | `MOVE_CONTAINER`, `MOVE_CHILD`, `SET_SHAPE` (`rects` are `visibleRects()` as four ints each, NULL clears) |
| `dxc_native_view_set_visible(display, window, child, container, visible)` | maps or unmaps the container |
| `dxc_native_view_focus(display, window, child)` / `_focus_scene(display, window)` | `XSetInputFocus(…, RevertToParent, CurrentTime)` |
| `dxc_native_view_detach(display, window, child, container, child_mask, child_gone)` | detach step 2–3 below |
| `dxc_native_view_restack(display, window, containers, count)` | `XRestackWindows`, top first |
| `dxc_native_view_focus_owner(display, window, slot_windows, count, &found, &focused)` | the focus read below: outside, scene, or the slot window found walking up |

What a slot was asked for, and what was last given to the server, stay with each window's
backend, over common's `NativeViewSlots`.

SHAPE 1.1 is checked at run time, once per connection. The Kotlin/Native window asks through
`X11Connection.shapeVersionQuery`, which calls `dxc_native_view_shape_version`. It stays a test
seam: a test replaces it to play a server with SHAPE 1.0.

## What is wrong

Paths are relative to `extended/window/`. Line numbers are at `2c1ffaa1915`.

- **Clipping shrinks the view.** `LinuxNativeViews.applyLayout` (`native/linux/src/LinuxNativeViews.kt:161-185`)
  calls `XMoveResizeWindow` on the caller's window with `frame ∩ clip`. A view scrolled half out is
  resized to the half that shows, so it lays out its content again at every scroll step.
- **Holes are ignored.** `setVisibleRegion` and `setFrameAndVisibleRegion` store `holes`
  (`:39`, `:77`, `:93`) and nothing reads them. A Compose menu over a view is drawn under it.
  `cinterop/x11.def` does not include `X11/extensions/shape.h`, though it links `-lXext`.
- **Focus is reported, not observed.** `attach` (`:50-66`) selects no events on the child.
  `X11Connection.pump` (`X11Connection.kt:209`) routes an event only when `xany.window` is a
  registered top level, so a child's events go to `XFilterEvent` and are dropped. `focus`
  (`:117-129`) emits `NATIVE_VIEW_FOCUS_IN` itself, whatever the server does. It does not check
  that the slot is shown. `XSetInputFocus` on an unmapped window is `BadMatch`.
- **No error handler.** Neither window calls `XSetErrorHandler`, so Xlib's default handler exits
  the process on the first error. A caller can destroy its view while it is attached, so any
  request on it can fail with `BadWindow`.
- **Window focus ignores `detail`.** `X11Window.handle` (`X11Window.kt:1409-1416`) treats every
  `FocusIn`/`FocusOut` with mode `NotifyNormal` or `NotifyWhileGrabbed` as a key change. When focus
  moves into a child, the top level gets `FocusOut` with detail `NotifyInferior`, and the window
  then thinks it lost focus while it still has it. `changeKey` (`:1100-1104`) tells only the listener.
  It never feeds `NativeViewFocus.keyChanged`, which Linux does not use at all.
- **No pointer exit.** `EVENT_MASK` (`:1487-1489`) has no `EnterWindowMask` or
  `LeaveWindowMask`. When the pointer moves onto a view, the scene keeps whatever it was hovering.
  Where the view's client selects neither motion nor buttons, its `MotionNotify` and `ButtonPress`
  propagate to the top level, and the scene gets them in its own coordinates.
- **Stacking is set once.** `XRaiseWindow` is called only in `attach` (`:61`).
- **`parentHandle` outlives the window.** It returns `window` (`:47-48`). `close`
  (`X11Window.kt:1234-1257`) destroys that window and never resets it, so `parentHandle` names a
  dead id. `close` does detach the views before `XDestroyWindow` (`:1235`), as it should.
- **GraalVM has no native views.** `graalvm-linux`'s `X11Window` uses the default
  `nativeViews = null`. Its C pump (`c/x11_window.c:1044-1131`) does not check `xany.window`. Its
  `FocusIn`/`FocusOut` ignore both mode and detail.

## The rule

A slot behaves as the common contract (`common/.../NativeViews.kt`) says, as on macOS and Windows:

- The caller's window keeps its whole frame. Only what is visible is cut, never the window's size.
- The visible part is `NativeViewRegion.contains`. The view is drawn there, and the pointer
  reaches it only there. Everywhere else, including inside a hole, the scene draws and gets the
  pointer.
- Focus events state what the X server did. `NativeViewFocus` decides which events to report.
- Every request on the caller's window is guarded. An error on it never ends the process.

## Decisions

Each decision is proposed below with its reason. Any of them can be vetoed.

1. **A container window per slot.** It is a child of the top level, placed and sized to
   `NativeViewRegion.bounds`. The caller's window is reparented into it at its full frame size,
   at `frame.origin − bounds.origin`, and it is never resized for the clip.
   *Why:* X clips a child to its parent, so the container does the clip without touching the
   view. A shape we set on the caller's own window can be replaced by its client at any time, and
   the issue's "shape on the child" would have that problem. The container is ours alone. This is
   the Windows model (`windows-shared/README.md`, "Native views").
2. **Holes are the container's shape.** The visible region is turned into rectangles in container
   coordinates: the bounds minus each hole. Rounded holes become one span per pixel row of each
   corner arc. Those rectangles are set with one `XShapeCombineRectangles(ShapeSet)` on
   `ShapeBounding` and one on `ShapeInput`. When no hole meets the bounds, both shapes are cleared
   (`XShapeCombineMask(..., None, ShapeSet)`).
   *Why:* this cuts the same pixels as `ShapeSubtract` per hole or a 1-bit mask with
   `XShapeCombineMask`, but it needs no pixmap, shows no intermediate shape, and the arithmetic
   can be tested without a display. Overlapping holes need nothing extra.
   The parent's shape clips its children, both drawing and hit-testing, so a click in a hole goes
   to the top level.
3. **Focus is read from the server.** Window events are only triggers. This is what Windows does
   with `GetFocus`.
4. **One slot logic for both bindings.** The shared logic sits in common, behind a small backend
   interface. This matches what #363 proposes for Windows.

## Clipping and holes

- `XShapeQueryExtension` and `XShapeQueryVersion` run once per connection. Native views need
  SHAPE 1.1 or later, for `ShapeInput`: a hole has to pass clicks to the scene, not only show it.
  On a server without SHAPE, or with SHAPE 1.0, there is no degraded mode. `nativeViews` is still
  there, but `attach` refuses every view (returns false). The first refusal writes one line on
  standard error that names the server's SHAPE version and says native views need 1.1.
- `attach(id, handle)`:
  1. Fails as the contract says: handle 0, the window not open, the id in use, or the handle
     already attached.
  2. `XCreateWindow(top, 0, 0, 1, 1, border 0, CopyFromParent depth, InputOutput, CopyFromParent visual)`
     with `background_pixmap = None` (no server paint) and
     `event_mask = SubstructureNotifyMask`. The container stays unmapped.
  3. `XUnmapWindow(child)`, then `XReparentWindow(child, container, 0, 0)`, then `XMapWindow(child)`.
     The child shows when its container is mapped.
  4. If the guarded sequence fails, the container is destroyed and `attach` returns false.
- **Placement waits for the frame.** What is asked for during a frame is given to the X windows
  after that frame is presented (after `glXSwapBuffers`), and otherwise at the end of the next
  pump. This matches Windows (`windows-shared/README.md`, "Native views"). A view never moves
  ahead of the scene that draws around it, so a scroll keeps the view and its surroundings in the
  same frame.
- `place(region)` runs only when the region differs from the last one placed, as in
  `WindowsNativeViews.place`:
  - It calls `XMoveResizeWindow(container, bounds)` and `XMoveResizeWindow(child, frame − bounds.origin, frame size)`.
    The second call is skipped when nothing in it changed. A pure scroll is one container move
    plus one child move, and the child's size never changes.
  - It sets the shape when the region has holes, and clears it when it had holes before.
  - When the bounds are empty, the container is unmapped. That is the only thing an empty
    region does.
- The container is mapped only while the slot is visible and its bounds are not empty.
- Positions are top-level pixels. They are the scene's pixels on X11, so there is nothing to
  convert.

## Focus

The window is key when the server's input focus is the top level or inside it. The focused slot
is the slot whose container holds that focus window. The scene has focus when the window is key
and no slot holds it.

- **Selection.** `attach` adds `FocusChangeMask` to this client's own mask on the child
  (`XGetWindowAttributes(...).your_event_mask or FocusChangeMask`). The result is the same when
  the caller's view was created on this same connection. `detach` restores the earlier mask.
- **Routing.** `X11Connection` routes events by `xany.window` for each child and container too,
  to the window that owns the slot. A `DestroyNotify` for a child, seen through the container,
  marks the slot gone. Later requests on that slot are no-ops until the caller detaches it.
- **Triggers.** Any `FocusIn` or `FocusOut` on the top level or on a slot's child marks focus
  dirty. Mode `NotifyGrab`/`NotifyUngrab` and detail `NotifyPointer`/`NotifyPointerRoot`/`NotifyDetailNone`
  are ignored, as now.
- **Reading.** At the end of a pump turn in which focus is dirty (`X11Window.deliver`), the window
  calls `XGetInputFocus` once. It walks up with `XQueryTree` only when the focus window is not the
  top level, a child or a container. The answer is one of:
  - outside: `keyChanged(false)`.
  - the top level or a container: `keyChanged(true)`, then `responderChanged(null)`.
  - inside the child of slot *n*: `keyChanged(true)`, then `responderChanged(n)`.

  The events these return go to the listener. `isFocused`, `changeKey` and the input method's
  `XSetICFocus` follow `key`. Input method focus is also dropped while a slot holds the focus.
- **Why not `detail` alone.** For the top level, `NotifyInferior` means focus moved within the
  window, so the window stays key. `NotifyNonlinearVirtual` and `NotifyVirtual` are real changes:
  focus in a slot leaving for another application gives the top level
  `FocusOut NotifyNonlinearVirtual`, and coming back gives `FocusIn NotifyNonlinearVirtual`.
  Detail alone also cannot keep the slot remembered across deactivation, because the child's
  `FocusOut NotifyNonlinear` looks the same whether focus went to another slot or to another
  application. One query at the end of the turn answers both.
- **`focus(id)`**: a no-op for an unknown, hidden, unmapped or gone slot. If the window is key it
  calls `XSetInputFocus(child, RevertToParent, CurrentTime)` and reports nothing itself. If the
  window is not key, it calls `responderChanged(id)`, which records the slot and reports nothing
  while the window is not key.
- **`focusScene()`**: `XSetInputFocus(top)` when the window is key, otherwise
  `responderChanged(null)`. It reports nothing itself.
- **Key again.** On `keyChanged(true)`, if a slot was focused and the server focus is not inside
  it, the window calls `XSetInputFocus(child)`, as `MacosNativeViews.keyChanged` does. The
  window manager normally gives focus to the top level on activation.
- **Hide and detach** of the focused slot call `focusScene()` first. If the child is destroyed
  while focused, `RevertToParent` gives the focus to its container. The next read reports the
  scene, and the window then moves the focus to the top level.
- **Keys.** While a slot is focused, `KeyPress`/`KeyRelease` that reach the top level have
  propagated from the child, and they are dropped.

## Pointer

- `EVENT_MASK` gains `EnterWindowMask | LeaveWindowMask`.
- A `LeaveNotify` on the top level with detail `NotifyInferior` and a `subwindow` that is a shown
  slot's container gives `POINTER_EXIT` at its `x`, `y`. An `EnterNotify` with detail `NotifyInferior`
  back from a container gives `POINTER_ENTER`. A container is entered only inside its shape, so a
  hole is never an exit.
- A plain top-level `LeaveNotify` (detail other than `NotifyInferior`) gives `POINTER_EXIT`, and
  `EnterNotify` gives `POINTER_ENTER`. Nothing goes out while a grab is active
  (`mode != NotifyNormal`).
- **Filter.** `MotionNotify`, `ButtonPress`/`ButtonRelease` and wheel buttons on the top level are
  dropped when the slot logic's `covers(x, y)` is true. That is
  `NativeViewRegion.contains` over the shown slots, the same test `MacosNativeViews.covers`
  makes. Such events propagated from a child that does not select them. The event's `subwindow`
  being a container says the same thing, and the backend may use it. `covers` is the rule, because
  it needs no X ids.
- The window does not set a cursor while the pointer is in a slot. X uses the child's cursor
  there anyway.

## Stacking

`GlSurface` draws into the top level itself (`X11Window.kt:366`, `glXMakeCurrent(display, window, …)`).
Every child window is above its parent's own drawing, so containers are always above the scene.
Only their order among themselves matters: each slot is above every slot attached before it.

- When pending placements are given to the windows (after a present, or at the end of a pump), if
  a slot was attached, mapped or placed, the window calls `XRestackWindows` once with the shown
  containers, last attached first. This is cheap, and it
  covers the issue's "checked again after a view is re-placed".
- A window with mapped children cannot page-flip its GL buffer under Present, so it presents by
  copying. This is expected, and the Windows window's removed GDI route had the same cost.

## Lifecycle

- `parentHandle` is 0 before `open` and after `close`, or after the server destroyed the window.
- `detach(id)`:
  1. `focusScene()` if the slot is focused.
  2. Unmap the child, restore the child's event mask, and reparent the child to the root at
     0, 0, unmapped.
  3. Destroy the container and unregister both ids from routing.
  4. Report the focus the server now has.

  The caller still owns its window and destroys it.
- `close` calls `detachAll` before `XDestroyWindow` (already so at `X11Window.kt:1235`). Then the
  caller's windows survive the top level for as long as the connection that made them lives. X
  destroys every window a client made when its connection closes, and the shared connection
  closes with the process's last window, so the caller owns that lifetime: it keeps another
  window open, or makes its views on a connection of its own.
- **Errors.** The trap is in the shared C (`x11_native_views.c`). Each entry point runs its
  requests in it, between an `XSync` before and one after. The trap is an `XSetErrorHandler` that
  records the error instead of exiting. Xlib has one handler per process, so it is installed once
  (the first connection to open calls `dxc_x11_error_trap_install`), and it chains to the handler
  that was there before. Inside a trap every error comes from that call's own requests, because
  the queue was synced first, and is recorded. Only a `BadWindow` on the slot's child or container
  marks the slot gone (`DXC_NATIVE_VIEW_GONE`). A `BadMatch` is transient: `XSetInputFocus` on a
  child its own client has just unmapped is refused this once, and the slot works again when the
  child shows. Errors outside a trap go to the previous handler. `linux-shared/c/test/x11_native_views_test.c`
  checks all of this under Xvfb.

## Shared logic

`NativeViewSlots` in `common` (no Xlib, no Win32) holds what `WindowsNativeViews` and
`LinuxNativeViews` do today:

- the slot map in attach order;
- the frame, clip and holes, with empty holes dropped;
- place only when changed;
- refuse focus on a hidden slot;
- `detachAll`;
- `covers(x, y)`;
- `NativeViewFocus`;
- region → rectangles (`NativeViewRegion.visibleRects(): List<PixelRect>`, relative to `bounds`).

Its backend, `NativeViewSlotsBackend`, is the same shape as `Win32NativeViewsBackend` was:
`parentHandle`, `attach`, `place(id, region)`, `setVisible`, `focus`, `focusScene`, `detach`,
and `restack(order)`, top first.

The backend is not asked where the focus is. The window reads it (`XGetInputFocus`, above) and
passes the answer, a `FocusAnswer` (outside, scene, or slot *n*), to
`NativeViewSlots.focusChanged(answer)`, which returns the events to report. The Win32 window,
whose C reports native view focus itself, never calls it.

`WindowsNativeViews` moves onto it for #363, and the X11 windows use it for #361 and #362.

## GraalVM Linux (#362)

The same rules, through the same C: `linux-shared/c/x11_native_views.c` ("The C surface"
above), compiled into the image and bound with `@CFunction` in `X11Natives`. `c/x11_window.c`
keeps no slot requests of its own. Its `dxc_native_view_parent` gives the top level to pass as
`window`, and `dxc_native_view_focus_owner`'s answer is passed to `focusChanged`. The image
links `-lX11 -lXext`.

The C pump must:

- check `xany.window` for each event;
- route a slot child's focus events and the top level's focus, enter and leave events to records
  the Kotlin side reads (`DXC_EVENT_FOCUS_DIRTY`, `_POINTER_ENTER`, `_POINTER_EXIT`);
- stop setting `dxc_focused` from raw `FocusIn`/`FocusOut`.

`X11Window.nativeViews` returns the shared logic over that backend. The events go out through
`WindowListener.onEvent`.

## Tests (written first)

**No display**, in `common/test`, run on every target:

- `visibleRects`: no holes gives the bounds. A square hole in the middle gives 4 rectangles
  covering bounds − hole. A hole over an edge, overlapping holes, and a hole outside the bounds
  are handled. A rounded hole gives an area within one pixel per row of the arc of
  `PixelRoundRect.contains`. In every case, no rectangle overlaps another and the union equals
  `contains` sampled at pixel centres.
- `NativeViewSlots` with a fake backend:
  - the same region twice places once;
  - `focus` on a hidden slot calls nothing;
  - `focusChanged` answers in sequence (slot 1, outside, top level, slot 1) give `IN 1`,
    `OUT 1`, nothing, then `IN 1` on key again, and the backend is asked to focus 1;
  - `covers` respects holes and hidden slots;
  - `detachAll` detaches in order.

**Xvfb**, in `native/linux/test`, modelled on `LinuxNativeViewsTest` and macOS
`NativeViewSlotTest`. The child is an `XCreateSimpleWindow` on the window's connection, and the
test pumps until the condition holds or 2 s pass:

- **The child keeps its size.** Frame 10, 20, 200×120 with clip 10, 20, 200×60. `XGetGeometry`
  on the child gives 200×120. The container (`XQueryTree` parent) gives 200×60 at 10, 20. A
  scroll moves the child, not its size.
- **The shape.** One hole at 50, 40, 40×30. `XShapeGetRectangles` on the container gives
  `visibleRects` for `ShapeBounding` and for `ShapeInput`. Without holes there are no shape
  rectangles beyond the bounds.
- **After the present.** A `place` asked for during a frame leaves the container where it was
  until that frame is presented, then moves it (`XGetGeometry` before and after).
- **No SHAPE 1.1, no views.** With the version check made to answer 1.0 (a test seam on the
  query), `attach` returns false, and one line on standard error names the version.
- **Stacking.** Attach 1, then 2, then re-place 1. `XQueryTree(top)` lists the container of 2
  after the container of 1.
- **Inferior is not unfocus.** With the window key, `XSendEvent` a `FocusOut` with detail
  `NotifyInferior` to the top level. `isKey` and `isFocused` stay true, and no `onFocusChanged(false)`
  is heard.
- **Focus from the server.** `focus(1)` reports nothing until the pump has run. After it, there is
  exactly one `NATIVE_VIEW_FOCUS_IN 1`. `focusScene` gives `NATIVE_VIEW_FOCUS_OUT 1`. `focus` on a
  hidden slot gives no event and no X error. Destroying the child while attached and then calling
  `focus` does not end the process.
- **Enter and exit.** Move the pointer with `XWarpPointer` (or XTest) into a slot, into a hole,
  and back. The events are `POINTER_EXIT`, `POINTER_ENTER`, `POINTER_EXIT`, `POINTER_ENTER`, and no
  `POINTER_MOVE` is heard while inside the slot.
- **BadMatch is transient.** The caller unmaps its own child while the slot is shown, and
  `focus(1)` is refused with `BadMatch`: nothing is reported and the window stays key. Once the
  caller maps the child again, `focus(1)` gives `NATIVE_VIEW_FOCUS_IN 1`.
- **Close.** `parentHandle` is 0 after `close`. The child still exists (`XGetWindowAttributes`
  succeeds), it is unmapped, and its parent is the root. A second window stays open, so the
  shared connection, and with it the child, outlives the closed one.

The existing `fr81_linux_native_views_attach_place_focus_and_detach` expects `focus` to report at
once. It changes to pump after each step until the server has done it: the window is made key
and the slot shown before `focus(1)`, since the server gives no focus to an unmapped container or
in a window that is not key, and `focusScene` waits for `IN 1`. Its assertion is unchanged.

`graalvm-linux/test` runs the same Xvfb list against the C backend.
