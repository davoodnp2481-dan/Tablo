package com.industrial.simulator.cabinet

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Persian voice of the teacher: speaks in short sentences with natural pauses between them. */
class Teacher(context: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    var persian = false
        private set

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (!ready) return
        val r = tts.setLanguage(Locale("fa", "IR"))
        persian = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        tts.setSpeechRate(0.9f)
        tts.setPitch(1.02f)
    }

    fun say(text: String): Boolean {
        if (!ready || !persian) return false
        tts.stop()
        text.split(Regex("(?<=[.!؟?؛\n])")).map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { n, part ->
            tts.speak(part, if (n == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "t$n")
            tts.playSilence(320, TextToSpeech.QUEUE_ADD, null)
        }
        return true
    }

    fun shutdown() { tts.stop(); tts.shutdown() }
}
