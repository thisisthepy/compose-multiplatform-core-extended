// The §9 probes of extended/window/docs/webview-host.md for the WebView2 backend, against the
// real runtime in a real window: the runtime is found; a page loads from a base URL and posts
// to the host; scripts return their value as JSON and a thrown error as a failure; a custom
// scheme is answered from another thread, a fetch with any status, a file by its path and a
// folder or nothing as 404, and a request the page gave up on is cancelled; a
// denied navigation does not happen; the view is placed where its host window is; a missing
// runtime fails creation later, never inside create; focus by direction puts the page's first
// element in focus for 1 and its last for 2, by WebView2's own MoveFocus; destroy takes the
// host window down.
//
// Built by MSVC against the static library of c/win32_webview.cpp and WebView2LoaderStatic.lib.
// Prints "webview probe: ..." lines and exits 1 on the first failed check.

#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <ole2.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "dxc_webview.h"

static int failures = 0;

#define CHECK(cond, ...)                                  \
    do {                                                  \
        if (!(cond)) {                                    \
            printf("webview probe: FAIL: " __VA_ARGS__);  \
            printf("\n");                                 \
            failures++;                                   \
        }                                                 \
    } while (0)

// What the view said, kept as lines "kind text", and the last of each kind.
static char heard[64][512];
static int heard_count = 0;
static int64_t host = 0;
static int ready = 0, failed = 0;
static char last_bridge[512], last_title[256], last_script[512], last_failure[512];
static int last_script_ok = -1;
static int64_t last_script_id = 0;
static int64_t resource_id = 0, cancelled_id = 0;
static char resource_url[512];
static int loads_ok = 0, loads_failed = 0;
static char deny_suffix[64] = "";
static dxc_webview *current = NULL;

static void note(const char *line) {
    if (heard_count < 64) lstrcpynA(heard[heard_count++], line, 512);
}

static void on_event(void *user, const dxc_webview_event *e) {
    (void)user;
    char line[512];
    // Every event carries the view's tag, the one it was made with.
    if (e->tag != 7) {
        printf("webview probe: FAIL: event %d has tag %lld\n", e->kind, (long long)e->tag);
        failures++;
    }
    switch (e->kind) {
        case DXC_WEBVIEW_READY: ready = 1; host = e->handle; note("ready"); break;
        case DXC_WEBVIEW_FAILED:
            failed = 1;
            lstrcpynA(last_failure, e->text ? e->text : "", sizeof(last_failure));
            note("failed");
            break;
        case DXC_WEBVIEW_LOAD_FINISHED:
            if (e->success) loads_ok++; else loads_failed++;
            snprintf(line, sizeof(line), "loaded %s %d", e->url ? e->url : "", e->success);
            note(line);
            break;
        case DXC_WEBVIEW_TITLE_CHANGED: lstrcpynA(last_title, e->text ? e->text : "", sizeof(last_title)); break;
        case DXC_WEBVIEW_BRIDGE:
            snprintf(last_bridge, sizeof(last_bridge), "%s from %s", e->text ? e->text : "", e->url ? e->url : "");
            break;
        case DXC_WEBVIEW_SCRIPT_RESULT:
            last_script_id = e->id;
            last_script_ok = e->success;
            lstrcpynA(last_script, e->text ? e->text : "", sizeof(last_script));
            break;
        case DXC_WEBVIEW_RESOURCE:
            resource_id = e->id;
            lstrcpynA(resource_url, e->url ? e->url : "", sizeof(resource_url));
            snprintf(line, sizeof(line), "resource %s %s", e->method ? e->method : "", e->url ? e->url : "");
            note(line);
            break;
        case DXC_WEBVIEW_RESOURCE_CANCELLED: cancelled_id = e->id; note("cancelled"); break;
        default: break;
    }
}

static int32_t on_navigation(void *user, int64_t tag, const char *url, int32_t main_frame, int32_t user_initiated) {
    (void)user;
    (void)tag;
    (void)user_initiated;
    size_t n = strlen(url), d = strlen(deny_suffix);
    if (main_frame && d > 0 && n >= d && strcmp(url + n - d, deny_suffix) == 0) return 0;
    return 1;
}

