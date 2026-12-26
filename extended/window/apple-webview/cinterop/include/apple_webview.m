// The OS webview host on macOS and iOS: WKWebView (extended/window/docs/webview-host.md §6.1,
// §6.5). The surface is dxc_webview.h.
//
// One file for both paths and both systems: the Kotlin/Native klib compiles it through cinterop
// (../applewebview.def) for macosArm64, iosArm64 and iosSimulatorArm64, and the native image's
// build compiles it with clang -fobjc-arc for macOS. Everything runs on the main thread, which
// pumps every window on both systems; an answer from another thread is carried there.
//
// WebKit is not linked (#384, compose-rust #1127 NFR-2): an application that shows no web
// content must not load it. The first dxc_webview_create opens it with dlopen; its classes are
// looked up by name with NSClassFromString (DXC_WK). WebKit.h is imported for its declarations
// only: nothing here names a WebKit class or symbol the linker would have to find. The
// protocols DxcWebView adopts are not imports either, as the compiler emits a copy of each into
// this object, which the runtime takes for WebKit's own once WebKit is loaded. The workflow
// extended-window-macos.yml checks the object with nm -u and a binary linking it with otool -L.

#import <Foundation/Foundation.h>
#import <WebKit/WebKit.h>
#import <CommonCrypto/CommonDigest.h>
#include <TargetConditionals.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <unistd.h>
#if TARGET_OS_OSX
#import <AppKit/AppKit.h>
#else
#import <UIKit/UIKit.h>
#endif

#include "dxc_webview.h"

@class DxcWebView;

#define DXC_WEBKIT_PATH "/System/Library/Frameworks/WebKit.framework/WebKit"

// Why WebKit could not be loaded; nil while it was not tried or it loaded.
static NSString *dxc_webkit_error;

/** Opens WebKit once, the first time a host is made; YES when its classes are there. */
static BOOL dxc_load_webkit(void) {
    static dispatch_once_t once;
    static BOOL loaded;
    dispatch_once(&once, ^{
        void *handle = dlopen(DXC_WEBKIT_PATH, RTLD_NOW | RTLD_LOCAL);
        if (handle == NULL) {
            const char *why = dlerror();
            dxc_webkit_error = [NSString stringWithFormat:@"WebKit could not be loaded from %s: %s", DXC_WEBKIT_PATH,
                                                          why != NULL ? why : "no reason given"];
        } else if (NSClassFromString(@"WKWebView") == nil) {
            dxc_webkit_error = @"WebKit was loaded but has no WKWebView class";
        } else {
            loaded = YES;
        }
    });
    return loaded;
}

// A WebKit class by name, after dxc_load_webkit: never a reference the linker resolves.
#define DXC_WK(name) NSClassFromString(@#name)

// The views alive now. Touched on the main thread only, so an answer carried there, or a script
// that finishes after its view went, looks its view up here before touching it.
static void *dxc_live[64];
static int dxc_live_count;

static BOOL dxc_is_live(void *view) {
    for (int i = 0; i < dxc_live_count; i++) {
        if (dxc_live[i] == view) return YES;
    }
    return NO;
}

static void dxc_make_live(void *view, BOOL alive) {
    if (alive) {
        if (dxc_live_count < (int)(sizeof dxc_live / sizeof dxc_live[0])) dxc_live[dxc_live_count++] = view;
        return;
    }
    for (int i = 0; i < dxc_live_count; i++) {
        if (dxc_live[i] == view) {
            dxc_live[i] = dxc_live[--dxc_live_count];
            return;
        }
    }
}

static int64_t dxc_next_request_id(void) {
    static int64_t last;
    return __atomic_add_fetch(&last, 1, __ATOMIC_SEQ_CST);
}

static void dxc_on_main(dispatch_block_t block) {
    if (NSThread.isMainThread) block();
    else dispatch_async(dispatch_get_main_queue(), block);
}

