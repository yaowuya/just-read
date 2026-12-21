package app.justread.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.ShelfGroup
import app.justread.ui.BookCover
import app.justread.ui.DesignIcon
import app.justread.ui.DesignRow
import app.justread.ui.DesignToast
import app.justread.ui.GroupRowContent
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.SegmentedChoice
import app.justread.ui.TextActionButton
import app.justread.ui.progressInBook
import app.justread.ui.shelfStatus
import app.justread.ui.theme.BodyTextStyle
import app.justread.ui.theme.ButtonTextStyle
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.ContinueCardRadius
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.NarrowPageTitleStyle
import app.justread.ui.theme.PageTitleStyle
import app.justread.ui.theme.RowTitleStyle
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.SupportTextStyle
import app.justread.ui.theme.designColors
import app.justread.ui.theme.pageGutter
import kotlinx.coroutines.launch
import java.util.Locale

private val shelfFilters = listOf("all" to "全部", "reading" to "在读", "unread" to "未读", "finished" to "读完")
private val shelfButtonText = ButtonTextStyle.copy(fontSize = 13.sp, lineHeight = 18.sp)
private val shelfBatchButtonPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
private val continueCardShape = RoundedCornerShape(ContinueCardRadius)
private val continueButtonShape = RoundedCornerShape(13.dp)
private val shelfIndicatorShape = RoundedCornerShape(3.dp)
private val shelfCountShape = RoundedCornerShape(13.dp)
private val shelfSheetShape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius)
private val shelfGridRowGap = 22.dp

private enum class ShelfSheet { More, Sort }

/** 根书架的条目：分组和未归组的书按最近阅读混排（参考 read-pilot）。 */
private sealed interface ShelfEntry {
    val key: String
    val time: Long
    val pinned: Boolean
}

private data class ShelfFolderEntry(val group: ShelfGroup, val members: List<Book>, override val time: Long) : ShelfEntry {
    override val key: String get() = "group:${group.id}"
    override val pinned: Boolean get() = false
}

private data class ShelfBookEntry(val book: Book, override val time: Long) : ShelfEntry {
    override val key: String get() = book.id
    override val pinned: Boolean get() = book.pinned
}

