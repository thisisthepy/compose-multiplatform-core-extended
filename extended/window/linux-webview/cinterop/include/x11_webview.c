// The OS webview host on Linux: WebKitGTK 4.1 in a GtkPlug (extended/window/docs/webview-host.md
// §6.3). The surface is dxc_webview.h.
//
// One file for both paths: the Kotlin/Native klib compiles it through cinterop
// (../x11webview.def), the native image's build compiles it with cc beside x11_window.c.
//
// Nothing here is linked against GTK: every library is opened with dlopen and every function
// looked up with dlsym, so an application without web content needs none of them, and a
// missing one is a message from dxc_webview_available rather than a program that will not
// start. The few GLib and GObject types touched are opaque pointers, but for GError, whose
// three fields are GLib's stable ABI.

#define _GNU_SOURCE
#include "dxc_webview.h"

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/stat.h>
#include <unistd.h>

// ---------------------------------------------------------------------------------------------
// The libraries

typedef int gboolean;
typedef unsigned long gulong;
typedef void (*GCallback)(void);
typedef struct {
    uint32_t domain;
    int code;
    char *message;
} GError;
typedef struct {
    int fd;
    unsigned short events;
    unsigned short revents;
} GPollFD;

#define G_SIGNAL_MATCH_DATA 16
#define WEBKIT_POLICY_DECISION_TYPE_NAVIGATION_ACTION 0
#define WEBKIT_POLICY_DECISION_TYPE_NEW_WINDOW_ACTION 1
#define WEBKIT_LOAD_STARTED 0
#define WEBKIT_LOAD_FINISHED 3
#define WEBKIT_USER_CONTENT_INJECT_TOP_FRAME 1
#define WEBKIT_USER_SCRIPT_INJECT_AT_DOCUMENT_START 0
#define WEBKIT_NETWORK_ERROR_CANCELLED 302
#define SOUP_MESSAGE_HEADERS_RESPONSE 1
#define GTK_DIR_TAB_FORWARD 0
#define GTK_DIR_TAB_BACKWARD 1

static struct {
    int opened;
    int failed;
    char why[256];
    // GLib, GObject, GIO
    int (*g_main_context_iteration)(void *, gboolean);
    gboolean (*g_main_context_prepare)(void *, int *);
    int (*g_main_context_query)(void *, int, int *, GPollFD *, int);
    void *(*g_main_context_default)(void);
    gboolean (*g_main_context_acquire)(void *);
    void (*g_main_context_release)(void *);
    gboolean (*g_main_context_pending)(void *);
    unsigned (*g_idle_add)(int (*)(void *), void *);
    gulong (*g_signal_connect_data)(void *, const char *, GCallback, void *, void *, int);
    unsigned (*g_signal_handlers_disconnect_matched)(void *, int, unsigned, uint32_t, void *, void *, void *);
    void (*g_object_unref)(void *);
    void *(*g_object_ref)(void *);
    void *(*g_object_new)(unsigned long, const char *, ...);
    void (*g_free)(void *);
    void (*g_error_free)(GError *);
    GError *(*g_error_new_literal)(uint32_t, int, const char *);
    uint32_t (*g_quark_from_static_string)(const char *);
    void *(*g_memory_input_stream_new_from_data)(const void *, long, void (*)(void *));
    gboolean (*g_input_stream_read_all)(void *, void *, size_t, size_t *, void *, GError **);
    // GTK 3, GDK
    gboolean (*gtk_init_check)(int *, char ***);
    void *(*gtk_plug_new)(unsigned long);
    unsigned long (*gtk_plug_get_id)(void *);
    void (*gtk_container_add)(void *, void *);
    void (*gtk_widget_show_all)(void *);
    void (*gtk_widget_realize)(void *);
    void (*gtk_widget_destroy)(void *);
    void (*gtk_widget_grab_focus)(void *);
    gboolean (*gtk_widget_child_focus)(void *, int);
    void *(*gdk_display_get_default)(void);
    void *(*gdk_x11_display_get_xdisplay)(void *);
    // Xlib, through GDK's connection
    unsigned long (*XInternAtom)(void *, const char *, int);
    int (*XSendEvent)(void *, unsigned long, int, long, void *);
    int (*XFlush)(void *);
    // WebKitGTK 4.1
    unsigned (*webkit_get_major_version)(void);
    unsigned (*webkit_get_minor_version)(void);
    unsigned long (*webkit_web_view_get_type)(void);
    void *(*webkit_website_data_manager_new)(const char *, ...);
    void *(*webkit_website_data_manager_new_ephemeral)(void);
    void *(*webkit_web_context_new_with_website_data_manager)(void *);
    void (*webkit_web_context_register_uri_scheme)(void *, const char *, void (*)(void *, void *), void *, void *);
    void *(*webkit_web_context_get_security_manager)(void *);
    void (*webkit_security_manager_register_uri_scheme_as_secure)(void *, const char *);
    void (*webkit_security_manager_register_uri_scheme_as_cors_enabled)(void *, const char *);
    void *(*webkit_user_content_manager_new)(void);
    void (*webkit_user_content_manager_add_script)(void *, void *);
    gboolean (*webkit_user_content_manager_register_script_message_handler)(void *, const char *, const char *);
    void *(*webkit_user_script_new)(const char *, int, int, const char *const *, const char *const *);
    void (*webkit_user_script_unref)(void *);
    void *(*webkit_web_view_get_settings)(void *);
    void (*webkit_settings_set_enable_developer_extras)(void *, gboolean);
    const char *(*webkit_settings_get_user_agent)(void *);
    void (*webkit_settings_set_user_agent)(void *, const char *);
    void (*webkit_web_view_load_uri)(void *, const char *);
    void (*webkit_web_view_load_html)(void *, const char *, const char *);
    void (*webkit_web_view_reload)(void *);
    void (*webkit_web_view_stop_loading)(void *);
    void (*webkit_web_view_go_back)(void *);
    void (*webkit_web_view_go_forward)(void *);
    const char *(*webkit_web_view_get_uri)(void *);
    const char *(*webkit_web_view_get_title)(void *);
    void (*webkit_web_view_set_zoom_level)(void *, double);
    void (*webkit_web_view_evaluate_javascript)(void *, const char *, long, const char *, const char *, void *,
                                                void (*)(void *, void *, void *), void *);
    void *(*webkit_web_view_evaluate_javascript_finish)(void *, void *, GError **);
    void *(*webkit_javascript_result_get_js_value)(void *);
    char *(*jsc_value_to_json)(void *, unsigned);
    char *(*jsc_value_to_string)(void *);
    gboolean (*jsc_value_is_undefined)(void *);
    void *(*webkit_navigation_policy_decision_get_navigation_action)(void *);
    void *(*webkit_navigation_action_get_request)(void *);
    gboolean (*webkit_navigation_action_is_user_gesture)(void *);
    const char *(*webkit_uri_request_get_uri)(void *);
    void (*webkit_policy_decision_use)(void *);
    void (*webkit_policy_decision_ignore)(void *);
    const char *(*webkit_uri_scheme_request_get_uri)(void *);
    const char *(*webkit_uri_scheme_request_get_http_method)(void *);
    void *(*webkit_uri_scheme_request_get_http_headers)(void *);
    void *(*webkit_uri_scheme_request_get_http_body)(void *);
    void (*webkit_uri_scheme_request_finish_error)(void *, GError *);
    void (*webkit_uri_scheme_request_finish_with_response)(void *, void *);
    void *(*webkit_uri_scheme_response_new)(void *, long);
    void (*webkit_uri_scheme_response_set_status)(void *, unsigned, const char *);
    void (*webkit_uri_scheme_response_set_content_type)(void *, const char *);
    void (*webkit_uri_scheme_response_set_http_headers)(void *, void *);
    // libsoup 3
    void *(*soup_message_headers_new)(int);
    void (*soup_message_headers_append)(void *, const char *, const char *);
    void (*soup_message_headers_foreach)(void *, void (*)(const char *, const char *, void *), void *);
} gk;

