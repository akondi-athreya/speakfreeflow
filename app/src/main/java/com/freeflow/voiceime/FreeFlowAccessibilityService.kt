package com.freeflow.voiceime

import android.accessibilityservice.AccessibilityService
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

        /** True when any editable field can be found right now. */
        fun hasFocusedField(): Boolean = instance?.focusedNode() != null

        /** True when the field already holds this text, e.g. from the preview. */
        fun containsFocusedText(text: String): Boolean {
            val service = instance ?: return false
            val node = service.focusedNode() ?: return false
            val current = node.text?.toString().orEmpty()
            return text.isNotBlank() && current.contains(text.trim())
        }

        /** Replaces the focused field's text. Used for the live preview. */
        fun setFocusedText(text: String): Boolean {
            val service = instance ?: return false
            val node = service.focusedNode() ?: return false
            return service.setText(node, text)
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

    /**
     * Finds the field the user is typing in.
     *
     * Tapping the floating bubble can make our own overlay the active window,
     * which is why a plain rootInActiveWindow lookup reported "no field" at the
     * moment the user stopped talking. So: try the active window, then every
     * other interactive window except ours.
     */
    private fun focusedNode(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { editableIn(it) }?.let { return it }
        for (window in windows) {
            val root = window.root ?: continue
            if (root.packageName == packageName) continue
            editableIn(root)?.let { return it }
        }
        return null
    }

    private fun editableIn(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
        // Never dictate into a password field, and never read one back.
        if (node == null || node.isPassword) return null
        return node
    }

    /**
     * Writes straight into the field. No clipboard, so nothing is copied and
     * no "copied" toast appears; the text only ever goes where the caret is.
     */
    private fun insert(text: String): Boolean {
        val node = focusedNode() ?: return false
        // Default: write only our text. Reading the field risks picking up a
        // placeholder, which then shows up as a prefix.
        if (!Prefs.appendToField(applicationContext)) {
            return setText(node, text)
        }
        val existing = readableText(node).trimEnd()
        val combined = when {
            existing.isEmpty() -> text
            existing.endsWith(" ") || existing.endsWith("\n") -> existing + text
            else -> "$existing $text"
        }
        return setText(node, combined)
    }

    private fun readableText(node: AccessibilityNodeInfo): String {
        val raw = node.text?.toString().orEmpty()
        if (raw.isBlank()) return ""
        return if (isShowingPlaceholder(node, raw)) "" else raw
    }

    private fun setText(node: AccessibilityNodeInfo, value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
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
