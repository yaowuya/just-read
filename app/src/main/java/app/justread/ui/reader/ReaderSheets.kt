package app.justread.ui.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.data.MarkTarget
import app.justread.domain.Book
import app.justread.domain.ReaderMark
import app.justread.ui.screens.MarkJump
import app.justread.ui.screens.MarkRemoval
import app.justread.ui.screens.NoteRecord
import app.justread.ui.screens.openMark
import app.justread.ui.screens.resolveNoteRecords
import app.justread.ui.screens.unavailableLabel
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderSettings
import app.justread.reader.Anchor
import app.justread.reader.PageSlice
import app.justread.reader.draftKeyFor
import app.justread.reader.quoteAt
import app.justread.source.SearchHit
import app.justread.ui.BookMatch
import app.justread.ui.LibraryViewModel
import app.justread.ui.ReadingAssistant
import app.justread.ui.screens.ReaderSettingsForm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** What the note editor is writing: a new excerpt at a position, or an existing note. */
data class NoteEditorTarget(
    val noteId: String?,
    val chapter: Int,
    val paragraph: Int,
    val offset: Int,
    val quote: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSheets(
    sheet: ReaderSheet?,
    onClose: () -> Unit,
    onSheet: (ReaderSheet?) -> Unit,
    model: LibraryViewModel,
    file: LibraryFile,
    catalog: List<Book>,
    archive: List<Book>,
    book: Book,
    settings: ReaderSettings,
    tones: ReaderTones,
    chapter: Int,
    anchor: Anchor,
    markTarget: MarkTarget?,
    onMarkJump: (MarkJump) -> Unit,
    paragraphs: List<String>,
    pageSlices: List<PageSlice>,
    paged: Boolean,
    chapterTitle: String,
    sourceName: String,
    autoSeconds: Int,
    onAutoSeconds: (Int) -> Unit,
    refreshError: String?,
    failed: FailedChapter?,
    editor: NoteEditorTarget?,
    onEditor: (NoteEditorTarget?) -> Unit,
    onJump: (Int, Anchor, String?) -> Unit,
    onRetryFailed: () -> Unit,
    onRetryRefresh: () -> Unit,
    onRestart: () -> Unit,
    onHideChrome: () -> Unit,
    onBack: () -> Unit,
    onSwitched: (Book, String) -> Unit,
    onOpenVariant: (Book) -> Unit,
) {
    when (sheet) {
        null -> Unit
        ReaderSheet.Toc -> TocSheet(model, book, chapter, settings, tones, onJump = { onJump(it, Anchor(0, 0), null) }, onClose)
        ReaderSheet.Notes -> NotesSheet(
            model = model,
            file = file,
            book = book,
            chapter = chapter,
            anchor = anchor,
            pageSlices = pageSlices,
            paged = paged,
            paragraphs = paragraphs,
            tones = tones,
            onMarkJump = onMarkJump,
            onJump = { note ->
                val index = note.chapterId?.let { id -> book.chapters.indexOfFirst { it.id == id } } ?: note.chapterIndex
                if (index in book.chapters.indices) onJump(index, Anchor(note.paragraphIndex, note.characterOffset), null)
                else model.message = "这条记录的原文章节已变化，请先切回原来的来源。"
            },
            onNew = { target -> onEditor(target); onSheet(ReaderSheet.Editor) },
            onEdit = { note ->
                onEditor(NoteEditorTarget(note.id, note.chapterIndex, note.paragraphIndex, note.characterOffset, note.quote))
                onSheet(ReaderSheet.Editor)
            },
            onClose = onClose,
        )
        ReaderSheet.Editor -> if (editor != null) {
            NoteEditorSheet(
                model = model,
                file = file,
                book = book,
                tones = tones,
                target = editor,
                onClose = { onEditor(null); onClose() },
            )
        }
        ReaderSheet.Typography -> TypographySheet(model, settings, tones, onClose)
        ReaderSheet.Source -> SourceSheet(model, file, catalog, archive, book, tones, chapterTitle, sourceName, onSwitched, onOpenVariant, onClose)
        ReaderSheet.More -> MoreSheet(model, book, chapter, tones, autoSeconds, onAutoSeconds, onClose, onSheet, onHideChrome)
        ReaderSheet.Assistant -> ReadingAssistant(
            model, book, chapter, anchor.paragraph, anchor.offset,
            onDismiss = onClose,
            onOpenReference = { onJump(chapter, anchor, null) },
        )
        ReaderSheet.Search -> SearchSheet(model, book, tones, onPick = { match, query -> onJump(match.chapterIndex, Anchor(match.paragraphIndex, 0), query) }, onClose)
        ReaderSheet.Mark -> if (markTarget != null) MarkDialog(model, markTarget, tones, onClose)
        ReaderSheet.Speak -> SpeakDialog(model, book, chapter, anchor, paragraphs, tones, onClose) { selected ->
            onJump(selected, Anchor(), null)
        }
        ReaderSheet.Help -> HelpDialog(tones, onClose)
        ReaderSheet.Settings -> ReaderSheetFrame(tones, "全部设置", onClose) {
            Column(Modifier.verticalScroll(rememberScrollState())) { ReaderSettingsForm(model) }
        }
        ReaderSheet.RefreshError -> RecoveryDialog(
            tones = tones,
            title = "本章未能重新载入",
            text = refreshError.orEmpty(),
            note = "当前正文、书签和阅读位置已保留。",
            primary = "重试" to onRetryRefresh,
            secondary = listOfNotNull(
                if (book.remote || archive.isNotEmpty()) "换源" to { onSheet(ReaderSheet.Source) } else null,
                "返回阅读" to onClose,
            ),
            onDismiss = onClose,
        )
        ReaderSheet.LoadError -> RecoveryDialog(
            tones = tones,
            title = "这一章暂时还不能阅读",
            text = failed?.let { "${book.chapters.getOrNull(it.jump.chapter)?.title.orEmpty()}\n${it.reason}" }.orEmpty(),
            note = "原有正文与阅读位置已保留。",
            primary = "重试" to onRetryFailed,
            secondary = listOf("换源" to { onSheet(ReaderSheet.Source) }, "返回目录" to { onSheet(ReaderSheet.Toc) }),
            onDismiss = onClose,
        )
        ReaderSheet.Finish -> RecoveryDialog(
            tones = tones,
            title = "已读完《${book.title}》",
            text = "书签和摘记仍留在这里，随时可以回来。",
            note = "",
            primary = "回看笔记" to { onSheet(ReaderSheet.Notes) },
            secondary = listOf("从头再读" to onRestart, "回到书架" to onBack),
            onDismiss = onClose,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSheetFrame(
    tones: ReaderTones,
    title: String,
    onClose: () -> Unit,
    scrollable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tones.panel,
        contentColor = tones.ink,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = tones.line) },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = tones.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "关闭", tint = tones.muted) }
        }
        val scroll = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.navigationBarsPadding().imePadding().then(scroll).padding(horizontal = 20.dp).padding(bottom = 28.dp), content = content)
    }
}

