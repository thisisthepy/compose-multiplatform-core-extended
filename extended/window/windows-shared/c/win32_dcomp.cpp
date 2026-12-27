// The DirectComposition half of the Win32 window, kept to one translation unit so the rest
// of the window never has to be C++. No exceptions, no RTTI, no STL: the calls here are COM,
// which is plain function pointers in a vtable either way, and the plain C surface in
// win32_dcomp.h is what win32_window.c calls.
//
// Built with: cl /c /O2 /std:c++17 /GR- /EHs-c- /W3 win32_dcomp.cpp

#ifndef _WIN32_WINNT
#define _WIN32_WINNT 0x0A00
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif

#include "win32_dcomp.h"

#include <d3d11.h>
#include <dcomp.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

struct dxc_dcomp {
    IDCompositionDesktopDevice *device;
    IDCompositionTarget *target;
    IDCompositionVisual2 *visual;
    IDCompositionSurfaceFactory *factory;
    // A ring of surfaces, each frame written into one the visual does not show, and the visual
    // given it in the commit that shows the frame. BeginDraw on the surface the last commit
    // shows waits until DWM has let go of it; on one it does not show, it does not.
    IDCompositionVirtualSurface *surfaces[DXC_DCOMP_MAX_SURFACES];
    int32_t room_widths[DXC_DCOMP_MAX_SURFACES];
    int32_t room_heights[DXC_DCOMP_MAX_SURFACES];
    int count;
    // The surface the last commit shows, and the one the visual has been given since (shown
    // until a commit takes it).
    int shown;
    int next;
    // What the tree was made for, kept so a commit that fails can make everything again.
    HWND window;
    IUnknown *render_device;
    int32_t width;
    int32_t height;
    // The room a surface is made with. A surface only grows: a resize of a virtual surface
    // trims or reallocates it, which a drag would pay for on every step, so a smaller frame is
    // written into its top left and the clip shows only that.
    int32_t room_width;
    int32_t room_height;
    // The size the visual is clipped to, as last given to it.
    int32_t clip_width;
    int32_t clip_height;
    // On Windows 11, the device is the desktop device of an interop compositor
    // (make_synchronized_device), and partner6 is its IDCompositionDesktopDevicePartner6, whose
    // SynchronizedCommit carries a window's resize token: DWM then holds the window's new
    // rectangle until the commit with the frame of that size, so the two reach the screen in one
    // composition. NULL where that device could not be made: the device is then
    // DCompositionCreateDevice2's and commits are plain. why_plain says why.
    IUnknown *partner6;
    const char *why_plain;
    // 1 while the visual is taken off the window (dxc_dcomp_set_shown), so the window shows its
    // redirection surface; a tree made again keeps it off.
    int off;
};

