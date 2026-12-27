# Combobox, list box and option, with the active descendant (#419, compose-rust #942)

## The signal (one path for every platform)

A combobox points at one option of its list box while keyboard focus stays in the field: the
*active descendant*. Every window is told which by the option's **id**
(`AccessibleElement.activeOptionId`), never by comparing names: an editable combobox's value is
what was typed, which is no option's name or another option's (compose-rust#942).

- compose-rust's renderer gives every window the same `AccessibleElement` records. A combobox is
  `ElementRole.COMBO_BOX`, a list box `ElementRole.LIST`, an option `ElementRole.LIST_ITEM`. The
  combobox is `EXPANDABLE` (and `EXPANDED` while open), its `activeOptionId` is the active option's
  id, and its `value` is that option's name, or what was typed where it is editable.
- Compose has no relation from one node to another. In its semantics tree the option's name ends the combobox's state description:
  `"combobox[, expanded|collapsed][, has popup][, <option name>]"`; a list box says `"listbox"`
  and an option `"option"`. The fork's scene (`SceneAccessibility.describe`) and the web overlay
  read the same text with `declaredDescriptionOf` (common) / its web copy, so a Compose app that
  writes that description gets the same roles and active option as compose-rust does. The fork's
  scene turns the name into the id once, over every tree of the window, because the options are
  often in a popup's own tree: the `LIST_ITEM` with that name, a `SELECTED` one first.

Which element is the active option is decided once, in common, by `activeOptionIndex(elements,
combobox)`: the `LIST_ITEM` whose id is the combobox's `activeOptionId`; none where that is -1 or
no option has it. A **list box** is a `LIST` that holds the active option of some combobox
(`isListBox`). The Windows bridge, written in C, mirrors the rule in `dxc_uia_active_option`
(`win32_uia.h`).

## What each platform reports

| | Combobox | List box | Option | Active option | Event when it changes |
|---|---|---|---|---|---|
| Windows (UIA) | `ComboBox` control type, ExpandCollapse, Value = option name | `List` | `ListItem`, SelectionItem | the element the event below is raised on | `SelectionItem_ElementSelected` on the new option while focus stays on the combobox; ExpandCollapse state change on open and close |
| Linux (AT-SPI) | `ROLE_COMBO_BOX`, `STATE_EXPANDABLE`, `STATE_EXPANDED` while open | `ROLE_LIST_BOX` | `ROLE_LIST_ITEM`, `STATE_SELECTABLE` | `AtspiNode.activeDescendant` | `object:active-descendant-changed` from the combobox with the option; `object:state-changed:expanded` |
| Web (`ui` web overlay) | `role="combobox"`, `aria-expanded` | `role="listbox"` | `role="option"`, an `id` | `aria-activedescendant` = the option's `id` | the attribute changes; the browser announces it |
| macOS (Kotlin/Native and GraalVM windows) | `AXComboBox`, `AXExpanded`, value = option name, `AXLinkedUIElements` = the list box | `AXList`, `AXSelectedChildren` = the active option (and any selected option) | `AXGroup` in the list (as AppKit and WebKit do), `AXSelected` | `AXSelectedChildren` of the list box | `AXSelectedChildrenChanged` on the list box, `AXValueChanged` on the combobox |

An option's `id` on the web is its test tag when it has one, else `compose-a11y-<semantics id>`.

The GraalVM macOS window takes the same answers from common (`macosAxSelectedChildren`,
`macosAxLinked`) through its C record (`appkit_accessibility.h`): `linked` (offset 36, which was
`reserved`) is the index of the list box a combobox links to, or -1, and the flag
`DXC_AX_SELECTED_CHILD` marks an option its list box reports selected. The record keeps its
888 bytes.

The AT-SPI numbers (`ROLE_COMBO_BOX` 11, `ROLE_LIST` 31, `ROLE_LIST_ITEM` 32, `ROLE_LIST_BOX`
98; `STATE_EXPANDABLE` 9, `STATE_EXPANDED` 10, `STATE_SELECTABLE` 22) are checked against
https://gitlab.gnome.org/GNOME/at-spi2-core/-/raw/main/atspi/atspi-constants.h.

CI: `extended-pointericon-test.yml` (the `compose:ui:ui` suite) has a `web-a11y` job that runs
`WebComboboxAriaTest` in `wasmJsBrowserTest` and fails if its result XML is missing.

## The Windows gate: a real window read by a UI Automation client

Narrator reads what a UI Automation client reads, so the automated gate for Windows is a client
reading a real window. `c/test/win32_uia_combobox_gate.c` opens a window with
`dxc_native_window_open` and pushes the combobox, list box and options through
`dxc_native_set_accessibility`, so the provider under test is `win32_window.c`'s own, not a copy.
A client thread (`win32_uia_combobox_client.cpp`, `IUIAutomation`) then checks, and the program
prints `combobox gate: PASS` or `combobox gate: FAIL <what>` and exits 0 or 1:

1. `ElementFromHandle` on the window, then `FindAll` over its descendants: the combobox is a
   `ComboBox` named "Fruit", the list box a `List`, and its three options `ListItem`s (Apple,
   Banana, Cherry) whose parent is the list box.
2. The combobox offers ExpandCollapse and reads `ExpandCollapseState_Expanded`, and offers Value
   and reads "Banana", the active option's name.
3. Each option offers SelectionItem; only the option marked selected reads `IsSelected`.
4. With a `SelectionItem_ElementSelected` handler registered, the window pushes the combobox
   again pointing at Cherry while focus stays in it: the handler is told about the Cherry
   option (its AutomationId is its scene id) within 5 s, and about no other element.
5. The window pushes the combobox collapsed: it reads `ExpandCollapseState_Collapsed`.

`win32_uia_combobox_gate.exe --hold <seconds>` keeps the window up after the checks with the
combobox focused, for a person to listen to it with Narrator. Runs that hold are not the gate.
The real-app Narrator check (Ember on the Windows VM) follows when Ember runs there.

CI: the `windows-shared C (MSVC compile and test)` job in `extended-window-windows-shared.yml`
builds and runs the gate on windows-2022 and windows-2025 after the shared test.

## Tests (written first)

- **common:** `declaredDescriptionOf` reads role, open state and option name;
  `activeOptionIndex` finds the option by id whatever is typed, and none for an unknown id. `ComboboxAccessibilityTest`: the list box's selected children are the active
  option and the combobox links to the list box.
- **Linux (common AtspiTest):** a combobox is `COMBO_BOX` and expandable, the list holding its
  option is `LIST_BOX`, the combobox's node names the option as its active descendant, and the
  bridge's diff sends `ActiveDescendantChanged` when it moves.
- **Windows (`win32_shared_test.c`):** `dxc_uia_active_option` finds the option by the
  id the combobox gives, whatever its value.
- **GraalVM macOS:** `AccessibilityRecordsTest` (the combobox's `linked` and the option's
  flag) and `check_combobox` in `appkit_window_test.m` (`AXLinkedUIElements` and
  `AXSelectedChildren` read back from AppKit).
- **Web (`webTest`):** a combobox, list box and options from their state descriptions get
  `role`, `aria-expanded` and an `aria-activedescendant` that names the option element.
- **Windows (UI Automation gate):** `win32_uia_combobox_gate.exe`, above.
