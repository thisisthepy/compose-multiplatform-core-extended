# The OS webview host (design, for review)

Status: design, tracked in #332. The owner's review on 2026-11-28 did not take place; the leader
let the work go on (2026-11-29). Each backend lands complete, with its §9 probe, in its own PR.

## 1. What and why

The owner, 2026-11-27: *"아니 뭔 소리야 extended에 있어야지. 그리고 그걸 compose-rust랑
dioxus-compose에 넣어야지. 왜 자꾸 웹뷰를 안쓴다는 말을 과대 해석하는거지? 개들 UI 구현을
웹뷰로 하면 안된다는거지 웹뷰가 없어도 된다는 말이 아니잖아"*

So:

- "No webview" means **no UI built out of a webview**. It never meant that a window cannot
  *contain* one. Web content belongs inside a native window as one widget among others. Examples
  are a VS Code Web session, a plugin's JCEF page (the thin client's L3), a document preview or
  a login page.
- The host for that widget lives **in this fork** (`compose-multiplatform-core-extended`, the
  window modules), next to the native view slots it sits in.
- compose-rust and dioxus-compose expose it as a widget. Ember's `ember/ide-webview` moves onto
  it (Ember INTENT D58).

Today `ember/ide-webview` is a separate process with its own window (tao + wry). After this, the
same page sits inside the Ember window as a widget. It is laid out, clipped, covered by menus and
focused like any other node.

### Out of scope

- The web target. compose-rust and dioxus-compose on the web would use an `<iframe>`, which needs
  none of this module.

- Building any application UI in HTML. The rule above stands.
- A browser: no tabs, history UI, downloads UI or extensions. Those are the caller's to build if
  it wants them.
- Rendering web content into the Compose scene (offscreen web rendering). The OS view is a real
  child view above the scene, as the native view slots already are (§4).

## 2. What already exists

Most of the hard part is done. Common's `NativeViews` (`extended/window/common/.../NativeViews.kt`,
compose-rust FR-81) places a platform view the caller made in a window. It does this on macOS
(`MacosNativeViews`), Windows (`WindowsNativeViews`, `c/win32_native_views.h`) and X11
(`LinuxNativeViews`):

- `attach(id, handle)` for an `NSView*`, `HWND` or X window id, and `detach`;
- `setFrame` / `setVisibleRegion` / `setFrameAndVisibleRegion` in window pixels (Compose's
  `boundsInWindow`). The view is cut to its ancestors' clip, and every Compose overlay above it
  (menu, popover, dialog, sheet) is cut out as a rounded hole, so the overlay shows on top and
  gets the pointer;
