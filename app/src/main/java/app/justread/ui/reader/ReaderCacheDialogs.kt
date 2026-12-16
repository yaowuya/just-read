package app.justread.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.domain.Book
import app.justread.reader.CacheProgress
import app.justread.reader.ChapterCache
import app.justread.reader.sameChapter
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 选择并缓存后续章节，配色沿用阅读纸色对应的弹层主题。 */
@Composable
internal fun CacheRangeDialog(model: LibraryViewModel, book: Book, chapter: Int, tones: ReaderTones, close: () -> Unit) = ReaderSheetTheme(tones.key) {
    val colors = MaterialTheme.colorScheme
    val entry = remember { book }
    val remaining = entry.chapters.size - chapter
    var count by remember { mutableIntStateOf(minOf(10, remaining)) }
    var progress by remember { mutableStateOf<CacheProgress?>(null) }
    var result by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun start() {
        running = true
        stopping = false
        progress = CacheProgress(count)
        result = ""
        scope.launch {
            try {
                model.cacheAhead(entry, chapter, count, { stopping }) { progress = it }
                result = when {
                    progress?.completed != count -> "已停止，已下载的章节会保留。"
                    progress?.failed != 0 -> "部分章节未能下载，可重试。"
                    else -> "缓存完成。"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                result = error.message ?: "缓存未完成。"
            } finally {
                running = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (running) stopping = true else close() },
        containerColor = colors.surface, titleContentColor = colors.onSurface, textContentColor = colors.onSurfaceVariant,
        title = { Text("缓存章节") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("从当前位置起缓存 10、20、50 或全部剩余章节；已缓存的会跳过。当前从第 ${chapter + 1} 章起，剩余 $remaining 章。")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChapterCache.choices(remaining).forEach { size ->
                        FilterChip(
                            selected = count == size, enabled = !running,
                            onClick = { count = size; progress = null; result = "" },
                            label = { Text(if (size == remaining) "全部章节" else "$size 章") },
                        )
                    }
                }
                Text("仅在你确认后顺序获取；停止只影响尚未开始的章节。")
                progress?.let { p ->
                    LinearProgressIndicator(progress = { p.completed.toFloat() / p.total }, modifier = Modifier.fillMaxWidth(), color = colors.primary)
                    Text("${p.completed} / ${p.total} 章 · 新增 ${p.downloaded} · 已缓存 ${p.cached}\n跳过 ${p.skipped} · 失败 ${p.failed}")
                }
                if (result.isNotEmpty()) Text(result, color = colors.onSurface)
            }
        },
        confirmButton = {
            if (running) TextButton(enabled = !stopping, onClick = { stopping = true }) {
                Text(if (stopping) "等待当前章节完成…" else "停止后续章节")
            } else if ((progress?.failed ?: 0) > 0) {
                TextButton(enabled = count > 0, onClick = ::start) { Text("重试未缓存章节") }
            } else TextButton(enabled = count > 0, onClick = ::start) { Text("开始缓存") }
        },
        dismissButton = { if (!running) TextButton(onClick = close) { Text("关闭", color = colors.onSurfaceVariant) } },
    )
}

/** 确认可清理的缓存章节，配色沿用阅读纸色对应的弹层主题。 */
@Composable
internal fun CacheCleanupDialog(model: LibraryViewModel, book: Book, chapter: Int, tones: ReaderTones, close: () -> Unit) = ReaderSheetTheme(tones.key) {
    val colors = MaterialTheme.colorScheme
    val entry = remember { book }
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val choices = remember(book, file.notes, file.marks, chapter) {
        ChapterCache.clearable(book, file, chapter).filter { entry.sameChapter(book, it) }
    }
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(choices, busy) {
        if (!busy && !choices.containsAll(selected)) {
            selected = selected.intersect(choices.toSet())
            confirming = false
            message = "可清理章节已变化，请重新确认。"
        }
    }
    fun clear() {
        busy = true
        scope.launch {
            try {
                val cleared = model.clearCached(entry, chapter, selected)
                message = "已清理 $cleared 章缓存。"
                selected = emptySet()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "缓存清理未完成。"
            } finally {
                confirming = false
                busy = false
            }
        }
    }
    fun dismiss() {
        if (busy) return
        if (confirming) confirming = false else close()
    }
    AlertDialog(
        onDismissRequest = ::dismiss, containerColor = colors.surface, titleContentColor = colors.onSurface, textContentColor = colors.onSurfaceVariant,
        title = { Text(if (confirming) "清理 ${selected.size} 章缓存？" else "清理章节缓存") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirming) {
                    Text("将删除选中章节的本地正文。如果书源失效，可能无法重新下载。阅读位置和笔记会保留。")
                } else {
                    Text("可清理 ${choices.size} 章 · 已选 ${selected.size} / ${ChapterCache.MAX_CLEAR}\n保留当前章、书签、笔记、标注及付费章节。")
                    if (message.isNotEmpty()) Text(message, color = colors.onSurface)
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(choices, key = { it }) { index ->
                            val checked = index in selected
                            val enabled = checked || selected.size < ChapterCache.MAX_CLEAR
                            Row(
                                Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox) { include ->
                                    selected = if (include) selected + index else selected - index
                                    message = ""
                                }.heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                Text(book.chapters[index].title, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && selected.isNotEmpty(), onClick = { if (confirming) clear() else confirming = true }) {
                Text(if (busy) "清理中…" else if (confirming) "确认清理" else "清理所选")
            }
        },
        dismissButton = { TextButton(onClick = ::dismiss, enabled = !busy) { Text(if (confirming) "取消" else "关闭", color = colors.onSurfaceVariant) } },
    )
}
