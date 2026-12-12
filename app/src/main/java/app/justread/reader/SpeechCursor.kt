package app.justread.reader

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Per-chapter listening position. Only a seek or a matching TTS callback can advance it. */
internal class SpeechCursor(paragraphs: List<String>, anchor: Anchor = Anchor()) {
    data class Utterance(val text: String, val start: Int, val id: String = UUID.randomUUID().toString())

    val text = paragraphs.joinToString("\n")
    private val offset = MutableStateFlow(anchor.clamped(paragraphs).let {
        chapterOffset(paragraphs, it.paragraph, it.offset) + it.paragraph
    })
    val positions = offset.asStateFlow()
    val position get() = offset.value
    private var active: Utterance? = null
    val activeId get() = active?.id

    private fun safe(at: Int): Int {
        val i = at.coerceIn(0, text.length)
        return if (i in 1 until text.length && text[i].isLowSurrogate() && text[i - 1].isHighSurrogate()) i - 1 else i
    }

    fun pause() { active = null }

    fun seek(at: Int) {
        pause()
        offset.value = safe(at)
    }

    fun start(): Utterance? {
        if (position >= text.length) return null
        val start = position
        // Engines without range callbacks can replay at most one short sentence on resume.
        val limit = safe(minOf(text.length, start + 96))
        val end = if (limit == text.length) limit else {
            val split = text.substring(start, limit).indexOfLast { it in "。！？.!?；\n" }
            if (split < 0) limit else start + split + 1
        }
        return Utterance(text.substring(start, end), start).also { active = it }
    }

    fun range(id: String?, relative: Int) {
        val part = active ?: return
        if (id == part.id && relative in part.text.indices) {
            offset.value = maxOf(position, safe(part.start + relative))
        }
    }

    fun complete(id: String?): Boolean {
        val part = active ?: return false
        if (id != part.id) return false
        seek(part.start + part.text.length)
        return true
    }

    fun skip(seconds: Int, rate: Float): Int = safe(position + (seconds * 4 * rate).roundToInt())
    fun seconds(at: Int, rate: Float): Int = ceil(at / (4.0 * rate)).toInt()
}
