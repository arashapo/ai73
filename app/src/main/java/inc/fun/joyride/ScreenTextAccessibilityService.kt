package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Performs explicit user-requested actions on accessibility-exposed screen elements.
 * It does not continuously capture, store, or transmit screen content.
 */
class ScreenTextAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Read the currently accessible screen without copying it. */
    fun readVisibleScreenText(): String? {
        val root = rootInActiveWindow ?: return null
        val collected = LinkedHashSet<String>()
        collectText(root, collected)
        return collected.joinToString("\n").trim().take(MAX_COPY_CHARS).takeIf { it.isNotBlank() }
    }

    /**
     * Click a visible element by its accessible text or content description.
     * Only exact visible labels are considered; ambiguous matches are rejected and coordinates are never guessed.
     */
    fun clickVisibleText(label: String): Boolean {
        val query = label.trim()
        if (query.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        val candidates = root.findAccessibilityNodeInfosByText(query).orEmpty().filter { node ->
            node.text?.toString()?.trim()?.equals(query, ignoreCase = true) == true ||
                node.contentDescription?.toString()?.trim()?.equals(query, ignoreCase = true) == true
        }
        // Ambiguous labels are rejected rather than clicking an arbitrary match.
        if (candidates.size != 1) return false
        for (candidate in candidates) {
            var target: AccessibilityNodeInfo? = candidate
            var depth = 0
            while (target != null && depth++ < 8) {
                if (target.isClickable && target.isEnabled) {
                    if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                }
                target = target.parent
            }
        }
        return false
    }

    /** Focus a labelled editable field, then replace its contents with the supplied text. */
    fun typeIntoNamedField(label: String, value: String): Boolean {
        val query = label.trim()
        if (query.isBlank() || value.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        val candidates = root.findAccessibilityNodeInfosByText(query).orEmpty().filter { node ->
            node.text?.toString()?.trim()?.equals(query, ignoreCase = true) == true ||
                node.contentDescription?.toString()?.trim()?.equals(query, ignoreCase = true) == true
        }
        if (candidates.size != 1) return false
        for (candidate in candidates) {
            if (candidate.isEditable && candidate.isEnabled && !candidate.isPassword) {
                candidate.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                return setNodeText(candidate, value)
            }
            for (index in 0 until candidate.childCount) {
                val child = candidate.getChild(index) ?: continue
                if (child.isEditable && child.isEnabled && !child.isPassword) {
                    child.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    return setNodeText(child, value)
                }
            }
        }
        return false
    }

    private fun setNodeText(node: AccessibilityNodeInfo, value: String): Boolean {
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Enter text only into the currently focused editable field. */
    fun typeIntoFocusedField(value: String): Boolean {
        if (value.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!focused.isEditable || !focused.isEnabled || focused.isPassword) return false
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Scroll the first visible scrollable container in the requested direction. */
    fun scrollVisibleContent(down: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        return scrollFirstScrollable(root, down)
    }

    private fun scrollFirstScrollable(node: AccessibilityNodeInfo, down: Boolean): Boolean {
        if (node.isScrollable && node.isEnabled) {
            val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (node.performAction(action)) return true
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (scrollFirstScrollable(child, down)) return true
        }
        return false
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun copyVisibleScreenText(): Boolean {
        val root = rootInActiveWindow ?: return false
        val collected = LinkedHashSet<String>()
        collectText(root, collected)
        val text = collected.joinToString("\n").trim().take(MAX_COPY_CHARS)
        if (text.isBlank()) return false

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("متن صفحه", text))
        Toast.makeText(this, "متن قابل‌خواندن صفحه کپی شد.", Toast.LENGTH_SHORT).show()
        return true
    }

    private fun collectText(node: AccessibilityNodeInfo, output: MutableSet<String>) {
        if (node.isPassword) return
        val value = node.text?.toString()?.trim().orEmpty()
        if (value.isNotBlank() && value.length <= 4000) output.add(value)
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (description.isNotBlank() && description.length <= 1000) output.add(description)
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            try {
                collectText(child, output)
            } finally {
                child.recycle()
            }
        }
    }

    companion object {
        private const val MAX_COPY_CHARS = 20000
        @Volatile private var instance: ScreenTextAccessibilityService? = null

        fun copyFromActiveScreen(): Boolean = instance?.copyVisibleScreenText() ?: false
        fun readActiveScreenText(): String? = instance?.readVisibleScreenText()
        fun clickText(label: String): Boolean = instance?.clickVisibleText(label) ?: false
        fun typeText(value: String): Boolean = instance?.typeIntoFocusedField(value) ?: false
        fun typeTextInField(label: String, value: String): Boolean =
            instance?.typeIntoNamedField(label, value) ?: false
        fun scroll(down: Boolean): Boolean = instance?.scrollVisibleContent(down) ?: false
        fun goBack(): Boolean = instance?.goBack() ?: false
        fun goHome(): Boolean = instance?.goHome() ?: false
        fun isEnabled(): Boolean = instance != null
    }
}
