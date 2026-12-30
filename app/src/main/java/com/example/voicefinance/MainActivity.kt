package com.example.voicefinance

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var listLayout: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var totalText: TextView
    private var recognizer: SpeechRecognizer? = null

    // हर व्यक्ति के लिए बैलेंस। धनात्मक = उसे आपको देना है, ऋणात्मक = आपको उसे देना है
    private var balances = JSONObject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("finance", Context.MODE_PRIVATE)
        balances = JSONObject(prefs.getString("balances", "{}")!!)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        totalText = TextView(this).apply { textSize = 18f }
        statusText = TextView(this).apply {
            textSize = 15f
            text = "माइक दबाकर बोलें, जैसे: राहुल को सौ रुपये देने हैं"
        }
        val micButton = Button(this).apply { text = "🎤 बोलें" }
        val typeBox = EditText(this).apply { hint = "या यहाँ लिखें: राहुल को 100 देने हैं" }
        val addButton = Button(this).apply { text = "जोड़ें" }
        val scroll = ScrollView(this)
        listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listLayout)

        root.addView(totalText)
        root.addView(micButton)
        root.addView(statusText)
        root.addView(typeBox)
        root.addView(addButton)
        root.addView(scroll)
        setContentView(root)

        micButton.setOnClickListener { startListening() }
        addButton.setOnClickListener {
            handleCommand(typeBox.text.toString())
            typeBox.setText("")
        }
        refresh()
    }

    private fun startListening() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text != null) handleCommand(text)
            }
            override fun onError(error: Int) { statusText.text = "सुन नहीं पाया, फिर से बोलें" }
            override fun onReadyForSpeech(p: Bundle?) { statusText.text = "सुन रहा हूँ..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        recognizer?.startListening(intent)
    }

    // हिंदी शब्दों वाली रकम को संख्या में बदलता है
    private fun parseAmount(text: String): Double? {
        Regex("(\\d+(\\.\\d+)?)").find(text)?.let { return it.value.toDouble() }
        val words = mapOf(
            "एक" to 1, "दो" to 2, "तीन" to 3, "चार" to 4, "पाँच" to 5, "पांच" to 5,
            "दस" to 10, "बीस" to 20, "पच्चीस" to 25, "तीस" to 30, "पचास" to 50,
            "सौ" to 100, "हज़ार" to 1000, "हजार" to 1000
        )
        var total = 0
        var current = 0
        for (w in text.split(" ")) {
            val v = words[w] ?: continue
            if (v == 100 || v == 1000) {
                current = if (current == 0) v else current * v
                if (v == 1000) { total += current; current = 0 }
            } else current += v
        }
        total += current
        return if (total > 0) total.toDouble() else null
    }

    private fun handleCommand(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val amount = parseAmount(text)
        if (amount == null) { statusText.text = "रकम समझ नहीं आई: $text"; return }

        // नाम: पहला शब्द जो रकम या कीवर्ड नहीं है
        val skip = setOf("मुझे", "मैं", "को", "से", "रुपये", "रुपए", "रुपया", "₹")
        val name = text.split(" ").firstOrNull {
            it !in skip && !it.any { c -> c.isDigit() } && parseAmount(it) == null
        }
        if (name == null) { statusText.text = "नाम समझ नहीं आया: $text"; return }

        // दिशा तय करना
        val iOwe = text.contains("देने") || text.contains("देना है") || text.contains("उधार लिया")
        val theyOwe = text.contains("मांगे") || text.contains("माँगे") || text.contains("लेने") ||
                text.contains("लेना है") || text.contains("देगा") || text.contains("देंगे") ||
                text.contains("उधार दिया") || text.contains("माँगेगा") || text.contains("मांगेगा")
        val delta = when {
            theyOwe && !text.contains("मुझे देने") -> amount
            iOwe -> -amount
            else -> { statusText.text = "देना है या लेना है, समझ नहीं आया"; return }
        }

        val old = balances.optDouble(name, 0.0)
        balances.put(name, old + delta)
        prefs.edit().putString("balances", balances.toString()).apply()
        statusText.text = "दर्ज हुआ: $name, ${amount.toInt()} रुपये"
        refresh()
    }

    private fun refresh() {
        listLayout.removeAllViews()
        var youGet = 0.0
        var youGive = 0.0
        for (key in balances.keys()) {
            val b = balances.getDouble(key)
            if (b > 0) youGet += b else youGive += -b
            val row = TextView(this).apply {
                textSize = 17f
                setPadding(0, 16, 0, 16)
                gravity = Gravity.START
                text = when {
                    b > 0 -> "$key आपको ${b.toInt()} रुपये देगा"
                    b < 0 -> "आपको $key को ${(-b).toInt()} रुपये देने हैं"
                    else -> "$key का हिसाब बराबर"
                }
                setTextColor(if (b >= 0) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
                setOnLongClickListener {
                    balances.remove(key)
                    prefs.edit().putString("balances", balances.toString()).apply()
                    refresh()
                    true
                }
            }
            listLayout.addView(row)
        }
        totalText.text = "मिलना है: ${youGet.toInt()}   देना है: ${youGive.toInt()}"
    }
}
