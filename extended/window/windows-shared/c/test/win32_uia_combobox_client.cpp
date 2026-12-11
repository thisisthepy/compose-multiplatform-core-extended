// The UI Automation client of the combobox gate (#419); see combobox-accessibility.md, "The
// Windows gate". It reads the window the way Narrator does: through IUIAutomation.
#include <windows.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>
#include <uiautomation.h>

#include "win32_uia_combobox_client.h"

namespace {

template <typename T> void release(T *&object) {
    if (object != nullptr) {
        object->Release();
        object = nullptr;
    }
}

void fail(combobox_probe *probe, const char *what) {
    if (probe->failure[0] == 0) strncpy_s(probe->failure, sizeof probe->failure, what, _TRUNCATE);
}

int id_of(IUIAutomationElement *element) {
    BSTR id = nullptr;
    element->get_CurrentAutomationId(&id);
    int value = id != nullptr && id[0] != 0 ? _wtoi(id) : -1;
    SysFreeString(id);
    return value;
}

int name_is(IUIAutomationElement *element, const wchar_t *expected) {
    BSTR name = nullptr;
    element->get_CurrentName(&name);
    int same = name != nullptr && wcscmp(name, expected) == 0;
    SysFreeString(name);
    return same;
}

int type_of(IUIAutomationElement *element) {
    CONTROLTYPEID type = 0;
    element->get_CurrentControlType(&type);
    return type;
}

// The element of the scene id [id] among the window's descendants, or null.
IUIAutomationElement *by_id(IUIAutomation *automation, IUIAutomationElement *root, int id) {
    wchar_t text[16];
    swprintf(text, 16, L"%d", id);
    VARIANT value;
    VariantInit(&value);
    value.vt = VT_BSTR;
    value.bstrVal = SysAllocString(text);
    IUIAutomationCondition *condition = nullptr;
    IUIAutomationElement *found = nullptr;
    if (SUCCEEDED(automation->CreatePropertyCondition(UIA_AutomationIdPropertyId, value, &condition))) {
        root->FindFirst(TreeScope_Descendants, condition, &found);
        release(condition);
    }
    VariantClear(&value);
    return found;
}

int expand_state(IUIAutomationElement *element) {
    IUIAutomationExpandCollapsePattern *pattern = nullptr;
    element->GetCurrentPatternAs(UIA_ExpandCollapsePatternId, IID_PPV_ARGS(&pattern));
    if (pattern == nullptr) return -1;
    ExpandCollapseState state = ExpandCollapseState_LeafNode;
    pattern->get_CurrentExpandCollapseState(&state);
    release(pattern);
    return state;
}

// The SelectionItem_ElementSelected handler: counts the events on Cherry (scene id 5) and on
// anything else.
class Selected : public IUIAutomationEventHandler {
  public:
    explicit Selected(combobox_probe *probe) : probe_(probe) {}
    ULONG STDMETHODCALLTYPE AddRef() override { return InterlockedIncrement(&count_); }
    ULONG STDMETHODCALLTYPE Release() override { return InterlockedDecrement(&count_); }
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void **out) override {
        if (riid == __uuidof(IUnknown) || riid == __uuidof(IUIAutomationEventHandler)) {
            *out = static_cast<IUIAutomationEventHandler *>(this);
            AddRef();
            return S_OK;
        }
        *out = nullptr;
        return E_NOINTERFACE;
    }
    HRESULT STDMETHODCALLTYPE HandleAutomationEvent(IUIAutomationElement *sender, EVENTID event) override {
        if (event != UIA_SelectionItem_ElementSelectedEventId || sender == nullptr) return S_OK;
        int id = id_of(sender);
        printf("combobox gate: ElementSelected on scene id %d\n", id);
        fflush(stdout);
        if (id == 5) InterlockedIncrement((volatile LONG *)&probe_->selected_events_cherry);
        else InterlockedIncrement((volatile LONG *)&probe_->selected_events_other);
        return S_OK;
    }

  private:
    combobox_probe *probe_;
    volatile LONG count_ = 1;  // owned by the client thread's stack
};