namespace {

typedef HRESULT(WINAPI *create_device2_fn)(IUnknown *, REFIID, void **);

// Looked up at run time, so an application that links this window needs no dcomp.lib and a
// machine without dcomp.dll answers "no device" instead of failing to start.
create_device2_fn create_device2() {
    static int looked_up;
    static create_device2_fn found;
    if (!looked_up) {
        looked_up = 1;
        HMODULE library = LoadLibraryW(L"dcomp.dll");
        if (library != nullptr) {
            found = reinterpret_cast<create_device2_fn>(
                reinterpret_cast<void *>(GetProcAddress(library, "DCompositionCreateDevice2")));
        }
    }
    return found;
}

template <typename T> void release(T *&object) {
    if (object != nullptr) {
        object->Release();
        object = nullptr;
    }
}

void release_tree(dxc_dcomp *comp) {
    release(comp->visual);
    release(comp->target);
    for (int index = 0; index < DXC_DCOMP_MAX_SURFACES; index++) {
        release(comp->surfaces[index]);
    }
    release(comp->factory);
}

void release_device(dxc_dcomp *comp) {
    release_tree(comp);
    release(comp->partner6);
    release(comp->device);
}

// The interop compositor (compose-rust #364/#365; raddebugger#1033 for a
// plain Win32 window). All of it is private or WinRT: looked up at run time, interfaces by IID
// and the one private method by vtable slot, so a machine without any piece answers "plain".
const GUID iid_factory_partner = {0x22118adf, 0x23f1, 0x4801, {0xbc, 0xfa, 0x66, 0xcb, 0xf4, 0x8c, 0xc5, 0x1b}};
const GUID iid_compositor = {0xb403ca50, 0x7f8c, 0x4e83, {0x98, 0x5f, 0xcc, 0x45, 0x06, 0x00, 0x36, 0xd8}};
const GUID iid_device_partner6 = {0xe01eb649, 0x787e, 0x4560, {0xb3, 0x98, 0x0d, 0xe7, 0xa2, 0x06, 0x5d, 0x8b}};
// Slots 0-2 IUnknown, 3-5 IInspectable: IInteropCompositorFactoryPartner::CreateInteropCompositor.
const int slot_create_interop_compositor = 6;
// IDCompositionDesktopDevicePartner6::SynchronizedCommit(HANDLE).
const int slot_synchronized_commit = 69;
// Windows 11's first build. Windows 10 and Server 2022 (20348) take the plain device.
const DWORD synchronized_min_build = 22000;

typedef HRESULT(STDMETHODCALLTYPE *create_interop_compositor_fn)(void *self, void *device, void *callback,
                                                                 const GUID *iid, void **out);
typedef HRESULT(STDMETHODCALLTYPE *synchronized_commit_fn)(void *self, HANDLE token);
typedef HRESULT(WINAPI *ro_initialize_fn)(int type);
typedef HRESULT(WINAPI *ro_get_activation_factory_fn)(void *class_id, const GUID *iid, void **factory);
typedef HRESULT(WINAPI *windows_create_string_fn)(const WCHAR *text, UINT32 length, void **string);
typedef HRESULT(WINAPI *windows_delete_string_fn)(void *string);
struct dispatcher_queue_options {
    DWORD size;
    int thread_type;
    int apartment_type;
};
typedef HRESULT(WINAPI *create_dispatcher_queue_fn)(dispatcher_queue_options options, void **controller);

void *vtable_slot(void *object, int slot) { return (*static_cast<void ***>(object))[slot]; }

DWORD os_build() {
    typedef LONG(WINAPI * rtl_get_version_fn)(OSVERSIONINFOW *);
    OSVERSIONINFOW version = {};
    version.dwOSVersionInfoSize = sizeof version;
    rtl_get_version_fn get =
        reinterpret_cast<rtl_get_version_fn>(reinterpret_cast<void *>(GetProcAddress(GetModuleHandleW(L"ntdll.dll"), "RtlGetVersion")));
    return get != nullptr && get(&version) == 0 ? version.dwBuildNumber : 0;
}

// The device of an interop compositor, with its Partner6. False, with why_plain set, where any
// piece is missing or refuses; nothing is left behind then.
bool make_synchronized_device(dxc_dcomp *comp) {
    if (os_build() < synchronized_min_build) {
        comp->why_plain = "this Windows is older than Windows 11 (build 22000)";
        return false;
    }
    HMODULE combase = LoadLibraryW(L"combase.dll");
    HMODULE messaging = LoadLibraryW(L"CoreMessaging.dll");
    ro_initialize_fn ro_initialize =
        combase ? reinterpret_cast<ro_initialize_fn>(reinterpret_cast<void *>(GetProcAddress(combase, "RoInitialize"))) : nullptr;
    ro_get_activation_factory_fn get_factory =
        combase ? reinterpret_cast<ro_get_activation_factory_fn>(
                      reinterpret_cast<void *>(GetProcAddress(combase, "RoGetActivationFactory")))
                : nullptr;
    windows_create_string_fn create_string =
        combase ? reinterpret_cast<windows_create_string_fn>(
                      reinterpret_cast<void *>(GetProcAddress(combase, "WindowsCreateString")))
                : nullptr;
    windows_delete_string_fn delete_string =
        combase ? reinterpret_cast<windows_delete_string_fn>(
                      reinterpret_cast<void *>(GetProcAddress(combase, "WindowsDeleteString")))
                : nullptr;
    create_dispatcher_queue_fn create_queue =
        messaging ? reinterpret_cast<create_dispatcher_queue_fn>(
                        reinterpret_cast<void *>(GetProcAddress(messaging, "CreateDispatcherQueueController")))
                  : nullptr;
    if (!ro_initialize || !get_factory || !create_string || !delete_string || !create_queue) {
        comp->why_plain = "combase or CoreMessaging lacks a function it needs";
        return false;
    }
    // RO_INIT_SINGLETHREADED; S_FALSE or RPC_E_CHANGED_MODE: already initialized on this thread.
    HRESULT initialized = ro_initialize(0);
    if (FAILED(initialized) && initialized != RPC_E_CHANGED_MODE) {
        comp->why_plain = "RoInitialize failed";
        return false;
    }
    // A dispatcher queue on this thread (DQTYPE_THREAD_CURRENT, DQTAT_COM_STA), as the compositor
    // needs one; kept for the life of the process.
    static void *queue;
    if (queue == nullptr) {
        dispatcher_queue_options options = {sizeof(dispatcher_queue_options), 2, 2};
        if (FAILED(create_queue(options, &queue))) {
            comp->why_plain = "CreateDispatcherQueueController failed";
            return false;
        }
    }
    static const WCHAR class_name[] = L"Windows.UI.Composition.Compositor";
    void *name = nullptr;
    if (FAILED(create_string(class_name, static_cast<UINT32>(sizeof class_name / sizeof(WCHAR) - 1), &name))) {
        comp->why_plain = "WindowsCreateString failed";
        return false;
    }
    void *factory = nullptr;
    HRESULT got = get_factory(name, &iid_factory_partner, &factory);
    delete_string(name);
    if (FAILED(got) || factory == nullptr) {
        comp->why_plain = "the interop compositor factory is missing";
        return false;
    }
    void *compositor = nullptr;
    HRESULT made = reinterpret_cast<create_interop_compositor_fn>(vtable_slot(factory, slot_create_interop_compositor))(
        factory, nullptr, nullptr, &iid_compositor, &compositor);
    static_cast<IUnknown *>(factory)->Release();
    if (FAILED(made) || compositor == nullptr) {
        comp->why_plain = "CreateInteropCompositor failed";
        return false;
    }
    IDCompositionDesktopDevice *device = nullptr;
    IUnknown *partner6 = nullptr;
    HRESULT desktop = static_cast<IUnknown *>(compositor)->QueryInterface(__uuidof(IDCompositionDesktopDevice),
                                                                          reinterpret_cast<void **>(&device));
    HRESULT partner = static_cast<IUnknown *>(compositor)->QueryInterface(iid_device_partner6,
                                                                          reinterpret_cast<void **>(&partner6));
    static_cast<IUnknown *>(compositor)->Release();
    if (FAILED(desktop) || FAILED(partner) || device == nullptr || partner6 == nullptr) {
        release(device);
        release(partner6);
        comp->why_plain = FAILED(desktop) ? "the interop compositor is no IDCompositionDesktopDevice"
                                          : "the interop compositor has no IDCompositionDesktopDevicePartner6";
        return false;
    }
    comp->device = device;
    comp->partner6 = partner6;
    return true;
}

bool make_device(dxc_dcomp *comp) {
    if (make_synchronized_device(comp)) {
        return true;
    }
    create_device2_fn create = create_device2();
    if (create == nullptr) {
        return false;
    }
    IDCompositionDesktopDevice *device = nullptr;
    if (FAILED(create(nullptr, __uuidof(IDCompositionDesktopDevice), reinterpret_cast<void **>(&device))) ||
        device == nullptr) {
        return false;
    }
    comp->device = device;
    return true;
}

// The clip, in the visual's coordinates, which are the window's client pixels: the surface
// shows at 1:1, so nothing is scaled.
HRESULT apply_clip(dxc_dcomp *comp) {
    D2D_RECT_F clip;
    clip.left = 0.0f;
    clip.top = 0.0f;
    clip.right = static_cast<float>(comp->width);
    clip.bottom = static_cast<float>(comp->height);
    HRESULT clipped = comp->visual->SetClip(clip);
    if (SUCCEEDED(clipped)) {
        comp->clip_width = comp->width;
        comp->clip_height = comp->height;
    }
    return clipped;
}

// The surface factory, the surface, the target, the visual, its content and its clip, on the
// device there is. No commit. Every step's answer is said, once for each tree made (once a
// window, again only if a failed commit makes it again).
bool build_tree(dxc_dcomp *comp) {
    if (comp->device == nullptr || comp->window == nullptr || comp->render_device == nullptr ||
        comp->width <= 0 || comp->height <= 0) {
        return false;
    }
    HRESULT factory = comp->device->CreateSurfaceFactory(comp->render_device, &comp->factory);
    HRESULT surface = factory;
    for (int index = 0; SUCCEEDED(surface) && index < comp->count; index++) {
        surface = comp->factory->CreateVirtualSurface(static_cast<UINT>(comp->room_width),
                                                      static_cast<UINT>(comp->room_height),
                                                      DXGI_FORMAT_B8G8R8A8_UNORM, DXGI_ALPHA_MODE_IGNORE,
                                                      &comp->surfaces[index]);
        comp->room_widths[index] = comp->room_width;
        comp->room_heights[index] = comp->room_height;
    }
    comp->shown = 0;
    comp->next = 0;
    // Below the window's child windows (topmost FALSE): the native view slots, child windows
    // of this window (win32_window.c, dxc_native_view_*), are composed above the frame. A window
    // with no child window, which is every window without a native view, composes the same
    // either way: the window has no GDI surface for the visual to be above or below.
    HRESULT target = SUCCEEDED(surface) ? comp->device->CreateTargetForHwnd(comp->window, FALSE, &comp->target)
                                        : E_ABORT;
    HRESULT visual = SUCCEEDED(target) ? comp->device->CreateVisual(&comp->visual) : E_ABORT;
    HRESULT content = SUCCEEDED(visual) ? comp->visual->SetContent(comp->surfaces[0]) : E_ABORT;
    HRESULT clipped = SUCCEEDED(content) ? apply_clip(comp) : E_ABORT;
    HRESULT root = SUCCEEDED(clipped) ? comp->target->SetRoot(comp->off ? nullptr : comp->visual) : E_ABORT;
    fprintf(stderr,
            "compose-rust: dcomp: tree for window %p: CreateSurfaceFactory 0x%08lx CreateVirtualSurface 0x%08lx "
            "(%d of %dx%d) CreateTargetForHwnd 0x%08lx CreateVisual 0x%08lx SetContent 0x%08lx SetClip 0x%08lx "
            "SetRoot 0x%08lx\n",
            static_cast<void *>(comp->window), static_cast<unsigned long>(factory),
            static_cast<unsigned long>(surface), comp->count, (int)comp->room_width, (int)comp->room_height,
            static_cast<unsigned long>(target), static_cast<unsigned long>(visual),
            static_cast<unsigned long>(content), static_cast<unsigned long>(clipped),
            static_cast<unsigned long>(root));
    if (FAILED(root)) {
        release_tree(comp);
        return false;
    }
    return true;
}

}  // namespace