- `setVisible` (hidden keeps the view's state), `focus`, `focusScene`;
- focus reported back as `WindowEvent.NATIVE_VIEW_FOCUS_IN` / `NATIVE_VIEW_FOCUS_OUT`.

compose-rust's `NativeView` node (`renderer/desktop/src/renderer/HostNativeView.kt`) drives it
from Compose's layout pass in the same frame, so a view scrolled with its content does not trail
by a frame.

What is missing is the view itself. `NativeViews` "never creates one and links nothing for one".
The webview host is that missing piece: it **creates, drives and destroys the OS webview**, and
hands its handle to `NativeViews`.

## 3. Layering

```
compose-rust  WebView node  ─┐            dioxus-compose  <webview> element ─┐
                             │ (widget: props, events)                       │
                             ▼                                               ▼
fork  extended/window/common    WebViewHost / WebView   (the API and the page's bridge script)
fork  extended/window/apple-webview, windows-webview, linux-webview   (one backend per OS)
                             │ handle (NSView*, HWND, X window)
                             ▼
fork  extended/window/common    NativeViews   (place, clip, holes, z-order, focus)  ← exists
                             │
                             ▼
      OS: WKWebView · WebView2 · WebKitGTK · android.webkit.WebView
```

The API is in `common`, next to `NativeViews`: it names no platform, and every window module
already has it. Each backend is a module of its own beside its window, so only an application
that shows web content links the OS webview: `apple-webview` (`AppleWebViewHost`, macOS and iOS),
`windows-webview` (`WindowsWebViewHost`) and `linux-webview` (`LinuxWebViewHost`).

Every system speaks one C contract, `dxc_webview.h`, a byte-identical copy in each module's
`cinterop/include` (the Linux workflow compares them): `win32_webview.cpp` (WebView2),
`apple_webview.m` (WKWebView, macOS and iOS) and `x11_webview.c` (WebKitGTK). Above it,
common's `NativeWebViewHost` turns the C's events into `WebViewListener` calls and keeps the
bridge script, the origins and the custom-scheme requests, once for every system; each module
adds only its cinterop adapter and how its bridge script posts. The native image calls the same
functions by name (`graalvm/graalvm-webview`), so both paths run one implementation per system.

A caller of the C names itself twice in its callbacks: `user`, which the Kotlin/Native adapters
make the view's sink and the native image its isolate thread, and `tag`, which every event and
the navigation question carry back, so the native image can tell its views apart. `pump` and
`poll_fds` exist on every system and do something only on Linux.

## 4. API (common)

The shape follows what every one of the four webviews can do, and nothing that only one can.

```kotlin
/** Makes webviews for one window. Nothing is loaded until the first create (§7). */
interface WebViewHost {
    /** Available, or Unavailable(reason): the WebView2 runtime or libwebkit2gtk-4.1 missing. */
    val availability: WebViewAvailability

    /**
     * Starts making a webview for [config]. The view arrives in [WebViewListener.onReady] (or
     * onFailed), always after create returns: creation is asynchronous on Windows (WebView2),
     * and every backend reports the same way. The first page loads after onReady.
     */
    fun create(config: WebViewConfig, listener: WebViewListener): WebView
}

data class WebViewConfig(
    val url: String? = null,                       // or html below
    val html: String? = null,
    val baseUrl: String? = null,                   // for html
    val schemes: Map<String, WebResourceHandler> = emptyMap(),   // app://, ember://: below
    val documentStartScripts: List<String> = emptyList(),        // injected before page scripts
    val profileDirectory: String? = null,          // cookies, storage; null = ephemeral
    val devTools: Boolean = false,                 // inspector, off in release builds
    val userAgentSuffix: String? = null,
    val runtimeDirectory: String? = null,          // Windows: a Fixed Version runtime; null = installed
    val allowedOrigins: Set<String>? = null,       // who talks to the host (§8.1); null = own origins
    val folder: WebViewFolder? = null,             // a local folder served at a custom origin (§8.2)
)

/** A local folder served at [origin], `scheme://host` of a custom scheme (§8.2). */
data class WebViewFolder(val path: String, val origin: String)

interface WebView {
    /** The view to attach with NativeViews.attach: NSView*, HWND or X window id. 0 unless Ready. */
    val handle: Long

    /** Creating, Ready or Gone (§4.1). Calls other than focus and destroy do nothing unless Ready. */
    val state: WebViewState

    fun loadUrl(url: String)
    fun loadHtml(html: String, baseUrl: String? = null)
    fun reload(); fun stop(); fun goBack(); fun goForward()

    /** Runs [script] in the page's main frame; the result is the JSON of its value. */
    fun evaluateJavaScript(script: String, onResult: (Result<String>) -> Unit)

    /** Host → page: [json] arrives as a `message` event whose data is the parsed value (§6.6). */
    fun postMessage(json: String)

    fun setZoom(factor: Double)

    /** Focus inside the view, for Tab into it from the scene (§5). Kept while Creating (§4.1). */
    fun focus(direction: WebFocusDirection = WebFocusDirection.Programmatic)

    /** Takes the view down. The caller detaches it from NativeViews first. */
    fun destroy()
}

enum class WebViewState { Creating, Ready, Gone }

interface WebViewListener {
    fun onStateChanged(state: WebViewState) {}     // every change the view makes itself (§4.1)
    fun onReady(view: WebView) {}
    fun onFailed(reason: String) {}
    fun onNavigationStarting(url: String, isMainFrame: Boolean, userInitiated: Boolean): NavigationDecision =
        NavigationDecision.Allow
    fun onNewWindowRequested(url: String) {}       // no backend opens a window itself
    fun onLoadFinished(url: String, success: Boolean) {}
    fun onTitleChanged(title: String) {}
    fun onMessage(json: String) {}                 // page → host (§6.3)
    fun onFocusLeaving(direction: WebFocusDirection) {}   // Tab past the last element (§5)
    fun onProcessGone(reason: String) {}           // the page's process ended: Gone (§4.1)
}

/**
 * Answers requests for one custom scheme (`app://…`). The answer may come later and from any
 * thread: the handler keeps [reply] and calls it once, when the application has the bytes (for
 * the thin client, after a round trip to the server; for compose-rust, when the Host answers the
 * request id it was sent). A request the page abandoned (navigated away, view destroyed) is
 * reported through [WebResourceRequest.onCancelled] and its reply is then ignored.
 */
fun interface WebResourceHandler {
    fun handle(request: WebResourceRequest, reply: WebResourceReply)
}

class WebResourceRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: ByteArray?,
) {
    /** Called on the window's thread if the page stops waiting before the reply. */
    var onCancelled: (() -> Unit)? = null
}

