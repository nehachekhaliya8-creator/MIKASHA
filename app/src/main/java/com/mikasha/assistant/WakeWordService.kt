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
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class WakeWordService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_START = "com.mikasha.assistant.START_WAKE"
        const val ACTION_STOP = "com.mikasha.assistant.STOP_WAKE"
        const val EXTRA_LANGUAGE = "recognition_language"
        private const val CHANNEL = "mikasha_voice"
        private const val NOTIFICATION_ID = 701
        private const val UTTERANCE_ID = "mikasha_voice"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val listenRunnable = Runnable { listenOnce() }
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var active = false
    private var listening = false
    private var speaking = false
    private var waitingForCommand = false
    private var language = "hi-IN"
    private var wakeLock: PowerManager.WakeLock? = null
    private var consecutiveErrors = 0

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        createChannel()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (!ttsReady) return
        val preferred = Locale.forLanguageTag(language)
        val voices = tts?.voices.orEmpty()
        val voice = voices.firstOrNull {
            it.locale.language == preferred.language &&
                (it.name.contains("female", true) || it.name.contains("woman", true)) &&
                !it.isNetworkConnectionRequired
        } ?: voices.firstOrNull {
            it.locale.language == preferred.language && !it.isNetworkConnectionRequired
        } ?: voices.firstOrNull {
            it.locale.language == "en" && !it.isNetworkConnectionRequired
        }
        if (voice != null) tts?.voice = voice
        tts?.setLanguage(preferred)
        tts?.setPitch(0.94f)
        tts?.setSpeechRate(0.94f)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                handler.post { speaking = true }
            }
            override fun onDone(utteranceId: String?) {
                handler.post {
                    speaking = false
                    if (active) scheduleListen(350)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handler.post {
                    speaking = false
                    if (active) scheduleListen(350)
                }
            }
        })
        if (active) scheduleListen(250)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                active = false
                handler.removeCallbacksAndMessages(null)
                listening = false
                recognizer?.cancel()
                recognizer?.destroy()
                recognizer = null
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                language = intent?.getStringExtra(EXTRA_LANGUAGE) ?: language
                startForeground(NOTIFICATION_ID, notification())
                active = true
                waitingForCommand = false
                acquireWakeLock()
                scheduleListen(700)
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
            getSystemService(NotificationManager::class.java).createNotificationChannel(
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
            .setContentText("“MIKASHA” कहें, फिर अपना आदेश बोलें")
            .setContentIntent(open).setOngoing(true).build()
    }

    private fun speak(text: String) {
        if (!active) return
        if (ttsReady) {
            handler.removeCallbacks(listenRunnable)
            recognizer?.cancel()
            listening = false
            speaking = true
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
        } else {
            scheduleListen(500)
        }
    }

    private fun scheduleListen(delay: Long = 400) {
        if (!active) return
        handler.removeCallbacks(listenRunnable)
        if (speaking) return
        handler.postDelayed(listenRunnable, delay)
    }

    private fun ensureRecognizer(): Boolean {
        if (recognizer != null) return true
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return false
        // Use Android's selected speech provider (normally Google Speech Services).
        // On-device service availability does not guarantee that Hindi language data is installed.
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                if (!active) return
                // No-match and timeout are normal during hands-free wake-word waiting.
                if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                    error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    // Recover from missing language packs, audio/provider failures and busy recognizers.
                    try { recognizer?.cancel() } catch (_: Exception) { }
                    try { recognizer?.destroy() } catch (_: Exception) { }
                    recognizer = null
                    consecutiveErrors++
                }
                if (waitingForCommand && (error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    waitingForCommand = false
                }
                scheduleListen(if (consecutiveErrors > 2) 1200 else 450)
            }
            override fun onResults(results: Bundle?) {
                listening = false
                if (!active) return
                consecutiveErrors = 0
                val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (phrase.isBlank()) {
                    scheduleListen(350)
                    return
                }
                if (waitingForCommand) {
                    waitingForCommand = false
                    executeCommand(clean(phrase))
                } else {
                    val remainder = wakeWordRemainder(phrase)
                    if (remainder != null) {
                        if (remainder.isNotBlank()) executeCommand(remainder)
                        else {
                            waitingForCommand = true
                            scheduleListen(250)
                        }
                    } else scheduleListen(250)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        return recognizer != null
    }

    private fun listenOnce() {
        if (!active || speaking || listening) return
        if (!ensureRecognizer()) {
            scheduleListen(1800)
            return
        }
        try {
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 800L)
            }
            listening = true
            recognizer?.startListening(request)
        } catch (_: Exception) {
            listening = false
            try { recognizer?.destroy() } catch (_: Exception) { }
            recognizer = null
            scheduleListen(1000)
        }
    }

    private fun clean(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    // Returns text spoken after the wake word, allowing “MIKASHA, open WhatsApp” in one turn.
    private fun wakeWordRemainder(raw: String): String? {
        val phrase = clean(raw)
        val wakeWords = listOf(
            "hey mikasha", "hello mikasha", "ok mikasha", "okay mikasha", "hey mikasa",
            "हे मिकाशा", "हेलो मिकाशा", "ओके मिकाशा", "मिकाशा", "मिका शा",
            "હે મિકાશા", "હેલો મિકાશા", "ઓકે મિકાશા", "મિકાશા", "મિકાસા",
            "mikasha", "mikasa"
        ).map { clean(it) }.sortedByDescending { it.length }
        val found = wakeWords.firstOrNull { phrase.contains(it) } ?: return null
        val index = phrase.indexOf(found)
        return phrase.substring(index + found.length).trim()
    }

    private fun executeCommand(normalized: String) {
        val command = clean(normalized)
        if (command.isBlank()) {
            waitingForCommand = true
            scheduleListen(250)
            return
        }
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        when {
            hasAny(command, "volume up", "sound up", "आवाज़ बढ़ाओ", "आवाज बढ़ाओ", "वॉल्यूम बढ़ाओ", "વોલ્યુમ વધારો", "અવાજ વધારો", "volume vadhaaro", "volume badhao") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                speak("जी, आवाज़ बढ़ा दी।"); return
            }
            hasAny(command, "volume down", "sound down", "आवाज़ कम करो", "आवाज कम करो", "वॉल्यूम कम करो", "વોલ્યુમ ઓછો કરો", "અવાજ ઓછો કરો", "volume ghatao", "volume kam karo") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                speak("जी, आवाज़ कम कर दी।"); return
            }
            hasAny(command, "mute", "आवाज़ बंद", "साइलेंट", "મ્યૂટ", "અવાજ બંધ") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                speak("जी, मीडिया आवाज़ म्यूट कर दी।"); return
            }
            hasAny(command, "unmute", "आवाज़ चालू", "म्यूट हटाओ", "અવાજ ચાલુ", "મ્યૂટ દૂર કરો") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                speak("जी, आवाज़ चालू कर दी।"); return
            }
            hasAny(command, "wifi settings", "wi fi settings", "वाईफाई सेटिंग", "वाई फाई सेटिंग", "વાઇફાઇ સેટિંગ") -> {
                openSystemPage(Intent(Settings.ACTION_WIFI_SETTINGS), "वाई-फाई सेटिंग"); return
            }
            hasAny(command, "bluetooth settings", "ब्लूटूथ सेटिंग", "ब्लूटूथ खोलो", "બ્લૂટૂથ સેટિંગ") -> {
                openSystemPage(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "ब्लूटूथ सेटिंग"); return
            }
            hasAny(command, "settings", "सेटिंग खोलो", "सेटिंग्स खोलो", "सेटिंग ओपन", "સેટિંગ્સ ખોલો") -> {
                openSystemPage(Intent(Settings.ACTION_SETTINGS), "सेटिंग"); return
            }
            hasAny(command, "camera", "कैमरा", "કેમેરા") -> {
                val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (camera.resolveActivity(packageManager) != null) {
                    try { startActivity(camera); speak("जी, कैमरा खोल रही हूँ।") }
                    catch (_: Exception) { speak("फोन ने कैमरा खोलने से रोका।") }
                } else speak("कैमरा ऐप नहीं मिला.")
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
            "youtube" to "com.google.android.youtube", "whatsapp" to "com.whatsapp",
            "instagram" to "com.instagram.android", "chrome" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps", "play store" to "com.android.vending"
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
            speak("जी, समझने की कोशिश कर रही हूँ।")
            MikashaAiClient.ask(normalized) { reply, error ->
                handler.post {
                    if (!active) return@post
                    speak(if (!reply.isNullOrBlank()) reply.take(900) else error ?: "अभी जवाब नहीं मिल पाया।")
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
        } catch (_: Exception) { speak("$label नहीं खुल सकी।") }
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
                speak("इस ऐप को खोलने का रास्ता नहीं मिला।"); return
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(launchIntent)
            speak("जी, खोल रही हूँ।")
        } catch (_: Exception) { speak("फोन ने बैकग्राउंड से ऐप खोलना रोका।") }
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