static void *open_first(const char *const *names) {
    for (int i = 0; names[i] != NULL; i++) {
        void *library = dlopen(names[i], RTLD_NOW | RTLD_GLOBAL);
        if (library != NULL) return library;
    }
    return NULL;
}

#define LOOKUP(library, name)                                                       \
    do {                                                                            \
        *(void **)&gk.name = dlsym(library, #name);                                 \
        if (gk.name == NULL) {                                                      \
            snprintf(gk.why, sizeof gk.why, "%s has no %s", #library, #name);       \
            gk.failed = 1;                                                          \
            return 0;                                                               \
        }                                                                           \
    } while (0)

// Opens the libraries and GTK, once; 0 with the reason in gk.why where something is missing.
static int open_gtk(void) {
    if (gk.opened) return 1;
    if (gk.failed) return 0;
    static const char *const glib_names[] = {"libglib-2.0.so.0", NULL};
    static const char *const gobject_names[] = {"libgobject-2.0.so.0", NULL};
    static const char *const gio_names[] = {"libgio-2.0.so.0", NULL};
    static const char *const gtk_names[] = {"libgtk-3.so.0", NULL};
    static const char *const gdk_names[] = {"libgdk-3.so.0", NULL};
    static const char *const x11_names[] = {"libX11.so.6", NULL};
    static const char *const webkit_names[] = {"libwebkit2gtk-4.1.so.0", NULL};
    static const char *const jsc_names[] = {"libjavascriptcoregtk-4.1.so.0", NULL};
    static const char *const soup_names[] = {"libsoup-3.0.so.0", NULL};
    void *glib = open_first(glib_names), *gobject = open_first(gobject_names), *gio = open_first(gio_names);
    void *gtk = open_first(gtk_names), *gdk = open_first(gdk_names), *x11 = open_first(x11_names);
    void *webkit = open_first(webkit_names), *jsc = open_first(jsc_names), *soup = open_first(soup_names);
    const char *missing = !glib || !gobject || !gio ? "GLib (libglib-2.0, libgobject-2.0, libgio-2.0)"
        : !gtk || !gdk ? "GTK 3 (libgtk-3)"
        : !x11 ? "Xlib (libX11)"
        : !webkit || !jsc ? "WebKitGTK 4.1 (libwebkit2gtk-4.1)"
        : !soup ? "libsoup 3"
        : NULL;
    if (missing != NULL) {
        snprintf(gk.why, sizeof gk.why, "%s is not installed", missing);
        gk.failed = 1;
        return 0;
    }
    LOOKUP(glib, g_main_context_iteration);
    LOOKUP(glib, g_main_context_prepare);
    LOOKUP(glib, g_main_context_query);
    LOOKUP(glib, g_main_context_default);
    LOOKUP(glib, g_main_context_acquire);
    LOOKUP(glib, g_main_context_release);
    LOOKUP(glib, g_main_context_pending);
    LOOKUP(glib, g_idle_add);
    LOOKUP(glib, g_free);
    LOOKUP(glib, g_error_free);
    LOOKUP(glib, g_error_new_literal);
    LOOKUP(glib, g_quark_from_static_string);
    LOOKUP(gobject, g_signal_connect_data);
    LOOKUP(gobject, g_signal_handlers_disconnect_matched);
    LOOKUP(gobject, g_object_unref);
    LOOKUP(gobject, g_object_ref);
    LOOKUP(gobject, g_object_new);
    LOOKUP(gio, g_memory_input_stream_new_from_data);
    LOOKUP(gio, g_input_stream_read_all);
    LOOKUP(gtk, gtk_init_check);
    LOOKUP(gtk, gtk_plug_new);
    LOOKUP(gtk, gtk_plug_get_id);
    LOOKUP(gtk, gtk_container_add);
    LOOKUP(gtk, gtk_widget_show_all);
    LOOKUP(gtk, gtk_widget_realize);
    LOOKUP(gtk, gtk_widget_destroy);
    LOOKUP(gtk, gtk_widget_grab_focus);
    LOOKUP(gtk, gtk_widget_child_focus);
    LOOKUP(gdk, gdk_display_get_default);
    LOOKUP(gdk, gdk_x11_display_get_xdisplay);
    LOOKUP(x11, XInternAtom);
    LOOKUP(x11, XSendEvent);
    LOOKUP(x11, XFlush);
    LOOKUP(webkit, webkit_get_major_version);
    LOOKUP(webkit, webkit_get_minor_version);
    LOOKUP(webkit, webkit_web_view_get_type);
    LOOKUP(webkit, webkit_website_data_manager_new);
    LOOKUP(webkit, webkit_website_data_manager_new_ephemeral);
    LOOKUP(webkit, webkit_web_context_new_with_website_data_manager);
    LOOKUP(webkit, webkit_web_context_register_uri_scheme);
    LOOKUP(webkit, webkit_web_context_get_security_manager);
    LOOKUP(webkit, webkit_security_manager_register_uri_scheme_as_secure);
    LOOKUP(webkit, webkit_security_manager_register_uri_scheme_as_cors_enabled);
    LOOKUP(webkit, webkit_user_content_manager_new);
    LOOKUP(webkit, webkit_user_content_manager_add_script);
    LOOKUP(webkit, webkit_user_content_manager_register_script_message_handler);
    LOOKUP(webkit, webkit_user_script_new);
    LOOKUP(webkit, webkit_user_script_unref);
    LOOKUP(webkit, webkit_web_view_get_settings);
    LOOKUP(webkit, webkit_settings_set_enable_developer_extras);
    LOOKUP(webkit, webkit_settings_get_user_agent);
    LOOKUP(webkit, webkit_settings_set_user_agent);
    LOOKUP(webkit, webkit_web_view_load_uri);
    LOOKUP(webkit, webkit_web_view_load_html);
    LOOKUP(webkit, webkit_web_view_reload);
    LOOKUP(webkit, webkit_web_view_stop_loading);
    LOOKUP(webkit, webkit_web_view_go_back);
    LOOKUP(webkit, webkit_web_view_go_forward);
    LOOKUP(webkit, webkit_web_view_get_uri);
    LOOKUP(webkit, webkit_web_view_get_title);
    LOOKUP(webkit, webkit_web_view_set_zoom_level);
    LOOKUP(webkit, webkit_web_view_evaluate_javascript);
    LOOKUP(webkit, webkit_web_view_evaluate_javascript_finish);
    LOOKUP(webkit, webkit_javascript_result_get_js_value);
    LOOKUP(jsc, jsc_value_to_json);
    LOOKUP(jsc, jsc_value_to_string);
    LOOKUP(jsc, jsc_value_is_undefined);
    LOOKUP(webkit, webkit_navigation_policy_decision_get_navigation_action);
    LOOKUP(webkit, webkit_navigation_action_get_request);
    LOOKUP(webkit, webkit_navigation_action_is_user_gesture);
    LOOKUP(webkit, webkit_uri_request_get_uri);
    LOOKUP(webkit, webkit_policy_decision_use);
    LOOKUP(webkit, webkit_policy_decision_ignore);
    LOOKUP(webkit, webkit_uri_scheme_request_get_uri);
    LOOKUP(webkit, webkit_uri_scheme_request_get_http_method);
    LOOKUP(webkit, webkit_uri_scheme_request_get_http_headers);
    LOOKUP(webkit, webkit_uri_scheme_request_get_http_body);
    LOOKUP(webkit, webkit_uri_scheme_request_finish_error);
    LOOKUP(webkit, webkit_uri_scheme_request_finish_with_response);
    LOOKUP(webkit, webkit_uri_scheme_response_new);
    LOOKUP(webkit, webkit_uri_scheme_response_set_status);
    LOOKUP(webkit, webkit_uri_scheme_response_set_content_type);
    LOOKUP(webkit, webkit_uri_scheme_response_set_http_headers);
    LOOKUP(soup, soup_message_headers_new);
    LOOKUP(soup, soup_message_headers_append);
    LOOKUP(soup, soup_message_headers_foreach);
    // GTK on the X11 display the window uses: XWayland on a Wayland desktop.
    setenv("GDK_BACKEND", "x11", 0);
    if (!gk.gtk_init_check(NULL, NULL)) {
        snprintf(gk.why, sizeof gk.why, "GTK could not open the display");
        gk.failed = 1;
        return 0;
    }
    gk.opened = 1;
    return 1;
}

// ---------------------------------------------------------------------------------------------
// Views, requests and answers

// A custom-scheme request waiting for its answer.
typedef struct pending {
    int64_t id;
    void *request;  // WebKitURISchemeRequest, a reference of ours
    struct pending *next;
} pending;

// An answer on its way from another thread to GTK's.
typedef struct answer {
    dxc_webview *view;
    int64_t id;
    int failed;
    int status;
    char *headers;
    uint8_t *body;
    int64_t body_length;
} answer;

struct dxc_webview {
    int dead;
    int64_t parent;
    dxc_webview_callbacks callbacks;
    char **schemes;
    int scheme_count;
    void *context;   // WebKitWebContext
    void *content;   // WebKitUserContentManager
    void *webview;   // WebKitWebView
    void *plug;      // GtkPlug
    unsigned long plug_window;
    pending *pending;
    int load_failed;
    int ready_posted;
};

// The views alive now, for an answer from another thread: looked up under the lock before
// anything of a view is touched, and again on GTK's thread before it is delivered.
static pthread_mutex_t live_lock = PTHREAD_MUTEX_INITIALIZER;
static dxc_webview *live[64];
static int live_count;

static int is_live(dxc_webview *view) {
    for (int i = 0; i < live_count; i++) {
        if (live[i] == view) return 1;
    }
    return 0;
}

static void make_live(dxc_webview *view, int alive) {
    pthread_mutex_lock(&live_lock);
    if (alive) {
        if (live_count < (int)(sizeof live / sizeof live[0])) live[live_count++] = view;
    } else {
        for (int i = 0; i < live_count; i++) {
            if (live[i] == view) {
                live[i] = live[--live_count];
                break;
            }
        }
    }
    pthread_mutex_unlock(&live_lock);
}

static int64_t next_request_id(void) {
    static int64_t last;
    return __atomic_add_fetch(&last, 1, __ATOMIC_SEQ_CST);
}

static void emit(dxc_webview *view, dxc_webview_event *event) {
    if (view->dead || view->callbacks.event == NULL) return;
    event->tag = view->callbacks.tag;
    view->callbacks.event(view->callbacks.user, event);
}

static void emit_simple(dxc_webview *view, int32_t kind, const char *url, const char *text, int32_t success) {
    dxc_webview_event event;
    memset(&event, 0, sizeof event);
    event.kind = kind;
    event.url = url;
    event.text = text;
    event.success = success;
    emit(view, &event);
}

static uint32_t webview_error_domain(void) { return gk.g_quark_from_static_string("dxc-webview"); }

static void finish_failed(void *request) {
    GError *error = gk.g_error_new_literal(webview_error_domain(), 1, "no answer");
    gk.webkit_uri_scheme_request_finish_error(request, error);
    gk.g_error_free(error);
}

// Every request still waiting is let go (answered as an error) and reported.
static void cancel_pending(dxc_webview *view) {
    while (view->pending != NULL) {
        pending *p = view->pending;
        view->pending = p->next;
        finish_failed(p->request);
        gk.g_object_unref(p->request);
        dxc_webview_event event;
        memset(&event, 0, sizeof event);
        event.kind = DXC_WEBVIEW_RESOURCE_CANCELLED;
        event.id = p->id;
        emit(view, &event);
        free(p);
    }
}

static pending *take_pending(dxc_webview *view, int64_t id) {
    for (pending **at = &view->pending; *at != NULL; at = &(*at)->next) {
        if ((*at)->id == id) {
            pending *found = *at;
            *at = found->next;
            return found;
        }
    }
    return NULL;
}

static void respond_now(void *request, int status, const char *headers, const uint8_t *body, int64_t length) {
    void *copy = length > 0 ? malloc((size_t)length) : NULL;
    if (copy != NULL) memcpy(copy, body, (size_t)length);
    void *stream = gk.g_memory_input_stream_new_from_data(copy, copy != NULL ? (long)length : 0, free);
    void *response = gk.webkit_uri_scheme_response_new(stream, copy != NULL ? (long)length : 0);
    gk.webkit_uri_scheme_response_set_status(response, (unsigned)status, NULL);
    void *fields = gk.soup_message_headers_new(SOUP_MESSAGE_HEADERS_RESPONSE);
    // "Name: value" lines joined by "\n"; the content type is also set on its own, as
    // WebKitGTK reads it from there.
    if (headers != NULL) {
        char *lines = strdup(headers);
        for (char *line = strtok(lines, "\n"); line != NULL; line = strtok(NULL, "\n")) {
            char *colon = strchr(line, ':');
            if (colon == NULL || colon == line) continue;
            *colon = 0;
            const char *value = colon + 1;
            while (*value == ' ') value++;
            gk.soup_message_headers_append(fields, line, value);
            if (strcasecmp(line, "Content-Type") == 0) gk.webkit_uri_scheme_response_set_content_type(response, value);
        }
        free(lines);
    }
    gk.webkit_uri_scheme_response_set_http_headers(response, fields);
    gk.webkit_uri_scheme_request_finish_with_response(request, response);
    gk.g_object_unref(response);
    gk.g_object_unref(stream);
}

static void free_answer(answer *a) {
    if (a == NULL) return;
    free(a->headers);
    free(a->body);
    free(a);
}

// On GTK's thread: an answer that came from another thread.
static int deliver_answer(void *data) {
    answer *a = data;
    pthread_mutex_lock(&live_lock);
    int alive = is_live(a->view);
    pthread_mutex_unlock(&live_lock);
    if (alive && !a->view->dead) {
        pending *p = take_pending(a->view, a->id);
        if (p != NULL) {
            if (a->failed) finish_failed(p->request);
            else respond_now(p->request, a->status, a->headers, a->body, a->body_length);
            gk.g_object_unref(p->request);
            dxc_webview_event event;
            memset(&event, 0, sizeof event);
            event.kind = DXC_WEBVIEW_RESOURCE_DONE;
            event.id = p->id;
            free(p);
            emit(a->view, &event);
        }
    }
    free_answer(a);
    return 0;  // G_SOURCE_REMOVE
}

static void post_answer(answer *a) {
    pthread_mutex_lock(&live_lock);
    int alive = is_live(a->view);
    pthread_mutex_unlock(&live_lock);
    if (!alive || !gk.opened) {
        free_answer(a);
        return;
    }
    gk.g_idle_add(deliver_answer, a);  // thread-safe: wakes GTK's context
}

// ---------------------------------------------------------------------------------------------
// WebKit's signals

typedef struct {
    char *text;
    size_t size;
    size_t capacity;
} lines_buffer;

static void add_header_line(const char *name, const char *value, void *data) {
    lines_buffer *b = data;
    size_t need = b->size + strlen(name) + strlen(value) + 4;
    if (need > b->capacity) {
        size_t capacity = b->capacity ? b->capacity * 2 : 256;
        while (capacity < need) capacity *= 2;
        char *grown = realloc(b->text, capacity);
        if (grown == NULL) return;
        b->text = grown;
        b->capacity = capacity;
    }
    b->size += (size_t)sprintf(b->text + b->size, "%s%s: %s", b->size ? "\n" : "", name, value);
}

static void on_scheme_request(void *request, void *data) {
    dxc_webview *view = data;
    if (view->dead) {
        finish_failed(request);
        return;
    }
    pending *p = calloc(1, sizeof *p);
    if (p == NULL) {
        finish_failed(request);
        return;
    }
    p->id = next_request_id();
    p->request = gk.g_object_ref(request);
    p->next = view->pending;
    view->pending = p;

    lines_buffer headers = {NULL, 0, 0};
    void *fields = gk.webkit_uri_scheme_request_get_http_headers(request);
    if (fields != NULL) gk.soup_message_headers_foreach(fields, add_header_line, &headers);
    uint8_t *body = NULL;
    size_t body_length = 0;
    void *stream = gk.webkit_uri_scheme_request_get_http_body(request);
    if (stream != NULL) {
        size_t capacity = 4096;
        body = malloc(capacity);
        for (;;) {
            size_t read = 0;
            if (body == NULL) break;
            if (!gk.g_input_stream_read_all(stream, body + body_length, capacity - body_length, &read, NULL, NULL)) break;
            body_length += read;
            if (body_length < capacity) break;
            capacity *= 2;
            uint8_t *grown = realloc(body, capacity);
            if (grown == NULL) break;
            body = grown;
        }
        gk.g_object_unref(stream);
    }
    const char *method = gk.webkit_uri_scheme_request_get_http_method(request);
    dxc_webview_event event;
    memset(&event, 0, sizeof event);
    event.kind = DXC_WEBVIEW_RESOURCE;
    event.id = p->id;
    event.url = gk.webkit_uri_scheme_request_get_uri(request);
    event.method = method != NULL ? method : "GET";
    event.headers = headers.text != NULL ? headers.text : "";
    event.body = body_length > 0 ? body : NULL;
    event.body_length = (int64_t)body_length;
    emit(view, &event);
    free(headers.text);
    free(body);
}

static gboolean on_decide_policy(void *webview, void *decision, int type, void *data) {
    (void)webview;
    dxc_webview *view = data;
    if (type != WEBKIT_POLICY_DECISION_TYPE_NAVIGATION_ACTION && type != WEBKIT_POLICY_DECISION_TYPE_NEW_WINDOW_ACTION) {
        return 0;  // a response: WebKit's own choice
    }
    void *action = gk.webkit_navigation_policy_decision_get_navigation_action(decision);
    const char *url = gk.webkit_uri_request_get_uri(gk.webkit_navigation_action_get_request(action));
    if (type == WEBKIT_POLICY_DECISION_TYPE_NEW_WINDOW_ACTION) {
        gk.webkit_policy_decision_ignore(decision);  // no window opens
        emit_simple(view, DXC_WEBVIEW_NEW_WINDOW, url, NULL, 0);
        return 1;
    }
    int user = gk.webkit_navigation_action_is_user_gesture(action) ? 1 : 0;
    int allow = view->dead || view->callbacks.navigation_starting == NULL ||
                view->callbacks.navigation_starting(view->callbacks.user, view->callbacks.tag, url != NULL ? url : "", 1, user);
    if (allow) gk.webkit_policy_decision_use(decision);
    else gk.webkit_policy_decision_ignore(decision);
    return 1;
}

static void on_load_changed(void *webview, int load_event, void *data) {
    dxc_webview *view = data;
    if (load_event == WEBKIT_LOAD_STARTED) {
        // The document that was waiting is gone; its requests will not be answered.
        view->load_failed = 0;
        cancel_pending(view);
    } else if (load_event == WEBKIT_LOAD_FINISHED && !view->load_failed) {
        emit_simple(view, DXC_WEBVIEW_LOAD_FINISHED, gk.webkit_web_view_get_uri(webview), NULL, 1);
    }
}

static gboolean on_load_failed(void *webview, int load_event, const char *url, GError *error, void *data) {
    (void)webview;
    (void)load_event;
    dxc_webview *view = data;
    view->load_failed = 1;
    // A navigation replaced by another one is not a failed load.
    if (error != NULL && error->code == WEBKIT_NETWORK_ERROR_CANCELLED) return 0;
    emit_simple(view, DXC_WEBVIEW_LOAD_FINISHED, url, NULL, 0);
    return 0;
}

static void on_title(void *webview, void *spec, void *data) {
    (void)spec;
    const char *title = gk.webkit_web_view_get_title(webview);
    emit_simple(data, DXC_WEBVIEW_TITLE_CHANGED, NULL, title != NULL ? title : "", 0);
}

static void on_process_gone(void *webview, int reason, void *data) {
    (void)webview;
    emit_simple(data, DXC_WEBVIEW_PROCESS_GONE, NULL,
                reason == 1 ? "the web content process ran out of memory" : "the web content process ended", 0);
}

// window.webkit.messageHandlers.darkpyonix.postMessage(s), from the page's bridge script.
static void on_script_message(void *content, void *result, void *data) {
    (void)content;
    dxc_webview *view = data;
    void *value = gk.webkit_javascript_result_get_js_value(result);
    char *text = gk.jsc_value_to_string(value);
    emit_simple(view, DXC_WEBVIEW_BRIDGE, gk.webkit_web_view_get_uri(view->webview), text, 0);
    gk.g_free(text);
}

// The plug became embedded or stopped being: nothing to do but keep the window id current.
static void on_plug_realized(void *plug, void *data) {
    dxc_webview *view = data;
    view->plug_window = gk.gtk_plug_get_id(plug);
}

typedef struct {
    dxc_webview *view;
    int64_t id;
} script_call;

static void on_script_done(void *webview, void *result, void *data) {
    script_call *call = data;
    dxc_webview *view = call->view;
    int64_t id = call->id;
    free(call);
    GError *error = NULL;
    void *value = gk.webkit_web_view_evaluate_javascript_finish(webview, result, &error);
    pthread_mutex_lock(&live_lock);
    int alive = is_live(view);
    pthread_mutex_unlock(&live_lock);
    if (alive && id != 0) {
        dxc_webview_event event;
        memset(&event, 0, sizeof event);
        event.kind = DXC_WEBVIEW_SCRIPT_RESULT;
        event.id = id;
        char *json = NULL;
        if (value != NULL) {
            json = gk.jsc_value_is_undefined(value) ? NULL : gk.jsc_value_to_json(value, 0);
            event.success = 1;
            event.text = json != NULL ? json : "null";
        } else {
            event.success = 0;
            event.text = error != NULL && error->message != NULL ? error->message : "the script did not run";
        }
        emit(view, &event);
        if (json != NULL) gk.g_free(json);
    }
    if (value != NULL) gk.g_object_unref(value);
    if (error != NULL) gk.g_error_free(error);
}

// ---------------------------------------------------------------------------------------------
// XEmbed: the embedder's half, which the native view slot does not speak

#define XEMBED_EMBEDDED_NOTIFY 0
#define XEMBED_WINDOW_ACTIVATE 1
#define XEMBED_FOCUS_IN 4
#define XEMBED_FOCUS_CURRENT 0
#define XEMBED_FOCUS_FIRST 1
#define XEMBED_FOCUS_LAST 2

typedef struct {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long window;
    unsigned long message_type;
    int format;
    long data[5];
} x_client_message;

static void xembed_send(dxc_webview *view, long message, long detail, long data1) {
    void *display = gk.gdk_x11_display_get_xdisplay(gk.gdk_display_get_default());
    if (display == NULL || view->plug_window == 0) return;
    x_client_message event;
    memset(&event, 0, sizeof event);
    event.type = 33;  // ClientMessage
    event.display = display;
    event.window = view->plug_window;
    event.message_type = gk.XInternAtom(display, "_XEMBED", 0);
    event.format = 32;
    event.data[0] = 0;  // CurrentTime
    event.data[1] = message;
    event.data[2] = detail;
    event.data[3] = data1;
    // XEvent is 24 longs; the client message is its first part.
    long whole[24];
    memset(whole, 0, sizeof whole);
    memcpy(whole, &event, sizeof event);
    gk.XSendEvent(display, view->plug_window, 0, 0, whole);
    gk.XFlush(display);
}

// ---------------------------------------------------------------------------------------------
// The surface

int32_t dxc_webview_available(char *text, int32_t capacity) {
    char line[256];
    int ok = open_gtk();
    if (ok) snprintf(line, sizeof line, "WebKitGTK %u.%u", gk.webkit_get_major_version(), gk.webkit_get_minor_version());
    else snprintf(line, sizeof line, "%s", gk.why);
    if (text != NULL && capacity > 0) snprintf(text, (size_t)capacity, "%s", line);
    return ok;
}

// Reports READY (or FAILED) on the next pump, never from inside create.
static int announce(void *data) {
    dxc_webview *view = data;
    pthread_mutex_lock(&live_lock);
    int alive = is_live(view);
    pthread_mutex_unlock(&live_lock);
    if (!alive || view->dead) return 0;
    dxc_webview_event event;
    memset(&event, 0, sizeof event);
    event.kind = DXC_WEBVIEW_READY;
    event.success = 1;
    event.handle = (int64_t)view->plug_window;
    emit(view, &event);
    return 0;
}

dxc_webview *dxc_webview_create(int64_t parent, const dxc_webview_config *config,
                                const dxc_webview_callbacks *callbacks) {
    if (callbacks == NULL || !open_gtk()) return NULL;
    dxc_webview *view = calloc(1, sizeof *view);
    if (view == NULL) return NULL;
    view->parent = parent;
    view->callbacks = *callbacks;

    void *manager = config != NULL && config->profile_directory != NULL
        ? gk.webkit_website_data_manager_new("base-data-directory", config->profile_directory,
                                             "base-cache-directory", config->profile_directory, NULL)
        : gk.webkit_website_data_manager_new_ephemeral();
    view->context = gk.webkit_web_context_new_with_website_data_manager(manager);
    gk.g_object_unref(manager);
    void *security = gk.webkit_web_context_get_security_manager(view->context);
    if (config != NULL && config->scheme_count > 0) {
        view->schemes = calloc((size_t)config->scheme_count, sizeof(char *));
        view->scheme_count = config->scheme_count;
        for (int i = 0; i < config->scheme_count; i++) {
            view->schemes[i] = strdup(config->schemes[i]);
            gk.webkit_web_context_register_uri_scheme(view->context, view->schemes[i], on_scheme_request, view, NULL);
            gk.webkit_security_manager_register_uri_scheme_as_secure(security, view->schemes[i]);
            gk.webkit_security_manager_register_uri_scheme_as_cors_enabled(security, view->schemes[i]);
        }
    }

    view->content = gk.webkit_user_content_manager_new();
    if (config != NULL) {
        for (int i = 0; i < config->script_count; i++) {
            void *script = gk.webkit_user_script_new(config->scripts[i], WEBKIT_USER_CONTENT_INJECT_TOP_FRAME,
                                                     WEBKIT_USER_SCRIPT_INJECT_AT_DOCUMENT_START, NULL, NULL);
            gk.webkit_user_content_manager_add_script(view->content, script);
            gk.webkit_user_script_unref(script);
        }
    }
    // WebKitGTK 4.1's register_script_message_handler takes the name, and from 2.40 a world
    // after it; NULL is the page's own world in both.
    gk.webkit_user_content_manager_register_script_message_handler(view->content, "darkpyonix", NULL);
    gk.g_signal_connect_data(view->content, "script-message-received::darkpyonix", (GCallback)on_script_message,
                             view, NULL, 0);

    view->webview = gk.g_object_new(gk.webkit_web_view_get_type(), "web-context", view->context,
                                    "user-content-manager", view->content, NULL);
    gk.g_object_ref(view->webview);  // held past the plug's destruction until ours
    void *settings = gk.webkit_web_view_get_settings(view->webview);
    gk.webkit_settings_set_enable_developer_extras(settings, config != NULL && config->dev_tools);
    if (config != NULL && config->user_agent_suffix != NULL) {
        const char *agent = gk.webkit_settings_get_user_agent(settings);
        char *joined = malloc(strlen(agent) + strlen(config->user_agent_suffix) + 2);
        if (joined != NULL) {
            sprintf(joined, "%s %s", agent, config->user_agent_suffix);
            gk.webkit_settings_set_user_agent(settings, joined);
            free(joined);
        }
    }
    gk.g_signal_connect_data(view->webview, "decide-policy", (GCallback)on_decide_policy, view, NULL, 0);
    gk.g_signal_connect_data(view->webview, "load-changed", (GCallback)on_load_changed, view, NULL, 0);
    gk.g_signal_connect_data(view->webview, "load-failed", (GCallback)on_load_failed, view, NULL, 0);
    gk.g_signal_connect_data(view->webview, "notify::title", (GCallback)on_title, view, NULL, 0);
    gk.g_signal_connect_data(view->webview, "web-process-terminated", (GCallback)on_process_gone, view, NULL, 0);

    view->plug = gk.gtk_plug_new(0);
    gk.g_signal_connect_data(view->plug, "realize", (GCallback)on_plug_realized, view, NULL, 1 /* after */);
    gk.gtk_container_add(view->plug, view->webview);
    gk.gtk_widget_realize(view->plug);
    view->plug_window = gk.gtk_plug_get_id(view->plug);
    gk.gtk_widget_show_all(view->plug);

    make_live(view, 1);
    gk.g_idle_add(announce, view);
    return view;
}

#define LIVE_OR_RETURN(view) \
    if ((view) == NULL || (view)->dead) return

void dxc_webview_navigate(dxc_webview *view, const char *url) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_load_uri(view->webview, url);
}

void dxc_webview_load_html(dxc_webview *view, const char *html, const char *base_url) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_load_html(view->webview, html != NULL ? html : "", base_url);
}