/** Called once. Thread-safe: the backend carries the answer to the view's thread. */
interface WebResourceReply {
    fun respond(status: Int, headers: Map<String, String>, body: ByteArray)
    fun fail()                                     // answered as a network error
}
```

Each backend can take a deferred answer:
- **WKWebView:** `WKURLSchemeTask` is answered whenever the handler is ready (the task is kept
  until `didFinish`; `stopURLSchemeTask` is the cancellation).
- **WebView2:** `WebResourceRequested` takes `GetDeferral()`; the response is set and the
  deferral completed later.
- **WebKitGTK:** `WebKitURISchemeRequest` is finished later with `webkit_uri_scheme_request_finish`
  (or `_finish_error`).
- **Android:** `shouldInterceptRequest` runs on a worker thread of WebView's, which waits for the
  reply. A reply that never comes is a request that hangs, as in a browser.

The navigation decision ([WebViewListener.onNavigationStarting]) stays synchronous: every backend
asks it synchronously, and compose-rust's Host decides it in its handler.

Threading: every call and every callback is on the thread that pumps the window, as with
`NativeViews`. The backends marshal from their own threads (WebView2 completion handlers, GTK
callbacks) onto it.

What the widget layer does with it:

1. On first composition, it calls `create`. On `onReady`, it calls `NativeViews.attach(slot, view.handle)`.
2. Each layout pass calls `setFrameAndVisibleRegion`, as the `NativeView` node already does.
3. On dispose, it calls `detach`, then `destroy`.

### 4.1 Readiness

A view is in one of three states, `WebView.state`. It starts in **Creating** and only moves
forward:

```
Creating ──READY──▶ Ready ──PROCESS_GONE──▶ Gone
    │                 │                       ▲
    └────FAILED───────┼───────────────────────┤
                      └──────destroy()────────┘   (destroy() from Creating too)
