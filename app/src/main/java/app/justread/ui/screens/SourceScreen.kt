package app.justread.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.data.SourceListChange
import app.justread.domain.BookSource
import app.justread.domain.SourceCheckPlan
import app.justread.domain.SourceCheckRecord
import app.justread.source.RuleEngine
import app.justread.ui.DesignIcon
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.theme.ButtonRadius
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.SearchFieldRadius
import app.justread.ui.theme.SourceCardRadius
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SourceUndo(val message: String, val kind: String, val sources: List<BookSource>)

private data class SourceConfirm(
    val title: String,
    val body: String,
    val label: String,
    val danger: Boolean,
    val kind: String,
    val sources: List<BookSource>,
)

private val sourceFilters = listOf(
    "all" to "全部",
    "enabled" to "已启用",
    "disabled" to "已停用",
    "exploreOn" to "发现已开",
    "exploreOff" to "发现已关",
    "invalid" to "有失效标记",
    "failed" to "历史失败",
    "unchecked" to "未检测",
)

@Composable
private fun SourceSortMenu(sort: SourceListSort, grouped: Boolean, model: LibraryViewModel) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconAction(R.drawable.ic_design_sort, "书源排序，当前：${sort.label}") { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("按域名分组") },
                trailingIcon = { if (grouped) Icon(Icons.Outlined.Check, "已选中") },
                onClick = { expanded = false; model.groupSourcesByDomain(!grouped) },
            )
            HorizontalDivider()
            SourceListSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = { if (option == sort) Icon(Icons.Outlined.Check, "已选中") },
                    onClick = {
                        expanded = false
                        model.setSourceListSort(option.name.lowercase())
                    },
                )
            }
        }
    }
}