void dxc_webview_reload(dxc_webview *view) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_reload(view->webview);
}

void dxc_webview_stop(dxc_webview *view) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_stop_loading(view->webview);
}

void dxc_webview_go_back(dxc_webview *view) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_go_back(view->webview);
}

void dxc_webview_go_forward(dxc_webview *view) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_go_forward(view->webview);
}

int32_t dxc_webview_source(dxc_webview *view, char *text, int32_t capacity) {
    if (view == NULL || view->dead || text == NULL || capacity <= 0) return 0;
    const char *url = gk.webkit_web_view_get_uri(view->webview);
    if (url == NULL || url[0] == 0) return 0;
    snprintf(text, (size_t)capacity, "%s", url);
    return 1;
}

void dxc_webview_evaluate(dxc_webview *view, const char *script, int64_t id) {
    LIVE_OR_RETURN(view);
    script_call *call = malloc(sizeof *call);
    if (call == NULL) return;
    call->view = view;
    call->id = id;
    gk.webkit_web_view_evaluate_javascript(view->webview, script, -1, NULL, NULL, NULL, on_script_done, call);
}

void dxc_webview_set_zoom(dxc_webview *view, double factor) {
    LIVE_OR_RETURN(view);
    gk.webkit_web_view_set_zoom_level(view->webview, factor);
}