extern "C" dxc_dcomp *dxc_dcomp_create(void) {
    dxc_dcomp *comp = static_cast<dxc_dcomp *>(calloc(1, sizeof *comp));
    if (comp == nullptr) {
        return nullptr;
    }
    if (!make_device(comp)) {
        free(comp);
        return nullptr;
    }
    return comp;
}

extern "C" int dxc_dcomp_attach(dxc_dcomp *comp, HWND window, IUnknown *d3d11_device, int32_t width,
                                int32_t height, int surfaces) {
    if (comp == nullptr || comp->device == nullptr || window == nullptr || d3d11_device == nullptr) {
        return 1;
    }
    release_tree(comp);
    release(comp->render_device);
    comp->window = window;
    comp->render_device = d3d11_device;
    d3d11_device->AddRef();
    comp->width = width;
    comp->height = height;
    comp->room_width = width;
    comp->room_height = height;
    comp->count = surfaces < 1 ? 1 : surfaces > DXC_DCOMP_MAX_SURFACES ? DXC_DCOMP_MAX_SURFACES : surfaces;
    if (!build_tree(comp)) {
        return 2;
    }
    HRESULT committed = comp->device->Commit();
    fprintf(stderr, "compose-rust: dcomp: first Commit 0x%08lx\n", static_cast<unsigned long>(committed));
    if (FAILED(committed)) {
        release_tree(comp);
        return 3;
    }
    return 0;
}

