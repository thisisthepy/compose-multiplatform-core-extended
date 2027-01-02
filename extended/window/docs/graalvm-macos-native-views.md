# Native view slots in the GraalVM macOS window (#364, compose-rust #1142)

Built in #380 as specified here. Tests 1 to 21 and 23 below are written (the Kotlin ones in
`GraalMacosNativeViewsTest`, the Obj-C ones in `native/appkit_native_views_test.m`, 20 in
`native/appkit_window_test.m`); 22 is not, for the reason given under it.

## What is asked

`graalvm.macos.NativeWindow` gets `val nativeViews: NativeViews?`, the same shape the Kotlin/Native
macOS window (`MacosNativeViews`) and the GraalVM Win32 window (`Win32GraalWindow.nativeViews`,
#373) already have: `parentHandle`, `attach`, `setFrame`, `setVisibleRegion`,
`setFrameAndVisibleRegion`, `setVisible`, `focus`, `focusScene`, `detach`. Focus moving into and
out of a slot, and the pointer leaving the scene for a slot, arrive among `drainWindowEvents()`
as `NATIVE_VIEW_FOCUS_IN` / `NATIVE_VIEW_FOCUS_OUT` (slot id in `keyCode`) and `POINTER_EXIT` /
`POINTER_ENTER`.

## What is there today

- **Common.** `NativeViewSlots` (common) holds the slot logic every platform shares: ids, the
  attach order, the region each slot was last placed with, "send only what changed", focus only
  to a shown slot, `covers(x, y)`, `detachAll()`, and `focusChanged(FocusAnswer)` turning what the
  platform reads (`Outside`, `Scene`, `Slot(id)`) into the events to report, including giving a
  remembered slot its focus back when the window becomes key again. Under it,
  `NativeViewSlotsBackend` makes the system calls: `parentHandle`, `attach`, `place`, `setVisible`,
  `focus`, `focusScene`, `detach`, `restack`.
- **Win32 GraalVM.** `Win32GraalNativeViewsBackend` is a thin `@CFunction` binding of the shared
  C (`dxc_native_view_*`). The C reports focus and pointer events itself through its queue, so
  that window never calls `focusChanged`. `Win32GraalWindow` wraps the backend so a closed window
  answers `parentHandle = 0` and refuses `attach`, and `close()` runs `detachAll()` before the
  window is destroyed.
- **Kotlin/Native macOS.** `MacosNativeViews` does everything in Kotlin over AppKit: a
  `NativeViewContainer` per slot (hit test pass-through outside the visible region,
  `acceptsFirstMouse`, swallows unhandled mouse events), containers as subviews of the content
  view above the Metal view (a transparent window also has `backdrop`, an `NSVisualEffectView`,
  under both), frames in points with y
  flipped, the clip as the container's bounds with `masksToBounds`, holes as a `CAShapeLayer`
  even-odd mask (or an alpha bitmap when holes overlap), placement inside the thread's current
  Core Animation transaction, the backdrop held `Inactive` while a slot shows, focus read from
  the window's `makeFirstResponder` override and `windowDidBecomeKey/ResignKey`.
- **GraalVM macOS.** No native view code at all. One window per process, all state in C statics
  (`appkit_window.m`). The window's content view *is* the Metal view (`DxcView`, layer-hosting:
  `view.layer = CAMetalLayer` set before `wantsLayer`). The glass backdrop, when asked for, is an
  `NSVisualEffectView` sibling under the content view in the frame view. AppKit runs on the main
  thread; Kotlin draws on its own thread and crosses with `dxc_on_main` (`dispatch_sync`, direct
  when already on main). During a live resize the main thread calls Kotlin back
  (`dxc_draw_frame`) to draw. Key state is `dxc_window_key`, set from the window delegate.

## Shape: common slot logic over a C backend

