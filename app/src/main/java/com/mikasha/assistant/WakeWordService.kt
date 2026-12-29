package com.mikasha.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.text.Normalizer
import java.util.Locale

class WakeWordService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_START = "com.mikasha.assistant.START_WAKE"
        const val ACTION_STOP = "com.mikasha.assistant.STOP_WAKE"
        const val EXTRA_LANGUAGE = "recognition_language"
        private const val CHANNEL = "mikasha_voice"
        private const val NOTIFICATION_ID = 701
        private const val LAUNCH_NOTIFICATION_ID = 702
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var active = false
    private var waitingForCommand = false
    private var language = "hi-IN"
    private var languageIndex = 0
    private val recognitionLanguages = listOf("hi-IN", "gu-IN", "en-IN")

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        createChannel()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts?.setLanguage(Locale.forLanguageTag(language))
            val voice = tts?.voices?.firstOrNull {
                it.locale.language == Locale.forLanguageTag(language).language &&
                    it.name.contains("female", true)
            }
            if (voice != null) tts?.voice = voice
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                active = false
                handler.removeCallbacksAndMessages(null)
                recognizer?.cancel()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                language = intent.getStringExtra(EXTRA_LANGUAGE) ?: "hi-IN"
                languageIndex = recognitionLanguages.indexOf(language).coerceAtLeast(0)
                startForeground(NOTIFICATION_ID, notification())
                active = true
                waitingForCommand = false
                speak("MIKASHA सुन रही है। हिंदी, गुजराती या अंग्रेज़ी में बोलें।")
                scheduleListen(700)
            }
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "MIKASHA Voice", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "MIKASHA voice listening status and app launch actions"
                }
            )
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MIKASHA सुन रही है")
            .setContentText("ऐप का नाम बोलें • बंद करने के लिए Stop")
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mikasha_voice")
    }

    private fun scheduleListen(delay: Long = 500) {
        if (!active) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ listenOnce() }, delay)
    }

    private fun listenOnce() {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("इस फोन में स्पीच रिकग्निशन उपलब्ध नहीं है। Google Speech Services चालू करें।")
            scheduleListen(3000)
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    languageIndex = (languageIndex + 1) % recognitionLanguages.size
                    scheduleListen(450)
                }
                override fun onResults(results: Bundle?) {
                    val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (phrase.isNotBlank()) processPhrase(phrase)
                    languageIndex = (languageIndex + 1) % recognitionLanguages.size
                    scheduleListen(500)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val selectedLanguage = recognitionLanguages[languageIndex]
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, selectedLanguage)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, selectedLanguage)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                if (Build.VERSION.SDK_INT >= 34) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED, true)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCHING_ALLOWED, true)
                }
            }
            recognizer?.startListening(request)
        } catch (_: Exception) {
            languageIndex = (languageIndex + 1) % recognitionLanguages.size
            scheduleListen(1200)
        }
    }

    private fun clean(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun processPhrase(raw: String) {
        val phrase = clean(raw)
        val wakeWords = listOf(
            "hey mikasha", "hello mikasha", "ok mikasha", "okay mikasha", "hey mikasa",
            "हे मिकाशा", "हेलो मिकाशा", "ओके मिकाशा", "मिकाशा", "मिका शा",
            "હે મિકાશા", "હેલો મિકાશા", "ઓકે મિકાશા", "મિકાશા", "મિકાસા",
            "mikasha", "mikasa"
        )
        val foundWake = wakeWords.map { clean(it) }.firstOrNull { phrase.contains(it) }
        if (!waitingForCommand) {
            if (foundWake == null) return
            val afterWake = phrase.substringAfter(foundWake).trim()
            waitingForCommand = true
            if (afterWake.isBlank()) {
                speak("હા, બોલો. / हाँ, बोलिए।")
                return
            }
            waitingForCommand = false
            executeCommand(afterWake)
            return
        }
        waitingForCommand = false
        executeCommand(phrase)
    }

    private fun executeCommand(phrase: String) {
        val normalized = clean(phrase)
        val aliases = linkedMapOf(
            "youtube" to listOf("youtube", "you tube", "યુટ્યુબ", "યુ ટ્યુબ", "यूट्यूब", "यु ट्यूब"),
            "whatsapp" to listOf("whatsapp", "વોટ્સએપ", "વોટ્સ એપ", "व्हाट्सएप", "व्हाट्स ऐप", "व्हाट्स अप"),
            "instagram" to listOf("instagram", "ઇન્સ્ટાગ્રામ", "इंस्टाग्राम"),
            "chrome" to listOf("chrome", "ક્રોમ", "क्रोम"),
            "camera" to listOf("camera", "કેમેરા", "कैमरा"),
            "phone" to listOf("phone", "dialer", "ફોન", "फोन", "કોલ", "कॉल"),
            "maps" to listOf("maps", "google maps", "મેપ્સ", "નકશા", "मैप्स", "गूगल मैप"),
            "settings" to listOf("settings", "સેટિંગ્સ", "सेटिंग", "सेटिंग्स"),
            "gallery" to listOf("gallery", "photos", "ગેલેરી", "ફોટોઝ", "गैलरी", "फोटो"),
            "play store" to listOf("play store", "પ્લે સ્ટોર", "प्ले स्टोर"),
            "messages" to listOf("messages", "sms", "મેસેજ", "સંદેશ", "मैसेज", "संदेश")
        )
        val packageNames = mapOf(
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "instagram" to "com.instagram.android",
            "chrome" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps",
            "play store" to "com.android.vending"
        )
        val verbWords = listOf(
            "please", "open", "launch", "start", "show", "go to", "app", "khol", "kholo",
            "khol do", "chalu karo", "chalu kar", "open karo", "kholo ne", "શરૂ કરો",
            "ચાલુ કરો", "ખોલો", "ખોલ", "દેખાડો", "ઉઘાડો", "खोलो", "खोल", "खोल दो",
            "चालू करो", "चालू कर", "ओपन करो", "दिखाओ", "शुरू करो", "कर दो", "करो", "जरा"
        )
        var target = normalized
        verbWords.sortedByDescending { it.length }.forEach { target = target.replace(clean(it), " ") }
        target = target.replace(Regex("\\s+"), " ").trim()

        val matched = aliases.entries.firstOrNull { (_, words) ->
            words.any { target.contains(clean(it)) || normalized == clean(it) }
        }?.key

        var packageName: String? = matched?.let { packageNames[it] }
        if (matched == "camera") packageName = findInstalledPackage(listOf("camera"))
        if (matched == "phone") packageName = findInstalledPackage(listOf("dialer", "phone"))
        if (matched == "settings") packageName = "com.android.settings"
        if (matched == "gallery") packageName = findInstalledPackage(listOf("gallery", "photos"))
        if (matched == "messages") packageName = findInstalledPackage(listOf("messaging", "messages"))

        if (packageName == null) {
            packageName = findInstalledPackageBySpokenName(target)
        }
        if (packageName.isNullOrBlank()) {
            speak("यह ऐप नहीं मिली। ऐप का नाम साफ़ बोलें।")
            return
        }
        launchApplication(packageName)
    }

    private fun findInstalledPackage(hints: List<String>): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return try {
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .firstOrNull { info ->
                    val pkg = info.activityInfo.packageName.lowercase(Locale.ROOT)
                    val label = info.loadLabel(packageManager).toString().lowercase(Locale.ROOT)
                    hints.any { pkg.contains(it) || label.contains(it) }
                }?.activityInfo?.packageName
        } catch (_: Exception) { null }
    }

    private fun findInstalledPackageBySpokenName(target: String): String? {
        if (target.isBlank()) return null
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .map { it.activityInfo.packageName to clean(it.loadLabel(packageManager).toString()) }
                .distinctBy { it.first }
                .firstOrNull { (pkg, label) ->
                    label.isNotBlank() && (label == target || target.contains(label) || label.contains(target)) &&
                        pkg != packageName
                }?.first
        } catch (_: Exception) { null }
    }

    private fun launchApplication(packageName: String) {
        try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent == null) {
                speak("इस ऐप को खोलने का रास्ता नहीं मिला।")
                return
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(launchIntent)
            speak("ऐप खोल रही हूँ।")
        } catch (_: Exception) {
            showLaunchNotification(packageName)
            speak("फोन ने बैकग्राउंड से ऐप खोलने की अनुमति नहीं दी। नोटिफिकेशन पर टैप करें।")
        }
    }

    private fun showLaunchNotification(packageName: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val pending = PendingIntent.getActivity(
            this, packageName.hashCode(), launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("MIKASHA: ऐप खोलने के लिए टैप करें")
            .setContentText(packageName)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(LAUNCH_NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