/** 呈现主界面提供的书库快照，通过 [LibraryViewModel] 执行书架操作，空库和筛选无结果分别提示。 */
@Composable
internal fun ShelfTab(
    file: LibraryFile,
    model: LibraryViewModel,
    managing: Boolean,
    setManaging: (Boolean) -> Unit,
    bottom: Dp,
    wide: Boolean,
    onSearch: () -> Unit,
    onImport: () -> Unit,
    onHistory: () -> Unit,
    onContinue: (Book) -> Unit,
    onDetails: (Book) -> Unit,
    onNotesForBook: (Book) -> Unit,
    onSources: () -> Unit,
) {
    val narrow = LocalNarrowLayout.current
    val gutter = pageGutter
    var sheet by remember { mutableStateOf<ShelfSheet?>(null) }
    // 直接在书架上打开导入弹层，取消时不穿过书源管理页。
    var importingSources by rememberSaveable { mutableStateOf(false) }
    if (importingSources) SourceImportSheet(model) { importingSources = false }
    var groupsOpen by remember { mutableStateOf(false) }
    var groupId by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var confirmRemove by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<List<String>?>(null) }
    var moving by remember { mutableStateOf(false) }
    val changeSession = model.sourceChanges
    var pendingUndo by remember { mutableStateOf<List<String>>(emptyList()) }
    var actionsBookId by rememberSaveable { mutableStateOf<String?>(null) }
    val snack = remember { SnackbarHostState() }
    val shelfScope = rememberCoroutineScope()
    val books = remember(file.books) { file.books.filter { it.inShelf } }
    val filter = file.shelfFilter
    val activeGroup = remember(groupId, file.groups) { groupId?.let { id -> file.groups.firstOrNull { it.id == id } } }
    // 分组被删除后回到根书架，不留在已失效的组里。
    LaunchedEffect(activeGroup, groupId) { if (groupId != null && activeGroup == null) groupId = null }
    fun matchesFilter(book: Book): Boolean = when (filter) {
        "reading" -> !book.finished && book.lastOpenedAt != null
        "unread" -> !book.finished && book.lastOpenedAt == null
        "finished" -> book.finished
        else -> true
    }
    // read-pilot 的排序：最近阅读优先，置顶的书仍排在前面；同一时间保持原有顺序。
    fun sortedForShelf(list: List<Book>): List<Book> =
        list.sortedByDescending { it.lastOpenedAt ?: 0L }.sortedByDescending { it.pinned }
    val knownGroups = remember(file.groups) { file.groups.mapTo(hashSetOf()) { it.id } }
    // 根书架只列未归组的书；组内只列该组的书；整理时列出全部在架书，避免全部归组后管理页为空。
    val visible = remember(books, filter, activeGroup, knownGroups, managing) {
        val matching = when {
            activeGroup != null -> books.filter { activeGroup.id in it.groupIds }
            managing -> books
            else -> books.filter { book -> book.groupIds.none { it in knownGroups } }
        }
        sortedForShelf(matching.filter(::matchesFilter))
    }
    // 分组画成文件夹格子；全部状态下空组也显示，筛选后没有匹配书的组隐藏。
    val folders = remember(books, filter, activeGroup, file.groups, managing) {
        if (activeGroup != null || managing) emptyList()
        else file.groups.map { group -> group to books.filter { group.id in it.groupIds && matchesFilter(it) } }
            .filter { filter == "all" || it.second.isNotEmpty() }
    }
    // 根书架把文件夹和未归组的书按最近阅读混排；文件夹取组内最近一次阅读时间。
    val rootEntries = remember(books, folders, visible, activeGroup, managing) {
        if (activeGroup != null || managing) emptyList()
        else (folders.map { (group, members) ->
            ShelfFolderEntry(group, members, books.filter { group.id in it.groupIds }.maxOfOrNull { it.lastOpenedAt ?: 0L } ?: 0L)
        } + visible.map { ShelfBookEntry(it, it.lastOpenedAt ?: 0L) })
            .sortedWith(compareByDescending<ShelfEntry> { it.pinned }.thenByDescending { it.time })
    }
    val gridEmpty = if (activeGroup == null && !managing) rootEntries.isEmpty() else visible.isEmpty()
    val readable = books.filter { !it.finished && !it.metadataOnly && it.chapters.isNotEmpty() }
    val resume = readable.filter { it.lastOpenedAt != null }.maxByOrNull { it.lastOpenedAt ?: 0L } ?: readable.firstOrNull()
    val gridState = rememberLazyGridState()
    // 根书架、分组和整理态共用同一个网格；切组时回到顶部，避免组头和返回按钮被旧偏移滚出屏幕。
    // 记住上次的组和整理态，避免从详情/笔记返回时把恢复的滚动位置再次清零。
    var lastGroup by rememberSaveable { mutableStateOf(groupId) }
    var lastManaging by rememberSaveable { mutableStateOf(managing) }
    LaunchedEffect(groupId, managing) {
        if (lastGroup != groupId || lastManaging != managing) {
            gridState.scrollToItem(0)
            lastGroup = groupId
            lastManaging = managing
        }
    }
    val leaveManagement = { selected = emptyList(); setManaging(false) }
    BackHandler(managing, onBack = leaveManagement)
    BackHandler(activeGroup != null && !managing) { groupId = null }
    val removed = pendingUndo.takeIf { ids -> ids.isNotEmpty() && books.none { it.id in ids } }
    LaunchedEffect(removed) {
        if (removed != null) {
            val result = snack.showSnackbar(
                "已移出 ${removed.size} 本书", "撤销", withDismissAction = true, duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) model.restoreShelf(removed)
            pendingUndo = emptyList()
        }
    }
    fun showUndo(message: String, undo: () -> Unit) {
        shelfScope.launch {
            val result = snack.showSnackbar(message, "撤销", withDismissAction = true, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (!file.shelfGrid) 1 else if (wide) 5 else 3),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
                contentPadding = PaddingValues(start = gutter, end = gutter, top = 8.dp, bottom = bottom + 14.dp),
                horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 15.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        AppHeader {
                            if (!managing) {
                                val secondary = MaterialTheme.colorScheme.onSurfaceVariant
                                IconAction(R.drawable.ic_design_search, "搜书", secondary, onSearch)
                                IconAction(R.drawable.ic_design_more, "书架更多选项", secondary) { sheet = ShelfSheet.More }
                            }
                        }
                        if (activeGroup != null && !managing) {
                            ShelfGroupHeader(
                                group = activeGroup,
                                count = visible.size,
                                onBack = { groupId = null; selected = emptyList() },
                                onManage = { groupsOpen = true },
                            )
                        } else {
                            ShelfHeading(books.size, if (managing) selected.size else null, leaveManagement)
                        }
                        val resumeChange = changeSession.request?.takeIf { changeSession.inBackground }
                        if (!managing && resumeChange != null) {
                            TextActionButton(
                                label = when {
                                    changeSession.searching -> "查看后台换源进度"
                                    changeSession.stopped -> "继续换源查找"
                                    else -> "查看换源结果"
                                },
                                onClick = { changing = resumeChange.ids },
                            )
                        }
                        if (resume != null && !managing && activeGroup == null) {
                            ContinueCard(resume, narrow) { onContinue(resume) }
                        }
                        if (books.isNotEmpty()) {
                            ShelfFilters(filter, managing, narrow, onFilter = { next ->
                                // 批量操作不应作用于换筛选后已不可见的书。
                                if (next != filter) {
                                    selected = emptyList()
                                    model.setShelfFilter(next)
                                }
                            }) {
                                if (managing) {
                                    val ids = visible.map { it.id }
                                    selected = if (ids.all { it in selected }) selected - ids.toSet() else (selected + ids).distinct()
                                } else {
                                    sheet = ShelfSheet.Sort
                                }
                            }
                        }
                    }
                }
                if (gridEmpty) item(span = { GridItemSpan(maxLineSpan) }) {
                    if (books.isEmpty() && file.groups.isEmpty()) {
                        EmptyShelf(onSearch, { importingSources = true }, onImport)
                    } else {
                        EmptyState(
                            R.drawable.ic_design_bookshelf,
                            when {
                                activeGroup != null && filter != "all" -> "这个分组没有符合筛选的书"
                                activeGroup != null -> "这个分组还没有书"
                                else -> "这里还没有书"
                            },
                            when {
                                activeGroup != null && filter != "all" -> "换个阅读状态，或查看全部。"
                                activeGroup != null -> "在书架整理里把书移进这个分组。"
                                else -> "试试其他阅读状态或分组。"
                            },
                        ) {
                            PrimaryButton(if (activeGroup != null) "返回书架" else "查看全部", onClick = {
                                selected = emptyList()
                                groupId = null
                                model.setShelfFilter("all")
                            })
                        }
                    }
                }
                if (activeGroup == null && !managing) {
                    // 根书架：文件夹与未归组的书按最近阅读混排。
                    items(rootEntries, key = { it.key }) { entry ->
                        when (entry) {
                            is ShelfFolderEntry -> ShelfFolderItem(entry.group, entry.members, file.shelfGrid) {
                                groupId = entry.group.id
                                selected = emptyList()
                            }
                            is ShelfBookEntry -> ShelfBookItem(
                                book = entry.book,
                                grid = file.shelfGrid,
                                managing = false,
                                checked = false,
                                onClick = { onContinue(entry.book) },
                                onLongClick = {
                                    setManaging(true)
                                    selected = listOf(entry.book.id)
                                },
                                onMore = { actionsBookId = entry.book.id },
                            )
                        }
                    }
                } else {
                    items(visible, key = { it.id }) { book ->
                        val checked = book.id in selected
                        ShelfBookItem(
                            book = book,
                            grid = file.shelfGrid,
                            managing = managing,
                            checked = checked,
                            onClick = {
                                if (managing) selected = if (checked) selected - book.id else selected + book.id
                                else onContinue(book)
                            },
                            onLongClick = {
                                setManaging(true)
                                selected = listOf(book.id)
                            },
                            onMore = { actionsBookId = book.id },
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    // 网格书目已留出行距，末行到页脚只补足 29dp 的差值。
                    val footerGap = if (file.shelfGrid && (rootEntries.isNotEmpty() || visible.isNotEmpty())) 29.dp - shelfGridRowGap else 29.dp
                    ShelfFooter(Modifier.padding(top = footerGap))
                }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom)) { data ->
                if (data.visuals.actionLabel == null) {
                    DesignToast(
                        data.visuals.message, Modifier.padding(horizontal = 16.dp),
                        onDismiss = data::dismiss,
                    )
                } else {
                    UndoBar(data.visuals.message, onUndo = data::performAction, onDismiss = data::dismiss)
                }
            }
        }
        if (managing) {
            val unpin = selected.isNotEmpty() && books.filter { it.id in selected }.all { it.pinned }
            ShelfBatchActions(
                enabled = selected.isNotEmpty(),
                unpin = unpin,
                onPin = {
                    model.setPinned(selected, !unpin)
                    leaveManagement()
                },
                onChangeSource = { changing = selected.toList() },
                onMove = { moving = true },
                onFinish = {
                    model.finishBooks(selected)
                    leaveManagement()
                },
                onRemove = { confirmRemove = true },
            )
        }
    }

    when (sheet) {
        ShelfSheet.More -> ShelfMoreSheet(
            canManage = books.isNotEmpty(),
            onClose = { sheet = null },
            onManage = {
                sheet = null
                setManaging(true)
            },
            onSort = { sheet = ShelfSheet.Sort },
            onImport = {
                sheet = null
                onImport()
            },
            onHistory = {
                sheet = null
                onHistory()
            },
            onGroups = {
                sheet = null
                groupsOpen = true
            },
        )
        ShelfSheet.Sort -> ShelfSortSheet(
            grid = file.shelfGrid,
            wide = wide,
            onClose = { sheet = null },
            onGrid = { if (it != file.shelfGrid) model.setGrid(it) },
        )
        null -> Unit
    }
    changing?.let { ids ->
        val resume = changeSession.request?.takeIf { !managing && it.ids == ids && it.single }
        ChangeSourceSheet(model, ids, onClose = { changing = null; leaveManagement() },
            singleMode = if (resume != null) "book" else null,
            onSwitched = { _, _ -> changing = null; leaveManagement() },
            onManageSources = { changing = null; onSources() })
    }
    val actionBook = actionsBookId?.let { id -> books.firstOrNull { it.id == id } }
    if (actionBook != null) {
        val id = actionBook.id
        ShelfBookActionsSheet(
            book = actionBook,
            books = books,
            groups = file.groups,
            onDismiss = { actionsBookId = null },
            onDetails = { actionsBookId = null; onDetails(actionBook) },
            onNotes = { actionsBookId = null; onNotesForBook(actionBook) },
            // 仓库写入是异步的；撤销必须等原写入结束，避免在写入发布前读到旧状态而静默失效。
            onPin = {
                val wasPinned = actionBook.pinned
                val change = model.setPinned(listOf(id), !wasPinned)
                showUndo(if (wasPinned) "已取消置顶" else "已置顶") {
                    change.invokeOnCompletion { model.setPinned(listOf(id), wasPinned) }
                }
                actionsBookId = null
            },
            onFinish = {
                val wasFinished = actionBook.finished
                val change = model.setFinished(id, !wasFinished)
                showUndo(if (wasFinished) "已标为未读" else "已标为读完") {
                    change.invokeOnCompletion { model.setFinished(id, wasFinished) }
                }
                actionsBookId = null
            },
            onMove = { target ->
                val old = actionBook.groupIds
                if (old.size <= 1) {
                    val change = model.moveBooks(setOf(id), target)
                    if (target == null) {
                        showUndo("已移出分组") {
                            change.invokeOnCompletion { model.moveBooks(setOf(id), old.singleOrNull()) }
                        }
                    } else {
                        val name = file.groups.firstOrNull { it.id == target }?.name ?: "分组"
                        showUndo("已移动到$name") {
                            change.invokeOnCompletion { model.moveBooks(setOf(id), old.singleOrNull()) }
                        }
                    }
                } else {
                    model.moveBooks(setOf(id), target)
                    shelfScope.launch { snack.showSnackbar("已更新分组") }
                }
                actionsBookId = null
            },
            onCreateGroup = { name, result -> model.createGroup(name, result) },
            onRemove = {
                pendingUndo = listOf(id)
                model.removeBooks(pendingUndo)
                actionsBookId = null
            },
        )
    }
    if (moving) {
        ShelfMoveDialog(file.groups, selected.size, onClose = { moving = false }) { target ->
            model.moveBooks(selected.toSet(), target)
            moving = false
            leaveManagement()
        }
    }
    if (groupsOpen) GroupManager(file.groups, model, onDismiss = { groupsOpen = false })
    if (confirmRemove) ConfirmDialog(
        title = "移出 ${selected.size} 本书？",
        body = "阅读进度、笔记和已下载正文会保留。",
        confirmLabel = "移出",
        onConfirm = {
            pendingUndo = selected
            model.removeBooks(pendingUndo)
            confirmRemove = false
            leaveManagement()
        },
        onDismiss = { confirmRemove = false },
        danger = true,
    )
}