// Pumps messages until `done` or `seconds` pass; 0 on time out.
static int pump_until(int (*done)(void), double seconds) {
    ULONGLONG end = GetTickCount64() + (ULONGLONG)(seconds * 1000);
    while (!done()) {
        if (GetTickCount64() > end) return 0;
        MSG m;
        while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) {
            TranslateMessage(&m);
            DispatchMessageW(&m);
        }
        Sleep(5);
    }
    return 1;
}

static int is_ready(void) { return ready || failed; }
static int target_loads = 0;
static int loaded(void) { return loads_ok + loads_failed >= target_loads; }
static int64_t want_script = 0;
static int script_done(void) { return last_script_id == want_script; }
static int has_resource(void) { return resource_id != 0; }
static int has_bridge(void) { return last_bridge[0] != 0; }
static int has_title(void) { return last_title[0] != 0; }
static int64_t want_cancel = 0;
static int is_cancelled(void) { return cancelled_id == want_cancel; }
static int never(void) { return 0; }

static const char *eval(dxc_webview *view, const char *script, int *ok) {
    static int64_t next = 100;
    want_script = ++next;
    dxc_webview_evaluate(view, script, want_script);
    if (!pump_until(script_done, 20)) {
        *ok = -1;
        return "(no answer)";
    }
    *ok = last_script_ok;
    return last_script;
}

// Evaluates `script` until its value is not null, for a value a promise sets later.
static const char *eval_settled(dxc_webview *view, const char *script, int *ok) {
    ULONGLONG end = GetTickCount64() + 10000;
    const char *value = eval(view, script, ok);
    while (*ok == 1 && strcmp(value, "null") == 0 && GetTickCount64() < end) {
        pump_until(never, 0.1);
        value = eval(view, script, ok);
    }
    return value;
}

static void wait_loads(int more) {
    target_loads = loads_ok + loads_failed + more;
    if (!pump_until(loaded, 30)) printf("webview probe: no load finished in 30 s\n");
}

static DWORD WINAPI answer_later(LPVOID arg) {
    int64_t id = *(int64_t *)arg;
    Sleep(200);
    static const char page[] = "<!doctype html><title>Served</title><p id=p>from the handler</p>";
    dxc_webview_respond(current, id, 200, "Content-Type: text/html; charset=utf-8", (const uint8_t *)page,
                        (int64_t)(sizeof(page) - 1));
    dxc_webview_respond(current, id, 500, "", NULL, 0);  // dropped: one answer per request
    return 0;
}

static LRESULT CALLBACK parent_proc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

static const char *const page =
    "<!doctype html><title>First</title><style>html,body{margin:0;height:100%;background:#ff0000}</style>"
    "<script>window.chrome.webview.postMessage('mhello');</script>";

static COLORREF screen_pixel(int x, int y) {
    HDC screen = GetDC(NULL);
    COLORREF c = GetPixel(screen, x, y);
    ReleaseDC(NULL, screen);
    return c;
}

static HWND make_parent(void) {
    WNDCLASSEXW wc = {sizeof(wc)};
    wc.lpfnWndProc = parent_proc;
    wc.hInstance = GetModuleHandleW(NULL);
    wc.hbrBackground = (HBRUSH)GetStockObject(WHITE_BRUSH);
    wc.lpszClassName = L"DxcWebViewProbe";
    RegisterClassExW(&wc);
    return CreateWindowExW(WS_EX_TOPMOST, L"DxcWebViewProbe", L"webview probe", WS_POPUP | WS_VISIBLE, 50, 50, 400,
                           300, NULL, NULL, wc.hInstance, NULL);
}