extern "C" int dxc_dcomp_begin_draw(dxc_dcomp *comp, int32_t width, int32_t height, void **texture, int32_t *x,
                                    int32_t *y) {
    *texture = nullptr;
    if (comp == nullptr || comp->visual == nullptr || comp->surfaces[0] == nullptr || width <= 0 || height <= 0) {
        return 1;
    }
    // The surface after the one shown; drawn again, until a commit, if a frame is written twice.
    int index = comp->count == 1 ? comp->shown : (comp->shown + 1) % comp->count;
    IDCompositionVirtualSurface *surface = comp->surfaces[index];
    if (width > comp->room_widths[index] || height > comp->room_heights[index]) {
        int32_t room_width = width > comp->room_widths[index] ? width : comp->room_widths[index];
        int32_t room_height = height > comp->room_heights[index] ? height : comp->room_heights[index];
        HRESULT resized = surface->Resize(static_cast<UINT>(room_width), static_cast<UINT>(room_height));
        if (FAILED(resized)) {
            fprintf(stderr, "compose-rust: dcomp: Resize %dx%d failed with 0x%08lx\n", (int)room_width,
                    (int)room_height, static_cast<unsigned long>(resized));
            return 2;
        }
        comp->room_widths[index] = room_width;
        comp->room_heights[index] = room_height;
        fprintf(stderr, "compose-rust: dcomp: surface %d room -> %dx%d\n", index, (int)room_width,
                (int)room_height);
    }
    comp->width = width;
    comp->height = height;
    if (comp->clip_width != width || comp->clip_height != height) {
        HRESULT clipped = apply_clip(comp);
        if (FAILED(clipped)) {
            fprintf(stderr, "compose-rust: dcomp: SetClip %dx%d failed with 0x%08lx\n", (int)width, (int)height,
                    static_cast<unsigned long>(clipped));
        }
    }
    RECT whole = {0, 0, width, height};
    POINT offset = {0, 0};
    HRESULT began = surface->BeginDraw(&whole, __uuidof(ID3D11Texture2D), texture, &offset);
    if (FAILED(began) || *texture == nullptr) {
        fprintf(stderr, "compose-rust: dcomp: BeginDraw %dx%d failed with 0x%08lx\n", (int)width, (int)height,
                static_cast<unsigned long>(began));
        *texture = nullptr;
        return 3;
    }
    comp->next = index;
    *x = static_cast<int32_t>(offset.x);
    *y = static_cast<int32_t>(offset.y);
    return 0;
}

