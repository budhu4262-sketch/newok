package com.example.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Locale

/**
 * 100% offline low-power foreground wake-word loop listening for "Hey BM",
 * "OK BM", "Hello BM", or "BM sun" without consuming Gemini API tokens.
 */
class BMWakeWordService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var isStopping = false
    private var triggerCooldownUntilMs = 0L

    private val restartRunnable = Runnable {
        if (!isStopping) {
            startWakeListeningCycle()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val micGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted || !SpeechRecognizer.isRecognitionAvailable(this)) {
            WakeAudioCoordinator.setWakeServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            WakeAudioCoordinator.setWakeServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        isStopping = false
        WakeAudioCoordinator.setWakeServiceRunning(true)
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post(restartRunnable)
        return START_STICKY
    }

    private fun startWakeListeningCycle() {
        if (isStopping) return

        // Pause cleanly while BM speaks, foreground mic listens, or a call is active
        if (WakeAudioCoordinator.shouldPauseWakeLoop(this) ||
            System.currentTimeMillis() < triggerCooldownUntilMs
        ) {
            destroyRecognizer()
            scheduleNextCycle(1_000L)
            return
        }

        destroyRecognizer()

        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(this)
        } catch (_: Exception) {
            scheduleNextCycle(1_500L)
            return
        }
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                destroyRecognizer()
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1_200L
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> RETRY_BACKOFF_MS
                    else -> 900L
                }
                scheduleNextCycle(delayMs)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull().orEmpty()
                if (transcript.isNotBlank()) {
                    // Only trigger early on partial results if there isn't a trailing command still incoming;
                    // if exact bare wake phrase appears, give brief pause or wake immediately if no extra speech
                    val match = extractWakeMatch(transcript)
                    if (match != null && match.trailingCommand.isBlank()) {
                        handleWakeTriggered("")
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                destroyRecognizer()
                val matched = matches.firstNotNullOfOrNull { extractWakeMatch(it) }
                if (matched != null) {
                    handleWakeTriggered(matched.trailingCommand)
                } else {
                    scheduleNextCycle(RETRY_BACKOFF_MS)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            destroyRecognizer()
            scheduleNextCycle(1_200L)
        }
    }

    private fun handleWakeTriggered(trailingCommand: String) {
        val now = System.currentTimeMillis()
        if (now < triggerCooldownUntilMs) return
        triggerCooldownUntilMs = now + 4_000L

        mainHandler.removeCallbacks(restartRunnable)
        destroyRecognizer()
        triggerWakeHapticCue()

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_FROM_WAKE_WORD, true)
            if (trailingCommand.isNotBlank()) {
                putExtra(MainActivity.EXTRA_DIRECT_COMMAND, trailingCommand)
            } else {
                putExtra(MainActivity.EXTRA_AUTO_LISTEN, true)
            }
        }
        try {
            startActivity(launchIntent)
        } catch (_: Exception) {
        }

        scheduleNextCycle(4_200L)
    }

    private fun triggerWakeHapticCue() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(45L)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun scheduleNextCycle(delayMs: Long) {
        if (isStopping) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    private fun stopSelfCleanly() {
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        WakeAudioCoordinator.setWakeServiceRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        WakeAudioCoordinator.setWakeServiceRunning(false)
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "BM Wake-Word Listener",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps offline 'Hey BM' wake detection active."
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            5101,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            5102,
            Intent(this, BMWakeWordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_bm)
            .setContentTitle("BM Wake-Word Active")
            .setContentText("BM is listening for 'Hey BM'")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "Turn Off", stopIntent)
            .build()
    }

    data class WakeMatch(val trigger: String, val trailingCommand: String)

    companion object {
        private const val CHANNEL_ID = "bm_wake_word_channel"
        private const val NOTIFICATION_ID = 7042
        private const val RETRY_BACKOFF_MS = 500L
        const val ACTION_STOP = "com.example.voice.ACTION_STOP_WAKE"

        private val WAKE_PHRASES = listOf(
            "hey bm",
            "ok bm",
            "okay bm",
            "hello bm",
            "bm sun",
            "hey b m",
            "ok b m",
            "hello b m",
            "hey b.m.",
            "ok b.m."
        )

        fun extractWakeMatch(rawTranscript: String): WakeMatch? {
            val clean = rawTranscript.trim()
            val lower = clean.lowercase(Locale.US)
            for (phrase in WAKE_PHRASES) {
                val idx = lower.indexOf(phrase)
                if (idx >= 0) {
                    val afterIdx = idx + phrase.length
                    val trailing = if (afterIdx < clean.length) {
                        clean.substring(afterIdx).trim().trimStart(',', ':', '.', '-', ' ')
                    } else {
                        ""
                    }
                    return WakeMatch(trigger = phrase, trailingCommand = trailing)
                }
            }
            return null
        }

        fun start(context: Context) {
            val intent = Intent(context, BMWakeWordService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BMWakeWordService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                context.stopService(Intent(context, BMWakeWordService::class.java))
            }
        }
    }
}