```

- **Creating:** from `create` until the backend reports `DXC_WEBVIEW_READY` or
  `DXC_WEBVIEW_FAILED`, always after `create` returns.
- **Ready:** the view is made and takes calls. `handle` is the view to attach.
- **Gone:** the view will never be Ready again. Its creation failed (`onFailed`), the process that
  ran its page ended (`onProcessGone`), or the caller destroyed it. To show web content again the
  widget destroys it, if it has not, and creates another. A view that is Gone is never made Ready
  again in place, because not every system can do that: Android's WebView is unusable after
  `onRenderProcessGone`, and WebView2's controller is dead after its browser process exits.

Each change the view makes itself is reported by `onStateChanged`, then by the event that caused
it: `onStateChanged(Ready)` then `onReady`, `onStateChanged(Gone)` then `onFailed` or
`onProcessGone`. `destroy` reports nothing, since no callback comes after it, and `state` reads
Gone after it.

What each call does in each state:

| Call | Creating | Ready | Gone |
|---|---|---|---|
| `handle` | 0 | the view | 0 |
| `loadUrl`, `loadHtml`, `reload`, `stop`, `goBack`, `goForward`, `postMessage`, `setZoom` | nothing | done | nothing |
| `evaluateJavaScript` | `onResult` fails at once | run; its result comes later | `onResult` fails at once |
| `focus(direction)` | kept, the last one wins, and done once Ready (§5) | done | nothing |
| `destroy` | the view goes | the view goes | the view goes, if it has not |

A script still running when the view becomes Gone fails then, with why, and its result from the
system, if one comes later, is dropped. The first page (`url` or `html`) loads right after
`onReady`. A load asked for while Creating is not kept: the config's `url` or `html` is the
first page.

## 5. Focus, keyboard and IME

- **The OS webview owns text input inside the page**, IME composition included. Nothing of the
  scene's IME session crosses into it. While the webview has focus, the scene's text input
  session is ended, as when any native view slot takes focus.
- **Focus sync** uses the existing slot events: a click into the view gives
  `NATIVE_VIEW_FOCUS_IN`, and the widget moves Compose focus to its node. Focus moving elsewhere
  gives `NATIVE_VIEW_FOCUS_OUT`. When Compose focus moves onto the node (Tab from the previous
  focusable), the widget calls `NativeViews.focus(slot)` and `WebView.focus(Next)`.
- **Tab into the page** goes to its first element with `focus(Next)`, and Shift+Tab to its last
  with `focus(Previous)`; `focus(Programmatic)` gives the view the keyboard and leaves the page's
  own focus where it was. On every system the host does it in two steps, in this order:
  1. the backend's `dxc_webview_focus(direction)` gives the view the system's keyboard focus,
     and moves it to the first or last element where the system can:

     | System | Keyboard focus | First or last element |
     |---|---|---|
     | WebView2 | `MoveFocus(NEXT / PREVIOUS / PROGRAMMATIC)` on the controller | WebView2's own, from the reason |
     | WKWebView, macOS | `makeFirstResponder:` the WKWebView | the bridge script only |
     | WKWebView, iOS | `becomeFirstResponder` | the bridge script only |
     | WebKitGTK | XEmbed `FOCUS_IN` with `FIRST` / `LAST`, then `gtk_widget_child_focus` (`TAB_FORWARD` / `TAB_BACKWARD`) on the plug | the bridge script only: WebKitGTK gives the page the focus and picks no element |
     | Android | `requestFocus(FOCUS_DOWN / FOCUS_UP)` | the bridge script |

  2. the §6.6 script focuses the page's first element, or its last, for `Next` and `Previous`.
     It is the same on every system, so the element is the same everywhere, whether or not the
     system already chose it.

  Compose focus can reach the node before the view is Ready (Tab onto a webview still being
  made). The host keeps that `focus` and does it right after `onReady`, once the widget has
  attached the view, and after the first page starts loading. The page's first or last element
  is then the loading page's; if the document is replaced before it has one, the page keeps
  the keyboard and the next Tab starts from its start (Shift+Tab from its end), as a browser's
  does.
- **Tab out of the page** at its last (or, with Shift, first) element calls `onFocusLeaving`,
  and the widget moves Compose focus on. The backends:
  - WebView2 raises `MoveFocusRequested`;
  - WKWebView needs the key view loop (`nextKeyView`), or a document-start script that
    catches Tab at the ends;
  - WebKitGTK uses the XEmbed focus protocol (§6.3).
- **Application shortcuts while the page has focus** (Cmd/Ctrl+W, Q, the IDE keymap) reach the
  application first, which consumes them or passes them to the page:
  - WebView2 raises `AcceleratorKeyPressed` before the page;
  - macOS calls `performKeyEquivalent` on the window before the view;
  - GTK delivers `key-press-event` to the toplevel first.

  The window reports these as ordinary key events with a "from the native view" flag, so the
  keymap code does not change.

## 6. Per-OS backends

### 6.1 macOS: WKWebView

- **View:** system WebKit, nothing to ship. A `WKWebView` is added to the slot's container view.
- **Loading:** WebKit is not linked (compose-rust #1127 NFR-2, #384). The first host opens
  `/System/Library/Frameworks/WebKit.framework/WebKit` with `dlopen` (`RTLD_NOW | RTLD_LOCAL`,
  once, under `dispatch_once`) and finds its classes with `NSClassFromString`; nothing compiled
  names a WebKit class or symbol, and `applewebview.def` has no `-framework WebKit`. An
  application that links `apple-webview` and makes no webview has no WebKit image. The
  availability check does not load it. If WebKit cannot be loaded, creating the host fails
  with an `IllegalStateException` that says why, and availability reports the same reason from
  then on. `extended-window-macos.yml` checks the object with `nm -u`, a binary linking it with
  `otool -L`, and runs `apple-webview/cinterop/test/lazy_webkit_test.m`, a process that looks
  at its dyld images before and after its first host.
- **Calls:** `apple-webview/cinterop/include/apple_webview.m`, compiled with ARC into the klib
  through cinterop and by clang for the native image; the same file serves iOS (§6.5).
- **Resources:** custom schemes through `WKURLSchemeHandler`, registered in the
  `WKWebViewConfiguration` before creation.
- **Bridge:** messages through `WKScriptMessageHandler`. Document-start scripts through
  `WKUserScript`.
- **Title:** key-value observing of `title`.
- **Profile:** `WKWebsiteDataStore.dataStoreForIdentifier` (macOS 14+), with a UUID made from
  `profileDirectory`, so the same directory finds the same store next run. Before macOS 14 every
  named profile shares the application's default store.
- **Inspector:** `isInspectable` (macOS 13.3+) when `devTools`.
- **Process crash:** `webViewWebContentProcessDidTerminate`.
- **Scale:** the container and its view are in points. The slot already converts window pixels.

### 6.2 Windows: WebView2

The module `windows-webview` (`org.thisisthepy.compose.window:windows-webview`,
`WindowsWebViewHost(parentHandle)`): `c/win32_webview.cpp`, compiled by MSVC as C++17 without
exceptions or RTTI like windows-shared's `win32_dcomp.cpp`, with its surface in
`cinterop/include/dxc_webview.h`, and the Kotlin/Native adapter over it.

- **Runtime:** the Evergreen WebView2 runtime, present on Windows 11 and on updated Windows 10.
  `availability` reads `GetAvailableCoreWebView2BrowserVersionString`. Where it is missing, the
  widget shows the caller's fallback, and the host can name the bootstrapper.
- **Runtime directory:** `runtimeDirectory` names the folder of a Fixed Version runtime the
  application ships, passed to `CreateCoreWebView2EnvironmentWithOptions` as
  `browserExecutableFolder`; null takes the installed Evergreen runtime. A folder that holds no
  runtime fails creation later, through `onFailed`, never inside `create`. `availability` still
  reports the installed runtime: a named folder is checked when a view is created. The other
  systems ignore it: their webview is the system's.
- **Loader:** `WebView2LoaderStatic.lib`, linked by the application's MSVC link (§11, decision
  1): no `WebView2Loader.dll` ships beside the application. `fetch-webview2-sdk.sh` fetches the
  pinned SDK (headers and the static loader, checked by SHA-256) for CI and for the packager.
  The application links `dxc_win32_webview.lib`, `WebView2LoaderStatic.lib`, `user32`, `gdi32`,
  `ole32`, `oleaut32`, `shlwapi` and `advapi32`.
- **Creation:** a child window of its own (the host, class `DxcWebViewHost`) in the parent
  `HWND`, then `CreateCoreWebView2EnvironmentWithOptions` → `CreateCoreWebView2Controller` into
  the host. It is asynchronous: the host's `HWND` is the handle `onReady` brings, and the
  controller follows the host's size. A failure, a missing runtime among them, is reported
  later, never from inside `create`.
- **Hosting:** the host `HWND` goes into the slot (the slot already makes the view `HWND` a child
  of its container). This works on the DirectComposition route, the window's only one: a child window
  has its own redirection. If the §9 placement probe shows the holes failing on the DComp route,
  the backend moves to visual hosting (`ICoreWebView2CompositionController` into the window's
  DComp tree) in place of the child window, not beside it.
- **Resources:** custom schemes through `CustomSchemeRegistration` (environment options 4,
  secure, with an authority) and `WebResourceRequested`, answered through `GetDeferral`. An
  answer from another thread is copied and posted to the host window, under a lock that also
  says whether the view still lives, so an answer after `destroy` is dropped. WebView2 says
  nothing when a page stops waiting, so the requests still waiting are cancelled when the main
  frame navigates on and when the view is destroyed.
- **HTML with a base URL:** WebView2 loads a string only as `about:blank`, so `loadHtml` with a
  base URL navigates to that URL and answers its document request with the HTML.
- **Bridge:** the §6.6 script through `AddScriptToExecuteOnDocumentCreated`, posting through
  `window.chrome.webview.postMessage` to `WebMessageReceived` (top-level document only); host →
  page through the script's `__receive`. The title is WebView2's own `DocumentTitleChanged`.
- **Scripts:** `ExecuteScriptWithResult` (`ICoreWebView2_21`), which reports a thrown error,
  where the runtime has it; `ExecuteScript` before it.
- **Focus and keys:** `MoveFocus` (`Programmatic`, `Next` to the first element, `Previous` to
  the last); Tab out through the §6.6 script; `AcceleratorKeyPressed` with the widget that
  routes shortcuts.
- **Process crash:** `ProcessFailed`, for the kinds that take the page with them: the browser
  process exited, the page's render process exited, or it stopped answering. The view is then
  Gone (§4.1). The other kinds (an iframe's render process, the GPU, utility and sandbox helper
  processes) leave the page showing, since WebView2 restarts those itself, and are not
  reported.
- **Profile:** the user data folder is `profileDirectory`, or `%TEMP%\dxc-webview-<pid>-<schemes>`,
  one per set of custom schemes. WebView2 shares a folder only between environments with the same
  options, and the schemes are options, so views with other schemes get another folder; views with
  the same ones share it and one browser process. A `profileDirectory` given to two views with
  different schemes fails the second one's creation, reported as a failure.
  WebView2 always needs one.
- **DPI:** the controller's `RasterizationScale` follows the window's DPI. Bounds are client
  pixels, the slot's units.

### 6.3 Linux: WebKitGTK

The window modules' Linux window is an X11 window, and the slots take X window ids
(`LinuxNativeViews`).

The module `linux-webview` (`org.thisisthepy.compose.window:linux-webview`,
`LinuxWebViewHost(parentHandle)`): `cinterop/include/x11_webview.c`, compiled into the klib
through cinterop and by `cc` for the native image.

- **Library and embedding:** WebKitGTK is a GTK widget, so it is embedded through XEmbed:
  - a `GtkPlug` holding a `WebKitWebView`, whose X window id is the slot's handle;
  - this needs **GTK 3 and `libwebkit2gtk-4.1`**, because GTK 4 (`webkitgtk-6.0`) removed
    XEmbed;
  - GTK, WebKitGTK, JavaScriptCore, libsoup 3 and GLib are opened with `dlopen` at the first
    `availability` or `create`, so the binary has no hard dependency, and `availability` names
    the one that is missing.
- **Main loop:** GTK runs on the window's thread. While a view lives, the window loop waits on
  `pollDescriptors()` (GLib's own, from `g_main_context_query`) beside its X connection and
  calls `pump()` each turn, which dispatches what is ready and never waits. There is no second
  thread. `onReady` comes from the first pump after `create`.
- **Resources:** custom schemes through `webkit_web_context_register_uri_scheme` (registered
  secure and CORS-enabled), answered with `webkit_uri_scheme_request_finish_with_response`. An
  answer from another thread is posted to GTK's context with `g_idle_add`, after a live-view
  check under a lock. WebKitGTK says nothing when a page stops waiting, so the requests still
  waiting are cancelled when the main frame starts loading and when the view is destroyed, as
  on Windows.
- **Bridge:** the §6.6 script as a top-frame `WebKitUserScript`, posting through
  `window.webkit.messageHandlers.darkpyonix`. The title is WebKitGTK's own `notify::title`.
- **Scripts:** `webkit_web_view_evaluate_javascript`, the value as `jsc_value_to_json`.
- **Focus:** the embedder's half of XEmbed (`EMBEDDED_NOTIFY`, `WINDOW_ACTIVATE`, `FOCUS_IN`
  with `FIRST`/`LAST`), sent by `focus()` through GDK's display, since the slot does not speak
  it; Tab out through the §6.6 script.
- **Wayland:** the fork's Linux window is X11 (XWayland on a Wayland desktop). A Wayland window
  module brings its own webview path, WebKitGTK as a subsurface, in the PR that adds it (§11,
  decision 2).

### 6.4 Android: android.webkit.WebView

The module `android-webview` (`org.thisisthepy.compose.window:android-webview`,
`AndroidWebViewHost(context)`).

- **Where:** the fork's window modules have no Android window. Android's view tree already hosts
  views (compose-rust places them with `AndroidView`). A view's handle is a number;
  `AndroidWebViewHost.viewOf(handle)` gives the `WebView` to place.
- **No C:** the backend implements `NativeWebViewBackend` in Kotlin over the `WebView`, so
  common's `NativeWebViewHost` (bridge script, origins, custom-scheme requests) is the same as on
  every other system.
- **androidx.webkit:** `addDocumentStartJavaScript` for the §6.6 script and the caller's scripts,
  `addWebMessageListener` for the bridge (it says which origin and whether the main frame sent a
  message, which `addJavascriptInterface` cannot; registered for every origin, as it also carries
  Tab out and the title, and common applies the allowed origins, §8.1), and `ProfileStore` for a
  named profile. A
  WebView without the first two is reported as unavailable, with the WebView's version.
- **Resources:** custom schemes through `shouldInterceptRequest`, which runs on a WebView worker
  thread that waits for the answer; requests still waiting are cancelled when the main frame
  navigates on (by the page or the application) and on destroy.
- **Custom schemes are https hosts:** Android's WebView gives a page on `app://probe/` the bare
  origin `app://` and refuses `fetch()` to the scheme. So, as Tauri does, a custom scheme is
  served from an https host under `.localhost`, which the WebView never asks the network for:
  `app://probe/x` is loaded as `https://probe.app.localhost/x`, and every URL the backend reports
  (requests, loads, navigation, messages, the source) is turned back. Handlers and common's layer
  see `app://` as on every system; the page sees the https form. A page reaches its own scheme
  with relative URLs, which work the same on every system.
