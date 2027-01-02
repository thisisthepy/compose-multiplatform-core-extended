// #419: the Windows gate for the combobox, its list box and its options, read by a UI
// Automation client from a real window (combobox-accessibility.md, "The Windows gate").
//
//   win32_uia_combobox_gate.exe              the gate: prints PASS or FAIL, exits 0 or 1
//   win32_uia_combobox_gate.exe --hold 120   then keeps the window up for a Narrator listen
//
// The elements go through dxc_native_set_accessibility, so the providers are win32_window.c's.

#include <windows.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "win32_window.h"
#include "win32_uia.h"
#include "win32_uia_combobox_client.h"

static struct dxc_element element(int32_t id, int32_t parent, int32_t role, const char *label, float y,
                                  int32_t states, int32_t actions) {
    struct dxc_element el;
    memset(&el, 0, sizeof el);
    el.id = id;
    el.parent_id = parent;
    el.role = role;
    el.x = 20;
    el.y = y;
    el.width = 160;
    el.height = 28;
    strncpy_s(el.label, sizeof el.label, label, _TRUNCATE);
    el.states = states;
    el.actions = actions;
    el.active_option_id = -1;
    el.row_count = el.row_index = -1;
    return el;
}

// The combobox (1) holds [value] and points at the option [active]; the list box (2) holds Apple (3), Banana (4, marked
// selected) and Cherry (5), as compose-rust's renderer gives them.
static void push(void *window, const char *value, int32_t active, int expanded) {
    struct dxc_element els[5];
    int32_t box = DXC_STATE_ENABLED | DXC_STATE_FOCUSABLE | DXC_STATE_FOCUSED | DXC_STATE_EXPANDABLE;
    if (expanded) box |= DXC_STATE_EXPANDED;
    els[0] = element(1, -1, DXC_ROLE_COMBO_BOX, "Fruit", 20, box, DXC_ACTION_PRESS);
    strncpy_s(els[0].value, sizeof els[0].value, value, _TRUNCATE);
    els[0].flags = DXC_ELEMENT_HAS_VALUE;
    els[0].active_option_id = active;
    els[1] = element(2, -1, DXC_ROLE_LIST, "", 52, DXC_STATE_ENABLED, 0);
    els[1].height = 90;
    els[2] = element(3, 2, DXC_ROLE_LIST_ITEM, "Apple", 52, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    els[3] = element(4, 2, DXC_ROLE_LIST_ITEM, "Banana", 82,
                     DXC_STATE_ENABLED | DXC_STATE_SELECTED, DXC_ACTION_PRESS);
    els[4] = element(5, 2, DXC_ROLE_LIST_ITEM, "Cherry", 112, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    dxc_native_set_accessibility(els, 5, window);
}

static void pump(void *window, double seconds) {
    ULONGLONG until = GetTickCount64() + (ULONGLONG)(seconds * 1000);
    do {
        dxc_native_window_select(window);
        dxc_native_pump(0.01);
    } while (GetTickCount64() < until);
}

int main(int argc, char **argv) {
    int hold = argc > 2 && strcmp(argv[1], "--hold") == 0 ? atoi(argv[2]) : 0;
    struct dxc_native_window window;
    memset(&window, 0, sizeof window);
    if (dxc_native_window_open("#419 combobox gate", 320, 240, &window) != 0) {
        printf("combobox gate: FAIL the window did not open\n");
        return 1;
    }
    push(window.window, "Banana", 4, 1);
    pump(window.window, 0.2);

    struct combobox_probe probe;
    memset(&probe, 0, sizeof probe);
    probe.window = (HWND)window.window;
    HANDLE thread = CreateThread(NULL, 0, dxc_test_uia_combobox_client, &probe, 0, NULL);
    if (thread == NULL) {
        printf("combobox gate: FAIL no client thread\n");
        return 1;
    }
    // UI Automation brings every call to the providers onto this thread: pump while waiting.
    ULONGLONG deadline = GetTickCount64() + 30000;
    LONG answered = 0;
    while (GetTickCount64() < deadline) {
        LONG stage = InterlockedCompareExchange(&probe.stage, 0, 0);
        if (stage == 5) break;
        if (stage == 1 && answered < 1) {
            push(window.window, "Cherry", 5, 1);  // focus stays in the combobox
            answered = 1;
            pump(window.window, 0.05);
            InterlockedExchange(&probe.stage, 2);
        } else if (stage == 3 && answered < 3) {
            push(window.window, "Cherry", 5, 0);
            answered = 3;
            pump(window.window, 0.05);
            InterlockedExchange(&probe.stage, 4);
        }
        pump(window.window, 0.01);
    }
    if (InterlockedCompareExchange(&probe.stage, 0, 0) != 5) {
        printf("combobox gate: FAIL the client did not finish within 30 s\n");
        return 1;
    }
    WaitForSingleObject(thread, 5000);
    CloseHandle(thread);
    printf("combobox gate: %d ListItems, ElementSelected on Cherry %d, elsewhere %d\n", probe.list_items,
           probe.selected_events_cherry, probe.selected_events_other);
    int passed = probe.failure[0] == 0;
    if (passed) printf("combobox gate: PASS\n");
    else printf("combobox gate: FAIL %s\n", probe.failure);
    fflush(stdout);
    if (hold > 0) {
        push(window.window, "Banana", 4, 1);
        printf("combobox gate: holding the window %d s for Narrator\n", hold);
        fflush(stdout);
        pump(window.window, hold);
    }
    return passed ? 0 : 1;
}