/** `protocol://host[:port]` of [origin], the form the Kotlin side reads origins in. */
static NSString *dxc_origin_url(WKSecurityOrigin *origin) {
    if (origin.port != 0) return [NSString stringWithFormat:@"%@://%@:%ld", origin.protocol, origin.host, (long)origin.port];
    return [NSString stringWithFormat:@"%@://%@", origin.protocol, origin.host];
}

/** A name-based UUID (version 8, RFC 9562) from the SHA-256 of [name]. */
static NSUUID *dxc_uuid_of(NSString *name) {
    NSData *bytes = [name dataUsingEncoding:NSUTF8StringEncoding];
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256(bytes.bytes, (CC_LONG)bytes.length, digest);
    digest[6] = (unsigned char)((digest[6] & 0x0f) | 0x80);
    digest[8] = (unsigned char)((digest[8] & 0x3f) | 0x80);
    return [[NSUUID alloc] initWithUUIDBytes:digest];
}

/**
 * The website data store of [directory]: one of its own where the system has them (macOS 14,
 * iOS 17), named by a UUID made from the directory, so the same directory finds the same
 * cookies next run; before those every named profile shares the application's default store.
 */
static WKWebsiteDataStore *dxc_data_store(const char *directory) {
    if (directory == NULL) return [DXC_WK(WKWebsiteDataStore) nonPersistentDataStore];
    if (@available(macOS 14.0, iOS 17.0, *)) {
        return [DXC_WK(WKWebsiteDataStore) dataStoreForIdentifier:dxc_uuid_of(@(directory))];
    }
    return [DXC_WK(WKWebsiteDataStore) defaultDataStore];
}

@interface DxcWebView : NSObject <WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler, WKURLSchemeHandler>
@property(nonatomic) dxc_webview_callbacks callbacks;
@property(nonatomic) BOOL dead;
@property(nonatomic, strong) WKWebView *webView;
// The custom-scheme requests still waiting for an answer, by id.
@property(nonatomic, strong) NSMutableDictionary<NSNumber *, id<WKURLSchemeTask>> *pending;
@end

@implementation DxcWebView

- (void)emit:(dxc_webview_event *)event {
    if (self.dead || self.callbacks.event == NULL) return;
    event->tag = self.callbacks.tag;
    self.callbacks.event(self.callbacks.user, event);
}

- (void)emitKind:(int32_t)kind url:(NSString *)url text:(NSString *)text success:(int32_t)success {
    dxc_webview_event event;
    memset(&event, 0, sizeof event);
    event.kind = kind;
    event.url = url.UTF8String;
    event.text = text.UTF8String;
    event.success = success;
    [self emit:&event];
}

// Every request still waiting is let go (answered as an error) and reported.
- (void)cancelPending {
    NSDictionary<NSNumber *, id<WKURLSchemeTask>> *waiting = [self.pending copy];
    [self.pending removeAllObjects];
    for (NSNumber *id_ in waiting) {
        dxc_webview_event event;
        memset(&event, 0, sizeof event);
        event.kind = DXC_WEBVIEW_RESOURCE_CANCELLED;
        event.id = id_.longLongValue;
        [self emit:&event];
    }
}

// MARK: navigation

- (void)webView:(WKWebView *)webView
    decidePolicyForNavigationAction:(WKNavigationAction *)action
                    decisionHandler:(void (^)(WKNavigationActionPolicy))decisionHandler {
    // No target frame: a new window (target=_blank). WebKit goes on to the UI delegate, which
    // reports it and opens nothing.
    if (action.targetFrame == nil) {
        decisionHandler(WKNavigationActionPolicyAllow);
        return;
    }
    BOOL user = action.navigationType == WKNavigationTypeLinkActivated ||
        action.navigationType == WKNavigationTypeFormSubmitted;
    const char *url = action.request.URL.absoluteString.UTF8String;
    int32_t allow = self.dead || self.callbacks.navigation_starting == NULL ||
        self.callbacks.navigation_starting(self.callbacks.user, self.callbacks.tag, url != NULL ? url : "",
                                           action.targetFrame.mainFrame ? 1 : 0, user ? 1 : 0);
    if (allow && action.targetFrame.mainFrame) {
        // The document that was waiting is gone; its requests will not be answered.
        [self cancelPending];
    }
    decisionHandler(allow ? WKNavigationActionPolicyAllow : WKNavigationActionPolicyCancel);
}

