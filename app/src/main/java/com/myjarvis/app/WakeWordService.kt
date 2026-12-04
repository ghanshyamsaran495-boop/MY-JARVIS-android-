package com.myjarvis.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var commandMode = false
    private var awaitingAcknowledgement = false
    private val handler = Handler(Looper.getMainLooper())
    private val acknowledgementReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_ACK_COMPLETE) completeAcknowledgement()
        }
    }
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                // Require the user to manually enable wake word again after the screen turns on.
                getSharedPreferences("jarvis_wake", MODE_PRIVATE)
                    .edit().putBoolean("enabled", false).apply()
                stopServiceCleanly()
            }
        }
    }
    private val restart = Runnable { listen() }

    private val acknowledgementTimeout = Runnable {
        if (awaitingAcknowledgement) {
            awaitingAcknowledgement = false
            commandMode = false
            emit("LISTENING", "")
            scheduleRestart(400)
        }
    }

    private val commandTimeout = Runnable {
        if (commandMode) {
            commandMode = false
            emit("LISTENING", "")
            scheduleRestart(400)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val ackFilter = IntentFilter(ACTION_ACK_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(acknowledgementReceiver, ackFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(acknowledgementReceiver, ackFilter)
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL,
                "MY JARVIS microphone",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("jarvis_wake", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        if (!isScreenInteractive()) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // A sticky restart or repeated Activity.onResume must not revive a
        // service after the user/screen-off path has persisted Wake Word OFF.
        val enabled = getSharedPreferences("jarvis_wake", MODE_PRIVATE).getBoolean("enabled", false)
        if (!enabled) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_ACK_COMPLETE) {
            completeAcknowledgement()
            return START_STICKY
        }

        showForegroundNotification()
        if (recognizer == null && !awaitingAcknowledgement) {
            emit("STARTING", "")
            scheduleRestart(150)
        }
        return START_STICKY
    }

    private fun isScreenInteractive(): Boolean {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isInteractive
    }

    private fun completeAcknowledgement() {
        if (!awaitingAcknowledgement) return
        awaitingAcknowledgement = false
        commandMode = true
        handler.removeCallbacks(acknowledgementTimeout)
        handler.removeCallbacks(restart)
        handler.removeCallbacks(commandTimeout)
        destroyRecognizer()
        showForegroundNotification()
        handler.postDelayed(restart, 850)
        handler.postDelayed(commandTimeout, COMMAND_TIMEOUT_MS)
    }

    private fun showForegroundNotification() {
        val stopIntent = PendingIntent.getService(
            this,
            7415,
            Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("MY JARVIS सक्रिय")
            .setContentText(
                if (commandMode) "कमांड बोलिए..." else "Hey Jarvis सुन रहा है। Screen OFF पर mic बंद होगा।"
            )
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(android.R.drawable.ic_media_pause, "Stop microphone", stopIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(7413, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(7413, notification)
        }
    }

    private fun stopServiceCleanly() {
        handler.removeCallbacksAndMessages(null)
        commandMode = false
        awaitingAcknowledgement = false
        destroyRecognizer()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun scheduleRestart(delayMs: Long) {
        if (awaitingAcknowledgement) return
        handler.removeCallbacks(restart)
        handler.postDelayed(restart, delayMs)
    }

    private fun destroyRecognizer() {
        val old = recognizer
        recognizer = null
        try { old?.stopListening() } catch (_: Exception) {}
        try { old?.cancel() } catch (_: Exception) {}
        try { old?.destroy() } catch (_: Exception) {}
    }

    private fun listen() {
        if (awaitingAcknowledgement) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            emit("ERROR", "इस फोन में Speech Recognition उपलब्ध नहीं है")
            getSharedPreferences("jarvis_wake", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopServiceCleanly()
            return
        }

        try {
            handler.removeCallbacks(restart)
            destroyRecognizer()
            val current = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer = current
            current.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    emit("LISTENING", if (commandMode) "COMMAND" else "WAKE")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(results: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    if (recognizer !== current) return
                    if (process(results)) return
                    scheduleRestart(650)
                }

                override fun onError(error: Int) {
                    if (recognizer !== current || awaitingAcknowledgement) return
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 2200L
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (commandMode) 500L else 1500L
                        else -> 1100L
                    }
                    // Keep command mode active across recognizer timeouts/errors.
                    // The command window is controlled by commandTimeout, not one session.
                    scheduleRestart(delay)
                }
            })

            val commandLanguage = getSharedPreferences("jarvis_tts", MODE_PRIVATE)
                .getString("recognition_language", "auto") ?: "auto"
            val selectedLanguage = if (commandMode) {
                if (commandLanguage == "auto") "hi-IN" else commandLanguage
            } else {
                "hi-IN"
            }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, selectedLanguage)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, selectedLanguage)
                if (commandMode && commandLanguage == "auto" && Build.VERSION.SDK_INT >= 34) {
                    putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced")
                    putStringArrayListExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", arrayListOf("hi-IN", "en-IN"))
                }
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, commandMode)
                // Allow a natural pause so the user can finish the whole command.
                if (commandMode) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1000L)
                }
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            current.startListening(request)
        } catch (_: Exception) {
            if (commandMode) {
                commandMode = false
                handler.removeCallbacks(commandTimeout)
            }
            scheduleRestart(1600)
        }
    }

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
            handler.removeCallbacks(acknowledgementTimeout)
            handler.postDelayed(acknowledgementTimeout, ACK_TIMEOUT_MS)
            emit("WAKE", "")
            destroyRecognizer()
            return true
        }

        if (commandMode) {
            // Keep the follow-up window open after each command. The timeout is
            // refreshed so the user can speak several commands without repeating
            // "Hey Jarvis"; listening resumes after TTS has had time to finish.
            handler.removeCallbacks(commandTimeout)
            handler.postDelayed(commandTimeout, COMMAND_TIMEOUT_MS)
            emit("COMMAND", phrase)
            destroyRecognizer()
            scheduleRestart(2200)
            return true
        }
        return false
    }

    private fun emit(type: String, text: String) {
        sendBroadcast(Intent(EVENT).setPackage(packageName).putExtra("type", type).putExtra("text", text))
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        commandMode = false
        awaitingAcknowledgement = false
        destroyRecognizer()
        try { unregisterReceiver(acknowledgementReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(screenOffReceiver) } catch (_: Exception) {}
        emit("STOPPED", "")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EVENT = "com.myjarvis.app.WAKE_EVENT"
        private const val CHANNEL = "jarvis_mic"
        private const val ACK_TIMEOUT_MS = 6000L
        private const val COMMAND_TIMEOUT_MS = 45000L
        const val ACTION_ACK_COMPLETE = "com.myjarvis.app.ACK_COMPLETE"
        const val ACTION_STOP = "com.myjarvis.app.STOP_WAKE_WORD"
    }
}