/** 展示并筛选已保存书源。批量管理作用于当前结果中的选中项，配置变更交给 ViewModel 持久化。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourcePage(model: LibraryViewModel, onBack: () -> Unit, initialImport: Boolean = false) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var group by rememberSaveable { mutableStateOf("all") }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var detailUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var editUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var debugUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var importOpen by rememberSaveable { mutableStateOf(initialImport) }
    var groupPickerOpen by rememberSaveable { mutableStateOf(false) }
    var planOpen by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<SourceConfirm?>(null) }
    var undo by remember { mutableStateOf<SourceUndo?>(null) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    var groupAction by remember { mutableStateOf<Pair<Boolean, List<BookSource>>?>(null) }
    val sort = file.sourceSort()
    val grouped = file.sourceListGroupByDomain
    var ordered by remember(file.sources, sort, grouped) { mutableStateOf<List<BookSource>?>(null) }
    LaunchedEffect(file.sources, sort, grouped) {
        ordered = withContext(Dispatchers.Default) { file.sourceDisplayOrder() }
    }
    val groups = remember(file.sources) { sourceGroups(file.sources) }
    val activeGroup = if (group == "all" || group in groups) group else "all"
    val rows = ordered ?: file.sources
    val visible = remember(rows, file.checkHistory, query, filter, activeGroup) {
        filterManagedSources(rows, file.checkHistory, query, filter, activeGroup)
    }
    val domains = remember(grouped, visible) {
        if (grouped) visible.groupBy(::sourceDomain) else mapOf("" to visible)
    }
    val statusByUrl = remember(file.sources, file.checkHistory) {
        file.sources.associate { it.url to sourceStatus(latestCheck(file.checkHistory, it.url)) }
    }
    fun endSelection() {
        selecting = false
        selected = emptySet()
    }
    androidx.activity.compose.BackHandler(selecting && !importOpen && confirm == null) { endSelection() }
    val selection = rememberVisibleSelection(if (selecting) visible else emptyList(), BookSource::url, selected) {
        selected = it
    }
    val chosen = remember(visible, selection.checked, selecting) {
        sourceActionTargets(visible, if (selecting) selection.checked else null)
    }

    val context = LocalContext.current
    // Keep the confirmed scope in memory, never put rules or headers in saved instance state.
    var pendingExport by remember { mutableStateOf<List<BookSource>?>(null) }
    val canExport = ordered != null && progress == null && pendingExport == null && chosen.isNotEmpty()
    val exporter = rememberLauncherForActivityResult(CreateLocalDocument("application/json")) { uri ->
        val sources = pendingExport
        if (uri == null || sources == null) {
            pendingExport = null
            if (uri != null) model.message = "导出已中断，请重新选择书源。"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    writeDocument(context, uri, sourceDefinitionBytes(sources))
                }
                model.message = "已导出 ${sources.size} 个书源。"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                model.message = "导出失败，请检查书源和保存位置后重试。"
            } finally {
                pendingExport = null
            }
        }
    }

    fun askExport() {
        if (!canExport) return
        val target = when {
            selecting -> "所选"
            visible.size == file.sources.size -> "全部"
            else -> "筛选出的"
        }
        confirm = SourceConfirm(
            title = "导出$target ${chosen.size} 个书源？",
            body = "JSON 文件未加密。书源请求头可能包含 Cookie、令牌等敏感信息，请保存到可信位置。",
            label = "选择保存位置",
            danger = false,
            kind = "export",
            sources = chosen,
        )
    }

    fun batch(count: Int, apply: suspend () -> Unit) {
        if (progress != null || count == 0) return
        progress = 0 to count
        scope.launch {
            try {
                apply()
                endSelection()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                model.message = failure.message ?: "未保存书源变更，请重试。"
            } finally {
                progress = null
            }
        }
    }

    fun runToggle(sources: List<BookSource>, enabled: Boolean) {
        val changed = sources.filter { it.enabled != enabled }
        val verb = if (enabled) "启用" else "停用"
        if (changed.isEmpty()) {
            model.message = "所选书源已全部$verb。"
            return
        }
        batch(changed.size) {
            model.setSourcesEnabled(changed.mapTo(hashSetOf()) { it.url }, enabled)
            undo = SourceUndo("已$verb ${changed.size} 个书源。", "toggle", changed)
        }
    }

    fun runDelete(sources: List<BookSource>) = batch(sources.size) {
        model.deleteSources(sources.mapTo(hashSetOf()) { it.url })
        detailUrl = null
        undo = SourceUndo("已删除 ${sources.size} 个书源。", "delete", sources)
    }

    fun runUndo(task: SourceUndo) = batch(task.sources.size) {
        val restored = model.undoSourceChange(task.sources, task.kind == "delete")
        undo = null
        model.message = if (restored == 0) "没有可恢复的书源。" else "已恢复 $restored 个书源。"
    }

    fun askToggle(sources: List<BookSource>, enabled: Boolean) {
        if (sources.isEmpty()) return
        val changed = sources.count { it.enabled != enabled }
        confirm = SourceConfirm(
            title = "${if (enabled) "启用" else "停用"} $changed 个书源？",
            body = "已选 ${sources.size} 个，其中 $changed 个会更改。" +
                if (enabled) "启用后会参与检索；未检测的配置仍显示为未检测。" else "停用后不参与检索，书籍、阅读位置和笔记继续保留。",
            label = if (enabled) "确认启用" else "确认停用",
            danger = false,
            kind = if (enabled) "enable" else "disable",
            sources = sources,
        )
    }

    fun askExplore(enabled: Boolean) {
        val targets = chosen.filter { it.enabledExplore != enabled }
        if (targets.isEmpty()) return
        val label = if (enabled) "启用发现" else "停用发现"
        confirm = SourceConfirm(
            title = "为 ${targets.size} 个书源$label？",
            body = "只更改发现开关，不影响搜书。" + if (enabled) {
                "已启用且有发现地址的书源才会显示在发现页。"
            } else {
                "这些书源将从发现页隐藏。"
            },
            label = label,
            danger = false,
            kind = if (enabled) "exploreOn" else "exploreOff",
            sources = targets,
        )
    }

    fun askDelete(sources: List<BookSource>) {
        if (sources.isEmpty()) return
        val names = sources.take(4).joinToString("、") { it.name } + if (sources.size > 4) " 等 ${sources.size} 个" else ""
        val affected = file.books.count { book -> sources.any { it.url == book.sourceId } }
        confirm = SourceConfirm(
            title = "删除 ${sources.size} 个书源？",
            body = "$names\n\n" +
                (if (affected > 0) "关联 $affected 本书已缓存的正文仍可阅读，未缓存的章节需要重新选择书源。" else "这些书源会从配置列表移除。") +
                "书籍、阅读进度、书签和笔记都会保留。删除后可以撤销。",
            label = "删除 ${sources.size} 个",
            danger = true,
            kind = "delete",
            sources = sources,
        )
    }

    val checks = model.checkProgress
    val checkTargets = remember(chosen) { chosen.filter { it.enabled } }
    val checkLabel = if (selecting) "检测所选" else "检测当前结果"
    fun askCheck(sources: List<BookSource>, label: String) {
        if (sources.isEmpty() || model.busy) return
        confirm = SourceConfirm(
            title = "$label · ${sources.size} 个已启用书源？",
            body = sources.take(3).joinToString("、") { it.name.take(24) } + (if (sources.size > 3) "等" else "") +
                "\n将联网校验，最多同时检测 4 个。取消时放弃本次结果，不影响定时计划。",
            label = label, danger = false, kind = "check", sources = sources,
        )
    }

    fun change(sources: List<BookSource>, action: SourceListChange) = batch(sources.size) {
        val changed = model.changeSources(sources, action)
        model.message = "已更改 $changed / ${sources.size} 个书源，已跳过未变或已更新的配置。"
    }

    groupAction?.let { (add, targets) ->
        SourceGroupDialog(add, targets, file.sources, onApply = { action ->
            groupAction = null
            change(targets, action)
        }, onClose = { groupAction = null })
    }

    TaskPage(
        title = "书源管理",
        subtitle = "${file.sources.count { it.enabled }} 个启用 · 共 ${file.sources.size} 个",
        onBack = { if (selecting) endSelection() else onBack() },
        actions = {
            TextButton(
                onClick = { if (selecting) endSelection() else selecting = true },
                enabled = progress == null,
            ) {
                Text(if (selecting) "完成" else "批量")
            }
            Button(
                onClick = { importOpen = true },
                enabled = progress == null,
                modifier = Modifier.heightIn(min = MinTouchTarget),
                shape = RoundedCornerShape(ButtonRadius),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("导入", maxLines = 1)
            }
        },
        bottomBar = {
            if (checks != null) {
                SourceCheckBar(checks, model::cancelSourceChecks)
            } else if (selecting) {
                SourceSelectionBar(
                    selection = selection,
                    compact = WindowInsets.ime.getBottom(LocalDensity.current) > 0,
                    progress = progress,
                    onChange = { selected = it },
                ) { compact ->
                    SourceBatchMenu(
                        compact = compact,
                        enabled = progress == null && chosen.isNotEmpty() && ordered != null && !model.busy,
                        canExport = canExport,
                        checkCount = checkTargets.size,
                        selection = chosen,
                        onCheck = { askCheck(checkTargets, checkLabel) },
                        onExplore = ::askExplore,
                        onGroup = { groupAction = it to chosen },
                        onClear = {
                            confirm = SourceConfirm(
                                "清除所选 ${chosen.size} 个书源的失效标记？", "仅清除失效分组和错误备注，保留历史检测记录。",
                                "清除标记", false, "clear", chosen,
                            )
                        },
                        onEnable = { askToggle(chosen, true) },
                        onDisable = { askToggle(chosen, false) },
                        onExport = ::askExport,
                        onDelete = { askDelete(chosen) },
                    )
                }
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { BusyBar(model.busy || ordered == null || pendingExport != null) }
            item {
                val colors = MaterialTheme.colorScheme
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索名称、地址或分组") },
                    leadingIcon = { DesignIcon(R.drawable.ic_design_search, tint = colors.primary) },
                    singleLine = true,
                    shape = RoundedCornerShape(SearchFieldRadius),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceVariant,
                        unfocusedContainerColor = colors.surfaceVariant,
                        unfocusedBorderColor = colors.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                ChipRow(
                    options = sourceFilters,
                    selected = sourceFilters.first { it.first == filter },
                    label = { it.second },
                    onSelect = { filter = it.first },
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        TextButton(onClick = { groupPickerOpen = true }) {
                            Text(
                                if (activeGroup == "all") "全部分组" else "分组：$activeGroup",
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        "${visible.size} 个结果",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SourceSortMenu(sort, grouped, model)
                    if (!selecting) {
                        TextButton(onClick = ::askExport, enabled = canExport) { Text("导出") }
                    }
                }
            }
            undo?.let { task ->
                item {
                    UndoBar(
                        message = task.message,
                        onUndo = { runUndo(task) },
                        onDismiss = { undo = null },
                    )
                }
            }
            item {
                OutlinedButton(
                    onClick = { askCheck(checkTargets, checkLabel) },
                    enabled = !model.busy && ordered != null && checkTargets.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("$checkLabel · 已启用 ${checkTargets.size} 个") }
            }
            item {
                HealthPlanCard(
                    plan = file.checkPlan,
                    history = file.checkHistory,
                    expanded = planOpen,
                    onToggleExpanded = { planOpen = !planOpen },
                    onPlan = { enabled, hours -> model.updateCheckPlan(enabled, hours, file.checkPlan.retryTransient) },
                    onRetry = { model.updateCheckPlan(file.checkPlan.enabled, file.checkPlan.intervalHours, it) },
                )
            }
            if (visible.isEmpty()) {
                item {
                    if (file.sources.isEmpty()) {
                        EmptyState(
                            icon = R.drawable.ic_design_source,
                            title = "先放进一个书源",
                            text = "可以使用书源链接，也可以导入 JSON 内容或文件。",
                        ) {
                            Button(onClick = { importOpen = true }) { Text("导入书源") }
                        }
                    } else {
                        EmptyState(
                            icon = R.drawable.ic_design_search,
                            title = "没有符合条件的书源",
                            text = "试试其他名称，或清除当前筛选。",
                        ) {
                            OutlinedButton(
                                onClick = {
                                    query = ""
                                    filter = "all"
                                    group = "all"
                                },
                            ) {
                                Text("清除筛选")
                            }
                        }
                    }
                }
            } else {
                domains.forEach { (domain, members) ->
                    if (grouped) item { Text(domain, style = MaterialTheme.typography.labelLarge) }
                    items(members, key = { it.url }) { source ->
                        SourceItem(
                            source = source,
                            status = statusByUrl[source.url] ?: sourceStatus(null),
                            selecting = selecting,
                            checked = source.url in selection.checked,
                            onChecked = { checked ->
                                selected = if (checked) selected + source.url else selected - source.url
                            },
                            onOpen = { detailUrl = source.url },
                            onToggle = { model.setSourceEnabled(source.url, it) },
                        )
                    }
                }
            }
            item {
                Text(
                    "启用仅控制是否参与检索；检测记录与当前可用状态分开显示。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (model.debugLog.isNotEmpty()) {
                item { DebugLogCard(model.debugLog) }
            }
        }
    }

    if (groupPickerOpen) {
        AlertDialog(
            onDismissRequest = { groupPickerOpen = false },
            title = { Text("按分组筛选") },
            text = {
                LazyColumn {
                    items(listOf("all") + groups) { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    group = option
                                    groupPickerOpen = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = option == activeGroup,
                                onClick = {
                                    group = option
                                    groupPickerOpen = false
                                },
                            )
                            Text(if (option == "all") "全部分组" else option)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { groupPickerOpen = false }) { Text("关闭") } },
        )
    }

    confirm?.let { pending ->
        ConfirmDialog(
            title = pending.title,
            body = pending.body,
            confirmLabel = pending.label,
            danger = pending.danger,
            onConfirm = {
                val sources = pending.sources
                val kind = pending.kind
                confirm = null
                when (kind) {
                    "export" -> if (pendingExport == null) {
                        pendingExport = sources
                        try {
                            exporter.launch("只看书_书源_${System.currentTimeMillis()}.json")
                        } catch (_: Exception) {
                            pendingExport = null
                            model.message = "无法打开文件选择器，请检查系统文件应用。"
                        }
                    }
                    "delete" -> {
                        detailUrl = null
                        runDelete(sources)
                    }
                    "enable", "disable" -> runToggle(sources, kind == "enable")
                    "exploreOn", "exploreOff" -> change(sources, SourceListChange.Explore(kind == "exploreOn"))
                    "clear" -> change(sources, SourceListChange.ClearInvalid)
                    "check" -> model.checkSources(sources, pending.label)
                }
            },
            onDismiss = { confirm = null },
        )
    }

    if (importOpen) {
        SourceImportSheet(model = model, onClose = { importOpen = false })
    }

    val detailSource = detailUrl?.let { url -> file.sources.find { it.url == url } }
    if (detailSource != null) {
        SourceDetailSheet(
            source = detailSource,
            status = statusByUrl[detailSource.url] ?: sourceStatus(null),
            record = latestCheck(file.checkHistory, detailSource.url),
            bookCount = file.books.count { it.sourceId == detailSource.url },
            busy = model.busy,
            actions = {
                val manual = sort == SourceListSort.Manual && !grouped && visible.size == file.sources.size
                SourceDetailActions(
                    source = detailSource,
                    manual = if (manual) ordered.orEmpty() else emptyList(),
                    onExplore = { change(listOf(detailSource), SourceListChange.Explore(it)) },
                    onMove = { move, anchor ->
                        detailUrl = null
                        model.moveSource(detailSource.url, move, anchor)
                    },
                )
            },
            onClose = { detailUrl = null },
            onEdit = {
                detailUrl = null
                editUrl = detailSource.url
            },
            onToggle = { model.setSourceEnabled(detailSource.url, it) },
            onCheck = {
                detailUrl = null
                askCheck(listOf(detailSource), "检测此书源")
            },
            onDebug = {
                detailUrl = null
                debugUrl = detailSource.url
                model.debugSource(detailSource.url)
            },
            onDelete = { askDelete(listOf(detailSource)) },
        )
    }

    val editing = editUrl?.let { url -> file.sources.find { it.url == url } }
    if (editing != null) {
        SourceEditSheet(
            source = editing,
            onClose = { editUrl = null },
            onSave = { name, groupInput, search, explore, commentInput ->
                val groupChanged = groupInput.trim() != sourceGroupLabel(editing)
                val cleanComment = editing.comment.lineSequence()
                    .filterNot { it.trim().startsWith("// Error:") }
                    .joinToString("\n")
                    .trim()
                model.updateSource(
                    editing.url,
                    name,
                    if (groupChanged) groupInput else editing.group,
                    search,
                    explore,
                    if (commentInput.trim() != cleanComment) commentInput else editing.comment,
                )
                editUrl = null
            },
            onSaveRules = { bookList, chapterList, content ->
                model.updateSourceRules(editing.url, bookList, chapterList, content)
                editUrl = null
            },
        )
    }

    val debugging = debugUrl?.let { url -> file.sources.find { it.url == url } }
    if (debugging != null) {
        SourceDebugSheet(
            source = debugging,
            text = model.debugText,
            busy = model.busy,
            onClose = { debugUrl = null },
            onRun = { model.debugSource(debugging.url) },
        )
    }
}

@Composable
private fun SourceItem(
    source: BookSource,
    status: SourceStatus,
    selecting: Boolean,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val narrow = LocalNarrowLayout.current
    val ink = if (source.enabled) colors.onSurface else colors.onSurfaceVariant
    val selection = if (selecting) {
        Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChecked)
    } else {
        Modifier.clickable(onClick = onOpen)
    }
    val border = if (checked) colors.primary.copy(alpha = 0.22f).compositeOver(colors.outlineVariant) else colors.outlineVariant
    Surface(
        modifier = Modifier.fillMaxWidth().then(selection),
        shape = RoundedCornerShape(SourceCardRadius),
        color = if (checked) colors.secondaryContainer else colors.surface,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            Modifier
                .drawBehind {
                    if (checked) drawRect(colors.primary, size = Size(3.dp.toPx(), size.height))
                }
                .padding(horizontal = if (narrow) 8.dp else 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 10.dp),
        ) {
            if (selecting) {
                Box(Modifier.size(MinTouchTarget), contentAlignment = Alignment.Center) {
                    Checkbox(checked = checked, onCheckedChange = null)
                }
            }
            Box(
                Modifier
                    .size(width = if (narrow) 34.dp else 40.dp, height = if (narrow) 40.dp else 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (source.enabled) colors.secondaryContainer else colors.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(sourceInitial(source.name), style = MaterialTheme.typography.titleMedium,
                    color = if (source.enabled) colors.primary else colors.onSurfaceVariant)
            }
            // 名称和分组只占剩余宽度，给复选框和开关留足空间。
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    source.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    source.url.substringAfter("://").substringBefore('/').substringBefore('#').substringBefore('?'),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(status.label, status.tone)
                    Text(
                        sourceGroupLabel(source),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!selecting) Switch(checked = source.enabled, onCheckedChange = onToggle)
        }
    }
}

/** 书源与订阅定义的底栏。紧凑时将操作放在选择摘要右侧，给列表保留滚动空间。 */
@Composable
internal fun <K> SourceSelectionBar(
    selection: VisibleSelection<K>,
    compact: Boolean,
    progress: Pair<Int, Int>? = null,
    onChange: (Set<K>) -> Unit,
    actions: @Composable (compact: Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val canSelectAll = progress == null && selection.visibleCount > 0
    val allSelected = selection.allChecked
    Surface(color = colors.surface) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = colors.outlineVariant)
            Column(Modifier.padding(start = bodyGutter, end = bodyGutter, bottom = 8.dp)) {
                // 把选择摘要放在独立一行，窄屏下操作按钮仍可占满底栏宽度。
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = MinTouchTarget)
                            .toggleable(allSelected, enabled = canSelectAll, role = Role.Checkbox) {
                                onChange(selection.toggleAll())
                            },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = allSelected, onCheckedChange = null, enabled = canSelectAll)
                        Text(
                            if (allSelected) "取消全选" else if (compact) "全选" else "全选当前结果",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (canSelectAll) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onChange(selection.inverted()) }, enabled = canSelectAll) { Text("反选") }
                    Text(
                        if (progress != null) "正在处理 ${progress.second} 个"
                        else "已选 ${selection.checked.size} / ${selection.visibleCount}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                    // 输入法打开时把批量操作收进菜单，为搜索和可选择的来源留足空间。
                    if (compact) actions(true)
                }
                if (!compact) actions(false)
            }
        }
    }
}

