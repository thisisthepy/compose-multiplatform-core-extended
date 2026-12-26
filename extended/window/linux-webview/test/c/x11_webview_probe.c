// The §9 probes of extended/window/docs/webview-host.md for the WebKitGTK backend, against the
// real library under an X server: the library is found; a page loads from a base URL and posts
// to the host; scripts return their value as JSON and a thrown error as a failure; the user
// agent suffix; a custom scheme is answered from another thread, a file by its path and a
// folder or nothing as 404, and a request the page gave up on is cancelled; a denied navigation
// does not happen; the plug, reparented into a window as a native view slot does it, shows the
// page where it is put; focus gives the page the keyboard, and the element a script then picks, as
// the host's bridge script does, is the one in focus; destroy.
//
// Built with cc against ../../cinterop/include/x11_webview.c and -lX11 -ldl -lpthread. Prints
// "webview probe: ..." lines and exits 1 if any check failed.

#define _GNU_SOURCE
#include <X11/Xlib.h>
#include <X11/Xutil.h>
#include <poll.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "dxc_webview.h"

static int failures = 0;

#define CHECK(cond, ...)                                 \
    do {                                                 \
        if (!(cond)) {                                   \
            printf("webview probe: FAIL: " __VA_ARGS__); \
            printf("\n");                                \
            failures++;                                  \
        }                                                \
    } while (0)

static char heard[64][512];
static int heard_count;
static int64_t host;
static int ready, failed;
static char last_bridge[512], last_title[256], last_script[512];
static int last_script_ok = -1;
static int64_t last_script_id;
static int64_t resource_id, cancelled_id;
static char resource_url[512];
static int loads_ok, loads_failed;
static char deny_suffix[64];
static dxc_webview *current;

