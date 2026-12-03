# Describing only what changed to screen readers (compose-rust #1148, NFR-9)

## What is wrong

While a reader is listening (VoiceOver, Narrator, Orca, or any client of the accessibility
API), `ComposeWindowHost.describeForReaders` runs after every frame that drew:

1. `AccessibilityCache.pushIfChanged(afterDrawing = true)` calls
   `SceneSemantics.describe`.
2. `describe` walks every semantics node of every owner (`describeTree`) and builds a new
   `AccessibleElement` for each one: label, role, states, actions, and bounds in window
   points.
3. The cache compares the whole new list with the last one and pushes it to the platform only
   if they differ.

The list is pushed only when it differs, but the walk and the comparison happen on every frame.
Profiling a release macOS build (dioxus-compose, xctrace) measured 1.01 ms of the UI thread per
frame in `describeForReaders` → `describeTree` → `describe(SemanticsNode)`, where pure Compose
spends nothing. During an animation that describes nothing new, all of that work is wasted.
The double clock (#365) doubled it.

The walk runs after every drawn frame on the assumption that a control can move without the
semantics listener being told. In fact it is told: `onLayoutChange` comes for every layout node
whose size, place or layer transform changed. What the listener does not say is which semantics
nodes that layout node carries. This design answers that question instead of walking the whole
tree.

## The rule

What is told to a reader is worked out from what changed, and nothing is worked out when
nothing changed:

- **A frame with no change does nothing.** No change means no semantics change and no layout
  change. Such a frame describes no node, compares nothing and pushes nothing. This is the
  common case: an animation that draws, or a caret that blinks.
- **A layout change** re-describes only the semantics nodes it can have moved. The scene
  reports `onLayoutChange(owner, id)` for any layout node, with or without semantics, whenever its
  size, place or layer transform changes. So `id` is often a node with no semantics, such as the
  `Box` a spinner rotates in `graphicsLayer`. The nodes it can have moved are the topmost semantics
  nodes at or below it. Each of those is re-described together with its descendants, because a
  node's window bounds include its ancestors' places. A layout node with no semantics below it
  moves nothing a reader is told about, so a spinner costs nothing.
- **A semantics change** re-describes that owner's tree once. `onSemanticsChange` names the owner,
  not the node. A node's description also depends on its neighbours: a tab group is a group
  because its children are tabs, and a menu item is one because its popup is a menu. So the
  owner's whole tree is described again and compared, element by element, with the description
  kept from last time. Only the elements that differ are pushed. This happens when Compose says
  semantics changed, which an animation that changes no text, role or state never does.
- **The platform receives a delta:** the elements that changed or were added, and the ids that
  went away. `WindowPlatform.updateAccessibility(changed, removed, all)` is new. `all` is the whole
  list after the change. The default passes it to the existing `setAccessibility(list)`, so a
  platform that only takes whole lists keeps working unchanged. A platform that can apply a
  delta element by element can override it.

### Cost bound (for compose-rust's SPEC, NFR-9)

- A frame with no semantics or layout change visits **0** nodes.
- A layout change visits the layout nodes under the node that changed, down to the first
  semantics node on each path. It then describes only those semantics nodes and their
  descendants.
- A semantics change visits the nodes of the owner that changed, once per change, not once per
  frame.
- Push size is the number of elements that changed, not the size of the tree.

### Finding the semantics nodes under a layout node

`SemanticsOwner` keeps every layout node by id and can walk down from it, but only internally
(`SemanticsOwner.get`, `SemanticsInfo.childrenInfo`). The fork adds one function to Compose UI,
marked `@InternalComposeUiApi` like the scene's other entry points:

```kotlin
@InternalComposeUiApi
fun SemanticsOwner.forEachSemanticsNodeMovedBy(layoutNodeId: Int, known: (Int) -> Boolean, block: (Int) -> Unit)
```

It starts at the layout node with that id and walks down through its layout children. Each time
it reaches a node whose id `known` accepts, it calls `block` with that id and goes no deeper below
it. `known` is the scene's own table of the semantics nodes it described. A node merged into its
parent is not in that table, so the walk passes through it, as it does through a node with no
semantics.

A `graphicsLayer` translation, rotation or scale does report a layout change
(`NodeCoordinator.updateLayerParameters`, when the layer's positional properties change). So
motion drawn in a layer reaches readers too, and costs only the subtrees under the moving layer.

## Platforms

All five get updates only when something a reader is told changed. All five keep the default
(`all` → `setAccessibility`). The cost per frame was the Kotlin walk, and that walk is gone. What
the platform does with a list only runs on a real change: `AppKitAccessibilityTree.update`
already matches elements by key and posts notifications only for what differs. An override that
applies `changed` and `removed` directly is left until a measurement shows the platform side
costs something:

- K/N macOS (`AppKitAccessibilityTree.update`)
- GraalVM macOS (`AppKitWindowPlatform.setAccessibility`)
- GraalVM Windows / UIA (`Win32GraalWindow.setAccessibility`)
- K/N Linux and GraalVM Linux / AT-SPI (`X11Window.setAccessibility`)

The GraalVM renderer's own walk (`renderer/desktop/src/AppKitAccessibility.kt` `describeTree`)
lives in compose-rust, so the same change has to be made there too.

## Tests (written first)

- **Scene:** a reader listening, and an infinite animation that changes no semantics. After the
  first frame, any number of frames describe 0 nodes (a counter on `SemanticsNode.describe`) and
  push nothing.
- **Scene:** a change to one node's text pushes a delta of exactly that one element and no
  removals.
- **Scene:** a layout change to a container re-describes that container and its descendants
  only. A sibling outside it is not described again.
- **Scene:** a spinner rotated in `graphicsLayer`, with no semantics under it, describes 0 nodes
  per frame. A labelled control moved by a `graphicsLayer` translation reaches the platform at
  its new place.
- **Compose UI (skikoTest):** `forEachSemanticsNodeMovedBy` gives the topmost known semantics nodes
  under a layout node, passes through nodes without semantics and through merged nodes, and
  gives nothing for a leaf with no semantics.
- **Scene:** removing a node pushes its id in `removed`.
- **Scene:** the default `updateAccessibility` gives a whole-list platform the same list a full
  walk would have given (equivalence over a scripted sequence of changes).
- **native/macos:** with the reader listening, a 2 s animation in a real window gives
  `AppKitAccessibilityTree.update` nothing.
