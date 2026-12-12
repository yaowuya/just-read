package app.justread.data

import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import app.justread.source.HealthVerdict
import app.justread.source.SourceHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.atomic.AtomicInteger

internal enum class SourceMove { Top, Up, Down, Bottom, Before, After }

/** Resolve both URLs against the current manual order inside the library transaction. */
internal fun LibraryFile.moveSource(url: String, move: SourceMove, anchor: String? = null): LibraryFile {
    val rows = sources.sortedBy { it.customOrder }.toMutableList()
    val from = rows.indexOfFirst { it.url == url }
    if (from < 0) return this
    val moving = rows.removeAt(from)
    val to = when (move) {
        SourceMove.Top -> 0
        SourceMove.Up -> from - 1
        SourceMove.Down -> from + 1
        SourceMove.Bottom -> rows.size
        SourceMove.Before, SourceMove.After -> {
            val index = rows.indexOfFirst { it.url == anchor }
            if (index < 0) return this
            if (move == SourceMove.Before) index else index + 1
        }
    }
    if (to == from || to !in 0..rows.size) return this
    rows.add(to, moving)
    return copy(sources = rows.mapIndexed { i, row -> if (i == row.customOrder) row else row.copy(customOrder = i) })
}

internal sealed interface SourceListChange {
    data class Explore(val enabled: Boolean) : SourceListChange
    data class AddGroup(val name: String) : SourceListChange
    data class RemoveGroup(val name: String) : SourceListChange
    data object ClearInvalid : SourceListChange
}

internal fun validSourceGroup(input: String): Boolean {
    val name = input.trim()
    return name.isNotEmpty() && name != "未分组" && name != "all" && !SourceHealth.isHealthTag(name) &&
        name.none { it == ',' || it == '，' || it == '、' || it == '\n' || it == '\r' }
}

internal fun BookSource.sourceTags() = group.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }

internal fun BookSource.hasInvalidMarks() = sourceTags().any(SourceHealth::isHealthTag) ||
    comment.lineSequence().any { it.trimStart().startsWith("// Error:") }

internal fun BookSource.withoutInvalidMarks(): BookSource {
    if (!hasInvalidMarks()) return this
    return copy(
        group = sourceTags().filterNot(SourceHealth::isHealthTag).joinToString(","),
        comment = comment.lineSequence().filterNot { it.trimStart().startsWith("// Error:") }.joinToString("\n"),
    )
}

/** A confirmation applies to the selected snapshots only, never to a replacement at the same URL. */
internal fun LibraryFile.changeSources(selected: List<BookSource>, change: SourceListChange): Pair<LibraryFile, Int> {
    val wanted = selected.associateBy { it.url }
    val name = when (change) {
        is SourceListChange.AddGroup -> change.name.trim()
        is SourceListChange.RemoveGroup -> change.name.trim()
        else -> null
    }
    require(name == null || validSourceGroup(name)) { "请输入一个有效的普通分组名。" }
    var count = 0
    val next = sources.map { row ->
        if (wanted[row.url] != row) return@map row
        val updated = when (change) {
            is SourceListChange.Explore -> row.copy(enabledExplore = change.enabled)
            SourceListChange.ClearInvalid -> row.withoutInvalidMarks()
            is SourceListChange.AddGroup, is SourceListChange.RemoveGroup -> {
                val tags = row.sourceTags()
                val add = change is SourceListChange.AddGroup
                if (add == (name in tags)) return@map row
                row.copy(group = (if (add) tags + requireNotNull(name) else tags.filterNot { it == name }).joinToString(","))
            }
        }
        if (updated != row) count++
        updated
    }
    return (if (count == 0) this else copy(sources = next)) to count
}

internal fun LibraryFile.scheduledSources(): List<BookSource> {
    val last = checkHistory.groupBy { it.sourceUrl }.mapValues { (_, records) -> records.maxOf { it.at } }
    return sources.filter { it.enabled }.sortedBy { last[it.url] ?: 0L }.take(16)
}

internal data class SourceCheckResult(val source: BookSource, val verdict: HealthVerdict, val elapsed: Long)

internal fun LibraryFile.currentChecks(results: List<SourceCheckResult>): List<SourceCheckResult> {
    val installed = sources.associateBy { it.url }
    return results.filter { it.source.enabled && installed[it.source.url] === it.source }
}

/** Fixed workers keep a large, explicitly confirmed run bounded. Progress is delivered serially. */
internal suspend fun runSourceChecks(
    selected: List<BookSource>,
    latest: () -> LibraryFile,
    check: (BookSource) -> HealthVerdict,
    clock: () -> Long,
    progress: suspend (Int) -> Unit,
): List<SourceCheckResult> = coroutineScope {
    val targets = selected.filter { it.enabled }.distinctBy { it.url }
    val queue = AtomicInteger()
    val responses = Channel<SourceCheckResult?>(4)
    repeat(minOf(4, targets.size)) {
        launch(Dispatchers.IO) {
            var rows: List<BookSource>? = null
            var installed = emptyMap<String, BookSource>()
            while (true) {
                ensureActive()
                val source = targets.getOrNull(queue.getAndIncrement()) ?: break
                val current = latest().sources
                if (rows !== current) {
                    rows = current
                    installed = current.associateBy { it.url }
                }
                val result = if (installed[source.url] !== source) null else {
                    val start = clock()
                    val verdict = runInterruptible { check(source) }
                    ensureActive()
                    SourceCheckResult(source, verdict, (clock() - start).coerceAtLeast(0))
                }
                responses.send(result)
            }
        }
    }
    val results = mutableListOf<SourceCheckResult>()
    repeat(targets.size) { index ->
        responses.receive()?.let { results.add(it) }
        progress(index + 1)
    }
    results
}
