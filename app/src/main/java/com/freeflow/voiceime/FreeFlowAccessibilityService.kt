package com.freeflow.voiceime

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Types text into whatever field currently has input focus.
 *
 * Android gives no API for one app to write into another app's text field, so
 * this uses the Accessibility framework. Pasting is preferred because it
 * inserts at the cursor and leaves existing text alone; replacing the field
 * is only a fallback. It only ever writes; it never reads screen content out.
 */
class FreeFlowAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: FreeFlowAccessibilityService? = null

        fun insertText(text: String): Boolean = instance?.insert(text) ?: false

        fun isEnabled(context: Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.lowercase().contains("freeflowaccessibilityservice")
        }
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun insert(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findEditable(root)
            ?: return false

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("FreeFlow", text))

        // Preferred: paste at the cursor so a draft in the field survives.
        runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        if (node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return true

        // Fallback: rewrite the field with the old text plus the new.
        val existing = node.text?.toString().orEmpty()
        val combined = when {
            existing.isEmpty() -> text
            existing.endsWith(" ") || existing.endsWith("\n") -> existing + text
            else -> "$existing $text"
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }
}
