// The OS webview host on Windows: WebView2 in a child window of its own
// (extended/window/docs/webview-host.md §6.2). The surface is cinterop/include/dxc_webview.h.
//
// Compiled by MSVC as C++17 without exceptions or RTTI (`cl /c /std:c++17 /GR- /EHs-c-`), like
// windows-shared's win32_dcomp.cpp, against the WebView2 SDK's headers, and linked with its
// WebView2LoaderStatic.lib, so no loader DLL ships beside the application.
//
// Everything runs on the thread that pumps the parent window. WebView2 raises its events and
// completes its calls on that thread, from the message loop. The one way in from another
// thread is an answer to a custom-scheme request, which is copied and posted to the host
// window under a lock that also says whether the view still lives.

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <objbase.h>
#include <shlwapi.h>
#include <wrl.h>

#include <new>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "WebView2.h"
#include "WebView2EnvironmentOptions.h"

#include "../cinterop/include/dxc_webview.h"

using Microsoft::WRL::ComPtr;

namespace {

// ---------------------------------------------------------------------------------------------
// Strings

// DIAGNOSTIC BRANCH ONLY: DXC_DIAG names what to try ("origins reason sync").
bool diag(const char *what) {
    const char *asked = getenv("DXC_DIAG");
    return asked && strstr(asked, what) != nullptr;
}

// UTF-8 to a new UTF-16 string, freed with free(); NULL for NULL.
wchar_t *wide(const char *text) {
    if (!text) return nullptr;
    int n = MultiByteToWideChar(CP_UTF8, 0, text, -1, nullptr, 0);
    if (n <= 0) n = 1;
    wchar_t *out = static_cast<wchar_t *>(malloc(sizeof(wchar_t) * n));
    if (!out) return nullptr;
    if (MultiByteToWideChar(CP_UTF8, 0, text, -1, out, n) <= 0) out[0] = 0;
    return out;
}

// UTF-16 to a new UTF-8 string, freed with free(); "" for NULL.
char *narrow(const wchar_t *text) {
    if (!text) text = L"";
    int n = WideCharToMultiByte(CP_UTF8, 0, text, -1, nullptr, 0, nullptr, nullptr);
    if (n <= 0) n = 1;
    char *out = static_cast<char *>(malloc(n));
    if (!out) return nullptr;
    if (WideCharToMultiByte(CP_UTF8, 0, text, -1, out, n, nullptr, nullptr) <= 0) out[0] = 0;
    return out;
}

char *copy(const char *text) {
    if (!text) return nullptr;
    size_t n = strlen(text) + 1;
    char *out = static_cast<char *>(malloc(n));
    if (out) memcpy(out, text, n);
    return out;
}

// A string WebView2 allocated (CoTaskMemAlloc), freed on scope exit.
struct CoString {
    LPWSTR value = nullptr;
    ~CoString() { CoTaskMemFree(value); }
    LPWSTR *put() { return &value; }
};

// A UTF-8 string of ours, freed on scope exit.
struct Utf8 {
    char *value;
    explicit Utf8(char *v) : value(v) {}
    explicit Utf8(const wchar_t *w) : value(narrow(w)) {}
    ~Utf8() { free(value); }
    const char *get() const { return value ? value : ""; }
};

// ---------------------------------------------------------------------------------------------
// Event handlers: one small COM object per handler, around a lambda.

template <typename I, typename F, typename... A>
class Handler final : public I {
  public:
    explicit Handler(F f) : fn_(f) {}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void **out) override {
        if (riid == __uuidof(I) || riid == IID_IUnknown) {
            *out = static_cast<I *>(this);
            AddRef();
            return S_OK;
        }
        *out = nullptr;
        return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return InterlockedIncrement(&refs_); }
    ULONG STDMETHODCALLTYPE Release() override {
        ULONG left = InterlockedDecrement(&refs_);
        if (left == 0) delete this;
        return left;
    }
    HRESULT STDMETHODCALLTYPE Invoke(A... args) override { return fn_(args...); }

  private:
    LONG refs_ = 1;
    F fn_;
};

// A handler for interface I whose Invoke takes A..., owned by the returned pointer.
template <typename I, typename... A, typename F>
ComPtr<I> handler(F f) {
    ComPtr<I> out;
    out.Attach(new (std::nothrow) Handler<I, F, A...>(f));
    return out;
}

// ---------------------------------------------------------------------------------------------
// The view

const UINT WM_DXC_WEBVIEW_FAILED = WM_APP + 0x3a1;
const UINT WM_DXC_WEBVIEW_ANSWER = WM_APP + 0x3a2;
const wchar_t *const HOST_CLASS = L"DxcWebViewHost";

// A custom-scheme request waiting for its answer.
struct Pending {
    int64_t id;
    ComPtr<ICoreWebView2WebResourceRequestedEventArgs> args;
    ComPtr<ICoreWebView2Deferral> deferral;
    Pending *next;
};

// An answer on its way from another thread to the host window.
struct Answer {
    int64_t id;
    int32_t failed;
    int32_t status;
    char *headers;
    uint8_t *body;
    int64_t body_length;
};

void free_answer(Answer *answer) {
    if (!answer) return;
    free(answer->headers);
    free(answer->body);
    free(answer);
}

int64_t next_request_id() {
    static volatile LONG64 last = 0;
    return InterlockedIncrement64(&last);
}

// The views alive now, for dxc_webview_respond from another thread: a view is looked up here
// under the lock before anything of it is touched.
SRWLOCK live_lock = SRWLOCK_INIT;
dxc_webview *live[64];
int live_count = 0;

}  // namespace

