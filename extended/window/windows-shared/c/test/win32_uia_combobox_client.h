// The UI Automation client of win32_uia_combobox_gate.c (#419), compiled as C++ for the reason
// win32_uia_client.h gives: the SDK's client header defines its ids at file scope.
#ifndef DXC_WIN32_UIA_COMBOBOX_CLIENT_H
#define DXC_WIN32_UIA_COMBOBOX_CLIENT_H

#include <windows.h>

#ifdef __cplusplus
extern "C" {
#endif

// The window's thread and the client's thread take turns through [stage]:
//   0 the client reads the tree;  1 the client has its handler, the window pushes "Cherry";
//   2 pushed, the client waits for the event;  3 the client asks for the collapsed push;
//   4 pushed collapsed, the client reads the state;  5 done.
// [failure] is the first check that failed, or empty.
struct combobox_probe {
    HWND window;
    volatile LONG stage;
    char failure[160];
    int list_items;
    int selected_events_cherry;
    int selected_events_other;
};

DWORD WINAPI dxc_test_uia_combobox_client(void *probe);

#ifdef __cplusplus
}
#endif

#endif
