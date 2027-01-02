@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package org.thisisthepy.compose.window.scene

import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.forEachSemanticsNodeMovedBy
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import org.thisisthepy.compose.window.AccessibleAction
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.AccessibleState
import org.thisisthepy.compose.window.ElementRole
import org.thisisthepy.compose.window.declaredDescriptionOf

/**
 * The scene's semantics, flattened into what a reader is told about each control, and kept up
 * to date from what changed (docs/accessibility-deltas.md).
 *
 * The scene reports changes to one listener; this is that listener, and it remembers every
 * owner it hears of in every callback, because the first it hears of is not always an
 * "appended" one. It describes nothing itself when told: bounds read inside a callback are
 * empty, so a change is only noted, and [update] works it out after the next frame, when
 * everything is placed. A semantics change describes that owner's tree again; a layout change
 * describes only the semantics nodes under the layout node that changed; nothing else describes
 * anything. [others] hear every change too, for a platform that keeps a tree of its own as well
 * (an AT-SPI server beside the AX elements).
 */
class SceneSemantics(
    private vararg val others: PlatformContext.SemanticsOwnerListener,
) : PlatformContext.SemanticsOwnerListener {
    private val trees = LinkedHashMap<SemanticsOwner, OwnerTree>()
    /** Trees of owners that went away, whose elements the platform has not yet been told are gone. */
    private val gone = ArrayList<OwnerTree>()

    /** The id of every node described, while a test is counting; null otherwise. */
    internal var describedLog: MutableList<Int>? = null

    /** Whether anything a reader is told can have changed since the last [update]. */
    val changed: Boolean get() = gone.isNotEmpty() || trees.values.any { it.stale || it.moved.isNotEmpty() }

    override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) {
        tree(semanticsOwner).stale = true
        for (other in others) other.onSemanticsOwnerAppended(semanticsOwner)
    }

    override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) {
        trees.remove(semanticsOwner)?.let { gone += it }
        for (other in others) other.onSemanticsOwnerRemoved(semanticsOwner)
    }

    override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {
        tree(semanticsOwner).stale = true
        for (other in others) other.onSemanticsChange(semanticsOwner)
    }

    override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {
        tree(semanticsOwner).moved += semanticsNodeId
        for (other in others) other.onLayoutChange(semanticsOwner, semanticsNodeId)
    }

    private fun tree(owner: SemanticsOwner): OwnerTree = trees.getOrPut(owner) { OwnerTree(owner) }

    /**
     * Describes every tree again at the next [update], as when a reader starts listening: what
     * changed while nobody listened was not followed. The platform still gets only what differs
     * from what it was last given.
     */
    fun resync() {
        for (tree in trees.values) tree.stale = true
    }

    /**
     * What changed since the last update, worked out from what the scene reported, or null when
     * nothing a reader is told changed. Called after a frame, when everything is placed;
     * [density] is pixels to a window point.
     */
    fun update(density: Float): AccessibilityUpdate? {
        val changed = ArrayList<AccessibleElement>()
        val removed = ArrayList<Int>()
        for (tree in gone) tree.forEachElement { removed += it.id }
        gone.clear()
        // Only a semantics change can move what a combobox points at, and no element differs by it
        // until the option's id is filled in below.
        val said = trees.values.any { it.stale }
        for (tree in trees.values) tree.update(density, changed, removed)
        if (changed.isEmpty() && removed.isEmpty() && !said) return null
        val all = ArrayList<AccessibleElement>()
        for (tree in trees.values) tree.forEachElement { all += it }
        val names = HashMap<Int, String>()
        for (tree in trees.values) tree.collectActiveOptions(names)
        pointAtOptions(all, names, changed)
        if (changed.isEmpty() && removed.isEmpty()) return null
        return AccessibilityUpdate(changed, removed, all)
    }

    /** The option each combobox was last said to point at, by the combobox's id. */
    private var pointedAt: Map<Int, Int> = emptyMap()

    /**
     * Gives every combobox in [all] the id of the option it points at. A state description can
     * only name the option ([names], by the combobox's id), and the option is often in a popup's
     * own tree, so it is looked up once every tree is described. A combobox that points at another
     * element than before goes into [changed] even when nothing else about it did.
     */
    private fun pointAtOptions(
        all: MutableList<AccessibleElement>,
        names: Map<Int, String>,
        changed: MutableList<AccessibleElement>,
    ) {
        val now = HashMap<Int, Int>()
        if (names.isNotEmpty()) {
            for (index in all.indices) {
                val name = names[all[index].id] ?: continue
                val option = optionNamed(all, name)
                if (option >= 0) {
                    all[index] = all[index].copy(activeOptionId = option)
                    now[all[index].id] = option
                }
            }
        }
        val moved = (now.keys + pointedAt.keys).filterTo(HashSet()) { now[it] != pointedAt[it] }
        pointedAt = now
        if (now.isEmpty() && moved.isEmpty()) return
        val ids = changed.mapTo(HashSet()) { it.id }
        ids += moved
        changed.clear()
        all.filterTo(changed) { it.id in ids }
    }

    /** The id of the option called [name], a selected one first where several are, or -1. */
    private fun optionNamed(elements: List<AccessibleElement>, name: String): Int {
        val called = elements.filter { it.role == ElementRole.LIST_ITEM && it.label == name }
        return (called.firstOrNull { it.states and AccessibleState.SELECTED != 0 } ?: called.firstOrNull())?.id ?: -1
    }

    /** Every control a reader is told about, described from scratch; [update] keeps nothing of it. */
    fun describe(density: Float): List<AccessibleElement> {
        val found = ArrayList<AccessibleElement>()
        val names = HashMap<Int, String>()
        for (owner in trees.keys) {
            walk(owner.rootSemanticsNode, -1) { node, parentId ->
                node.describe(parentId, density)?.also { element ->
                    found += element
                    node.activeOptionName(element)?.let { names[element.id] = it }
                }
            }
        }
        for (index in found.indices) {
            val name = names[found[index].id] ?: continue
            found[index] = found[index].copy(activeOptionId = optionNamed(found, name))
        }
        return found
    }

    /** Whether a menu is open: a popup that is not a dialog and holds something to click. */
    fun menuOpen(): Boolean = trees.keys.any { owner ->
        owner.getAllSemanticsNodes(mergingEnabled = true).any { it.isMenu() }
    }

    /**
     * Does what a reader asked of the control with [id]: [action] is an [AccessibleAction]
     * value and [argument] the new value for [AccessibleAction.SET_VALUE]. Returns whether the
     * control offered it.
     */
    fun perform(id: Int, action: Int, argument: String?): Boolean {
        val node = trees.keys.firstNotNullOfOrNull { owner ->
            owner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { it.id == id }
        } ?: return false
        return node.config.perform(action, argument, node.size.height.toFloat(), node.size.width.toFloat())
    }

    /** One node as last described: the node, the id its element hangs from, and the element. */
    private class Kept(val node: SemanticsNode, val parentId: Int, val element: AccessibleElement?)

    /** One owner's tree, as last described, and what the scene said changed in it since. */
    private inner class OwnerTree(private val owner: SemanticsOwner) {
        /** Every node of the tree by id, in the tree's order, scaffolding included. */
        private var kept = LinkedHashMap<Int, Kept>()
        /** Set when its semantics changed: the whole tree is described again. */
        var stale = true
        /** Layout nodes whose size, place or layer changed since the last update. */
        val moved = HashSet<Int>()

        fun forEachElement(block: (AccessibleElement) -> Unit) {
            for (k in kept.values) k.element?.let(block)
        }

        /** The name of the option each combobox of this tree points at, by the combobox's id. */
        fun collectActiveOptions(into: MutableMap<Int, String>) {
            for (k in kept.values) {
                val element = k.element ?: continue
                k.node.activeOptionName(element)?.let { into[element.id] = it }
            }
        }

        fun update(density: Float, changed: MutableList<AccessibleElement>, removed: MutableList<Int>) {
            if (stale) {
                describeAll(density, changed, removed)
                return
            }
            if (moved.isEmpty()) return
            val roots = LinkedHashSet<Int>()
            for (id in moved) owner.forEachSemanticsNodeMovedBy(id, kept::containsKey) { roots += it }
            moved.clear()
            val done = HashSet<Int>()
            for (root in roots) {
                if (root in done) continue
                val from = kept.getValue(root)
                // A layout change moves nodes; it neither adds nor removes any, which a semantics
                // change reports. A node that is not in the tree as kept means one came without
                // that report, and the tree is described again whole.
                var lost = false
                walk(from.node, from.parentId) { node, parentId ->
                    val before = kept[node.id]
                    if (before == null) {
                        lost = true
                        null
                    } else {
                        done += node.id
                        // Whether a node is told to a reader at all depends on its semantics, not
                        // on where it is (describe), and a semantics change marks the tree stale.
                        // So a node that was only arrangement still is, and a layer that turns on
                        // every frame (a spinner) describes nothing.
                        if (before.element == null) {
                            kept[node.id] = Kept(node, parentId, null)
                            null
                        } else {
                            redescribe(node, parentId, density, changed)
                        }
                    }
                }
                if (lost) {
                    describeAll(density, changed, removed)
                    return
                }
            }
        }

        private fun redescribe(node: SemanticsNode, parentId: Int, density: Float, changed: MutableList<AccessibleElement>): AccessibleElement? {
            describedLog?.add(node.id)
            val element = node.describe(parentId, density)
            val before = kept[node.id]?.element
            kept[node.id] = Kept(node, parentId, element)
            if (element != null && element != before) changed += element
            return element
        }

        private fun describeAll(density: Float, changed: MutableList<AccessibleElement>, removed: MutableList<Int>) {
            val before = kept
            kept = LinkedHashMap(before.size)
            walk(owner.rootSemanticsNode, -1) { node, parentId ->
                describedLog?.add(node.id)
                val element = node.describe(parentId, density)
                kept[node.id] = Kept(node, parentId, element)
                if (element != null && element != before[node.id]?.element) changed += element
                element
            }
            for ((id, k) in before) if (k.element != null && kept[id]?.element == null) removed += id
            stale = false
            moved.clear()
        }
    }
}

