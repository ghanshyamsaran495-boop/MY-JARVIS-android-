MY JARVIS Android APK - फोन से build करने का प्रोजेक्ट

महत्वपूर्ण:
- यह शुरुआती टेस्ट APK प्रोजेक्ट है, अंतिम/गारंटीड wake-word उत्पाद नहीं।
- Wake Word: Hii Jarvis
- स्क्रीन बंद होने पर भी foreground microphone service सुनना जारी रख सकती है; Android/फोन की battery restrictions असर डाल सकती हैं।
- Wake Word चालू होने पर foreground notification दिखेगा; बंद करने के लिए notification का Stop बटन इस्तेमाल करें।
- Android SpeechRecognizer आमतौर पर इंटरनेट/Google speech service पर निर्भर करता है; लगातार wake-word detection की विश्वसनीयता फोन/भाषा सेवा पर निर्भर है।
- Android की बैटरी/माइक्रोफोन अनुमति और निर्माता की background restrictions असर डाल सकती हैं।
- फिलहाल voice commands: YouTube, Google, समय, तारीख, volume up/down.
- APK GitHub Actions से बनेगा; signing/release अभी configured नहीं है, यह debug APK है।

फोन से इस्तेमाल:
1. GitHub repository में मौजूदा files के साथ इस ZIP की पूरी files upload/replace करें।
2. .github/workflows/build-apk.yml सहित folders upload हों, यह सुनिश्चित करें।
3. GitHub में Actions tab खोलें।
4. Build MY JARVIS APK workflow चुनें और Run workflow दबाएँ (या main पर push के बाद build चलेगा)।
5. सफल run में Artifacts से MY-JARVIS-debug-apk डाउनलोड करें।
6. ZIP खोलकर app-debug.apk install करें।

ध्यान दें: इस प्रोजेक्ट को मौजूदा PWA repository में merge करते समय GitHub root में settings.gradle, build.gradle, gradle.properties और app/ folder होने चाहिए।
