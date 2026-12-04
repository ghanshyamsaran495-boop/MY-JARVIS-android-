package com.myjarvis.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 7416
    private var textToSpeech: TextToSpeech? = null
    private val wakePermissionRequestCode = 7417
    private var startWakeAfterPermission = false
    private var pendingManualRecognitionLanguage: String? = null
    private var manualRecognizer: SpeechRecognizer? = null

    @Volatile
    private var ttsReady = false
    private var pendingPhoneSpeech: Pair<String, String>? = null

    @Volatile
    private var pendingWakeAcknowledgement = false
    private var elevenPlayer: MediaPlayer? = null
    private val elevenPlaybackGeneration = AtomicInteger(0)

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val type = intent?.getStringExtra("type")
            val spoken = intent?.getStringExtra("text") ?: ""
            if (!::webView.isInitialized) return
            when (type) {
                "STARTING" -> webView.evaluateJavascript("window.onWakeWordStarting && window.onWakeWordStarting()", null)
                "WAKE" -> webView.evaluateJavascript("window.onWakeWordDetected && window.onWakeWordDetected()", null)
                "COMMAND" -> webView.evaluateJavascript("window.onNativeVoiceResult(" + JSONObject.quote(spoken) + ")", null)
                "ERROR" -> webView.evaluateJavascript("window.onWakeWordError(" + JSONObject.quote(spoken) + ")", null)
                "LISTENING" -> webView.evaluateJavascript("window.onWakeWordStatus && window.onWakeWordStatus(true)", null)
                "STOPPED" -> webView.evaluateJavascript("window.onWakeWordStatus && window.onWakeWordStatus(false)", null)
            }
        }
    }

    @Suppress("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        textToSpeech = TextToSpeech(this) { status ->
            runOnUiThread {
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    val prefs = getSharedPreferences("jarvis_tts", Context.MODE_PRIVATE)
                    val language = Locale.forLanguageTag(prefs.getString("voice_language", "hi-IN") ?: "hi-IN")
                    val engine = textToSpeech
                    if (engine != null) {
                        engine.setLanguage(language)
                        val savedName = prefs.getString("voice_name", null)
                        val savedVoice = engine.voices?.firstOrNull {
                            it.name == savedName && it.locale.language == language.language
                        }
                        if (savedVoice != null) engine.voice = savedVoice

                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                if (utteranceId == "jarvis_wake_yes") {
                                    runOnUiThread {
                                        notifyWakeAckComplete()
                                        if (::webView.isInitialized) {
                                            webView.evaluateJavascript("window.onWakeAckFinished && window.onWakeAckFinished()", null)
                                        }
                                    }
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                if (utteranceId == "jarvis_wake_yes") {
                                    runOnUiThread {
                                        notifyWakeAckComplete()
                                        if (::webView.isInitialized) {
                                            webView.evaluateJavascript("window.onWakeAckFinished && window.onWakeAckFinished()", null)
                                        }
                                    }
                                }
                            }
                        })

                        val queued = pendingPhoneSpeech
                        pendingPhoneSpeech = null
                        if (queued != null) speakWithPhoneTts(queued.first, queued.second)
                        if (pendingWakeAcknowledgement && ::webView.isInitialized) {
                            pendingWakeAcknowledgement = false
                            webView.evaluateJavascript("window.speakWakeAcknowledgement && window.speakWakeAcknowledgement()", null)
                        }
                    }
                }
                if (::webView.isInitialized) {
                    webView.evaluateJavascript("window.onPhoneTtsReady && window.onPhoneTtsReady($ttsReady)", null)
                }
            }
        }

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.settings.domStorageEnabled = true
        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        webView.settings.allowFileAccess = true
        webView.settings.allowContentAccess = true
        webView.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webView.settings.javaScriptCanOpenWindowsAutomatically = false
        webView.settings.setSupportMultipleWindows(false)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                val uri = request.url
                val localAsset = uri.scheme == "file" && (uri.path?.startsWith("/android_asset/www/") == true)
                if (localAsset) return false

                if (uri.scheme == "https" || uri.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: ActivityNotFoundException) {
                    }
                }
                return true
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                val uri = Uri.parse(url)
                val localAsset = uri.scheme == "file" && (uri.path?.startsWith("/android_asset/www/") == true)
                if (localAsset) return false

                if (uri.scheme == "https" || uri.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: ActivityNotFoundException) {
                    }
                }
                return true
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: android.webkit.SslErrorHandler,
                error: android.net.http.SslError
            ) {
                handler.cancel()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@MainActivity.fileChooserCallback?.onReceiveValue(null)
                this@MainActivity.fileChooserCallback = filePathCallback
                return try {
                    val openDocument = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    try {
                        startActivityForResult(openDocument, fileChooserRequestCode)
                    } catch (_: ActivityNotFoundException) {
                        val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivityForResult(Intent.createChooser(getContent, "Gallery से image चुनें"), fileChooserRequestCode)
                    }
                    true
                } catch (_: ActivityNotFoundException) {
                    this@MainActivity.fileChooserCallback = null
                    filePathCallback.onReceiveValue(null)
                    false
                } catch (_: Exception) {
                    this@MainActivity.fileChooserCallback = null
                    filePathCallback.onReceiveValue(null)
                    false
                }
            }
        }

        webView.addJavascriptInterface(JarvisBridge(), "AndroidJarvis")
        setContentView(webView)

        val wakeFilter = IntentFilter(WakeWordService.EVENT)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(wakeReceiver, wakeFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(wakeReceiver, wakeFilter)
        }

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/www/index.html")
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    private fun startWakeServiceNow(enablePreference: Boolean = true) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!powerManager.isInteractive) {
            if (enablePreference) getSharedPreferences("jarvis_wake", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            return
        }
        val wakePrefs = getSharedPreferences("jarvis_wake", MODE_PRIVATE)
        if (enablePreference) wakePrefs.edit().putBoolean("enabled", true).apply()
        else if (!wakePrefs.getBoolean("enabled", false)) return
        val serviceIntent = Intent(this, WakeWordService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
            else startService(serviceIntent)
        } catch (_: Exception) {
            getSharedPreferences("jarvis_wake", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            if (::webView.isInitialized) {
                webView.evaluateJavascript("window.onWakeWordError && window.onWakeWordError('Wake Word service शुरू नहीं हो पाई।')", null)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == wakePermissionRequestCode) {
            val shouldStart = startWakeAfterPermission
            startWakeAfterPermission = false
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            val manualLanguage = pendingManualRecognitionLanguage
            pendingManualRecognitionLanguage = null
            if (granted && manualLanguage != null) {
                startManualRecognition(manualLanguage)
            } else if (granted && shouldStart) {
                startWakeServiceNow()
            } else if (!granted && ::webView.isInitialized) {
                webView.evaluateJavascript("window.onWakeWordError && window.onWakeWordError('Microphone permission जरूरी है।')", null)
            }
        }
    }

    private fun notifyWakeAckComplete() {
        // WakeWordService is already running as a foreground service. A package-scoped
        // broadcast avoids trying to start a microphone FGS again while the screen is locked.
        sendBroadcast(Intent(WakeWordService.ACTION_ACK_COMPLETE).setPackage(packageName))
    }

    private fun speakWithPhoneTts(text: String, language: String, requestedUtteranceId: String = "") {
        val engine = textToSpeech ?: return
        if (!ttsReady) {
            pendingPhoneSpeech = text to language
            return
        }
        val locale = Locale.forLanguageTag(if (language.isBlank() || language == "auto") "hi-IN" else language)
        engine.language = locale
        val finalUtteranceId = requestedUtteranceId.ifBlank {
            if (text.trim().equals("yes sir", ignoreCase = true) || text.trim().equals("यस सर", ignoreCase = true)) {
                "jarvis_wake_yes"
            } else {
                "jarvis_reply_${System.nanoTime()}"
            }
        }
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, finalUtteranceId)
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, finalUtteranceId)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequestCode) {
            val cb = fileChooserCallback
            fileChooserCallback = null
            if (cb == null) return
            if (resultCode == RESULT_OK && data != null) {
                val clipData = data.clipData
                val uri = data.data
                val uris = when {
                    uri != null -> arrayOf(uri)
                    clipData != null && clipData.itemCount > 0 -> arrayOf(clipData.getItemAt(0).uri)
                    else -> emptyArray()
                }
                cb.onReceiveValue(uris)
            } else {
                cb.onReceiveValue(null)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Resume may restore an already-enabled service, but must never turn
        // Wake Word back ON after the screen-off handler explicitly disabled it.
        val wakeEnabled = getSharedPreferences("jarvis_wake", MODE_PRIVATE).getBoolean("enabled", false)
        if (wakeEnabled && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startWakeServiceNow(enablePreference = false)
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(wakeReceiver)
        } catch (_: Exception) {
        }
        elevenPlaybackGeneration.incrementAndGet()
        try { manualRecognizer?.cancel() } catch (_: Exception) {}
        try { manualRecognizer?.destroy() } catch (_: Exception) {}
        manualRecognizer = null
        try {
            elevenPlayer?.stop()
            elevenPlayer?.release()
        } catch (_: Exception) {
        }
        elevenPlayer = null
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (_: Exception) {
        }
        textToSpeech = null
        if (::webView.isInitialized) {
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun startManualRecognition(language: String) {
        runOnUiThread {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    webView.evaluateJavascript("window.onNativeVoiceResult('ERROR: इस फोन में Speech Recognition उपलब्ध नहीं है।')", null)
                    return@runOnUiThread
                }
                try { manualRecognizer?.cancel() } catch (_: Exception) {}
                try { manualRecognizer?.destroy() } catch (_: Exception) {}
                val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
                manualRecognizer = recognizer
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onResults(results: Bundle?) {
                        if (manualRecognizer !== recognizer) return
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        manualRecognizer = null
                        recognizer.destroy()
                        webView.evaluateJavascript("window.onNativeVoiceResult(" + JSONObject.quote(spoken) + ")", null)
                    }
                    override fun onError(error: Int) {
                        if (manualRecognizer !== recognizer) return
                        manualRecognizer = null
                        recognizer.destroy()
                        webView.evaluateJavascript("window.onNativeVoiceResult('ERROR: आवाज़ पहचानने में समस्या हुई। दोबारा कोशिश करें।')", null)
                    }
                })
                val selected = if (language.isBlank() || language == "auto") "hi-IN" else language
                val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, selected)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, selected)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                }
                recognizer.startListening(request)
            } catch (e: Exception) {
                try { manualRecognizer?.destroy() } catch (_: Exception) {}
                manualRecognizer = null
                webView.evaluateJavascript("window.onNativeVoiceResult(" + JSONObject.quote("ERROR: " + (e.message ?: "माइक शुरू नहीं हो पाया")) + ")", null)
            }
        }
    }

    inner class JarvisBridge {
        @JavascriptInterface
        fun openAccessibilitySettings() {
            runOnUiThread {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                catch (_: Exception) { }
            }
        }

        @JavascriptInterface
        fun isAccessibilityServiceEnabled(): Boolean = JarvisAccessibilityService.isConnected()

        @JavascriptInterface
        fun accessibilityCommand(command: String): Boolean =
            JarvisAccessibilityService.performUserCommand(command)

        @JavascriptInterface
        fun startVoiceRecognition(language: String) {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingManualRecognitionLanguage = language
                    startWakeAfterPermission = false
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), wakePermissionRequestCode)
                } else {
                    startManualRecognition(language)
                }
            }
        }

        @JavascriptInterface
        fun startWakeWordService(): Boolean {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    startWakeAfterPermission = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), wakePermissionRequestCode)
                } else {
                    startWakeServiceNow()
                }
            }
            return true
        }

        @JavascriptInterface
        fun stopWakeWordService() {
            runOnUiThread {
                startWakeAfterPermission = false
                getSharedPreferences("jarvis_wake", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                val stopIntent = Intent(this@MainActivity, WakeWordService::class.java).setAction(WakeWordService.ACTION_STOP)
                startService(stopIntent)
            }
        }

        @JavascriptInterface
        fun wakeAcknowledgementFinished() {
            runOnUiThread { notifyWakeAckComplete() }
        }

        @JavascriptInterface
        fun startHeyJarvis() {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    startWakeAfterPermission = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), wakePermissionRequestCode)
                    return@runOnUiThread
                }
                startWakeServiceNow()
            }
        }

        @JavascriptInterface
        fun stopHeyJarvis() {
            runOnUiThread {
                // Persist OFF before sending the stop command so onResume cannot
                // race and immediately start the microphone service again.
                startWakeAfterPermission = false
                getSharedPreferences("jarvis_wake", MODE_PRIVATE)
                    .edit().putBoolean("enabled", false).apply()
                val stopIntent = Intent(this@MainActivity, WakeWordService::class.java).apply {
                    action = WakeWordService.ACTION_STOP
                }
                try {
                    startService(stopIntent)
                } catch (_: Exception) {
                    stopService(Intent(this@MainActivity, WakeWordService::class.java))
                }
            }
        }

        @JavascriptInterface
        fun speakWakeAcknowledgement() {
            runOnUiThread {
                speakWithPhoneTts("Yes sir", "en-IN", "jarvis_wake_yes")
            }
        }

        @JavascriptInterface
        fun launchApp(appId: String): Boolean {
            val packages = mapOf(
                "whatsapp" to "com.whatsapp",
                "instagram" to "com.instagram.android",
                "facebook" to "com.facebook.katana",
                "chrome" to "com.android.chrome",
                "youtube" to "com.google.android.youtube",
                "gmail" to "com.google.android.gm",
                "maps" to "com.google.android.apps.maps",
                "freefire" to "com.dts.freefireth",
                "freefiremax" to "com.dts.freefiremax"
            )
            val target = packages[appId.lowercase()] ?: return false
            return try {
                val launch = packageManager.getLaunchIntentForPackage(target) ?: return false
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
                true
            } catch (_: Exception) { false }
        }

        @JavascriptInterface
        fun launchAppByName(appName: String): Boolean {
            if (appName.isBlank()) return false
            return try {
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val match = packageManager.queryIntentActivities(launcherIntent, 0).firstOrNull {
                    it.loadLabel(packageManager).toString().contains(appName.trim(), ignoreCase = true)
                } ?: return false
                val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(match.activityInfo.packageName, match.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
                true
            } catch (_: Exception) { false }
        }

        @JavascriptInterface
        fun getSecureSecret(name: String): String = SecureSecrets.get(this@MainActivity, name).orEmpty()

        @JavascriptInterface
        fun setSecureSecret(name: String, value: String): Boolean = SecureSecrets.set(this@MainActivity, name, value)

        @JavascriptInterface
        fun deleteSecureSecret(name: String): Boolean = SecureSecrets.delete(this@MainActivity, name)

        @JavascriptInterface
        fun openExternal(url: String): Boolean {
            return try {
                val uri = Uri.parse(url)
                if (uri.scheme != "https" && uri.scheme != "http") return false
                startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) { false }
        }

        @JavascriptInterface
        fun stopElevenLabs() {
            runOnUiThread {
                elevenPlaybackGeneration.incrementAndGet()
                try { elevenPlayer?.stop() } catch (_: Exception) {}
                try { elevenPlayer?.release() } catch (_: Exception) {}
                elevenPlayer = null
            }
        }

        @JavascriptInterface
        fun executeCommand(rawCommand: String): Boolean {
            val cmd = rawCommand.lowercase().trim()
            if (cmd.isBlank()) return false

            runOnUiThread {
                try {
                    when {
                        cmd.contains("youtube") || cmd.contains("यूट्यूब") ->
                            openAppOrUrl("com.google.android.youtube", "https://www.youtube.com")
                        cmd.contains("whatsapp") || cmd.contains("व्हाट्सएप") ->
                            openAppOrUrl("com.whatsapp", null)
                        cmd.contains("instagram") || cmd.contains("इंस्टाग्राम") ->
                            openAppOrUrl("com.instagram.android", "https://www.instagram.com")
                        cmd.contains("chrome") || cmd.contains("क्रोम") ->
                            openAppOrUrl("com.android.chrome", "https://www.google.com")
                        cmd.contains("maps") || cmd.contains("मैप") || cmd.contains("नक्शा") ->
                            openAppOrUrl("com.google.android.apps.maps", "https://maps.google.com")
                        cmd.contains("wifi") || cmd.contains("वाइफाई") ->
                            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        cmd.contains("bluetooth") || cmd.contains("ब्लूटूथ") ->
                            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        cmd.contains("settings") || cmd.contains("सेटिंग") ->
                            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        cmd.contains("alarm") || cmd.contains("अलार्म") ->
                            startActivity(Intent(AlarmClock.ACTION_SET_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        cmd.startsWith("open ") || cmd.startsWith("खोलो ") -> {
                            val query = cmd.removePrefix("open ").removePrefix("खोलो ").trim()
                            if (query.isNotEmpty()) {
                                val uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
                                startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }
                } catch (_: ActivityNotFoundException) {
                } catch (_: Exception) {
                }
            }
            return true
        }

        private fun openAppOrUrl(targetPackage: String, fallbackUrl: String?) {
            try {
                val launchIntent = packageManager.getLaunchIntentForPackage(targetPackage)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    return
                }
            } catch (_: Exception) {
            }
            if (!fallbackUrl.isNullOrBlank()) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                }
            }
        }

        @JavascriptInterface
        fun addHomeScreenShortcut(imageDataUrl: String) {
            runOnUiThread {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    webView.evaluateJavascript("window.onHomeShortcutResult(false, 'इस Android version में custom shortcut supported नहीं है।')", null)
                    return@runOnUiThread
                }
                try {
                    val shortcutManager = getSystemService(ShortcutManager::class.java)
                    if (!shortcutManager.isRequestPinShortcutSupported) {
                        webView.evaluateJavascript("window.onHomeShortcutResult(false, 'आपका launcher Home Screen shortcut जोड़ने की अनुमति नहीं देता।')", null)
                        return@runOnUiThread
                    }
                    val encoded = imageDataUrl.substringAfter("base64,", "")
                    if (encoded.isBlank()) throw IllegalArgumentException("पहले Custom Icon चुनें।")
                    val bytes = Base64.decode(encoded, Base64.DEFAULT)
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw IllegalArgumentException("Icon image पढ़ नहीं पाई।")
                    val launchIntent = Intent(this@MainActivity, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                    val shortcut = ShortcutInfo.Builder(this@MainActivity, "my_jarvis_custom_home")
                        .setShortLabel("MY JARVIS")
                        .setLongLabel("MY JARVIS Assistant")
                        .setIcon(Icon.createWithBitmap(bitmap))
                        .setIntent(launchIntent)
                        .build()
                    shortcutManager.requestPinShortcut(shortcut, null)
                    webView.evaluateJavascript("window.onHomeShortcutResult(true, 'Home Screen पर MY JARVIS shortcut जोड़ने का अनुरोध भेज दिया है। Launcher की पुष्टि स्वीकार करें।')", null)
                } catch (e: Exception) {
                    val message = JSONObject.quote(e.message ?: "Shortcut नहीं बन पाया।")
                    webView.evaluateJavascript("window.onHomeShortcutResult(false, $message)", null)
                }
            }
        }

        @JavascriptInterface
        fun setLauncherIcon(choice: String): Boolean {
            val aliases = mapOf(
                "default" to "$packageName.LauncherDefault",
                "blue" to "$packageName.LauncherBlue",
                "purple" to "$packageName.LauncherPurple"
            )
            val selected = aliases[choice] ?: return false
            return try {
                val flags = PackageManager.DONT_KILL_APP
                val selectedComponent = ComponentName(this@MainActivity, selected)
                packageManager.setComponentEnabledSetting(selectedComponent, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                aliases.filterKeys { it != choice }.values.forEach { name ->
                    packageManager.setComponentEnabledSetting(
                        ComponentName(this@MainActivity, name),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        flags
                    )
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun getDefaultVoices(language: String): String {
            if (!ttsReady) return "[]"
            val requested = Locale.forLanguageTag(language).language
            val voices = textToSpeech?.voices?.filter { it.locale.language == requested } ?: emptyList()
            val result = org.json.JSONArray()
            voices.sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }.thenBy { it.name }).forEach { voice ->
                val item = JSONObject()
                item.put("name", voice.name)
                item.put("locale", voice.locale.toLanguageTag())
                item.put("quality", voice.quality)
                item.put("networkRequired", voice.isNetworkConnectionRequired)
                result.put(item)
            }
            return result.toString()
        }

        @JavascriptInterface
        fun setDefaultVoice(name: String): Boolean {
            if (!ttsReady) return false
            return try {
                val prefs = getSharedPreferences("jarvis_tts", Context.MODE_PRIVATE)
                if (name.isBlank()) {
                    prefs.edit().remove("voice_name").apply()
                    val language = Locale.forLanguageTag(prefs.getString("voice_language", "hi-IN") ?: "hi-IN")
                    textToSpeech?.language = language
                } else {
                    val voice = textToSpeech?.voices?.firstOrNull { it.name == name } ?: return false
                    textToSpeech?.voice = voice
                    prefs.edit().putString("voice_name", name).apply()
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun setVoiceLanguage(language: String): Boolean {
            if (!ttsReady) return false
            return try {
                val outputLanguage = if (language == "auto") "hi-IN" else language
                val locale = Locale.forLanguageTag(outputLanguage)
                val result = textToSpeech?.setLanguage(locale) ?: TextToSpeech.ERROR
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED || result == TextToSpeech.ERROR) return false
                getSharedPreferences("jarvis_tts", Context.MODE_PRIVATE).edit()
                    .putString("voice_language", outputLanguage)
                    .putString("recognition_language", language)
                    .apply()
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun speak(text: String, language: String): Boolean {
            if (text.isBlank()) return false
            runOnUiThread {
                if (!ttsReady) {
                    pendingPhoneSpeech = text to language
                    return@runOnUiThread
                }
                speakWithPhoneTts(text, language)
            }
            return true
        }

        @JavascriptInterface
        fun stopSpeech() {
            runOnUiThread { textToSpeech?.stop() }
        }

        @JavascriptInterface
        fun getElevenVoices(apiKey: String, callbackId: String) {
            thread {
                val result = try {
                    val connection = URL("https://api.elevenlabs.io/v1/voices").openConnection() as HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 15000
                    connection.setRequestProperty("xi-api-key", apiKey.trim())
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val body = stream.bufferedReader().use { it.readText() }
                    connection.disconnect()
                    if (code !in 200..299) {
                        throw Exception("HTTP $code: " + (JSONObject(body).optString("detail").ifBlank { body.take(180) }))
                    }
                    body
                } catch (e: Exception) {
                    JSONObject().put("error", e.message ?: "नेटवर्क समस्या").toString()
                }
                val payload = JSONObject.quote(result)
                runOnUiThread {
                    if (::webView.isInitialized) {
                        webView.evaluateJavascript(
                            "window.onElevenVoicesLoaded && window.onElevenVoicesLoaded(" + JSONObject.quote(callbackId) + "," + payload + ")",
                            null
                        )
                    }
                }
            }
        }

        @JavascriptInterface
        fun speakElevenLabs(apiKey: String, voiceId: String, text: String, callbackId: String) {
            val requestGeneration = elevenPlaybackGeneration.incrementAndGet()
            thread {
                val audioFile = File(cacheDir, "jarvis_eleven_" + System.currentTimeMillis() + ".mp3")
                try {
                    val connection = URL(
                        "https://api.elevenlabs.io/v1/text-to-speech/" + URLEncoder.encode(voiceId, "UTF-8")
                    ).openConnection() as HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 30000
                    connection.doOutput = true
                    connection.setRequestProperty("xi-api-key", apiKey.trim())
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setRequestProperty("Accept", "audio/mpeg")
                    connection.setRequestProperty("Accept-Encoding", "identity")
                    val body = JSONObject()
                        .put("text", text.trim())
                        .put("model_id", "eleven_multilingual_v2")
                        .put("voice_settings", JSONObject().put("stability", 0.5).put("similarity_boost", 0.75))
                        .toString()
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        val error = (connection.errorStream ?: connection.inputStream).bufferedReader().use { it.readText() }
                        val detail = try {
                            val json = JSONObject(error).optJSONObject("detail")
                            json?.optString("message")?.takeIf { it.isNotBlank() }
                                ?: json?.optString("code")?.takeIf { it.isNotBlank() }
                                ?: error.take(220)
                        } catch (_: Exception) {
                            error.take(220)
                        }
                        throw Exception("ElevenLabs HTTP $code: $detail")
                    }
                    connection.inputStream.use { input ->
                        audioFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    connection.disconnect()
                    runOnUiThread {
                        if (elevenPlaybackGeneration.get() != requestGeneration) {
                            audioFile.delete()
                            return@runOnUiThread
                        }
                        try {
                            elevenPlayer?.let {
                                try { it.stop() } catch (_: Exception) {}
                                it.release()
                            }
                            val player = MediaPlayer()
                            elevenPlayer = player
                            player.setDataSource(audioFile.absolutePath)
                            player.setOnPreparedListener {
                                it.start()
                                if (::webView.isInitialized) {
                                    webView.evaluateJavascript(
                                        "window.onElevenSpeakResult && window.onElevenSpeakResult(" + JSONObject.quote(callbackId) + ",true,'')",
                                        null
                                    )
                                }
                            }
                            player.setOnCompletionListener {
                                it.release()
                                if (elevenPlayer === it) elevenPlayer = null
                                audioFile.delete()
                            }
                            player.setOnErrorListener { p, _, _ ->
                                p.release()
                                if (elevenPlayer === p) elevenPlayer = null
                                audioFile.delete()
                                true
                            }
                            player.prepareAsync()
                        } catch (e: Exception) {
                            audioFile.delete()
                            if (::webView.isInitialized) {
                                webView.evaluateJavascript(
                                    "window.onElevenSpeakResult && window.onElevenSpeakResult(" +
                                        JSONObject.quote(callbackId) + ",false," + JSONObject.quote(e.message ?: "ऑडियो चलाने में त्रुटि") + ")",
                                    null
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    audioFile.delete()
                    runOnUiThread {
                        if (::webView.isInitialized) {
                            webView.evaluateJavascript(
                                "window.onElevenSpeakResult && window.onElevenSpeakResult(" +
                                    JSONObject.quote(callbackId) + ",false," + JSONObject.quote(e.message ?: "नेटवर्क समस्या") + ")",
                                null
                            )
                        }
                    }
                }
            }
        }
    }
}