extern "C" int dxc_dcomp_end_draw(dxc_dcomp *comp, void *texture) {
    if (texture != nullptr) {
        static_cast<IUnknown *>(texture)->Release();
    }
    if (comp == nullptr || comp->surfaces[comp->next] == nullptr) {
        return 1;
    }
    HRESULT ended = comp->surfaces[comp->next]->EndDraw();
    if (FAILED(ended)) {
        fprintf(stderr, "compose-rust: dcomp: EndDraw failed with 0x%08lx\n", static_cast<unsigned long>(ended));
        return 2;
    }
    // The visual shows this surface from the next commit, with the clip set above.
    if (comp->next != comp->shown) {
        HRESULT content = comp->visual->SetContent(comp->surfaces[comp->next]);
        if (FAILED(content)) {
            fprintf(stderr, "compose-rust: dcomp: SetContent failed with 0x%08lx\n",
                    static_cast<unsigned long>(content));
            return 3;
        }
    }
    return 0;
}

extern "C" const char *dxc_dcomp_synchronized(dxc_dcomp *comp) {
    if (comp == nullptr) return "there is no composition device";
    return comp->partner6 != nullptr ? nullptr : (comp->why_plain != nullptr ? comp->why_plain : "the device is plain");
}

extern "C" int dxc_dcomp_commit_synchronized(dxc_dcomp *comp, HANDLE token) {
    if (comp == nullptr || comp->partner6 == nullptr || comp->visual == nullptr) {
        return dxc_dcomp_commit(comp);
    }
    HRESULT committed =
        reinterpret_cast<synchronized_commit_fn>(vtable_slot(comp->partner6, slot_synchronized_commit))(comp->partner6, token);
    if (SUCCEEDED(committed)) {
        comp->shown = comp->next;
        return 0;
    }
    fprintf(stderr, "compose-rust: dcomp: SynchronizedCommit failed with 0x%08lx; commits are plain from here on\n",
            static_cast<unsigned long>(committed));
    release(comp->partner6);
    comp->why_plain = "SynchronizedCommit failed";
    return dxc_dcomp_commit(comp);
}