void dxc_webview_focus(dxc_webview *view, int32_t direction) {
    LIVE_OR_RETURN(view);
    // The embedder's half of XEmbed, which the slot does not speak: the plug is told it is
    // embedded in an active window and has the focus, then GTK moves it inside.
    xembed_send(view, XEMBED_EMBEDDED_NOTIFY, 0, (long)view->parent);
    xembed_send(view, XEMBED_WINDOW_ACTIVATE, 0, 0);
    xembed_send(view, XEMBED_FOCUS_IN,
                direction == 1 ? XEMBED_FOCUS_FIRST : direction == 2 ? XEMBED_FOCUS_LAST : XEMBED_FOCUS_CURRENT, 0);
    if (direction == 1) gk.gtk_widget_child_focus(view->plug, GTK_DIR_TAB_FORWARD);
    else if (direction == 2) gk.gtk_widget_child_focus(view->plug, GTK_DIR_TAB_BACKWARD);
    gk.gtk_widget_grab_focus(view->webview);
}

void dxc_webview_respond(dxc_webview *view, int64_t id, int32_t status, const char *headers, const uint8_t *body,
                         int64_t body_length) {
    if (view == NULL) return;
    answer *a = calloc(1, sizeof *a);
    if (a == NULL) return;
    a->view = view;
    a->id = id;
    a->status = status;
    a->headers = strdup(headers != NULL ? headers : "");
    if (body != NULL && body_length > 0) {
        a->body = malloc((size_t)body_length);
        if (a->body != NULL) {
            memcpy(a->body, body, (size_t)body_length);
            a->body_length = body_length;
        }
    }
    post_answer(a);
}

