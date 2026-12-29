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
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var active = false
    private var waitingForCommand = false
    private var language = "hi-IN"

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        createChannel()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts?.setLanguage(Locale.forLanguageTag(language))
            val voice = tts?.voices?.firstOrNull { it.locale.language == Locale.forLanguageTag(language).language && it.name.contains("female", true) }
            if (voice != null) tts?.voice = voice
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_START -> {
                language = intent.getStringExtra(EXTRA_LANGUAGE) ?: "hi-IN"
                startForeground(NOTIFICATION_ID, notification())
                active = true
                waitingForCommand = false
                speak(if (language == "gu-IN") "મિકાશા સાંભળી રહી છે. મિકાશા કહીને બોલાવો." else "मिकाशा सुन रही है। मिकाशा कहकर बुलाइए।")
                scheduleListen(900)
            }
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "MIKASHA Voice", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Voice wake-word listening is active"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MIKASHA सुन रही है")
            .setContentText("जगाने के लिए “मिकाशा” बोलें • बंद करने के लिए Stop")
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
        handler.postDelayed({ listenOnce() }, delay)
    }

    private fun listenOnce() {
        if (!active || !SpeechRecognizer.isRecognitionAvailable(this)) return
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) { scheduleListen(700) }
                override fun onResults(results: Bundle?) {
                    val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (phrase.isNotBlank()) processPhrase(phrase)
                    scheduleListen(650)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) { scheduleListen(1200) }
    }

    private fun clean(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun processPhrase(raw: String) {
        val phrase = clean(raw)
        val wakeWords = listOf("hey mikasha", "hello mikasha", "ok mikasha", "okay mikasha", "hey mikasa", "हे मिकाशा", "हेलो मिकाशा", "ओके मिकाशा", "હે મિકાશા", "હેલો મિકાશા", "ઓકે મિકાશા", "મિકાશા", "મિકાસા", "मिकाशा", "मिका शा", "मिका सा", "mikasha", "mikasa")
        val wakeAt = wakeWords.map { phrase.indexOf(clean(it)) }.filter { it >= 0 }.minOrNull()
        if (!waitingForCommand) {
            if (wakeAt == null) return
            val afterWake = phrase.substring((wakeAt + clean(wakeWords.first { phrase.indexOf(clean(it)) == wakeAt }).length).coerceAtMost(phrase.length)).trim()
            waitingForCommand = true
            if (afterWake.isBlank()) {
                speak(if (language == "gu-IN") "હા, બોલો." else "हाँ, बोलिए।")
                return
            }
            executeCommand(afterWake)
            return
        }
        waitingForCommand = false
        executeCommand(phrase)
    }

    private fun executeCommand(phrase: String) {
        val wordsToRemove = listOf(
            "please", "open", "launch", "start", "chalu karo", "chalu kar", "kholo", "khol do",
            "खोलो", "खोल", "चालू करो", "चालू कर", "ओपन करो", "शुरू करो", "શરૂ કરો", "ચાલુ કરો", "ખોલો", "ખોલ",
            "મને", "કરો", "कर दो", "करो", "जरा"
        )
        var target = phrase
        wordsToRemove.sortedByDescending { it.length }.forEach { target = target.replace(clean(it), " ") }
        target = target.replace(Regex("\\s+"), " ").trim()
        if (target.isBlank()) {
            speak(if (language == "gu-IN") "કઈ એપ ખોલવી છે?" else "कौन सा ऐप खोलना है?")
            return
        }

        val aliases = mapOf(
            "youtube" to listOf("youtube", "you tube", "યુટ્યુબ", "યુ ટ્યુબ", "यूट्यूब", "यु ट्यूब"),
            "whatsapp" to listOf("whatsapp", "વોટ્સએપ", "व्हाट्सएप", "व्हाट्स ऐप"),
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
        val alias = aliases.values.flatten().firstOrNull { target.contains(clean(it)) }
        val launchers = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL
        )
        val selected = if (alias != null) {
            val key = aliases.entries.first { it.value.contains(alias) }.key
            val packageHints = mapOf(
                "youtube" to listOf("com.google.android.youtube"),
                "whatsapp" to listOf("com.whatsapp"),
                "instagram" to listOf("com.instagram.android"),
                "chrome" to listOf("com.android.chrome"),
                "camera" to listOf("camera"),
                "phone" to listOf("dialer", "phone"),
                "maps" to listOf("com.google.android.apps.maps"),
                "settings" to listOf("settings"),
                "gallery" to listOf("gallery", "photos"),
                "play store" to listOf("com.android.vending"),
                "messages" to listOf("messaging", "messages")
            )[key].orEmpty()
            launchers.firstOrNull { info -> packageHints.any { hint -> info.activityInfo.packageName.contains(hint, true) || info.loadLabel(packageManager).toString().contains(hint, true) } }
        } else {
            launchers.firstOrNull { it.loadLabel(packageManager).toString().let { label -> clean(label).contains(target) || target.contains(clean(label)) } }
        }

        if (selected != null) {
            try {
                val launch = packageManager.getLaunchIntentForPackage(selected.activityInfo.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    speak(if (language == "gu-IN") "એપ ખોલું છું." else "ऐप खोल रही हूँ।")
                } else speak("यह ऐप सीधे नहीं खुल पा रहा।")
            } catch (_: Exception) { speak("ऐप खोलने की अनुमति नहीं मिली।") }
        } else {
            speak(if (language == "gu-IN") "આ એપ મળી નથી. એપનું નામ ફરી કહો." else "यह ऐप नहीं मिली। ऐप का नाम दोबारा बोलिए।")
        }
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
