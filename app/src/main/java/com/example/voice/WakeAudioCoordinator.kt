package com.example.voice

import android.content.Context
import android.media.AudioManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates microphone ownership between foreground BM speech/listening
 * and the background "Hey BM" wake-word service so they never fight over AudioRecord.
 */
object WakeAudioCoordinator {

    @Volatile
    var isBmSpeaking: Boolean = false

    @Volatile
    var isBmForegroundListening: Boolean = false

    private val _wakeServiceRunning = MutableStateFlow(false)
    val wakeServiceRunning: StateFlow<Boolean> = _wakeServiceRunning.asStateFlow()

    fun setWakeServiceRunning(running: Boolean) {
        _wakeServiceRunning.value = running
    }

    fun isPhoneCallActive(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val mode = am?.mode ?: AudioManager.MODE_NORMAL
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE
        } catch (_: Exception) {
            false
        }
    }

    fun shouldPauseWakeLoop(context: Context): Boolean {
        return isBmSpeaking || isBmForegroundListening || isPhoneCallActive(context)
    }
}
