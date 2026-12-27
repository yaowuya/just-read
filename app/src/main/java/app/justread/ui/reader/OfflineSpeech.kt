package app.justread.ui.reader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.justread.reader.SpeechCursor
import kotlinx.coroutines.CancellationException
import java.util.Locale

internal enum class SpeechState(val label: String) {
    Preparing("正在查找离线中文语音…"),
    Unavailable("暂时无法朗读。请在系统的文字转语音设置中启用引擎并安装离线中文语音。"),
    Ready("系统朗读 · 点播放开始"), Queued("等待语音引擎响应…"), Playing("正在朗读本章"),
    Paused("已暂停"), Done("本章已读完"), Failed("朗读未完成，请检查设备语音或切换声音后重试。"),
}

/** Main-thread owner of one dialog's TTS service. A queued utterance is not evidence of playback. */
internal class OfflineSpeech(initial: SpeechCursor) {
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var closed = false
    var cursor by mutableStateOf(initial)
        private set
    var state by mutableStateOf(SpeechState.Preparing)
        private set
    var voices by mutableStateOf(emptyList<Voice>())
        private set
    var voice by mutableStateOf<Voice?>(null)
        private set
    var rate by mutableFloatStateOf(1f)
        private set
    var minutes by mutableIntStateOf(0)
        private set
    val active get() = state == SpeechState.Playing || state == SpeechState.Queued

    /** 仅由本章最后一段有效语音的完成事件触发一次。拖到末尾或重新进入前台不会触发。 */
    var onChapterFinished: (() -> Unit)? = null
    private var generation = 0
    private val sleep = Runnable { minutes = 0; pause() }
    private val timeout = Runnable {
        if (state == SpeechState.Preparing) state = SpeechState.Unavailable
        else if (active) fail()
    }

    fun connect(context: Context) {
        main.postDelayed(timeout, 8_000)
        try {
            engine = TextToSpeech(context.applicationContext) { result ->
                // Some engines signal failure synchronously, before the constructor returns.
                main.post {
                    if (closed || state != SpeechState.Preparing) return@post
                    main.removeCallbacks(timeout)
                    val service = engine
                    val installed = if (result != TextToSpeech.SUCCESS || service == null) emptyList() else try {
                        check(service.setOnUtteranceProgressListener(listener) == TextToSpeech.SUCCESS)
                        service.voices.orEmpty().filter {
                            it.locale.language == Locale.CHINESE.language && !it.isNetworkConnectionRequired &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                        }.sortedWith(compareBy({ it.locale != Locale.SIMPLIFIED_CHINESE }, { it.name }))
                    } catch (_: RuntimeException) { emptyList() }
                    voices = installed
                    voice = installed.firstOrNull()
                    state = if (voice == null) SpeechState.Unavailable else SpeechState.Ready
                }
            }
        } catch (_: RuntimeException) { state = SpeechState.Unavailable }
    }

    private val listener = object : UtteranceProgressListener() {
        private fun event(id: String?, block: () -> Unit) {
            main.post { if (!closed && id != null && id == cursor.activeId) block() }
        }
        override fun onStart(utteranceId: String?) = event(utteranceId) {
            state = SpeechState.Playing
            main.removeCallbacks(timeout)
            main.postDelayed(timeout, 120_000)
        }
        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) = event(utteranceId) {
            cursor.range(utteranceId, start)
        }
        override fun onDone(utteranceId: String?) = event(utteranceId) {
            if (!cursor.complete(utteranceId)) return@event
            next()
            if (state == SpeechState.Done) onChapterFinished?.invoke()
        }
        override fun onStop(utteranceId: String?, interrupted: Boolean) = event(utteranceId) { pause() }
        @Deprecated("Required by Android's TTS listener")
        override fun onError(utteranceId: String?) = event(utteranceId) { fail() }
        override fun onError(utteranceId: String?, errorCode: Int) = event(utteranceId) { fail() }
    }

    fun play() {
        val service = engine ?: return
        val selected = voice ?: return
        if (closed || active || cursor.text.isBlank()) return
        try {
            if (service.setVoice(selected) != TextToSpeech.SUCCESS || service.setSpeechRate(rate) != TextToSpeech.SUCCESS) {
                fail()
                return
            }
            if (cursor.position == cursor.text.length) cursor.seek(0)
            next()
        } catch (_: RuntimeException) { fail() }
    }

    private fun next() {
        main.removeCallbacks(timeout)
        while (true) {
            val part = cursor.startParagraph() ?: break
            if (part.text.isBlank()) {
                cursor.complete(part.id)
                continue
            }
            state = SpeechState.Queued
            main.postDelayed(timeout, 10_000)
            try {
                if (engine?.speak(part.text, TextToSpeech.QUEUE_FLUSH, null, part.id) != TextToSpeech.SUCCESS) fail()
            } catch (_: RuntimeException) { fail() }
            return
        }
        state = SpeechState.Done
    }

    private fun fail() { pause(); state = SpeechState.Failed }

    /** 同时撤销正在加载的切章，即使此刻引擎已读完上一章。 */
    fun pause() {
        generation++
        if (!active) return
        main.removeCallbacks(timeout)
        cursor.pause()
        state = SpeechState.Paused
        runCatching { engine?.stop() }
    }

    fun seek(at: Int, rate: Float = this.rate, voice: Voice? = this.voice) {
        val resume = active
        pause()
        cursor.seek(at)
        this.rate = rate
        this.voice = voice
        state = SpeechState.Paused
        if (resume && cursor.position < cursor.text.length) play()
    }

    fun timer(duration: Int) {
        main.removeCallbacks(sleep)
        minutes = duration
        if (duration > 0) main.postDelayed(sleep, duration * 60_000L)
    }

    /**
     * 只有加载期间未暂停的请求可以交接游标。定时、退到后台或关闭时取消整个交接，
     * 使调用方也不会把失效的目标记为已选章节或重新开始朗读。
     */
    suspend fun changeChapter(load: suspend () -> SpeechCursor) {
        if (closed) throw CancellationException()
        val resume = active
        pause()
        val token = generation
        val chapter = load()
        if (token != generation) throw CancellationException()
        cursor = chapter
        if (voice != null) state = SpeechState.Ready
        if (resume) play()
    }

    /** 弹窗退出后丢弃回调和计时任务，重复关闭不会再次操作系统引擎。 */
    fun close() {
        if (closed) return
        closed = true
        onChapterFinished = null
        pause()
        main.removeCallbacksAndMessages(null)
        runCatching { engine?.shutdown() }
        engine = null
    }
}
