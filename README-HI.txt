MIKASHA — शुरुआती Android प्रोजेक्ट

इस ZIP में एक शुरुआती Android ऐप है:
- नाम MIKASHA
- हिंदी में स्क्रीन और बोलकर जवाब
- माइक्रोफोन से हिंदी speech recognition (फोन के speech service पर निर्भर)
- Android Text-to-Speech; हिंदी आवाज़ चुनने की कोशिश करता है
- समय, YouTube और Settings की कुछ स्थानीय कमांड

महत्वपूर्ण:
यह पूरा VeloxAI-आधारित assistant नहीं है। इसमें अभी Gemini/Online AI, पूर्ण Offline AI,
Wake Word, लगातार background listening, Accessibility automation और व्यापक phone control
नहीं जोड़े गए हैं। महिला हिंदी आवाज़ तभी मिलेगी जब फोन के TTS इंजन में ऐसी आवाज़ उपलब्ध हो।
इस प्रोजेक्ट को इस वातावरण में compile या OnePlus 7 Pro पर test नहीं किया गया है।

APK बनाने का आसान तरीका:
1. GitHub पर अपनी नई खाली repository MIKASHA बनाएँ।
2. इस ZIP की फाइलें उसमें upload करें।
3. Actions टैब खोलें और "Build MIKASHA APK" workflow चलाएँ।
4. सफल build के बाद workflow run के Artifacts में MIKASHA-debug-apk मिलेगा।