- (void)webView:(WKWebView *)webView didFinishNavigation:(WKNavigation *)navigation {
    [self emitKind:DXC_WEBVIEW_LOAD_FINISHED url:webView.URL.absoluteString ?: @"" text:nil success:1];
}

- (void)failed:(WKWebView *)webView error:(NSError *)error {
    // A navigation replaced by another one is not a failed load.
    if ([error.domain isEqualToString:NSURLErrorDomain] && error.code == NSURLErrorCancelled) return;
    NSURL *failing = error.userInfo[NSURLErrorFailingURLErrorKey];
    NSString *url = failing.absoluteString ?: webView.URL.absoluteString ?: @"";
    [self emitKind:DXC_WEBVIEW_LOAD_FINISHED url:url text:nil success:0];
}

- (void)webView:(WKWebView *)webView didFailNavigation:(WKNavigation *)navigation withError:(NSError *)error {
    [self failed:webView error:error];
}

- (void)webView:(WKWebView *)webView didFailProvisionalNavigation:(WKNavigation *)navigation withError:(NSError *)error {
    [self failed:webView error:error];
}

- (void)webViewWebContentProcessDidTerminate:(WKWebView *)webView {
    [self emitKind:DXC_WEBVIEW_PROCESS_GONE url:nil text:@"the web content process ended" success:0];
}

- (WKWebView *)webView:(WKWebView *)webView
    createWebViewWithConfiguration:(WKWebViewConfiguration *)configuration
               forNavigationAction:(WKNavigationAction *)action
                    windowFeatures:(WKWindowFeatures *)windowFeatures {
    [self emitKind:DXC_WEBVIEW_NEW_WINDOW url:action.request.URL.absoluteString ?: @"" text:nil success:0];
    return nil;
}

- (void)observeValueForKeyPath:(NSString *)keyPath
                      ofObject:(id)object
                        change:(NSDictionary *)change
                       context:(void *)context {
    [self emitKind:DXC_WEBVIEW_TITLE_CHANGED url:nil text:self.webView.title ?: @"" success:0];
}

// MARK: the bridge

// window.webkit.messageHandlers.darkpyonix.postMessage(s), from the page's bridge script; only
// the main frame's, with the origin it came from.
- (void)userContentController:(WKUserContentController *)controller didReceiveScriptMessage:(WKScriptMessage *)message {
    if (!message.frameInfo.mainFrame || ![message.body isKindOfClass:NSString.class]) return;
    [self emitKind:DXC_WEBVIEW_BRIDGE url:dxc_origin_url(message.frameInfo.securityOrigin) text:message.body success:0];
}

// MARK: custom schemes

- (void)webView:(WKWebView *)webView startURLSchemeTask:(id<WKURLSchemeTask>)task {
    int64_t id_ = dxc_next_request_id();
    self.pending[@(id_)] = task;
    NSURLRequest *request = task.request;
    NSMutableString *headers = [NSMutableString string];
    [request.allHTTPHeaderFields enumerateKeysAndObjectsUsingBlock:^(NSString *name, NSString *value, BOOL *stop) {
        [headers appendFormat:@"%@%@: %@", headers.length ? @"\n" : @"", name, value];
    }];
    NSData *body = request.HTTPBody;
    dxc_webview_event event;
    memset(&event, 0, sizeof event);
    event.kind = DXC_WEBVIEW_RESOURCE;
    event.id = id_;
    event.url = request.URL.absoluteString.UTF8String;
    event.method = (request.HTTPMethod ?: @"GET").UTF8String;
    event.headers = headers.UTF8String;
    event.body = body.length > 0 ? body.bytes : NULL;
    event.body_length = (int64_t)body.length;
    [self emit:&event];
}