/**
 * What changed in what a reader is told: [changed] the elements that are new or differ, in the
 * tree's order; [removed] the ids of those that went away; [all] the whole list after it.
 */
class AccessibilityUpdate(
    val changed: List<AccessibleElement>,
    val removed: List<Int>,
    val all: List<AccessibleElement>,
)

/**
 * Walks [node] and its children in the tree's order, handing each to [visit] with the id its
 * element hangs from. A node [visit] gives no element for is scaffolding: its children hang
 * from the nearest ancestor that has one, starting at [parentId].
 */
private inline fun walk(node: SemanticsNode, parentId: Int, visit: (SemanticsNode, Int) -> AccessibleElement?) {
    val pending = ArrayList<Pair<SemanticsNode, Int>>()
    pending += node to parentId
    while (pending.isNotEmpty()) {
        val (at, hangsFrom) = pending.removeAt(pending.lastIndex)
        val childParent = visit(at, hangsFrom)?.id ?: hangsFrom
        val children = at.children
        for (i in children.indices.reversed()) pending += children[i] to childParent
    }
}

/**
 * Where an application that declares roles of its own tells the scene what a node is.
 *
 * Compose names only a few roles (a button, a checkbox, a tab). A toolkit drawn with Compose
 * often knows more: that a node is a group, a list, a tab list, an outline, a menu. It keeps
 * that in a semantics property of its own, which this module cannot name. [of] is asked for
 * every node, before the scene falls back on what it can infer, and answers an [ElementRole]
 * value or null for a node it has nothing to say about.
 */
