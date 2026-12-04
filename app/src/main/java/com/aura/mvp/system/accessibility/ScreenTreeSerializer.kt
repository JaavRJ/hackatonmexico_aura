package com.aura.mvp.system.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import timber.log.Timber
import java.security.MessageDigest

/**
 * Converts the Android accessibility tree into a compact [ScreenState] structure
 * that can be sent to the LLM for decision-making.
 *
 * This is the most critical component of the spike (Etapa 0). If this serializer
 * doesn't produce useful data, the entire agent architecture needs rethinking.
 *
 * Filtering strategy:
 * - Only include nodes that are visible on screen
 * - Only include nodes that are interactive (clickable, editable, scrollable)
 *   OR that carry text/contentDescription (for context)
 * - Prune purely structural containers that add no information
 * - Cap total node count to avoid exceeding LLM context limits
 *
 * @see ScreenNode
 * @see ScreenState
 */
class ScreenTreeSerializer {

    companion object {
        /** Maximum number of nodes to include in a single screen state */
        private const val MAX_NODES = 100

        /** Minimum number of interactive nodes to consider the tree "usable" */
        const val MIN_INTERACTIVE_THRESHOLD = 3
    }

    private var nodeCounter = 0

    /**
     * Serializes the accessibility tree from the given root into a [ScreenState].
     *
     * @param root The root [AccessibilityNodeInfo] from [AuraAccessibilityService.getScreenRoot]
     * @return A [ScreenState] with filtered, serialized nodes, or a state with empty nodes
     *         if the tree is unusable (signaling that the vision fallback should be used)
     */
    fun serialize(root: AccessibilityNodeInfo?): ScreenState {
        return serialize(if (root != null) listOf(root) else emptyList())
    }

    /**
     * Serializes the accessibility trees from the given list of roots into a unified [ScreenState].
     * Traverses prioritized windows (dialogs/popups first, then base activity) up to [MAX_NODES].
     */
    fun serialize(roots: List<AccessibilityNodeInfo>): ScreenState {
        if (roots.isEmpty()) {
            Timber.w("serialize: roots is empty — tree unavailable")
            return ScreenState(fromAccessibilityTree = false)
        }

        nodeCounter = 0
        val allNodes = mutableListOf<ScreenNode>()
        var totalTraversed = 0
        var activePackage: String? = null

        for (root in roots) {
            if (activePackage == null) {
                activePackage = root.packageName?.toString()
            }
            totalTraversed += traverseAndCollect(root, allNodes)
            if (allNodes.size >= MAX_NODES) break
        }

        val filteredCount = totalTraversed - allNodes.size
        val hash = computeStateHash(allNodes)

        val state = ScreenState(
            activePackage = activePackage,
            nodes = allNodes,
            filteredCount = filteredCount,
            fromAccessibilityTree = true,
            stateHash = hash
        )

        Timber.d(
            "serialize: ${allNodes.size} nodes kept, $filteredCount filtered out from ${roots.size} root(s), " +
            "package=$activePackage, hash=${hash.take(8)}"
        )

        return state
    }

    /**
     * Checks whether the serialized tree has enough interactive elements
     * to be useful for the LLM. If not, the vision fallback should be used.
     */
    fun isTreeUsable(state: ScreenState): Boolean {
        val interactiveCount = state.nodes.count {
            it.isClickable || it.isEditable || it.isScrollable
        }
        val usable = interactiveCount >= MIN_INTERACTIVE_THRESHOLD
        if (!usable) {
            Timber.w(
                "isTreeUsable: only $interactiveCount interactive nodes " +
                "(threshold: $MIN_INTERACTIVE_THRESHOLD) — tree is NOT usable"
            )
        }
        return usable
    }

    // ── Private helpers ─────────────────────────────────────────────

    /**
     * Recursively traverses the accessibility tree, collecting relevant nodes
     * into a flat list with stable IDs.
     *
     * @return Total number of nodes traversed (including filtered ones)
     */
    private fun traverseAndCollect(
        node: AccessibilityNodeInfo,
        result: MutableList<ScreenNode>,
        depth: Int = 0,
        treePath: List<Int> = emptyList()
    ): Int {
        var traversedCount = 1

        // Don't exceed the cap
        if (depth > 60 || result.size >= MAX_NODES) return traversedCount

        // Check if this node is relevant
        if (isRelevantNode(node)) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)

