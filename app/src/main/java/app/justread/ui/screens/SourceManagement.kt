package app.justread.ui.screens

import app.justread.domain.BookSource
import app.justread.source.RuleEngine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream

internal enum class SourceListSort(val label: String) {
    Manual("手动"), Name("名称"), Url("网址"), Weight("权重"),
    Updated("更新时间"), Enabled("启用优先"), Respond("响应时间"), Kind("类型"),
}

internal fun app.justread.domain.LibraryFile.sourceSort(): SourceListSort =
    SourceListSort.entries.firstOrNull { it.name.equals(sourceListSort, ignoreCase = true) } ?: SourceListSort.Manual

internal fun sourceDomain(source: BookSource): String =
    runCatching { java.net.URI(source.url).host?.lowercase() }.getOrNull().orEmpty().ifBlank { source.url }

internal fun app.justread.domain.LibraryFile.sourceDisplayOrder(): List<BookSource> {
    val rows = sortedSources(sources, sourceSort())
    return if (sourceListGroupByDomain) rows.groupBy(::sourceDomain).toSortedMap().values.flatten() else rows
}

/** This is a stable display order. Neither the library nor customOrder is rewritten. */
internal fun sortedSources(sources: List<BookSource>, sort: SourceListSort): List<BookSource> = when (sort) {
    SourceListSort.Manual -> sources.sortedBy { it.customOrder }
    SourceListSort.Name -> sources.sortedBy { it.name }
    SourceListSort.Url -> sources.sortedBy { it.url }
    SourceListSort.Enabled -> sources.sortedWith(compareByDescending<BookSource> { it.enabled }.thenBy { it.name })
    SourceListSort.Weight -> sources.byNumber { it.number("weight") }
    SourceListSort.Updated -> sources.byNumber(descending = true) { it.number("lastUpdateTime") }
    SourceListSort.Respond -> sources.byNumber { if (it.respondTimeMs > 0) it.respondTimeMs else it.number("respondTime") }
    SourceListSort.Kind -> sources.byNumber(thenName = true) { it.number("bookSourceType") }
}

private fun BookSource.number(key: String): Long =
    RuleEngine.field(RuleEngine.rootObject(rawJson), key).toLongOrNull() ?: 0L

// Parse each definition once, not on every comparison.
private inline fun List<BookSource>.byNumber(
    descending: Boolean = false,
    thenName: Boolean = false,
    key: (BookSource) -> Long,
): List<BookSource> {
    val ascending = compareBy<Pair<BookSource, Long>> { it.second }
    val order = when {
        descending -> ascending.reversed()
        thenName -> ascending.thenBy { it.first.name }
        else -> ascending
    }
    return map { it to key(it) }.sortedWith(order).map { it.first }
}

/** Null means the current results. An empty batch selection must never broaden the scope. */
internal fun sourceActionTargets(visible: List<BookSource>, selection: Set<String>?): List<BookSource> =
    if (selection == null) visible else visible.filter { it.url in selection }

/** Build the entire UTF-8 document before opening the destination, one definition at a time. */
internal fun sourceDefinitionBytes(sources: List<BookSource>): ByteArray {
    require(sources.isNotEmpty())
    val bytes = ByteArrayOutputStream()
    bytes.bufferedWriter(Charsets.UTF_8).use { writer ->
        sources.joinTo(writer, separator = ",", prefix = "[", postfix = "]") { source ->
            // Unlike undo, export must not silently replace a damaged definition with an empty one.
            val fields = requireNotNull(RuleEngine.rootObject(source.rawJson)).toMutableMap()
            fields.putIfAbsent("lastUpdateTime", JsonPrimitive(0L))
            if (source.respondTimeMs > 0) fields["respondTime"] = JsonPrimitive(source.respondTimeMs)
            sourceRestoreJson(source.copy(rawJson = JsonObject(fields).toString()))
        }
    }
    return bytes.toByteArray()
}