public object SceneDeclaredElementRoles {
    public var of: ((androidx.compose.ui.semantics.SemanticsConfiguration) -> Int?)? = null
}

/** The name of the option this node, told as [element], points at, for a combobox that says one. */
private fun SemanticsNode.activeOptionName(element: AccessibleElement): String? =
    if (element.role != ElementRole.COMBO_BOX) null
    else declaredDescriptionOf(config.getOrNull(SemanticsProperties.StateDescription))?.activeOption

/** What a reader is told about one node, or null for a node that is only arrangement. */
internal fun SemanticsNode.describe(parentId: Int, density: Float): AccessibleElement? {
    val config = config
    if (config.getOrNull(SemanticsProperties.HideFromAccessibility) != null) return null
    val editable = config.getOrNull(SemanticsProperties.EditableText)
    val label = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
        ?: editable?.text
    val composeRole = config.getOrNull(SemanticsProperties.Role)
    val declared = SceneDeclaredElementRoles.of?.invoke(config)
    // A combobox, list box or option that says so in its state description, as compose-rust
    // writes it (#419): the role, whether it is open, and the option a combobox points at.
    val described = declaredDescriptionOf(config.getOrNull(SemanticsProperties.StateDescription))
    val toggle = config.getOrNull(SemanticsProperties.ToggleableState)
    val range = config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
    val canClick = config.getOrNull(SemanticsActions.OnClick) != null
    val canSetText = config.getOrNull(SemanticsActions.SetText) != null
    val canSetProgress = config.getOrNull(SemanticsActions.SetProgress) != null
    val canExpand = config.getOrNull(SemanticsActions.Expand) != null
    val canCollapse = config.getOrNull(SemanticsActions.Collapse) != null
    val expandable = canExpand || canCollapse
    val collectionItem = config.getOrNull(SemanticsProperties.CollectionItemInfo) != null
    val inMenu = canClick && insideMenu()
    val role = when {
        composeRole == Role.Button -> ElementRole.BUTTON
        composeRole == Role.Checkbox -> ElementRole.CHECKBOX
        composeRole == Role.Switch -> ElementRole.SWITCH
        composeRole == Role.RadioButton -> ElementRole.RADIO_BUTTON
        composeRole == Role.Tab -> ElementRole.TAB
        composeRole == Role.Image -> ElementRole.IMAGE
        composeRole == Role.DropdownList -> ElementRole.COMBO_BOX
        declared != null -> declared
        described != null -> described.role
        editable != null -> ElementRole.FIELD
        range != null -> if (canSetProgress) ElementRole.SLIDER else ElementRole.PROGRESS
        toggle != null -> ElementRole.CHECKBOX
        isTabGroup() -> ElementRole.TAB_GROUP
        config.getOrNull(SemanticsProperties.CollectionInfo) != null ->
            if (children.any { it.isOutlineRow() }) ElementRole.OUTLINE else ElementRole.LIST
        collectionItem -> if (expandable) ElementRole.OUTLINE_ROW else ElementRole.LIST_ITEM
        isMenu() -> ElementRole.MENU
        inMenu -> ElementRole.MENU_ITEM
        canClick -> ElementRole.BUTTON
        config.getOrNull(SemanticsProperties.Heading) != null && label != null -> ElementRole.HEADING
        label != null -> ElementRole.TEXT
        else -> return null
    }

    var states = 0
    if (config.getOrNull(SemanticsProperties.Disabled) == null) states = states or AccessibleState.ENABLED
    val focused = config.getOrNull(SemanticsProperties.Focused)
    if (focused == true) states = states or AccessibleState.FOCUSED
    if (focused != null || config.getOrNull(SemanticsActions.RequestFocus) != null) states = states or AccessibleState.FOCUSABLE
    if (toggle != null) {
        states = states or AccessibleState.CHECKABLE
        when (toggle) {
            ToggleableState.On -> states = states or AccessibleState.CHECKED
            ToggleableState.Indeterminate -> states = states or AccessibleState.MIXED
            ToggleableState.Off -> {}
        }
    }
    if (config.getOrNull(SemanticsProperties.Selected) == true) states = states or AccessibleState.SELECTED
    // Compose has no expanded property: what it can do says which way it is, as on Android.
    if (expandable) {
        states = states or AccessibleState.EXPANDABLE
        if (canCollapse && !canExpand) states = states or AccessibleState.EXPANDED
    }
    when (described?.expanded) {
        null -> if (described?.hasPopup == true) states = states or AccessibleState.EXPANDABLE
        true -> states = states or AccessibleState.EXPANDABLE or AccessibleState.EXPANDED
        false -> states = states or AccessibleState.EXPANDABLE
    }
    val password = config.getOrNull(SemanticsProperties.Password) != null
    if (editable != null) {
        states = states or if (canSetText) AccessibleState.EDITABLE else AccessibleState.READ_ONLY
        if (password) states = states or AccessibleState.PASSWORD
    }

    var actions = 0
    if (canClick) actions = actions or AccessibleAction.PRESS
    if (config.getOrNull(SemanticsActions.RequestFocus) != null) actions = actions or AccessibleAction.FOCUS
    if (canSetText) actions = actions or AccessibleAction.SET_VALUE
    if (canSetProgress) {
        actions = actions or AccessibleAction.SET_VALUE or AccessibleAction.INCREMENT or AccessibleAction.DECREMENT
    }
    if (config.getOrNull(SemanticsActions.ScrollBy) != null) {
        actions = actions or AccessibleAction.SCROLL_FORWARD or AccessibleAction.SCROLL_BACKWARD
    }
    if (config.getOrNull(SemanticsActions.OnLongClick) != null) actions = actions or AccessibleAction.SHOW_MENU
    if (canExpand) actions = actions or AccessibleAction.EXPAND
    if (canCollapse) actions = actions or AccessibleAction.COLLAPSE

    val value = when {
        // A password is announced by its length, never its letters.
        editable != null && password -> "•".repeat(editable.text.length)
        editable != null -> editable.text
        range != null -> config.getOrNull(SemanticsProperties.StateDescription) ?: range.current.toString()
        // The role and open state are said natively; what is left is the option it points at.
        described != null -> described.activeOption
        else -> config.getOrNull(SemanticsProperties.StateDescription)
    }
    val hint = config.getOrNull(SemanticsActions.OnClick)?.label

    val bounds = boundsInRoot
    return AccessibleElement(
        role = role,
        x = bounds.left / density,
        y = bounds.top / density,
        width = bounds.width / density,
        height = bounds.height / density,
        label = label ?: "",
        id = id,
        parentId = parentId,
        value = value,
        hint = hint,
        states = states,
        actions = actions,
        rangeMin = range?.range?.start,
        rangeMax = range?.range?.endInclusive,
        rangeValue = range?.current,
        rowCount = config.rowCount(),
        rowIndex = rowIndex(),
    )
}

