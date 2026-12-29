package com.mikasha.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.animation.LinearInterpolator
import android.animation.ValueAnimator
import android.widget.LinearLayout
import android.widget.TextView
import android.view.Gravity

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var orb: VoiceOrbView
    private var language = "hi-IN"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(2, 8, 22)
        window.navigationBarColor = Color.rgb(2, 8, 22)
        language = getSharedPreferences("mikasha", MODE_PRIVATE).getString("language", "hi-IN") ?: "hi-IN"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 30, 24, 30)
            setBackgroundColor(Color.rgb(2, 8, 22))
        }
        val title = TextView(this).apply {
            text = "M I K A S H A"
            textSize = 28f
            letterSpacing = 0.12f
            setTextColor(Color.rgb(0, 220, 255))
            gravity = Gravity.CENTER
        }
        orb = VoiceOrbView(this)
        status = TextView(this).apply {
            text = "वॉइस असिस्टेंट सक्रिय हो रहा है…"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 24, 8, 8)
        }
        val hint = TextView(this).apply {
            text = "“MIKASHA” कहें  •  फिर अपना आदेश बोलें"
            textSize = 14f
            setTextColor(Color.rgb(120, 190, 215))
            gravity = Gravity.CENTER
            setPadding(8, 12, 8, 0)
        }
        root.addView(title)
        root.addView(orb, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(status)
        root.addView(hint)
        setContentView(root)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 44)
        } else {
            startWakeService()
        }
    }

    private fun startWakeService() {
        val i = Intent(this, WakeWordService::class.java)
            .setAction(WakeWordService.ACTION_START)
            .putExtra(WakeWordService.EXTRA_LANGUAGE, language)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            status.text = "MIKASHA हमेशा तैयार है"
            orb.setActive(true)
        } catch (_: Exception) {
            status.text = "माइक सेवा शुरू नहीं हो सकी। ऐप को दोबारा खोलें।"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startWakeService()
        } else {
            status.text = "MIKASHA चलाने के लिए माइक्रोफोन अनुमति ज़रूरी है।"
        }
    }

    override fun onDestroy() {
        if (::orb.isInitialized) orb.setActive(false)
        super.onDestroy()
    }
}

private class VoiceOrbView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var active = false
    private var animator: ValueAnimator? = null

    fun setActive(value: Boolean) {
        active = value
        if (value && animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2600
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else if (!value) {
            animator?.cancel()
            animator = null
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (width.coerceAtMost(height) * 0.30f).coerceAtLeast(72f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.argb(55, 0, 210, 255)
        canvas.drawCircle(cx, cy, radius * 1.48f, paint)
        paint.strokeWidth = 2f
        paint.color = Color.argb(110, 0, 190, 255)
        canvas.drawCircle(cx, cy, radius * (1.24f + if (active) 0.04f * kotlin.math.sin(phase * Math.PI * 2).toFloat() else 0f), paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(0, 115, 175)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = Color.rgb(2, 18, 42)
        canvas.drawCircle(cx, cy, radius * 0.91f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = Color.rgb(0, 220, 255)
        canvas.drawCircle(cx, cy, radius * (0.76f + if (active) 0.035f * kotlin.math.sin(phase * Math.PI * 4).toFloat() else 0f), paint)
        paint.strokeWidth = 2f
        paint.color = Color.argb(180, 80, 235, 255)
        for (i in 0 until 48) {
            val a = i * Math.PI / 24.0
            val r1 = radius * 1.04f
            val r2 = radius * (1.11f + if (active) 0.07f * kotlin.math.abs(kotlin.math.sin(a * 3 + phase * Math.PI * 2)).toFloat() else 0f)
            canvas.drawLine(
                cx + kotlin.math.cos(a).toFloat() * r1,
                cy + kotlin.math.sin(a).toFloat() * r1,
                cx + kotlin.math.cos(a).toFloat() * r2,
                cy + kotlin.math.sin(a).toFloat() * r2,
                paint
            )
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = radius * 0.30f
        canvas.drawText("M", cx, cy + radius * 0.11f, paint)
    }
}
