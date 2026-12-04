package com.aura.mvp.system.accessibility

import kotlinx.serialization.Serializable

/**
 * Compact representation of a single UI element from the accessibility tree.
 *
 * This is what the LLM "sees" — a flat list of these nodes with enough info
 * to decide which element to interact with next.
 *
 * Design decisions:
 * - [nodeId] is a stable per-cycle identifier (e.g. "n0", "n1", ...) so the LLM
 *   can reference elements without needing to understand Android internals.
 * - Only interactive/visible nodes are included to keep context size manageable.
 * - [bounds] uses screen coordinates so the vision fallback and the tree path
 *   can both reference the same spatial layout.
 */
@Serializable
data class ScreenNode(
    /** Stable per-cycle ID for LLM reference (e.g. "n0", "n1") */
    val nodeId: String,
    /** Visible text of the element, if any */
    val text: String? = null,
    /** Content description (accessibility label), if any */
    val contentDescription: String? = null,
    /** Android view class name (e.g. "android.widget.Button") */
    val className: String? = null,
    /** Resource ID of the view (e.g. "com.google.android.apps.photos:id/search") */
    val viewIdResourceName: String? = null,
    /** Whether this element can be clicked */
    val isClickable: Boolean = false,
    /** Whether this element can receive text input */
    val isEditable: Boolean = false,
    /** Whether this element is scrollable */
    val isScrollable: Boolean = false,
    /** Whether this element is currently checked (for toggles) */
    val isChecked: Boolean = false,
    /** Whether this element is a toggle-like control (checkbox, switch...) or is selected (tabs, chips) */
    val isCheckable: Boolean = false,
    val isSelected: Boolean = false,
    /** Whether this element is enabled */
    val isEnabled: Boolean = true,
    /** Whether this element is currently focused */
    val isFocused: Boolean = false,
    /** Screen bounds as [left, top, right, bottom] */
    val bounds: List<Int> = emptyList(),
    /** Indices of child nodes in the flat list (for structural context) */
    val childIndices: List<Int> = emptyList(),
    /** Window and tree path preserve identity across multi-window snapshots. */
    val windowId: Int = -1,
    val treePath: List<Int> = emptyList()
)

/**
 * Complete snapshot of the screen state at a point in time.
 *
 * This is the primary input to the LLM at each step of the Perception-Action loop.
 */
@Serializable
data class ScreenState(
    /** Package name of the foreground app (e.g. "com.google.android.apps.photos") */
    val activePackage: String? = null,
    /** Activity class name, if available */
    val activeActivity: String? = null,
    /** Flat list of all relevant UI nodes */
    val nodes: List<ScreenNode> = emptyList(),
    /** Number of nodes that were filtered out (for diagnostics) */
    val filteredCount: Int = 0,
    /** Whether this state was captured via accessibility tree (true) or vision fallback (false) */
    val fromAccessibilityTree: Boolean = true,
    /** Hash of this state for loop detection */
    val stateHash: String = ""
)

/**
 * Resolves a [ScreenNode] from [ScreenState] using multiple fallback strategies:
 * 1. Exact match on nodeId (e.g. "n44")
 * 2. Numeric or missing prefix match (e.g. "44" -> "n44")
 * 3. Match against resource ID / viewIdResourceName (e.g. "profile_tab", "entry")
 * 4. Match against text or content description (e.g. "Perfil", "Buscar")
 */
fun ScreenState.resolveNode(rawId: String?): ScreenNode? {
    if (rawId.isNullOrBlank()) return null
    val query = rawId.trim()
    val withPrefix = if (query.startsWith("n", ignoreCase = true)) query else "n$query"

    // 1. Direct nodeId match (e.g. "n44")
    nodes.firstOrNull { it.nodeId.equals(query, ignoreCase = true) }?.let { return it }

    // 2. Prefixed nodeId match (e.g. "44" -> "n44")
    nodes.firstOrNull { it.nodeId.equals(withPrefix, ignoreCase = true) }?.let { return it }

    // 3. Resource ID match (e.g. "profile_tab", "com.instagram.android:id/profile_tab")
    nodes.singleOrNull {
        val entry = it.viewIdResourceName?.substringAfter(":id/") ?: ""
        entry.equals(query, ignoreCase = true)
    }?.let { return it }

    nodes.singleOrNull {
        val res = it.viewIdResourceName ?: ""
        res.endsWith("/$query", ignoreCase = true) || res.equals(query, ignoreCase = true)
    }?.let { return it }

    // 4. Content description or text match (case-insensitive)
    nodes.singleOrNull {
        it.contentDescription?.equals(query, ignoreCase = true) == true ||
        it.text?.equals(query, ignoreCase = true) == true
    }?.let { return it }

    return null
}


/** Compare observable identity, never the transient n0/n1 enumeration. */
internal fun ScreenNode.matchesControl(other: ScreenNode): Boolean =
    windowId == other.windowId && text == other.text &&
        contentDescription == other.contentDescription && viewIdResourceName == other.viewIdResourceName &&
        className == other.className && isEditable == other.isEditable &&
        isClickable == other.isClickable && bounds == other.bounds && other.isEnabled
