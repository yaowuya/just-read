package app.justread.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.ShelfGroup
import app.justread.ui.BookCover
import app.justread.ui.BookRow
import app.justread.ui.DesignIcon
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.SectionTitle
import app.justread.ui.progressInBook
import app.justread.ui.shelfStatus
import app.justread.ui.theme.PageGutter
import java.text.Collator
import java.util.Locale

private val shelfFilters = listOf("all" to "全部", "reading" to "在读", "unread" to "未读", "finished" to "读完")
private val shelfSorts = listOf("recent" to "最近阅读", "added" to "加入时间", "title" to "书名", "author" to "作者")

/** 空库提供三个直接入口；已选分组或筛选为空时不误报整个书架为空。 */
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
    onDetails: (String) -> Unit,
    onContinue: (Book) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    // 直接在书架上打开导入弹层，取消时不穿过书源管理页。
    var importingSources by rememberSaveable { mutableStateOf(false) }
    if (importingSources) SourceImportSheet(model) { importingSources = false }
    var groupsOpen by remember { mutableStateOf(false) }
    var groupId by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var confirmRemove by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<List<String>?>(null) }
    var moving by remember { mutableStateOf(false) }
    var batchMenu by remember { mutableStateOf(false) }
    val changeSession = model.sourceChanges
    var pendingUndo by remember { mutableStateOf<List<String>>(emptyList()) }
    val snack = remember { SnackbarHostState() }
    val height = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val compact = with(androidx.compose.ui.platform.LocalDensity.current) { height.toDp() <= 700.dp }
    val collator = remember { Collator.getInstance(Locale.SIMPLIFIED_CHINESE) }
    val books = remember(file.books) { file.books.filter { it.inShelf } }
    val filter = file.shelfFilter
    val visible = remember(books, filter, file.shelfSort, groupId, file.groups) {
        val activeGroup = groupId?.takeIf { id -> file.groups.any { it.id == id } }
        val matching = books.filter {
            (activeGroup == null || activeGroup in it.groupIds) && when (filter) {
                "reading" -> !it.finished && it.lastOpenedAt != null
                "unread" -> !it.finished && it.lastOpenedAt == null
                "finished" -> it.finished
                else -> true
            }
        }
        when (file.shelfSort) {
            "title" -> matching.sortedWith { a, b -> collator.compare(a.title, b.title) }
            "author" -> matching.sortedWith { a, b -> collator.compare(a.author, b.author) }
            "added" -> matching.sortedByDescending { it.addedAt }
            else -> matching.sortedByDescending { it.lastOpenedAt ?: 0L }
        }.sortedByDescending { it.pinned }
    }
    val readable = books.filter { !it.finished && !it.metadataOnly && it.chapters.isNotEmpty() }
    val resume = readable.filter { it.lastOpenedAt != null }.maxByOrNull { it.lastOpenedAt ?: 0L } ?: readable.firstOrNull()
    val leaveManagement = { selected = emptyList(); setManaging(false) }
    BackHandler(managing, onBack = leaveManagement)
    val removed = pendingUndo.takeIf { ids -> ids.isNotEmpty() && books.none { it.id in ids } }
    LaunchedEffect(removed) {
        if (removed != null) {
            if (snack.showSnackbar("已移出 ${removed.size} 本书", "撤销", withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                model.restoreShelf(removed)
            }
            pendingUndo = emptyList()
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (!file.shelfGrid) 1 else if (wide) 5 else 3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 21.dp, end = 21.dp, bottom = bottom + if (managing) 62.dp else 14.dp),
            horizontalArrangement = Arrangement.spacedBy(15.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    AppHeader {
                        if (!managing) {
                            IconAction(R.drawable.ic_design_search, "搜书", onSearch)
                            Box {
                                IconAction(R.drawable.ic_design_more, "书架更多操作") { menu = true }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text(if (file.shelfGrid) "切换列表" else "切换网格") },
                                        onClick = { model.setGrid(!file.shelfGrid); menu = false })
                                    DropdownMenuItem(text = { Text("管理分组") }, onClick = { groupsOpen = true; menu = false })
                                    DropdownMenuItem(text = { Text("批量整理") }, enabled = books.isNotEmpty(),
                                        onClick = { setManaging(true); menu = false })
                                }
                            }
                        } else {
                            TextButton(onClick = leaveManagement) { Text("完成") }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(if (managing) "已选 ${selected.size} 本" else "书架。", style = MaterialTheme.typography.headlineLarge,
                                fontSize = if (compact) 32.sp else 36.sp, lineHeight = if (compact) 36.sp else 41.sp)
                            Text(when {
                                managing -> "选择要整理的书籍。"
                                books.isEmpty() -> "从喜欢的第一本书开始。"
                                else -> "先读这几本。"
                            }, Modifier.padding(top = 5.dp),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, letterSpacing = 1.sp)
                        }
                        if (!managing) {
                            Row(Modifier.align(Alignment.Top).padding(top = if (compact) 4.dp else 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(books.size.toString().padStart(2, '0'), fontFamily = FontFamily.Serif,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontSize = 28.sp, lineHeight = 30.sp,
                                    color = colors.onSurfaceVariant)
                                Text("本", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                    val resumeChange = changeSession.request
                    if (!managing && resumeChange != null) {
                        TextButton(onClick = { changing = resumeChange.ids }) {
                            Text(if (changeSession.searching) "换源查找中 · ${changeSession.status}" else "查看换源结果", maxLines = 1)
                        }
                    }
                    if (file.groups.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(groupId == null, { groupId = null }, label = { Text("全部分组") })
                            file.groups.forEach { group ->
                                FilterChip(groupId == group.id, { groupId = group.id }, label = { Text(group.name) })
                            }
                        }
                    }
                }
            }
            if (resume != null && !managing) {
                item(span = { GridItemSpan(maxLineSpan) }) { ContinueCard(resume, compact, onContinue = { onContinue(resume) }) }
            }
            if (books.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        shelfFilters.forEach { (value, label) ->
                            val active = value == filter
                            Column(Modifier.heightIn(min = 48.dp).selectable(active, role = Role.Tab,
                                onClick = { model.setShelfFilter(value) }), verticalArrangement = Arrangement.Center) {
                                Text(label, fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) colors.onSurface else colors.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.width(12.dp).height(2.dp).background(if (active) colors.onSurfaceVariant else colors.background))
                            }
                        }
                    }
                    Box {
                        IconAction(if (managing) R.drawable.ic_design_list else R.drawable.ic_design_sort,
                            if (managing) "全选当前结果" else "书架排序") {
                            if (managing) {
                                val ids = visible.map { it.id }
                                selected = if (ids.all { it in selected }) selected - ids.toSet() else (selected + ids).distinct()
                            } else sortMenu = true
                        }
                        DropdownMenu(sortMenu, { sortMenu = false }) {
                            shelfSorts.forEach { (value, label) -> DropdownMenuItem(text = { Text(label) }, onClick = {
                                model.setShelfSort(value)
                                sortMenu = false
                            }) }
                        }
                    }
                }
            }
            if (visible.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                if (books.isEmpty()) EmptyShelf(onSearch, { importingSources = true }, onImport)
                else Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle("这里还没有书")
                    Text("试试其他阅读状态或分组。", color = colors.onSurfaceVariant)
                    TextButton(onClick = { groupId = null; model.setShelfFilter("all") }) { Text("查看全部") }
                }
            }
            items(visible, key = { it.id }) { book ->
                val checked = book.id in selected
                val press = {
                    if (managing) selected = if (checked) selected - book.id else selected + book.id
                    else onDetails(book.id)
                }
                val longPress = { if (!managing) { setManaging(true); selected = listOf(book.id) } }
                if (!file.shelfGrid) {
                    Column {
                        if (managing) {
                            Row(Modifier.fillMaxWidth().selectable(checked, role = Role.Checkbox, onClick = press),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                androidx.compose.material3.Checkbox(checked, onCheckedChange = null)
                                BookCover(book, Modifier.width(46.dp))
                                Text(book.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            }
                        } else BookRow(book, onClick = press)
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                } else {
                    val shape = RoundedCornerShape(6.dp)
                    Column(Modifier.clip(shape).combinedClickable(onClick = press, onLongClick = longPress,
                        onLongClickLabel = "整理书籍", role = Role.Button)) {
                        BookCover(book, Modifier.fillMaxWidth().then(if (checked) Modifier.border(2.dp, colors.primary, shape) else Modifier),
                            aspectRatio = 2f / 2.95f)
                        Text((if (book.pinned) "置顶 · " else "") + book.title, Modifier.padding(top = 9.dp), style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (managing) if (checked) "已选择" else "未选择" else shelfStatus(book),
                            Modifier.padding(top = 2.dp, bottom = if (compact) 3.dp else 12.dp), fontSize = 11.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        if (managing) {
            Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter), color = colors.surface, shadowElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                    val unpin = selected.isNotEmpty() && books.filter { it.id in selected }.all { it.pinned }
                    TextButton(enabled = selected.isNotEmpty(), onClick = {
                        model.setPinned(selected, !unpin)
                        leaveManagement()
                    }) { Text(if (unpin) "取消置顶" else "置顶") }
                    TextButton(enabled = selected.isNotEmpty(), onClick = { changing = selected.toList() }) { Text("批量换源") }
                    Box {
                        TextButton(enabled = selected.isNotEmpty(), onClick = { batchMenu = true }) { Text("更多") }
                        DropdownMenu(batchMenu, { batchMenu = false }) {
                            DropdownMenuItem(text = { Text("移动到分组") }, onClick = { batchMenu = false; moving = true })
                            DropdownMenuItem(text = { Text("标记读完") }, onClick = {
                                batchMenu = false; model.finishBooks(selected); leaveManagement()
                            })
                            DropdownMenuItem(text = { Text("移出书架", color = colors.error) }, onClick = { batchMenu = false; confirmRemove = true })
                        }
                    }
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom))
    }
    changing?.let { ids ->
        val resume = changeSession.request?.takeIf { !managing && it.ids == ids && it.single }
        ChangeSourceSheet(model, ids, onClose = { changing = null; leaveManagement() },
            singleMode = if (resume != null) "book" else null,
            onSwitched = { _, _ -> changing = null; leaveManagement() })
    }
    if (moving) {
        fun move(target: String?) {
            model.moveBooks(selected.toSet(), target)
            moving = false
            leaveManagement()
        }
        AlertDialog(onDismissRequest = { moving = false }, title = { Text("移动 ${selected.size} 本书") }, text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp)) {
                item { Text("所选书籍将只保留目标分组。", style = MaterialTheme.typography.bodySmall) }
                items(file.groups.size) { index ->
                    val group = file.groups[index]
                    TextButton(onClick = { move(group.id) }) { Text(group.name) }
                }
                item { TextButton(onClick = { move(null) }) { Text("移出所有分组") } }
            }
        }, confirmButton = { TextButton(onClick = { moving = false }) { Text("取消") } })
    }
    if (groupsOpen) GroupManager(file.groups, model, onDismiss = { groupsOpen = false })
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("移出 ${selected.size} 本书？") },
        text = { Text("阅读进度、笔记和已下载正文会保留。") },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("取消") } },
        confirmButton = { TextButton(onClick = {
            pendingUndo = selected
            model.removeBooks(pendingUndo)
            confirmRemove = false
            leaveManagement()
        }) { Text("移出", color = colors.error) } },
    )
}