// Step 1-3 of the gate: roles, structure, states and patterns.
void read_tree(combobox_probe *probe, IUIAutomation *automation, IUIAutomationElement *root) {
    IUIAutomationElement *box = by_id(automation, root, 1);
    IUIAutomationElement *list = by_id(automation, root, 2);
    if (box == nullptr) fail(probe, "no combobox (scene id 1) in the window");
    if (list == nullptr) fail(probe, "no list box (scene id 2) in the window");
    if (box != nullptr) {
        if (type_of(box) != UIA_ComboBoxControlTypeId) fail(probe, "the combobox is not a ComboBox");
        if (!name_is(box, L"Fruit")) fail(probe, "the combobox is not named Fruit");
        if (expand_state(box) != ExpandCollapseState_Expanded) fail(probe, "the combobox is not Expanded");
        IUIAutomationValuePattern *value = nullptr;
        box->GetCurrentPatternAs(UIA_ValuePatternId, IID_PPV_ARGS(&value));
        if (value == nullptr) {
            fail(probe, "the combobox offers no Value");
        } else {
            BSTR text = nullptr;
            value->get_CurrentValue(&text);
            if (text == nullptr || wcscmp(text, L"Banana") != 0) fail(probe, "the combobox's Value is not Banana");
            SysFreeString(text);
            release(value);
        }
    }
    if (list != nullptr) {
        if (type_of(list) != UIA_ListControlTypeId) fail(probe, "the list box is not a List");
        IUIAutomationCondition *items = nullptr;
        VARIANT type;
        VariantInit(&type);
        type.vt = VT_I4;
        type.lVal = UIA_ListItemControlTypeId;
        automation->CreatePropertyCondition(UIA_ControlTypePropertyId, type, &items);
        IUIAutomationElementArray *found = nullptr;
        if (items != nullptr) list->FindAll(TreeScope_Children, items, &found);
        int length = 0;
        if (found != nullptr) found->get_Length(&length);
        probe->list_items = length;
        if (length != 3) fail(probe, "the list box does not hold three ListItems");
        static const wchar_t *names[] = {L"Apple", L"Banana", L"Cherry"};
        for (int i = 0; i < length && i < 3; i++) {
            IUIAutomationElement *item = nullptr;
            found->GetElement(i, &item);
            if (item == nullptr) continue;
            if (!name_is(item, names[i])) fail(probe, "the options are not Apple, Banana, Cherry in order");
            IUIAutomationSelectionItemPattern *selection = nullptr;
            item->GetCurrentPatternAs(UIA_SelectionItemPatternId, IID_PPV_ARGS(&selection));
            if (selection == nullptr) {
                fail(probe, "an option offers no SelectionItem");
            } else {
                BOOL selected = FALSE;
                selection->get_CurrentIsSelected(&selected);
                // Banana (scene id 4) is the one marked selected.
                if ((selected != FALSE) != (id_of(item) == 4)) fail(probe, "IsSelected is not on Banana alone");
                release(selection);
            }
            release(item);
        }
        release(found);
        release(items);
    }
    release(list);
    release(box);
}

void wait_stage(combobox_probe *probe, LONG stage, DWORD milliseconds) {
    ULONGLONG deadline = GetTickCount64() + milliseconds;
    while (InterlockedCompareExchange(&probe->stage, 0, 0) < stage && GetTickCount64() < deadline) Sleep(10);
}

} // namespace

extern "C" DWORD WINAPI dxc_test_uia_combobox_client(void *argument) {
    combobox_probe *probe = static_cast<combobox_probe *>(argument);
    CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    IUIAutomation *automation = nullptr;
    IUIAutomationElement *root = nullptr;
    if (FAILED(CoCreateInstance(CLSID_CUIAutomation, nullptr, CLSCTX_INPROC_SERVER, IID_IUIAutomation,
                                (void **)&automation)) ||
        FAILED(automation->ElementFromHandle(probe->window, &root)) || root == nullptr) {
        fail(probe, "ElementFromHandle failed");
    } else {
        read_tree(probe, automation, root);
        Selected handler(probe);
        if (FAILED(automation->AddAutomationEventHandler(UIA_SelectionItem_ElementSelectedEventId, root,
                                                         TreeScope_Subtree, nullptr, &handler))) {
            fail(probe, "AddAutomationEventHandler failed");
        }
        InterlockedExchange(&probe->stage, 1);
        wait_stage(probe, 2, 5000);
        ULONGLONG deadline = GetTickCount64() + 5000;
        while (InterlockedCompareExchange((volatile LONG *)&probe->selected_events_cherry, 0, 0) == 0 &&
               GetTickCount64() < deadline) {
            Sleep(10);
        }
        Sleep(300);  // anything else raised with it arrives too
        if (probe->selected_events_cherry == 0) fail(probe, "no ElementSelected on Cherry within 5 s");
        if (probe->selected_events_other != 0) fail(probe, "ElementSelected on an element that is not Cherry");
        automation->RemoveAutomationEventHandler(UIA_SelectionItem_ElementSelectedEventId, root, &handler);
        InterlockedExchange(&probe->stage, 3);
        wait_stage(probe, 4, 5000);
        IUIAutomationElement *box = by_id(automation, root, 1);
        int state = -1;
        deadline = GetTickCount64() + 2000;
        while (box != nullptr && (state = expand_state(box)) != ExpandCollapseState_Collapsed &&
               GetTickCount64() < deadline) {
            Sleep(20);
        }
        if (state != ExpandCollapseState_Collapsed) fail(probe, "the combobox does not read Collapsed after closing");
        release(box);
    }
    release(root);
    release(automation);
    CoUninitialize();
    InterlockedExchange(&probe->stage, 5);
    return 0;
}