static void note(const char *line) {
    if (heard_count < 64) snprintf(heard[heard_count++], 512, "%s", line);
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
        case DXC_WEBVIEW_FAILED: failed = 1; note("failed"); break;
        case DXC_WEBVIEW_LOAD_FINISHED:
            if (e->success) loads_ok++; else loads_failed++;
            snprintf(line, sizeof line, "loaded %s %d", e->url ? e->url : "", e->success);
            note(line);
            break;
        case DXC_WEBVIEW_TITLE_CHANGED: snprintf(last_title, sizeof last_title, "%s", e->text ? e->text : ""); break;
        case DXC_WEBVIEW_BRIDGE:
            snprintf(last_bridge, sizeof last_bridge, "%s from %s", e->text ? e->text : "", e->url ? e->url : "");
            break;
        case DXC_WEBVIEW_SCRIPT_RESULT:
            last_script_id = e->id;
            last_script_ok = e->success;
            snprintf(last_script, sizeof last_script, "%s", e->text ? e->text : "");
            break;
        case DXC_WEBVIEW_RESOURCE:
            resource_id = e->id;
            snprintf(resource_url, sizeof resource_url, "%s", e->url ? e->url : "");
            snprintf(line, sizeof line, "resource %s %s", e->method ? e->method : "", e->url ? e->url : "");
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

static double now_seconds(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (double)t.tv_sec + t.tv_nsec / 1e9;
}

// Turns the loop as a window would: waits on GTK's descriptors, then pumps.
static int pump_until(int (*done)(void), double seconds) {
    double end = now_seconds() + seconds;
    while (!done()) {
        if (now_seconds() > end) return 0;
        int32_t fds[32];
        int32_t timeout = -1;
        int32_t count = dxc_webview_poll_fds(fds, 32, &timeout);
        struct pollfd polled[32];
        for (int i = 0; i < count; i++) {
            polled[i].fd = fds[i];
            polled[i].events = POLLIN;
            polled[i].revents = 0;
        }
        poll(polled, (nfds_t)count, timeout < 0 || timeout > 20 ? 20 : timeout);
        dxc_webview_pump();
    }
    return 1;
}

static int is_ready(void) { return ready || failed; }
static int target_loads;
static int loaded(void) { return loads_ok + loads_failed >= target_loads; }
static int64_t want_script;
static int script_done(void) { return last_script_id == want_script; }
static int has_resource(void) { return resource_id != 0; }
static int has_bridge(void) { return last_bridge[0] != 0; }
static int has_title(void) { return last_title[0] != 0; }
static int64_t want_cancel;
static int is_cancelled(void) { return cancelled_id == want_cancel; }
static int never(void) { return 0; }

static const char *eval(const char *script, int *ok) {
    static int64_t next = 100;
    want_script = ++next;
    dxc_webview_evaluate(current, script, want_script);
    if (!pump_until(script_done, 20)) {
        *ok = -1;
        return "(no answer)";
    }
    *ok = last_script_ok;
    return last_script;
}

// Evaluates `script` until its value is not null, for a value a promise sets later.
static const char *eval_settled(const char *script, int *ok) {
    double end = now_seconds() + 10;
    const char *value = eval(script, ok);
    while (*ok == 1 && strcmp(value, "null") == 0 && now_seconds() < end) {
        pump_until(never, 0.1);
        value = eval(script, ok);
    }
    return value;
}

static void wait_loads(int more) {
    target_loads = loads_ok + loads_failed + more;
    if (!pump_until(loaded, 30)) printf("webview probe: no load finished in 30 s\n");
}

static void *answer_later(void *arg) {
    int64_t id = *(int64_t *)arg;
    usleep(200000);
    static const char page[] = "<!doctype html><title>Served</title><p id=p>from the handler</p>";
    dxc_webview_respond(current, id, 200, "Content-Type: text/html; charset=utf-8", (const uint8_t *)page,
                        (int64_t)(sizeof page - 1));
    dxc_webview_respond(current, id, 500, "", NULL, 0);  // dropped: one answer per request
    return NULL;
}

static const char *const page =
    "<!doctype html><title>First</title><style>html,body{margin:0;height:100%;background:#ff0000}</style>"
    "<script>window.webkit.messageHandlers.darkpyonix.postMessage('mhello');</script>";

int main(void) {
    char version[256];
    int available = dxc_webview_available(version, sizeof version);
    printf("webview probe: available %d: %s\n", available, version);
    CHECK(available, "WebKitGTK is not found: %s", version);
    if (!available) return 1;

    Display *display = XOpenDisplay(NULL);
    CHECK(display != NULL, "no X display");
    if (display == NULL) return 1;
    int screen = DefaultScreen(display);
    Window parent = XCreateSimpleWindow(display, RootWindow(display, screen), 50, 50, 400, 300, 0, 0,
                                        WhitePixel(display, screen));
    XMapWindow(display, parent);
    XSync(display, False);

    const char *schemes[] = {"app"};
    dxc_webview_config config;
    memset(&config, 0, sizeof config);
    config.schemes = schemes;
    config.scheme_count = 1;
    config.user_agent_suffix = "DxcProbe/1";
    dxc_webview_callbacks callbacks = {NULL, 7, on_event, on_navigation};
    current = dxc_webview_create((int64_t)parent, &config, &callbacks);
    CHECK(current != NULL, "no view");
    CHECK(!ready, "ready inside create");
    CHECK(pump_until(is_ready, 30) && ready, "the view did not become ready");
    if (!ready) return 1;
    CHECK(host != 0, "the handle is no X window");

    // Placed as a native view slot places it: reparented into the window, moved and shown.
    XReparentWindow(display, (Window)host, parent, 20, 20);
    XResizeWindow(display, (Window)host, 200, 150);
    XMapWindow(display, (Window)host);
    XSync(display, False);

    dxc_webview_load_html(current, page, "app://probe/");
    wait_loads(1);
    CHECK(loads_ok == 1, "the html page did not load (%d failed)", loads_failed);
    char source[512] = "";
    dxc_webview_source(current, source, sizeof source);
    CHECK(strncmp(source, "app://probe/", 12) == 0, "the page is at %s, not its base URL", source);
    pump_until(has_bridge, 10);
    CHECK(strcmp(last_bridge, "mhello from app://probe/") == 0, "the page's message: '%s'", last_bridge);
    pump_until(has_title, 10);
    CHECK(strcmp(last_title, "First") == 0, "the title: '%s'", last_title);

    int ok = 0;
    const char *value = eval("1+1", &ok);
    CHECK(ok == 1 && strcmp(value, "2") == 0, "1+1 gave %d '%s'", ok, value);
    value = eval("({a: [1, 'x']})", &ok);
    CHECK(ok == 1 && strcmp(value, "{\"a\":[1,\"x\"]}") == 0, "an object gave %d '%s'", ok, value);
    value = eval("undefined", &ok);
    CHECK(ok == 1 && strcmp(value, "null") == 0, "undefined gave %d '%s'", ok, value);
    value = eval("navigator.userAgent.endsWith(' DxcProbe/1')", &ok);
    CHECK(ok == 1 && strcmp(value, "true") == 0, "the user agent suffix: %d '%s'", ok, value);
    value = eval("throw new Error('no')", &ok);
    CHECK(ok == 0, "a thrown error gave %d '%s'", ok, value);

    // The page shows where the plug was put: red inside, the window's white beside it.
    pump_until(never, 0.5);
    XImage *image = XGetImage(display, parent, 0, 0, 400, 300, AllPlanes, ZPixmap);
    if (image == NULL) {
        printf("webview probe: no image of the window to look at\n");
    } else {
        unsigned long inside = XGetPixel(image, 120, 95), beside = XGetPixel(image, 300, 95);
        printf("webview probe: inside %06lx beside %06lx\n", inside, beside);
        CHECK(((inside >> 16) & 0xff) > 180 && ((inside >> 8) & 0xff) < 80 && (inside & 0xff) < 80,
              "the page is not inside the plug");
        CHECK(((beside >> 16) & 0xff) > 180 && ((beside >> 8) & 0xff) > 180, "the window is not beside the plug");
        XDestroyImage(image);
    }

    // A custom scheme answered later from another thread.
    resource_id = 0;
    dxc_webview_navigate(current, "app://probe/index.html");
    CHECK(pump_until(has_resource, 20), "no request for app://probe/index.html");
    CHECK(strcmp(resource_url, "app://probe/index.html") == 0, "the request was for %s", resource_url);
    int64_t id = resource_id;
    pthread_t thread;
    pthread_create(&thread, NULL, answer_later, &id);
    wait_loads(1);
    pthread_join(thread, NULL);
    value = eval("document.getElementById('p').textContent", &ok);
    CHECK(ok == 1 && strcmp(value, "\"from the handler\"") == 0, "the served page says %d '%s'", ok, value);

    // A file answered by its path (a folder's, WebViewFolder); a folder, or a path with nothing
    // there, is answered 404 with no listing.
    char folder[] = "/tmp/dxc-webview-probe-XXXXXX", file[128], missing[128];
    CHECK(mkdtemp(folder) != NULL, "no temporary folder");
    snprintf(file, sizeof file, "%s/hello.txt", folder);
    snprintf(missing, sizeof missing, "%s/missing.txt", folder);
    FILE *written = fopen(file, "wb");
    CHECK(written != NULL, "cannot write %s", file);
    if (written != NULL) {
        fputs("from the folder", written);
        fclose(written);
    }
    resource_id = 0;
    eval("window.__file = null; fetch('app://probe/hello.txt').then(r => r.text())"
         ".then(t => window.__file = t, e => window.__file = 'error ' + e); 0", &ok);
    CHECK(pump_until(has_resource, 20), "no request for app://probe/hello.txt");
    dxc_webview_respond_file(current, resource_id, 200, "Content-Type: text/plain; charset=utf-8", file);
    value = eval_settled("window.__file", &ok);
    CHECK(ok == 1 && strcmp(value, "\"from the folder\"") == 0, "the file says %d '%s'", ok, value);
    const char *not_files[] = {folder, missing};
    for (int i = 0; i < 2; i++) {
        resource_id = 0;
        eval("window.__status = null; fetch('app://probe/not-a-file').then(r => r.text().then(t => window.__status = r.status + ' ' + t.length),"
             " e => window.__status = 'error ' + e); 0", &ok);
        CHECK(pump_until(has_resource, 20), "no request for app://probe/not-a-file");
        dxc_webview_respond_file(current, resource_id, 200, "Content-Type: text/plain", not_files[i]);
        value = eval_settled("window.__status", &ok);
        CHECK(ok == 1 && strcmp(value, "\"404 0\"") == 0, "%s was answered %d '%s'", not_files[i], ok, value);
    }
    unlink(file);
    rmdir(folder);

    // A request the page gave up on is cancelled, and its late answer dropped.
    resource_id = 0;
    eval("fetch('app://probe/slow'); 0", &ok);
    CHECK(pump_until(has_resource, 20), "no request for app://probe/slow");
    int64_t slow = resource_id;
    want_cancel = slow;
    dxc_webview_load_html(current, "<p>elsewhere", "app://other/");
    CHECK(pump_until(is_cancelled, 20), "the slow request was not cancelled");
    wait_loads(1);
    dxc_webview_respond(current, slow, 200, "", NULL, 0);
    pump_until(never, 0.3);

    // A denied navigation does not happen.
    snprintf(deny_suffix, sizeof deny_suffix, "/denied");
    eval("location.href = 'app://other/denied'; 0", &ok);
    pump_until(never, 1.0);
    value = eval("location.href", &ok);
    CHECK(ok == 1 && strcmp(value, "\"app://other/\"") == 0, "after a denied navigation the page is %s", value);

    // Focus by direction: the slot gives the plug the X focus, then the view gives it to the page.
    // Which element has it is the host's second step, its bridge script; here one line stands for it.
    dxc_webview_load_html(current, "<!doctype html><button id=first>1</button><button id=last>2</button>",
                          "app://focus/");
    wait_loads(1);
    const int directions[2] = {1, 2};
    const char *const wanted[2] = {"\"true first\"", "\"true last\""};
    const char *const picks[2] = {"document.getElementById('first').focus(); 0", "document.getElementById('last').focus(); 0"};
    for (int i = 0; i < 2; i++) {
        XSetInputFocus(display, (Window)host, RevertToParent, CurrentTime);
        XSync(display, False);
        dxc_webview_focus(current, directions[i]);
        eval(picks[i], &ok);
        value = "";
        for (int tries = 0; tries < 50; tries++) {
            value = eval("document.hasFocus() + ' ' + (document.activeElement ? document.activeElement.id : '')", &ok);
            if (ok == 1 && strcmp(value, wanted[i]) == 0) break;
            pump_until(never, 0.1);
        }
        CHECK(ok == 1 && strcmp(value, wanted[i]) == 0, "after focus %d the page has the focus and its element: %s, not %s", directions[i], value,
              wanted[i]);
    }

    // Destroy, and an answer after it is dropped.
    dxc_webview_destroy(current);
    dxc_webview_respond(current, 12345, 200, "", NULL, 0);
    pump_until(never, 0.3);

    XDestroyWindow(display, parent);
    XCloseDisplay(display);
    if (failures) {
        printf("webview probe: %d failed; heard:\n", failures);
        for (int i = 0; i < heard_count; i++) printf("  %s\n", heard[i]);
        return 1;
    }
    printf("webview probe: ok\n");
    return 0;
}
