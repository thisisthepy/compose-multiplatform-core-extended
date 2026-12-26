#ifndef DXC_WEBVIEW_H
#define DXC_WEBVIEW_H

// The OS webview host's C contract (extended/window/docs/webview-host.md), one for every
// system: WebView2 (windows-webview/c/win32_webview.cpp), WKWebView
// (apple-webview/cinterop/include/apple_webview.m) and WebKitGTK
// (linux-webview/cinterop/include/x11_webview.c). Each module keeps a copy of this file in its
// cinterop/include; the copies are byte for byte the same, which the workflows check.
//
// Two consumers read it. The Kotlin/Native klibs run cinterop over it, and common's
// NativeWebViewHost turns what it reports into WebViewListener calls. The native image calls
// the same functions by name (graalvm/graalvm-webview), so one image links every system's.
//
// A webview is a view of its own, handed to the window's native view slots: an HWND (a child
// window made in `parent`), an NSView or UIView (the WKWebView), or an X window (a GtkPlug).
//
// Threads: every call except dxc_webview_respond and dxc_webview_fail is made on the thread
// that pumps the window, and every callback comes on it. dxc_webview_respond and
// dxc_webview_fail may be called from any thread: they copy the answer and carry it over.
// Nothing reports from inside dxc_webview_create.

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct dxc_webview dxc_webview;

enum {
    // The view is ready: `handle` is the view to attach. Everything else waits for this.
    DXC_WEBVIEW_READY = 1,
    // Creation failed: `text` is why. The view is unusable; destroy it.
    DXC_WEBVIEW_FAILED = 2,
    // A page asked for a new window; `url` is its target. Nothing opens.
    DXC_WEBVIEW_NEW_WINDOW = 3,
    // A navigation ended: `url`, `success` 1 or 0.
    DXC_WEBVIEW_LOAD_FINISHED = 4,
    DXC_WEBVIEW_TITLE_CHANGED = 5,
    // The page's bridge script posted `text` (WebViewBridge's tagged string), from the main
    // frame of a page at `url`.
    DXC_WEBVIEW_BRIDGE = 6,
    // Tab left the view: `success` 1 for next, 0 for previous.
    DXC_WEBVIEW_FOCUS_LEAVING = 7,
    // The process that ran the page ended or stopped answering, taking the page with it: `text`
    // says how. The view never comes back; the caller destroys it (webview-host.md §4.1). A
    // process the system restarts by itself with the page still showing (an iframe's, the
    // GPU's) is not reported.
    DXC_WEBVIEW_PROCESS_GONE = 8,
    // A custom-scheme request, answered with dxc_webview_respond or dxc_webview_fail under
    // `id`: `url`, `method`, `headers` ("Name: value" lines joined by "\n"), `body` of
    // `body_length` bytes (NULL for none).
    DXC_WEBVIEW_RESOURCE = 9,
    // The request `id` will not be answered any more: the main frame loads something else, or
    // the view is going. A later answer under `id` is dropped.
    DXC_WEBVIEW_RESOURCE_CANCELLED = 10,
    // The result of dxc_webview_evaluate `id`: `success` 1 with the JSON in `text`, or 0 with
    // the error in `text`.
    DXC_WEBVIEW_SCRIPT_RESULT = 11,
    // The answer to request `id` reached the page; nothing more comes for it.
    DXC_WEBVIEW_RESOURCE_DONE = 12,
};

typedef struct dxc_webview_event {
    int32_t kind;
    int32_t success;
    int64_t id;
    int64_t handle;
    // The view's tag, from its callbacks: which view this is, to a caller whose `user` is not.
    int64_t tag;
    const char *url;
    const char *text;
    const char *method;
    const char *headers;
    const uint8_t *body;
    int64_t body_length;
} dxc_webview_event;

// What the caller is asked and told. `user` and `tag` come back in every call: the Kotlin/Native
// klibs pass the view's sink as `user`, the native image its isolate thread as `user` and the
// view as `tag`. The strings of an event live until the call returns.
typedef struct dxc_webview_callbacks {
    void *user;
    int64_t tag;
    void (*event)(void *user, const dxc_webview_event *event);
    // Asked before every navigation; 1 lets it go on, 0 cancels it.
    int32_t (*navigation_starting)(void *user, int64_t tag, const char *url, int32_t main_frame,
                                   int32_t user_initiated);
} dxc_webview_callbacks;

typedef struct dxc_webview_config {
    // Cookies, storage and cache: a folder on Windows and Linux, a store named after it on
    // macOS 14 and iOS 17. NULL: nothing is kept after the view (Windows: a folder of the
    // process under %TEMP%, which WebView2 always needs).
    const char *profile_directory;
    // Custom schemes answered through DXC_WEBVIEW_RESOURCE, by name without the colon.
    const char *const *schemes;
    int32_t scheme_count;
    // Scripts run at document start in the main frame, in order (the bridge script first).
    const char *const *scripts;
    int32_t script_count;
    int32_t dev_tools;
    // Appended to the default user agent after a space; NULL for none.
    const char *user_agent_suffix;
    // Windows: the folder of a Fixed Version WebView2 runtime (browserExecutableFolder); NULL for
    // the installed Evergreen one. A folder without a runtime fails creation later, through
    // DXC_WEBVIEW_FAILED, never inside dxc_webview_create. Ignored on Linux, macOS and iOS, where
    // the webview is the system's.
    const char *runtime_directory;
} dxc_webview_config;