- (void)webView:(WKWebView *)webView stopURLSchemeTask:(id<WKURLSchemeTask>)task {
    NSArray<NSNumber *> *ids = [self.pending allKeysForObject:task];
    for (NSNumber *id_ in ids) {
        [self.pending removeObjectForKey:id_];
        dxc_webview_event event;
        memset(&event, 0, sizeof event);
        event.kind = DXC_WEBVIEW_RESOURCE_CANCELLED;
        event.id = id_.longLongValue;
        [self emit:&event];
    }
}

- (void)answer:(int64_t)id_ failed:(BOOL)failed status:(int32_t)status headers:(NSString *)headers body:(NSData *)body {
    id<WKURLSchemeTask> task = self.pending[@(id_)];
    if (task == nil) return;  // cancelled, or answered already
    [self.pending removeObjectForKey:@(id_)];
    if (failed) {
        [task didFailWithError:[NSError errorWithDomain:NSURLErrorDomain code:NSURLErrorNetworkConnectionLost userInfo:nil]];
    } else {
        NSMutableDictionary<NSString *, NSString *> *fields = [NSMutableDictionary dictionary];
        for (NSString *line in [headers componentsSeparatedByString:@"\n"]) {
            NSRange colon = [line rangeOfString:@":"];
            if (colon.location == NSNotFound || colon.location == 0) continue;
            NSString *name = [line substringToIndex:colon.location];
            NSString *value = [[line substringFromIndex:colon.location + 1]
                stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceCharacterSet];
            fields[name] = value;
        }
        NSHTTPURLResponse *response = [[NSHTTPURLResponse alloc] initWithURL:task.request.URL
                                                                  statusCode:status
                                                                 HTTPVersion:@"HTTP/1.1"
                                                                headerFields:fields];
        [task didReceiveResponse:response];
        [task didReceiveData:body ?: [NSData data]];
        [task didFinish];
    }
    dxc_webview_event event;
    memset(&event, 0, sizeof event);
    event.kind = DXC_WEBVIEW_RESOURCE_DONE;
    event.id = id_;
    [self emit:&event];
}

@end

// MARK: - the surface

static DxcWebView *dxc_object(dxc_webview *view) {
    return (__bridge DxcWebView *)(void *)view;
}

// Asks without loading WebKit, which only a host does: the system always has it, so this says
// no only after a host failed to load it, with why.
int32_t dxc_webview_available(char *text, int32_t capacity) {
    NSString *error = dxc_webkit_error;
    if (text != NULL && capacity > 0) snprintf(text, (size_t)capacity, "%s", error != nil ? error.UTF8String : "WebKit");
    return error != nil ? 0 : 1;
}

