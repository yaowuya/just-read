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
    // 按传入的显示段落建索引。段间多一个换行，清理规则也可能在段内产生换行。
    private val starts = IntArray(paragraphs.size).apply {
        for (i in 1..lastIndex) this[i] = this[i - 1] + paragraphs[i - 1].length + 1
    }
    private val readable = BooleanArray(paragraphs.size) { paragraphs[it].isNotBlank() }
    private val offset = MutableStateFlow(anchor.clamped(paragraphs).let {
        (starts.getOrNull(it.paragraph) ?: 0) + it.offset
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

    /** 保留整章按短句切片的入口，允许多个短段合成一句。 */
    fun start(): Utterance? = utterance(text.length)

    /** 引擎即使不提供字词级回调，每次读完短段也能更新段落按钮。 */
    fun startParagraph(): Utterance? = utterance(starts.getOrNull(currentParagraph() + 1) ?: text.length)

    private fun utterance(boundary: Int): Utterance? {
        if (position >= text.length) return null
        val start = position
        // Engines without range callbacks can replay at most one short sentence on resume.
        val limit = safe(minOf(boundary, start + 96))
        val end = if (limit == boundary) limit else {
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

    private fun currentParagraph(): Int {
        if (position == text.length) return starts.size
        val hit = starts.binarySearch(position)
        return if (hit >= 0) hit else hit.inv() - 1
    }

    /** 返回相邻非空段在朗读文本中的起点。到达章末后可退到最后一段，首尾均不跨章。 */
    fun adjacentParagraph(forward: Boolean): Int? {
        val current = currentParagraph()
        val candidates = if (forward) current + 1 until starts.size else current - 1 downTo 0
        val target = candidates.firstOrNull { readable[it] } ?: return null
        return starts[target]
    }

    fun skip(seconds: Int, rate: Float): Int = safe(position + (seconds * 4 * rate).roundToInt())
    fun seconds(at: Int, rate: Float): Int = ceil(at / (4.0 * rate)).toInt()
}