            // Resolve text: if interactive node has no direct text, extract from children
            val resolvedText = node.text?.toString()?.takeIf { it.isNotBlank() }?.take(200)
                ?: (if (node.isClickable || node.isEditable) collectTextRecursive(node) else null)

            val screenNode = ScreenNode(
                nodeId = "n${nodeCounter++}",
                text = resolvedText,
                contentDescription = node.contentDescription?.toString()?.take(200),
                className = node.className?.toString()?.substringAfterLast('.'),
                viewIdResourceName = node.viewIdResourceName,
                isClickable = node.isClickable,
                isEditable = node.isEditable,
                isScrollable = node.isScrollable,
                isChecked = node.isChecked,
                isCheckable = node.isCheckable,
                isSelected = node.isSelected,
                isEnabled = node.isEnabled,
                isFocused = node.isFocused,
                bounds = listOf(bounds.left, bounds.top, bounds.right, bounds.bottom),
                windowId = node.windowId,
                treePath = treePath
            )
            result.add(screenNode)

            // If this node is clickable and has no interactive children,
            // we have already consumed its text. We can skip duplicate child nodes.
            val resource = node.viewIdResourceName.orEmpty()
            val contactRow = resource.contains("row") && (resource.contains("contact") || resource.contains("conversation"))
            // Keep the actual contact-name child, not only the combined row label/message preview.
            if ((node.isClickable || node.isEditable) && !contactRow && !hasInteractiveDescendants(node)) {
                return traversedCount
            }
        }

        // Recurse into children
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            traversedCount += traverseAndCollect(child, result, depth + 1, treePath + i)
            child.recycle()
        }

        return traversedCount
    }

    private fun collectTextRecursive(node: AccessibilityNodeInfo): String? {
        val parts = mutableListOf<String>()
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val text = child.text?.toString()?.trim()
            val desc = child.contentDescription?.toString()?.trim()
            if (!text.isNullOrBlank()) parts.add(text)
            if (!desc.isNullOrBlank() && desc != text) parts.add(desc)

            if (text.isNullOrBlank() && desc.isNullOrBlank()) {
                val nested = collectTextRecursive(child)
                if (!nested.isNullOrBlank()) parts.add(nested)
            }
            child.recycle()
        }
        return if (parts.isNotEmpty()) parts.joinToString(" ").take(200) else null
    }

    private fun hasInteractiveDescendants(node: AccessibilityNodeInfo): Boolean {
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val isInteractive = child.isClickable || child.isEditable || child.isScrollable
            val hasMore = if (!isInteractive) hasInteractiveDescendants(child) else true
            child.recycle()
            if (isInteractive || hasMore) return true
        }
        return false
    }

    /**
     * Determines whether a node should be included in the serialized output.
     *
     * A node is relevant if:
     * - It has positive physical dimensions on screen, AND
     * - It is interactive (clickable/editable/scrollable), OR
     * - It carries text or a content description (provides context to the LLM)
     *
     * NOTE: We intentionally do NOT gate strictly on `node.isVisibleToUser` because when
     * an overlay window (like AURA's Conserje or TouchLock) is active, Android and OEM ROMs
     * (MIUI/HyperOS) report `isVisibleToUser == false` for ALL nodes in the underlying app window,
     * even though they are completely rendered and navigable.
     */
    private fun isRelevantNode(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)

        // Must have valid physical dimensions on screen
        if (bounds.width() <= 0 || bounds.height() <= 0) return false

        // Filter out elements scrolled completely off-screen
        if (bounds.bottom <= 0 || bounds.right <= 0) return false

        val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()

        // 1. Direct interactive controls (buttons, tabs, text fields, checkboxes)
        if (node.isClickable || node.isEditable || node.isScrollable) return true

        // 2. Informative elements providing textual context
        if (hasText) return true

        // Mute structural containers without text, description, or direct clickability
        // (even if scrollable) are NOT included as independent nodes to prevent bogus taps
        return false
    }

    /**
     * Computes a hash of the screen state for loop detection.
     * Uses the text/description/class of all nodes to create a fingerprint.
     */
    private fun computeStateHash(nodes: List<ScreenNode>): String {
        val content = nodes.joinToString("|") { node ->
            "${node.text ?: ""}:${node.contentDescription ?: ""}:${node.className ?: ""}:" +
            "${node.isClickable}:${node.isEditable}:${node.isEnabled}:${node.isChecked}:" +
            "${node.windowId}:${node.viewIdResourceName}:${node.bounds.joinToString(",")}"
        }
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(content.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