@Composable
private fun ShelfHeading(count: Int, selectedCount: Int?, onFinish: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val titleStyle = if (LocalNarrowLayout.current) NarrowPageTitleStyle else PageTitleStyle
    Row(
        Modifier.fillMaxWidth().padding(top = 17.dp, bottom = 19.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (selectedCount == null) "书架" else "已选 $selectedCount 本", style = titleStyle, color = colors.onSurface)
            Text(
                if (selectedCount == null) "今天，也读一点喜欢的。" else "选择要整理的书籍。",
                Modifier.padding(top = 9.dp), style = SupportTextStyle.copy(lineHeight = 21.sp, letterSpacing = 0.2.sp),
                color = colors.onSurfaceVariant,
            )
        }
        if (selectedCount == null) {
            Row(
                Modifier.background(MaterialTheme.designColors.tint, shelfCountShape).padding(horizontal = 11.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(count.toString(), color = colors.primary, maxLines = 1, style = TextStyle(
                    fontSize = 23.sp, lineHeight = 23.sp, fontWeight = FontWeight(650), fontFeatureSettings = "tnum",
                ))
                Text("本藏书", color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight(450), maxLines = 1)
            }
        } else {
            TextActionButton("完成", onFinish)
        }
    }
}

/** 组内视图的标题行：返回根书架、分组名、本数与管理入口。 */
@Composable
private fun ShelfGroupHeader(group: ShelfGroup, count: Int, onBack: () -> Unit, onManage: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_design_back, "返回书架", onBack)
        Text(
            group.name, Modifier.weight(1f).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("$count 本", style = CaptionStyle, color = colors.onSurfaceVariant)
        TextActionButton("管理", onManage)
    }
}

