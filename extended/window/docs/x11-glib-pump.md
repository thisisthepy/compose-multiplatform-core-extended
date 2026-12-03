# X11 pump waits on GLib too (#358)

## What is wrong

`X11Window.pump(ms)` calls `X11Connection.pump`, whose `wait` polls the X connection
(`XConnectionNumber`), each window's wake pipe and the bus sockets of open file dialogs. None of
GLib's descriptors is in that set. A WebKitGTK view on the same thread (compose-rust's WebView
renderer) gets its events (load finished, script message, script result) through the default
`GMainContext`, which runs only after `pump` returns. Such an event therefore waits out the
whole timeout (16 ms at 60 Hz) and is handled one turn late.

## The rule

`pump(ms)` returns as soon as there is work on the X connection, a wake, a dialog's bus or
**the GLib main context**. Before it returns, it dispatches whatever the context has ready.
Write this rule into the KDoc of `WindowPlatform.pump` and of `X11Window.pump`.

## Approach

1. **GLib is not linked at build time.** The native Linux window must still run where GLib is
   absent. Look up `g_main_context_default`, `_acquire`, `_release`, `_prepare`, `_query`,
   `_check` and `_dispatch` through `dlopen("libglib-2.0.so.0", RTLD_NOLOAD | RTLD_LAZY)`.
   GLib is used only when the process has already loaded it, as WebKitGTK does. Otherwise
   `wait` is unchanged.
2. **One iteration, split around our poll.** These are the same steps as
   `g_main_context_iteration`:
   - Call `g_main_context_acquire(ctx)`. If it fails (another thread owns the context), skip
     GLib for this turn.
   - Call `g_main_context_prepare(ctx, &priority)`. If it returns TRUE, a source is already
     ready, so poll with timeout 0.
   - Call `n = g_main_context_query(ctx, priority, &glibTimeout, fds, capacity)`. If
     `n > capacity`, grow the array and query again. `GPollFD` and `pollfd` have the same layout
     (fd, events, revents), so copy them into the tail of `watched`.
   - The timeout passed to `poll` is the smaller of our timeout and `glibTimeout` (when
     `glibTimeout >= 0`).
   - Call `poll(...)` and copy `revents` back into the `GPollFD`s.
   - `if (g_main_context_check(ctx, priority, fds, n)) g_main_context_dispatch(ctx)`, then
     `g_main_context_release(ctx)`.

   This also runs when `pump` does not wait (timeout 0 or X events pending), so a GLib source
   that is ready is dispatched on every turn.
3. **Re-entrancy.** A GLib callback can call back into the window (draw, `wake`). Dispatch after
   the X read and before `deliver()`, outside the `reading` guard. A `pump` called from inside a
   GLib callback skips the GLib step (a `dispatching` flag), just as `g_main_context_iteration`
   refuses to iterate recursively on a context the thread already owns.
4. **Cost.** Without GLib loaded: one `dlopen` check when the connection opens, then cached.
   With GLib: one prepare, query and check per turn over a handful of descriptors.

## Tests first (extended/window/native/linux/test/GlibPumpTest.kt)

They run under Xvfb like the other Linux tests and are skipped when `libglib-2.0.so.0` cannot
be loaded.

1. **Timeout source within one pump.** Load GLib (`dlopen` with `RTLD_GLOBAL`), add
   `g_timeout_add(5, cb)` on the default context and call `pump(100)` once. `cb` has run and the
   call took less than 50 ms. Today this fails: `pump` sleeps 100 ms and never dispatches.
2. **An fd source ends the wait.** Watch a pipe with `g_unix_fd_add` and have another thread
   write to it 10 ms in. One `pump(500)` returns in less than 100 ms with the callback run.
3. **No GLib, no change.** Without GLib loaded, `pump(20)` still waits about 20 ms, and X events
   and wakes (`WakeTest`, `WakeLatencyTest`) behave as before.
4. **Context owned by another thread.** While another thread holds `g_main_context_acquire`,
   `pump` neither blocks nor dispatches, and still returns on X events.
5. **Re-entrant pump.** A callback that calls `pump(0)` does not dispatch again recursively.
6. (Downstream, in compose-rust.) A message posted from the page reaches the listener within one
   pump, not one turn later.
