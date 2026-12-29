package com.mikasha.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private var language = "hi-IN"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(3, 12, 28)
        window.navigationBarColor = Color.rgb(3, 12, 28)
        val prefs = getSharedPreferences("mikasha", MODE_PRIVATE)
        language = prefs.getString("language", "hi-IN") ?: "hi-IN"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(26, 28, 26, 28)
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
            textSize = 96f
            setTextColor(Color.rgb(0, 190, 255))
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 22)
        }
        status = TextView(this).apply {
            text = "अपनी भाषा चुनें, फिर सुनना शुरू करें।"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 18)
        }
        val languages = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun languageButton(label: String, code: String) {
            languages.addView(Button(this).apply {
                text = label
                setOnClickListener {
                    language = code
                    prefs.edit().putString("language", code).apply()
                    status.text = "$label चुनी गई।"
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        languageButton("हिंदी", "hi-IN")
        languageButton("ગુજરાતી", "gu-IN")
        languageButton("English", "en-IN")

        val start = Button(this).apply {
            text = "🎙  मिकाशा कहकर बुलाने के लिए सुनना शुरू करें"
            textSize = 16f
            setOnClickListener { startWakeService() }
        }
        val stop = Button(this).apply {
            text = "सुनना बंद करें"
            setOnClickListener {
                startService(Intent(this@MainActivity, WakeWordService::class.java).setAction(WakeWordService.ACTION_STOP))
                status.text = "MIKASHA ने सुनना बंद कर दिया।"
            }
        }
        val tap = Button(this).apply {
            text = "एक बार बोलकर ऐप खोलें"
            setOnClickListener {
                val i = Intent(this@MainActivity, WakeWordService::class.java).setAction(WakeWordService.ACTION_START).putExtra(WakeWordService.EXTRA_LANGUAGE, language)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
                status.text = "सुनना चालू है। “मिकाशा” कहकर ऐप का नाम बोलें।"
            }
        }
        val settings = Button(this).apply {
            text = "माइक अनुमति / ऐप सेटिंग"
            setOnClickListener { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) }
        }
        val help = TextView(this).apply {
            text = "उदाहरण: “मिकाशा, YouTube खोलो”\n“મિકાશા, વોટ્સએપ ખોલો”\n“मिका सा, Instagram चालू करो”\n\nध्यान दें: सुनने के दौरान ऊपर माइक्रोफोन का नोटिफिकेशन दिखेगा।"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(8, 18, 8, 0)
        }
        root.addView(title)
        root.addView(orb)
        root.addView(status)
        root.addView(languages)
        root.addView(start)
        root.addView(stop)
        root.addView(tap)
        root.addView(settings)
        root.addView(help)
        setContentView(root)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 44)
        }
    }

    private fun startWakeService() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 44)
            return
        }
        val i = Intent(this, WakeWordService::class.java)
            .setAction(WakeWordService.ACTION_START)
            .putExtra(WakeWordService.EXTRA_LANGUAGE, language)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            status.text = "MIKASHA सुन रही है। अब “मिकाशा” कहकर ऐप का नाम बोलें।"
        } catch (_: Exception) {
            status.text = "सुनना शुरू नहीं हुआ। ऐप खोलकर फिर कोशिश करें।"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            status.text = "माइक की अनुमति मिल गई। सुनना शुरू कर सकते हैं।"
        }
    }
}
