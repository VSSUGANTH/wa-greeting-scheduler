package com.example.wagreeting

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class WhatsAppAccessibilityService : AccessibilityService() {

    private var lastClickedSeq: Int = -1

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return

        if (!GreetingQueue.isArmed(this)) return
        val seq = GreetingQueue.currentSeq(this)
        if (seq == lastClickedSeq) return

        val rootNode = rootInActiveWindow ?: return

        // Safety check: ensure text box exists and is non-empty before tapping Send
        val hasMessageText = hasNonEmptyEntry(rootNode, pkg)
        if (!hasMessageText) return

        val sendButton = findSendButton(rootNode, pkg) ?: return

        val clicked = sendButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (clicked) {
            lastClickedSeq = seq
            GreetingQueue.markCurrentAndScheduleNext(this, "Sent", seq)
        }
    }

    private fun hasNonEmptyEntry(root: AccessibilityNodeInfo, pkg: String): Boolean {
        val entryNodes = root.findAccessibilityNodeInfosByViewId("$pkg:id/entry")
        if (!entryNodes.isNullOrEmpty()) {
            return entryNodes.any { !it.text.isNullOrBlank() }
        }
        return false
    }

    private fun findSendButton(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        val byId = root.findAccessibilityNodeInfosByViewId("$pkg:id/send")
        if (!byId.isNullOrEmpty()) {
            byId.firstOrNull { it.isClickable }?.let { return it }
        }
        return findClickableByDescription(root, "send")
    }

    private fun findClickableByDescription(node: AccessibilityNodeInfo?, targetLower: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val desc = node.contentDescription?.toString()?.trim()?.lowercase()
        if (desc == targetLower && node.isClickable) return node
        for (i in 0 until node.childCount) {
            val found = findClickableByDescription(node.getChild(i), targetLower)
            if (found != null) return found
        }
        return null
    }

    override fun onInterrupt() {}
}
