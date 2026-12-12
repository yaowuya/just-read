package app.justread.data

import app.justread.domain.Book
import kotlin.math.abs

internal data class ChapterChoice(val index: Int, val confident: Boolean)
typealias ConfirmChapter = suspend (current: String, candidate: String, source: String) -> Boolean

private val ordinal = Regex("^第([零〇一二三四五六七八九十百千万两0-9]+)[回章节卷部集篇]")
internal fun String.matchKey() = filter(Char::isLetterOrDigit).lowercase()

private fun chapterNumber(raw: String): Int? {
    raw.toIntOrNull()?.let { return it }
    if (raw.isEmpty() || raw.length > 16) return null
    var total = 0L
    var value = 0
    for (c in raw) {
        val unit = when (c) {
            '十' -> 10
            '百' -> 100
            '千' -> 1000
            '万' -> 10000
            else -> {
                val digit = when (c) { '〇' -> 0; '两' -> 2; else -> "零一二三四五六七八九".indexOf(c) }
                if (digit < 0) return null
                value = value * 10 + digit
                continue
            }
        }
        total = if (unit == 10000) (total + value).coerceAtLeast(1) * unit else total + value.coerceAtLeast(1) * unit
        if (total > Int.MAX_VALUE) return null
        value = 0
    }
    return (total + value).toInt()
}

/** Once per replacement, not once per bookmark. Repeated titles are never a unique match. */
internal class EditionIndex(private val current: Book, private val candidate: Book) {
    private val chapters = candidate.chapters
    private val titles = chapters.map { it.title.matchKey() }
    private val exact = titles.indices.groupBy { titles[it] }
    private val sameBook = current.title.matchKey() == candidate.title.matchKey() && current.author.matchKey() == candidate.author.matchKey()
    private val cache = mutableMapOf<Int, ChapterChoice>()

    fun match(at: Int): ChapterChoice = cache.getOrPut(at) {
        check(chapters.isNotEmpty()) { "这个来源没有目录。" }
        val title = current.chapters.getOrNull(at)?.title.orEmpty().matchKey()
        val unique = if (title.isBlank()) null else exact[title]?.singleOrNull()
        val old = at.coerceIn(0, chapters.lastIndex)
        val proposed = unique ?: nearby(title, at.coerceAtLeast(0)) ?: old
        val index = if (!chapters[proposed].volume) proposed else {
            (proposed + 1..chapters.lastIndex).firstOrNull { !chapters[it].volume }
                ?: (proposed downTo 0).firstOrNull { !chapters[it].volume || !chapters[it].url.isNullOrBlank() }
                ?: error("这个来源没有可读章节。")
        }
        ChapterChoice(index, sameBook && unique == index)
    }

    private fun nearby(title: String, at: Int): Int? {
        val number = ordinal.find(title)?.groupValues?.get(1)?.let(::chapterNumber)
        val suffix = title.replaceFirst(ordinal, "")
        val scaled = (at.toLong() * chapters.size / current.chapters.size.coerceAtLeast(1)).toInt()
        val window = maxOf(0, minOf(at, scaled) - 12)..minOf(chapters.lastIndex, maxOf(at, scaled) + 12)
        if (number != null) window.singleOrNull {
            ordinal.find(titles[it])?.groupValues?.get(1)?.let(::chapterNumber) == number
        }?.let { return it }
        return if (suffix.isBlank()) null else window.singleOrNull { titles[it].replaceFirst(ordinal, "") == suffix }
    }
}

internal fun matchEdition(current: Book, candidate: Book) = EditionIndex(current, candidate).match(current.chapterIndex)

/** Confirm before downloading or replacing anything, never while holding the library write lock. */
internal suspend fun chooseChapter(current: Book, candidate: Book, confirm: ConfirmChapter): Int? {
    val choice = matchEdition(current, candidate)
    val title = current.chapters.getOrNull(current.chapterIndex)?.title.orEmpty()
    val target = candidate.chapters[choice.index].title
    if (!choice.confident && !confirm(title, target, "${candidate.sourceLabel} · ${candidate.title} · ${candidate.author}")) return null
    return choice.index
}

internal fun findPassage(body: List<String>, old: String, paragraph: Int, offset: Int): Pair<Int, Int> {
    if (body.isEmpty()) return 0 to 0
    val key = old.matchKey()
    val match = body.indices.asSequence().filter { body[it] == old || (key.isNotEmpty() && body[it].matchKey() == key) }
        .minByOrNull { abs(it - paragraph) } ?: return paragraph.coerceIn(body.indices) to 0
    val text = body[match]
    var character = offset.coerceIn(0, text.length)
    if (character in 1 until text.length && text[character].isLowSurrogate() && text[character - 1].isHighSurrogate()) character--
    return match to character
}