/**
 * How many rows a collection in one line says it has, down or across, or -1 where it does not
 * say. A grid of several rows and columns has no one count its items are numbered in.
 */
private fun SemanticsConfiguration.rowCount(): Int {
    val info = getOrNull(SemanticsProperties.CollectionInfo) ?: return -1
    return when {
        info.columnCount == 1 -> info.rowCount
        info.rowCount == 1 -> info.columnCount
        else -> -1
    }.coerceAtLeast(-1)
}

/** Which row of the collection around it an item is, along the collection's one line, or -1. */
private fun SemanticsNode.rowIndex(): Int {
    val item = config.getOrNull(SemanticsProperties.CollectionItemInfo) ?: return -1
    var at = parent
    while (at != null) {
        val info = at.config.getOrNull(SemanticsProperties.CollectionInfo)
        if (info != null) {
            return when {
                info.columnCount == 1 -> item.rowIndex
                info.rowCount == 1 -> item.columnIndex
                else -> -1
            }.coerceAtLeast(-1)
        }
        at = at.parent
    }
    return -1
}

/**
 * A tab row: a selectable group (what Material's tab rows set) or a collection whose
 * children include a [Role.Tab]. Compose has no tab group role of its own.
 */
private fun SemanticsNode.isTabGroup(): Boolean =
    (config.getOrNull(SemanticsProperties.SelectableGroup) != null ||
        config.getOrNull(SemanticsProperties.CollectionInfo) != null) &&
        children.any { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }

