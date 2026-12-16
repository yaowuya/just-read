package app.justread.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.ui.LibraryViewModel
import app.justread.ui.theme.bodyGutter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val historyTypes = mapOf("all" to "全部", "open" to "打开章节", "switch" to "切换章节", "finish" to "读完")
private val historyPeriods = mapOf("all" to "全部时间", "week" to "本周", "last" to "上周")

/** A moved chapter is still identifiable. Never use a replacement chapter at its old index. */
internal fun Book.boundChapterIndex(savedSource: String?, chapterId: String): Int? {
    if (chapterId.isBlank() || metadataOnly) return null
    return chapters.indexOfFirst {
        it.id == chapterId && (savedSource == it.sourceOf(this) || savedSource == sourceId)
    }.takeIf { it >= 0 }
}

internal fun bookFilterOptions(ids: List<String>, books: Map<String, Book>): Map<String, String> {
    val choices = ids.distinct().mapNotNull { books[it] }
    val byTitle = choices.groupingBy { it.title }.eachCount()
    return mapOf("" to "全部书") + choices.associate { book ->
        book.id to if (byTitle[book.title] == 1) book.title else "${book.title} · ${book.author}"
    }
}

internal data class HistorySelection(
    val entries: List<ActivityEntry>,
    val readingDays: Int,
    val bookCount: Int,
    val noteCount: Int,
)

internal fun historyFor(
    file: LibraryFile, period: String, type: String, bookId: String,
    today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(),
): HistorySelection {
    val monday = today.minusDays(today.dayOfWeek.value - 1L).minusWeeks(if (period == "last") 1L else 0L)
    val start = monday.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = monday.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
    fun matches(id: String, at: Long) = (bookId.isEmpty() || bookId == id) && (period == "all" || at in start until end)
    val entries = file.activities.filter { matches(it.bookId, it.at) && (type == "all" || it.type == type) }
    val bookIds = file.books.mapTo(mutableSetOf()) { it.id }
    return HistorySelection(
        entries = entries,
        readingDays = entries.distinctBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.size,
        bookCount = entries.distinctBy { it.bookId }.size,
        noteCount = file.notes.count { matches(it.bookId, it.createdAt) } +
            file.marks.count { it.bookId in bookIds && matches(it.bookId, it.createdAt) },
    )
}

@Composable
internal fun HistoryPage(model: LibraryViewModel, onBack: () -> Unit, onOpen: (Book, Int, Int) -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    var period by rememberSaveable { mutableStateOf("all") }
    var type by rememberSaveable { mutableStateOf("all") }
    var bookFilter by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(emptySet<String>()) }
    val booksById = remember(file.books) { file.books.associateBy { it.id } }
    val choices = remember(file.activities, booksById) { bookFilterOptions(file.activities.map { it.bookId }, booksById) }
    val activeBook = bookFilter.takeIf { it in choices }.orEmpty()
    val selection = remember(file, period, type, activeBook, LocalDate.now()) { historyFor(file, period, type, activeBook) }
    val visible = selection.entries
    val filtered = period != "all" || type != "all" || activeBook.isNotEmpty()

    TaskPage(
        title = "阅读记录",
        onBack = onBack,
        actions = {
            TextButton(
                enabled = visible.isNotEmpty() && !model.busy,
                onClick = { deleting = visible.mapTo(mutableSetOf()) { it.id } },
            ) { Text(if (filtered) "清空筛选结果" else "清空") }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (model.busy) item { BusyBar(true) }
            item { ChipRow(historyPeriods.keys.toList(), period, { historyPeriods.getValue(it) }, { period = it }) }
            if (choices.size > 2 || activeBook.isNotEmpty()) {
                item { ChipRow(choices.keys.toList(), activeBook, { choices.getValue(it) }, { bookFilter = it }) }
            }
            item {
                Text(
                    "阅读 ${selection.readingDays} 天 · ${selection.bookCount} 本书 · ${selection.noteCount} 条笔记与书签",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { SectionLabel("阅读足迹 · ${visible.size} 条") }
            item { ChipRow(historyTypes.keys.toList(), type, { historyTypes.getValue(it) }, { type = it }) }
            if (visible.isEmpty()) {
                item {
                    EmptyState(
                        icon = R.drawable.ic_design_clock,
                        title = if (filtered) "没有匹配的阅读足迹" else "还没有阅读足迹",
                        text = if (filtered) "试试其他时间、书籍或阅读事件。" else "打开或切换章节后，这里会留下记录。",
                    ) {
                        if (filtered) TextButton(onClick = { period = "all"; type = "all"; bookFilter = "" }) { Text("重置筛选") }
                    }
                }
            }
            items(visible, key = { it.id }) { entry ->
                val book = booksById[entry.bookId]
                val index = book?.boundChapterIndex(entry.sourceId, entry.chapterId)
                val chapter = if (book != null && index != null) book.chapters[index] else null
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1f).clickable(enabled = chapter != null, onClickLabel = "回到这里") {
                            if (book != null && index != null) {
                                onOpen(book, index, if (index == book.chapterIndex) book.paragraphIndex else 0)
                            }
                        }.padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(book?.title ?: "已移除的书籍", style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${historyTypes[entry.type] ?: "阅读"} · ${chapter?.title ?: "书源或章节已变化，无法定位"}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(timeLabel(entry.at), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(onClick = { deleting = setOf(entry.id) }, enabled = !model.busy) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除这条足迹")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
    if (deleting.isNotEmpty()) {
        ConfirmDialog(
            title = "删除 ${deleting.size} 条阅读足迹？",
            body = "只删除本机选中的阅读足迹，书籍、阅读进度、笔记与书签都会保留。此操作无法撤销。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = { model.deleteHistory(deleting); deleting = emptySet() },
            onDismiss = { deleting = emptySet() },
        )
    }
}