`GraalMacosNativeViewsBackend : NativeViewSlotsBackend`, a `@CFunction` binding as on Win32, and
`NativeWindow.nativeViews` is a `NativeViewSlots` over it, wrapped as `Win32GraalWindow` wraps
its own (closed: `parentHandle = 0`, `attach` false). Kotlin does not touch AppKit; the Obj-C
lives in a new `native/appkit_native_views.h` included by `appkit_window.m`, like
`appkit_accessibility.h`.

C entries (names from the issue, plus one; all take no window, as the process has one):

| Entry | Does |
| --- | --- |
| `int64_t dxc_appkit_native_view_parent_handle(void)` | The slot root view (below), 0 when no window is open. |
| `int32_t dxc_appkit_native_view_attach(int32_t id, int64_t handle)` | Wraps the `NSView` in a container, hidden, on top of the slots. 0 when the handle is no `NSView`, is the root or scene, or is already in a slot. |
| `void dxc_appkit_native_view_set_frame(id, x, y, w, h)` | Pixels, top-left origin. |
| `void dxc_appkit_native_view_set_visible_region(id, has_clip, cx, cy, cw, ch, const int32_t *holes, int32_t count)` | Holes as five ints each (x, y, w, h, radius), as on Win32. |
| `void dxc_appkit_native_view_set_visible(id, visible)` | |
| `void dxc_appkit_native_view_focus(id)` / `..._focus_scene(void)` | `makeFirstResponder`. |
| `void dxc_appkit_native_view_detach(id)` | Out of the window, hidden, not released. |
| `int32_t dxc_appkit_native_view_focus_answer(void)` | New: where the first responder is, read on main: -2 outside (not key), -1 scene, else slot id. |

The backend's `place(id, region)` makes one call (`set_frame` and `set_visible_region` both, or
one `..._place` entry carrying all of it, as Win32 does: recommended, one main-thread hop per
placement instead of two). `restack` is a no-op for the same reason as on Win32: a container is
added on top when attached and never moved after, so attach order is the stacking order.

### The view tree

`DxcView` is layer-hosting (it sets its own `CAMetalLayer`). Subviews of a layer-hosting view
are not supported by AppKit, so slots cannot hang from it. The window gets a plain layer-backed
root as its content view, as `installContent` does on Kotlin/Native:

```
frame view
├── NSVisualEffectView (backdrop, optional, unchanged)
└── content view: DxcSlotRoot (plain NSView, wantsLayer, not opaque)   ← parentHandle
    ├── DxcView (Metal, fills the root, autoresizes)
    ├── container slot 1
    └── container slot 2 (attached later, on top)
```

The root is installed when the window opens, whether or not a slot is ever attached, so nothing
about the view tree changes at attach time. `makeFirstResponder:view` stays on `DxcView`. The
accessibility and title-bar code that reads `window.contentView` must be pointed at `DxcView`
(audit every `contentView` use in `appkit_window.m` and `appkit_accessibility.h`).

### Placement

- Pixels to points: divide by `window.backingScaleFactor`; y flipped against the root's height
  (`root.bounds.size.height - bottom/scale`). Containers carry `NSViewMinYMargin` so a slot keeps
  its distance from the top while the window resizes; the caller's view `autoresizingMask = 0`.
- **Clip.** The container's frame is the region's `bounds` (frame ∩ clip), `layer.masksToBounds`;
  the caller's view keeps the whole frame, offset inside the container.
- **Holes.** Mask on the container's layer: one `CAShapeLayer` path filled even-odd when holes are
  disjoint (`NativeViewRegion.holesAreDisjoint`), an `kCGImageAlphaOnly` bitmap with each hole
  cleared when they overlap; radius kept under half the shorter side. No mask when no hole
  reaches inside the bounds. The mask is remade only when the cut (size, holes relative to the
  bounds, scale) changes, and the last one is kept for the frame-then-region case, as
  `MacosNativeViews` does. The cut is computed in C from the same numbers; the reference for
  every rule is `MacosNativeViews.place` / `cutOf` / `mask` / `addHole`.
