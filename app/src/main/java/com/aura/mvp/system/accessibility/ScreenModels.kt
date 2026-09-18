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
    /** Whether this element is enabled */
    val isEnabled: Boolean = true,
    /** Whether this element is currently focused */
    val isFocused: Boolean = false,
    /** Screen bounds as [left, top, right, bottom] */
    val bounds: List<Int> = emptyList(),
    /** Indices of child nodes in the flat list (for structural context) */
    val childIndices: List<Int> = emptyList()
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
