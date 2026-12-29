package com.mikasha.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.MediaStore
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

class WakeWordService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_START = "com.mikasha.assistant.START_WAKE"
        const val ACTION_STOP = "com.mikasha.assistant.STOP_WAKE"
        const val EXTRA_LANGUAGE = "recognition_language"
        private const val CHANNEL = "mikasha_voice"
        private const val NOTIFICATION_ID = 701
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
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        createChannel()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val preferred = Locale.forLanguageTag(language)
            val result = tts?.setLanguage(preferred)
            val voices = tts?.voices.orEmpty()
            val voice = voices.firstOrNull {
                it.locale.language == preferred.language &&
                    (it.name.contains("female", true) || it.name.contains("woman", true)) &&
                    !it.isNetworkConnectionRequired
            } ?: voices.firstOrNull {
                it.locale.language == "en" &&
                    (it.name.contains("female", true) || it.name.contains("woman", true)) &&
                    !it.isNetworkConnectionRequired
            }
            if (voice != null) tts?.voice = voice
            tts?.setPitch(0.94f)
            tts?.setSpeechRate(0.94f)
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
            ACTION_START, null -> {
                language = intent?.getStringExtra(EXTRA_LANGUAGE) ?: language
                languageIndex = recognitionLanguages.indexOf(language).coerceAtLeast(0)
                startForeground(NOTIFICATION_ID, notification())
                active = true
                waitingForCommand = false
                acquireWakeLock()
                scheduleListen(900)
            }
        }
        return START_STICKY
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (wakeLock?.isHeld != true) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MIKASHA:VoiceWakeLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) { }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "MIKASHA Voice", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "MIKASHA की लगातार वॉइस वेक सेवा"
                }
            )
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MIKASHA सक्रिय है")
            .setContentText("सिर्फ “MIKASHA” कहें, फिर अपना आदेश बोलें")
            .setContentIntent(open)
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
                    if (active) {
                        if (waitingForCommand) {
                            waitingForCommand = false
                            speak("आदेश सुनाई नहीं दिया। फिर से MIKASHA कहें।")
                        }
                        languageIndex = (languageIndex + 1) % recognitionLanguages.size
                        scheduleListen(650)
                    }
                }
                override fun onResults(results: Bundle?) {
                    if (!active) return
                    val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (phrase.isNotBlank()) {
                        if (waitingForCommand) {
                            waitingForCommand = false
                            executeCommand(clean(phrase))
                            scheduleListen(1000)
                        } else {
                            detectWakeWord(phrase)
                        }
                    } else {
                        scheduleListen(500)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val selectedLanguage = recognitionLanguages[languageIndex]
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, selectedLanguage)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, selectedLanguage)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) {
            languageIndex = (languageIndex + 1) % recognitionLanguages.size
            scheduleListen(1200)
        }
    }

    private fun clean(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun detectWakeWord(raw: String) {
        val phrase = clean(raw)
        val wakeWords = listOf(
            "hey mikasha", "hello mikasha", "ok mikasha", "okay mikasha", "hey mikasa",
            "हे मिकाशा", "हेलो मिकाशा", "ओके मिकाशा", "मिकाशा", "मिका शा",
            "હે મિકાશા", "હેલો મિકાશા", "ઓકે મિકાશા", "મિકાશા", "મિકાસા",
            "mikasha", "mikasa"
        )
        if (wakeWords.any { phrase.contains(clean(it)) }) {
            waitingForCommand = true
            scheduleListen(500)
        } else {
            scheduleListen(350)
        }
    }

    private fun executeCommand(normalized: String) {
        val command = clean(normalized)
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager

        // Phone controls are handled locally: they must not depend on Gemini or internet.
        when {
            hasAny(command, "volume up", "sound up", "आवाज़ बढ़ाओ", "आवाज बढ़ाओ", "वॉल्यूम बढ़ाओ", "વોલ્યુમ વધારો", "અવાજ વધારો", "volume vadhaaro", "volume badhao") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                speak("जी, आवाज़ बढ़ा दी।")
                return
            }
            hasAny(command, "volume down", "sound down", "आवाज़ कम करो", "आवाज कम करो", "वॉल्यूम कम करो", "વોલ્યુમ ઓછો કરો", "અવાજ ઓછો કરો", "volume ghatao", "volume kam karo") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                speak("जी, आवाज़ कम कर दी।")
                return
            }
            hasAny(command, "mute", "आवाज़ बंद", "साइलेंट", "મ્યૂટ", "અવાજ બંધ") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                speak("जी, मीडिया आवाज़ म्यूट कर दी।")
                return
            }
            hasAny(command, "unmute", "आवाज़ चालू", "म्यूट हटाओ", "અવાજ ચાલુ", "મ્યૂટ દૂર કરો") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                speak("जी, आवाज़ चालू कर दी।")
                return
            }
            hasAny(command, "wifi settings", "wi fi settings", "वाईफाई सेटिंग", "वाई फाई सेटिंग", "વાઇફાઇ સેટિંગ") -> {
                openSystemPage(Intent(Settings.ACTION_WIFI_SETTINGS), "वाई-फाई सेटिंग")
                return
            }
            hasAny(command, "bluetooth settings", "ब्लूटूथ सेटिंग", "ब्लूटूथ खोलो", "બ્લૂટૂથ સેટિંગ") -> {
                openSystemPage(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "ब्लूटूथ सेटिंग")
                return
            }
            hasAny(command, "settings", "सेटिंग खोलो", "सेटिंग्स खोलो", "सेटिंग ओपन", "સેટિંગ્સ ખોલો") -> {
                openSystemPage(Intent(Settings.ACTION_SETTINGS), "सेटिंग")
                return
            }
            hasAny(command, "camera", "कैमरा", "કેમેરા") -> {
                val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (camera.resolveActivity(packageManager) != null) {
                    try { startActivity(camera); speak("जी, कैमरा खोल रही हूँ।") }
                    catch (_: Exception) { speak("फोन ने कैमरा खोलने से रोका।") }
                } else speak("कैमरा ऐप नहीं मिला।")
                return
            }
        }

        val aliases = linkedMapOf(
            "youtube" to listOf("youtube", "you tube", "યુટ્યુબ", "યુ ટ્યુબ", "यूट्यूब", "यु ट्यूब"),
            "whatsapp" to listOf("whatsapp", "વોટ્સએપ", "વોટ્સ એપ", "व्हाट्सएप", "व्हाट्स ऐप", "व्हाट्स अप"),
            "instagram" to listOf("instagram", "ઇન્સ્ટાગ્રામ", "इंस्टाग्राम"),
            "chrome" to listOf("chrome", "ક્રોમ", "क्रोम"),
            "phone" to listOf("phone", "dialer", "ફોન", "फोन", "કોલ", "कॉल"),
            "maps" to listOf("maps", "google maps", "મેપ્સ", "નકશા", "मैप्स", "गूगल मैप"),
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
        val removable = listOf(
            "please", "open", "launch", "start", "show", "go to", "app", "khol", "kholo",
            "khol do", "chalu karo", "chalu kar", "open karo", "ખોલો", "ખોલ", "દેખાડો",
            "खोलो", "खोल", "खोल दो", "चालू करो", "चालू कर", "ओपन करो", "दिखाओ", "शुरू करो", "जरा"
        )
        var target = command
        removable.sortedByDescending { it.length }.forEach { target = target.replace(clean(it), " ") }
        target = target.replace(Regex("\\s+"), " ").trim()
        val matched = aliases.entries.firstOrNull { (_, words) ->
            words.any { target.contains(clean(it)) || command == clean(it) }
        }?.key

        var packageName: String? = matched?.let { packageNames[it] }
        if (matched == "phone") packageName = findInstalledPackage(listOf("dialer", "phone"))
        if (matched == "gallery") packageName = findInstalledPackage(listOf("gallery", "photos"))
        if (matched == "messages") packageName = findInstalledPackage(listOf("messaging", "messages"))
        if (packageName == null) packageName = findInstalledPackageBySpokenName(target)

        if (packageName.isNullOrBlank()) {
            speak("जी, सोच रही हूँ।")
            MikashaAiClient.ask(normalized) { reply, error ->
                handler.post {
                    if (!active) return@post
                    if (!reply.isNullOrBlank()) speak(reply.take(900))
                    else speak(error ?: "अभी जवाब नहीं मिल पाया।")
                }
            }
            return
        }
        launchApplication(packageName)
    }

    private fun hasAny(command: String, vararg phrases: String): Boolean =
        phrases.any { command.contains(clean(it)) }

    private fun openSystemPage(intent: Intent, label: String) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            speak("जी, $label खोल रही हूँ।")
        } catch (_: Exception) {
            speak("$label नहीं खुल सकी।")
        }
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
            speak("जी, खोल रही हूँ।")
        } catch (_: Exception) {
            speak("फोन ने बैकग्राउंड से ऐप खोलना रोका।")
        }
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
