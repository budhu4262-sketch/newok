package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class BMAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var retryScheduled = false
    private var attemptCount = 0

    private val pollSendRunnable = object : Runnable {
        override fun run() {
            if (!WhatsAppAutomationState.isCurrentlyArmed()) {
                cancelPendingRetries()
                return
            }

            if (tryClickWhatsAppSend()) {
                WhatsAppAutomationState.disarm()
                cancelPendingRetries()
                return
            }

            attemptCount++
            if (attemptCount < MAX_RETRY_ATTEMPTS && WhatsAppAutomationState.isCurrentlyArmed()) {
                mainHandler.postDelayed(this, RETRY_INTERVAL_MS)
            } else {
                cancelPendingRetries()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!WhatsAppAutomationState.isCurrentlyArmed()) {
            cancelPendingRetries()
            return
        }
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return

        if (tryClickWhatsAppSend()) {
            WhatsAppAutomationState.disarm()
            cancelPendingRetries()
            return
        }

        if (!retryScheduled) {
            retryScheduled = true
            attemptCount = 1
            mainHandler.postDelayed(pollSendRunnable, RETRY_INTERVAL_MS)
        }
    }

    override fun onInterrupt() {
        WhatsAppAutomationState.disarm()
        cancelPendingRetries()
    }

    override fun onDestroy() {
        cancelPendingRetries()
        super.onDestroy()
    }

    private fun cancelPendingRetries() {
        retryScheduled = false
        attemptCount = 0
        mainHandler.removeCallbacks(pollSendRunnable)
    }

    private fun tryClickWhatsAppSend(): Boolean {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return false

        return try {
            val sendButton = findSendNode(root) ?: return false
            val clickableNode = findClickableTarget(sendButton) ?: return false
            if (!WhatsAppAutomationState.isCurrentlyArmed()) return false
            val clicked = clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) {
                WhatsAppAutomationState.disarm()
            }
            clicked
        } catch (_: Exception) {
            false
        }
    }

    private fun findSendNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val viewId = node.viewIdResourceName.orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (viewId == "com.whatsapp:id/send" ||
            viewId == "com.whatsapp.w4b:id/send" ||
            viewId.endsWith(":id/send") ||
            desc.equals("Send", ignoreCase = true) ||
            desc == "भेजें"
        ) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findSendNode(child)
            if (match != null) return match
        }
        return null
    }

    private fun findClickableTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 4) {
            if (current.isClickable && current.isEnabled) return current
            current = current.parent
            depth++
        }
        return if (node.isEnabled) node else null
    }

    companion object {
        private const val RETRY_INTERVAL_MS = 400L
        private const val MAX_RETRY_ATTEMPTS = 10

        fun isEnabled(context: Context): Boolean {
            return try {
                val expected = ComponentName(context, BMAccessibilityService::class.java).flattenToString()
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
                enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
            } catch (_: Exception) {
                false
            }
        }
    }
}
