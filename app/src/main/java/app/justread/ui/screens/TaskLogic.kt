package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.Note
import app.justread.domain.RssSource
import app.justread.domain.SourceCheckRecord
import app.justread.source.SourceHealth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Pure helpers behind the task pages (import, sources, notes, backup, settings, subscriptions).
 * They hold no Android or Compose types so they can be checked with local unit tests.
 */

enum class StatusTone { Neutral, Good, Warn, Bad }

/** Status of a saved source. It always describes the last recorded check, never a live connection. */
data class SourceStatus(
    val label: String,
    val detail: String,
    val tone: StatusTone,
)

fun latestCheck(records: List<SourceCheckRecord>, url: String): SourceCheckRecord? =
    records.filter { it.sourceUrl == url }.maxByOrNull { it.at }

fun sourceStatus(record: SourceCheckRecord?): SourceStatus = when {
    record == null -> SourceStatus("未检测", "已保存配置，尚未检测连接与正文。", StatusTone.Neutral)
    record.status == "passed" -> SourceStatus("上次检测通过", "${record.stage} · ${record.summary}", StatusTone.Good)
    record.status == "timedOut" -> SourceStatus("上次检测超时", "${record.stage} · ${record.summary}", StatusTone.Warn)
    else -> SourceStatus("上次检测失败", "${record.stage} · ${record.summary}", StatusTone.Bad)
}

/** Never truncate a supplementary code point to a lone UTF-16 surrogate in a label. */
fun sourceInitial(name: String): String {
    val text = name.trimStart()
    if (text.isEmpty()) return "源"
    val first = text.codePointAt(0)
    return if (first in 0xD800..0xDFFF) "源" else String(Character.toChars(first))
}

private fun sourceTags(source: BookSource): List<String> = source.group.split(',', '，')
    .map { it.trim() }.filter { it.isNotEmpty() && !SourceHealth.isHealthTag(it) }
    .distinct().ifEmpty { listOf("未分组") }

fun sourceGroupLabel(source: BookSource): String = sourceTags(source).joinToString("、")

fun sourceGroups(sources: List<BookSource>): List<String> = sources.flatMap(::sourceTags).distinct().sorted()

fun filterSources(
    sources: List<BookSource>,
    records: List<SourceCheckRecord>,
    query: String,
    filter: String,
    group: String,
): List<BookSource> {
    val needle = query.trim().lowercase()
    return sources.filter { source ->
        val tone = sourceStatus(latestCheck(records, source.url)).tone
        val matchesQuery = needle.isEmpty() ||
            source.name.lowercase().contains(needle) ||
            source.url.lowercase().contains(needle) ||
            sourceGroupLabel(source).lowercase().contains(needle)
        val matchesFilter = when (filter) {
            "enabled" -> source.enabled
            "disabled" -> !source.enabled
            "failed" -> tone == StatusTone.Bad || tone == StatusTone.Warn
            "unchecked" -> tone == StatusTone.Neutral
            else -> true
        }
        val matchesGroup = group == "all" || group in sourceTags(source)
        matchesQuery && matchesFilter && matchesGroup
    }
}

fun sourceCapability(source: BookSource): String {
    val parts = buildList {
        if (source.searchUrl.isNotBlank()) add("搜索")
        if (source.exploreUrl.isNotBlank()) add("发现")
    }
    val base = if (parts.isEmpty()) "没有搜索或发现地址" else parts.joinToString("、") + "地址"
    val script = source.searchUrl.contains("@js:", ignoreCase = true) ||
        source.exploreUrl.contains("@js:", ignoreCase = true) ||
        source.exploreUrl.contains("<js>", ignoreCase = true)
    return if (script) "$base · 部分脚本规则可能不受支持" else base
}

/** One staged source compared with what is already saved. Matching follows the repository: exact address. */
data class SourcePreviewRow(
    val index: Int,
    val source: BookSource,
    val existing: Boolean,
    val batchDuplicate: Boolean,
)

fun sourcePreviewRows(staged: List<BookSource>, saved: List<BookSource>): List<SourcePreviewRow> {
    val savedUrls = saved.map { it.url }.toSet()
    val seen = mutableSetOf<String>()
    return staged.mapIndexed { index, source ->
        val batch = !seen.add(source.url)
        SourcePreviewRow(index, source, source.url in savedUrls, batch)
    }
}

/** Rebuilds the import document for a saved source so a removal can be undone through the import path. */
fun sourceRestoreJson(source: BookSource): String {
    val base = runCatching { Json.parseToJsonElement(source.rawJson) as? JsonObject }.getOrNull()
        ?: JsonObject(emptyMap())
    val fields = base.toMutableMap()
    fields["bookSourceUrl"] = JsonPrimitive(source.url)
    fields["bookSourceName"] = JsonPrimitive(source.name)
    fields["bookSourceGroup"] = JsonPrimitive(source.group)
    fields["bookSourceComment"] = JsonPrimitive(source.comment)
    fields["enabled"] = JsonPrimitive(source.enabled)
    fields["enabledExplore"] = JsonPrimitive(source.enabledExplore)
    fields["customOrder"] = JsonPrimitive(source.customOrder)
    fields["searchUrl"] = JsonPrimitive(source.searchUrl)
    fields["exploreUrl"] = JsonPrimitive(source.exploreUrl)
    return JsonObject(fields).toString()
}

