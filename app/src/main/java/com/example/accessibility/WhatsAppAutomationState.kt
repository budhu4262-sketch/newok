package com.example.accessibility

object WhatsAppAutomationState {
    private const val TTL_MS = 15_000L

    @Volatile
    private var armed: Boolean = false

    @Volatile
    private var armedUntilMs: Long = 0L

    fun arm() {
        armed = true
        armedUntilMs = System.currentTimeMillis() + TTL_MS
    }

    fun isCurrentlyArmed(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!armed) return false
        if (nowMs > armedUntilMs) {
            disarm()
            return false
        }
        return true
    }

    fun consumeIfArmed(nowMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(this) {
            if (!isCurrentlyArmed(nowMs)) return false
            armed = false
            armedUntilMs = 0L
            return true
        }
    }

    fun disarm() {
        armed = false
        armedUntilMs = 0L
    }
}