@Composable
private fun fieldColors(tones: ReaderTones) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = tones.ink,
    unfocusedTextColor = tones.ink,
    cursorColor = tones.ink,
    focusedBorderColor = tones.ink,
    unfocusedBorderColor = tones.line,
    focusedLabelColor = tones.muted,
    unfocusedLabelColor = tones.muted,
    focusedPlaceholderColor = tones.muted,
    unfocusedPlaceholderColor = tones.muted,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)

@Composable
private fun Segment(options: List<Pair<String, String>>, selected: String, tones: ReaderTones, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) tones.line else Color.Transparent)
                    .border(1.dp, if (active) tones.ink.copy(alpha = 0.35f) else tones.line, RoundedCornerShape(10.dp))
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (active) tones.ink else tones.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SettingTitle(text: String, tones: ReaderTones) {
    Text(text, color = tones.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 23.dp, bottom = 11.dp))
}

@Composable
private fun SheetRow(
    icon: ImageVector,
    label: String,
    tones: ReaderTones,
    enabled: Boolean = true,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    val tint = if (enabled) tones.ink else tones.muted
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = tones.muted, fontSize = 12.sp)
    }
}

@Composable
private fun RecoveryDialog(
    tones: ReaderTones,
    title: String,
    text: String,
    note: String,
    primary: Pair<String, () -> Unit>,
    secondary: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tones.panel,
        titleContentColor = tones.ink,
        textContentColor = tones.muted,
        title = { Text(title, fontSize = 19.sp, fontWeight = FontWeight.Medium) },
        text = {
            Column {
                if (text.isNotBlank()) Text(text, color = tones.muted, fontSize = 14.sp, lineHeight = 26.sp)
                if (note.isNotBlank()) {
                    Spacer(Modifier.height(9.dp))
                    Text(note, color = tones.muted, fontSize = 12.sp, lineHeight = 20.sp)
                }
                Spacer(Modifier.height(23.dp))
                Button(
                    onClick = primary.second,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
                ) { Text(primary.first) }
                Spacer(Modifier.height(10.dp))
                secondary.forEach { (label, action) ->
                    TextButton(onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                        Text(label, color = tones.ink)
                    }
                }
            }
        },
        confirmButton = {},
    )
}

// --- table of contents ---------------------------------------------------