/** "今天 10:24 / 昨天 21:16 / 12月3日 / 2025年12月3日". */
fun timeLabel(at: Long, now: Long = System.currentTimeMillis()): String {
    if (at <= 0L) return "—"
    val a = Calendar.getInstance().apply { timeInMillis = at }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    fun two(value: Int) = value.toString().padStart(2, '0')
    val clock = "${two(a.get(Calendar.HOUR_OF_DAY))}:${two(a.get(Calendar.MINUTE))}"
    val sameYear = a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
    val day = a.get(Calendar.DAY_OF_YEAR)
    val today = b.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && day == today -> "今天 $clock"
        sameYear && today - day == 1 -> "昨天 $clock"
        sameYear -> "${a.get(Calendar.MONTH) + 1}月${a.get(Calendar.DAY_OF_MONTH)}日"
        else -> "${a.get(Calendar.YEAR)}年${a.get(Calendar.MONTH) + 1}月${a.get(Calendar.DAY_OF_MONTH)}日"
    }
}

fun stampLabel(at: Long): String {
    if (at <= 0L) return "—"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(at))
}

fun notesExportText(notes: List<Note>, books: List<Book>): String {
    val byId = books.associateBy { it.id }
    fun one(note: Note): String {
        val book = byId[note.bookId]
        val title = book?.title ?: "已移除的书籍"
        val chapter = book?.chapters?.getOrNull(note.chapterIndex)?.title ?: "原文位置"
        val quote = note.quote.replace("\n", "\n> ")
        val body = if (note.body.isBlank()) "" else note.body + "\n\n"
        return "## $title\n\n> $quote\n\n$body$chapter\n"
    }
    val thoughts = notes.filterNot { it.isBookmark }
    val bookmarks = notes.filter { it.isBookmark }
    return buildString {
        append("# 只看书 · 笔记与书签\n\n# 摘记\n\n")
        append(thoughts.joinToString("\n---\n\n") { one(it) })
        append("\n# 书签\n\n")
        append(bookmarks.joinToString("\n---\n\n") { one(it) })
    }
}

enum class PickVerdict { Ok, Unsupported, TooLarge }

const val TXT_LIMIT_BYTES = 2L * 1024 * 1024
const val EPUB_LIMIT_BYTES = 20L * 1024 * 1024
const val IMPORT_BATCH_LIMIT_BYTES = 32L * 1024 * 1024
const val IMPORT_BATCH_LIMIT = 5

/** Decides whether a picked document can be staged, using the same limits as the importers. */
fun classifyPick(name: String, size: Long): PickVerdict {
    val lower = name.trim().lowercase()
    return when {
        lower.endsWith(".epub") -> if (size > EPUB_LIMIT_BYTES) PickVerdict.TooLarge else PickVerdict.Ok
        lower.endsWith(".txt") -> if (size > TXT_LIMIT_BYTES) PickVerdict.TooLarge else PickVerdict.Ok
        else -> PickVerdict.Unsupported
    }
}

fun formatBytes(size: Long): String = when {
    size < 0L -> "大小未知"
    size >= 1024L * 1024L -> String.format(Locale.CHINA, "%.1f MB", size / 1024.0 / 1024.0)
    else -> "${(size / 1024L).coerceAtLeast(1L)} KB"
}

fun importedCharCount(paragraphs: Map<String, List<String>>): Int =
    paragraphs.values.sumOf { list -> list.sumOf { it.length } }

fun importedExcerpt(paragraphs: Map<String, List<String>>): String =
    paragraphs.values.firstOrNull { it.isNotEmpty() }?.firstOrNull()?.trim().orEmpty()

/** Mirrors the repository rule: same title and author is treated as already on the shelf. */
fun alreadyOnShelf(book: Book, shelf: List<Book>): Boolean =
    shelf.any { it.inShelf && it.archiveKey == null && !it.remote && it.title == book.title && it.author == book.author }

fun rssTemplate(source: RssSource): String =
    source.sortUrl.lineSequence().firstOrNull { it.isNotBlank() }?.substringAfter("::", source.url) ?: source.url

fun rssSupportsPages(source: RssSource): Boolean = rssTemplate(source).contains("{{page}}")

/** True when an address is an HTTP(S) URL without embedded credentials. */
fun isPlainHttpUrl(value: String): Boolean = try {
    val uri = URI(value.trim())
    val scheme = uri.scheme?.lowercase()
    (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank() && uri.userInfo.isNullOrBlank()
} catch (_: Exception) {
    false
}
