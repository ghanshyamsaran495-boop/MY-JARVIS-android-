
if (typeof window.addBubble !== "function") {
  window.addBubble = function (message) {
    const chat = document.getElementById("chat");
    if (!chat) return;
    const bubble = document.createElement("div");
    bubble.className = "bubble bot";
    bubble.textContent = String(message || "");
    chat.appendChild(bubble);
    chat.scrollTop = chat.scrollHeight;
  };
}
window.onNativeVoiceResult = (spoken) => {
  const text = (spoken || "").trim();

  if (text.startsWith("ERROR: ")) {
    addBubble(text.slice(7));
    setStatus("मैं तैयार हूँ।");
    return;
  }

  if (!text) {
    addBubble("आवाज़ समझ नहीं आई। कृपया दोबारा साफ़ बोलें।");
    setStatus("मैं तैयार हूँ।");
    return;
  }

  promptBox.value = text;

  const handledAsCommand = runVoiceCommand(text);
  if (!handledAsCommand) {
    send(text);
  }

  setStatus("मैं तैयार हूँ।");
};

function runVoiceCommand(rawText) {
  const normalized = rawText.toLowerCase().trim();

  // यहाँ उन शब्दों/कमांड्स को रखें जिन्हें ऐप/डिवाइस एक्शन के रूप में चलाना है
  const isDeviceCommand =
    normalized.includes("youtube") ||
    normalized.includes("यूट्यूब") ||
    normalized.includes("whatsapp") ||
    normalized.includes("व्हाट्सएप") ||
    normalized.includes("wifi") ||
    normalized.includes("वाइफाई") ||
    normalized.includes("bluetooth") ||
    normalized.includes("ब्लूटूथ") ||
    normalized.includes("settings") ||
    normalized.includes("सेटिंग") ||
    normalized.includes("alarm") ||
    normalized.includes("अलार्म") ||
    normalized.startsWith("open ") ||
    normalized.startsWith("खोलो ");

  if (!isDeviceCommand) {
    return false;
  }

  if (window.AndroidJarvis && typeof window.AndroidJarvis.executeCommand === "function") {
    const ok = window.AndroidJarvis.executeCommand(rawText);
    if (ok) {
      addBubble("कमांड चलाया जा रहा है: " + rawText);
      if (typeof window.AndroidJarvis.speak === "function") {
        window.AndroidJarvis.speak("जी, कमांड पूरा कर रहा हूँ।", "hi-IN");
      }
      return true;
    }
  }

  return false;
}

// Native wake-word bridge: "Hey Jarvis" -> "Yes sir" -> listen for one command.
(() => {
  const statusEl = document.getElementById("status");
  const wakeStatusEl = document.getElementById("wakeStatus");
  const wakeToggle = document.getElementById("wakeToggle");
  const startButton = document.getElementById("wakeStart");
  const stopButton = document.getElementById("wakeStop");
  let wakeEnabled = false;
  let ackInProgress = false;

  function paintWakeState(enabled) {
    wakeEnabled = !!enabled;
    if (wakeToggle) {
      wakeToggle.textContent = wakeEnabled ? "🎙️ Hey Jarvis: ON" : "🎙️ Hey Jarvis: OFF";
      wakeToggle.setAttribute("aria-pressed", String(wakeEnabled));
    }
    if (wakeStatusEl) wakeStatusEl.textContent = wakeEnabled
      ? "Hey Jarvis चालू है। बोलिए: Hey Jarvis"
      : "Wake word बंद है।";
    if (statusEl && !ackInProgress) statusEl.textContent = wakeEnabled ? "मैं सुन रहा हूँ।" : "मैं तैयार हूँ।";
  }

  function startWake() {
    if (!window.AndroidJarvis || typeof window.AndroidJarvis.startWakeWordService !== "function") {
      if (statusEl) statusEl.textContent = "इस APK में Wake Word bridge उपलब्ध नहीं है।";
      return;
    }
    paintWakeState(true);
    window.AndroidJarvis.startWakeWordService();
  }

  function stopWake() {
    if (window.AndroidJarvis && typeof window.AndroidJarvis.stopWakeWordService === "function") {
      window.AndroidJarvis.stopWakeWordService();
    }
    ackInProgress = false;
    paintWakeState(false);
  }

  if (wakeToggle) wakeToggle.addEventListener("click", () => wakeEnabled ? stopWake() : startWake());
  if (startButton) startButton.addEventListener("click", startWake);
  if (stopButton) stopButton.addEventListener("click", stopWake);

  window.onWakeWordStatus = (listening) => {
    if (listening) paintWakeState(true);
  };

  window.onWakeWordError = (message) => {
    ackInProgress = false;
    if (statusEl) statusEl.textContent = message || "Microphone में समस्या है।";
    if (wakeStatusEl) wakeStatusEl.textContent = message || "Microphone में समस्या है।";
  };

  window.onWakeWordDetected = () => {
    if (ackInProgress) return;
    ackInProgress = true;
    if (statusEl) statusEl.textContent = "Yes sir — अब कमांड बोलिए।";
    if (window.AndroidJarvis && typeof window.AndroidJarvis.speak === "function") {
      window.AndroidJarvis.speak("Yes sir", "en-IN");
    } else {
      ackInProgress = false;
      if (statusEl) statusEl.textContent = "Voice reply उपलब्ध नहीं है।";
    }
  };

  window.onWakeAckFinished = () => {
    ackInProgress = false;
    if (statusEl) statusEl.textContent = "जी, बोलिए।";
  };

  window.onNativeVoiceResult = (spoken) => {
    const text = (spoken || "").trim();
    if (!text) {
      if (statusEl) statusEl.textContent = "आवाज़ समझ नहीं आई। फिर से बोलिए।";
      return;
    }
    const prompt = document.getElementById("prompt");
    if (prompt) prompt.value = text;
    if (typeof window.runVoiceCommand === "function" && window.runVoiceCommand(text)) return;
    if (statusEl) statusEl.textContent = "आपने कहा: " + text;
    const chat = document.getElementById("chat");
    if (chat) {
      const bubble = document.createElement("div");
      bubble.className = "bubble user";
      bubble.textContent = text;
      chat.appendChild(bubble);
    }
  };
})();
