package com.myjarvis.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaPlayer
import android.util.Base64
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 7416
    private var textToSpeech: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var pendingPhoneSpeech: Pair<String, String>? = null
    @Volatile private var pendingWakeAcknowledgement = false
    private var elevenPlayer: MediaPlayer? = null
    private val elevenPlaybackGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private val voiceRequestCode = 7412
    private val wakePermissionCode = 7414
    private val voiceInputPermissionCode = 7415
    private var pendingVoiceLanguage = "hi-IN"
    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val type = intent?.getStringExtra("type")
            val spoken = intent?.getStringExtra("text") ?: ""
            when (type) {
                "WAKE" -> webView.evaluateJavascript("window.onWakeWordDetected && window.onWakeWordDetected()", null)
                "COMMAND" -> webView.evaluateJavascript("window.onNativeVoiceResult(" + JSONObject.quote(spoken) + ")", null)
                "ERROR" -> webView.evaluateJavascript("window.onWakeWordError(" + JSONObject.quote(spoken) + ")", null)
                "LISTENING" -> webView.evaluateJavascript("window.onWakeWordStatus(true)", null)
                "STOPPED" -> webView.evaluateJavascript("window.onWakeWordStatus(false)", null)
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
                        val languageResult = engine.setLanguage(language)
                        val savedName = prefs.getString("voice_name", null)
                        val savedVoice = engine.voices?.firstOrNull { it.name == savedName && it.locale.language == language.language }
                        if (savedVoice != null) engine.voice = savedVoice
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                if (utteranceId == "jarvis_wake_yes") runOnUiThread { webView.evaluateJavascript("AndroidJarvis.wakeAcknowledgementFinished()", null) }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                if (utteranceId == "jarvis_wake_yes") runOnUiThread { webView.evaluateJavascript("AndroidJarvis.wakeAcknowledgementFinished()", null) }
                            }
                        })
                        val queued = pendingPhoneSpeech
                        pendingPhoneSpeech = null
                        if (queued != null) speakWithPhoneTts(queued.first, queued.second)
                        if (pendingWakeAcknowledgement) webView.evaluateJavascript("AndroidJarvis.speakWakeAcknowledgement()", null)
                    }
                }
                if (::webView.isInitialized) webView.evaluateJavascript("window.onPhoneTtsReady && window.onPhoneTtsReady($ttsReady)", null)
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
                val localAsset = uri.scheme == "file" &&
                    (uri.path?.startsWith("/android_asset/www/") == true)
                if (localAsset) return false

                if (uri.scheme == "https" || uri.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: ActivityNotFoundException) { }
                }
                return true
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                val uri = android.net.Uri.parse(url)
                val localAsset = uri.scheme == "file" &&
                    (uri.path?.startsWith("/android_asset/www/") == true)
                if (localAsset) return false

                if (uri.scheme == "https" || uri.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: ActivityNotFoundException) { }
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
                    // Use Android's system document picker; this is more reliable on MIUI/POCO
                    // than relying on the WebView provider's chooser intent.
                    val openDocument = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    try {
                        startActivityForResult(openDocument, fileChooserRequestCode)
                    } catch (_: ActivityNotFoundException) {
                        // Older gallery providers may not expose ACTION_OPEN_DOCUMENT.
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
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(wakeReceiver, wakeFilter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(wakeReceiver, wakeFilter)
        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/www/index.html")
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    inner class JarvisBridge {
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
                "default" to "com.jarvisai.assistant.LauncherDefault",
                "blue" to "com.jarvisai.assistant.LauncherBlue",
                "purple" to "com.jarvisai.assistant.LauncherPurple"
            )
            val selected = aliases[choice] ?: return false
            return try {
                val flags = PackageManager.DONT_KILL_APP
                val selectedComponent = android.content.ComponentName(this@MainActivity, selected)
                packageManager.setComponentEnabledSetting(selectedComponent, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                aliases.filterKeys { it != choice }.values.forEach { name ->
                    packageManager.setComponentEnabledSetting(
                        android.content.ComponentName(this@MainActivity, name),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        flags
                    )
                }
                true
            } catch (_: Exception) { false }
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
            } catch (_: Exception) { false }
        }

        @JavascriptInterface
        fun setVoiceLanguage(language: String): Boolean {
            if (!ttsReady) return false
            return try {
                val outputLanguage = if (language == "auto") "hi-IN" else language
                val locale = Locale.forLanguageTag(outputLanguage)
                val result = textToSpeech?.setLanguage(locale) ?: TextToSpeech.ERROR
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED || result == TextToSpeech.ERROR) return false
                getSharedPreferences("jarvis_tts", Context.MODE_PRIVATE).edit().putString("voice_language", outputLanguage).apply()
                true
            } catch (_: Exception) { false }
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
        fun stopSpeech() { runOnUiThread { textToSpeech?.stop() } }

        @JavascriptInterface
        fun getElevenVoices(apiKey: String, callbackId: String) {
            thread {
                val result = try {
                    val connection = URL("https://api.elevenlabs.io/v1/voices").openConnection() as HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 15000
                    connection.setRequestProperty("xi-api-key", apiKey)
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val body = stream.bufferedReader().use { it.readText() }
                    connection.disconnect()
                    if (code !in 200..299) throw Exception("HTTP $code: " + (JSONObject(body).optString("detail").ifBlank { body.take(180) }))
                    body
                } catch (e: Exception) {
                    JSONObject().put("error", e.message ?: "नेटवर्क समस्या").toString()
                }
                val payload = JSONObject.quote(result)
                runOnUiThread { webView.evaluateJavascript("window.onElevenVoicesLoaded && window.onElevenVoicesLoaded(" + JSONObject.quote(callbackId) + "," + payload + ")", null) }
            }
        }

        @JavascriptInterface
        fun speakElevenLabs(apiKey: String, voiceId: String, text: String, callbackId: String) {
            val requestGeneration = elevenPlaybackGeneration.incrementAndGet()
            thread {
                val audioFile = java.io.File(cacheDir, "jarvis_eleven_" + System.currentTimeMillis() + ".mp3")
                try {
                    val connection = URL("https://api.elevenlabs.io/v1/text-to-speech/" + java.net.URLEncoder.encode(voiceId, "UTF-8")).openConnection() as HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 30000
                    connection.doOutput = true
                    connection.setRequestProperty("xi-api-key", apiKey)
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("xi-api-key", apiKey.trim())
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setRequestProperty("Accept", "audio/mpeg")
                    connection.setRequestProperty("Accept-Encoding", "identity")
                    val body = JSONObject().put("text", text.trim()).put("model_id", "eleven_multilingual_v2")
                        .put("voice_settings", JSONObject().put("stability", 0.5).put("similarity_boost", 0.75)).toString()
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        val error = (connection.errorStream ?: connection.inputStream).bufferedReader().use { it.readText() }
                        val detail = try {
                            val json = JSONObject(error).optJSONObject("detail")
                            json?.optString("message")?.takeIf { it.isNotBlank() }
                                ?: json?.optString("code")?.takeIf { it.isNotBlank() }
                                ?: error.take(220)
                        } catch (_: Exception) { error.take(220) }
                        throw Exception("ElevenLabs HTTP $code: $detail")
                    }
                    connection.inputStream.use { input -> audioFile.outputStream().use { output -> input.copyTo(output) } }
                    connection.disconnect()
                    runOnUiThread {
                        if (elevenPlaybackGeneration.get() != requestGeneration) { audioFile.delete(); return@runOnUiThread }
                        try {
                            elevenPlayer?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
                            val player = MediaPlayer()
                            elevenPlayer = player
                            player.setAudioAttributes(
                                android.media.AudioAttributes.Builder()
                                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            player.setDataSource(audioFile.absolutePath)
                            player.setOnPreparedListener {
                                try {
                                    it.start()
                                    webView.evaluateJavascript("window.onElevenSpeakResult && window.onElevenSpeakResult(" + JSONObject.quote(callbackId) + ",true,'')", null)
                                } catch (e: Exception) {
                                    try { it.release() } catch (_: Exception) {}
                                    if (elevenPlayer === it) elevenPlayer = null
                                    audioFile.delete()
                                    webView.evaluateJavascript("window.onElevenSpeakResult && window.onElevenSpeakResult(" + JSONObject.quote(callbackId) + ",false," + JSONObject.quote(e.message ?: "Audio start failed") + ")", null)
                                }
                            }
                            player.setOnCompletionListener { it.release(); if (elevenPlayer === it) elevenPlayer = null; audioFile.delete() }
                            player.setOnErrorListener { p, _, _ ->
                                p.release()
                                if (elevenPlayer === p) elevenPlayer = null
                                audioFile.delete()
                                webView.evaluateJavascript("window.onElevenSpeakResult && window.onElevenSpeakResult(" + JSONObject.quote(callbackId) + ",false,'Audio playback failed')", null)
                                true
                            }
                            player.prepareAsync()
                        } catch (e: Exception) {
                            audioFile.delete()
                            webView.evaluateJavascript("window.onElevenSpeakResult && window.onElevenSpeakResult(" + JSONObject.quote(callbackId) + ",false," + JSONObject.quote(e.message ?: "Audio playback failed") + ")", null)
                        }
                    }
                } catch (e: Exception) {
                    audioFile.delete()
                    runOnUiThread { if (elevenPlaybackGeneration.get() == requestGeneration) webView.evaluateJavascript("window.onElevenSpeakResult && window.onElevenSpeakResult(" + JSONObject.quote(callbackId) + ",false," + JSONObject.quote(e.message ?: "ElevenLabs request failed") + ")", null) }
                }
            }
        }

        @JavascriptInterface
        fun stopElevenLabs() {
            elevenPlaybackGeneration.incrementAndGet()
            runOnUiThread {
                elevenPlayer?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
                elevenPlayer = null
            }
        }

        @JavascriptInterface
        fun startHeyJarvis() {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), wakePermissionCode)
                } else if (startWakeWordService()) { webView.evaluateJavascript("window.onWakeWordStatus(true)", null) }
            }
        }

        @JavascriptInterface
        fun speakWakeAcknowledgement() {
            pendingWakeAcknowledgement = true
            runOnUiThread {
                if (ttsReady) speakWakeAcknowledgementNow()
                else webView.evaluateJavascript("window.onWakeWordError('फोन की आवाज़ अभी तैयार नहीं है')", null)
            }
        }

        private fun speakWakeAcknowledgementNow() {
            pendingWakeAcknowledgement = false
            val engine = textToSpeech
            if (engine == null || !ttsReady) {
                wakeAcknowledgementFinished()
                return
            }
            try {
                val languageResult = engine.setLanguage(Locale.forLanguageTag("en-IN"))
                if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.forLanguageTag("hi-IN"))
                }
                val result = engine.speak("Yes sir.", TextToSpeech.QUEUE_FLUSH, null, "jarvis_wake_yes")
                if (result == TextToSpeech.ERROR) wakeAcknowledgementFinished()
            } catch (_: Exception) {
                wakeAcknowledgementFinished()
            }
        }

        @JavascriptInterface
        fun wakeAcknowledgementFinished() {
            try {
                val intent = Intent(this@MainActivity, WakeWordService::class.java).setAction(WakeWordService.ACTION_ACK_COMPLETE)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            } catch (e: Exception) {
                runOnUiThread { webView.evaluateJavascript("window.onWakeWordError(" + JSONObject.quote(e.message ?: "कमांड सुनना शुरू नहीं हो पाया") + ")", null) }
            }
        }

        @JavascriptInterface
        fun stopHeyJarvis() {
            stopService(Intent(this@MainActivity, WakeWordService::class.java))
            runOnUiThread { webView.evaluateJavascript("window.onWakeWordStatus(false)", null) }
        }

        @JavascriptInterface
        fun getSecureSecret(name: String): String = SecureSecrets.get(this@MainActivity, name) ?: ""

        @JavascriptInterface
        fun setSecureSecret(name: String, value: String): Boolean = SecureSecrets.set(this@MainActivity, name, value)

        @JavascriptInterface
        fun deleteSecureSecret(name: String): Boolean = SecureSecrets.delete(this@MainActivity, name)

        @JavascriptInterface
        fun askGemini(apiKey: String, prompt: String, callbackId: String) {
            thread {
                val result = try {
                    val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
                    val connection = endpoint.openConnection() as HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 8000
                    connection.readTimeout = 15000
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setRequestProperty("x-goog-api-key", apiKey)
                    val body = JSONObject().apply {
                        put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", "तुम MY JARVIS नाम के मददगार हिंदी-अंग्रेज़ी मोबाइल सहायक हो। जवाब सरल, सुरक्षित और संक्षिप्त दो। फोन के ऐसे काम करने का दावा मत करो जिन्हें वास्तव में execute नहीं किया गया।"))))
                        put("contents", org.json.JSONArray().put(JSONObject().put("role", "user").put("parts", org.json.JSONArray().put(JSONObject().put("text", prompt)))))
                        put("generationConfig", JSONObject().put("temperature", 0.5).put("maxOutputTokens", 450))
                    }
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val response = stream.bufferedReader().use { it.readText() }
                    connection.disconnect()
                    val json = JSONObject(response)
                    if (code !in 200..299) throw Exception(json.optJSONObject("error")?.optString("message") ?: "HTTP $code")
                    val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    val answer = StringBuilder()
                    if (parts != null) for (i in 0 until parts.length()) answer.append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    if (answer.isEmpty()) "मुझे जवाब नहीं मिला।" else answer.toString()
                } catch (e: Exception) {
                    "ERROR: " + (e.message ?: "नेटवर्क समस्या")
                }
                val payload = JSONObject().put("id", callbackId).put("text", result).toString()
                runOnUiThread { webView.evaluateJavascript("window.onNativeGeminiResponse($payload)", null) }
            }
        }

        @JavascriptInterface
        fun openExternal(url: String) {
            runOnUiThread {
                try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                catch (_: ActivityNotFoundException) { }
            }
        }

        @JavascriptInterface
        fun launchApp(appId: String) {
            val allowed = mapOf(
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
            val packageName = allowed[appId] ?: return
            runOnUiThread {
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                if (launch != null) startActivity(launch)
                else webView.evaluateJavascript("window.onNativeAppLaunchResult('यह ऐप फोन में इंस्टॉल नहीं है।')", null)
            }
        }

        @JavascriptInterface
        fun launchAppByName(requestedName: String) {
            val wanted = requestedName.lowercase(Locale.ROOT)
                .replace(Regex("^(jarvis\\s*)?(please\\s*)?(open|launch|start|खोलो|खोल|चलाओ|चालू करो)\\s*"), "")
                .trim()
            if (wanted.isBlank()) return
            runOnUiThread {
                try {
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val matches = packageManager.queryIntentActivities(intent, 0)
                    val match = matches.firstOrNull { info ->
                        val label = info.loadLabel(packageManager).toString().lowercase(Locale.ROOT)
                        label == wanted || label.contains(wanted) || wanted.contains(label)
                    }
                    if (match != null) {
                        val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
                        if (launch != null) startActivity(launch)
                        else webView.evaluateJavascript("window.onNativeAppLaunchResult('इस ऐप को खोल नहीं पाया।')", null)
                    } else {
                        webView.evaluateJavascript("window.onNativeAppLaunchResult('यह ऐप नहीं मिला। ऐप का सही नाम बोलें।')", null)
                    }
                } catch (_: Exception) {
                    webView.evaluateJavascript("window.onNativeAppLaunchResult('ऐप की सूची नहीं पढ़ पाया।')", null)
                }
            }
        }

        @JavascriptInterface
        fun startVoiceRecognition(language: String) {
            runOnUiThread {
                pendingVoiceLanguage = language
                getSharedPreferences("jarvis_tts", Context.MODE_PRIVATE).edit().putString("recognition_language", language).apply()
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), voiceInputPermissionCode)
                } else {
                    startNativeVoiceRecognition(language)
                }
            }
        }
    }

    private fun startNativeVoiceRecognition(language: String) {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (language == "auto") "hi-IN" else language)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (language == "auto") "hi-IN" else language)
                if (language == "auto" && Build.VERSION.SDK_INT >= 34) {
                    putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced")
                    putStringArrayListExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", arrayListOf("hi-IN", "en-IN"))
                }
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "MY JARVIS को अपना कमांड बोलें")
            }
            startActivityForResult(intent, voiceRequestCode)
        } catch (_: ActivityNotFoundException) {
            webView.evaluateJavascript("window.onNativeVoiceResult('ERROR: इस फोन में voice recognition सेवा उपलब्ध नहीं है।')", null)
        } catch (e: Exception) {
            webView.evaluateJavascript("window.onNativeVoiceResult(" + JSONObject.quote("ERROR: " + (e.message ?: "voice recognition शुरू नहीं हुआ")) + ")", null)
        }
    }

    private fun speakWithPhoneTts(text: String, language: String) {
        val engine = textToSpeech ?: return
        try {
            val outputLanguage = if (language == "auto") "hi-IN" else language
            val locale = Locale.forLanguageTag(outputLanguage)
            val prefs = getSharedPreferences("jarvis_tts", Context.MODE_PRIVATE)
            prefs.edit().putString("voice_language", outputLanguage).apply()
            val languageResult = engine.setLanguage(locale)
            val savedVoiceName = prefs.getString("voice_name", null)
            val savedVoice = engine.voices?.firstOrNull { it.name == savedVoiceName && it.locale.language == locale.language }
            if (savedVoice != null) engine.voice = savedVoice
            if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                webView.evaluateJavascript("window.onPhoneSpeakError && window.onPhoneSpeakError('इस भाषा की फोन voice उपलब्ध नहीं है। Google Speech Services में भाषा डाउनलोड करें।')", null)
                return
            }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
            if (result == TextToSpeech.ERROR) {
                webView.evaluateJavascript("window.onPhoneSpeakError && window.onPhoneSpeakError('फोन की आवाज़ शुरू नहीं हो सकी।')", null)
            }
        } catch (e: Exception) {
            webView.evaluateJavascript("window.onPhoneSpeakError && window.onPhoneSpeakError(" + JSONObject.quote(e.message ?: "फोन की आवाज़ में समस्या") + ")", null)
        }
    }

    private fun startWakeWordService(): Boolean {
        return try {
            val intent = Intent(this, WakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            true
        } catch (e: Exception) {
            webView.evaluateJavascript("window.onWakeWordError(" + JSONObject.quote(e.message ?: "माइक्रोफोन सेवा शुरू नहीं हुई") + ")", null)
            false
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == wakePermissionCode) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) { if (startWakeWordService()) webView.evaluateJavascript("window.onWakeWordStatus(true)", null) }
            else webView.evaluateJavascript("window.onWakeWordError('माइक्रोफोन अनुमति नहीं मिली')", null)
        } else if (requestCode == voiceInputPermissionCode) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startNativeVoiceRecognition(pendingVoiceLanguage)
            else webView.evaluateJavascript("window.onNativeVoiceResult('ERROR: voice command के लिए microphone अनुमति दें।')", null)
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(wakeReceiver) } catch (_: Exception) {}
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        textToSpeech?.stop()
        elevenPlayer?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        elevenPlayer = null
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequestCode) {
            val callback = fileChooserCallback
            fileChooserCallback = null
            val selected = if (resultCode == RESULT_OK) {
                try {
                    WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                        ?: data?.clipData?.let { clip ->
                            Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
                        }
                        ?: data?.data?.let { arrayOf(it) }
                } catch (_: Exception) {
                    data?.clipData?.let { clip ->
                        Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
                    } ?: data?.data?.let { arrayOf(it) }
                }
            } else null
            callback?.onReceiveValue(selected)
        } else if (requestCode == voiceRequestCode) {
            val spoken = if (resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null
            val value = JSONObject.quote(spoken ?: "")
            webView.evaluateJavascript("window.onNativeVoiceResult($value)", null)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
