package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChangeSourceSettings
import app.justread.domain.ChapterMeta
import kotlin.math.abs

internal data class ChapterChoice(val index: Int, val confident: Boolean)
typealias ConfirmChapter = suspend (current: String, candidate: String, source: String) -> Boolean

/** 展示本地阅读锚点和经正常正文读取校验的目标片段，不持有整章正文。 */
internal data class ChapterComparison(
    val currentChapter: String,
    val targetChapter: String,
    val source: String,
    val currentExcerpt: String?,
    val targetExcerpt: String?,
    val position: ComparisonPosition,
)

/** 目标片段采用的位置；未匹配不等于重置整章进度。 */
internal enum class ComparisonPosition { Matched, Unmatched, Unavailable, Reset }

/** 只有明确接受已校验章节后才允许换源；拒绝不修改书库。 */
internal typealias ConfirmChapterComparison = suspend (ChapterComparison) -> Boolean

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

/** 只在整本换源且关闭进度迁移时从目录起点开始；候选面板与换源提交共用。 */
internal fun sourceChangeStart(book: Book, mode: String, options: ChangeSourceSettings): Book =
    if (resetsReadingProgress(mode, options)) book.copy(chapterIndex = 0, chapters = emptyList()) else book

/** 只换一章或存为副本仍定位原进度，整本换源才受迁移开关影响。 */
internal fun resetsReadingProgress(mode: String, options: ChangeSourceSettings): Boolean =
    mode == "book" && !options.migrateReadingProgress

/** 归档等仅比较章名的调用方在下载或写入前确认，不在书库写锁内等待。 */
internal suspend fun chooseChapter(current: Book, candidate: Book, confirm: ConfirmChapter): Int? {
    val choice = matchEdition(current, candidate)
    return choice.index.takeIf { choice.confident || confirmChapter(current, candidate, it, confirm) }
}

private suspend fun confirmChapter(current: Book, candidate: Book, index: Int, confirm: ConfirmChapter): Boolean =
    confirm(current.chapterLabel(current.chapterIndex), candidate.chapterLabel(index), candidate.editionLabel())

private fun Book.editionLabel() = "$sourceLabel · $title · $author"

private fun Book.chapterLabel(index: Int, titleLimit: Int? = null): String {
    if (chapters.isEmpty()) return ""
    val title = chapters.getOrNull(index)?.title.orEmpty()
    val label = if (titleLimit == null) title else title.comparisonExcerpt(limit = titleLimit) ?: "未命名章节"
    return "$label（第 ${index.coerceIn(chapters.indices) + 1}/${chapters.size} 章）"
}

/** 已读到、且在需要时已获明确接受的目标正文；可直接提交，无需再次下载。 */
internal data class PreparedSourceChapter(val index: Int, val body: List<String>)

/** 拒绝仅元数据或不可读的章节；有正文对照时先校验正文，否则沿用先确认章名的顺序。 */
internal suspend fun prepareSourceChapter(
    start: Book,
    candidate: Book,
    confirm: ConfirmChapter,
    compare: (suspend (index: Int, body: List<String>) -> Boolean)? = null,
    load: suspend (chapter: ChapterMeta, nextChapterUrl: String?) -> List<String>,
): PreparedSourceChapter? {
    check(!candidate.metadataOnly) { "目标版本只有书目信息，没有可换源的正文。" }
    val (index, confident) = matchEdition(start, candidate)
    val chapter = candidate.chapters[index]
    check(chapter.canLoadSourceChapter()) { "目标章节是卷标题、未解锁或没有正文地址。" }
    if (!confident && compare == null && !confirmChapter(start, candidate, index, confirm)) return null
    val body = load(chapter, candidate.chapters.getOrNull(index + 1)?.url)
    if (!confident && compare != null && !compare(index, body)) return null
    return PreparedSourceChapter(index, body)
}

/** 使用与提交相同的段落匹配；无原文或主动重置时显示开头，而非把回退标作匹配。 */
internal fun chapterComparison(
    current: Book, candidate: Book, index: Int, currentParagraph: String?, body: List<String>, reset: Boolean,
): ChapterComparison {
    val (position, matched) = locatePassage(body, currentParagraph.takeUnless { reset }, current.paragraphIndex, current.characterOffset)
    val status = when {
        reset -> ComparisonPosition.Reset
        currentParagraph == null -> ComparisonPosition.Unavailable
        matched -> ComparisonPosition.Matched
        else -> ComparisonPosition.Unmatched
    }
    return ChapterComparison(
        currentChapter = current.chapterLabel(current.chapterIndex, titleLimit = 48).ifEmpty { "未记录当前章节" },
        targetChapter = candidate.chapterLabel(index, titleLimit = 48),
        source = candidate.editionLabel().comparisonExcerpt().orEmpty(),
        currentExcerpt = currentParagraph?.comparisonExcerpt(current.characterOffset),
        targetExcerpt = body.getOrNull(position.first)?.comparisonExcerpt(position.second),
        position = status,
    )
}

/** 找不到对应原文时按段落序号回退，不继承段内偏移。 */
internal fun findPassage(body: List<String>, old: String, paragraph: Int, offset: Int): Pair<Int, Int> =
    locatePassage(body, old, paragraph, offset).position

private data class PassageLocation(val position: Pair<Int, Int>, val matched: Boolean)

private fun locatePassage(body: List<String>, old: String?, paragraph: Int, offset: Int): PassageLocation {
    if (body.isEmpty() || old == null) return PassageLocation(0 to 0, false)
    val key = old.matchKey()
    val match = body.indices.asSequence().filter { body[it] == old || (key.isNotEmpty() && body[it].matchKey() == key) }
        .minByOrNull { abs(it - paragraph) } ?: return PassageLocation(paragraph.coerceIn(body.indices) to 0, false)
    return PassageLocation(match to body[match].safeCharacterOffset(offset), true)
}

private fun String.safeCharacterOffset(offset: Int): Int {
    val at = offset.coerceIn(0, length)
    return if (at in 1 until length && this[at].isLowSurrogate() && this[at - 1].isHighSurrogate()) at - 1 else at
}

private val comparisonControls = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u206F]+")

// 片段只在确认框显示；限制锚点周围的 UTF-16 长度，不截断代理对或保留控制换行/方向的字符。
private fun String.comparisonExcerpt(offset: Int = 0, limit: Int = 72): String? {
    val anchor = safeCharacterOffset(offset)
    val start = safeCharacterOffset((anchor - limit / 3).coerceIn(0, (length - limit).coerceAtLeast(0)))
    val end = safeCharacterOffset(start + minOf(limit, length - start))
    val text = comparisonControls.replace(substring(start, end), " ").trim().ifEmpty { return null }
    return buildString {
        if (start > 0) append('…')
        append(text)
        if (end < this@comparisonExcerpt.length) append('…')
    }
}