/** A collection item that opens and closes: a row of a tree. */
private fun SemanticsNode.isOutlineRow(): Boolean =
    config.getOrNull(SemanticsProperties.CollectionItemInfo) != null &&
        (config.getOrNull(SemanticsActions.Expand) != null || config.getOrNull(SemanticsActions.Collapse) != null)

/**
 * A menu. Compose has no menu role, so this is the shape a dropdown or context menu takes:
 * a popup that is not a dialog, holding something to click.
 */
private fun SemanticsNode.isMenu(): Boolean {
    if (config.getOrNull(SemanticsProperties.IsPopup) == null) return false
    if (config.getOrNull(SemanticsProperties.IsDialog) != null) return false
    fun clickable(node: SemanticsNode): Boolean =
        node.config.getOrNull(SemanticsActions.OnClick) != null || node.children.any(::clickable)
    return children.any(::clickable)
}

/** Inside a [isMenu] popup: the nearest popup or dialog above it is a menu. */
private fun SemanticsNode.insideMenu(): Boolean {
    var at = parent
    while (at != null) {
        if (at.config.getOrNull(SemanticsProperties.IsPopup) != null ||
            at.config.getOrNull(SemanticsProperties.IsDialog) != null
        ) return at.isMenu()
        at = at.parent
    }
    return false
}

