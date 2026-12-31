package com.example.wagreeting

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class WhatsAppAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var isAutoSendArmed: Boolean = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isAutoSendArmed || event == null) return
        val rootNode = rootInActiveWindow ?: return

        val sendIds = listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")
        for (id in sendIds) {
            val sendButtons = rootNode.findAccessibilityNodeInfosByViewId(id)
            if (!sendButtons.isNullOrEmpty()) {
                for (btn in sendButtons) {
                    if (btn.isClickable) {
                        btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        isAutoSendArmed = false
                        return
                    }
                }
            }
        }
    }

    override fun onInterrupt() {}
}
