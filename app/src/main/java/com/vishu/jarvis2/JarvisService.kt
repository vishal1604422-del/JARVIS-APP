package com.vishu.jarvis2

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class JarvisService : AccessibilityService() {
    companion object { var i: JarvisService? = null }
    private val blocked = listOf("settings", "bank", "upi", "paytm", "phonepe", "gpay", "paisa", "wallet", "password", "authenticator")

    override fun onServiceConnected() { i = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { i = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun safe(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val p = root?.packageName?.toString()?.lowercase() ?: return null
        return if (blocked.any { p.contains(it) }) null else root
    }

    fun screenText(): String? {
        val root = safe(rootInActiveWindow) ?: return null
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 25 || sb.length > 6000) return
            if (n.isPassword) return
            val t = n.text?.toString() ?: n.contentDescription?.toString()
            if (!t.isNullOrBlank()) sb.append(t.take(120)).append('\n')
            for (k in 0 until n.childCount) walk(n.getChild(k), d + 1)
        }
        walk(root, 0)
        return sb.toString()
    }

    fun tap(label: String): Boolean {
        val root = safe(rootInActiveWindow) ?: return false
        var n = root.findAccessibilityNodeInfosByText(label).firstOrNull() ?: return false
        while (!n.isClickable) n = n.parent ?: return false
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun tapAny(labels: List<String>): Boolean = labels.any { tap(it) }

    fun type(text: String): Boolean {
        val root = safe(rootInActiveWindow) ?: return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (f.isPassword) return false
        val b = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    fun scroll(): Boolean {
        val root = safe(rootInActiveWindow) ?: return false
        fun find(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (n.isScrollable) return n
            for (k in 0 until n.childCount) n.getChild(k)?.let { r -> find(r)?.let { return it } }
            return null
        }
        return find(root)?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) ?: false
    }

    fun global(name: String) = when (name) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        else -> false
    }
}