struct dxc_webview {
    LONG refs = 1;  // the owner's; and one for each call WebView2 has yet to complete
    bool dead = false;
    HWND host = nullptr;
    dxc_webview_callbacks callbacks{};
    // The config, kept until the controller is made.
    wchar_t *profile = nullptr;
    wchar_t **schemes = nullptr;
    int scheme_count = 0;
    wchar_t **scripts = nullptr;
    int script_count = 0;
    bool dev_tools = false;
    wchar_t *user_agent_suffix = nullptr;
    wchar_t *runtime_directory = nullptr;
    char *failure = nullptr;

    ComPtr<ICoreWebView2Environment> environment;
    ComPtr<ICoreWebView2Controller> controller;
    ComPtr<ICoreWebView2> webview;
    Pending *pending = nullptr;
    // html for the next document request, from dxc_webview_load_html with a base URL.
    wchar_t *html = nullptr;
    wchar_t *html_url = nullptr;
};

namespace {

void retain(dxc_webview *view) { InterlockedIncrement(&view->refs); }

void release(dxc_webview *view) {
    if (InterlockedDecrement(&view->refs) != 0) return;
    free(view->profile);
    for (int i = 0; i < view->scheme_count; i++) free(view->schemes[i]);
    free(view->schemes);
    for (int i = 0; i < view->script_count; i++) free(view->scripts[i]);
    free(view->scripts);
    free(view->user_agent_suffix);
    free(view->runtime_directory);
    free(view->failure);
    free(view->html);
    free(view->html_url);
    delete view;
}

void emit(dxc_webview *view, dxc_webview_event &event) {
    if (view->dead || !view->callbacks.event) return;
    event.tag = view->callbacks.tag;
    view->callbacks.event(view->callbacks.user, &event);
}

void emit_simple(dxc_webview *view, int32_t kind, const char *url, const char *text, int32_t success) {
    dxc_webview_event event{};
    event.kind = kind;
    event.url = url;
    event.text = text;
    event.success = success;
    emit(view, event);
}

void fail_creation(dxc_webview *view, const char *why, HRESULT hr) {
    char text[160];
    wsprintfA(text, "%s (0x%08lX)", why, static_cast<unsigned long>(hr));
    emit_simple(view, DXC_WEBVIEW_FAILED, nullptr, text, 0);
}

Pending *take_pending(dxc_webview *view, int64_t id) {
    for (Pending **at = &view->pending; *at; at = &(*at)->next) {
        if ((*at)->id == id) {
            Pending *found = *at;
            *at = found->next;
            return found;
        }
    }
    return nullptr;
}

// Every request still waiting is let go (answered as a network error) and reported.
void cancel_pending(dxc_webview *view) {
    while (Pending *p = view->pending) {
        view->pending = p->next;
        p->deferral->Complete();
        dxc_webview_event event{};
        event.kind = DXC_WEBVIEW_RESOURCE_CANCELLED;
        event.id = p->id;
        emit(view, event);
        delete p;
    }
}

// "Name: value" lines joined by "\n" (ours) to the "\r\n" lines WebView2 takes.
wchar_t *http_headers(const char *headers) {
    if (!headers) return wide("");
    size_t n = strlen(headers);
    char *crlf = static_cast<char *>(malloc(n * 2 + 1));
    if (!crlf) return nullptr;
    size_t o = 0;
    for (size_t i = 0; i < n; i++) {
        if (headers[i] == '\n' && (i == 0 || headers[i - 1] != '\r')) crlf[o++] = '\r';
        crlf[o++] = headers[i];
    }
    crlf[o] = 0;
    wchar_t *out = wide(crlf);
    free(crlf);
    return out;
}

void answer(dxc_webview *view, Pending *p, int32_t status, const char *headers, const uint8_t *body,
            int64_t length) {
    ComPtr<IStream> stream;
    stream.Attach(SHCreateMemStream(length > 0 ? body : nullptr, static_cast<UINT>(length > 0 ? length : 0)));
    wchar_t *lines = http_headers(headers);
    ComPtr<ICoreWebView2WebResourceResponse> response;
    HRESULT made = view->environment->CreateWebResourceResponse(stream.Get(), status, diag("reason") ? L"OK" : L"", lines ? lines : L"",
                                                                &response);
    HRESULT put = SUCCEEDED(made) ? p->args->put_Response(response.Get()) : E_FAIL;
    free(lines);
    HRESULT completed = p->deferral ? p->deferral->Complete() : S_FALSE;
    printf("diag: answer to %lld status %d: stream %d, create 0x%08lx, put 0x%08lx, complete 0x%08lx\n", static_cast<long long>(p->id),
           status, stream ? 1 : 0, static_cast<unsigned long>(made), static_cast<unsigned long>(put), static_cast<unsigned long>(completed));
}

void deliver(dxc_webview *view, Answer *a) {
    Pending *p = take_pending(view, a->id);
    if (!p) return;  // cancelled, or answered already
    if (a->failed) {
        p->deferral->Complete();
    } else {
        answer(view, p, a->status, a->headers, a->body, a->body_length);
    }
    dxc_webview_event event{};
    event.kind = DXC_WEBVIEW_RESOURCE_DONE;
    event.id = p->id;
    delete p;
    emit(view, event);
}

// The headers of a request as "Name: value" lines joined by "\n".
char *request_headers(ICoreWebView2WebResourceRequest *request) {
    ComPtr<ICoreWebView2HttpRequestHeaders> headers;
    ComPtr<ICoreWebView2HttpHeadersCollectionIterator> it;
    if (FAILED(request->get_Headers(&headers)) || FAILED(headers->GetIterator(&it))) return copy("");
    size_t size = 0, capacity = 256;
    char *out = static_cast<char *>(malloc(capacity));
    if (!out) return nullptr;
    out[0] = 0;
    BOOL has = FALSE;
    while (SUCCEEDED(it->get_HasCurrentHeader(&has)) && has) {
        CoString name, value;
        if (SUCCEEDED(it->GetCurrentHeader(name.put(), value.put()))) {
            Utf8 n(name.value), v(value.value);
            size_t need = size + strlen(n.get()) + strlen(v.get()) + 4;
            if (need > capacity) {
                while (need > capacity) capacity *= 2;
                char *grown = static_cast<char *>(realloc(out, capacity));
                if (!grown) break;
                out = grown;
            }
            size += static_cast<size_t>(wsprintfA(out + size, "%s%s: %s", size ? "\n" : "", n.get(), v.get()));
        }
        BOOL more = FALSE;
        if (FAILED(it->MoveNext(&more)) || !more) break;
    }
    return out;
}

// The body of a request, read whole; NULL with length 0 for none.
uint8_t *request_body(ICoreWebView2WebResourceRequest *request, int64_t *length) {
    *length = 0;
    ComPtr<IStream> content;
    if (FAILED(request->get_Content(&content)) || !content) return nullptr;
    size_t size = 0, capacity = 4096;
    uint8_t *out = static_cast<uint8_t *>(malloc(capacity));
    if (!out) return nullptr;
    for (;;) {
        if (size == capacity) {
            capacity *= 2;
            uint8_t *grown = static_cast<uint8_t *>(realloc(out, capacity));
            if (!grown) break;
            out = grown;
        }
        ULONG read = 0;
        HRESULT hr = content->Read(out + size, static_cast<ULONG>(capacity - size), &read);
        size += read;
        if (FAILED(hr) || read == 0) break;
    }
    *length = static_cast<int64_t>(size);
    return out;
}

bool own_scheme(dxc_webview *view, const wchar_t *url) {
    if (!url) return false;
    for (int i = 0; i < view->scheme_count; i++) {
        size_t n = wcslen(view->schemes[i]);
        if (_wcsnicmp(url, view->schemes[i], n) == 0 && url[n] == L':') return true;
    }
    return false;
}

void on_resource(dxc_webview *view, ICoreWebView2WebResourceRequestedEventArgs *args) {
    ComPtr<ICoreWebView2WebResourceRequest> request;
    if (FAILED(args->get_Request(&request))) return;
    CoString uri;
    request->get_Uri(uri.put());

    // The document of dxc_webview_load_html with a base URL is answered here, with its html.
    COREWEBVIEW2_WEB_RESOURCE_CONTEXT context = COREWEBVIEW2_WEB_RESOURCE_CONTEXT_ALL;
    args->get_ResourceContext(&context);
    if (view->html && context == COREWEBVIEW2_WEB_RESOURCE_CONTEXT_DOCUMENT) {
        Utf8 html(view->html);
        ComPtr<ICoreWebView2Deferral> deferral;
        args->GetDeferral(&deferral);
        Pending p{0, args, deferral, nullptr};
        free(view->html);
        view->html = nullptr;
        answer(view, &p, 200, "Content-Type: text/html; charset=utf-8",
               reinterpret_cast<const uint8_t *>(html.get()), static_cast<int64_t>(strlen(html.get())));
        return;
    }

    // A load_html base URL of http(s) is filtered for its document only; anything else of
    // that URL goes to the network as usual.
    if (!own_scheme(view, uri.value)) return;
    printf("diag: request context %d\n", static_cast<int>(context));
    if (diag("sync") && context != COREWEBVIEW2_WEB_RESOURCE_CONTEXT_DOCUMENT) {
        Pending now{-1, args, nullptr, nullptr};
        answer(view, &now, 200, "Content-Type: text/plain", reinterpret_cast<const uint8_t *>("body"), 4);
    }

    Pending *p = new (std::nothrow) Pending{next_request_id(), args, nullptr, view->pending};
    if (!p || FAILED(args->GetDeferral(&p->deferral))) {
        delete p;
        return;
    }
    view->pending = p;
    CoString method;
    request->get_Method(method.put());
    Utf8 url(uri.value), verb(method.value), headers(request_headers(request.Get()));
    int64_t length = 0;
    uint8_t *body = request_body(request.Get(), &length);
    dxc_webview_event event{};
    event.kind = DXC_WEBVIEW_RESOURCE;
    event.id = p->id;
    event.url = url.get();
    event.method = verb.get();
    event.headers = headers.get();
    event.body = length > 0 ? body : nullptr;
    event.body_length = length;
    emit(view, event);
    free(body);
}

void listen(dxc_webview *view) {
    ICoreWebView2 *w = view->webview.Get();
    EventRegistrationToken token;

    w->add_NavigationStarting(
        handler<ICoreWebView2NavigationStartingEventHandler, ICoreWebView2 *, ICoreWebView2NavigationStartingEventArgs *>(
            [view](ICoreWebView2 *, ICoreWebView2NavigationStartingEventArgs *args) -> HRESULT {
                CoString uri;
                args->get_Uri(uri.put());
                BOOL user = FALSE;
                args->get_IsUserInitiated(&user);
                Utf8 url(uri.value);
                int32_t allow = view->callbacks.navigation_starting
                    ? view->callbacks.navigation_starting(view->callbacks.user, view->callbacks.tag, url.get(), 1, user ? 1 : 0)
                    : 1;
                if (!allow) {
                    args->put_Cancel(TRUE);
                } else {
                    // The document that was waiting is gone; its requests will not be answered.
                    cancel_pending(view);
                }
                return S_OK;
            }).Get(),
        &token);

    w->add_FrameNavigationStarting(
        handler<ICoreWebView2NavigationStartingEventHandler, ICoreWebView2 *, ICoreWebView2NavigationStartingEventArgs *>(
            [view](ICoreWebView2 *, ICoreWebView2NavigationStartingEventArgs *args) -> HRESULT {
                CoString uri;
                args->get_Uri(uri.put());
                BOOL user = FALSE;
                args->get_IsUserInitiated(&user);
                Utf8 url(uri.value);
                if (view->callbacks.navigation_starting &&
                    !view->callbacks.navigation_starting(view->callbacks.user, view->callbacks.tag, url.get(), 0, user ? 1 : 0)) {
                    args->put_Cancel(TRUE);
                }
                return S_OK;
            }).Get(),
        &token);

    w->add_NavigationCompleted(
        handler<ICoreWebView2NavigationCompletedEventHandler, ICoreWebView2 *, ICoreWebView2NavigationCompletedEventArgs *>(
            [view](ICoreWebView2 *sender, ICoreWebView2NavigationCompletedEventArgs *args) -> HRESULT {
                BOOL success = FALSE;
                args->get_IsSuccess(&success);
                COREWEBVIEW2_WEB_ERROR_STATUS status = COREWEBVIEW2_WEB_ERROR_STATUS_UNKNOWN;
                args->get_WebErrorStatus(&status);
                // A navigation replaced by another one is not a failed load.
                if (!success && status == COREWEBVIEW2_WEB_ERROR_STATUS_OPERATION_CANCELED) return S_OK;
                CoString source;
                sender->get_Source(source.put());
                Utf8 url(source.value);
                emit_simple(view, DXC_WEBVIEW_LOAD_FINISHED, url.get(), nullptr, success ? 1 : 0);
                return S_OK;
            }).Get(),
        &token);

    w->add_NewWindowRequested(
        handler<ICoreWebView2NewWindowRequestedEventHandler, ICoreWebView2 *, ICoreWebView2NewWindowRequestedEventArgs *>(
            [view](ICoreWebView2 *, ICoreWebView2NewWindowRequestedEventArgs *args) -> HRESULT {
                args->put_Handled(TRUE);  // no window opens
                CoString uri;
                args->get_Uri(uri.put());
                Utf8 url(uri.value);
                emit_simple(view, DXC_WEBVIEW_NEW_WINDOW, url.get(), nullptr, 0);
                return S_OK;
            }).Get(),
        &token);

    w->add_DocumentTitleChanged(
        handler<ICoreWebView2DocumentTitleChangedEventHandler, ICoreWebView2 *, IUnknown *>(
            [view](ICoreWebView2 *sender, IUnknown *) -> HRESULT {
                CoString title;
                sender->get_DocumentTitle(title.put());
                Utf8 text(title.value);
                emit_simple(view, DXC_WEBVIEW_TITLE_CHANGED, nullptr, text.get(), 0);
                return S_OK;
            }).Get(),
        &token);

    // window.chrome.webview.postMessage reaches this from the top-level document only.
    w->add_WebMessageReceived(
        handler<ICoreWebView2WebMessageReceivedEventHandler, ICoreWebView2 *, ICoreWebView2WebMessageReceivedEventArgs *>(
            [view](ICoreWebView2 *, ICoreWebView2WebMessageReceivedEventArgs *args) -> HRESULT {
                CoString message, source;
                if (FAILED(args->TryGetWebMessageAsString(message.put()))) return S_OK;
                args->get_Source(source.put());
                Utf8 text(message.value), url(source.value);
                emit_simple(view, DXC_WEBVIEW_BRIDGE, url.get(), text.get(), 0);
                return S_OK;
            }).Get(),
        &token);

    w->add_ProcessFailed(
        handler<ICoreWebView2ProcessFailedEventHandler, ICoreWebView2 *, ICoreWebView2ProcessFailedEventArgs *>(
            [view](ICoreWebView2 *, ICoreWebView2ProcessFailedEventArgs *args) -> HRESULT {
                COREWEBVIEW2_PROCESS_FAILED_KIND kind = COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED;
                args->get_ProcessFailedKind(&kind);
                // Only the kinds that take the page with them: an iframe's render process and the
                // GPU, utility and sandbox helper processes are restarted by WebView2 with the
                // page still showing, so they leave the view Ready (webview-host.md §4.1).
                const char *text = nullptr;
                switch (kind) {
                    case COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED: text = "the browser process ended"; break;
                    case COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_EXITED: text = "the web content process ended"; break;
                    case COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_UNRESPONSIVE: text = "the web content process stopped answering"; break;
                    default: break;
                }
                if (text) emit_simple(view, DXC_WEBVIEW_PROCESS_GONE, nullptr, text, 0);
                return S_OK;
            }).Get(),
        &token);

    w->add_WebResourceRequested(
        handler<ICoreWebView2WebResourceRequestedEventHandler, ICoreWebView2 *, ICoreWebView2WebResourceRequestedEventArgs *>(
            [view](ICoreWebView2 *, ICoreWebView2WebResourceRequestedEventArgs *args) -> HRESULT {
                on_resource(view, args);
                return S_OK;
            }).Get(),
        &token);
    // What the browser's network log and console say, by name.
    const wchar_t *const watched[] = {L"Network.requestWillBeSent", L"Network.responseReceived", L"Network.loadingFinished",
                                      L"Network.loadingFailed", L"Log.entryAdded", L"Runtime.consoleAPICalled"};
    for (const wchar_t *name : watched) {
        ComPtr<ICoreWebView2DevToolsProtocolEventReceiver> receiver;
        if (FAILED(w->GetDevToolsProtocolEventReceiver(name, &receiver))) continue;
        receiver->add_DevToolsProtocolEventReceived(
            handler<ICoreWebView2DevToolsProtocolEventReceivedEventHandler, ICoreWebView2 *, ICoreWebView2DevToolsProtocolEventReceivedEventArgs *>(
                [name](ICoreWebView2 *, ICoreWebView2DevToolsProtocolEventReceivedEventArgs *event) -> HRESULT {
                    CoString json;
                    event->get_ParameterObjectAsJson(json.put());
                    Utf8 method(name), text(json.value);
                    printf("diag: %s %.900s\n", method.get(), text.get());
                    return S_OK;
                }).Get(),
            &token);
    }
    w->CallDevToolsProtocolMethod(L"Network.enable", L"{}", nullptr);
    w->CallDevToolsProtocolMethod(L"Log.enable", L"{}", nullptr);
    for (int i = 0; i < view->scheme_count; i++) {
        size_t n = wcslen(view->schemes[i]) + 4;
        wchar_t *filter = static_cast<wchar_t *>(malloc(sizeof(wchar_t) * n));
        if (!filter) continue;
        wsprintfW(filter, L"%s:*", view->schemes[i]);
        w->AddWebResourceRequestedFilter(filter, COREWEBVIEW2_WEB_RESOURCE_CONTEXT_ALL);
        free(filter);
    }
}

void controller_ready(dxc_webview *view, ICoreWebView2Controller *controller) {
    view->controller = controller;
    controller->get_CoreWebView2(&view->webview);
    RECT bounds;
    GetClientRect(view->host, &bounds);
    controller->put_Bounds(bounds);
    controller->put_IsVisible(TRUE);

    ComPtr<ICoreWebView2Settings> settings;
    if (SUCCEEDED(view->webview->get_Settings(&settings))) {
        settings->put_AreDevToolsEnabled(view->dev_tools ? TRUE : FALSE);
        settings->put_IsStatusBarEnabled(FALSE);
        settings->put_AreHostObjectsAllowed(FALSE);
        settings->put_IsWebMessageEnabled(TRUE);
        ComPtr<ICoreWebView2Settings2> settings2;
        if (view->user_agent_suffix && SUCCEEDED(settings.As(&settings2))) {
            CoString agent;
            if (SUCCEEDED(settings2->get_UserAgent(agent.put())) && agent.value) {
                size_t n = wcslen(agent.value) + wcslen(view->user_agent_suffix) + 2;
                wchar_t *joined = static_cast<wchar_t *>(malloc(sizeof(wchar_t) * n));
                if (joined) {
                    wsprintfW(joined, L"%s %s", agent.value, view->user_agent_suffix);
                    settings2->put_UserAgent(joined);
                    free(joined);
                }
            }
        }
    }
    for (int i = 0; i < view->script_count; i++) {
        view->webview->AddScriptToExecuteOnDocumentCreated(view->scripts[i], nullptr);
    }
    listen(view);

    dxc_webview_event event{};
    event.kind = DXC_WEBVIEW_READY;
    event.handle = reinterpret_cast<int64_t>(view->host);
    event.success = 1;
    emit(view, event);
}

void environment_ready(dxc_webview *view, ICoreWebView2Environment *environment) {
    view->environment = environment;
    retain(view);
    HRESULT hr = environment->CreateCoreWebView2Controller(
        view->host,
        handler<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler, HRESULT, ICoreWebView2Controller *>(
            [view](HRESULT result, ICoreWebView2Controller *controller) -> HRESULT {
                if (!view->dead) {
                    if (SUCCEEDED(result) && controller) controller_ready(view, controller);
                    else fail_creation(view, "WebView2 could not make its controller", result);
                }
                release(view);
                return S_OK;
            }).Get());
    if (FAILED(hr)) {
        release(view);
        fail_creation(view, "WebView2 could not make its controller", hr);
    }
}

LRESULT CALLBACK host_proc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    dxc_webview *view = reinterpret_cast<dxc_webview *>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    switch (message) {
        case WM_SIZE:
            if (view && view->controller) {
                RECT bounds;
                GetClientRect(hwnd, &bounds);
                view->controller->put_Bounds(bounds);
            }
            return 0;
        case WM_SETFOCUS:
            if (view && view->controller) view->controller->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
            return 0;
        case WM_ERASEBKGND:
            return 1;
        default:
            break;
    }
    if (message == WM_DXC_WEBVIEW_FAILED) {
        if (view && view->failure) {
            dxc_webview_event event{};
            event.kind = DXC_WEBVIEW_FAILED;
            event.text = view->failure;
            emit(view, event);
        }
        return 0;
    }
    if (message == WM_DXC_WEBVIEW_ANSWER) {
        Answer *a = reinterpret_cast<Answer *>(lparam);
        if (view && !view->dead) deliver(view, a);
        free_answer(a);
        return 0;
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

bool register_host_class() {
    static bool done = false;
    if (done) return true;
    WNDCLASSEXW wc{};
    wc.cbSize = sizeof(wc);
    wc.lpfnWndProc = host_proc;
    wc.hInstance = GetModuleHandleW(nullptr);
    wc.hCursor = LoadCursorW(nullptr, MAKEINTRESOURCEW(32512));  // IDC_ARROW
    wc.lpszClassName = HOST_CLASS;
    done = RegisterClassExW(&wc) != 0 || GetLastError() == ERROR_CLASS_ALREADY_EXISTS;
    return done;
}

wchar_t **wide_list(const char *const *items, int count) {
    if (count <= 0 || !items) return nullptr;
    wchar_t **out = static_cast<wchar_t **>(calloc(static_cast<size_t>(count), sizeof(wchar_t *)));
    if (!out) return nullptr;
    for (int i = 0; i < count; i++) out[i] = wide(items[i]);
    return out;
}

// The folder WebView2 keeps its data in when the caller names none: one per process, under
// %TEMP%, so two views of one run share it and two runs do not.
// The profile of a view that names none: one per process and set of custom schemes. WebView2 lets
// environments share a profile folder only with the same options, and the schemes are options:
// a second view with other schemes on the same folder fails to make its controller with
// 0x8007139F (fork-train-24, the probe's two views). Views with the same schemes share it, and
// with it one browser process. The set is hashed without regard to order.
wchar_t *temporary_profile(wchar_t **schemes, int count) {
    wchar_t temp[MAX_PATH];
    DWORD n = GetTempPathW(MAX_PATH, temp);
    if (n == 0 || n >= MAX_PATH - 48) return nullptr;
    unsigned long options = 0;
    for (int i = 0; i < count; i++) {
        unsigned long h = 2166136261ul;
        for (const wchar_t *c = schemes[i]; c && *c; c++) h = (h ^ static_cast<unsigned long>(*c)) * 16777619ul;
        options ^= h;
    }
    wchar_t *out = static_cast<wchar_t *>(malloc(sizeof(wchar_t) * MAX_PATH));
    if (out) wsprintfW(out, L"%sdxc-webview-%lu-%08lx", temp, GetCurrentProcessId(), options);
    return out;
}

void make_live(dxc_webview *view, bool alive) {
    AcquireSRWLockExclusive(&live_lock);
    if (alive) {
        if (live_count < static_cast<int>(sizeof(live) / sizeof(live[0]))) live[live_count++] = view;
    } else {
        for (int i = 0; i < live_count; i++) {
            if (live[i] == view) {
                live[i] = live[--live_count];
                break;
            }
        }
    }
    ReleaseSRWLockExclusive(&live_lock);
}

// Posts `answer` to the view's host if the view still lives; frees it otherwise.
void post_answer(dxc_webview *view, Answer *a) {
    bool posted = false;
    AcquireSRWLockShared(&live_lock);
    for (int i = 0; i < live_count; i++) {
        if (live[i] == view) {
            posted = PostMessageW(view->host, WM_DXC_WEBVIEW_ANSWER, 0, reinterpret_cast<LPARAM>(a)) != 0;
            break;
        }
    }
    ReleaseSRWLockShared(&live_lock);
    if (!posted) free_answer(a);
}


// The whole of the regular file at `path` (UTF-8), malloc'd, its size in `*length`; nullptr for
// anything else. A folder does not open without FILE_FLAG_BACKUP_SEMANTICS, and a device (CON,
// NUL, a pipe) is refused by its type.
uint8_t *read_regular_file(const char *path, int64_t *length) {
    if (!path) return nullptr;
    wchar_t *w = wide(path);
    if (!w) return nullptr;
    HANDLE file = CreateFileW(w, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, nullptr,
                              OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    free(w);
    if (file == INVALID_HANDLE_VALUE) return nullptr;
    LARGE_INTEGER size;
    if (GetFileType(file) != FILE_TYPE_DISK || !GetFileSizeEx(file, &size) || size.QuadPart < 0 ||
        static_cast<unsigned long long>(size.QuadPart) > static_cast<unsigned long long>(SIZE_MAX)) {
        CloseHandle(file);
        return nullptr;
    }
    size_t total = static_cast<size_t>(size.QuadPart);
    uint8_t *data = static_cast<uint8_t *>(malloc(total > 0 ? total : 1));
    if (!data) {
        CloseHandle(file);
        return nullptr;
    }
    size_t got = 0;
    while (got < total) {
        DWORD chunk = total - got > 0x40000000 ? 0x40000000 : static_cast<DWORD>(total - got);
        DWORD n = 0;
        if (!ReadFile(file, data + got, chunk, &n, nullptr)) {
            free(data);
            CloseHandle(file);
            return nullptr;
        }
        if (n == 0) break;  // the file shrank meanwhile: what is there
        got += n;
    }
    CloseHandle(file);
    *length = static_cast<int64_t>(got);
    return data;
}

}  // namespace

extern "C" {

int32_t dxc_webview_available(char *text, int32_t capacity) {
    CoString version;
    HRESULT hr = GetAvailableCoreWebView2BrowserVersionString(nullptr, version.put());
    char line[256];
    int32_t ok = SUCCEEDED(hr) && version.value ? 1 : 0;
    if (ok) {
        Utf8 v(version.value);
        lstrcpynA(line, v.get(), sizeof(line));
    } else {
        wsprintfA(line, "the WebView2 runtime is not installed (0x%08lX)", static_cast<unsigned long>(hr));
    }
    if (text && capacity > 0) lstrcpynA(text, line, capacity);
    return ok;
}

dxc_webview *dxc_webview_create(int64_t parent, const dxc_webview_config *config,
                                const dxc_webview_callbacks *callbacks) {
    HWND owner = reinterpret_cast<HWND>(parent);
    if (!IsWindow(owner) || !callbacks || !register_host_class()) return nullptr;
    dxc_webview *view = new (std::nothrow) dxc_webview();
    if (!view) return nullptr;
    view->callbacks = *callbacks;
    if (config) {
        view->profile = wide(config->profile_directory);
        view->scheme_count = config->scheme_count > 0 ? config->scheme_count : 0;
        view->schemes = wide_list(config->schemes, view->scheme_count);
        view->script_count = config->script_count > 0 ? config->script_count : 0;
        view->scripts = wide_list(config->scripts, view->script_count);
        view->dev_tools = config->dev_tools != 0;
        view->user_agent_suffix = wide(config->user_agent_suffix);
        view->runtime_directory = wide(config->runtime_directory);
    }
    if (!view->profile) view->profile = temporary_profile(view->schemes, view->scheme_count);

    view->host = CreateWindowExW(0, HOST_CLASS, L"", WS_CHILD | WS_CLIPCHILDREN | WS_CLIPSIBLINGS, 0, 0, 0, 0,
                                 owner, nullptr, GetModuleHandleW(nullptr), nullptr);
    if (!view->host) {
        release(view);
        return nullptr;
    }
    SetWindowLongPtrW(view->host, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(view));
    make_live(view, true);

    // The window's thread is a single-threaded apartment already (OLE drag and drop); this
    // only makes sure, and changes nothing if it is.
    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

    auto options = Microsoft::WRL::Make<CoreWebView2EnvironmentOptions>();
    ComPtr<ICoreWebView2EnvironmentOptions4> options4;
    ComPtr<ICoreWebView2CustomSchemeRegistration> *registrations = nullptr;
    ICoreWebView2CustomSchemeRegistration **raw = nullptr;
    if (options && view->scheme_count > 0 && SUCCEEDED(options.As(&options4))) {
        registrations = new (std::nothrow) ComPtr<ICoreWebView2CustomSchemeRegistration>[view->scheme_count];
        raw = new (std::nothrow) ICoreWebView2CustomSchemeRegistration *[view->scheme_count];
        if (registrations && raw) {
            for (int i = 0; i < view->scheme_count; i++) {
                auto registration = Microsoft::WRL::Make<CoreWebView2CustomSchemeRegistration>(view->schemes[i]);
                registration->put_TreatAsSecure(TRUE);
                registration->put_HasAuthorityComponent(TRUE);
                if (diag("origins")) {
                    LPCWSTR any[] = {L"*"};
                    printf("diag: allowed origins 0x%08lx\n", static_cast<unsigned long>(registration->SetAllowedOrigins(1, any)));
                }
                registrations[i] = registration;
                raw[i] = registrations[i].Get();
            }
            options4->SetCustomSchemeRegistrations(static_cast<UINT32>(view->scheme_count), raw);
        }
    }

    retain(view);
    HRESULT hr = CreateCoreWebView2EnvironmentWithOptions(
        view->runtime_directory, view->profile, options.Get(),
        handler<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler, HRESULT, ICoreWebView2Environment *>(
            [view](HRESULT result, ICoreWebView2Environment *environment) -> HRESULT {
                if (!view->dead) {
                    if (SUCCEEDED(result) && environment) environment_ready(view, environment);
                    else fail_creation(view, "WebView2 could not start (is its runtime installed?)", result);
                }
                release(view);
                return S_OK;
            }).Get());
    delete[] raw;
    delete[] registrations;
    if (FAILED(hr)) {
        // Reported later, never from inside create.
        release(view);
        char text[160];
        wsprintfA(text, "WebView2 could not start (is its runtime installed?) (0x%08lX)", static_cast<unsigned long>(hr));
        view->failure = copy(text);
        PostMessageW(view->host, WM_DXC_WEBVIEW_FAILED, 0, 0);
    }
    return view;
}

void dxc_webview_navigate(dxc_webview *view, const char *url) {
    if (!view || view->dead || !view->webview) return;
    wchar_t *w = wide(url);
    HRESULT hr = w ? view->webview->Navigate(w) : E_OUTOFMEMORY;
    free(w);
    if (FAILED(hr)) emit_simple(view, DXC_WEBVIEW_LOAD_FINISHED, url, nullptr, 0);
}

void dxc_webview_load_html(dxc_webview *view, const char *html, const char *base_url) {
    if (!view || view->dead || !view->webview) return;
    wchar_t *page = wide(html ? html : "");
    if (!page) return;
    if (!base_url) {
        // about:blank's origin: a page with no base URL has no bridge (§6.6).
        view->webview->NavigateToString(page);
        free(page);
        return;
    }
    // WebView2 loads a string only as about:blank. With a base URL the page is loaded from that
    // URL, and its document request is answered with the html (on_resource).
    free(view->html);
    view->html = page;
    wchar_t *url = wide(base_url);
    if (!url) return;
    if (!own_scheme(view, url)) {
        view->webview->AddWebResourceRequestedFilter(url, COREWEBVIEW2_WEB_RESOURCE_CONTEXT_DOCUMENT);
    }
    if (FAILED(view->webview->Navigate(url))) {
        free(view->html);
        view->html = nullptr;
        emit_simple(view, DXC_WEBVIEW_LOAD_FINISHED, base_url, nullptr, 0);
    }
    free(url);
}

void dxc_webview_reload(dxc_webview *view) {
    if (view && !view->dead && view->webview) view->webview->Reload();
}

void dxc_webview_stop(dxc_webview *view) {
    if (view && !view->dead && view->webview) view->webview->Stop();
}

void dxc_webview_go_back(dxc_webview *view) {
    if (view && !view->dead && view->webview) view->webview->GoBack();
}

void dxc_webview_go_forward(dxc_webview *view) {
    if (view && !view->dead && view->webview) view->webview->GoForward();
}

int32_t dxc_webview_source(dxc_webview *view, char *text, int32_t capacity) {
    if (!view || view->dead || !view->webview || !text || capacity <= 0) return 0;
    CoString source;
    if (FAILED(view->webview->get_Source(source.put())) || !source.value || !source.value[0]) return 0;
    Utf8 url(source.value);
    lstrcpynA(text, url.get(), capacity);
    return 1;
}

void dxc_webview_evaluate(dxc_webview *view, const char *script, int64_t id) {
    if (!view || view->dead || !view->webview) return;
    wchar_t *w = wide(script);
    if (!w) return;
    ComPtr<ICoreWebView2_21> with_result;
    if (id != 0 && SUCCEEDED(view->webview.As(&with_result))) {
        // The result and, unlike ExecuteScript, a thrown error.
        retain(view);
        HRESULT hr = with_result->ExecuteScriptWithResult(
            w, handler<ICoreWebView2ExecuteScriptWithResultCompletedHandler, HRESULT, ICoreWebView2ExecuteScriptResult *>(
                   [view, id](HRESULT result, ICoreWebView2ExecuteScriptResult *value) -> HRESULT {
                       dxc_webview_event event{};
                       event.kind = DXC_WEBVIEW_SCRIPT_RESULT;
                       event.id = id;
                       BOOL succeeded = FALSE;
                       if (SUCCEEDED(result) && value) value->get_Succeeded(&succeeded);
                       CoString json;
                       if (succeeded) {
                           value->get_ResultAsJson(json.put());
                       } else if (value) {
                           ComPtr<ICoreWebView2ScriptException> exception;
                           if (SUCCEEDED(value->get_Exception(&exception)) && exception) exception->get_Message(json.put());
                       }
                       Utf8 text(json.value);
                       event.success = succeeded ? 1 : 0;
                       event.text = succeeded || json.value ? text.get() : "the script did not run";
                       emit(view, event);
                       release(view);
                       return S_OK;
                   }).Get());
        if (FAILED(hr)) release(view);
        free(w);
        return;
    }
    retain(view);
    HRESULT hr = view->webview->ExecuteScript(
        w, handler<ICoreWebView2ExecuteScriptCompletedHandler, HRESULT, LPCWSTR>(
               [view, id](HRESULT result, LPCWSTR json) -> HRESULT {
                   if (id != 0) {
                       Utf8 text(json);
                       dxc_webview_event event{};
                       event.kind = DXC_WEBVIEW_SCRIPT_RESULT;
                       event.id = id;
                       event.success = SUCCEEDED(result) ? 1 : 0;
                       event.text = SUCCEEDED(result) ? text.get() : "the script did not run";
                       emit(view, event);
                   }
                   release(view);
                   return S_OK;
               }).Get());
    if (FAILED(hr)) release(view);
    free(w);
}

void dxc_webview_set_zoom(dxc_webview *view, double factor) {
    if (view && !view->dead && view->controller) view->controller->put_ZoomFactor(factor);
}

void dxc_webview_focus(dxc_webview *view, int32_t direction) {
    if (!view || view->dead || !view->controller) return;
    COREWEBVIEW2_MOVE_FOCUS_REASON reason = COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC;
    if (direction == 1) reason = COREWEBVIEW2_MOVE_FOCUS_REASON_NEXT;
    if (direction == 2) reason = COREWEBVIEW2_MOVE_FOCUS_REASON_PREVIOUS;
    view->controller->MoveFocus(reason);
}

void dxc_webview_respond(dxc_webview *view, int64_t id, int32_t status, const char *headers, const uint8_t *body,
                         int64_t body_length) {
    if (!view) return;
    Answer *a = static_cast<Answer *>(calloc(1, sizeof(Answer)));
    if (!a) return;
    a->id = id;
    a->status = status;
    a->headers = copy(headers ? headers : "");
    if (body && body_length > 0) {
        a->body = static_cast<uint8_t *>(malloc(static_cast<size_t>(body_length)));
        if (a->body) {
            memcpy(a->body, body, static_cast<size_t>(body_length));
            a->body_length = body_length;
        }
    }
    post_answer(view, a);
}

void dxc_webview_fail(dxc_webview *view, int64_t id) {
    if (!view) return;
    Answer *a = static_cast<Answer *>(calloc(1, sizeof(Answer)));
    if (!a) return;
    a->id = id;
    a->failed = 1;
    post_answer(view, a);
}

void dxc_webview_respond_file(dxc_webview *view, int64_t id, int32_t status, const char *headers,
                              const char *path) {
    int64_t length = 0;
    uint8_t *data = read_regular_file(path, &length);
    if (!data) {
        dxc_webview_respond(view, id, 404, "", nullptr, 0);
        return;
    }
    dxc_webview_respond(view, id, status, headers, data, length);
    free(data);
}

// The window's message loop runs WebView2: nothing of its own to pump or wait on.
void dxc_webview_pump(void) {}

int32_t dxc_webview_poll_fds(int32_t *fds, int32_t capacity, int32_t *timeout) {
    (void)fds;
    (void)capacity;
    if (timeout) *timeout = -1;
    return 0;
}

void dxc_webview_destroy(dxc_webview *view) {
    if (!view || view->dead) return;
    make_live(view, false);
    cancel_pending(view);
    view->dead = true;
    if (view->controller) view->controller->Close();
    view->webview.Reset();
    view->controller.Reset();
    view->environment.Reset();
    // Answers posted before the view left the live list, and never delivered.
    MSG message;
    while (PeekMessageW(&message, view->host, WM_DXC_WEBVIEW_ANSWER, WM_DXC_WEBVIEW_ANSWER, PM_REMOVE)) {
        free_answer(reinterpret_cast<Answer *>(message.lParam));
    }
    SetWindowLongPtrW(view->host, GWLP_USERDATA, 0);
    DestroyWindow(view->host);
    view->host = nullptr;
    release(view);
}

}  // extern "C"