void dxc_webview_fail(dxc_webview *view, int64_t id) {
    if (view == NULL) return;
    answer *a = calloc(1, sizeof *a);
    if (a == NULL) return;
    a->view = view;
    a->id = id;
    a->failed = 1;
    post_answer(a);
}

// The whole of the regular file at `path`, malloc'd, its size in `*length`; NULL for anything
// else. Opened without blocking, so a pipe or a device is refused rather than waited on.
static uint8_t *dxc_read_regular_file(const char *path, int64_t *length) {
    if (path == NULL) return NULL;
    int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return NULL;
    struct stat info;
    if (fstat(fd, &info) != 0 || !S_ISREG(info.st_mode) || info.st_size < 0) {
        close(fd);
        return NULL;
    }
    size_t size = (size_t)info.st_size;
    uint8_t *data = malloc(size > 0 ? size : 1);
    if (data == NULL) {
        close(fd);
        return NULL;
    }
    size_t got = 0;
    while (got < size) {
        ssize_t n = read(fd, data + got, size - got);
        if (n < 0 && errno == EINTR) continue;
        if (n < 0) {
            free(data);
            close(fd);
            return NULL;
        }
        if (n == 0) break;  // the file shrank meanwhile: what is there
        got += (size_t)n;
    }
    close(fd);
    *length = (int64_t)got;
    return data;
}

