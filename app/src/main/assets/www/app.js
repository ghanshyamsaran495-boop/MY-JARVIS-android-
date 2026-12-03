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