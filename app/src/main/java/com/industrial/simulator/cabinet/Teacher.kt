package com.industrial.simulator.cabinet

import android.content.Context
import android.util.Log
import android.speech.tts.TextToSpeech
import java.util.Locale

interface VoiceEngine {
    fun say(text: String): Boolean
    fun shutdown()
    fun info(): String = ""
}

/** Fallback: the phone's own Persian voice, when installed. */
class SystemVoice(context: Context) : VoiceEngine, TextToSpeech.OnInitListener {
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
    }

    override fun say(text: String): Boolean {
        if (!ready || !persian) return false
        tts.stop()
        text.split(Regex("(?<=[.!؟?؛\n])")).map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { n, part ->
            tts.speak(part, if (n == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "t$n")
            tts.playSilence(320, TextToSpeech.QUEUE_ADD, null)
        }
        return true
    }

    override fun shutdown() { tts.stop(); tts.shutdown() }
}

/**
 * The teacher's voice. It first uses the Persian voice bundled inside the app (SherpaVoice, added at build time);
 * only when that is missing does it fall back to the phone's own text-to-speech.
 */
class Teacher(private val context: Context) {
    @Volatile private var own: VoiceEngine? = null
    @Volatile var loading = true
        private set
    @Volatile var error = ""
        private set
    @Volatile private var pending: String? = null
    private val system by lazy { SystemVoice(context) }

    init {
        // the model takes a few seconds to load, so it starts at once on its own thread
        Thread {
            try {
                own = Class.forName("com.industrial.simulator.cabinet.SherpaVoice").getConstructor(Context::class.java)
                    .newInstance(context.applicationContext) as VoiceEngine
            } catch (t: Throwable) {
                val cause = t.cause ?: t
                error = "${cause.javaClass.simpleName}: ${cause.message}".take(200)
                Log.e("Teacher", "bundled voice failed", t)
            }
            loading = false
            pending?.let { pending = null; own?.say(it) }
        }.start()
    }

    val failed get() = !loading && own == null
    val bundled get() = own != null
    fun available() = own != null || loading || system.persian

    fun say(text: String): Boolean {
        val clean = text.replace(Regex("[^\\p{L}\\p{N}\\s.،؟!?؛:\\-]"), " ").replace(":", "،")
        own?.let { return it.say(clean) }
        // still loading: keep the latest sentence and say it as soon as the voice is ready
        if (loading) { pending = clean; return true }
        return system.say(clean)
    }

    fun info() = own?.info() ?: if (loading) "صدا در حال بارگذاری است" else "بارگذاری نشد: $error"

    fun shutdown() { own?.shutdown(); if (own == null) system.shutdown() }
}

/** Keeps the teacher from repeating himself and gives his sentences a human rhythm. */
object Persona {
    private var last = ""
    fun pick(vararg variants: String): String {
        val choice = variants.filter { it != last }.ifEmpty { variants.toList() }.random()
        last = choice
        return choice
    }
}