// A missing runtime: a runtime_directory that holds none (a CI runner always has the Evergreen
// runtime installed, and it wins over WEBVIEW2_BROWSER_EXECUTABLE_FOLDER). Creation fails later,
// through DXC_WEBVIEW_FAILED, never inside create.
static void missing_runtime(HWND parent, const dxc_webview_callbacks *callbacks) {
    char empty[MAX_PATH];
    DWORD n = GetTempPathA(MAX_PATH, empty);
    CHECK(n > 0 && n < MAX_PATH - 40, "no temporary folder");
    if (n == 0 || n >= MAX_PATH - 40) return;
    wsprintfA(empty + n, "dxc-no-webview2-runtime-%lu", GetCurrentProcessId());
    CreateDirectoryA(empty, NULL);
    dxc_webview_config config = {0};
    config.runtime_directory = empty;
    dxc_webview *missing = dxc_webview_create((int64_t)(intptr_t)parent, &config, callbacks);
    CHECK(missing != NULL, "create returned NULL for a missing runtime");
    CHECK(!failed && !ready, "a missing runtime was reported inside create");
    pump_until(is_ready, 30);
    CHECK(failed && !ready, "a missing runtime did not fail creation (%s)", ready ? "it became ready" : "no answer");
    printf("webview probe: missing runtime: %s\n", last_failure);
    dxc_webview_destroy(missing);
    RemoveDirectoryA(empty);
    failed = 0;
    ready = 0;
}

// The page's fetch, and its XMLHttpRequest, get the status and the body of an answer, whatever the
// status. WebView2 never settled either while the response had no reason phrase, although a document
// answered the same way loaded.
static void answers_settle(dxc_webview *view) {
    static const int statuses[] = {200, 201, 206, 299, 400, 403, 404, 416, 500};  // 299 has no phrase of its own
    static const uint8_t body[] = "body";
    char script[640], wanted[32];
    for (int i = 0; i < (int)(sizeof(statuses) / sizeof(statuses[0])); i++) {
        for (int xhr = 0; xhr < 2; xhr++) {
            int ok = 0;
            snprintf(script, sizeof script,
                     xhr ? "window.__got = null; var x = new XMLHttpRequest(); x.onload = () => window.__got = x.status + ' ' + x.responseText;"
                           " x.onerror = () => window.__got = 'error'; x.open('GET', 'app://probe/status/%d'); x.send(); 0"
                         : "window.__got = null; fetch('app://probe/status/%d').then(r => r.text().then(t => window.__got = r.status + ' ' + t))"
                           ".catch(e => window.__got = 'error ' + e); 0",
                     statuses[i]);
            resource_id = 0;
            eval(view, script, &ok);
            CHECK(pump_until(has_resource, 20), "no request for app://probe/status/%d", statuses[i]);
            dxc_webview_respond(view, resource_id, statuses[i], "Content-Type: text/plain", body, 4);
            const char *value = eval_settled(view, "window.__got", &ok);
            snprintf(wanted, sizeof wanted, "\"%d body\"", statuses[i]);
            CHECK(ok == 1 && strcmp(value, wanted) == 0, "%s answered %d got %d '%s'", xhr ? "an XMLHttpRequest" : "a fetch",
                  statuses[i], ok, value);
        }
    }
}

