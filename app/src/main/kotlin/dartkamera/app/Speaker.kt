package dartkamera.app

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dartkamera.AppLog
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Calls scores on the phone and renders the same calls as audio files for the monitor. */
class Speaker(private val ctx: Context) {
    @Volatile private var ready = false
    private val waits = ConcurrentHashMap<String, CountDownLatch>()
    private val texts = ConcurrentHashMap<Int, String>()
    @Volatile var lastId = 0; private set
    private val tts: TextToSpeech = TextToSpeech(ctx) { ready = it == TextToSpeech.SUCCESS; if (!ready) AppLog.log("Ton", "Keine Sprachausgabe: $it") }
    @Volatile private var filesReady = false
    /** Its own voice for the browser: on a shared one a call on the phone would cut the file short. */
    private val files: TextToSpeech = TextToSpeech(ctx) { filesReady = it == TextToSpeech.SUCCESS }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) { waits.remove(id)?.countDown() }
            override fun onStop(id: String?, interrupted: Boolean) { waits.remove(id)?.countDown() }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { waits.remove(id)?.countDown() }
        })
    }

    fun say(text: String, onPhone: Boolean, english: Boolean, rate: Float = 1f) {
        val lang = if (english) Locale.UK else Locale.GERMANY
        if (ready) { tts.language = lang; tts.setSpeechRate(rate) }
        if (filesReady) { files.language = lang; files.setSpeechRate(rate) }
        texts[lastId + 1] = text; lastId++; texts.remove(lastId - 20)
        if (ready && onPhone) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "phone")
    }

    /** Called from a server thread. */
    @Synchronized fun wav(id: Int): ByteArray? {
        val text = texts[id] ?: return null
        if (!filesReady) return null
        val f = File(ctx.cacheDir, "say.wav"); val key = "file$id"; val done = CountDownLatch(1); waits[key] = done
        if (files.synthesizeToFile(text, null, f, key) != TextToSpeech.SUCCESS || !done.await(6, TimeUnit.SECONDS)) return null
        return f.takeIf { it.length() > 44 }?.readBytes()
    }

    fun close() { tts.shutdown(); files.shutdown() }
}