- `setFrame`/`setFrameOrigin`/`setFrameSize` only for what differs.
- **Scale and height changes.** A slot placed at one scale or root height is placed again when
  either changes (window moved to another display, resize). The C does this itself on
  `viewDidChangeBackingProperties` and on the root's resize, from the last region it was given,
  since common `NativeViewSlots` will not resend an unchanged region.
- **Backdrop rule.** While any slot is shown the backdrop effect view is set to
  `NSVisualEffectStateInactive`, and back to `FollowsWindowActiveState` when none is (the
  measured reason is in `MacosNativeViews.backdropFollowsSlots`). Only when the backdrop exists.

### Holes and the pointer

`DxcSlotContainer` (Obj-C, the twin of `NativeViewContainer`):

- `hitTest:` returns nil when hidden or when the point (converted to root pixels) is outside the
  region or inside a hole, so a click in a hole goes to `DxcView` beneath. Otherwise
  `[super hitTest:] ?: self`.
- `acceptsFirstMouse:` YES.
- Empty `mouseDown/Up/Dragged`, right and other variants, `scrollWheel`, `mouseMoved`: a mouse
  event the caller's view leaves unhandled must not climb to the window's first responder, which
  may be `DxcView`.

`DxcView`'s tracking area covers the whole window, slots included. Its `mouseMoved:` asks "does a
shown slot show at this point?" (C, the same test as `hitTest:`): the first such move pushes
`POINTER_EXIT` (kind 22) and is not pushed as a move; the first move back pushes `POINTER_ENTER`
(21) then the move. `cursorUpdate:` does nothing inside a slot. Scroll and drag over a slot never
reach `DxcView` because hit testing sends them to the container.

The pointer test therefore lives in C, not in `NativeViewSlots.covers`: it runs on the main
thread inside AppKit's event dispatch, and the Kotlin slot state lives on the draw thread. The C
keeps its own copy of each slot's region (it needs it for the mask anyway).

### Focus: firstResponder to FocusAnswer

AppKit tells the main thread; Kotlin reports on the draw thread. Two ways to bridge, the second
recommended:

1. **C reports focus events itself** (the Win32 way): the C tracks `NativeViewFocus` state and
   pushes `NATIVE_VIEW_FOCUS_IN/OUT` into the queue; `focusChanged` is never called. Duplicates
   `NativeViewFocus` and the restore-on-key logic in Obj-C.
2. **C says "the focus may have moved", Kotlin asks and answers** (the X11 way, what
   `focusChanged` exists for). The `DxcWindow` overrides `makeFirstResponder:` and the delegate's
   `windowDidBecomeKey/ResignKey` push one internal event, `DXC_EVENT_FOCUS_MAYBE_MOVED`
   (new, 25, never surfaced). `drainWindowEvents` sees it, calls
   `dxc_appkit_native_view_focus_answer()` (read on main: not key → `Outside`; walk
   `firstResponder` up `superview` to a container → `Slot(id)`; else `Scene`), maps it to a
   `FocusAnswer`, and splices `nativeViews.focusChanged(answer)` into the drained list at that
   position. Restoring a remembered slot after re-activation, ignoring a slot detached a moment
   ago, and not focusing an unshown slot all come from common, already tested.

`drainWindowEvents` is a top-level function today; it needs the window's `NativeViewSlots`.
Keep it top-level and have `NativeWindow` register its slots in a process-wide holder at open and
clear it at close (one window per process), or add `NativeWindow.drainEvents()` and leave the
top-level as a delegate. Recommended: the method, matching `Win32GraalWindow.drainEvents`.

`focus(id)` / `focusScene()` from common are only called while key (common guarantees it), and
the `makeFirstResponder:` they cause comes back as `FOCUS_MAYBE_MOVED`, so what is reported is
what AppKit did, not what was asked.

### Close ordering

`NativeWindow.close()`:

