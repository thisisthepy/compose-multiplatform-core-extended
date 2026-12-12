# One frame clock per window (#365, compose-rust #1144, NFR-9 5.1.1)

## What is wrong

A Kotlin/Native macOS window draws a hosted scene from two clocks at once:

1. **The turn.** The embedder pumps the host (`MacosWindow.pumpHost`, compose-rust on a 1/60 s
   `NSTimer`). `ComposeWindow.turnOnce` draws with `frames.draw()` whenever anything was asked
   for: `paint` → `MetalWindowSurface.begin` → present.
2. **The display.** `MacosWindow.requestFrame` sets `view.needsDisplay`, so AppKit draws through
   `updateLayer` → `metal.draw(::paintFrame)` → `host.renderTo`, a second draw path into the
   same layer, at the display's rate. The same call asks the host for a frame, so the next turn
   draws as well.

While anything animates, both produce whole frames: 94 to 114 frames/s on a 75 Hz display.

## The rule

A window has exactly one clock that draws: its display's. Everything else asks it.

- **`WindowPlatform.drawsOnDisplayClock`** (new, default `false`). A platform that answers
  `true` owns drawing: its `requestFrame()` schedules one frame on the window's next display tick,
  and on that tick it calls the host back (`ComposeWindow.drawFrame()`). Requests between two
  ticks are one frame.
- **`ComposeWindow.turn`** still reads the system, runs pending work and recomposition, and hands
  the scene what was heard. On such a platform it never draws. Where it used to draw (nothing
  drawn yet, something heard, a request, an invalidation, pending recomposition), it calls
  `platform.requestFrame()` instead. Platforms that answer `false` (X11, GraalVM, Windows) keep
  drawing from the turn as now.
- **`ComposeWindow.drawFrame()`** (new) is the one entry for a tick: `frames.draw()` and then what
  follows a frame today (the input method's place, readers, the system menu). `WindowFrames.draw`
  is entered only from here and from the resize painter.

## macOS

- **The clock.** A `DisplayClock` per `MacosWindow`:
  - On macOS 14 and later, `NSView.displayLinkWithTarget:selector:`, a `CADisplayLink` that
    follows the screen the view is on. A window moved to another display ticks at that display's
    rate with no code of ours.
  - Before 14, a `CVDisplayLink` bound to the window's screen (`NSScreenNumber`). It is rebound on
    `windowDidChangeScreen`. Its callback, on CoreVideo's thread, posts one coalesced block to the
    main queue.
  - Without a screen (headless), one `NSTimer` at `NSScreen.maximumFramesPerSecond`, else 60 Hz.
- **Requests.** `MacosWindow.requestFrame()` marks the window dirty and resumes the clock. It no
  longer sets `needsDisplay`.
- **Ticks.** A tick on a dirty window clears the mark and draws once through the host's
  `drawFrame()`, which presents through `MetalWindowSurface`. A tick on a clean window draws
  nothing and pauses the clock, so an idle window costs no ticks.
- **The second path goes.** `updateLayer` draws through the resize painter (`frames.draw()`), the
  same path, never `host.renderTo`. It runs when AppKit asks: a live resize, a change of backing
  scale, first display. Such a draw is the frame for that tick: it clears the dirty mark, so the
  next tick does not draw again unless asked again. `renderTo` stays for embedders that draw
  into a canvas of their own; the window does not call it.
- **The first frame.** A window draws its first frame as it opens: `MacosWindow.setContent`
  calls `drawFrame()` once, right after the host has opened, outside a tick (as the frames
  `updateLayer` draws are). Waiting for the first tick left a new window blank until the link
  first fired, which on a GitHub macOS runner had not happened 0.4 to 0.6 s after the window
  opened (compose-rust t32c, run 48726437673). Every later frame is the clock's.
- **Time.** `frameTimeNanos()` answers the link's target timestamp, so an animation advances by
  display time.
- **Several windows.** One clock per window and one shared host driver, so each window draws at
  its own display's rate.

## Linux

The same rule, lower priority, as a follow-up in two parts, in this order:

1. **Frames per window.** With two windows on one host driver, the second window gets no
   frames at all (compose-rust #1144). Each window has to be drawn on its own requests,
   whichever window the turn read events for.
2. **Vsync.** The X11 windows (Kotlin/Native and GraalVM) set no swap interval, so their loop is
   not tied to the display and can outrun it where the swap does not block. The fix is
   `glXSwapIntervalEXT(1)`, with the swap as the window's clock.

## Tests (written first)

- **scene, every platform.** A fake platform with `drawsOnDisplayClock = true` and a scene that
  invalidates on every frame. Any number of turns draw nothing (`WindowSurface.begin` is never
  called) and ask the platform for frames. Each `drawFrame()` draws exactly one. With `false`,
  the turn draws as before.
- **native/macos.** A window with an infinite animation, for at least 2 s on the display clock:
  frames drawn ≤ display ticks and ≥ 0.95 × ticks. A live resize during it does not add frames
  beyond the ticks.
- **compose-rust** keeps `nfr9_one_frame_clock_per_window_macos_host_frames_equal_display_ticks`
  and moves its pin once this lands. Its own turn timer (`MacosWindowBackend.kt`, `TURN_SECONDS`)
  then only pumps.