- **Scripts:** `evaluateJavascript` answers a thrown error as `null`, so each script runs inside
  a `try` whose `catch` returns a marked value, read back as the failure.
- **Profile:** a named profile where the WebView has `MULTI_PROFILE`; otherwise, and with no
  name, the application's one store (Android keeps no per-view store).
- **Focus and IME:** Android's own: the WebView is an ordinary focusable view.
- **New windows:** `setSupportMultipleWindows` and `javaScriptCanOpenWindowsAutomatically`, so
  `window.open()` and `target=_blank` reach `onCreateWindow` with or without a gesture. There
  `hitTestResult` is empty for a script's window, so the host hands the page a throwaway
  `WebView` whose first URL (`shouldOverrideUrlLoading`, else `onPageStarted`) is reported once
  as `onNewWindowRequested`; the throwaway is then stopped and destroyed, and no window shows.
  A bare `window.open()` loads no URL: its throwaway is destroyed after 1 s with no URL (not at
  its first `onPageFinished`, which a blank page can reach before the real URL is asked for),
  and nothing is reported. Any still held go with the view.

### 6.5 iOS: WKWebView

`WKWebView`, the same code as macOS (§11, decision 4): `apple-webview` is one module for
`macosArm64`, `iosArm64` and `iosSimulatorArm64`, `AppleWebViewHost` on both, over the one
`apple_webview.m`. What differs is under `TARGET_OS_OSX` and `@available`: how the view takes the
keyboard (its window's first responder, the first responder), and the first system versions of
`isInspectable` (macOS 13.3, iOS 16.4) and of a data store per profile (macOS 14, iOS 17).
WebKit is loaded by the first host on iOS too (§6.1, **Loading**). The handle is the `WKWebView`, a `UIView`,
placed by compose-rust's iOS native view.

Probe: `apple-webview/test@ios/AppleWebViewIosTest.kt` on the simulator's WebKit (the handle is
a `UIView`; a page loads; JSON values; messages both ways; a custom scheme answered from another
thread), in `extended-window-macos.yml`.

