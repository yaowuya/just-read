package app.justread.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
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
    val isBookmark get() = mark == null && note.isBookmark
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
 * Groups saved notes and marks separately from bookmarks. Search and book filters also limit
 * exports. Entries with verified positions can jump to the original passage, and the editor keeps drafts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotesPage(
    model: LibraryViewModel,
    bookId: String?,
    onBack: () -> Unit,
    onOpen: (Book, Int, Int, Int) -> Unit,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf("notes") }
    var query by rememberSaveable { mutableStateOf("") }
    var bookFilter by rememberSaveable { mutableStateOf("") }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<NoteRecord?>(null) }
    val markRemoval = remember { MarkRemoval() }
    var undoNote by remember { mutableStateOf<Note?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }

    val booksById = remember(file.books) { file.books.associateBy { it.id } }
    var records by remember(bookId, file.books, file.notes, file.marks, file.settings.cleanText, file.textRules) { mutableStateOf<List<NoteRecord>?>(null) }
    LaunchedEffect(bookId, file.books, file.notes, file.marks, file.settings.cleanText, file.textRules) {
        records = withContext(Dispatchers.Default) { resolveNoteRecords(file, bookId, model::paragraphs) }
    }
    val scoped = records.orEmpty()
    val choices = remember(scoped, booksById) { bookFilterOptions(scoped.map { it.note.bookId }, booksById) }
    val activeBook = bookFilter.takeIf { it in choices }.orEmpty()
    val needle = query.trim()
    val filtered = scoped.filter { record ->
        val note = record.note
        val book = booksById[note.bookId]
        val chapter = record.chapterIndex?.let { book?.chapters?.getOrNull(it) }
        (activeBook.isBlank() || note.bookId == activeBook) &&
            (needle.isEmpty() || book?.title?.contains(needle, true) == true || chapter?.title?.contains(needle, true) == true ||
                record.quote.contains(needle, true) || note.body.contains(needle, true))
    }
    val (bookmarks, thoughts) = filtered.partition { it.isBookmark }
    val list = if (tab == "bookmarks") bookmarks else thoughts
    val noteLabel = if (scoped.any { it.mark != null }) "摘记与标注" else "摘记"

    val exporter = rememberLauncherForActivityResult(CreateLocalDocument("text/markdown")) { uri: Uri? ->
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    writeDocument(context, uri, text.toByteArray(Charsets.UTF_8))
                }.isSuccess
            }
            model.message = if (saved) "笔记与书签已导出。" else "导出失败，请检查目标位置后重试。"
        }
    }

    fun exportRecords() {
        if (filtered.isEmpty()) {
            model.message = "还没有可以导出的记录。"
            return
        }
        pendingExport = notesExportText(filtered.map { it.forExport() }, file.books)
        exporter.launch("只看书_笔记与书签.md")
    }

    TaskPage(
        title = if (bookId == null) "我的笔记" else "本书笔记",
        onBack = onBack,
        actions = {
            if (records != null) IconAction(R.drawable.ic_design_download, "导出笔记与书签") { exportRecords() }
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
                items(list, key = { "${it.kind}:${it.note.id}" }) { record ->
                    val note = record.note
                    val book = booksById[note.bookId]
                    NoteCard(
                        record = record,
                        book = book,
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

@Composable
private fun NoteCard(
    record: NoteRecord,
    book: Book?,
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
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        book?.title ?: "已移除的书籍",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val label = if (record.mark != null) "标注 · " else ""
                    Text(label + timeLabel(note.createdAt), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                if (onEdit != null) {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Outlined.Edit, contentDescription = "编辑摘记", modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除${record.kind}", modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
            Column(
                Modifier.fillMaxWidth()
                    .clickable(enabled = chapter != null, onClickLabel = "回到原文", onClick = onOpen)
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NoteExcerpt(record.quote)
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
                    if (chapter != null) {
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
