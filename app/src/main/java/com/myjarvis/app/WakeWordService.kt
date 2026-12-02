package com.myjarvis.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var commandMode = false
    private var awaitingAcknowledgement = false
    private val handler = Handler(Looper.getMainLooper())
    private val restart = Runnable { listen() }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, "MY JARVIS microphone", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            handler.removeCallbacksAndMessages(null)
            stopSelf()
            return START_STICKY
        }

        if (intent?.action == ACTION_ACK_COMPLETE) {
            awaitingAcknowledgement = false
            commandMode = true
            handler.removeCallbacks(restart)
            try { recognizer?.cancel() } catch (_: Exception) {}
        }

        val stopIntent = PendingIntent.getService(
            this, 7415,
            Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("MY JARVIS सक्रिय")
            .setContentText("Hey Jarvis सुन रहा है। बंद करने के लिए Stop दबाएँ")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(android.R.drawable.ic_media_pause, "Stop microphone", stopIntent)
            .setOngoing(true)
            .build()
        startForeground(7413, notification)

        if (intent?.action == ACTION_ACK_COMPLETE) {
            // Let the native "Yes" acknowledgement finish before opening the command microphone.
            handler.postDelayed(restart, 900)
        } else if (recognizer == null && !awaitingAcknowledgement) {
            listen()
        }
        return START_STICKY
    }

    private fun scheduleRestart(delayMs: Long) {
        if (awaitingAcknowledgement) return
        handler.removeCallbacks(restart)
        handler.postDelayed(restart, delayMs)
    }

    private fun listen() {
        if (awaitingAcknowledgement) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            emit("ERROR", "इस फोन में Speech Recognition उपलब्ध नहीं है")
            stopSelf()
            return
        }

        try {
            handler.removeCallbacks(restart)
            val old = recognizer
            recognizer = null
            try { old?.destroy() } catch (_: Exception) {}

            // Use Android's default speech service for wake phrases. On-device recognizers
            // can report repeated NO_MATCH / model errors on some devices and cause restart loops.
            val current = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer = current
            current.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    emit("LISTENING", "")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(results: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    if (recognizer !== current) return
                    val handledWake = process(results)
                    if (handledWake) return
                    scheduleRestart(450)
                }

                override fun onError(error: Int) {
                    if (recognizer !== current || awaitingAcknowledgement) return
                    // SpeechRecognizer commonly ends a listening session with NO_MATCH or timeout.
                    // Restart one session at a time rather than stacking restart callbacks.
                    scheduleRestart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1800 else 900)
                }
            })

            val commandLanguage = getSharedPreferences("jarvis_tts", MODE_PRIVATE)
                .getString("recognition_language", "auto") ?: "auto"
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (commandMode) { if (commandLanguage == "auto") "hi-IN" else commandLanguage } else "en-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (commandMode) { if (commandLanguage == "auto") "hi-IN" else commandLanguage } else "en-IN")
                if (commandMode && commandLanguage == "auto" && Build.VERSION.SDK_INT >= 34) {
                    putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced")
                    putStringArrayListExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", arrayListOf("hi-IN", "en-IN"))
                }
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            current.startListening(request)
        } catch (_: Exception) {
            scheduleRestart(1500)
        }
    }

    // Returns true when a wake phrase was handled and the service is waiting for acknowledgement.
    private fun process(bundle: Bundle?): Boolean {
        val phrase = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (phrase.isBlank()) return false

        val normalized = phrase.lowercase()
            .replace(Regex("[^a-z\\u0900-\\u097F ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (!commandMode && (
                normalized.contains("jarvis") ||
                normalized.contains("hey jaws") ||
                normalized.contains("जार्विस") ||
                normalized.contains("जर्विस") ||
                normalized.contains("जारविस")
            )
        ) {
            awaitingAcknowledgement = true
            commandMode = false
            handler.removeCallbacks(restart)
            emit("WAKE", "")
            try { recognizer?.cancel() } catch (_: Exception) {}
            return true
        }

        if (commandMode) {
            // Stay in command mode so the user can issue follow-up commands without repeating the wake phrase.
            emit("COMMAND", phrase)
            handler.removeCallbacks(restart)
            try { recognizer?.cancel() } catch (_: Exception) {}
            return false
        }
        return false
    }

    private fun emit(type: String, text: String) {
        sendBroadcast(Intent(EVENT).setPackage(packageName).putExtra("type", type).putExtra("text", text))
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        emit("STOPPED", "")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EVENT = "com.myjarvis.app.WAKE_EVENT"
        private const val CHANNEL = "jarvis_mic"
        const val ACTION_ACK_COMPLETE = "com.myjarvis.app.ACK_COMPLETE"
        const val ACTION_STOP = "com.myjarvis.app.STOP_WAKE_WORD"
    }
}