@Composable
private fun HealthPlanCard(
    plan: SourceCheckPlan,
    history: List<SourceCheckRecord>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPlan: (Boolean, Int) -> Unit,
    onRetry: (Boolean) -> Unit,
) {
    val summary = when {
        !plan.enabled || plan.intervalHours <= 0 -> "已关闭"
        plan.intervalHours >= 24 -> "每天检查已启用的书源"
        else -> "每 ${plan.intervalHours} 小时检查已启用的书源"
    }
    GroupCard {
        TaskRow(
            icon = R.drawable.ic_design_clock,
            title = "定时校验",
            subtitle = summary,
            onClick = onToggleExpanded,
        )
        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipRow(
                    options = listOf(6, 24, 0),
                    selected = if (plan.enabled) plan.intervalHours else 0,
                    label = { hours -> if (hours == 0) "关闭定时" else if (hours >= 24) "每天" else "每 $hours 小时" },
                    onSelect = { hours -> if (hours == 0) onPlan(false, 0) else onPlan(true, hours) },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(plan.retryTransient, onRetry)
                    Text("网络波动时重试一次", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "定时校验只在应用进程里轮换最多 16 条书源，最多 4 条同时进行。结果只代表检测当时，不等于当前可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                history.take(5).forEach { record ->
                    Text(
                        "${record.sourceName} · ${sourceStatus(record).label} · ${record.stage} · ${record.summary} · ${stampLabel(record.at)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DebugLogCard(log: List<String>) {
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("最近的调试记录", style = MaterialTheme.typography.titleMedium)
            log.take(3).forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceDetailSheet(
    source: BookSource,
    status: SourceStatus,
    record: SourceCheckRecord?,
    bookCount: Int,
    busy: Boolean,
    actions: @Composable () -> Unit,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onDebug: () -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(title = "书源详情", onClose = onClose) {
            Text(source.name, style = MaterialTheme.typography.headlineMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusPill(status.label, status.tone)
                Text(
                    if (source.enabled) "已启用" else "已停用",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FactRow("地址", source.url)
            FactRow("分组", sourceGroupLabel(source))
            FactRow("关联书籍", "$bookCount 本")
            FactRow("内容范围", sourceCapability(source))
            FactRow(
                "检测记录",
                if (record == null) {
                    "没有记录"
                } else {
                    "${stampLabel(record.at)} · ${record.stage} · ${record.summary} · ${record.elapsedMs} ms" +
                        if (record.retries > 0) " · 重试 ${record.retries} 次" else ""
                },
            )
            actions()
            Notice(status.detail)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("编辑")
                }
                OutlinedButton(onClick = { onToggle(!source.enabled) }, modifier = Modifier.weight(1f)) {
                    Text(if (source.enabled) "停用" else "启用")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onCheck, enabled = source.enabled && !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("检测")
                }
                OutlinedButton(onClick = onDebug, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("调试")
                }
            }
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text("删除书源", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun FactRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceEditSheet(
    source: BookSource,
    onClose: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit,
    onSaveRules: (String, String, String) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var name by remember(source.url) { mutableStateOf(source.name) }
    var group by remember(source.url) { mutableStateOf(sourceGroupLabel(source).let { if (it == "未分组") "" else it }) }
    var search by remember(source.url) { mutableStateOf(source.searchUrl) }
    var explore by remember(source.url) { mutableStateOf(source.exploreUrl) }
    var comment by remember(source.url) {
        mutableStateOf(
            source.comment.lineSequence()
                .filterNot { it.trim().startsWith("// Error:") }
                .joinToString("\n")
                .trim(),
        )
    }
    var bookList by remember(source.url) { mutableStateOf("") }
    var chapterList by remember(source.url) { mutableStateOf("") }
    var content by remember(source.url) { mutableStateOf("") }
    fun current(section: String, field: String): String =
        RuleEngine.field(RuleEngine.ruleObject(source.rawJson, section), field)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(title = "编辑书源", onClose = onClose) {
            OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(group, { group = it }, label = { Text("分组，可留空") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(search, { search = it }, label = { Text("搜索地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(explore, { explore = it }, label = { Text("发现地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(comment, { comment = it }, label = { Text("备注") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            OutlinedButton(
                onClick = { onSave(name, group, search, explore, comment) },
                enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("保存基本信息")
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "规则留空表示不修改。规则只作为配置保存，不执行其中的脚本。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                bookList,
                { bookList = it },
                label = { Text("搜索列表规则") },
                placeholder = { Text(current("ruleSearch", "bookList").ifBlank { "未设置" }) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                chapterList,
                { chapterList = it },
                label = { Text("目录列表规则") },
                placeholder = { Text(current("ruleToc", "chapterList").ifBlank { "未设置" }) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                content,
                { content = it },
                label = { Text("正文规则") },
                placeholder = { Text(current("ruleContent", "content").ifBlank { "未设置" }) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { onSaveRules(bookList, chapterList, content) },
                enabled = bookList.isNotBlank() || chapterList.isNotBlank() || content.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("保存规则")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceDebugSheet(
    source: BookSource,
    text: String?,
    busy: Boolean,
    onClose: () -> Unit,
    onRun: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(title = "调试 · ${source.name}", onClose = onClose) {
            Text(
                "用关键词“的”请求这条书源的搜索地址，显示耗时、返回长度和开头内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onRun, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "正在请求…" else "重新请求")
            }
            if (text.isNullOrBlank()) {
                Text(
                    if (busy) "正在请求…" else "还没有返回内容。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}