@Composable
private fun TocSheet(
    model: LibraryViewModel,
    book: Book,
    chapter: Int,
    settings: ReaderSettings,
    tones: ReaderTones,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val descending = settings.tocDescending
    val rows = remember(book.chapters, query, descending) {
        val needle = query.trim()
        val filtered = book.chapters.withIndex().filter { needle.isEmpty() || it.value.title.contains(needle, ignoreCase = true) }
        if (descending) filtered.reversed() else filtered
    }
    val total = maxOf(book.chapters.size, book.tocCount)
    val saved = book.chapters.count { it.cached }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = rows.indexOfFirst { it.index == chapter }.coerceAtLeast(0))
    ReaderSheetFrame(tones, "目录", onClose) {
        Column(Modifier.padding(bottom = 8.dp)) {
            Text(book.title, color = tones.ink, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("$total 项目录 · 已保存 $saved 章正文", color = tones.muted, fontSize = 12.sp)
        }
        if (book.chapters.size < total) {
            Text("当前版本有 ${book.chapters.size} 项目录，阅读进度仍按原版 $total 项计算。", color = tones.muted, fontSize = 12.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索章节") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = tones.muted) },
            colors = fieldColors(tones),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (query.isBlank()) "${rows.size} 章" else "找到 ${rows.size} 章", color = tones.muted, fontSize = 12.sp)
            TextButton(onClick = { model.updateSettings(settings.copy(tocDescending = !descending)) }) {
                Text(if (descending) "倒序" else "正序", color = tones.ink, fontSize = 13.sp)
            }
        }
        if (rows.isEmpty()) {
            Text("没有找到这一章", color = tones.ink, fontSize = 15.sp, modifier = Modifier.padding(vertical = 24.dp))
            Text("换一个短一点的关键词试试。", color = tones.muted, fontSize = 13.sp)
        } else {
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 520.dp)) {
                items(rows, key = { it.index }) { row ->
                    val item = row.value
                    val current = row.index == chapter
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 66.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (current) tones.line else Color.Transparent)
                            .clickable { onJump(row.index) }
                            .padding(horizontal = if (current) 9.dp else 4.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text((row.index + 1).toString().padStart(2, '0'), color = tones.muted, fontSize = 11.sp, modifier = Modifier.width(36.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title.ifBlank { "第 ${row.index + 1} 章" }, color = tones.ink, fontSize = 14.sp, lineHeight = 23.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                when {
                                    item.volume -> "卷"
                                    item.locked -> "付费章节，不会购买或解锁"
                                    item.cached -> "已保存正文"
                                    else -> "尚未保存正文"
                                },
                                color = tones.muted,
                                fontSize = 11.sp,
                            )
                        }
                        if (current) Icon(Icons.Outlined.Check, "当前章节", tint = tones.ink, modifier = Modifier.size(17.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
                }
            }
        }
    }
}

// --- notes, bookmarks and marks ------------------------------------------

