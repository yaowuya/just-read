package app.justread.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.Book
import app.justread.ui.BookCover
import app.justread.ui.DesignRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.ReadingAssistant
import app.justread.ui.SectionTitle
import app.justread.ui.TaskHeading
import app.justread.ui.shelfStatus
import app.justread.ui.theme.PageGutter

@Composable
fun BookDetails(
    model: LibraryViewModel,
    bookId: String,
    onBack: () -> Unit,
    onRead: (Book, Int, Int, Int) -> Unit,
) {
    val library by model.library.collectAsStateWithLifecycle()
    val file = library.file
    val stored = file.books.find { it.id == bookId }
    val book = stored ?: library.catalog.find { it.id == bookId }
    var menu by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingUndo by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TaskHeading("书籍详情", onBack) {
            if (book != null) Column {
                IconAction(R.drawable.ic_design_more, "书籍操作") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (stored?.inShelf == true) {
                        DropdownMenuItem(text = { Text(if (book.finished) "标为在读" else "标为读完") }, onClick = {
                            model.setFinished(book.id, !book.finished)
                            menu = false
                        })
                        if (book.remote) {
                            DropdownMenuItem(text = { Text("刷新封面") }, enabled = !model.busy, onClick = { menu = false; model.refreshCover(book) })
                            DropdownMenuItem(text = { Text("缓存章节") }, onClick = { menu = false; section = "cache" })
                            DropdownMenuItem(text = { Text("清理章节缓存") }, onClick = { menu = false; section = "cleanup" })
                        }
                        DropdownMenuItem(text = { Text("书架分组") }, onClick = { section = "groups"; menu = false })
                        DropdownMenuItem(text = { Text("正文替换") }, onClick = { section = "textRules"; menu = false })
                        DropdownMenuItem(text = { Text("阅读回顾") }, onClick = { section = "recap"; menu = false })
                        DropdownMenuItem(text = { Text("移出书架") }, onClick = { section = "remove"; menu = false })
                    }
                    if (book.remote || book.metadataOnly || library.catalogVariants[book.id].orEmpty().isNotEmpty()) {
                        DropdownMenuItem(text = { Text("换源") }, onClick = { section = "sources"; menu = false })
                    }
                    DropdownMenuItem(text = { Text("来源信息") }, onClick = { section = "provenance"; menu = false })
                }
            }
        }
        if (book == null) {
            Text("找不到这本书。", Modifier.padding(PageGutter))
            return@Column
        }
        val inShelf = stored?.inShelf == true
        val cached = book.chapters.count { it.cached }
        val count = book.tocCount.takeIf { it > 0 } ?: book.chapters.size
        val bookRead = { chapter: Int, paragraph: Int, offset: Int ->
            if (stored != null) {
                if (!stored.inShelf) model.restoreShelf(listOf(book.id))
                onRead(book, chapter, paragraph, offset)
            } else model.addCatalog(book.id) { onRead(it, chapter, paragraph, offset) }
        }
        LaunchedEffect(waitingUndo, inShelf) {
            if (waitingUndo && !inShelf) {
                if (snackbar.showSnackbar("已移出书架", "撤销") == SnackbarResult.ActionPerformed) model.restoreShelf(listOf(book.id))
                waitingUndo = false
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = PageGutter, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BookCover(book, Modifier.width(106.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(book.title, style = MaterialTheme.typography.headlineMedium)
                        Text(book.author, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(book.sourceLabel.ifBlank { if (book.remote) "网络书籍" else "本地书籍" }, style = MaterialTheme.typography.bodySmall)
                        if (book.isExcerpt) Text("节选", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)).padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    DetailMetric(count.toString(), "目录项")
                    DetailMetric(cached.toString(), "已缓存正文")
                    DetailMetric(shelfStatus(book), "阅读状态")
                }
            }
            if (book.description.isNotBlank()) item {
                SectionTitle("关于这本书", Modifier.padding(top = 12.dp, bottom = 6.dp))
                Text(book.description, style = MaterialTheme.typography.bodyMedium)
            }
            item {
                if (book.metadataOnly) {
                    Text("已收录书目和目录，可查看来源或尝试换源。", Modifier.padding(vertical = 9.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DesignRow(R.drawable.ic_design_list, "目录", book.latestChapter.ifBlank { book.chapters.firstOrNull()?.title.orEmpty() }) { section = "toc" }
                if (book.remote || book.metadataOnly || library.catalogVariants[book.id].orEmpty().isNotEmpty()) {
                    DesignRow(R.drawable.ic_design_source, "当前书源", book.sourceLabel) { section = "sources" }
                } else DesignRow(R.drawable.ic_design_file, "本地书籍", book.sourceLabel) { section = "provenance" }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DesignRow(R.drawable.ic_design_info, "内容来源", book.provenance.ifBlank { book.sourceLabel }) { section = "provenance" }
            }
        }
        SnackbarHost(snackbar)
        Row(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = {
                if (stored != null) model.restoreShelf(listOf(book.id))
                else model.addCatalog(book.id) { model.message = "已加入书架。" }
            }, enabled = !inShelf && !model.busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (inShelf) "已在书架" else "加入书架") }
            Button(onClick = {
                if (book.metadataOnly || book.chapters.isEmpty()) section = "toc"
                else bookRead(book.chapterIndex, book.paragraphIndex, book.characterOffset)
            }, enabled = !model.busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(if (book.metadataOnly || book.chapters.isEmpty()) "查看目录" else if (book.lastOpenedAt == null) "开始阅读" else "继续阅读")
            }
        }
        when (section) {
            "cache" -> app.justread.ui.reader.CacheRangeDialog(model, book, book.chapterIndex, app.justread.ui.reader.readerTones(file.settings.theme)) { section = null }
            "cleanup" -> app.justread.ui.reader.CacheCleanupDialog(model, book, book.chapterIndex, app.justread.ui.reader.readerTones(file.settings.theme)) { section = null }
            "toc" -> CatalogDialog(book, onDismiss = { section = null }, onSelect = { index ->
                section = null
                bookRead(index, 0, 0)
            })
            "sources" -> DetailSourcesDialog(book, library.catalogVariants[book.id].orEmpty(), model, onDismiss = { section = null })
            "groups" -> AlertDialog(onDismissRequest = { section = null }, title = { Text("书架分组") }, text = {
                if (file.groups.isEmpty()) Text("在书架的更多操作中创建分组。") else LazyColumn {
                    items(file.groups, key = { it.id }) { group ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(group.id in book.groupIds, { model.toggleGroup(book.id, group.id) })
                            Text(group.name)
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { section = null }) { Text("完成") } })
            "remove" -> AlertDialog(onDismissRequest = { section = null }, title = { Text("移出书架？") },
                text = { Text("《${book.title}》的进度、笔记和已下载正文会保留。") },
                dismissButton = { TextButton(onClick = { section = null }) { Text("取消") } },
                confirmButton = { TextButton(onClick = { model.removeBook(book.id); waitingUndo = true; section = null }) { Text("移出") } })
            "textRules" -> RuleManager(model, book.id) { section = null }
            "recap" -> ReadingAssistant(model, book, book.chapterIndex, book.paragraphIndex, book.characterOffset,
                onDismiss = { section = null }, onOpenReference = {
                    section = null
                    bookRead(book.chapterIndex, book.paragraphIndex, book.characterOffset)
                })
            "provenance" -> {
                val uri = (book.url ?: library.catalog.firstOrNull { it.id == book.id }?.url)?.let(Uri::parse)?.takeIf { it.scheme in setOf("http", "https") && it.host != null }
                AlertDialog(onDismissRequest = { section = null }, title = { Text("来源信息") },
                    text = { Text(book.provenance.ifBlank { book.sourceLabel.ifBlank { "本地书籍" } }) },
                    dismissButton = if (uri != null) ({
                        TextButton(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: ActivityNotFoundException) {
                                model.message = "设备上没有可打开链接的浏览器。"
                            }
                        }) { Text("查看原站") }
                    }) else null,
                    confirmButton = { TextButton(onClick = { section = null }) { Text("关闭") } })
            }
        }
    }
}

