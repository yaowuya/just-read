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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.Book
import app.justread.ui.BookCover
import app.justread.ui.DesignBadge
import app.justread.ui.DesignRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.ReadingAssistant
import app.justread.ui.SecondaryButton
import app.justread.ui.TaskHeading
import app.justread.ui.shelfStatus
import app.justread.ui.theme.bodyGutter

/** 展示书库中已有版本的封面、目录和正文缓存。移出书架后仍可从阅读记录打开并恢复。 */
@Composable
fun BookDetails(
    model: LibraryViewModel,
    bookId: String,
    onBack: () -> Unit,
    onRead: (Book, Int, Int, Int) -> Unit,
    onSources: () -> Unit,
) {
    val library by model.library.collectAsStateWithLifecycle()
    val file = library.file
    val book = file.books.find { it.id == bookId }
    var menu by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingUndo by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val gutter = bodyGutter
    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()) {
        TaskHeading("书籍详情", onBack) {
            if (book != null) Column {
                IconAction(R.drawable.ic_design_more, "书籍操作") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (book.inShelf) {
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
                    if (book.remote || book.metadataOnly || book.archiveKey != null) {
                        DropdownMenuItem(text = { Text("换源") }, onClick = { section = "sources"; menu = false })
                    }
                    DropdownMenuItem(text = { Text("来源信息") }, onClick = { section = "provenance"; menu = false })
                }
            }
        }
        if (book == null) {
            Text("找不到这本书。", Modifier.padding(gutter))
            return@Column
        }
        val inShelf = book.inShelf
        val cached = book.chapters.count { it.cached }
        // 目录总数可来自书源或归档元数据，缓存数只计算本机已有的正文。
        val count = book.tocCount.takeIf { it > 0 } ?: book.chapters.size
        val showCatalog = book.metadataOnly || book.chapters.isEmpty()
        val bookRead = { chapter: Int, paragraph: Int, offset: Int ->
            if (!book.inShelf) model.restoreShelf(listOf(book.id))
            onRead(book, chapter, paragraph, offset)
        }
        LaunchedEffect(waitingUndo, inShelf) {
            if (waitingUndo && !inShelf) {
                if (snackbar.showSnackbar("已移出书架", "撤销") == SnackbarResult.ActionPerformed) model.restoreShelf(listOf(book.id))
                waitingUndo = false
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = gutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BookCover(book, Modifier.width(112.dp), aspectRatio = 112f / 164f)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(book.title, style = MaterialTheme.typography.headlineMedium)
                        if (book.author.isNotBlank()) Text(book.author, color = colors.onSurfaceVariant)
                        Text(book.sourceLabel.ifBlank { if (book.remote) "网络书籍" else "本地书籍" },
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (book.isExcerpt) DesignBadge("节选")
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DetailMetric(count.toString(), "目录项", Modifier.weight(1f))
                    DetailMetric(cached.toString(), "已缓存正文", Modifier.weight(1f))
                    DetailMetric(shelfStatus(book), "阅读状态", Modifier.weight(1f))
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
            if (book.description.isNotBlank()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("关于这本书")
                    Text(book.description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            if (book.metadataOnly) item {
                Notice("当前版本仅收录书目和目录，可查看来源或尝试换源。")
            }
            item {
                DesignRow(R.drawable.ic_design_list, "目录", book.latestChapter.ifBlank { book.chapters.firstOrNull()?.title.orEmpty() }) { section = "toc" }
                HorizontalDivider(color = colors.outlineVariant)
                if (book.remote || book.metadataOnly || book.archiveKey != null) {
                    DesignRow(R.drawable.ic_design_source, "当前书源", book.sourceLabel) { section = "sources" }
                } else DesignRow(R.drawable.ic_design_file, "本地书籍", book.sourceLabel) { section = "provenance" }
                HorizontalDivider(color = colors.outlineVariant)
                DesignRow(R.drawable.ic_design_info, "内容来源", book.provenance.ifBlank { book.sourceLabel }) { section = "provenance" }
                HorizontalDivider(color = colors.outlineVariant)
            }
        }
        SnackbarHost(snackbar)
        HorizontalDivider(color = colors.outlineVariant)
        // 两个按钮的可用条件不同：已在书架时仍可阅读或查目录。
        Row(
            Modifier.fillMaxWidth().background(colors.surface)
                .padding(start = gutter, end = gutter, top = 14.dp, bottom = 25.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val buttonPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            SecondaryButton(
                label = if (inShelf) "已在书架" else "加入书架",
                onClick = { model.restoreShelf(listOf(book.id)) },
                modifier = Modifier.weight(1f),
                enabled = !inShelf && !model.busy,
                contentPadding = buttonPadding,
            )
            PrimaryButton(
                label = if (showCatalog) "查看目录" else if (book.lastOpenedAt == null) "开始阅读" else "继续阅读",
                onClick = {
                    if (showCatalog) section = "toc"
                    else bookRead(book.chapterIndex, book.paragraphIndex, book.characterOffset)
                },
                modifier = Modifier.weight(1.4f),
                enabled = !model.busy,
                contentPadding = buttonPadding,
            )
        }
        when (section) {
            "cache" -> app.justread.ui.reader.CacheRangeDialog(model, book, book.chapterIndex, app.justread.ui.reader.readerTones(file.settings.theme)) { section = null }
            "cleanup" -> app.justread.ui.reader.CacheCleanupDialog(model, book, book.chapterIndex, app.justread.ui.reader.readerTones(file.settings.theme)) { section = null }
            "toc" -> CatalogDialog(book, onDismiss = { section = null }, onSelect = { index ->
                section = null
                bookRead(index, 0, 0)
            })
            "sources" -> DetailSourcesDialog(book, library.catalogVariants[book.id].orEmpty(), model, onDismiss = { section = null },
                onSources = onSources)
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
                val uri = book.url?.let(Uri::parse)?.takeIf { it.scheme in setOf("http", "https") && it.host != null }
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
internal fun DetailMetric(value: String, label: String, modifier: Modifier) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center)
    }
}

/** 目录弹窗；远程预览和已在书架的书共用同一套章节可用性与选择规则。 */
@Composable
internal fun CatalogDialog(book: Book, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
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
private fun DetailSourcesDialog(
    book: Book,
    archive: List<Book>,
    model: LibraryViewModel,
    onDismiss: () -> Unit,
    onSources: () -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val confirm = app.justread.ui.rememberChapterConfirmation()
    if (choosing) {
        ChangeSourceSheet(model, listOf(book.id), onClose = { choosing = false }, singleMode = "book",
            onSwitched = { _, _ -> choosing = false; onDismiss() },
            onManageSources = { onDismiss(); onSources() })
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