/** 根书架里的分组条目（参考 read-pilot）：网格用封面拼贴，列表用紧凑行；空组显示文件夹。 */
@Composable
private fun ShelfFolderItem(group: ShelfGroup, members: List<Book>, grid: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier.padding(bottom = shelfGridRowGap)
            .clickable(role = Role.Button, onClickLabel = "打开分组", onClick = onClick),
    ) {
        if (!grid) {
            Surface(
                Modifier.fillMaxWidth().heightIn(min = 92.dp),
                shape = shape,
                color = colors.surfaceVariant,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (members.isEmpty()) {
                        DesignIcon(R.drawable.ic_design_folder, Modifier.size(30.dp), tint = colors.onSurfaceVariant)
                    } else {
                        BookCover(members.first(), Modifier.width(46.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            group.name, style = RowTitleStyle, color = colors.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Text("${members.size} 本", style = CaptionStyle, color = colors.onSurfaceVariant)
                    }
                }
            }
        } else {
            Surface(
                Modifier.fillMaxWidth().aspectRatio(2f / 2.95f),
                shape = shape,
                color = colors.surfaceVariant,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Box(Modifier.fillMaxSize().padding(7.dp), contentAlignment = Alignment.Center) {
                    if (members.isEmpty()) {
                        DesignIcon(R.drawable.ic_design_folder, Modifier.size(30.dp), tint = colors.onSurfaceVariant)
                    } else {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(2) { row ->
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    repeat(2) { column ->
                                        val book = members.getOrNull(row * 2 + column)
                                        Box(
                                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (book != null) BookCover(book, Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    group.name, style = RowTitleStyle.copy(fontSize = 14.sp, lineHeight = 21.sp), color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text("${members.size} 本", style = CaptionStyle.copy(lineHeight = 17.sp), color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ContinueCard(book: Book, narrow: Boolean, onContinue: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val design = MaterialTheme.designColors
    val progress = progressInBook(book)
    val border = colors.primary.copy(alpha = 0.12f).compositeOver(colors.outlineVariant)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 164.dp).clip(continueCardShape).border(1.dp, border, continueCardShape),
        propagateMinConstraints = true,
    ) {
        Canvas(Modifier.matchParentSize()) {
            // CSS 的 120° 渐变按矩形在渐变轴上的投影取端点，避免宽屏改变倾角。
            val direction = Offset(0.8660254f, 0.5f)
            val halfLength = (size.width * direction.x + size.height * direction.y) / 2f
            val gradient = Brush.linearGradient(
                design.continueGradient, start = center - direction * halfLength, end = center + direction * halfLength,
            )
            drawRect(gradient)

            // 原型伪元素的 160dp 是圆环内径，28dp 描边在外侧。
            val innerRadius = 80.dp.toPx()
            val stroke = 28.dp.toPx()
            val outerRadius = innerRadius + stroke
            drawCircle(
                design.brand.copy(alpha = 0.07f), radius = innerRadius + stroke / 2f,
                center = Offset(size.width + 78.dp.toPx() - outerRadius, outerRadius - 66.dp.toPx()),
                style = Stroke(stroke),
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 17.dp, bottom = 13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 15.dp)) {
                BookCover(book, Modifier.width(if (narrow) 71.dp else 80.dp), aspectRatio = 2f / 3f)
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        DesignIcon(R.drawable.ic_design_book, Modifier.size(15.dp), tint = colors.primary)
                        Text("接着读", style = CaptionStyle.copy(lineHeight = 15.sp, fontWeight = FontWeight(550), letterSpacing = 0.3.sp),
                            color = colors.primary)
                    }
                    val titleStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = if (narrow) 19.sp else 22.sp, lineHeight = if (narrow) 25.sp else 29.sp,
                        letterSpacing = (-0.2).sp,
                    )
                    Text(book.title, Modifier.padding(top = 7.dp, bottom = 4.dp), style = titleStyle,
                        color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(book.author, style = CaptionStyle, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ContinueButton(if (book.lastOpenedAt == null) "开始阅读" else "继续阅读", onContinue)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).height(3.dp).clip(shelfIndicatorShape).background(colors.primary.copy(alpha = 0.12f))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(colors.primary, shelfIndicatorShape))
                }
                Text(shelfStatus(book).replace(".0%", "%"), fontSize = 11.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** 续读卡的小号主按钮使用 13dp 圆角，通用主按钮的圆角固定为 15dp。 */
@Composable
private fun ContinueButton(label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shadow = colors.primary.copy(alpha = 0.09f)
    Box(
        Modifier.padding(top = 11.dp)
            .heightIn(min = MinTouchTarget)
            .shadow(4.dp, continueButtonShape, ambientColor = shadow, spotColor = shadow)
            .background(colors.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = shelfButtonText, color = colors.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ShelfFilters(filter: String, managing: Boolean, narrow: Boolean, onFilter: (String) -> Unit, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 10.dp),
        ) {
            shelfFilters.forEach { (value, label) ->
                val active = value == filter
                Box(
                    Modifier.widthIn(min = MinTouchTarget).heightIn(min = MinTouchTarget)
                        .selectable(active, role = Role.Tab, onClick = { onFilter(value) }).padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = BodyTextStyle, fontWeight = if (active) FontWeight(650) else FontWeight.Normal,
                        color = if (active) colors.primary else colors.onSurfaceVariant, maxLines = 1)
                    if (active) {
                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp).size(18.dp, 3.dp)
                            .background(colors.primary, shelfIndicatorShape))
                    }
                }
            }
        }
        Box(Modifier.offset(x = 8.dp)) {
            IconAction(
                if (managing) R.drawable.ic_design_list else R.drawable.ic_design_sort,
                if (managing) "全选当前结果" else "书架布局",
                colors.onSurfaceVariant, onAction,
            )
        }
    }
}

private val finishedBadgeShape = RoundedCornerShape(topEnd = 6.dp, bottomStart = 6.dp)

@Composable
private fun ShelfBookItem(
    book: Book,
    grid: Boolean,
    managing: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
) {
    val interaction = when {
        managing -> Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = { onClick() })
        grid -> Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick,
            onLongClickLabel = "整理书籍", role = Role.Button)
        else -> Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    if (grid) {
        Column(Modifier.padding(bottom = shelfGridRowGap).then(interaction)) {
            ShelfBookCover(book, grid = true, managing = managing, checked = checked)
            Spacer(Modifier.height(if (managing) 9.dp else 2.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ShelfBookCaption(book, gap = 5.dp, modifier = Modifier.weight(1f))
                if (!managing) ShelfBookMore(book, onMore)
            }
        }
    } else {
        Column {
            Row(
                Modifier.fillMaxWidth().then(interaction).padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(17.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShelfBookCover(book, grid = false, managing = managing, checked = checked)
                ShelfBookCaption(book, gap = 5.dp, modifier = Modifier.weight(1f), showAuthor = true)
                if (!managing) ShelfBookMore(book, onMore)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** 单书 44dp 入口：只打开书籍操作弹层，不触发起书。 */
@Composable
private fun ShelfBookMore(book: Book, onClick: () -> Unit) {
    Box(
        Modifier.size(MinTouchTarget).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${book.title}的更多操作" },
        contentAlignment = Alignment.Center,
    ) {
        DesignIcon(
            R.drawable.ic_design_more, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ShelfBookCover(book: Book, grid: Boolean, managing: Boolean, checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val bounds = if (grid) Modifier.fillMaxWidth() else Modifier.size(58.dp, 85.dp)
    // 描边画在书封外，3dp 间隔加半个笔画宽度是描边中线的偏移，不挤占封面和文字的位置。
    val outline = if (managing && checked) Modifier.drawBehind {
        val outset = 4.dp.toPx()
        drawRoundRect(
            colors.primary, topLeft = Offset(-outset, -outset),
            size = Size(size.width + 2 * outset, size.height + 2 * outset),
            cornerRadius = CornerRadius(10.dp.toPx()), style = Stroke(2.dp.toPx()),
        )
    } else Modifier
    Box(bounds.then(outline)) {
        BookCover(
            book, Modifier.fillMaxWidth().alpha(if (managing && !checked) 0.72f else 1f),
            aspectRatio = if (grid) 2f / 2.95f else 58f / 85f,
        )
        if (!managing && book.finished) {
            Box(
                Modifier.align(Alignment.TopEnd)
                    .clip(finishedBadgeShape)
                    .background(colors.primary.copy(alpha = 0.92f))
                    .padding(
                        horizontal = if (grid) 6.dp else 4.dp,
                        vertical = if (grid) 2.dp else 1.5.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "读完",
                    color = colors.onPrimary,
                    fontSize = if (grid) 10.sp else 9.sp,
                    lineHeight = if (grid) 13.sp else 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
        if (managing) {
            val offset = if (grid) Modifier.padding(top = 7.dp, end = 6.dp) else Modifier.offset(x = 7.dp, y = (-2).dp)
            Box(
                Modifier.align(Alignment.TopEnd).then(offset).size(28.dp).shadow(2.dp, CircleShape).background(colors.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (checked) Icons.Outlined.CheckCircle else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.primary)
            }
        }
    }
}

@Composable
private fun ShelfBookCaption(book: Book, gap: Dp, modifier: Modifier = Modifier, showAuthor: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val caption = buildAnnotatedString {
        if (book.pinned) {
            withStyle(SpanStyle(color = colors.primary, fontSize = 10.sp, fontWeight = FontWeight.Medium)) {
                append("置顶 ")
            }
        }
        append(book.title)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        Text(caption, style = RowTitleStyle.copy(fontSize = 14.sp, lineHeight = 21.sp), color = colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Clip)
        if (showAuthor && book.author.isNotBlank()) {
            Text(book.author, style = CaptionStyle, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ShelfFooter(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalDivider(color = colors.outlineVariant)
        Spacer(Modifier.height(21.dp))
        Text("书在这里，世界也在。", style = BodyTextStyle, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(3.dp))
        Text("把喜欢的故事，慢慢读完。", style = CaptionStyle, color = colors.onSurfaceVariant, letterSpacing = 0.2.sp)
    }
}

@Composable
private fun EmptyShelf(search: () -> Unit, importSources: () -> Unit, importBook: () -> Unit) {
    EmptyState(
        R.drawable.ic_design_bookshelf, "给书架放上第一本书", "导入书源后搜书，或带上自己的本地书籍。",
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("去搜书", search)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("导入书源", importSources)
                SecondaryButton("导入本地书", importBook)
            }
        }
    }
}

/** 书架有三个常驻批量动作，底栏用共享按钮并独立占位，避免遮住末行书目。 */
@Composable
private fun ShelfBatchActions(
    enabled: Boolean,
    unpin: Boolean,
    onPin: () -> Unit,
    onChangeSource: () -> Unit,
    onMove: () -> Unit,
    onFinish: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val horizontal = if (LocalNarrowLayout.current) 15.dp else 19.dp
    var more by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.surface)) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(start = horizontal, end = horizontal, top = 14.dp, bottom = 25.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryButton(if (unpin) "取消置顶" else "置顶", onPin, Modifier.weight(1f), enabled,
                textStyle = shelfButtonText, contentPadding = shelfBatchButtonPadding)
            SecondaryButton("批量换源", onChangeSource, Modifier.weight(1f), enabled,
                textStyle = shelfButtonText, contentPadding = shelfBatchButtonPadding)
            Box(Modifier.weight(1f)) {
                SecondaryButton("更多", { more = true }, Modifier.fillMaxWidth(), enabled,
                    textStyle = shelfButtonText, contentPadding = shelfBatchButtonPadding)
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem(text = { Text("移动到分组") }, onClick = { more = false; onMove() })
                    DropdownMenuItem(text = { Text("标记读完") }, onClick = { more = false; onFinish() })
                    DropdownMenuItem(text = { Text("移出书架", color = colors.error) }, onClick = { more = false; onRemove() })
                }
            }
        }
    }
}

@Composable
private fun ShelfMoreSheet(
    canManage: Boolean,
    onClose: () -> Unit,
    onManage: () -> Unit,
    onSort: () -> Unit,
    onImport: () -> Unit,
    onHistory: () -> Unit,
    onGroups: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ShelfOptionsSheet("我的书架", onClose) {
        Column {
            GroupRowContent(
                leading = { tint -> Icon(Icons.Outlined.CheckBox, null, Modifier.size(22.dp), tint = tint) },
                title = "整理书架", summary = "批量置顶、标记、移出", onClick = onManage,
                enabled = canManage, iconTint = colors.onSurface, inGroupCard = false,
            )
            HorizontalDivider(color = colors.outlineVariant)
            DesignRow(R.drawable.ic_design_sort, "书架布局", "网格或列表", onSort)
            HorizontalDivider(color = colors.outlineVariant)
            DesignRow(R.drawable.ic_design_upload, "导入本地书", "TXT / EPUB", onImport)
            HorizontalDivider(color = colors.outlineVariant)
            DesignRow(R.drawable.ic_design_clock, "最近阅读", "回到上次停留的地方", onHistory)
            HorizontalDivider(color = colors.outlineVariant)
            DesignRow(R.drawable.ic_design_folder, "管理分组", "创建、重命名或删除分组", onGroups)
        }
    }
}

@Composable
private fun ShelfSortSheet(
    grid: Boolean,
    wide: Boolean,
    onClose: () -> Unit,
    onGrid: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val gridLabel = if (wide) "五列书封" else "三列书封"
    ShelfOptionsSheet("书架布局", onClose) {
        SectionLabel("书架布局")
        SegmentedChoice(listOf(true, false), grid, { if (it) gridLabel else "列表" }, onGrid, Modifier.fillMaxWidth())
        Text("按最近阅读排列，置顶的书排在前面。", style = CaptionStyle, color = colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfOptionsSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        shape = shelfSheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
    ) {
        SheetFrame(title, onClose, content = content)
    }
}

@Composable
private fun ShelfMoveDialog(groups: List<ShelfGroup>, count: Int, onClose: () -> Unit, onMove: (String?) -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text("移动 $count 本书") }, text = {
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            item { Text("所选书籍将只保留目标分组。", style = MaterialTheme.typography.bodySmall) }
            items(groups.size) { index ->
                val group = groups[index]
                TextButton(onClick = { onMove(group.id) }) { Text(group.name) }
            }
            item { TextActionButton("移出所有分组", onClick = { onMove(null) }) }
        }
    }, confirmButton = { TextActionButton("取消", onClose) })
}

@Composable
private fun GroupManager(groups: List<ShelfGroup>, model: LibraryViewModel, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf<ShelfGroup?>(null) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("管理分组") },
        text = {
            Column {
                if (groups.isNotEmpty()) LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    items(groups.size, key = { groups[it].id }) { index ->
                        val group = groups[index]
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(group.name, Modifier.weight(1f).clickable { editing = group; name = group.name }.padding(vertical = 10.dp), maxLines = 1)
                            TextButton(onClick = { model.deleteGroup(group.id); if (editing == group) { editing = null; name = "" } }) { Text("删除") }
                        }
                    }
                }
                OutlinedTextField(name, { name = it.take(48) }, label = { Text(if (editing == null) "新分组名称" else "重命名分组") }, singleLine = true)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("完成") } },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
            val group = editing
            if (group == null) model.createGroup(name.trim()) else model.renameGroup(group.id, name.trim())
            name = ""
            editing = null
        }) { Text("保存") } },
    )
}