@Composable
private fun DetailMetric(value: String, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CatalogDialog(book: Book, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val entries = remember(book.chapters, query) { book.chapters.withIndex().filter { it.value.title.contains(query.trim(), true) } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("目录 · ${book.tocCount.takeIf { it > 0 } ?: book.chapters.size}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("查找章节") }, singleLine = true)
            if (entries.isEmpty()) Text("没有匹配的章节。")
            LazyColumn(Modifier.heightIn(max = 430.dp)) {
                items(entries, key = { it.index }) { (index, chapter) ->
                    val canFetch = !book.metadataOnly && book.sourceId != null && chapter.url != null && !chapter.locked
                    val available = !book.metadataOnly && (chapter.cached || canFetch || chapter.volume)
                    TextButton(onClick = { onSelect(index) }, enabled = available, modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )) {
                        Text(chapter.catalogLabel, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (available && book.lastOpenedAt != null && book.chapterIndex == index) Text("当前")
                        if (!available) Text("仅目录", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
private fun DetailSourcesDialog(book: Book, archive: List<Book>, model: LibraryViewModel, onDismiss: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val confirm = app.justread.ui.rememberChapterConfirmation()
    if (choosing) {
        ChangeSourceSheet(model, listOf(book.id), onClose = { choosing = false }, singleMode = "book",
            onSwitched = { _, _ -> choosing = false; onDismiss() })
        return
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("更换书源") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item { Text("当前 · ${book.sourceLabel.ifBlank { "本地" }}") }
            items(archive.filter { it.sourceLabel != book.sourceLabel }, key = { it.id }) { variant ->
                val readable = !variant.metadataOnly && variant.chapters.any { it.cached }
                if (readable) DesignRow(R.drawable.ic_design_source, variant.sourceLabel, "可读归档 · 按章节名称定位") {
                    if (!model.busy) model.switchArchive(book.id, variant.id, confirm) { onDismiss() }
                } else Text("${variant.sourceLabel} · 仅目录", Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall)
            }
            item {
                TextButton(enabled = !model.busy, onClick = { choosing = true }) { Text("选择书源与换源选项") }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