@Composable
private fun EmptyShelf(search: () -> Unit, importSources: () -> Unit, importBook: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 38.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).background(colors.surfaceVariant, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            DesignIcon(R.drawable.ic_design_book, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(18.dp))
        Text("书架还是空的", style = MaterialTheme.typography.titleLarge)
        Text("搜一本想读的书，或导入本地文件。", Modifier.padding(top = 8.dp, bottom = 20.dp),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Button(onClick = search, modifier = Modifier.heightIn(min = 46.dp).width(142.dp)) {
            DesignIcon(R.drawable.ic_design_search, Modifier.size(18.dp), tint = colors.onPrimary)
            Spacer(Modifier.width(7.dp))
            Text("去搜书")
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = importSources) { Text("导入书源") }
            TextButton(onClick = importBook) { Text("导入本地书") }
        }
    }
}

@Composable
private fun ContinueCard(book: Book, compact: Boolean, onContinue: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val progress = progressInBook(book)
    val shape = RoundedCornerShape(21.dp)
    Box(Modifier.fillMaxWidth().clip(shape).border(1.dp, colors.outlineVariant, shape).background(colors.surfaceVariant)) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(colors.outlineVariant.copy(alpha = .7f), radius = 67.dp.toPx(),
                center = Offset(size.width - 10.dp.toPx(), 11.dp.toPx()), style = Stroke(1.dp.toPx()))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = if (compact) 8.dp else 16.dp, bottom = if (compact) 8.dp else 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 22.dp), verticalAlignment = Alignment.CenterVertically) {
                BookCover(
                    book,
                    Modifier.align(if (compact) Alignment.CenterVertically else Alignment.Top)
                        .padding(start = 4.dp, top = if (compact) 0.dp else 3.dp)
                        .width(70.dp).rotate(-6f).drawBehind {
                            drawRoundRect(Color(0x18848879), Offset(4.dp.toPx(), 5.dp.toPx()), size, CornerRadius(5.dp.toPx()))
                        },
                    aspectRatio = 70f / 102f,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 4.dp)) {
                    Text("接着这一页", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, letterSpacing = .5.sp)
                    Text(book.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(book.author, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Button(onClick = onContinue, Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
                        Text(if (book.lastOpenedAt != null) "继续阅读" else "开始阅读", fontSize = 13.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = if (compact) 1.dp else 9.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(2.dp).background(colors.outlineVariant)) {
                    Box(Modifier.fillMaxWidth(progress).height(2.dp).background(colors.onSurfaceVariant))
                }
                Text(shelfStatus(book), style = MaterialTheme.typography.labelMedium, fontSize = 10.sp, color = colors.onSurfaceVariant)
            }
        }
    }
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
                if (groups.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 180.dp)) {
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
