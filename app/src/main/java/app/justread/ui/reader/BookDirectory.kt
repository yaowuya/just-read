package app.justread.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.reader.Anchor
import app.justread.reader.tocFocusRow
import app.justread.ui.BookCover
import app.justread.ui.LibraryViewModel
import app.justread.ui.SearchField
import app.justread.ui.screens.NoteRecord
import app.justread.ui.screens.resolveNoteRecords
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 阅读器和详情共用目录。浏览时不写阅读位置，选中章节后才交还给入口页面。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookDirectory(
    model: LibraryViewModel,
    file: LibraryFile,
    book: Book,
    currentChapter: Int?,
    onSelect: (Int, Anchor) -> Unit,
    onClose: () -> Unit,
    allowVolumes: Boolean = true,
) = key(book.id, book.sourceId, book.url) {
    val colors = MaterialTheme.colorScheme
    val gutter = bodyGutter
    val focus = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var showBookmarks by remember { mutableStateOf(false) }
    var locate by remember { mutableIntStateOf(0) }
    val descending = file.settings.tocDescending
    val needle = query.trim()
    val rows = remember(book.chapters, needle, descending) {
        val filtered = book.chapters.withIndex().filter { it.value.catalogLabel.contains(needle, ignoreCase = true) }
        if (descending) filtered.asReversed() else filtered
    }
    val focusRow = currentChapter?.let { tocFocusRow(book.chapters.size, it, descending) } ?: 0
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = focusRow)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    LaunchedEffect(needle, descending, locate, showBookmarks) {
        // 展开后再定位，避免遮住目录末尾附近的第一行。
        snapshotFlow { sheetState.currentValue }.first { it == SheetValue.Expanded }
        if (!showBookmarks && rows.isNotEmpty()) listState.scrollToItem(if (needle.isEmpty()) focusRow else 0)
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        shape = RectangleShape,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        dragHandle = null,
        sheetGesturesEnabled = false,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        fun clearFocus() {
            focusManager.clearFocus()
            keyboard?.hide()
        }
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val compact = maxHeight < 380.dp
            val showHeader = maxHeight >= 190.dp
            Column(Modifier.fillMaxSize()) {
                if (showHeader) Row(
                    Modifier.fillMaxWidth().heightIn(min = 55.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(22.dp))
                    }
                    Text(
                        "目录", Modifier.weight(1f), textAlign = TextAlign.Center,
                        fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(onClick = {
                        showBookmarks = false
                        focus.requestFocus()
                        keyboard?.show()
                    }) { Icon(Icons.Outlined.Search, "搜索章节", Modifier.size(21.dp)) }
                }
                if (!compact) DirectoryIntro(book, Modifier.padding(horizontal = gutter).padding(top = 14.dp, bottom = 16.dp))
                SearchField(
                    query, { query = it; showBookmarks = false }, "搜索章节名称",
                    Modifier.fillMaxWidth().padding(horizontal = gutter).focusRequester(focus),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = gutter).selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DirectoryTab("目录", !showBookmarks) { showBookmarks = false; clearFocus() }
                    Spacer(Modifier.width(18.dp))
                    DirectoryTab("书签", showBookmarks) { showBookmarks = true; clearFocus() }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.heightIn(min = 44.dp).clickable(
                            enabled = currentChapter != null && book.chapters.isNotEmpty(), role = Role.Button,
                        ) { clearFocus(); query = ""; showBookmarks = false; locate++ }.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("当前章节", color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
                        Icon(Icons.Outlined.MyLocation, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                    }
                    IconButton(onClick = { model.updateSettings(file.settings.copy(tocDescending = !descending)) }) {
                        Icon(
                            Icons.Outlined.SwapVert, if (descending) "改为正序" else "改为倒序",
                            Modifier.size(17.dp), tint = colors.onSurfaceVariant,
                        )
                    }
                }
                val listModifier = Modifier.weight(1f).fillMaxWidth()
                when {
                    showBookmarks -> DirectoryBookmarks(model, file, book, listModifier, PaddingValues(horizontal = gutter), onSelect)
                    rows.isEmpty() -> DirectoryMessage(
                        if (book.chapters.isEmpty()) "还没有章节" else "没有找到匹配的章节", listModifier,
                    )
                    else -> LazyColumn(
                        state = listState, modifier = listModifier, contentPadding = PaddingValues(horizontal = gutter),
                    ) {
                        items(rows, key = { it.index }) { (index, chapter) ->
                            DirectoryChapter(
                                chapter, index, index == currentChapter, book.chapters.size >= 1_000,
                                enabled = !book.metadataOnly && (allowVolumes || !chapter.volume) &&
                                    (chapter.cached || chapter.volume ||
                                        !chapter.locked && !chapter.url.isNullOrBlank() && chapter.sourceOf(book) != null),
                            ) { onSelect(index, Anchor()) }
                        }
                    }
                }
                if (!compact && !showBookmarks) Row(
                    Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(13.dp), tint = colors.onSurfaceVariant)
                    Text("勾选标记表示本章已缓存，可离线阅读。", color = colors.onSurfaceVariant, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun DirectoryIntro(book: Book, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val cached = remember(book.chapters) { book.chapters.count { it.cached && !it.volume } }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        BookCover(book, Modifier.width(45.dp), aspectRatio = 45f / 65f)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(book.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("共 ${book.chapters.size} 章 · $cached 章已缓存", color = colors.onSurfaceVariant, fontSize = 11.sp)
            if (book.chapters.size < book.tocCount) {
                Text("阅读进度按原目录 ${book.tocCount} 项计算。", color = colors.onSurfaceVariant, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DirectoryTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = onClick).padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        Spacer(Modifier.height(11.dp))
        Box(Modifier.width(26.dp).height(2.dp).background(if (selected) colors.primary else Color.Transparent))
    }
}

@Composable
private fun DirectoryChapter(chapter: ChapterMeta, index: Int, current: Boolean, wideNumber: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val marked = chapter.cached && !chapter.volume
    val muted = if (current) colors.primary else colors.onSurfaceVariant
    val title = if (current) colors.primary else if (enabled) colors.onSurface else colors.onSurfaceVariant
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).selectable(current, enabled = enabled, role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text((index + 1).toString().padStart(2, '0'), Modifier.width(if (wideNumber) 36.dp else 22.dp),
                color = muted, fontSize = 10.sp, maxLines = 1)
            Text(chapter.catalogLabel.ifBlank { "第 ${index + 1} 章" }, Modifier.weight(1f), color = title, fontSize = 14.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(
                when {
                    current -> Icons.Outlined.GraphicEq
                    marked -> Icons.Outlined.CheckCircle
                    else -> Icons.Outlined.RadioButtonUnchecked
                },
                when {
                    current -> "当前章节"
                    marked -> "已缓存"
                    !enabled -> "仅目录"
                    else -> "未缓存"
                },
                Modifier.size(17.dp), tint = muted,
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun DirectoryBookmarks(
    model: LibraryViewModel, file: LibraryFile, book: Book, modifier: Modifier,
    padding: PaddingValues, onSelect: (Int, Anchor) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bookmarks = remember(file.notes, book.id) { file.notes.filter { it.bookId == book.id && it.isBookmark } }
    if (bookmarks.isEmpty()) {
        DirectoryMessage("还没有书签", modifier)
        return
    }
    val records by key(bookmarks, book.chapters, book.metadataOnly) {
        produceState<List<NoteRecord>?>(null) {
            value = withContext(Dispatchers.Default) {
                resolveNoteRecords(file.copy(notes = bookmarks, marks = emptyList()), book.id, model::paragraphs)
            }
        }
    }
    val resolved = records
    if (resolved == null) {
        DirectoryMessage("正在核对书签…", modifier)
        return
    }
    LazyColumn(modifier, contentPadding = padding) {
        items(resolved, key = { it.note.id }) { record ->
            val note = record.note
            val index = record.chapterIndex
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = index != null, role = Role.Button) {
                    index?.let { onSelect(it, Anchor(note.paragraphIndex, note.characterOffset)) }
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.Bookmark, null, Modifier.size(17.dp), tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(index?.let { book.chapters[it].title } ?: "无法定位原文", fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(note.quote.ifBlank { "书签" }, color = colors.onSurfaceVariant, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
}

@Composable
private fun DirectoryMessage(message: String, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}
