package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Reads visible, accessibility-exposed text from the active screen when explicitly
 * requested by the user, then copies it to the clipboard.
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
        fun isEnabled(): Boolean = instance != null
    }
}
