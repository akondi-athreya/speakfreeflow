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

        /**
         * Current text of the focused editable field, or null if unreadable.
         *
         * An empty field reports its placeholder as its text through
         * accessibility. There is no reliable list of placeholder strings, so
         * three generic signals are used instead: Android 13's
         * isShowingHintText(), the node's own hint text, and its content
         * description.
         */
        fun focusedText(): String? {
            val node = instance?.focusedNode() ?: return null
            val raw = node.text?.toString().orEmpty()
            if (raw.isBlank()) return ""
            if (isShowingPlaceholder(node, raw)) return ""
            return raw
        }

        private fun normalize(value: String): String =
            value.trim().trimEnd('.', '\u2026', '\u00b7', ' ').lowercase()

        private fun isShowingPlaceholder(node: AccessibilityNodeInfo, raw: String): Boolean {
            // Android 13+ states this outright.
            if (android.os.Build.VERSION.SDK_INT >= 33 && node.isShowingHintText) return true

            val value = normalize(raw)
            if (value.isEmpty()) return false

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val hint = node.hintText?.toString()
                if (!hint.isNullOrBlank() && normalize(hint) == value) return true
            }
            val description = node.contentDescription?.toString()
            if (!description.isNullOrBlank() && normalize(description) == value) return true

            return false
        }

        /** Replaces the focused field's text. Used for the live preview. */
        fun setFocusedText(text: String): Boolean {
            val node = instance?.focusedNode() ?: return false
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }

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

    private fun focusedNode(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
    }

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