1. `closed` flag set, so `parentHandle` answers 0 and `attach` refuses from here on.
2. `slots.detachAll()` in attach order: each focused slot gives the keyboard back to the scene
   first, each container is removed and the caller's view is `removeFromSuperview`'d, not
   released. The caller still owns it and destroys it after `close()` returns.
3. Pending focus events from step 2 are dropped with the rest of the queue (the window is gone;
   matches Win32, which reports nothing after close).
4. `dxc_native_window_close` as today.

Note the order differs from today's `close()` (`compareAndSet` first, then the C): the flag goes
first, detach second, destroy last, all on the calling thread, each C call hopping to main.
The C close also detaches anything still attached (a window the system closed under us), in
attach order, without touching Kotlin.

### Threading

- Every `dxc_appkit_native_view_*` entry runs its body through `dxc_on_main`. From the draw
  thread this is a `dispatch_sync`; from a live-resize draw callback (already on main) it runs
  inline. No entry may be called while holding `dxc_event_lock`.
- The C slot table (regions for hit testing and re-placement on scale change) is touched only on
  main, so it needs no lock.
- **Same-frame placement.** On Kotlin/Native the place call lands in the run loop's implicit
  transaction and commits with the drawable. Here placement is a `dispatch_sync` to main, whose
  block commits its own implicit transaction at the end of that run loop pass, independently of
  the drawable the draw thread presents later. A slot can therefore reach the screen one frame
  ahead of the scene drawn for it. Recommended first step: do it the simple way, port
  `NativeViewSameFrameTest` and measure. If the skew shows, queue placements in C and apply them
  in the same main-thread block that presents (present with `presentsWithTransaction` for frames
  that carry a placement), as the live-resize path already does.
- `parentHandle` crosses as an `int64_t` of an unretained pointer; the caller makes its view and
  passes it back on main.

### "Has slots" before open

The issue asks for a flag readable before the window opens. A top-level
`const val NATIVE_VIEWS_SUPPORTED = true` in `graalvm.macos` (and the same in graalvm-windows), or
`AppKitWindowPlatform.supportsNativeViews`. Recommended: a top-level constant, since
`WindowPlatform.nativeViews` is null until open by contract and compose-rust only needs to pick a
code path.

## Tests to write first

Kotlin, against a fake backend (pure, run everywhere):

1. `closing_the_window_detaches_every_slot_in_order_before_it_is_destroyed` (mirror of
   `Win32NativeViewsTest`): detaches in attach order, then destroy, `parentHandle` 0 and `attach`
   false after close, second `close()` a no-op.
2. A drained `FOCUS_MAYBE_MOVED` with the fake answering `Slot(3)` yields `NATIVE_VIEW_FOCUS_IN`
   for 3 at its position among the other events; `Outside` then `Scene` restores the remembered
   slot via `backend.focus` and reports nothing until the answer is `Slot(3)`.
3. The internal kind 25 never reaches the caller.
4. `place` sends one C call with holes packed five ints each, freed afterwards; no holes → null.

Obj-C tests in `appkit_window_test.m` (or a new `appkit_native_views_test.m`), mirroring
`native/macos/test/NativeViewSlotTest.kt` one for one:

5. View placed where `set_frame` says, in points of the backing scale, y flipped.
6. Move-only and resize-only each land correctly (`setFrameOrigin` / `setFrameSize` paths).
7. Rounded hole and clip show the scene where they cut (mask present, hit test falls through).
8. Overlapping holes both cut (bitmap mask).
9. Clip with no hole inside it: no mask, container bounds only.
10. Same frame and region again change nothing (no new mask layer, frames untouched).
11. Frame and region in one call place as the two calls do.
12. Hidden view kept, shows again; detach leaves it alive and out of the tree.
13. Backdrop held `Inactive` while a slot shows, back when none does; untouched with no backdrop.
14. Click in the view makes it first responder → answer `Slot(id)`; `focus_scene` → `Scene`.
15. Window resigning and regaining key: answer `Outside`, then focus restored to the slot.
16. Hiding or detaching the focused view gives the keyboard back to the scene.
17. Pointer moving into the view pushes `POINTER_EXIT` and no move; back pushes `POINTER_ENTER`.
18. Scroll over the view pushes nothing; cursor update inside a slot is not reset by the scene.
19. Scale change (simulated `viewDidChangeBackingProperties`) re-places from the stored region.
20. The content view is the slot root, `DxcView` fills it, title bar / accessibility still read
    the Metal view (regression for the tree change, before any slot code).