void dxc_webview_respond_file(dxc_webview *view, int64_t id, int32_t status, const char *headers,
                              const char *path) {
    int64_t length = 0;
    uint8_t *data = dxc_read_regular_file(path, &length);
    if (data == NULL) {
        dxc_webview_respond(view, id, 404, "", NULL, 0);
        return;
    }
    dxc_webview_respond(view, id, status, headers, data, length);
    free(data);
}

void dxc_webview_destroy(dxc_webview *view) {
    if (view == NULL || view->dead) return;
    make_live(view, 0);
    cancel_pending(view);
    view->dead = 1;
    gk.g_signal_handlers_disconnect_matched(view->webview, G_SIGNAL_MATCH_DATA, 0, 0, NULL, NULL, view);
    gk.g_signal_handlers_disconnect_matched(view->content, G_SIGNAL_MATCH_DATA, 0, 0, NULL, NULL, view);
    gk.g_signal_handlers_disconnect_matched(view->plug, G_SIGNAL_MATCH_DATA, 0, 0, NULL, NULL, view);
    gk.webkit_web_view_stop_loading(view->webview);
    gk.gtk_widget_destroy(view->plug);
    gk.g_object_unref(view->webview);
    gk.g_object_unref(view->content);
    gk.g_object_unref(view->context);
    for (int i = 0; i < view->scheme_count; i++) free(view->schemes[i]);
    free(view->schemes);
    // The struct stays: a script result or a posted answer may still name it, and both look
    // it up in the live list before touching it. A view is a few dozen bytes; views are few.
}

void dxc_webview_pump(void) {
    if (!gk.opened) return;
    for (int i = 0; i < 64 && gk.g_main_context_pending(NULL); i++) gk.g_main_context_iteration(NULL, 0);
}

int32_t dxc_webview_poll_fds(int32_t *fds, int32_t capacity, int32_t *timeout) {
    if (!gk.opened) {
        if (timeout != NULL) *timeout = -1;
        return 0;
    }
    void *context = gk.g_main_context_default();
    if (!gk.g_main_context_acquire(context)) {
        if (timeout != NULL) *timeout = 0;
        return 0;
    }
    int priority = 0;
    gk.g_main_context_prepare(context, &priority);
    GPollFD polled[32];
    int wait = -1;
    int count = gk.g_main_context_query(context, priority, &wait, polled, 32);
    gk.g_main_context_release(context);
    if (count > 32) count = 32;
    int written = 0;
    for (int i = 0; i < count && written < capacity; i++) fds[written++] = polled[i].fd;
    if (timeout != NULL) *timeout = wait;
    return written;
}