extern "C" int dxc_dcomp_commit(dxc_dcomp *comp) {
    if (comp == nullptr) {
        return -1;
    }
    HRESULT committed = comp->device != nullptr && comp->visual != nullptr ? comp->device->Commit() : E_POINTER;
    if (SUCCEEDED(committed)) {
        comp->shown = comp->next;
        return 0;
    }
    fprintf(stderr, "compose-rust: dcomp: Commit failed with 0x%08lx, making the device again\n",
            static_cast<unsigned long>(committed));
    // A device can be lost (a display driver update, a session change). Made again once, with
    // the window, size and rendering device it had; a second failure is the caller's to report.
    release_device(comp);
    if (!make_device(comp) || !build_tree(comp)) {
        fprintf(stderr, "compose-rust: dcomp: the device could not be made again\n");
        return -1;
    }
    HRESULT again = comp->device->Commit();
    if (FAILED(again)) {
        fprintf(stderr, "compose-rust: dcomp: Commit on the new device failed with 0x%08lx\n",
                static_cast<unsigned long>(again));
        return -1;
    }
    fprintf(stderr, "compose-rust: dcomp: the device was made again\n");
    return 1;
}

extern "C" int dxc_dcomp_set_shown(dxc_dcomp *comp, int shown) {
    if (comp == nullptr || comp->target == nullptr) return -1;
    HRESULT hr = comp->target->SetRoot(shown ? comp->visual : nullptr);
    if (FAILED(hr)) {
        fprintf(stderr, "compose-rust: dcomp: error: SetRoot(%s) failed 0x%08lx\n", shown ? "visual" : "none",
                static_cast<unsigned long>(hr));
        return -1;
    }
    comp->off = shown ? 0 : 1;
    return 0;
}

extern "C" void dxc_dcomp_wait(dxc_dcomp *comp) {
    if (comp != nullptr && comp->device != nullptr) {
        comp->device->WaitForCommitCompletion();
    }
}

extern "C" void dxc_dcomp_release(dxc_dcomp *comp) {
    if (comp == nullptr) {
        return;
    }
    release_device(comp);
    release(comp->render_device);
    free(comp);
}