21. Calls from a background thread run on main (no AppKit off-main assertion), and from the
    live-resize callback do not deadlock.
22. Port of `NativeViewSameFrameTest`: a slot placed in the same turn as the frame drawn under it
    shows in the same picture (measurement first; the pass bar set from what it shows).
    **Not written: it cannot run without the Screen Recording permission.** What it checks is
    which picture the window server composited each change into: the slot container's frame,
    committed by the main thread's Core Animation transaction, and the `CAMetalLayer` drawable,
    presented from the draw thread. Nothing in the process records that. The model and
    presentation layer trees hold the slot's new frame as soon as its transaction commits,
    whether or not the drawable drawn for it has reached the screen; the drawable's
    `presentedTime` says when it was shown, but not which commit of the layer tree it was shown
    with. Only a picture of the screen does. `CGWindowListCreateImage` needs the same permission
    and draws the window again rather than returning what was composited (the Kotlin/Native
    test measured it disagreeing with ScreenCaptureKit in 61 of 96 pictures), so it is no way
    round. GitHub's macOS runners grant no Screen Recording permission, so the Kotlin/Native
    test skips there too. The port is left for a machine that has the permission, as a test
    that skips without it, like the original; until then the placement path is the simple
    `dispatch_sync` one this spec recommends, unmeasured for skew.
23. Placing four views a frame costs what changed (port of the cost test, logged, not gated).

## Open questions in #364, and recommendations

No comments were on the issue when this was written; these are the questions its text leaves
open.

1. **Above or under the scene view?** The issue says "above earlier slots and under the scene
   view". Under an opaque Metal layer a slot would be invisible, and Kotlin/Native puts slots
   *above* the scene with holes cut in the slot. **Recommendation: above the scene, as on
   Kotlin/Native and Win32**; read "under" as a slip, and confirm with the leader.
2. **Who reports focus, C or Kotlin?** **Recommendation: Kotlin through
   `NativeViewSlots.focusChanged`** (the "focus may have moved" event plus a C answer). It reuses
   the tested common restore logic instead of writing it a third time in Obj-C.
3. **`drainWindowEvents` top-level vs per window.** **Recommendation: add
   `NativeWindow.drainEvents()`** and keep the top-level function delegating to the open window,
   so existing callers keep working.
4. **Separate `set_frame` / `set_visible_region` entries vs one place call.** The issue names both
   separately. **Recommendation: keep the issue's names for the C ABI, and add
   `dxc_appkit_native_view_place` that common's `place` uses**: one main-thread hop per frame per
   slot instead of two, and it cannot show a new frame with an old region.
5. **Same-frame guarantee.** Not achievable for free with placement on a different thread from
   present. **Recommendation: ship the simple `dispatch_sync` path behind the ported
   `NativeViewSameFrameTest`, and only add present-with-transaction batching if the test shows
   skew.**
6. **"Has slots" flag.** **Recommendation: top-level `NATIVE_VIEWS_SUPPORTED` constant** in each
   GraalVM window module.
7. **Content view change.** Needed for any of this (`DxcView` is layer-hosting). **Recommendation:
   land the slot-root content view as its own first commit with test 20**, before any slot code,
   since it touches resize, title bar and accessibility paths.
8. **Ordering with train-24 / #355.** The issue puts implementation after them. This spec does
   not depend on either; implementation should rebase on #373 (Win32 GraalVM slots) for the
   shared wrapper pattern.