@Composable
private fun NotesSheet(
    model: LibraryViewModel,
    file: LibraryFile,
    book: Book,
    chapter: Int,
    anchor: Anchor,
    pageSlices: List<PageSlice>,
    paged: Boolean,
    paragraphs: List<String>,
    tones: ReaderTones,
    onMarkJump: (MarkJump) -> Unit,
    onJump: (Note) -> Unit,
    onNew: (NoteEditorTarget) -> Unit,
    onEdit: (Note) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf("notes") }
    val notes = file.notes.filter { it.bookId == book.id }
    val thoughts = notes.filterNot { it.isBookmark }
    val bookmarks = notes.filter { it.isBookmark }
    val marks = file.marks.filter { it.bookId == book.id }
    val currentBookmark = bookmarks.firstOrNull { note ->
        val sameChapter = note.chapterId?.let { it == book.chapters.getOrNull(chapter)?.id } ?: (note.chapterIndex == chapter)
        if (!sameChapter || (note.sourceId != null && note.sourceId != book.sourceId)) return@firstOrNull false
        if (!paged) {
            note.paragraphIndex == anchor.paragraph && abs(note.characterOffset - anchor.offset) < 28
        } else {
            pageSlices.any { slice ->
                slice.paragraphIndex == note.paragraphIndex && note.characterOffset >= slice.start &&
                    (note.characterOffset < slice.end ||
                        (note.characterOffset == slice.end && slice.end == paragraphs.getOrNull(slice.paragraphIndex)?.length))
            }
        }
    }
    val exportScope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(app.justread.ui.screens.CreateLocalDocument("text/markdown")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exportScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    app.justread.ui.screens.writeDocument(context, uri, exportText(book, notes).toByteArray())
                }.isSuccess
            }
            model.message = if (saved) "笔记与书签已导出。" else "无法写入，请选择其他文件夹。"
        }
    }
    ReaderSheetFrame(tones, "本书笔记", onClose) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(book.title, color = tones.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                if (notes.isEmpty()) model.message = "还没有可以导出的记录"
                else export.launch("只看书_笔记与书签.md")
            }) { Icon(Icons.Outlined.Download, "导出本书笔记与书签", tint = tones.muted) }
        }
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 47.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (currentBookmark != null) tones.line else Color.Transparent)
                    .border(1.dp, tones.line, RoundedCornerShape(10.dp))
                    .clickable {
                        if (currentBookmark != null) {
                            model.deleteNote(currentBookmark.id)
                        } else if (paragraphs.isEmpty()) {
                            model.message = "正文载入后，就可以记住阅读位置。"
                        } else {
                            model.bookmark(book.id, chapter, anchor.paragraph, quoteAt(paragraphs, anchor, 80), anchor.offset)
                        }
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (currentBookmark != null) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null, tint = tones.ink, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (currentBookmark != null) "取消书签" else "加书签", color = tones.ink, fontSize = 14.sp)
            }
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 47.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tones.ink)
                    .clickable {
                        if (paragraphs.isEmpty()) model.message = "正文载入后，才能写摘记。"
                        else onNew(NoteEditorTarget(null, chapter, anchor.paragraph, anchor.offset, quoteAt(paragraphs, anchor, 160)))
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Edit, null, tint = tones.background, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("写摘记", color = tones.background, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
        Segment(
            options = listOf("notes" to "摘记 ${thoughts.size}", "bookmarks" to "书签 ${bookmarks.size}", "marks" to "标注 ${marks.size}"),
            selected = tab,
            tones = tones,
            onSelect = { tab = it },
        )
        Spacer(Modifier.height(21.dp))
        val shown = when (tab) {
            "bookmarks" -> bookmarks
            "marks" -> emptyList()
            else -> thoughts
        }
        if (tab == "marks") {
            MarkList(model, file, book, marks, tones, onMarkJump)
        } else if (shown.isEmpty()) {
            Text(if (tab == "bookmarks") "记住喜欢的那一页" else "把有感触的字句留下", color = tones.ink, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                if (tab == "bookmarks") "在阅读时添加书签，下次直接回到这里。" else "长按正文选择文字，或轻点「写摘记」，留下此刻的想法。",
                color = tones.muted,
                fontSize = 13.sp,
                lineHeight = 22.sp,
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(shown, key = { it.id }) { note ->
                    Column(Modifier.fillMaxWidth().padding(bottom = 21.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(book.title, color = tones.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (!note.isBookmark) {
                                IconButton(onClick = { onEdit(note) }) { Icon(Icons.Outlined.Edit, "编辑摘记", tint = tones.muted, modifier = Modifier.size(18.dp)) }
                            }
                            IconButton(onClick = { model.deleteNote(note.id) }) { Icon(Icons.Outlined.Close, "删除", tint = tones.muted, modifier = Modifier.size(18.dp)) }
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable { onJump(note) },
                        ) {
                            Text(
                                note.quote.ifBlank { "（没有摘录）" },
                                color = tones.ink,
                                fontSize = 16.sp,
                                lineHeight = 30.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .drawBehind { drawRect(tones.line, size = Size(2.dp.toPx(), size.height)) }
                                    .padding(start = 12.dp),
                            )
                            if (note.body.isNotBlank()) {
                                Spacer(Modifier.height(13.dp))
                                Text(note.body, color = tones.ink, fontSize = 14.sp, lineHeight = 25.sp)
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    book.chapters.getOrNull(note.chapterIndex)?.title ?: "原文位置",
                                    color = tones.muted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Text("回到原文", color = tones.muted, fontSize = 10.sp)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

private fun exportText(book: Book, notes: List<Note>): String {
    fun one(note: Note): String {
        val title = book.chapters.getOrNull(note.chapterIndex)?.title.orEmpty()
        val quote = note.quote.replace("\n", "\n> ")
        val thought = if (note.body.isBlank()) "" else "${note.body}\n\n"
        return "## ${book.title}\n\n> $quote\n\n$thought$title\n"
    }
    val thoughts = notes.filterNot { it.isBookmark }.joinToString("\n---\n\n") { one(it) }
    val bookmarks = notes.filter { it.isBookmark }.joinToString("\n---\n\n") { one(it) }
    return "# 只看书 · 笔记与书签\n\n# 摘记\n\n$thoughts\n# 书签\n\n$bookmarks"
}

@Composable
private fun NoteEditorSheet(
    model: LibraryViewModel,
    file: LibraryFile,
    book: Book,
    tones: ReaderTones,
    target: NoteEditorTarget,
    onClose: () -> Unit,
) {
    val key = book.draftKeyFor(target.noteId, target.chapter, target.paragraph, target.offset)
    val existing = remember(key, file.notes) { file.notes.firstOrNull { it.id == target.noteId } }
    val savedDraft = remember(key) { file.noteDrafts[key].orEmpty() }
    var text by remember(key) { mutableStateOf(if (savedDraft.isNotBlank()) savedDraft else existing?.body.orEmpty()) }
    var dirty by remember(key) { mutableStateOf(savedDraft.isNotBlank()) }
    LaunchedEffect(key, text, dirty) {
        if (!dirty) return@LaunchedEffect
        delay(600)
        if (dirty) model.saveNoteDraft(key, text)
    }
    DisposableEffect(key) {
        onDispose {
            // Saving or discarding can close this sheet before another recomposition.
            if (dirty) model.saveNoteDraft(key, text)
        }
    }
    val chapterName = book.chapters.getOrNull(target.chapter)?.title ?: "原文位置"
    ReaderSheetFrame(tones, if (target.noteId == null) "写摘记" else "编辑我的想法", onClose, scrollable = true) {
        Text("${book.title} · $chapterName", color = tones.muted, fontSize = 11.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(13.dp))
        Text(
            target.quote.ifBlank { "（没有摘录）" },
            color = tones.ink,
            fontSize = 16.sp,
            lineHeight = 30.sp,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(0.dp, 8.dp, 8.dp, 0.dp))
                .background(tones.background)
                .drawBehind { drawRect(tones.line, size = Size(2.dp.toPx(), size.height)) }
                .padding(13.dp, 15.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text("我的想法", color = tones.ink, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= 2000) { text = it; dirty = true } },
            supportingText = { Text("${text.length} / 2000", color = tones.muted) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 152.dp),
            placeholder = { Text("此刻想到的，留给下一次阅读……") },
            colors = fieldColors(tones),
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
            val status = when {
                !dirty -> "关闭后可以回来继续写"
                text.isNotBlank() && file.noteDrafts[key] == text -> "草稿已保留"
                else -> "关闭时自动保留草稿"
            }
            Text(status, color = tones.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                model.saveNoteDraft(key, "")
                text = existing?.body.orEmpty()
                dirty = false
            }) { Text("放弃草稿", color = tones.ink, fontSize = 12.sp) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 46.dp)) { Text("稍后再写", color = tones.ink) }
            Button(
                onClick = {
                    val body = text.trim()
                    if (body.isBlank()) {
                        model.message = "写一点想法再保存吧"
                        return@Button
                    }
                    val saved = { dirty = false; onClose() }
                    if (target.noteId == null) {
                        model.addThought(book.id, target.chapter, target.paragraph, target.quote, body, target.offset, key, saved)
                    } else {
                        model.updateNote(target.noteId, body, saved)
                    }
                },
                enabled = text.isNotBlank() && !model.busy,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
            ) { Text(if (target.noteId == null) "保存摘记" else "保存修改") }
        }
    }
}

// --- typography -----------------------------------------------------------

@Composable
private fun TypographySheet(model: LibraryViewModel, settings: ReaderSettings, tones: ReaderTones, onClose: () -> Unit) {
    val context = LocalContext.current
    val face by produceState<android.graphics.Typeface?>(null, settings.serif) {
        value = withContext(Dispatchers.IO) { runCatching { ReaderFonts.load(context, settings.serif) }.getOrNull() }
    }
    fun update(next: ReaderSettings) = model.updateSettings(next.copy(margin = next.margin.coerceIn(12f, 48f)).clamped())
    ReaderSheetFrame(tones, "阅读排版", onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(tones.background)
                    .border(1.dp, tones.line, RoundedCornerShape(11.dp))
                    .padding(vertical = 21.dp, horizontal = 15.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "独上高楼，望尽天涯路。",
                    color = tones.ink,
                    fontSize = settings.fontSize.sp,
                    lineHeight = (settings.fontSize * settings.lineHeight).sp,
                    fontFamily = face?.let { FontFamily(it) },
                )
                Spacer(Modifier.height(10.dp))
                Text("每个人，都有自己的阅读节奏。", color = tones.muted, fontSize = 11.sp, lineHeight = 18.7.sp)
            }
            Spacer(Modifier.height(15.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("字号", color = tones.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(tones.background),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StepIcon("−", settings.fontSize > 16f, tones) { update(settings.copy(fontSize = settings.fontSize - 1f)) }
                    Text(settings.fontSize.toInt().toString(), color = tones.ink, fontSize = 15.sp, modifier = Modifier.width(25.dp))
                    StepIcon("＋", settings.fontSize < 32f, tones) { update(settings.copy(fontSize = settings.fontSize + 1f)) }
                }
            }
            SettingTitle("字体", tones)
            Segment(listOf("serif" to "宋体 · 书页感", "sans" to "黑体 · 清晰"), if (settings.serif) "serif" else "sans", tones) {
                update(settings.copy(serif = it == "serif"))
            }
            SettingTitle("行距", tones)
            Segment(listOf(1.6f to "紧凑", 1.95f to "舒适", 2.25f to "宽松").map { it.first.toString() to it.second }, settings.lineHeight.toString(), tones) {
                update(settings.copy(lineHeight = it.toFloatOrNull() ?: settings.lineHeight))
            }
            SettingTitle("页边距", tones)
            Segment(listOf(18f to "窄", 26f to "标准", 34f to "宽").map { it.first.toString() to it.second }, settings.margin.toString(), tones) {
                update(settings.copy(margin = it.toFloatOrNull() ?: settings.margin))
            }
            SettingTitle("段落间距", tones)
            Segment(listOf(12f to "紧凑", 22f to "标准", 30f to "宽松").map { it.first.toString() to it.second }, settings.paragraphSpacing.toString(), tones) {
                update(settings.copy(paragraphSpacing = it.toFloatOrNull() ?: settings.paragraphSpacing))
            }
            SettingTitle("纸张与光线", tones)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("paper" to "暖纸", "white" to "纯白", "light" to "米白", "sage" to "浅绿", "mist" to "晨雾", "dark" to "夜读").forEach { (key, label) ->
                    val active = settings.theme == key
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 74.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, if (active) tones.ink else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { update(settings.copy(theme = key)) }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(readerTonesFor(key, false).background)
                                .border(1.dp, Color(0xFFA1A293), CircleShape),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(label, color = if (active) tones.ink else tones.muted, fontSize = 11.sp)
                    }
                }
            }
            SettingTitle("阅读方式", tones)
            Segment(listOf("paged" to "左右翻页", "scrolling" to "上下滚动"), settings.flow, tones) {
                update(settings.copy(flow = it))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("翻页后自动收起工具", color = tones.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.autoHideTools,
                    onCheckedChange = { update(settings.copy(autoHideTools = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = tones.ink, checkedThumbColor = tones.background),
                )
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("正文加粗", color = tones.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.boldText,
                    onCheckedChange = { update(settings.copy(boldText = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = tones.ink, checkedThumbColor = tones.background),
                )
            }
            Text("阅读亮度 ${settings.brightness.toInt()}%，不改变系统亮度", color = tones.ink, fontSize = 14.sp)
            Slider(
                value = settings.brightness,
                onValueChange = { update(settings.copy(brightness = it)) },
                valueRange = 65f..100f,
            )
            TextButton(
                onClick = {
                    update(
                        settings.copy(
                            theme = "paper",
                            flow = "paged",
                            fontSize = ReaderSettings.DEFAULT_FONT,
                            lineHeight = ReaderSettings.DEFAULT_LINE,
                            paragraphSpacing = 20f,
                            margin = 26f,
                            serif = true,
                            boldText = false,
                            autoHideTools = true,
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 21.dp).heightIn(min = 44.dp),
            ) { Text("恢复默认排版", color = tones.muted, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun StepIcon(label: String, enabled: Boolean, tones: ReaderTones, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) tones.ink else tones.muted.copy(alpha = 0.45f), fontSize = 22.sp)
    }
}

// --- source switch --------------------------------------------------------

private val titleSeparators = Regex("[\\s\\p{P}\\p{S}]")
private fun titleKey(value: String): String = value.replace(titleSeparators, "").lowercase()

@Composable
private fun SourceSheet(
    model: LibraryViewModel,
    file: LibraryFile,
    catalog: List<Book>,
    archive: List<Book>,
    book: Book,
    tones: ReaderTones,
    chapterTitle: String,
    sourceName: String,
    onSwitched: (Book, String) -> Unit,
    onOpenVariant: (Book) -> Unit,
    onClose: () -> Unit,
) {
    var mode by remember { mutableStateOf("book") }
    var choosing by remember { mutableStateOf(false) }
    if (choosing) {
        app.justread.ui.screens.ChangeSourceSheet(model, listOf(book.id), onClose = { choosing = false },
            singleMode = mode, onSwitched = { updated, selectedMode -> choosing = false; onSwitched(updated, selectedMode) })
        return
    }
    var importing by remember { mutableStateOf(false) }
    if (importing) {
        app.justread.ui.screens.SourceImportSheet(model) { importing = false }
        return
    }
    val switched by rememberUpdatedState(onSwitched)
    val confirm = app.justread.ui.rememberChapterConfirmation()
    val title = remember(book.title) { titleKey(book.title) }
    val author = remember(book.author) { titleKey(book.author) }
    val variants = remember(file.books, catalog, book.id, title, author) {
        (file.books.asSequence() + catalog.asSequence()).filter {
            it.id != book.id && it.chapters.isNotEmpty() && titleKey(it.title) == title && titleKey(it.author) == author
        }.distinctBy { it.id }.toList()
    }
    fun switchTo(hit: SearchHit) {
        val selectedMode = mode
        model.switchSource(book.id, hit, selectedMode, confirm) { updated -> switched(updated, selectedMode) }
    }
    ReaderSheetFrame(tones, "切换书源", onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(book.title, color = tones.ink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(book.author, color = tones.muted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text("当前：$sourceName · $chapterTitle", color = tones.muted, fontSize = 12.sp, lineHeight = 20.sp)
            if (archive.isNotEmpty()) {
                SettingTitle("本机归档 · 按章名切换整本", tones)
                archive.forEach { variant ->
                    val current = variant.archiveKey?.let { it == book.archiveKey } ?: (variant.sourceLabel == book.sourceLabel)
                    val saved = variant.chapters.count { it.cached }
                    val readable = !variant.metadataOnly && saved > 0
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(variant.sourceLabel, color = tones.ink, fontSize = 14.sp)
                            val status = if (readable) "已保存 $saved 章正文" else "仅目录"
                            Text("${variant.chapters.size} 项目录 · $status", color = tones.muted, fontSize = 12.sp)
                        }
                        when {
                            current -> Text("当前来源", color = tones.muted, fontSize = 12.sp)
                            readable -> TextButton(
                                onClick = { model.switchArchive(book.id, variant.id, confirm) { updated -> switched(updated, "book") } },
                                enabled = !model.busy,
                            ) { Text("切换归档", color = tones.ink) }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
                }
            }
            if (book.remote || archive.isNotEmpty() || variants.any { it.remote }) {
                SettingTitle("在线换源方式", tones)
                val options = listOfNotNull("book" to "整本", if (book.remote) "chapter" to "本章" else null, "copy" to "副本")
                Segment(options, mode, tones) { mode = it }
                Spacer(Modifier.height(8.dp))
                Text(
                    when (mode) {
                        "chapter" -> "只把当前章换成新来源的对应章，其余章节不变。"
                        "copy" -> "另存为一本新书，原书的正文、笔记和位置都不变。"
                        else -> "替换整本目录并按章名重新定位，笔记和书签留在原书。"
                    },
                    color = tones.muted,
                    fontSize = 12.sp,
                    lineHeight = 20.sp,
                )
            }
            if (model.busy) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 1.7.dp, color = tones.muted)
                    Spacer(Modifier.width(10.dp))
                    Text("正在处理，当前正文保持不变。", color = tones.muted, fontSize = 12.sp)
                }
            }
            if (variants.isEmpty()) {
                if (archive.isEmpty()) Text("本机没有同一本书的其他版本。", color = tones.muted, fontSize = 13.sp, lineHeight = 22.sp)
            } else {
                SettingTitle("本机已有的同名书", tones)
                variants.forEach { variant ->
                    val source = file.sources.find { it.url == variant.sourceId }
                    val label = when {
                        !variant.remote -> variant.sourceLabel.ifBlank { "本地书籍" }
                        source != null -> source.name
                        variant.sourceLabel.isNotBlank() -> variant.sourceLabel
                        else -> "未选择书源"
                    }
                    val same = variant.sourceId != null && variant.sourceId == book.sourceId
                    val inShelf = file.books.any { it.id == variant.id }
                    val switchable = variant.remote && !variant.url.isNullOrBlank() && source?.enabled == true && !same
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = tones.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Text(
                                when {
                                    same -> "当前来源"
                                    variant.chapters.isEmpty() -> "仅书目"
                                    else -> "${variant.chapters.size} 章 · 已保存 ${variant.chapters.count { it.cached }} 章"
                                },
                                color = tones.muted,
                                fontSize = 12.sp,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (switchable) {
                                Button(
                                    onClick = {
                                        val hit = SearchHit(
                                            sourceUrl = variant.sourceId.orEmpty(),
                                            sourceName = label,
                                            name = variant.title,
                                            author = variant.author,
                                            bookUrl = variant.url.orEmpty(),
                                        )
                                        switchTo(hit)
                                    },
                                    enabled = !model.busy,
                                    modifier = Modifier.heightIn(min = 44.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
                                ) { Text("换到这个来源") }
                            } else if (!same) {
                                Button(
                                    onClick = {
                                        if (inShelf) onOpenVariant(variant) else model.addCatalog(variant.id) { added -> onOpenVariant(added) }
                                    },
                                    enabled = !model.busy,
                                    modifier = Modifier.heightIn(min = 44.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
                                ) { Text("打开这个版本") }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
                }
            }
            if (!book.remote && archive.isEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("本地书籍无需换源。需要更新正文时，可以重新导入文件。", color = tones.muted, fontSize = 13.sp, lineHeight = 22.sp)
            } else {
                Button(onClick = { choosing = true }, enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
                ) { Text("选择书源与换源选项") }
            }
            TextButton(onClick = { importing = true }) { Text("导入书源", color = tones.ink) }
        }
    }
}

// --- more, search, mark, speech, help ------------------------------------

@Composable
private fun MoreSheet(
    model: LibraryViewModel,
    book: Book,
    chapter: Int,
    tones: ReaderTones,
    autoSeconds: Int,
    onAutoSeconds: (Int) -> Unit,
    onClose: () -> Unit,
    onSheet: (ReaderSheet?) -> Unit,
    onHideChrome: () -> Unit,
) {
    ReaderSheetFrame(tones, "阅读选项", onClose, scrollable = true) {
        SheetRow(Icons.Outlined.Search, "书内查找", tones) { onClose(); onSheet(ReaderSheet.Search) }
        SheetRow(Icons.Outlined.AutoStories, "本地阅读助手", tones) { onSheet(ReaderSheet.Assistant) }
        SheetRow(Icons.Outlined.VolumeUp, "听书 · 朗读本章", tones) { onClose(); onSheet(ReaderSheet.Speak) }
        SheetRow(Icons.Outlined.BorderColor, "标注这段", tones) { onClose(); onSheet(ReaderSheet.Mark) }
        SheetRow(
            Icons.Outlined.Timer,
            "自动翻页",
            tones,
            trailing = if (autoSeconds == 0) "已关闭" else "$autoSeconds 秒",
        ) { onAutoSeconds(when (autoSeconds) { 0 -> 5; 5 -> 10; 10 -> 20; else -> 0 }) }
        if (app.justread.reader.ChapterCache.available(book)) {
            var cleanup by remember(book.id, chapter) { mutableStateOf<Boolean?>(null) }
            SheetRow(Icons.Outlined.Download, "缓存章节", tones) { cleanup = false }
            SheetRow(Icons.Outlined.DeleteSweep, "清理章节缓存", tones) { cleanup = true }
            when (cleanup) {
                false -> CacheRangeDialog(model, book, chapter, tones) { cleanup = null }
                true -> CacheCleanupDialog(model, book, chapter, tones) { cleanup = null }
                null -> Unit
            }
        }
        SheetRow(Icons.Outlined.Settings, "全部设置", tones) { onClose(); onSheet(ReaderSheet.Settings) }
        SheetRow(Icons.Outlined.Info, "阅读操作说明", tones) { onClose(); onSheet(ReaderSheet.Help) }
        SheetRow(Icons.Outlined.Close, "收起阅读工具", tones) { onClose(); onHideChrome() }
    }
}

@Composable
private fun SearchSheet(model: LibraryViewModel, book: Book, tones: ReaderTones, onPick: (BookMatch, String) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<BookMatch>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun search() {
        val needle = query.trim()
        if (needle.isEmpty() || searching) return
        searching = true
        finished = false
        matches = emptyList()
        scope.launch {
            try {
                matches = model.searchInBook(book, needle)
                finished = true
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                model.message = error.message ?: "书内查找没有完成。"
            } finally {
                searching = false
            }
        }
    }
    ReaderSheetFrame(tones, "书内查找", onClose) {
        Text("只搜索已经在本机的章节，不会为了查找去下载。", color = tones.muted, fontSize = 12.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            readOnly = searching,
            onValueChange = { query = it; matches = emptyList(); finished = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("要查找的文字") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = tones.muted) },
            colors = fieldColors(tones),
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { search() },
            enabled = query.isNotBlank() && !searching,
            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
        ) { Text(if (searching) "查找中…" else "查找") }
        Spacer(Modifier.height(12.dp))
        if (finished && matches.isEmpty()) {
            Text("还没有命中。", color = tones.muted, fontSize = 13.sp)
        } else if (matches.isNotEmpty()) {
            Text("找到 ${matches.size} 处", color = tones.muted, fontSize = 12.sp)
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(matches.size) { index ->
                    val match = matches[index]
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { onPick(match, query.trim()) }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(match.chapterTitle, color = tones.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(match.snippet, color = tones.ink, fontSize = 14.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
                }
            }
        }
    }
}

@Composable
private fun MarkList(
    model: LibraryViewModel, file: LibraryFile, book: Book, marks: List<ReaderMark>,
    tones: ReaderTones, onJump: (MarkJump) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val removal = remember { MarkRemoval() }
    var filter by remember { mutableStateOf("all") }
    var rows by remember(marks, book.chapters, book.sourceId, file.settings.cleanText, file.textRules) {
        mutableStateOf<List<NoteRecord>?>(null)
    }
    LaunchedEffect(marks, book.chapters, book.sourceId, file.settings.cleanText, file.textRules) {
        rows = withContext(Dispatchers.Default) {
            resolveNoteRecords(file.copy(notes = emptyList(), marks = marks), book.id, model::paragraphs)
        }
    }
    removal.Controls(model)
    if (marks.isEmpty()) {
        Text("长按选择文字进行标注，或从「更多」标注整段。", color = tones.muted, fontSize = 14.sp)
        return
    }
    Segment(listOf("all" to "全部", "active" to "可跳转", "stale" to "已失效"), filter, tones) { filter = it }
    val visible = rows.orEmpty().filter { filter == "all" || (it.chapterIndex != null) == (filter == "active") }
    if (visible.isEmpty()) {
        Text(if (rows == null) "正在核对原文…" else "没有符合筛选的标注。", color = tones.muted, fontSize = 13.sp)
    }
    LazyColumn(Modifier.heightIn(max = 400.dp)) {
        items(visible, key = { it.note.id }) { row ->
            val mark = requireNotNull(row.mark)
            val chapter = row.chapterIndex?.let { book.chapters.getOrNull(it) }
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(markTint(mark.color)))
                    Spacer(Modifier.width(10.dp))
                    Text(chapter?.title ?: "已失效 · ${mark.unavailableLabel(book)}", color = tones.muted,
                        fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(row.quote, color = tones.ink, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (mark.note.isNotBlank()) Text(mark.note, color = tones.muted, fontSize = 13.sp)
                Row {
                    TextButton(enabled = chapter != null, onClick = { scope.launch { model.openMark(mark, onJump) } }) {
                        Text("回到原文", color = if (chapter == null) tones.muted.copy(alpha = 0.5f) else tones.ink)
                    }
                    TextButton(enabled = !model.busy, onClick = { removal.pending = mark }) { Text("删除", color = tones.muted) }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
        }
    }
}

@Composable
private fun MarkDialog(model: LibraryViewModel, target: MarkTarget, tones: ReaderTones, onClose: () -> Unit) {
    val existing = target.existing
    var color by remember(target) { mutableStateOf(existing?.color ?: "amber") }
    var note by remember(target) { mutableStateOf(existing?.note.orEmpty()) }
    val removal = remember(target) { MarkRemoval() }
    val title = if (target.selectedText == null) "段落标注" else "选中文字标注"
    ReaderSheetFrame(tones, title, onClose, scrollable = true) {
        removal.Controls(model, onClose)
        if (removal.removed != null) return@ReaderSheetFrame
        Text((target.selectedText ?: target.raw).take(1200), maxLines = 5, overflow = TextOverflow.Ellipsis,
            color = tones.ink, modifier = Modifier.fillMaxWidth().background(markTint(color).copy(alpha = 0.25f)).padding(12.dp))
        Spacer(Modifier.height(12.dp))
        Segment(listOf("amber" to "琥珀", "mint" to "薄荷", "blue" to "浅蓝"), color, tones) { color = it }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = note, onValueChange = { if (ReaderMark.validNote(it)) note = it },
            label = { Text("备注（可选）") }, maxLines = 3, enabled = !model.busy,
            supportingText = { Text("${note.codePointCount(0, note.length)} / ${ReaderMark.MAX_CHARACTERS}", color = tones.muted) },
            modifier = Modifier.fillMaxWidth(), colors = fieldColors(tones),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (existing != null) {
                TextButton(enabled = !model.busy, onClick = { removal.pending = existing }) { Text("删除标注", color = tones.muted) }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("取消", color = tones.muted) }
            Button(enabled = !model.busy, onClick = { model.addMark(target, color, note, onClose) },
                colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background)) {
                Text("保存标注")
            }
        }
    }
}

@Composable
private fun HelpDialog(tones: ReaderTones, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = tones.panel,
        titleContentColor = tones.ink,
        textContentColor = tones.muted,
        title = { Text("把注意力留给文字") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(
                    "轻点页面中间，同时呼出或收起上下工具。",
                    "轻点左右两侧，或左右滑动翻页；也可以使用键盘方向键。",
                    "长按选择文字，可以复制或写摘记。字号、边距和主题都在「排版」里。",
                    "阅读进度按整本目录与章内位置计算；刷新会重新载入当前章节，失败时正文和位置都会保留。",
                ).forEach { line -> Text(line, color = tones.muted, fontSize = 14.sp, lineHeight = 26.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("知道了", color = tones.ink) } },
    )
}