/**
 * Runs the semantics action an [AccessibleAction] stands for. [height] and [width] are the
 * node's size in pixels, the distance one page of scrolling moves.
 */
internal fun SemanticsConfiguration.perform(action: Int, argument: String?, height: Float, width: Float): Boolean {
    fun stepped(sign: Int): Boolean {
        val range = getOrNull(SemanticsProperties.ProgressBarRangeInfo) ?: return false
        val set = getOrNull(SemanticsActions.SetProgress)?.action ?: return false
        val span = range.range.endInclusive - range.range.start
        val step = if (range.steps > 0) span / (range.steps + 1) else span / 20f
        val next = (range.current + sign * step).coerceIn(range.range.start, range.range.endInclusive)
        return set(next)
    }
    fun scrolled(sign: Int): Boolean {
        val scroll = getOrNull(SemanticsActions.ScrollBy)?.action ?: return false
        val vertical = getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null ||
            getOrNull(SemanticsProperties.HorizontalScrollAxisRange) == null
        return if (vertical) scroll(0f, sign * height) else scroll(sign * width, 0f)
    }
    return when (action) {
        AccessibleAction.PRESS -> getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
        AccessibleAction.FOCUS -> getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() ?: false
        AccessibleAction.SET_VALUE -> {
            val text = argument ?: return false
            getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text))
                ?: text.toFloatOrNull()?.let { getOrNull(SemanticsActions.SetProgress)?.action?.invoke(it) }
                ?: false
        }
        AccessibleAction.INCREMENT -> stepped(+1)
        AccessibleAction.DECREMENT -> stepped(-1)
        AccessibleAction.SCROLL_FORWARD -> scrolled(+1)
        AccessibleAction.SCROLL_BACKWARD -> scrolled(-1)
        AccessibleAction.SHOW_MENU -> getOrNull(SemanticsActions.OnLongClick)?.action?.invoke() ?: false
        AccessibleAction.EXPAND -> getOrNull(SemanticsActions.Expand)?.action?.invoke() ?: false
        AccessibleAction.COLLAPSE -> getOrNull(SemanticsActions.Collapse)?.action?.invoke() ?: false
        else -> false
    }
}
