package app.justread.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import app.justread.domain.markDisplay
import app.justread.domain.matches
import app.justread.reader.draftKey
import app.justread.ui.DesignIcon
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.SegmentedChoice
import app.justread.ui.TextActionButton
import app.justread.ui.theme.SearchFieldRadius
import app.justread.ui.theme.SourceCardRadius
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Note.editKey() = draftKey(id, bookId, sourceId, chapterIndex, paragraphIndex, characterOffset)
private fun Note.legacyKey() = "edit:$id"
private fun Note.draft(drafts: Map<String, String>) = drafts[editKey()] ?: drafts[legacyKey()]

/** Keep the original record for deletion and undo. A mark is never written to the note store. */
internal data class NoteRecord(
    val note: Note,
    val mark: ReaderMark? = null,
    val chapterIndex: Int? = null,
    val quote: String = note.quote,
) {
    // 摘记和标注来自两个集合，即使编号相同也必须能独立勾选。
    val selectionKey: String get() = "$kind:${note.id}"
    val isBookmark get() = mark == null && note.isBookmark
    // 失效的整段标注只有提示，选区标注仍保留当时保存的文字。
    val hasExcerpt get() = mark == null || mark.selectedText != null || chapterIndex != null
    val kind get() = when {
        mark != null -> "标注"
        isBookmark -> "书签"
        else -> "摘记"
    }

    fun forExport() = note.copy(
        chapterIndex = chapterIndex ?: -1,
        quote = quote,
        body = if (mark == null) note.body else "【标注】${mark.note}",
    )
}

