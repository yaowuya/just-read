package app.justread.ui.reader

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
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
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.ReadingAssistant
import app.justread.ui.screens.ReaderSettingsForm
import app.justread.ui.theme.FieldRadius
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.SegmentOptionRadius
import app.justread.ui.theme.SegmentRadius
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.SheetTitleStyle
import app.justread.ui.theme.SourceCardRadius
import app.justread.ui.theme.designColors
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

/** 在纸色对应的主题内呈现当前弹层，将关闭、跳转和换源交给阅读会话。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSheets(
    sheet: ReaderSheet?,
    onClose: () -> Unit,
    onSheet: (ReaderSheet?) -> Unit,
    model: LibraryViewModel,
    file: LibraryFile,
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
    onFinish: () -> Unit,
    onHideChrome: () -> Unit,
    onBack: () -> Unit,
    onSwitched: (Book, String) -> Unit,
    onOpenVariant: (Book) -> Unit,
    onManageSources: () -> Unit,
) = ReaderSheetTheme(tones.key) {
    when (sheet) {
        null -> Unit
        ReaderSheet.Toc -> TocSheet(model, book, chapter, settings, onJump = { onJump(it, Anchor(0, 0), null) }, onClose)
        ReaderSheet.Notes -> NotesSheet(
            model = model,
            file = file,
            book = book,
            chapter = chapter,
            anchor = anchor,
            pageSlices = pageSlices,
            paged = paged,
            paragraphs = paragraphs,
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
                target = editor,
                onClose = { onEditor(null); onClose() },
            )
        }
        ReaderSheet.Typography -> TypographySheet(model, settings, tones, onClose)
        ReaderSheet.Source -> SourceSheet(
            model, file, archive, book, chapterTitle, sourceName, onSwitched, onOpenVariant, onManageSources, onClose,
        )
        ReaderSheet.More -> MoreSheet(model, book, chapter, tones, autoSeconds, onAutoSeconds, onClose, onSheet, onFinish, onHideChrome)
        ReaderSheet.Assistant -> ReadingAssistant(
            model, book, chapter, anchor.paragraph, anchor.offset,
            onDismiss = onClose,
            onOpenReference = { onJump(chapter, anchor, null) },
        )
        ReaderSheet.Search -> SearchSheet(model, book, onPick = { match, query -> onJump(match.chapterIndex, Anchor(match.paragraphIndex, 0), query) }, onClose)
        ReaderSheet.Mark -> if (markTarget != null) MarkDialog(model, markTarget, onClose)
        ReaderSheet.Speak -> {
            // 听书对话框通过 tones 接收显式颜色，默认控件则读取同一套弹层主题。
            val colors = MaterialTheme.colorScheme
            val dialogTones = tones.copy(panel = colors.surface, ink = colors.onSurface, muted = colors.onSurfaceVariant)
            SpeakDialog(model, book, chapter, anchor, paragraphs, dialogTones, onClose) { selected ->
                onJump(selected, Anchor(), null)
            }
        }
        ReaderSheet.Help -> HelpDialog(onClose)
        ReaderSheet.Settings -> ReaderSheetFrame("全部设置", onClose) {
            Column(Modifier.verticalScroll(rememberScrollState())) { ReaderSettingsForm(model) }
        }
        ReaderSheet.RefreshError -> RecoveryDialog(
            title = "本章未能重新载入",
            text = refreshError.orEmpty(),
            note = "当前正文、书签和阅读位置已保留。",
            primary = "重试" to onRetryRefresh,
            secondary = listOfNotNull(
                if (book.remote || book.archiveKey != null) "换源" to { onSheet(ReaderSheet.Source) } else null,
                "返回阅读" to onClose,
            ),
            onDismiss = onClose,
        )
        ReaderSheet.LoadError -> RecoveryDialog(
            title = "这一章暂时还不能阅读",
            text = failed?.let { "${book.chapters.getOrNull(it.jump.chapter)?.title.orEmpty()}\n${it.reason}" }.orEmpty(),
            note = "原有正文与阅读位置已保留。",
            primary = "重试" to onRetryFailed,
            secondary = listOf("换源" to { onSheet(ReaderSheet.Source) }, "返回目录" to { onSheet(ReaderSheet.Toc) }),
            onDismiss = onClose,
        )
        ReaderSheet.Finish -> RecoveryDialog(
            title = "已读完《${book.title}》",
            text = "书签和摘记仍留在这里，随时可以回来。",
            note = "",
            primary = "回看笔记" to { onSheet(ReaderSheet.Notes) },
            secondary = listOf("从头再读" to onRestart, "回到书架" to onBack),
            onDismiss = onClose,
        )
    }
}

private val readerControlShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSheetFrame(
    title: String,
    onClose: () -> Unit,
    scrollable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val titleStyle = if (LocalNarrowLayout.current) SheetTitleStyle.copy(fontSize = 19.sp) else SheetTitleStyle
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius),
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = titleStyle, modifier = Modifier.weight(1f))
            Box(Modifier.background(colors.surfaceVariant, RoundedCornerShape(12.dp))) {
                IconAction(R.drawable.ic_design_close, "关闭", colors.onSurfaceVariant, onClose)
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Spacer(Modifier.height(12.dp))
        val scroll = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.navigationBarsPadding().imePadding().then(scroll).padding(horizontal = 20.dp).padding(bottom = 28.dp), content = content)
    }
}

@Composable
private fun fieldColors(container: Color = MaterialTheme.colorScheme.surfaceVariant) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedContainerColor = container,
    unfocusedContainerColor = container,
)

@Composable
private fun Segment(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val groupShape = RoundedCornerShape(SegmentRadius)
    val optionShape = RoundedCornerShape(SegmentOptionRadius)
    Row(
        Modifier.fillMaxWidth()
            .background(colors.surfaceVariant, groupShape)
            .border(1.dp, colors.outlineVariant, groupShape)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .clip(optionShape)
                    .background(if (active) colors.secondaryContainer else Color.Transparent)
                    .border(1.dp, if (active) colors.primary.copy(alpha = 0.17f) else Color.Transparent, optionShape)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(value) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (active) colors.primary else colors.onSurface,
                    fontWeight = if (active) FontWeight(650) else FontWeight.Normal,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SettingTitle(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 23.dp, bottom = 11.dp))
}

@Composable
private fun SheetRow(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (enabled) colors.onSurface else colors.onSurfaceVariant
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
        if (trailing != null) Text(trailing, color = colors.onSurfaceVariant, fontSize = 12.sp)
    }
}

@Composable
private fun RecoveryDialog(
    title: String,
    text: String,
    note: String,
    primary: Pair<String, () -> Unit>,
    secondary: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurfaceVariant,
        title = { Text(title, fontSize = 19.sp, fontWeight = FontWeight.Medium) },
        text = {
            Column {
                if (text.isNotBlank()) Text(text, fontSize = 14.sp, lineHeight = 26.sp)
                if (note.isNotBlank()) {
                    Spacer(Modifier.height(9.dp))
                    Text(note, fontSize = 12.sp, lineHeight = 20.sp)
                }
                Spacer(Modifier.height(23.dp))
                Button(
                    onClick = primary.second,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    shape = readerControlShape,
                ) { Text(primary.first) }
                Spacer(Modifier.height(10.dp))
                secondary.forEach { (label, action) ->
                    TextButton(onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                        Text(label)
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
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rowShape = RoundedCornerShape(FieldRadius)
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
    ReaderSheetFrame("目录", onClose) {
        Column(Modifier.padding(bottom = 8.dp)) {
            Text(book.title, fontSize = 18.sp, fontWeight = FontWeight(650))
            Spacer(Modifier.height(6.dp))
            Text("$total 项目录 · 已保存 $saved 章正文", color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
        if (book.chapters.size < total) {
            Text("当前版本有 ${book.chapters.size} 项目录，阅读进度仍按原版 $total 项计算。", color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索章节") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = colors.onSurfaceVariant) },
            shape = readerControlShape,
            colors = fieldColors(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (query.isBlank()) "${rows.size} 章" else "找到 ${rows.size} 章", color = colors.onSurfaceVariant, fontSize = 12.sp)
            TextButton(onClick = { model.updateSettings(settings.copy(tocDescending = !descending)) }) {
                Text(if (descending) "倒序" else "正序", fontSize = 13.sp)
            }
        }
        if (rows.isEmpty()) {
            Text("没有找到这一章", fontSize = 15.sp, modifier = Modifier.padding(vertical = 24.dp))
            Text("换一个短一点的关键词试试。", color = colors.onSurfaceVariant, fontSize = 13.sp)
        } else {
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 520.dp)) {
                items(rows, key = { it.index }) { row ->
                    val item = row.value
                    val current = row.index == chapter
                    val decoration = if (current) {
                        Modifier.background(colors.secondaryContainer)
                            .border(1.dp, colors.primary.copy(alpha = 0.22f).compositeOver(colors.outlineVariant), rowShape)
                            .drawBehind { drawRect(colors.primary, size = Size(3.dp.toPx(), size.height)) }
                    } else Modifier
                    val titleColor = if (current) colors.primary else colors.onSurface
                    val detailColor = if (current) colors.primary else colors.onSurfaceVariant
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp)
                            .clip(rowShape)
                            .then(decoration)
                            .selectable(selected = current, role = Role.Button, onClick = { onJump(row.index) })
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text((row.index + 1).toString().padStart(2, '0'), color = detailColor, fontSize = 12.sp, modifier = Modifier.width(36.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title.ifBlank { "第 ${row.index + 1} 章" },
                                color = titleColor,
                                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 14.sp,
                                lineHeight = 23.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                when {
                                    item.volume -> "卷"
                                    item.locked -> "付费章节，不会购买或解锁"
                                    item.cached -> "已保存正文"
                                    else -> "尚未保存正文"
                                },
                                color = detailColor,
                                fontSize = 11.sp,
                            )
                        }
                        if (current) Icon(Icons.Outlined.Check, "当前章节", tint = colors.primary, modifier = Modifier.size(17.dp))
                    }
                    if (!current) HorizontalDivider(color = colors.outlineVariant)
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
    onMarkJump: (MarkJump) -> Unit,
    onJump: (Note) -> Unit,
    onNew: (NoteEditorTarget) -> Unit,
    onEdit: (Note) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(SourceCardRadius)
    val excerptLine = colors.primary.copy(alpha = 0.3f).compositeOver(colors.outlineVariant)
    val context = LocalContext.current
    var tab by remember { mutableStateOf("notes") }
    val notes = file.notes.filter { it.bookId == book.id }
    val thoughts = notes.filterNot { it.isBookmark }
    val bookmarks = notes.filter { it.isBookmark }
    val marks = file.marks.filter { it.bookId == book.id }
    val currentBookmark = bookmarks.firstOrNull { note ->
        val chapterMeta = book.chapters.getOrNull(chapter)
        val sameChapter = note.chapterId?.let { it == chapterMeta?.id } ?: (note.chapterIndex == chapter)
        if (!sameChapter || (note.sourceId != null && note.sourceId != chapterMeta?.sourceOf(book))) return@firstOrNull false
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
    ReaderSheetFrame("本书笔记", onClose) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(book.title, color = colors.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.weight(1f))
            IconButton(
                onClick = {
                    if (notes.isEmpty()) model.message = "还没有可以导出的记录"
                    else export.launch("只看书_笔记与书签.md")
                },
                modifier = Modifier.background(colors.secondaryContainer, RoundedCornerShape(12.dp)),
            ) { Icon(Icons.Outlined.Download, "导出本书笔记与书签", tint = colors.primary) }
        }
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val bookmarked = currentBookmark != null
            val bookmarkBorder = if (bookmarked) colors.primary.copy(alpha = 0.25f).compositeOver(colors.outlineVariant) else colors.outlineVariant
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(readerControlShape)
                    .background(if (bookmarked) colors.secondaryContainer else colors.surfaceVariant)
                    .border(1.dp, bookmarkBorder, readerControlShape)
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
                Icon(if (bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (bookmarked) "取消书签" else "加书签", color = colors.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(readerControlShape)
                    .background(colors.primary)
                    .clickable {
                        if (paragraphs.isEmpty()) model.message = "正文载入后，才能写摘记。"
                        else onNew(NoteEditorTarget(null, chapter, anchor.paragraph, anchor.offset, quoteAt(paragraphs, anchor, 160)))
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Edit, null, tint = colors.onPrimary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("写摘记", color = colors.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(24.dp))
        Segment(
            options = listOf("notes" to "摘记 ${thoughts.size}", "bookmarks" to "书签 ${bookmarks.size}", "marks" to "标注 ${marks.size}"),
            selected = tab,
            onSelect = { tab = it },
        )
        Spacer(Modifier.height(21.dp))
        val shown = when (tab) {
            "bookmarks" -> bookmarks
            "marks" -> emptyList()
            else -> thoughts
        }
        if (tab == "marks") {
            MarkList(model, file, book, marks, onMarkJump)
        } else if (shown.isEmpty()) {
            Text(if (tab == "bookmarks") "记住喜欢的那一页" else "把有感触的字句留下", fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                if (tab == "bookmarks") "在阅读时添加书签，下次直接回到这里。" else "长按正文选择文字，或轻点「写摘记」，留下此刻的想法。",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 22.sp,
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(shown, key = { it.id }) { note ->
                    Column(
                        Modifier.fillMaxWidth()
                            .background(colors.surface, cardShape)
                            .border(1.dp, colors.outlineVariant, cardShape)
                            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 17.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(book.title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (!note.isBookmark) {
                                IconButton(onClick = { onEdit(note) }) { Icon(Icons.Outlined.Edit, "编辑摘记", tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                            }
                            IconButton(onClick = { model.deleteNote(note.id) }) { Icon(Icons.Outlined.Close, "删除", tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable { onJump(note) },
                        ) {
                            Text(
                                note.quote.ifBlank { "（没有摘录）" },
                                fontSize = 16.sp,
                                lineHeight = 30.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .drawBehind { drawRect(excerptLine, size = Size(3.dp.toPx(), size.height)) }
                                    .padding(start = 12.dp),
                            )
                            if (note.body.isNotBlank()) {
                                Spacer(Modifier.height(13.dp))
                                Text(note.body, fontSize = 14.sp, lineHeight = 25.sp)
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    book.chapters.getOrNull(note.chapterIndex)?.title ?: "原文位置",
                                    color = colors.onSurfaceVariant,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Text("回到原文", color = colors.primary, fontSize = 10.sp)
                            }
                        }
                    }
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
    target: NoteEditorTarget,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val excerptLine = colors.primary.copy(alpha = 0.35f).compositeOver(colors.outlineVariant)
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
    ReaderSheetFrame(if (target.noteId == null) "写摘记" else "编辑我的想法", onClose, scrollable = true) {
        Text("${book.title} · $chapterName", color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(13.dp))
        Text(
            target.quote.ifBlank { "（没有摘录）" },
            fontSize = 16.sp,
            lineHeight = 30.sp,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(0.dp, 14.dp, 14.dp, 0.dp))
                .background(colors.primary.copy(alpha = 0.04f).compositeOver(colors.surfaceVariant))
                .drawBehind { drawRect(excerptLine, size = Size(3.dp.toPx(), size.height)) }
                .padding(13.dp, 15.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text("我的想法", fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= 2000) { text = it; dirty = true } },
            supportingText = { Text("${text.length} / 2000", color = colors.onSurfaceVariant) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 152.dp),
            placeholder = { Text("此刻想到的，留给下一次阅读……") },
            shape = readerControlShape,
            colors = fieldColors(colors.surface),
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
            val status = when {
                !dirty -> "关闭后可以回来继续写"
                text.isNotBlank() && file.noteDrafts[key] == text -> "草稿已保留"
                else -> "关闭时自动保留草稿"
            }
            Text(status, color = colors.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                model.saveNoteDraft(key, "")
                text = existing?.body.orEmpty()
                dirty = false
            }) { Text("放弃草稿", color = colors.onSurfaceVariant, fontSize = 12.sp) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(
                onClick = onClose,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp).background(colors.surfaceVariant, readerControlShape),
                shape = readerControlShape,
            ) { Text("稍后再写") }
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
                shape = readerControlShape,
            ) { Text(if (target.noteId == null) "保存摘记" else "保存修改") }
        }
    }
}

// --- typography -----------------------------------------------------------

@Composable
private fun TypographySheet(model: LibraryViewModel, settings: ReaderSettings, tones: ReaderTones, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val previewShape = RoundedCornerShape(16.dp)
    // 预览沿用正文纸色，reader.css 仅为部分纸色另设边线或提示字色。
    val previewLine = if (tones.key == "paper") Color(0xFFE3D8C0) else tones.line
    val previewCaption = when (tones.key) {
        "light" -> Color(0xFF65738A)
        "sage" -> Color(0xFF5E6B59)
        else -> tones.muted
    }
    val context = LocalContext.current
    val face by produceState<android.graphics.Typeface?>(null, settings.serif) {
        value = withContext(Dispatchers.IO) { runCatching { ReaderFonts.load(context, settings.serif) }.getOrNull() }
    }
    fun update(next: ReaderSettings) = model.updateSettings(next.copy(margin = next.margin.coerceIn(12f, 48f)).clamped())
    ReaderSheetFrame("阅读排版", onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(tones.background, previewShape)
                    .border(1.dp, previewLine, previewShape)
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
                Text("每个人，都有自己的阅读节奏。", color = previewCaption, fontSize = 11.sp, lineHeight = 18.7.sp)
            }
            Spacer(Modifier.height(15.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("字号", fontSize = 14.sp, modifier = Modifier.weight(1f))
                Row(
                    Modifier.background(colors.surfaceVariant, readerControlShape)
                        .border(1.dp, colors.outlineVariant, readerControlShape)
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StepIcon("−", settings.fontSize > 16f) { update(settings.copy(fontSize = settings.fontSize - 1f)) }
                    Text(settings.fontSize.toInt().toString(), color = colors.primary, fontSize = 15.sp, modifier = Modifier.width(25.dp))
                    StepIcon("＋", settings.fontSize < 32f) { update(settings.copy(fontSize = settings.fontSize + 1f)) }
                }
            }
            SettingTitle("字体")
            Segment(listOf("serif" to "宋体 · 书页感", "sans" to "黑体 · 清晰"), if (settings.serif) "serif" else "sans") {
                update(settings.copy(serif = it == "serif"))
            }
            SettingTitle("行距")
            Segment(listOf(1.6f to "紧凑", 1.95f to "舒适", 2.25f to "宽松").map { it.first.toString() to it.second }, settings.lineHeight.toString()) {
                update(settings.copy(lineHeight = it.toFloatOrNull() ?: settings.lineHeight))
            }
            SettingTitle("页边距")
            Segment(listOf(18f to "窄", 26f to "标准", 34f to "宽").map { it.first.toString() to it.second }, settings.margin.toString()) {
                update(settings.copy(margin = it.toFloatOrNull() ?: settings.margin))
            }
            SettingTitle("段落间距")
            Segment(listOf(12f to "紧凑", 22f to "标准", 30f to "宽松").map { it.first.toString() to it.second }, settings.paragraphSpacing.toString()) {
                update(settings.copy(paragraphSpacing = it.toFloatOrNull() ?: settings.paragraphSpacing))
            }
            SettingTitle("纸张与光线")
            val swatchShape = RoundedCornerShape(FieldRadius)
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("paper" to "暖纸", "white" to "纯白", "light" to "米白", "sage" to "浅绿", "mist" to "晨雾", "dark" to "夜读").forEach { (key, label) ->
                    val active = settings.theme == key
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 74.dp)
                            .clip(swatchShape)
                            .background(if (active) colors.secondaryContainer else Color.Transparent)
                            .border(1.dp, if (active) colors.primary.copy(alpha = 0.25f) else Color.Transparent, swatchShape)
                            .selectable(selected = active, role = Role.RadioButton, onClick = { update(settings.copy(theme = key)) })
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .background(readerTones(key).background, CircleShape)
                                .border(1.dp, if (active) colors.primary else Color(0xFFA1A293), CircleShape),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(label, color = if (active) colors.primary else colors.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
            SettingTitle("阅读方式")
            Segment(listOf("paged" to "左右翻页", "scrolling" to "上下滚动"), settings.flow) {
                update(settings.copy(flow = it))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("翻页后自动收起工具", fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.autoHideTools,
                    onCheckedChange = { update(settings.copy(autoHideTools = it)) },
                )
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("正文加粗", fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.boldText,
                    onCheckedChange = { update(settings.copy(boldText = it)) },
                )
            }
            Text("阅读亮度 ${settings.brightness.toInt()}%，不改变系统亮度", fontSize = 14.sp)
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
            ) { Text("恢复默认排版", color = colors.onSurfaceVariant, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun StepIcon(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(MinTouchTarget)
            .clip(RoundedCornerShape(SegmentOptionRadius))
            .background(colors.surface)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.45f), fontSize = 22.sp)
    }
}

// --- source switch --------------------------------------------------------

private val titleSeparators = Regex("[\\s\\p{P}\\p{S}]")
private fun titleKey(value: String): String = value.replace(titleSeparators, "").lowercase()

@Composable
private fun SourceSheet(
    model: LibraryViewModel,
    file: LibraryFile,
    archive: List<Book>,
    book: Book,
    chapterTitle: String,
    sourceName: String,
    onSwitched: (Book, String) -> Unit,
    onOpenVariant: (Book) -> Unit,
    onManageSources: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (!book.remote && book.archiveKey == null) {
        ReaderSheetFrame("切换书源", onClose) {
            Text("本地书籍无需换源。需要更新正文时，可以重新导入文件。", color = colors.onSurfaceVariant, fontSize = 13.sp, lineHeight = 22.sp)
        }
        return
    }
    var showLocal by remember { mutableStateOf(false) }
    val switched by rememberUpdatedState(onSwitched)
    val confirm = app.justread.ui.rememberChapterConfirmation()
    val title = remember(book.title) { titleKey(book.title) }
    val author = remember(book.author) { titleKey(book.author) }
    val variants = remember(file.books, book.id, title, author) {
        file.books.asSequence().filter {
            it.id != book.id && it.chapters.isNotEmpty() && titleKey(it.title) == title && titleKey(it.author) == author
        }.distinctBy { it.id }.toList()
    }
    // 与 read-pilot 一致：打开换源即按全部可用来源查找候选；本机版本收在折叠区里。
    app.justread.ui.screens.ChangeSourceSheet(
        model, listOf(book.id), onClose = onClose,
        singleMode = "book",
        onSwitched = { updated, mode -> switched(updated, mode) },
        autoStart = true,
        chapterTitle = chapterTitle,
        onManageSources = { onClose(); onManageSources() },
        topContent = {
            if (archive.isNotEmpty() || variants.isNotEmpty()) {
                TextButton(onClick = { showLocal = !showLocal }) {
                    Text(if (showLocal) "收起本机版本" else "本机版本 · ${archive.size + variants.size}")
                }
                if (showLocal) {
                    archive.forEach { variant ->
                        val current = variant.archiveKey?.let { it == book.archiveKey } ?: (variant.sourceLabel == book.sourceLabel)
                        val saved = variant.chapters.count { it.cached }
                        val readable = !variant.metadataOnly && saved > 0
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(variant.sourceLabel, fontSize = 14.sp)
                                Text(
                                    if (readable) "已保存 $saved 章正文" else "仅目录",
                                    color = colors.onSurfaceVariant, fontSize = 12.sp,
                                )
                            }
                            when {
                                current -> Text("当前来源", color = colors.primary, fontSize = 12.sp)
                                readable -> TextButton(
                                    onClick = { model.switchArchive(book.id, variant.id, confirm) { updated -> switched(updated, "book") } },
                                    enabled = !model.busy,
                                ) { Text("切换归档") }
                            }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                    variants.forEach { variant ->
                        val source = file.sources.find { it.url == variant.sourceId }
                        val label = when {
                            !variant.remote -> variant.sourceLabel.ifBlank { "本地书籍" }
                            source != null -> source.name
                            variant.sourceLabel.isNotBlank() -> variant.sourceLabel
                            else -> "未选择书源"
                        }
                        val same = variant.sourceId != null && variant.sourceId == book.sourceId
                        val switchable = variant.remote && !variant.url.isNullOrBlank() && source?.enabled == true && !same
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, fontSize = 14.sp)
                                Text(
                                    "${variant.chapters.size} 章 · 已保存 ${variant.chapters.count { it.cached }} 章",
                                    color = colors.onSurfaceVariant, fontSize = 12.sp,
                                )
                            }
                            when {
                                same -> Text("当前来源", color = colors.primary, fontSize = 12.sp)
                                switchable -> TextButton(
                                    onClick = {
                                        val hit = SearchHit(
                                            sourceUrl = variant.sourceId.orEmpty(),
                                            sourceName = label,
                                            name = variant.title,
                                            author = variant.author,
                                            bookUrl = variant.url.orEmpty(),
                                        )
                                        model.switchSource(book.id, hit, "book", confirm) { updated -> switched(updated, "book") }
                                    },
                                    enabled = !model.busy,
                                ) { Text("换到这个来源") }
                                else -> TextButton(onClick = { onOpenVariant(variant) }, enabled = !model.busy) { Text("打开这个版本") }
                            }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                }
            }
        },
    )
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
    onFinish: () -> Unit,
    onHideChrome: () -> Unit,
) {
    ReaderSheetFrame("阅读选项", onClose, scrollable = true) {
        SheetRow(Icons.Outlined.Search, "书内查找") { onClose(); onSheet(ReaderSheet.Search) }
        SheetRow(Icons.Outlined.AutoStories, "本地阅读助手") { onSheet(ReaderSheet.Assistant) }
        SheetRow(Icons.Outlined.VolumeUp, "听书 · 朗读本章") { onClose(); onSheet(ReaderSheet.Speak) }
        SheetRow(Icons.Outlined.BorderColor, "标注这段") { onClose(); onSheet(ReaderSheet.Mark) }
        SheetRow(
            Icons.Outlined.Timer,
            "自动翻页",
            trailing = if (autoSeconds == 0) "已关闭" else "$autoSeconds 秒",
        ) { onAutoSeconds(when (autoSeconds) { 0 -> 5; 5 -> 10; 10 -> 20; else -> 0 }) }
        // 底栏固定为上一章/下一章后，末章需要一个显式的读完入口。
        SheetRow(Icons.Outlined.Check, if (book.finished) "标记为未读完" else "标记读完了") {
            if (book.finished) { model.setFinished(book.id, false); onClose() } else onFinish()
        }
        if (app.justread.reader.ChapterCache.available(book)) {
            var cleanup by remember(book.id, chapter) { mutableStateOf<Boolean?>(null) }
            SheetRow(Icons.Outlined.Download, "缓存章节") { cleanup = false }
            SheetRow(Icons.Outlined.DeleteSweep, "清理章节缓存") { cleanup = true }
            when (cleanup) {
                false -> CacheRangeDialog(model, book, chapter, tones) { cleanup = null }
                true -> CacheCleanupDialog(model, book, chapter, tones) { cleanup = null }
                null -> Unit
            }
        }
        SheetRow(Icons.Outlined.Settings, "全部设置") { onClose(); onSheet(ReaderSheet.Settings) }
        SheetRow(Icons.Outlined.Info, "阅读操作说明") { onClose(); onSheet(ReaderSheet.Help) }
        SheetRow(Icons.Outlined.Close, "收起阅读工具") { onClose(); onHideChrome() }
    }
}

@Composable
private fun SearchSheet(model: LibraryViewModel, book: Book, onPick: (BookMatch, String) -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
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
    ReaderSheetFrame("书内查找", onClose) {
        Text("只搜索已经在本机的章节，不会为了查找去下载。", color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            readOnly = searching,
            onValueChange = { query = it; matches = emptyList(); finished = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("要查找的文字") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = colors.onSurfaceVariant) },
            shape = readerControlShape,
            colors = fieldColors(),
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { search() },
            enabled = query.isNotBlank() && !searching,
            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
            shape = readerControlShape,
        ) { Text(if (searching) "查找中…" else "查找") }
        Spacer(Modifier.height(12.dp))
        if (finished && matches.isEmpty()) {
            Text("还没有命中。", color = colors.onSurfaceVariant, fontSize = 13.sp)
        } else if (matches.isNotEmpty()) {
            Text("找到 ${matches.size} 处", color = colors.onSurfaceVariant, fontSize = 12.sp)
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
                        Text(match.chapterTitle, color = colors.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(match.snippet, fontSize = 14.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun MarkList(
    model: LibraryViewModel, file: LibraryFile, book: Book, marks: List<ReaderMark>,
    onJump: (MarkJump) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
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
        Text("长按选择文字进行标注，或从「更多」标注整段。", color = colors.onSurfaceVariant, fontSize = 14.sp)
        return
    }
    Segment(listOf("all" to "全部", "active" to "可跳转", "stale" to "已失效"), filter) { filter = it }
    val visible = rows.orEmpty().filter { filter == "all" || (it.chapterIndex != null) == (filter == "active") }
    if (visible.isEmpty()) {
        Text(if (rows == null) "正在核对原文…" else "没有符合筛选的标注。", color = colors.onSurfaceVariant, fontSize = 13.sp)
    }
    LazyColumn(Modifier.heightIn(max = 400.dp)) {
        items(visible, key = { it.note.id }) { row ->
            val mark = requireNotNull(row.mark)
            val chapter = row.chapterIndex?.let { book.chapters.getOrNull(it) }
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(markTint(mark.color)))
                    Spacer(Modifier.width(10.dp))
                    Text(chapter?.title ?: "已失效 · ${mark.unavailableLabel(book)}", color = colors.onSurfaceVariant,
                        fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(row.quote, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (mark.note.isNotBlank()) Text(mark.note, color = colors.onSurfaceVariant, fontSize = 13.sp)
                Row {
                    TextButton(enabled = chapter != null, onClick = { scope.launch { model.openMark(mark, onJump) } }) {
                        Text("回到原文")
                    }
                    TextButton(enabled = !model.busy, onClick = { removal.pending = mark }) { Text("删除", color = colors.onSurfaceVariant) }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
}

@Composable
private fun MarkDialog(model: LibraryViewModel, target: MarkTarget, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val existing = target.existing
    var color by remember(target) { mutableStateOf(existing?.color ?: "amber") }
    var note by remember(target) { mutableStateOf(existing?.note.orEmpty()) }
    val removal = remember(target) { MarkRemoval() }
    val title = if (target.selectedText == null) "段落标注" else "选中文字标注"
    ReaderSheetFrame(title, onClose, scrollable = true) {
        removal.Controls(model, onClose)
        if (removal.removed != null) return@ReaderSheetFrame
        Text((target.selectedText ?: target.raw).take(1200), maxLines = 5, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().background(markTint(color).copy(alpha = 0.25f)).padding(12.dp))
        Spacer(Modifier.height(12.dp))
        Segment(listOf("amber" to "琥珀", "mint" to "薄荷", "blue" to "浅蓝"), color) { color = it }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = note, onValueChange = { if (ReaderMark.validNote(it)) note = it },
            label = { Text("备注（可选）") }, maxLines = 3, enabled = !model.busy,
            supportingText = { Text("${note.codePointCount(0, note.length)} / ${ReaderMark.MAX_CHARACTERS}", color = colors.onSurfaceVariant) },
            modifier = Modifier.fillMaxWidth(), shape = readerControlShape, colors = fieldColors(),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (existing != null) {
                TextButton(enabled = !model.busy, onClick = { removal.pending = existing }) { Text("删除标注", color = colors.onSurfaceVariant) }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("取消", color = colors.onSurfaceVariant) }
            Button(enabled = !model.busy, onClick = { model.addMark(target, color, note, onClose) }, shape = readerControlShape) {
                Text("保存标注")
            }
        }
    }
}

@Composable
private fun HelpDialog(onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.surface,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurfaceVariant,
        title = { Text("把注意力留给文字") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(
                    "轻点页面中间，同时呼出或收起上下工具。",
                    "轻点左右两侧，或左右滑动翻页；也可以使用键盘方向键。",
                    "长按选择文字，可以复制或写摘记。字号、边距和主题都在「排版」里。",
                    "阅读进度按整本目录与章内位置计算；刷新会重新载入当前章节，失败时正文和位置都会保留。",
                ).forEach { line -> Text(line, fontSize = 14.sp, lineHeight = 26.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("知道了") } },
    )
}
