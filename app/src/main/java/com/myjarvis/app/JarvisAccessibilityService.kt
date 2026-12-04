package com.myjarvis.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * User-directed accessibility actions for people with motor and visual disabilities.
 * Screen text is inspected only when the user explicitly requests "read screen".
 */
class JarvisAccessibilityService : AccessibilityService(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            notificationTimeout = 120
        }
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.forLanguageTag("hi-IN")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately do not collect, log, transmit, or continuously read screen content.
    }

    override fun onInterrupt() {
        tts?.stop()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    private fun speak(message: String) {
        if (message.isNotBlank()) tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis_accessibility")
    }

    private fun visit(node: AccessibilityNodeInfo?, action: (AccessibilityNodeInfo) -> Boolean): Boolean {
        if (node == null) return false
        if (action(node)) return true
        for (index in 0 until node.childCount) {
            if (visit(node.getChild(index), action)) return true
        }
        return false
    }

    private fun runUserCommand(raw: String): Boolean {
        val command = raw.trim()
        val normalized = command.lowercase(Locale.ROOT)
        return when {
            normalized in listOf("back", "go back", "वापस", "पीछे जाओ") -> {
                val ok = performGlobalAction(GLOBAL_ACTION_BACK)
                speak(if (ok) "वापस जा रहे हैं" else "वापस नहीं जा सके")
                ok
            }
            normalized in listOf("home", "go home", "होम", "होम स्क्रीन") -> {
                val ok = performGlobalAction(GLOBAL_ACTION_HOME)
                speak(if (ok) "होम स्क्रीन" else "होम स्क्रीन नहीं खुली")
                ok
            }
            normalized.contains("read screen") || normalized.contains("स्क्रीन पढ़ो") ||
                normalized.contains("स्क्रीन पढ़कर सुनाओ") -> {
                val root = rootInActiveWindow
                val pieces = mutableListOf<String>()
                visit(root) { node ->
                    val value = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
                    if (value.isNotBlank() && pieces.size < 45 && (pieces.isEmpty() || pieces.last() != value)) pieces.add(value)
                    false
                }
                val output = pieces.joinToString(". ").take(3500)
                speak(if (output.isBlank()) "इस स्क्रीन पर पढ़ने योग्य टेक्स्ट नहीं मिला" else output)
                output.isNotBlank()
            }
            normalized in listOf("scroll down", "नीचे स्क्रॉल", "नीचे करो") -> scroll(true)
            normalized in listOf("scroll up", "ऊपर स्क्रॉल", "ऊपर करो") -> scroll(false)
            normalized.startsWith("tap ") || normalized.startsWith("क्लिक ") || normalized.startsWith("दबाओ ") -> {
                val target = command.substringAfter(' ').trim()
                tapLabel(target)
            }
            else -> false
        }
    }

    private fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        var done = false
        visit(root) { node ->
            if (node.isScrollable) {
                done = node.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                done
            } else false
        }
        speak(if (done) "स्क्रॉल कर रहा हूँ" else "स्क्रॉल करने योग्य हिस्सा नहीं मिला")
        return done
    }

    private fun tapLabel(label: String): Boolean {
        if (label.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        var done = false
        visit(root) { node ->
            val text = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
            if (text.equals(label, ignoreCase = true) && node.isClickable) {
                done = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                done
            } else false
        }
        speak(if (done) "$label चुना" else "$label विकल्प नहीं मिला")
        return done
    }

    companion object {
        @Volatile private var instance: JarvisAccessibilityService? = null

        fun performUserCommand(command: String): Boolean = instance?.runUserCommand(command) ?: false
        fun isConnected(): Boolean = instance != null
    }
}