int main(void) {
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    OleInitialize(NULL);
    setvbuf(stdout, NULL, _IONBF, 0);

    char version[256];
    int available = dxc_webview_available(version, sizeof(version));
    printf("webview probe: available %d: %s\n", available, version);
    CHECK(available, "the WebView2 runtime is not found: %s", version);
    if (!available) return 1;

    HWND parent = make_parent();
    CHECK(parent != NULL, "no parent window");
    dxc_webview_callbacks callbacks = {NULL, 7, on_event, on_navigation};
    missing_runtime(parent, &callbacks);

    const char *schemes[] = {"app"};
    dxc_webview_config config = {0};
    config.schemes = schemes;
    config.scheme_count = 1;
    config.dev_tools = 0;
    config.user_agent_suffix = "DxcProbe/1";
    current = dxc_webview_create((int64_t)(intptr_t)parent, &config, &callbacks);
    CHECK(current != NULL, "no view");
    CHECK(!ready, "ready inside create");
    CHECK(pump_until(is_ready, 60) && ready, "the view did not become ready: %s", last_failure);
    if (!ready) return 1;
    HWND hostWindow = (HWND)(intptr_t)host;
    CHECK(IsWindow(hostWindow) && GetParent(hostWindow) == parent, "the handle is not a child window of the parent");

    // Placed where its host window is, as a native view slot places it.
    SetWindowPos(hostWindow, HWND_TOP, 20, 20, 200, 150, SWP_SHOWWINDOW);

    // A page from a base URL of a custom scheme, its title and its message.
    dxc_webview_load_html(current, page, "app://probe/");
    wait_loads(1);
    CHECK(loads_ok == 1, "the html page did not load (%d failed)", loads_failed);
    char source[512] = "";
    dxc_webview_source(current, source, sizeof(source));
    CHECK(strncmp(source, "app://probe/", 12) == 0, "the page is at %s, not its base URL", source);
    pump_until(has_bridge, 10);
    CHECK(strcmp(last_bridge, "mhello from app://probe/") == 0, "the page's message: '%s'", last_bridge);
    pump_until(has_title, 10);
    CHECK(strcmp(last_title, "First") == 0, "the title: '%s'", last_title);

    int ok = 0;
    const char *value = eval(current, "1+1", &ok);
    CHECK(ok == 1 && strcmp(value, "2") == 0, "1+1 gave %d '%s'", ok, value);
    value = eval(current, "({a: [1, 'x']})", &ok);
    CHECK(ok == 1 && strcmp(value, "{\"a\":[1,\"x\"]}") == 0, "an object gave %d '%s'", ok, value);
    value = eval(current, "navigator.userAgent.endsWith(' DxcProbe/1')", &ok);
    CHECK(ok == 1 && strcmp(value, "true") == 0, "the user agent suffix: %d '%s'", ok, value);
    value = eval(current, "throw new Error('no')", &ok);
    CHECK(ok == 0, "a thrown error gave %d '%s'", ok, value);

    // The page shows where the host window is: red inside, the parent's white beside it.
    Sleep(300);
    pump_until(has_title, 0.5);
    RECT r;
    GetWindowRect(hostWindow, &r);
    CHECK(r.right - r.left == 200 && r.bottom - r.top == 150, "the host window is %ldx%ld", r.right - r.left,
          r.bottom - r.top);
    COLORREF inside = screen_pixel((r.left + r.right) / 2, (r.top + r.bottom) / 2);
    COLORREF beside = screen_pixel(r.right + 20, (r.top + r.bottom) / 2);
    printf("webview probe: inside %06lx beside %06lx\n", (unsigned long)inside, (unsigned long)beside);
    if (beside == CLR_INVALID || (inside == 0 && beside == 0)) {
        printf("webview probe: no image of the screen to look at\n");
    } else {
        CHECK(GetRValue(inside) > 180 && GetGValue(inside) < 80 && GetBValue(inside) < 80, "the page is not inside the host");
        CHECK(GetRValue(beside) > 180 && GetGValue(beside) > 180, "the parent is not beside the host");
    }

    // A custom scheme answered later from another thread.
    resource_id = 0;
    dxc_webview_navigate(current, "app://probe/index.html");
    CHECK(pump_until(has_resource, 20), "no request for app://probe/index.html");
    CHECK(strcmp(resource_url, "app://probe/index.html") == 0, "the request was for %s", resource_url);
    int64_t id = resource_id;
    HANDLE thread = CreateThread(NULL, 0, answer_later, &id, 0, NULL);
    wait_loads(1);
    WaitForSingleObject(thread, INFINITE);
    CloseHandle(thread);
    value = eval(current, "document.getElementById('p').textContent", &ok);
    CHECK(ok == 1 && strcmp(value, "\"from the handler\"") == 0, "the served page says %d '%s'", ok, value);

    answers_settle(current);

    // A file answered by its path (a folder's, WebViewFolder); a folder, or a path with nothing
    // there, is answered 404 with no listing.
    char temp[MAX_PATH], folder[MAX_PATH], file[MAX_PATH], missing[MAX_PATH];
    GetTempPathA(MAX_PATH, temp);
    snprintf(folder, sizeof folder, "%sdxc-webview-probe-%lu", temp, GetCurrentProcessId());
    CHECK(CreateDirectoryA(folder, NULL) || GetLastError() == ERROR_ALREADY_EXISTS, "no temporary folder");
    snprintf(file, sizeof file, "%s\\hello.txt", folder);
    snprintf(missing, sizeof missing, "%s\\missing.txt", folder);
    FILE *written = fopen(file, "wb");
    CHECK(written != NULL, "cannot write %s", file);
    if (written) {
        fputs("from the folder", written);
        fclose(written);
    }
    resource_id = 0;
    eval(current, "window.__file = null; fetch('app://probe/hello.txt').then(r => r.text())"
                  ".then(t => window.__file = t, e => window.__file = 'error ' + e); 0", &ok);
    CHECK(pump_until(has_resource, 20), "no request for app://probe/hello.txt");
    dxc_webview_respond_file(current, resource_id, 200, "Content-Type: text/plain; charset=utf-8", file);
    value = eval_settled(current, "window.__file", &ok);
    CHECK(ok == 1 && strcmp(value, "\"from the folder\"") == 0, "the file says %d '%s'", ok, value);
    const char *not_files[] = {folder, missing};
    for (int i = 0; i < 2; i++) {
        resource_id = 0;
        eval(current, "window.__status = null; fetch('app://probe/not-a-file').then(r => r.text().then(t => window.__status = r.status + ' ' + t.length),"
                      " e => window.__status = 'error ' + e); 0", &ok);
        CHECK(pump_until(has_resource, 20), "no request for app://probe/not-a-file");
        dxc_webview_respond_file(current, resource_id, 200, "Content-Type: text/plain", not_files[i]);
        value = eval_settled(current, "window.__status", &ok);
        CHECK(ok == 1 && strcmp(value, "\"404 0\"") == 0, "%s was answered %d '%s'", not_files[i], ok, value);
    }
    DeleteFileA(file);
    RemoveDirectoryA(folder);

    // A request the page gave up on is cancelled, and its late answer dropped.
    resource_id = 0;
    eval(current, "fetch('app://probe/slow'); 0", &ok);
    CHECK(pump_until(has_resource, 20), "no request for app://probe/slow");
    int64_t slow = resource_id;
    want_cancel = slow;
    dxc_webview_load_html(current, "<p>elsewhere", "app://other/");
    // The document request of the new page is answered by the html; the slow one is cancelled.
    CHECK(pump_until(is_cancelled, 20), "the slow request was not cancelled");
    wait_loads(1);
    dxc_webview_respond(current, slow, 200, "", NULL, 0);

    // A denied navigation does not happen.
    lstrcpynA(deny_suffix, "/denied", sizeof(deny_suffix));
    eval(current, "location.href = 'app://other/denied'; 0", &ok);
    pump_until(has_title, 1.0);
    value = eval(current, "location.href", &ok);
    CHECK(ok == 1 && strcmp(value, "\"app://other/\"") == 0, "after a denied navigation the page is %s", value);

    // Focus by direction: the slot gives the host window the keyboard, then the view moves it to
    // the page's first element for 1 and its last for 2 (no bridge script here: WebView2's own).
    dxc_webview_load_html(current, "<!doctype html><button id=first>1</button><button id=last>2</button>",
                          "app://focus/");
    wait_loads(1);
    SetForegroundWindow(parent);
    const int directions[2] = {1, 2};
    const char *const wanted[2] = {"\"first\"", "\"last\""};
    for (int i = 0; i < 2; i++) {
        SetFocus(hostWindow);
        dxc_webview_focus(current, directions[i]);
        value = "";
        for (int tries = 0; tries < 50; tries++) {
            value = eval(current, "document.activeElement ? document.activeElement.id : ''", &ok);
            if (ok == 1 && strcmp(value, wanted[i]) == 0) break;
            pump_until(never, 0.1);
        }
        CHECK(ok == 1 && strcmp(value, wanted[i]) == 0, "focus %d put %s in focus, not %s", directions[i], value,
              wanted[i]);
    }

    // Destroy takes the host window down, and an answer after it is dropped.
    dxc_webview_destroy(current);
    CHECK(!IsWindow(hostWindow), "the host window outlived destroy");
    dxc_webview_respond(current, 12345, 200, "", NULL, 0);

    DestroyWindow(parent);
    if (failures) {
        printf("webview probe: %d failed; heard:\n", failures);
        for (int i = 0; i < heard_count; i++) printf("  %s\n", heard[i]);
        return 1;
    }
    printf("webview probe: ok\n");
    return 0;
}
