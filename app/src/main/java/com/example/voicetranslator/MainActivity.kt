package com.example.voicetranslator

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.Locale

class Lang(val name: String, val ml: String, val tag: String)

class MainActivity : Activity() {

    private val langs = listOf(
        Lang("Русский", TranslateLanguage.RUSSIAN, "ru-RU"),
        Lang("Английский", TranslateLanguage.ENGLISH, "en-US"),
        Lang("Китайский", TranslateLanguage.CHINESE, "zh-CN"),
        Lang("Немецкий", TranslateLanguage.GERMAN, "de-DE"),
        Lang("Испанский", TranslateLanguage.SPANISH, "es-ES"),
        Lang("Итальянский", TranslateLanguage.ITALIAN, "it-IT"),
        Lang("Французский", TranslateLanguage.FRENCH, "fr-FR")
    )

    private lateinit var srcSpin: Spinner
    private lateinit var dstSpin: Spinner
    private lateinit var inText: TextView
    private lateinit var outText: TextView
    private lateinit var status: TextView
    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var translator: Translator? = null
    private var partial = ""
    private var handled = false
    private var lastOut = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        tts = TextToSpeech(this) { ttsReady = it == TextToSpeech.SUCCESS }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(listener)
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
            setBackgroundColor(Color.parseColor("#F6F6F4"))
        }
        val adapter = { ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs.map { it.name }) }
        srcSpin = Spinner(this).apply { this.adapter = adapter(); setSelection(0) }
        dstSpin = Spinner(this).apply { this.adapter = adapter(); setSelection(1) }
        val swap = Button(this).apply {
            text = "⇄"
            setOnClickListener {
                val a = srcSpin.selectedItemPosition
                srcSpin.setSelection(dstSpin.selectedItemPosition); dstSpin.setSelection(a)
            }
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(srcSpin, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(swap, LinearLayout.LayoutParams(dp(56), -2))
        row.addView(dstSpin, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row)

        fun label(t: String) = TextView(this).apply {
            text = t; textSize = 12f; setTextColor(Color.GRAY); setPadding(0, dp(16), 0, dp(4))
        }
        inText = TextView(this).apply { textSize = 20f; text = "…"; setTextColor(Color.BLACK) }
        outText = TextView(this).apply { textSize = 24f; text = "…"; setTextColor(Color.BLACK) }
        root.addView(label("ВЫ СКАЗАЛИ"))
        root.addView(ScrollView(this).apply { addView(inText) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(label("ПЕРЕВОД"))
        root.addView(ScrollView(this).apply { addView(outText) }, LinearLayout.LayoutParams(-1, 0, 1f))

        val replay = Button(this).apply {
            text = "🔊 Повторить"
            setOnClickListener { speak(lastOut, langs[dstSpin.selectedItemPosition]) }
        }
        root.addView(replay, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })

        status = TextView(this).apply {
            text = "Удерживайте красную кнопку и говорите"
            gravity = Gravity.CENTER; setTextColor(Color.DKGRAY); setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        val mic = Button(this).apply {
            text = "🎤"; textSize = 36f; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#E5262B")) }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(80); startListening() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(80); recognizer?.stopListening()
                    }
                }
                true
            }
        }
        root.addView(mic, LinearLayout.LayoutParams(dp(120), dp(120)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        setContentView(root)
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "На телефоне нет службы распознавания речи (Google)"; return
        }
        tts.stop()
        partial = ""; handled = false
        inText.text = "…"; outText.text = "…"; status.text = "Слушаю…"
        val src = langs[srcSpin.selectedItemPosition]
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, src.tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 60000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 60000L)
        }
        recognizer?.startListening(i)
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(b: Bundle?) {
            val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
            partial = t; inText.text = t
        }
        override fun onResults(b: Bundle?) {
            val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: partial
            finish(t)
        }
        override fun onError(error: Int) {
            if (partial.isNotBlank()) finish(partial)
            else if (!handled) status.text = "Ничего не услышал. Попробуйте ещё раз"
        }
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(r: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}
    }

    private fun finish(text: String) {
        if (handled || text.isBlank()) return
        handled = true
        inText.text = text
        val s = langs[srcSpin.selectedItemPosition]
        val d = langs[dstSpin.selectedItemPosition]
        if (s.ml == d.ml) { showOut(text, d); return }
        status.text = "Перевожу… (при первом использовании языка загружается модель)"
        translator?.close()
        val t = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(s.ml).setTargetLanguage(d.ml).build()
        )
        translator = t
        t.downloadModelIfNeeded()
            .addOnSuccessListener {
                t.translate(text)
                    .addOnSuccessListener { showOut(it, d) }
                    .addOnFailureListener { status.text = "Ошибка перевода" }
            }
            .addOnFailureListener { status.text = "Не удалось загрузить языковую модель. Проверьте интернет" }
    }

    private fun showOut(text: String, d: Lang) {
        outText.text = text; lastOut = text
        speak(text, d)
    }

    private fun speak(text: String, d: Lang) {
        if (text.isBlank() || !ttsReady) return
        val r = tts.setLanguage(Locale.forLanguageTag(d.tag))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            status.text = "Нет голоса для языка «${d.name}». Установите его в настройках «Синтез речи»"; return
        }
        status.text = "Озвучиваю перевод…"
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u")
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        if (r.isEmpty() || r[0] != PackageManager.PERMISSION_GRANTED)
            status.text = "Без доступа к микрофону приложение не работает"
    }

    override fun onDestroy() {
        recognizer?.destroy(); translator?.close(); tts.shutdown()
        super.onDestroy()
    }
}