dxc_webview *dxc_webview_create(int64_t parent, const dxc_webview_config *config,
                                const dxc_webview_callbacks *callbacks) {
    (void)parent;
    if (callbacks == NULL) return NULL;
    // WebKit is loaded here, by the first host; dxc_webview_available then says why it was not.
    if (!dxc_load_webkit()) return NULL;
    DxcWebView *object = [[DxcWebView alloc] init];
    object.callbacks = *callbacks;
    object.pending = [NSMutableDictionary dictionary];

    WKWebViewConfiguration *configuration = [[DXC_WK(WKWebViewConfiguration) alloc] init];
    configuration.websiteDataStore = dxc_data_store(config != NULL ? config->profile_directory : NULL);
    if (config != NULL && config->user_agent_suffix != NULL) {
        configuration.applicationNameForUserAgent = @(config->user_agent_suffix);
    }
    for (int32_t i = 0; config != NULL && i < config->scheme_count; i++) {
        [configuration setURLSchemeHandler:object forURLScheme:@(config->schemes[i])];
    }
    WKUserContentController *content = configuration.userContentController;
    [content addScriptMessageHandler:object name:@"darkpyonix"];
    for (int32_t i = 0; config != NULL && i < config->script_count; i++) {
        [content addUserScript:[[DXC_WK(WKUserScript) alloc] initWithSource:@(config->scripts[i])
                                                      injectionTime:WKUserScriptInjectionTimeAtDocumentStart
                                                   forMainFrameOnly:YES]];
    }

    WKWebView *webView = [[DXC_WK(WKWebView) alloc] initWithFrame:CGRectZero configuration:configuration];
    webView.navigationDelegate = object;
    webView.UIDelegate = object;
    [webView addObserver:object forKeyPath:@"title" options:NSKeyValueObservingOptionNew context:NULL];
    if (@available(macOS 13.3, iOS 16.4, *)) {
        webView.inspectable = config != NULL && config->dev_tools != 0;
    }
    object.webView = webView;

    dxc_webview *view = (__bridge_retained void *)object;
    dxc_make_live(view, YES);
    // Ready always comes after create returns, as on Windows, where creation is asynchronous.
    dispatch_async(dispatch_get_main_queue(), ^{
        if (!dxc_is_live(view)) return;
        DxcWebView *live = dxc_object(view);
        dxc_webview_event event;
        memset(&event, 0, sizeof event);
        event.kind = DXC_WEBVIEW_READY;
        event.success = 1;
        event.handle = (int64_t)(intptr_t)(__bridge void *)live.webView;
        [live emit:&event];
    });
    return view;
}

#define DXC_LIVE_OR_RETURN(view) \
    if ((view) == NULL || dxc_object(view).dead) return

void dxc_webview_navigate(dxc_webview *view, const char *url) {
    DXC_LIVE_OR_RETURN(view);
    DxcWebView *object = dxc_object(view);
    NSURL *target = url != NULL ? [NSURL URLWithString:@(url)] : nil;
    if (target == nil) {
        [object emitKind:DXC_WEBVIEW_LOAD_FINISHED url:url != NULL ? @(url) : @"" text:nil success:0];
        return;
    }
    [object.webView loadRequest:[NSURLRequest requestWithURL:target]];
}

void dxc_webview_load_html(dxc_webview *view, const char *html, const char *base_url) {
    DXC_LIVE_OR_RETURN(view);
    [dxc_object(view).webView loadHTMLString:@(html != NULL ? html : "")
                                     baseURL:base_url != NULL ? [NSURL URLWithString:@(base_url)] : nil];
}

void dxc_webview_reload(dxc_webview *view) {
    DXC_LIVE_OR_RETURN(view);
    [dxc_object(view).webView reload];
}

void dxc_webview_stop(dxc_webview *view) {
    DXC_LIVE_OR_RETURN(view);
    [dxc_object(view).webView stopLoading];
}

void dxc_webview_go_back(dxc_webview *view) {
    DXC_LIVE_OR_RETURN(view);
    [dxc_object(view).webView goBack];
}

void dxc_webview_go_forward(dxc_webview *view) {
    DXC_LIVE_OR_RETURN(view);
    [dxc_object(view).webView goForward];
}

int32_t dxc_webview_source(dxc_webview *view, char *text, int32_t capacity) {
    if (view == NULL || dxc_object(view).dead || text == NULL || capacity <= 0) return 0;
    NSString *url = dxc_object(view).webView.URL.absoluteString;
    if (url.length == 0) return 0;
    snprintf(text, (size_t)capacity, "%s", url.UTF8String);
    return 1;
}

