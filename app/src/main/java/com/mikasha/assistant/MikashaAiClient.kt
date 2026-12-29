package com.mikasha.assistant

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

object MikashaAiClient {
    private const val ENDPOINT = "https://mikasha-ai.nehachekhaliya8.workers.dev/"
    private val executor = Executors.newSingleThreadExecutor()

    fun ask(prompt: String, callback: (String?, String?) -> Unit) {
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                val payload = JSONObject().put("prompt", prompt).toString()
                connection.outputStream.use {
                    it.write(payload.toByteArray(StandardCharsets.UTF_8))
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val data = JSONObject(text)
                if (status in 200..299 && data.optBoolean("success")) {
                    callback(data.optString("reply").takeIf { it.isNotBlank() }, null)
                } else {
                    callback(null, data.optString("error").ifBlank { "AI सर्वर से जवाब नहीं मिला।" })
                }
            } catch (e: Exception) {
                callback(null, "इंटरनेट या AI सर्वर से कनेक्शन नहीं हो पाया।")
            } finally {
                connection?.disconnect()
            }
        }
    }
}
