package com.mikasha.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.view.Gravity
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private lateinit var tts: TextToSpeech
    private var recognizer: SpeechRecognizer? = null
    private val micRequest = 44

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
            setPadding(0, 32, 0, 32)
        }
        status = TextView(this).apply {
            text = "नमस्ते! मैं मिकाशा हूँ।"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 28)
        }
        val listen = Button(this).apply {
            text = "🎙 बोलने के लिए दबाएँ"
            textSize = 18f
            setOnClickListener { startListening() }
        }
        val hello = Button(this).apply {
            text = "MIKASHA से बात करें"
            setOnClickListener { speak("नमस्ते! मैं आपकी सहायता के लिए तैयार हूँ।") }
        }
        layout.addView(title)
        layout.addView(orb)
        layout.addView(status)
        layout.addView(listen)
        layout.addView(hello)
        setContentView(layout)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            chooseFemaleHindiVoice()
        }
    }

    private fun chooseFemaleHindiVoice() {
        val voices = tts.voices ?: return
        val candidate = voices.firstOrNull {
            it.locale.language == "hi" &&
            (it.name.contains("female", true) || it.name.contains("woman", true))
        } ?: voices.firstOrNull { it.locale.language == "hi" }
        candidate?.let { tts.voice = it }
    }

    private fun speak(message: String) {
        status.text = message
        tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "mikasha_reply")
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "इस फोन में speech recognition उपलब्ध नहीं है", Toast.LENGTH_LONG).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status.text = "सुन रही हूँ..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { status.text = "समझ रही हूँ..." }
            override fun onError(error: Int) { status.text = "आवाज़ समझ नहीं आई। फिर कोशिश करें।" }
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) handleCommand(spoken)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        recognizer?.startListening(intent)
    }

    private fun handleCommand(raw: String) {
        val text = raw.lowercase(Locale.ROOT)
        val reply = when {
            "समय" in text || "time" in text -> "अभी समय ${java.text.SimpleDateFormat("hh:mm a", Locale("hi", "IN")).format(java.util.Date())} है।"
            "यूट्यूब" in text || "youtube" in text -> {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com")))
                "यूट्यूब खोल रही हूँ।"
            }
            "सेटिंग" in text || "settings" in text -> {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                "सेटिंग खोल रही हूँ।"
            }
            "नमस्ते" in text || "हेलो" in text || "hello" in text -> "नमस्ते! बताइए, मैं क्या करूँ?"
            else -> "मैंने सुना: $raw। अभी इस शुरुआती संस्करण में यह कमांड उपलब्ध नहीं है।"
        }
        speak(reply)
    }

    override fun onDestroy() {
        recognizer?.destroy()
        if (::tts.isInitialized) { tts.stop(); tts.shutdown() }
        super.onDestroy()
    }
}