/** Resolve against local text only. Read each referenced chapter once, then release its body. */
internal suspend fun resolveNoteRecords(
    file: LibraryFile,
    bookId: String?,
    read: suspend (String, String) -> List<String>,
): List<NoteRecord> {
    val books = file.books.associateBy { it.id }
    val records = buildList {
        for (note in file.notes) if (bookId == null || note.bookId == bookId) add(NoteRecord(note))
        for (mark in file.marks) {
            if (bookId != null && mark.bookId != bookId) continue
            val note = Note(
                id = mark.id, bookId = mark.bookId, sourceId = mark.sourceId, chapterId = mark.chapterId,
                chapterIndex = -1, paragraphIndex = mark.paragraphIndex, paragraphFingerprint = mark.fingerprint,
                quote = mark.selectedText ?: "本机没有可核对的原文", body = mark.note, createdAt = mark.createdAt,
            )
            add(NoteRecord(note, mark))
        }
    }
    val grouped = records.groupBy { record ->
        val note = record.note
        val book = books[note.bookId]
        val index = when {
            book == null || book.metadataOnly -> null
            note.chapterId == null && note.sourceId == null && note.paragraphFingerprint == null ->
                note.chapterIndex.takeIf { it in book.chapters.indices }
            note.chapterId != null && note.paragraphFingerprint != null ->
                book.boundChapterIndex(note.sourceId, note.chapterId)
            else -> null
        }
        note.bookId to index
    }
    return grouped.flatMap { (key, group) ->
        val (id, index) = key
        if (index == null) return@flatMap group
        val chapter = books.getValue(id).chapters[index]
        val paragraphs = try {
            read(id, chapter.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        group.map { record ->
            val note = record.note
            val raw = paragraphs.getOrNull(note.paragraphIndex) ?: return@map record
            if (note.characterOffset !in 0..raw.length || raw.isBlank()) return@map record
            val mark = record.mark
            if (mark != null) {
                val book = books.getValue(id)
                if (!mark.matches(book, chapter)) return@map record
                val offset = mark.offset(raw, file.markDisplay(book, raw)) ?: return@map record
                return@map record.copy(note = note.copy(characterOffset = offset), chapterIndex = index,
                    quote = mark.selectedText ?: raw)
            }
            // Saved quotes can span paragraphs or contain display replacements. Only legacy notes lack a fingerprint.
            if (note.paragraphFingerprint != null) {
                if (ReaderMark.fingerprint(raw) != note.paragraphFingerprint) return@map record
            } else if (note.quote.isBlank() || !raw.contains(note.quote)) return@map record
            record.copy(chapterIndex = index)
        }
    }.sortedByDescending { it.note.createdAt }
}

/**
 * 两个标签页共用搜索、书籍范围和多选。分组只改变显示顺序，回跳仍取已核对的锚点。
 * 编辑草稿和删除撤销沿用原记录，导出仅使用已保存内容。
 */
@Composable
internal fun NotesPage(
    model: LibraryViewModel,
    bookId: String?,
    onBack: () -> Unit,
    onOpen: (Book, Int, Int, Int) -> Unit,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf("notes") }
    var query by rememberSaveable { mutableStateOf("") }
    var bookFilter by rememberSaveable { mutableStateOf("") }
    var grouping by rememberSaveable { mutableStateOf(NoteGrouping.Recent) }
    var selecting by rememberSaveable(bookId) { mutableStateOf(false) }
    // 允许跨标签勾选。切换筛选范围时留下多选模式，但不带入旧选择。
    var checked by rememberSaveable(bookId, selecting, query, bookFilter) { mutableStateOf(emptySet<String>()) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<NoteRecord?>(null) }
    val markRemoval = remember { MarkRemoval() }
    var undoNote by remember { mutableStateOf<Note?>(null) }

    val booksById = remember(file.books) { file.books.associateBy { it.id } }
    var records by remember(bookId, file.books, file.notes, file.marks, file.settings.cleanText, file.textRules) { mutableStateOf<List<NoteRecord>?>(null) }
    LaunchedEffect(bookId, file.books, file.notes, file.marks, file.settings.cleanText, file.textRules) {
        records = withContext(Dispatchers.Default) { resolveNoteRecords(file, bookId, model::paragraphs) }
    }
    val scoped = records.orEmpty()
    val choices = remember(scoped, booksById) { bookFilterOptions(scoped.map { it.note.bookId }, booksById) }
    val activeBook = bookFilter.takeIf { it in choices }.orEmpty()
    val needle = query.trim()
    val filtered = remember(scoped, booksById, activeBook, needle) {
        filterNoteRecords(scoped, booksById, activeBook, needle)
    }
    val (bookmarks, thoughts) = remember(filtered) { filtered.partition { it.isBookmark } }
    val list = if (tab == "bookmarks") bookmarks else thoughts
    val noteLabel = if (scoped.any { it.mark != null }) "摘记与标注" else "摘记"
    val sections = remember(list, booksById, grouping) { groupNoteRecords(list, booksById, grouping) }
    val exportable = remember(filtered, checked, selecting) { notesForExport(filtered, checked.takeIf { selecting }) }
    val title = if (bookId == null) "我的笔记" else "本书笔记"
    BackHandler(enabled = selecting) { selecting = false }

    TaskPage(
        title = if (selecting) "已选 ${exportable.size} 条" else title,
        subtitle = if (selecting) "可跨标签勾选，更改搜索或书籍会清空选择。" else null,
        onBack = { if (selecting) selecting = false else onBack() },
        actions = {
            if (selecting || filtered.isNotEmpty()) {
                TextActionButton(if (selecting) "取消" else "多选", { selecting = !selecting })
            }
            NoteExportAction(
                model = model,
                records = exportable.takeIf { records != null },
                books = booksById,
                checkedOnly = selecting,
                bookTitle = choices[bookId ?: activeBook] ?: "已移除的书籍",
                query = needle,
            )
        },
        bottomBar = {
            markRemoval.Controls(model)
            undoNote?.takeIf { deleted -> file.notes.none { it.id == deleted.id } }?.let { deleted ->
                UndoBar(
                    message = if (deleted.isBookmark) "已删除书签。" else "已删除摘记。",
                    onUndo = { model.restoreNotes(listOf(deleted)); undoNote = null },
                    onDismiss = { undoNote = null },
                )
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (model.busy || records == null) item { BusyBar(true) }
            item {
                SegmentedChoice(
                    options = listOf("notes", "bookmarks"),
                    selected = tab,
                    label = { if (it == "bookmarks") "书签 ${bookmarks.size}" else "$noteLabel ${thoughts.size}" },
                    onSelect = { tab = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索书名、章节、摘录或想法") },
                    leadingIcon = { DesignIcon(R.drawable.ic_design_search) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(SearchFieldRadius),
                )
            }
            if (bookId == null && (choices.size > 2 || activeBook.isNotEmpty())) {
                item { ChipRow(choices.keys.toList(), activeBook, { choices.getValue(it) }, { bookFilter = it }) }
            }
            if (scoped.isNotEmpty()) {
                item { ChipRow(NoteGrouping.entries, grouping, { it.label }, { grouping = it }) }
            }
            if (list.isEmpty() && records != null) {
                item {
                    val searching = needle.isNotEmpty() || activeBook.isNotBlank()
                    if (searching) {
                        EmptyState(
                            icon = R.drawable.ic_design_search,
                            title = "没有找到相关记录",
                            text = "试试其他书名、摘录或想法里的字词。",
                        )
                    } else if (tab == "bookmarks") {
                        EmptyState(
                            icon = R.drawable.ic_design_bookmark,
                            title = "记住喜欢的那一页",
                            text = "阅读时添加书签，下次直接回到这里。",
                        )
                    } else {
                        EmptyState(
                            icon = R.drawable.ic_design_notes,
                            title = "把有感触的字句留下",
                            text = "阅读时选中一句话，就可以写下此刻的想法。",
                        )
                    }
                }
            } else {
                noteSections(sections) { record ->
                    val note = record.note
                    val book = booksById[note.bookId]
                    val key = record.selectionKey
                    NoteCard(
                        record = record,
                        book = book,
                        checked = if (selecting) key in checked else null,
                        onCheck = { checked = if (it) checked + key else checked - key },
                        hasDraft = record.mark == null && !note.draft(file.noteDrafts).isNullOrBlank(),
                        onOpen = {
                            if (record.mark != null) {
                                scope.launch {
                                    model.openMark(record.mark) { onOpen(it.book, it.chapter, it.paragraph, it.offset) }
                                }
                            } else if (book != null && record.chapterIndex != null) {
                                onOpen(book, record.chapterIndex, note.paragraphIndex, note.characterOffset)
                            }
                        },
                        onEdit = if (note.isBookmark || record.mark != null) null else ({ editId = note.id }),
                        onDelete = {
                            if (record.mark == null) pendingDelete = record else {
                                undoNote = null
                                markRemoval.pending = record.mark
                            }
                        },
                    )
                }
            }
        }
    }

    pendingDelete?.let { record ->
        val canUndo = record.note.bookId in booksById
        ConfirmDialog(
            title = "删除这条${record.kind}？",
            body = if (canUndo) "只移除本机记录，不影响书籍正文。删除后可以撤销。"
                else "这条${record.kind}将从本机移除，不影响书籍正文。此操作无法撤销。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                pendingDelete = null
                markRemoval.removed = null
                undoNote = record.note.takeIf { canUndo }
                model.deleteNote(record.note.id)
            },
            onDismiss = { pendingDelete = null },
        )
    }

    val editing = editId?.let { id -> file.notes.find { it.id == id } }
    if (editing != null) {
        val book = booksById[editing.bookId]
        val index = scoped.firstOrNull { it.mark == null && it.note.id == editing.id }?.chapterIndex
        fun saveDraft(text: String) {
            if (file.noteDrafts[editing.editKey()].orEmpty() != text) model.saveNoteDraft(editing.editKey(), text)
            if (editing.legacyKey() in file.noteDrafts) model.saveNoteDraft(editing.legacyKey(), "")
        }
        NoteEditSheet(
            note = editing,
            bookTitle = book?.title ?: "已移除的书籍",
            chapterTitle = index?.let { book?.chapters?.getOrNull(it)?.title } ?: "无法定位原文",
            initialText = editing.draft(file.noteDrafts)?.takeIf { it.isNotBlank() } ?: editing.body,
            onClose = { editId = null },
            onDraft = ::saveDraft,
            onDiscard = { saveDraft(""); editId = null },
            onSave = { text ->
                if (!model.busy) model.updateNote(editing.id, text.trim()) { editId = null }
            },
        )
    }
}

private fun LazyListScope.noteSections(sections: List<NoteSection>, content: @Composable (NoteRecord) -> Unit) {
    for (section in sections) {
        if (section.bookTitle != null) {
            val title = listOfNotNull(section.bookTitle, section.chapterTitle).joinToString(" · ")
            item { SectionLabel("$title · ${section.records.size} 条", Modifier.semantics { heading() }) }
        }
        items(section.records, key = { it.selectionKey }) { content(it) }
    }
}

/** 文件选择器返回后只写出确认时的快照，不重新查询书库或扩大导出范围。 */
@Composable
private fun NoteExportAction(
    model: LibraryViewModel,
    records: List<NoteRecord>?,
    books: Map<String, Book>,
    checkedOnly: Boolean,
    bookTitle: String,
    query: String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showSheet by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<NoteExport?>(null) }
    val exporter = rememberLauncherForActivityResult(CreateLocalDocument("text/markdown")) { uri: Uri? ->
        val export = pending
        pending = null
        if (uri == null) return@rememberLauncherForActivityResult
        if (export == null) {
            model.message = "导出内容已失效，请重新选择。"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { writeDocument(context, uri, export.markdown().toByteArray(Charsets.UTF_8)) }.isSuccess
            }
            // 选取器返回后用户可能已经重新勾选；写入完成只能反馈本次结果，不能更改下一批的范围。
            model.message = if (saved) "已导出 ${export.count} 条记录。" else "导出失败，请检查目标位置后重试。"
        }
    }
    if (records == null) return
    IconAction(R.drawable.ic_design_download, if (checkedOnly) "导出已选记录" else "导出笔记与书签") {
        if (records.isNotEmpty()) showSheet = true
        else model.message = if (checkedOnly) "请先勾选要导出的记录。" else "还没有可以导出的记录。"
    }
    if (showSheet) {
        NoteExportSheet(records, checkedOnly, bookTitle, query, onClose = { showSheet = false }) { collection ->
            val export = NoteExport(records, books, collection)
            showSheet = false
            pending = export
            try {
                exporter.launch(export.fileName)
            } catch (_: Exception) {
                pending = null
                model.message = "无法打开系统文件选择器。"
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteExportSheet(
    records: List<NoteRecord>,
    checkedOnly: Boolean,
    bookTitle: String,
    query: String,
    onClose: () -> Unit,
    onExport: (collection: Boolean) -> Unit,
) {
    val marks = records.count { it.mark != null }
    val bookmarks = records.count { it.isBookmark }
    val notes = records.size - marks - bookmarks
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface) {
        SheetFrame(title = "导出 Markdown", onClose = onClose) {
            val range = if (checkedOnly) "仅导出已勾选的记录" else "导出两个标签页的筛选结果"
            Text("$range · 共 ${records.size} 条", style = MaterialTheme.typography.titleSmall)
            val filter = if (query.isEmpty()) bookTitle else "$bookTitle · 搜索「$query」"
            Text("当前筛选 · $filter", style = MaterialTheme.typography.bodyMedium)
            Text("摘记 $notes 条 · 标注 $marks 条 · 书签 $bookmarks 个", style = MaterialTheme.typography.bodyMedium)
            Text("只导出已保存的内容，不含草稿。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            PrimaryButton("摘抄集 · 按书籍和章节", { onExport(true) }, Modifier.fillMaxWidth(), enabled = records.isNotEmpty())
            SecondaryButton("原格式 · 按摘记和书签", { onExport(false) }, Modifier.fillMaxWidth(), enabled = records.isNotEmpty())
        }
    }
}

@Composable
private fun NoteCard(
    record: NoteRecord,
    book: Book?,
    checked: Boolean?,
    onCheck: (Boolean) -> Unit,
    hasDraft: Boolean,
    onOpen: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val note = record.note
    val chapter = record.chapterIndex?.let { book?.chapters?.getOrNull(it) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SourceCardRadius),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        // 多选时整张卡片只有一个勾选动作，避免与回跳或删除共用触控区域。
        val selection = if (checked == null) Modifier else Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onCheck)
        Column(selection.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        book?.title ?: "已移除的书籍",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("${record.kind} · ${timeLabel(note.createdAt)}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                if (checked != null) {
                    Checkbox(checked = checked, onCheckedChange = null)
                } else {
                    if (onEdit != null) {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Outlined.Edit, contentDescription = "编辑摘记", modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除${record.kind}", modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
            val jump = if (checked != null) Modifier else Modifier.clickable(
                enabled = chapter != null, onClickLabel = "回到原文", onClick = onOpen,
            )
            Column(
                Modifier.fillMaxWidth().then(jump).padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (record.hasExcerpt) NoteExcerpt(record.quote)
                else Text(record.quote, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (note.body.isNotBlank()) Text(note.body, style = MaterialTheme.typography.bodyMedium)
                if (hasDraft) StatusPill("有未保存的草稿", StatusTone.Warn)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        chapter?.title ?: record.mark?.unavailableLabel(book) ?: "无法定位原文",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (checked == null && chapter != null) {
                        Text("回到原文", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        DesignIcon(R.drawable.ic_design_chevron_right, modifier = Modifier.size(16.dp), tint = colors.primary)
                    }
                }
            }
        }
    }
}

/** Keep the excerpt distinct from the reader's own text in both the list and editor. */
@Composable
private fun NoteExcerpt(quote: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        Text(quote, modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

/** Closing flushes the latest draft even if the debounce has not elapsed. Saving still requires nonblank text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteEditSheet(
    note: Note,
    bookTitle: String,
    chapterTitle: String,
    initialText: String,
    onClose: () -> Unit,
    onDraft: (String) -> Unit,
    onDiscard: () -> Unit,
    onSave: (String) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var text by rememberSaveable(note.id) { mutableStateOf(initialText) }
    var confirmDiscard by rememberSaveable(note.id) { mutableStateOf(false) }
    val draft = if (text == note.body) "" else text
    LaunchedEffect(draft) {
        delay(400)
        onDraft(draft)
    }
    fun close() {
        onDraft(draft)
        onClose()
    }
    ModalBottomSheet(
        onDismissRequest = ::close,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(title = "编辑我的想法", onClose = ::close) {
            Text(
                "$bookTitle · $chapterTitle",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NoteExcerpt(note.quote, Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(end = 12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 2000) text = it },
                label = { Text("我的想法") },
                supportingText = { Text("${text.length} / 2000") },
                placeholder = { Text("此刻想到的，留给下一次阅读……") },
                minLines = 5,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(SearchFieldRadius),
            )
            Text(
                if (text.isBlank()) "写一点想法再保存吧。" else "关闭时保留草稿，保存修改后才会更新摘记。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextActionButton("放弃草稿", { confirmDiscard = true }, Modifier.align(Alignment.End), danger = true)
            // 编辑区和保存操作一起滚动，键盘占用高度时仍能访问两者。
            StickyActions(
                primaryLabel = "保存修改",
                onPrimary = { onSave(text) },
                primaryEnabled = text.isNotBlank(),
                secondaryLabel = "稍后再写",
                onSecondary = ::close,
            )
        }
    }
    if (confirmDiscard) {
        ConfirmDialog(
            title = "放弃这段草稿？", body = "原来的摘记与摘录不会改变。", confirmLabel = "放弃草稿",
            danger = true, onConfirm = onDiscard, onDismiss = { confirmDiscard = false },
        )
    }
}
