package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.example.ai.BmAiEngine
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VoiceManager(
    context: Context,
    private val aiEngine: BmAiEngine,
    private val scope: CoroutineScope,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onReadyHapticCue: () -> Unit,
    private val onRmsNormalized: (Float) -> Unit,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onSpeechError: (message: String, isSilentTimeout: Boolean) -> Unit,
    private val onSpeakingChanged: (speaking: Boolean, finishedNaturally: Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false

    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    private var speakingJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var audioTrack: AudioTrack? = null
    @Volatile
    private var manualSpeechStop = false

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    val enIn = Locale("en", "IN")
                    val hiIn = Locale("hi", "IN")
                    val res = engine.setLanguage(enIn)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        val hiRes = engine.setLanguage(hiIn)
                        if (hiRes == TextToSpeech.LANG_MISSING_DATA || hiRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            engine.language = Locale.getDefault()
                        }
                    }
                    engine.setSpeechRate(1.04f)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            WakeAudioCoordinator.isBmSpeaking = true
                            mainHandler.post { onSpeakingChanged(true, false) }
                        }

                        override fun onDone(utteranceId: String?) {
                            WakeAudioCoordinator.isBmSpeaking = false
                            val stoppedManually = manualSpeechStop
                            mainHandler.post { onSpeakingChanged(false, !stoppedManually) }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            WakeAudioCoordinator.isBmSpeaking = false
                            mainHandler.post { onSpeakingChanged(false, false) }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            WakeAudioCoordinator.isBmSpeaking = false
                            mainHandler.post { onSpeakingChanged(false, false) }
                        }
                    })
                    ttsReady = true
                }
            }
        } catch (_: Exception) {
            ttsReady = false
        }
    }

    fun startListening() {
        mainHandler.post {
            val micGranted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!micGranted) {
                onListeningChanged(false)
                onSpeechError("Microphone permission is needed for voice commands.", false)
                return@post
            }

            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                onListeningChanged(false)
                onSpeechError("Speech recognition service unavailable on this device. You can type your command below.", false)
                return@post
            }

            stopSpeaking()
            destroyRecognizerInternal()

            val recognizer = try {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            } catch (_: Exception) {
                onListeningChanged(false)
                onSpeechError("Could not start microphone recognizer.", false)
                return@post
            }
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    WakeAudioCoordinator.isBmForegroundListening = true
                    onListeningChanged(true)
                    onRmsNormalized(0.15f)
                    onReadyHapticCue()
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    // Android SpeechRecognizer rmsdB typically spans -2f..10f
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    onRmsNormalized(normalized)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListening = false
                    WakeAudioCoordinator.isBmForegroundListening = false
                    onRmsNormalized(0f)
                    onListeningChanged(false)
                }

                override fun onError(error: Int) {
                    isListening = false
                    WakeAudioCoordinator.isBmForegroundListening = false
                    onRmsNormalized(0f)
                    onListeningChanged(false)
                    val isSilentTimeout = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Kuch sunai nahi diya, dubara bolo."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Voice timeout ho gaya, phir se tap karo."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy tha, ek second baad try karo."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                        else -> "Voice capture failed ($error)."
                    }
                    onSpeechError(msg, isSilentTimeout)
                    destroyRecognizerInternal()
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    WakeAudioCoordinator.isBmForegroundListening = false
                    onRmsNormalized(0f)
                    onListeningChanged(false)
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    destroyRecognizerInternal()
                    if (best.isNotEmpty()) {
                        onFinalResult(best)
                    } else {
                        onSpeechError("Kuch samajh nahi aaya, dubara bolo.", true)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        onPartialResult(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }

            try {
                isListening = true
                WakeAudioCoordinator.isBmForegroundListening = true
                onListeningChanged(true)
                recognizer.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                WakeAudioCoordinator.isBmForegroundListening = false
                onRmsNormalized(0f)
                onListeningChanged(false)
                destroyRecognizerInternal()
                onSpeechError("Mic launch failed. Please try typing.", false)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            isListening = false
            WakeAudioCoordinator.isBmForegroundListening = false
            onRmsNormalized(0f)
            onListeningChanged(false)
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
            destroyRecognizerInternal()
        }
    }

    private fun destroyRecognizerInternal() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    fun speakReply(
        text: String,
        geminiNaturalVoiceEnabled: Boolean,
        activeGeminiKey: String,
        earphonesOnlyEnabled: Boolean,
        quickMuted: Boolean
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        val earphonesConnected = AudioRouteMonitor.areEarphonesConnected(appContext)
        if (quickMuted || (earphonesOnlyEnabled && !earphonesConnected)) {
            onSpeakingChanged(false, false)
            return
        }

        stopSpeaking()
        manualSpeechStop = false
        WakeAudioCoordinator.isBmSpeaking = true
        speakingJob = scope.launch {
            var playedGemini = false
            if (geminiNaturalVoiceEnabled && activeGeminiKey.isNotBlank()) {
                val bytes = aiEngine.synthesizeGeminiVoiceAudio(clean, activeGeminiKey)
                if (bytes != null && bytes.size > 64 && !manualSpeechStop) {
                    playedGemini = playGeminiAudioBytes(bytes)
                }
            }
            if (!playedGemini && !manualSpeechStop) {
                speakViaAndroidTts(clean)
            } else if (!playedGemini) {
                WakeAudioCoordinator.isBmSpeaking = false
            }
        }
    }

    private suspend fun playGeminiAudioBytes(bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val isRiffWav = bytes.size >= 4 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()

        if (isRiffWav) {
            var tempFile: File? = null
            try {
                tempFile = File(appContext.cacheDir, "bm_tts_${System.currentTimeMillis()}.wav")
                tempFile.writeBytes(bytes)
                val player = MediaPlayer()
                mediaPlayer = player
                var completed = false
                val lockObj = Object()
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                player.setDataSource(tempFile.absolutePath)
                player.setOnCompletionListener {
                    synchronized(lockObj) {
                        completed = true
                        lockObj.notifyAll()
                    }
                }
                player.setOnErrorListener { _, _, _ ->
                    synchronized(lockObj) {
                        completed = true
                        lockObj.notifyAll()
                    }
                    true
                }
                player.prepare()
                withContext(Dispatchers.Main) { onSpeakingChanged(true, false) }
                player.start()
                synchronized(lockObj) {
                    if (!completed) lockObj.wait(15_000L)
                }
                val stoppedManually = manualSpeechStop
                withContext(Dispatchers.Main) { onSpeakingChanged(false, !stoppedManually) }
                return@withContext true
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { onSpeakingChanged(false, false) }
                return@withContext false
            } finally {
                try {
                    mediaPlayer?.release()
                } catch (_: Exception) {
                }
                mediaPlayer = null
                tempFile?.delete()
            }
        } else {
            return@withContext try {
                val sampleRate = 24000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, bytes.size.coerceAtMost(32768)))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                audioTrack = track
                withContext(Dispatchers.Main) { onSpeakingChanged(true, false) }
                track.play()
                var offset = 0
                while (offset < bytes.size && !manualSpeechStop) {
                    val chunk = minOf(8192, bytes.size - offset)
                    val written = track.write(bytes, offset, chunk)
                    if (written <= 0) break
                    offset += written
                }
                track.stop()
                track.release()
                audioTrack = null
                val stoppedManually = manualSpeechStop
                withContext(Dispatchers.Main) { onSpeakingChanged(false, !stoppedManually) }
                true
            } catch (_: Exception) {
                try {
                    audioTrack?.release()
                } catch (_: Exception) {
                }
                audioTrack = null
                withContext(Dispatchers.Main) { onSpeakingChanged(false, false) }
                false
            }
        }
    }

    private fun speakViaAndroidTts(text: String) {
        mainHandler.post {
            val engine = tts
            if (engine != null && ttsReady) {
                val params = Bundle()
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
            } else {
                onSpeakingChanged(false, false)
            }
        }
    }

    fun stopSpeaking() {
        manualSpeechStop = true
        WakeAudioCoordinator.isBmSpeaking = false
        speakingJob?.cancel()
        speakingJob = null
        mainHandler.post {
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
            try {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            } catch (_: Exception) {
            }
            mediaPlayer = null
            try {
                audioTrack?.stop()
                audioTrack?.release()
            } catch (_: Exception) {
            }
            audioTrack = null
            onSpeakingChanged(false, false)
        }
    }

    fun release() {
        stopListening()
        stopSpeaking()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }
}
