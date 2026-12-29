package com.mikasha.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var tts: TextToSpeech
    private var recognizer: SpeechRecognizer? = null
    private val micRequest = 44
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(3, 12, 28)
        window.navigationBarColor = Color.rgb(3, 12, 28)
        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
            setBackgroundColor(Color.rgb(3, 12, 28))
        }
        val title = TextView(this).apply {
            text = "MIKASHA"
            textSize = 34f
            setTextColor(Color.rgb(0, 220, 255))
            gravity = Gravity.CENTER
        }
        val orb = TextView(this).apply {
            text = "◉"
            textSize = 100f
            setTextColor(Color.rgb(0, 190, 255))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
        }
        status = TextView(this).apply {
            text = "नमस्ते! मैं मिकाशा हूँ।\nमाइक दबाकर हिंदी में बोलिए।"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 12)
        }
        heard = TextView(this).apply {
            text = ""
            textSize = 14f
            setTextColor(Color.rgb(130, 205, 225))
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 18)
        }
        val listen = Button(this).apply {
            text = "🎙 बोलने के लिए दबाएँ"
            textSize = 18f
            setOnClickListener { startListening() }
        }
        val help = TextView(this).apply {
            text = "आप कह सकते हैं: समय बताओ • YouTube खोलो • सेटिंग खोलो\nकिसी को कॉल करो • अलार्म लगाओ • मौसम खोजो"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(8, 24, 8, 0)
        }
        layout.addView(title)
        layout.addView(orb)
        layout.addView(status)
        layout.addView(heard)
        layout.addView(listen)
        layout.addView(help)
        setContentView(layout)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            ttsReady = true
            val hindi = tts.setLanguage(Locale("hi", "IN"))
            chooseHindiVoice()
            if (hindi == TextToSpeech.LANG_MISSING_DATA || hindi == TextToSpeech.LANG_NOT_SUPPORTED) {
                status.text = "हिंदी आवाज़ उपलब्ध नहीं है। फोन की Text-to-Speech सेटिंग में हिंदी आवाज़ इंस्टॉल करें।"
            }
        }
    }

    private fun chooseHindiVoice() {
        val voices = tts.voices ?: return
        val candidate = voices.firstOrNull {
            it.locale.language == "hi" &&
                (it.name.contains("female", true) || it.name.contains("woman", true))
        } ?: voices.firstOrNull { it.locale.language == "hi" }
        candidate?.let { tts.voice = it }
    }

    private fun speak(message: String) {
        status.text = message
        if (ttsReady) tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "mikasha_reply")
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("इस फोन में आवाज़ पहचानने की सुविधा उपलब्ध नहीं है। Google ऐप में Speech Services जाँचें।")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "सुन रही हूँ… बोलिए।" }
                override fun onBeginningOfSpeech() { status.text = "आपकी बात सुन रही हूँ…" }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "आपकी बात समझ रही हूँ…" }
                override fun onError(error: Int) {
                    val message = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "माइक की अनुमति नहीं मिली। ऐप सेटिंग में Microphone अनुमति दें।"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "आवाज़ पहचानने के लिए इंटरनेट उपलब्ध नहीं है। बाद में फिर कोशिश करें।"
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "आवाज़ साफ़ नहीं सुनाई दी। थोड़ा पास से और साफ़ बोलें।"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "माइक व्यस्त है। दोबारा दबाएँ।"
                        else -> "आवाज़ पहचानने में समस्या हुई। फिर कोशिश करें।"
                    }
                    status.text = message
                }
                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) {
                        heard.text = "आपने कहा: $spoken"
                        handleCommand(spoken)
                    } else speak("मुझे आपकी बात सुनाई नहीं दी।")
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            speak("माइक शुरू नहीं हो पाया। फोन की Microphone अनुमति जाँचें।")
        }
    }

    private fun launch(intent: Intent, success: String) {
        try {
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
                speak(success)
            } else speak("यह सुविधा इस फोन में उपलब्ध नहीं है।")
        } catch (_: Exception) {
            speak("यह काम अभी नहीं हो पाया।")
        }
    }

    private fun handleCommand(raw: String) {
        val text = raw.lowercase(Locale("hi", "IN")).trim()
        when {
            listOf("समय", "टाइम", "time").any { it in text } -> {
                val now = SimpleDateFormat("hh:mm a", Locale("hi", "IN")).format(Date())
                speak("अभी समय $now है।")
            }
            listOf("तारीख", "आज कौन सा दिन", "date").any { it in text } -> {
                val today = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("hi", "IN")).format(Date())
                speak("आज $today है।")
            }
            listOf("यूट्यूब", "youtube").any { it in text } ->
                launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")), "YouTube खोल रही हूँ।")
            listOf("सेटिंग", "settings").any { it in text } ->
                launch(Intent(Settings.ACTION_SETTINGS), "फोन की सेटिंग खोल रही हूँ।")
            listOf("वाईफाई", "वाई-फाई", "wifi").any { it in text } ->
                launch(Intent(Settings.ACTION_WIFI_SETTINGS), "वाई-फाई सेटिंग खोल रही हूँ।")
            listOf("ब्लूटूथ", "bluetooth").any { it in text } ->
                launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "ब्लूटूथ सेटिंग खोल रही हूँ।")
            listOf("कैमरा", "camera", "फोटो खींच").any { it in text } ->
                launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE), "कैमरा खोल रही हूँ।")
            listOf("अलार्म", "alarm", "जगाने").any { it in text } ->
                launch(Intent(AlarmClock.ACTION_SET_ALARM), "अलार्म सेट करने के लिए खोल रही हूँ।")
            listOf("बैटरी", "battery").any { it in text } -> {
                val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
                speak(if (percent >= 0) "फोन की बैटरी $percent प्रतिशत है।" else "बैटरी की जानकारी नहीं मिल पाई।")
            }
            listOf("कॉल", "फोन लगाओ", "फोन करो", "डायल").any { it in text } -> {
                val number = Regex("[0-9]{5,}").find(raw)?.value
                if (number != null) launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")), "$number पर कॉल स्क्रीन खोल रही हूँ।")
                else speak("किस नंबर पर कॉल करना है? नंबर के साथ दोबारा बोलें।")
            }
            listOf("मैप", "मैप्स", "रास्ता", "लोकेशन").any { it in text } -> {
                val destination = raw.substringAfter("जाओ", "").ifBlank { raw.substringAfter("जाना", "") }.trim()
                val uri = if (destination.isNotBlank()) Uri.parse("google.navigation:q=" + Uri.encode(destination))
                          else Uri.parse("geo:0,0?q=")
                launch(Intent(Intent.ACTION_VIEW, uri), "मैप खोल रही हूँ।")
            }
            listOf("खोजो", "सर्च", "ढूंढो", "बताओ", "क्या है").any { it in text } ->
                launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(raw))), "इंटरनेट पर खोज रही हूँ।")
            listOf("नमस्ते", "हेलो", "hello", "हाय").any { it in text } ->
                speak("नमस्ते! मैं मिकाशा हूँ। बताइए, आपकी क्या मदद करूँ?")
            listOf("तुम कौन", "तुम्हारा नाम", "तुम कौन हो").any { it in text } ->
                speak("मेरा नाम मिकाशा है। मैं आपकी हिंदी वॉइस असिस्टेंट हूँ।")
            listOf("बंद हो", "बाय", "अलविदा").any { it in text } ->
                speak("ठीक है। जब ज़रूरत हो, मुझे फिर बुलाइए।")
            else -> launch(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(raw))),
                "इसका जवाब इंटरनेट पर खोज रही हूँ।"
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == micRequest) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                speak("माइक की अनुमति मिल गई। अब माइक दबाकर बोलिए।")
            } else speak("माइक की अनुमति के बिना मैं आपकी आवाज़ नहीं सुन सकती।")
        }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        if (::tts.isInitialized) { tts.stop(); tts.shutdown() }
        super.onDestroy()
    }
}
