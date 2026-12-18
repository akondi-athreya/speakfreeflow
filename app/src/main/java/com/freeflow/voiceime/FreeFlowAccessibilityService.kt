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
 * this uses the Accessibility framework: find the focused editable node, then
 * either replace its text (ACTION_SET_TEXT) or paste the clipboard into it.
 * It only ever writes; it never reads screen content back out.
 */
class FreeFlowAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: FreeFlowAccessibilityService? = null

        fun isConnected(): Boolean = instance != null

        /** Returns true if the text was inserted into a focused field. */
        fun insertText(text: String): Boolean {
            val service = instance ?: return false
            return service.insert(text)
        }

        fun isEnabled(context: Context): Boolean {
            val expected = "freeflowaccessibilityservice"
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.lowercase().contains(expected)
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

        val existing = node.text?.toString().orEmpty()
        val combined = when {
            existing.isEmpty() -> text
            existing.endsWith(" ") || existing.endsWith("\n") -> existing + text
            else -> "$existing $text"
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true

        // Some editors refuse ACTION_SET_TEXT but accept a paste.
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("FreeFlow", text))
        return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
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