### 6.6 The bridge shim

Each backend injects one document-start script that defines the same page-side API on all four:

```js
window.darkpyonix.postMessage(value)                      // page → host: onMessage(JSON of value)
window.darkpyonix.addEventListener('message', e => e.data) // host → page: postMessage(json), parsed
```

So a page (Ember's VS Code Web glue, a JCEF page through the thin client's proxy) has one API,
not four. The script is `WebViewBridge.documentStartScript` in `common`; each backend gives it
the one function that hands a string to the host. It also reports Tab past the page's ends
(§5) and focuses the page's first or last element for `focus(Next/Previous)`.

Messages go both ways only for a page of an allowed origin (§8.1): by default the application's
own, a custom scheme (the folder's among them) or the origin of a URL the application loaded
(`url`, `baseUrl`, `loadUrl`, `loadHtml`'s base); with `allowedOrigins`, exactly those. HTML
loaded with no base URL is `about:blank` and has no bridge. Tab past the ends and the title are
taken from any page's main frame, so focus can leave a page that is not the application's.

## 7. Lifecycle and cost

- **Created lazily:** nothing is loaded until the first `create`. A session that never shows web
  content pays nothing (thin client spec §8.3). This applies to WebView2's runtime, GTK and
  WebKit alike.
- **One webview per widget.** Several can share a profile (`profileDirectory`).
- **Hidden** (`setVisible(false)`, for example a tab that is not selected): the view keeps its
  page and state. **Detached and destroyed** when the widget leaves the composition.
- **Process crash:** `onProcessGone`, and the view is Gone (§4.1). The widget shows its
  fallback, destroys the view and can create another.

## 8. Security

- **Navigation:** every main-frame navigation goes through `onNavigationStarting`. The widget's
  default allows only the configured origin and the custom schemes. New windows are denied by
  default (the caller may open them in the system browser).
- **Local files:** no `file://` access. A local folder is served only when the caller names one,
  at a custom origin (§8.2).
- **Bridge:** messages go both ways only for an allowed origin (§8.1). Messages from other frames
  or origins are dropped.
- **DevTools:** off unless `devTools`, which release builds do not set.

### 8.1 Allowed origins (#357)

`WebViewConfig.allowedOrigins` names the origins whose pages talk to the host:

- **An origin** is `scheme://host[:port]`, lower case, with no path, no trailing slash and no
  default port (`https://ide.example`, `http://localhost:8080`, `app://probe`): what
  `WebViewOrigins.originOf` gives for any URL of it. A custom scheme's origin is its scheme and
  its host, as on WebKit and WebView2 (`app://probe/x` is of `app://probe`); on Android, where the
  page sees the https form (§6.4), the backend turns the origin back before common sees it. A URL
  with no host (`about:blank`, `data:`, `file:`) has no origin and is never allowed. An entry that
  is not in this form fails `WebViewConfig`'s construction, so a typo is not a silent deny. There
  are no wildcards.
- **Null, the default:** the application's own origins: every custom scheme of `schemes` (and the
  folder's, §8.2), and the origin of every URL the application loaded (`url`, `baseUrl`,
  `loadUrl`, `loadHtml`'s base). A page the user navigated to from there is not one of them.
- **A set:** exactly those origins, and nothing else, not even the custom schemes or the URLs the
  application loads: a caller that names the list names all of it. An empty set lets no page talk
  to the host.
- **What it governs:** a message from a page of any other origin, or from a frame that is not the
  main frame, is dropped and never reaches `onMessage`; `postMessage` sends nothing to such a
  page. Tab past the page's ends and its title are not messages and still come from any page's
  main frame (§6.6), so focus can always leave the view.
- **Where:** one rule, in common (`WebViewOrigins`), for every system, over the page URL each
  backend reports with a bridge message (`DXC_WEBVIEW_BRIDGE`'s `url`, Android's source origin).
  No system's webview can drop a message by origin before its script posts it, but Android's
  `addWebMessageListener`, whose listener also carries Tab out and the title from every page; so
  Android registers it for every origin (`*`) and the rule is common's there too. The C contract
  does not change.

### 8.2 A local folder (#359)

`WebViewConfig.folder` serves a folder of local files, `WebViewFolder(path, origin)`:

- **Where it is served:** at `origin`, `scheme://host` of a custom scheme (`site://app`), never
  as `file://` URLs. A `file://` page has an opaque origin, which neither the bridge nor
  `allowedOrigins` can name, and every system treats it differently; a custom scheme is answered
  the same way on all four (on Android at its https host, §6.4). The folder's scheme is registered
  as a custom scheme, so it may not also be a key of `schemes`; `origin` takes `originOf`'s form,
  with no path.
- **What is served:** a GET of `origin` + `/a/b.html` answers the file `a/b.html` under `path`,
  with a `Content-Type` from its extension (`application/octet-stream` for one not known) and its
  bytes. A path that ends in `/` (the origin itself among them) serves that folder's `index.html`.
- **The access rule:** only files under the folder. The URL's path is split at `/` and each part
  percent-decoded; a part that is empty, `.` or `..`, or that holds `/`, `\`, `:` or a control
  character after decoding, answers 404, so nothing above the folder, no alternate data stream
  and no device name is reached. A path naming anything that is not a regular file (a folder, a
  device, a pipe) or nothing answers 404: there is **no directory listing**. A query or fragment
  is ignored. A method other than GET answers 405. A request for another host of the folder's
  scheme answers 404. Symbolic links under the folder are followed: the folder is the
  application's, as are the links in it.
- **Allowed origins:** the folder serves its files whatever `allowedOrigins` says; whether its
  pages talk to the host is §8.1's: by default they do (it is a custom scheme of the
  application's), and with an explicit set only if `origin` is in it.
- **Where:** the rule (which file, or 404) is common's `WebViewFolder.fileFor`, once for every
  system. A backend only reads the file it is given, through the contract's
  `dxc_webview_respond_file(view, id, status, headers, path)`: the file's bytes with `status` and
  `headers`, or 404 with no body when `path` is not a regular file it can read; from any thread,
  as `dxc_webview_respond`. The file is read whole by the calling thread. Android reads it in
  Kotlin (`respondFile`).

## 9. Verification

Each backend gets a probe on its CI runner (`macos-15`, `windows-2025`/`2022`, `ubuntu-24.04`
with `libwebkit2gtk-4.1` installed), checking:

- **Load:** a `data:` page loads, and `onLoadFinished` fires.
- **JavaScript:** `evaluateJavaScript("1+1")` returns `2`.
- **Messages:** a round trip each way through the shim.
- **Custom scheme:** an `app://` request is answered by the handler.
- **Allowed origins:** a message from a page whose origin is not allowed is not delivered (§8.1).
- **Folder:** a file under the folder is served by path; a folder and a missing file are 404 (§8.2).
- **Placement:**
  - a screenshot with the view placed at a frame, clipped by a scroll container, with a menu
    hole cut out;
  - the same frame after a DPI change (Windows).
- **Focus:** focus in by click and by Tab from both directions (`focus(Next)` to the first
  element, `focus(Previous)` to the last), and out by Tab (`onFocusLeaving`).
- **Readiness:** Creating until `onReady`, then Ready; Gone after `destroy`. Common's
  `NativeWebViewHostTest` plays every transition (failure and the process ending too) and every
  call in every state, and a focus asked for while Creating.
- **Shortcuts:** a shortcut (Ctrl/Cmd+W) reaches the application while the page has focus.
- **Unavailable:** runtime missing → `availability` says so and `create` fails cleanly (Windows:
  a `runtimeDirectory` that holds no runtime fails creation later, not inside `create`, since a
  CI runner always has the Evergreen runtime installed; Linux without the library).

macOS: `apple-webview/test@macos/AppleWebViewMacosTest.kt` (load, JavaScript values as JSON,
messages both ways, the bridge off for a foreign page and for a page outside `allowedOrigins`, a
local folder served with its 404s, a custom scheme answered from another thread, a cancelled
request, a denied navigation, the state from Creating to Ready to Gone, focus in from both
directions, a focus asked for while Creating, Tab out, destroy) and the placement
probe `a_web_view_is_placed_and_cut_by_a_hole_like_any_view` in `native/macos`'s
`NativeViewSlotTest`. Shortcuts reach the window first through `performKeyEquivalent`, which the
window already handles; their probe comes with the widget that routes them.

Windows: `windows-webview/c/test/win32_webview_probe.c` against the runtime on `windows-2022`
and `windows-2025` (the runtime found; a missing runtime failing later, not inside `create`; a
page from a base URL with its title and message; JSON values and a thrown error; the user agent
suffix; the view placed where its host window is, by screen pixels; a custom scheme answered
from another thread, once; a file answered by path and a folder answered 404; a cancelled request;
a denied navigation; `MoveFocus` putting the page's first element in focus for 1 and its last for
2; destroy), and
`WindowsWebViewHostTest` for the Kotlin layer (`.github/workflows/extended-window-windows-webview.yml`).

Linux: `linux-webview/test/c/x11_webview_probe.c` against Ubuntu 24.04's WebKitGTK under Xvfb
(the library found; a page from a base URL with its title and message; JSON values, undefined
and a thrown error; the user agent suffix; the plug, reparented as a slot does it, showing the
page where it is put, by pixels; a custom scheme answered from another thread, once; a file
answered by path and a folder answered 404; a cancelled request; a denied navigation; the XEmbed
focus giving the page the keyboard, and the element a script then picks being in focus; destroy),
`LinuxWebViewHostTest`, and common's
`NativeWebViewHostTest` for the layer both systems share
(`.github/workflows/extended-window-linux-webview.yml`).

Android: `android-webview-probe`, an app that runs the same checks on an emulator's WebView
(API 34), a page outside `allowedOrigins` whose message is not delivered and a local folder
served with its 404s among them, and writes them to logcat, which `.github/workflows/extended-window-android-webview.yml`
reads (`run-probe.sh`), and `AndroidScriptsTest` for the script wrapping.

Native image: `graalvm/graalvm-webview` (`GraalWebViewHost`) calls the same C by name. Its
workflow compares the struct offsets it uses with `dxc_webview.h`'s static assertions (which
every backend's compiler checks), checks that every function it calls is in the contract, and
tests its event reading; each backend's workflow checks that its object defines every function
of the contract, which an image links. The image itself is built by the renderer.

## 10. Consumers

- **compose-rust:** a `WebView` widget on its `NativeView` node (FR-81). Its SPEC rows are written
  by the compose-rust teammate (docs only).
- **dioxus-compose:** a `<webview>` element. Its SPEC rows are written by the dioxus-compose
  teammate (docs only).
- **Ember:** `ember/ide-webview` (tao + wry, its own process and window) becomes a widget in the
  Ember window (INTENT D58). The VS Code Web session's glue moves to the §6.6 shim.

## 11. Decisions

Decided by the leader on 2026-11-29 (technical calls, after the owner's review did not take place):

1. **Windows loader:** the static loader, `WebView2LoaderStatic.lib`, through the MSVC link the fork
   already has. No extra DLL ships beside the application.
2. **Linux:** GTK 3 + `libwebkit2gtk-4.1` through XEmbed, for the current X11 window module, as one
   complete PR with its probe. A Wayland window module, when one is written, brings its own
   webview path in the same PR that adds it.
3. **Windows visual hosting:** decided by the §9 placement probe on the DComp route (§6.2).
4. **iOS:** in this round. The WKWebView code is shared with macOS (§6.5).
5. **Module names and coordinates:** the API in `common`; one backend module per OS beside its
   window: `apple-webview` (macOS and iOS), `windows-webview`, `linux-webview` (§3).
