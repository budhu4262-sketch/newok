package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.example.data.BlockedWebsitesStore

class BMAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var retryScheduled = false
    private var attemptCount = 0
    private var lastChromeRedirectAtMs = 0L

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
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isBlank()) return

        when (pkg) {
            CHROME_PACKAGE -> handleChromeWebGuard()
            "com.whatsapp", "com.whatsapp.w4b" -> handleWhatsAppAutoSend()
        }
    }

    private fun handleWhatsAppAutoSend() {
        if (!WhatsAppAutomationState.isCurrentlyArmed()) {
            cancelPendingRetries()
            return
        }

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

    /**
     * Keeps Google Chrome open for normal browsing while blocking & redirecting
     * only specific forbidden domains/subdomains saved in BlockedWebsitesStore.
     */
    private fun handleChromeWebGuard() {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return

        val urlNodes = try {
            root.findAccessibilityNodeInfosByViewId(CHROME_URL_BAR_ID)
        } catch (_: Exception) {
            emptyList()
        }
        if (urlNodes.isNullOrEmpty()) return

        val urlNode = urlNodes.firstOrNull() ?: return
        // Only act when user has finished typing/navigating (url_bar is unfocused)
        if (urlNode.isFocused) return

        val urlText = urlNode.text?.toString()?.trim().orEmpty()
        if (urlText.isBlank()) return

        val blockedRule = BlockedWebsitesStore.getInstance(applicationContext)
            .findBlockedMatch(urlText) ?: return

        val now = System.currentTimeMillis()
        if (now - lastChromeRedirectAtMs < CHROME_REDIRECT_DEBOUNCE_MS) return
        lastChromeRedirectAtMs = now

        val redirectIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
            setPackage(CHROME_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        try {
            startActivity(redirectIntent)
            mainHandler.post {
                Toast.makeText(
                    applicationContext,
                    "BM Guard: ${blockedRule.domain} blocked hai — Chrome open hai par ye website allow nahi hai!",
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (_: Exception) {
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
        private const val CHROME_PACKAGE = "com.android.chrome"
        private const val CHROME_URL_BAR_ID = "com.android.chrome:id/url_bar"
        private const val CHROME_REDIRECT_DEBOUNCE_MS = 2_000L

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
