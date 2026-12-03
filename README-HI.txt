MY JARVIS Android APK — Version 1.2.9

इस version में:
- Hindi + English voice command support.
- Wake word: Hey Jarvis / Jarvis.
- Wake word के बाद “Yes sir”, फिर अगला command सुना जाता है।
- Screen ON रहते foreground microphone service काम करती है।
- Screen OFF होते ही microphone, recognizer और service बंद होते हैं।
- App unlock करके दोबारा foreground में लाने पर पहले से enabled wake word फिर शुरू होता है।
- Accessibility Service का उपयोग नहीं होता।
- छह app themes: JARVIS Dark, Ocean Blue, Neon Purple, Matrix Green, Crimson Red, Light Mode.
- Signed release APK GitHub Actions से बनता है और APK signature तथा package/version metadata verify किए जाते हैं।

महत्वपूर्ण सीमाएँ:
- Android की microphone foreground-service अनुमति और while-in-use restrictions लागू होती हैं। Wake word को ऐप के खुले/foreground होने पर ON करें।
- Screen OFF के दौरान listening नहीं होगी। Unlock के बाद ऐप को foreground में लाएँ; पहले से ON था तो wake word फिर शुरू होगा।
- SpeechRecognizer का audio processing Android के चुने हुए speech provider पर निर्भर करता है; कुछ providers को internet चाहिए।
- फोन निर्माता की battery/background restrictions listening की स्थिरता को प्रभावित कर सकती हैं।
- Successful CI build, phone पर वास्तविक microphone/device test का विकल्प नहीं है।

Build:
- GitHub Actions: Build JARVIS AI Signed Release APK
- Release artifact: MY-JARVIS-1.2.9-RELEASE-APK
- Package: com.jarvisai.assistant
- Version: 1.2.9 (versionCode 30)
