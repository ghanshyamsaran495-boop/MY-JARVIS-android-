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
import android.os.Build
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Bundle
import android.os.Handler
import android.os.Looper

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var commandMode = false
    private var awaitingAcknowledgement = false
    private val handler = Handler(Looper.getMainLooper())
    private val restart = Runnable { listen() }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                handler.removeCallbacksAndMessages(null)
                try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
                recognizer = null
                stopSelf()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "MY JARVIS microphone", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == ACTION_ACK_COMPLETE && awaitingAcknowledgement) {
            awaitingAcknowledgement = false
            commandMode = true
            handler.removeCallbacks(restart)
        }
        val stopIntent = PendingIntent.getService(this, 7415, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("MY JARVIS सक्रिय")
            .setContentText("Hey Jarvis सुन रहा है — बंद करने के लिए Stop दबाएँ")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(android.R.drawable.ic_media_pause, "Stop microphone", stopIntent)
            .setOngoing(true).build()
        startForeground(7413, notification)
        if (intent?.action == ACTION_ACK_COMPLETE) listen() else if (!awaitingAcknowledgement) listen()
        return START_NOT_STICKY
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { emit("ERROR", "Speech recognition उपलब्ध नहीं है"); stopSelf(); return }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(results: Bundle?) { /* Wait for final phrase to avoid treating partial speech as a command. */ }
                override fun onResults(results: Bundle?) {
                    process(results)
                    if (!awaitingAcknowledgement && !commandMode) handler.postDelayed(restart, 500)
                }
                override fun onError(error: Int) { if (!awaitingAcknowledgement) handler.postDelayed(restart, 1200) }
            })
            val lang = if (commandMode) "hi-IN" else "en-IN"
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) { handler.postDelayed(restart, 1500) }
    }

    private fun process(bundle: Bundle?) {
        val phrase = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        val normalized = phrase.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (!commandMode && (normalized.contains("hey jarvis") || normalized.contains("hey jaws"))) {
            awaitingAcknowledgement = true
            commandMode = false
            emit("WAKE", "")
            handler.removeCallbacks(restart)
            recognizer?.cancel()
        } else if (commandMode && phrase.isNotBlank()) {
            commandMode = false
            emit("COMMAND", phrase)
            handler.removeCallbacks(restart)
            recognizer?.cancel()
            handler.removeCallbacks(restart)
            handler.postDelayed(restart, 800)
        }
    }

    private fun emit(type: String, text: String) {
        sendBroadcast(Intent(EVENT).setPackage(packageName).putExtra("type", type).putExtra("text", text))
    }

    override fun onDestroy() {
        emit("STOPPED", "")
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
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