// The layouts the native image reads and writes by offset (graalvm-webview's WebViewLayout),
// checked by every compiler that builds a backend: 64-bit pointers on every system.
#ifdef __cplusplus
#define DXC_WEBVIEW_LAYOUT(test, what) static_assert(test, what)
#else
#define DXC_WEBVIEW_LAYOUT(test, what) _Static_assert(test, what)
#endif
DXC_WEBVIEW_LAYOUT(sizeof(void *) == 8, "64-bit pointers");
DXC_WEBVIEW_LAYOUT(offsetof(dxc_webview_event, id) == 8 && offsetof(dxc_webview_event, handle) == 16 &&
                       offsetof(dxc_webview_event, tag) == 24 && offsetof(dxc_webview_event, url) == 32 &&
                       offsetof(dxc_webview_event, text) == 40 && offsetof(dxc_webview_event, method) == 48 &&
                       offsetof(dxc_webview_event, headers) == 56 && offsetof(dxc_webview_event, body) == 64 &&
                       offsetof(dxc_webview_event, body_length) == 72 && sizeof(dxc_webview_event) == 80,
                   "dxc_webview_event as WebViewLayout reads it");
DXC_WEBVIEW_LAYOUT(offsetof(dxc_webview_callbacks, tag) == 8 && offsetof(dxc_webview_callbacks, event) == 16 &&
                       offsetof(dxc_webview_callbacks, navigation_starting) == 24 &&
                       sizeof(dxc_webview_callbacks) == 32,
                   "dxc_webview_callbacks as WebViewLayout writes it");
DXC_WEBVIEW_LAYOUT(offsetof(dxc_webview_config, schemes) == 8 && offsetof(dxc_webview_config, scheme_count) == 16 &&
                       offsetof(dxc_webview_config, scripts) == 24 && offsetof(dxc_webview_config, script_count) == 32 &&
                       offsetof(dxc_webview_config, dev_tools) == 36 &&
                       offsetof(dxc_webview_config, user_agent_suffix) == 40 &&
                       offsetof(dxc_webview_config, runtime_directory) == 48 && sizeof(dxc_webview_config) == 56,
                   "dxc_webview_config as WebViewLayout writes it");

// Whether this system has a usable webview: 1 with its version in `text`, or 0 with why not.
// `text` takes at most `capacity` bytes, ending in a zero.
int32_t dxc_webview_available(char *text, int32_t capacity);

// Starts making a webview. `parent` is the window it goes in (HWND, NSView, X window; unused on
// iOS). The config and its strings are copied. The view reports DXC_WEBVIEW_READY or
// DXC_WEBVIEW_FAILED later, never from inside this call. NULL where the system has no webview
// or `parent` is not a window.
dxc_webview *dxc_webview_create(int64_t parent, const dxc_webview_config *config,
                                const dxc_webview_callbacks *callbacks);

void dxc_webview_navigate(dxc_webview *view, const char *url);
void dxc_webview_load_html(dxc_webview *view, const char *html, const char *base_url);
void dxc_webview_reload(dxc_webview *view);
void dxc_webview_stop(dxc_webview *view);
void dxc_webview_go_back(dxc_webview *view);
void dxc_webview_go_forward(dxc_webview *view);
// The URL of the main frame's document, copied into `text`; 0 when there is none yet.
int32_t dxc_webview_source(dxc_webview *view, char *text, int32_t capacity);
// Runs `script` in the main frame; the answer is DXC_WEBVIEW_SCRIPT_RESULT `id`. An `id` of 0
// asks for no answer.
void dxc_webview_evaluate(dxc_webview *view, const char *script, int64_t id);
void dxc_webview_set_zoom(dxc_webview *view, double factor);
// Keyboard focus into the view: 0 programmatic, 1 toward its first element, 2 its last. The
// view takes the system's keyboard focus; the element is the system's where it chooses one
// from the direction (WebView2, WebKitGTK), and the bridge script's after this on every system.
void dxc_webview_focus(dxc_webview *view, int32_t direction);

// Answers the custom-scheme request `id`. From any thread; once; dropped after
// DXC_WEBVIEW_RESOURCE_CANCELLED or once the view is destroyed. `headers` as in the event.
void dxc_webview_respond(dxc_webview *view, int64_t id, int32_t status, const char *headers,
                         const uint8_t *body, int64_t body_length);
void dxc_webview_fail(dxc_webview *view, int64_t id);
// Answers the custom-scheme request `id` with the file at `path` (UTF-8), as dxc_webview_respond
// would with its bytes: `status` and `headers` with the whole file, read by the calling thread.
// A `path` that is not a regular file this process can read (nothing, a folder, a device, a pipe)
// is answered 404 with no headers and no body. Which file is the caller's to decide (common's
// WebViewFolder, docs/webview-host.md §8.2); this only reads it. From any thread; once.
void dxc_webview_respond_file(dxc_webview *view, int64_t id, int32_t status, const char *headers,
                              const char *path);

// Takes the view down: every request still waiting is cancelled (and reported), then the view
// goes. The caller detached it from the native view slots first. No callback comes after this
// returns.
void dxc_webview_destroy(dxc_webview *view);

// Runs what the webview's own loop has ready and returns; never waits. Linux: GTK's, which the
// window loop runs on its thread while a view lives. Windows, macOS and iOS: nothing, as the
// system's loop that pumps the window runs the webview too.
void dxc_webview_pump(void);

// The file descriptors the webview's loop waits on, for the window loop to wait on beside its
// own, and in `*timeout` the longest it may wait in milliseconds (-1: no limit). Answers how
// many it wrote, at most `capacity`. Linux: GLib's; elsewhere none.
int32_t dxc_webview_poll_fds(int32_t *fds, int32_t capacity, int32_t *timeout);

#ifdef __cplusplus
}
#endif

#endif