void dxc_webview_evaluate(dxc_webview *view, const char *script, int64_t id_) {
    DXC_LIVE_OR_RETURN(view);
    [dxc_object(view).webView evaluateJavaScript:@(script != NULL ? script : "")
                               completionHandler:^(id value, NSError *error) {
        if (id_ == 0 || !dxc_is_live(view)) return;
        DxcWebView *object = dxc_object(view);
        NSString *text = nil;
        int32_t success = 0;
        if (error != nil) {
            text = error.localizedDescription;
        } else if (value == nil) {
            text = @"null";
            success = 1;
        } else {
            NSData *json = [NSJSONSerialization dataWithJSONObject:value
                                                           options:NSJSONWritingFragmentsAllowed | NSJSONWritingWithoutEscapingSlashes
                                                             error:NULL];
            if (json != nil) {
                text = [[NSString alloc] initWithData:json encoding:NSUTF8StringEncoding];
                success = 1;
            } else {
                text = @"the script's value has no JSON form";
            }
        }
        dxc_webview_event event;
        memset(&event, 0, sizeof event);
        event.kind = DXC_WEBVIEW_SCRIPT_RESULT;
        event.id = id_;
        event.success = success;
        event.text = text.UTF8String;
        [object emit:&event];
    }];
}

void dxc_webview_set_zoom(dxc_webview *view, double factor) {
    DXC_LIVE_OR_RETURN(view);
    dxc_object(view).webView.pageZoom = factor;
}

void dxc_webview_focus(dxc_webview *view, int32_t direction) {
    (void)direction;  // the page's first or last element is the bridge script's, run by the caller
    DXC_LIVE_OR_RETURN(view);
    WKWebView *webView = dxc_object(view).webView;
#if TARGET_OS_OSX
    [webView.window makeFirstResponder:webView];
#else
    [webView becomeFirstResponder];
#endif
}

static void dxc_answer(dxc_webview *view, int64_t id_, BOOL failed, int32_t status, NSString *headers, NSData *body) {
    if (view == NULL) return;
    dxc_on_main(^{
        if (!dxc_is_live(view) || dxc_object(view).dead) return;
        [dxc_object(view) answer:id_ failed:failed status:status headers:headers body:body];
    });
}

void dxc_webview_respond(dxc_webview *view, int64_t id_, int32_t status, const char *headers, const uint8_t *body,
                         int64_t body_length) {
    dxc_answer(view, id_, NO, status, @(headers != NULL ? headers : ""),
               body_length > 0 && body != NULL ? [NSData dataWithBytes:body length:(NSUInteger)body_length] : [NSData data]);
}

void dxc_webview_fail(dxc_webview *view, int64_t id_) {
    dxc_answer(view, id_, YES, 0, @"", nil);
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

void dxc_webview_respond_file(dxc_webview *view, int64_t id_, int32_t status, const char *headers,
                              const char *path) {
    int64_t length = 0;
    uint8_t *data = dxc_read_regular_file(path, &length);
    if (data == NULL) {
        dxc_webview_respond(view, id_, 404, "", NULL, 0);
        return;
    }
    dxc_webview_respond(view, id_, status, headers, data, length);
    free(data);
}

void dxc_webview_destroy(dxc_webview *view) {
    if (view == NULL || dxc_object(view).dead) return;
    DxcWebView *object = dxc_object(view);
    [object cancelPending];
    object.dead = YES;
    dxc_make_live(view, NO);
    WKWebView *webView = object.webView;
    [webView stopLoading];
    [webView removeObserver:object forKeyPath:@"title"];
    [webView.configuration.userContentController removeScriptMessageHandlerForName:@"darkpyonix"];
    webView.navigationDelegate = nil;
    webView.UIDelegate = nil;
    object.webView = nil;
    CFBridgingRelease((void *)view);
}

// The main run loop that pumps the window runs WebKit: nothing of its own to pump or wait on.
void dxc_webview_pump(void) {}

int32_t dxc_webview_poll_fds(int32_t *fds, int32_t capacity, int32_t *timeout) {
    (void)fds;
    (void)capacity;
    if (timeout != NULL) *timeout = -1;
    return 0;
}
