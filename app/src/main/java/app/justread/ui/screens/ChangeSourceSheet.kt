package app.justread.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.data.*
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChangeSourceSettings
import app.justread.ui.ChangeRequest
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.rememberChapterConfirmation
import app.justread.ui.theme.BadgeRadius
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.SourceCardRadius
import app.justread.ui.theme.bodyGutter
import app.justread.ui.theme.designColors
import kotlinx.coroutines.launch

@Composable
private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, null)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MigrationFields(settings: ChangeSourceSettings, change: (ChangeSourceSettings) -> Unit) = with(settings) {
    Toggle("只保留同一作者", checkAuthor) { change(copy(checkAuthor = it)) }
    Toggle("单本候选按本章字数排序", sortByWordCount) { change(copy(sortByWordCount = it)) }
    HorizontalDivider()
    Text("整本换源时保留", style = MaterialTheme.typography.titleMedium)
    Toggle("阅读进度", migrateReadingProgress) { change(copy(migrateReadingProgress = it)) }
    Toggle("作者", migrateAuthor) { change(copy(migrateAuthor = it)) }
    Toggle("封面", migrateCover) { change(copy(migrateCover = it)) }
    Toggle("分类", migrateCategory) { change(copy(migrateCategory = it)) }
    Toggle("简介", migrateRemark) { change(copy(migrateRemark = it)) }
    Toggle("换源成功后清除原网络书缓存", deleteCachedChapters) { change(copy(deleteCachedChapters = it)) }
}

/**
 * 展示换源选项、查找进度和候选。选定候选后由 ViewModel 校验正文并应用结果。
 * [autoStart] 为真时打开即按全部可用来源查找（阅读页换源，参考 read-pilot）；
 * [topContent] 显示在候选之前，用于放本机版本等附加入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeSourceSheet(
    model: LibraryViewModel, ids: List<String>, onClose: () -> Unit,
    singleMode: String? = null, onSwitched: (Book, String) -> Unit = { _, _ -> },
    autoStart: Boolean = false,
    topContent: (@Composable () -> Unit)? = null,
) {
    val single = singleMode != null
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val books = remember(ids, file.books) { file.books.filter { it.id in ids && it.inShelf } }
    val current = books.firstOrNull()
    val currentSource = remember(file.sources, current?.sourceId) {
        file.sources.firstOrNull { it.url == current?.sourceId }
    }
    val task = model.sourceChanges
    val input = task.request?.takeIf { it.ids == ids && it.single == single }
    val preview = if (input == null) null else task.preview
    val pending = task.searching && input != null
    val scope = rememberCoroutineScope()
    val confirm = rememberChapterConfirmation()
    var applying by remember { mutableStateOf(false) }
    var background by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(input?.options ?: file.changeSource) }
    var expanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf(input?.keyword ?: current?.title.orEmpty()) }
    var selected by remember { mutableStateOf(input?.sources.orEmpty()) }
    var omitted by remember { mutableStateOf(emptySet<String>()) }
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ChangeSummary?>(null) }
    var mode by remember { mutableStateOf(singleMode ?: "book") }
    var byName by remember { mutableStateOf(false) }
    val sources = remember(file.sources, current, single) {
        file.sources.filter { it.enabled && it.searchUrl.isNotBlank() && (!single || it.url != current?.sourceId) }.sortedBy { it.customOrder }
    }
    val filtered = remember(sources, filter) { filterSources(sources, emptyList(), filter, "all", "all") }
    val targets = selected.intersect(sources.mapTo(hashSetOf()) { it.url })
    val matches = preview.orEmpty().count { it.candidates.isNotEmpty() && it.book.id !in omitted }
    val clearsNetworkCache = mode == "book" && input?.options?.deleteCachedChapters == true
    // 阅读页换源打开即搜索：默认全部可用来源，之后可用「重新选择」缩小范围。
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(autoStart, input) {
        if (!autoStart || autoStarted || input != null) return@LaunchedEffect
        autoStarted = true
        val all = sources.mapTo(hashSetOf()) { it.url }
        if (all.isEmpty()) return@LaunchedEffect
        selected = all
        status = ""
        omitted = emptySet()
        task.start(ChangeRequest(ids, all, settings, single, keyword.takeIf { single }))
    }
    fun close() {
        if (applying) return
        if (!background && input != null) task.clear()
        onClose()
    }
    DisposableEffect(Unit) { onDispose {
        if (!background && task.request?.let { it.ids == ids && it.single == single } == true) task.clear()
    } }
    fun apply(rows: List<SourceChange>) {
        if (applying || input == null) return
        applying = true
        scope.launch {
            try {
                var completed: Book? = null
                val summary = applySourceChanges(rows) { item, picked ->
                    status = "正在验证《${item.book.title}》的目标正文…"
                    model.applyChange(item, picked, mode, input.options, confirm)?.also { completed = it }
                }
                if (single && completed != null) {
                    task.clear()
                    onSwitched(checkNotNull(completed), mode)
                } else if (single) status = summary.reasons.firstOrNull() ?: "已保留原版。"
                else result = summary
            } finally { applying = false }
        }
    }
    val state = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(
        onDismissRequest = ::close,
        sheetState = state,
        sheetGesturesEnabled = false,
        shape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        SheetFrame(if (single) "切换书源" else "批量换源", onClose = ::close, scrollable = false, footer = {
            // 失败说的是刚操作的候选，留在视口内，不要求用户滚回列表顶部。
            if (single && !applying && preview != null && status.isNotBlank()) {
                Text(status, Modifier.padding(horizontal = bodyGutter, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (!single && !applying && result == null && preview != null && clearsNetworkCache && matches > 0) {
                Text("成功换源的网络书将清空原缓存。", Modifier.padding(horizontal = bodyGutter, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                applying -> Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        status,
                        Modifier.padding(horizontal = bodyGutter, vertical = 14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                result != null -> StickyActions("完成", ::close)
                pending -> StickyActions("取消查找", { task.clear() }, secondaryLabel = "后台继续", onSecondary = { background = true; close() })
                preview == null -> StickyActions("查找 · ${targets.size} 个源", {
                    status = ""; omitted = emptySet()
                    task.start(ChangeRequest(ids, targets, settings, single, keyword.takeIf { single }))
                }, targets.isNotEmpty() && (!single || keyword.isNotBlank()), "取消", ::close)
                single -> StickyActions("重新选择来源", { task.clear(); status = "" }, secondaryLabel = "关闭", onSecondary = ::close)
                else -> StickyActions("确认换源 · $matches", {
                    apply(preview.map { if (it.book.id in omitted) it.copy(candidates = emptyList()) else it })
                }, matches > 0, "重新选择", { task.clear() })
            }
        }) {
            topContent?.invoke()
            val outcome = result
            val modeOptions = listOfNotNull("book" to "整本", if (current?.remote == true) "chapter" to "本章" else null, "copy" to "副本")
            val applyLabel = when (mode) {
                "chapter" -> "替换本章"
                "copy" -> "存为副本"
                else -> "整本换源"
            }
            when {
                outcome != null -> {
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Notice("已换源 ${outcome.changed} 本 · 失败 ${outcome.failed} 本 · 跳过 ${outcome.skipped} 本") }
                        items(outcome.reasons) {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                pending -> {
                    // 搜索中就把已经找到的候选展示出来，不必等 1000 多个书源全部跑完。
                    val rows = if (single) {
                        task.partial.firstOrNull { it.book.id == current?.id }?.candidates.orEmpty()
                    } else emptyList()
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                BusyBar(true)
                                Notice(task.status)
                            }
                        }
                        if (rows.isNotEmpty()) {
                            item { SectionLabel("候选书源 · ${rows.size}") }
                            item {
                                ChipRow(
                                    modeOptions,
                                    modeOptions.firstOrNull { it.first == mode } ?: modeOptions.first(),
                                    { it.second },
                                    { mode = it.first },
                                )
                            }
                            items(rows, key = { it.source.url }) { row ->
                                CandidateRow(
                                    model, row, file.sources.firstOrNull { it.url == row.source.url }?.enabled == true,
                                    applyLabel, clearsNetworkCache && current?.remote == true,
                                ) {
                                    current?.let { book -> apply(listOf(SourceChange(book, listOf(row)))) }
                                }
                            }
                        }
                    }
                }
                preview == null -> {
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (input != null && task.status.isNotBlank()) item { Notice(task.status) }
                        item {
                            if (single) OutlinedTextField(keyword, { keyword = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("搜索书名") })
                            else Text("已选 ${books.size} 本。跳过本地书与当前来源，先比对目录，确认后再换源。", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起换源选项" else "换源选项与保留项") }
                            if (expanded) {
                                MigrationFields(settings) { settings = it }
                                TextButton(onClick = { model.saveChangeSettings(settings); expanded = false }) { Text("保存换源选项") }
                            }
                            OutlinedTextField(filter, { filter = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("筛选名称、地址或分组") })
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton(onClick = { selected = selected + filtered.map { it.url } }) { Text("选择筛选结果") }
                                TextButton(onClick = { selected = emptySet() }) { Text("清空") }
                                val group = currentSource?.sourceTags()?.toSet().orEmpty()
                                if (single && group.isNotEmpty()) TextButton(onClick = {
                                    selected = sources.filter { it.sourceTags().any(group::contains) }.mapTo(hashSetOf()) { it.url }
                                }) { Text("同分组") }
                            }
                            if (filtered.isEmpty()) Text("没有匹配的其他可搜索书源。")
                        }
                        items(filtered, key = { it.url }) { source ->
                            Toggle(source.name, source.url in selected) { selected = if (it) selected + source.url else selected - source.url }
                        }
                    }
                }
                else -> {
                    // 摘要和筛选随候选一起滚动，让窄屏和大字模式仍能访问末尾操作。
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (single && current != null) {
                            item {
                                val colors = MaterialTheme.colorScheme
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(SourceCardRadius),
                                    color = colors.secondaryContainer,
                                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.22f)),
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(current.title, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        if (current.author.isNotBlank()) {
                                            Text(current.author, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                        currentSource?.let {
                                            Text("当前来源 · ${it.name}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                        if (single) {
                            item {
                                ChipRow(modeOptions, modeOptions.firstOrNull { it.first == mode } ?: modeOptions.first(), { it.second }, { mode = it.first })
                            }
                            val rows = preview.firstOrNull()?.candidates.orEmpty()
                            if (rows.isEmpty()) {
                                item { Notice("未找到同名书，${preview.sumOf { it.failures }} 个书源请求失败。") }
                            } else {
                                item {
                                    TextButton(onClick = { byName = !byName }) { Text(if (byName) "恢复默认排序" else "按书源名称排序") }
                                }
                            }
                            items(if (byName) rows.sortedBy { it.source.name } else rows, key = { it.source.url }) { row ->
                                CandidateRow(
                                    model, row, file.sources.firstOrNull { it.url == row.source.url }?.enabled == true,
                                    applyLabel, clearsNetworkCache && current?.remote == true,
                                ) {
                                    apply(listOf(preview.first().copy(candidates = listOf(row))))
                                }
                            }
                        } else {
                            item {
                                Notice("可迁移 ${preview.count { it.status == ChangeStatus.Matched }} 本 · 未找到 ${preview.count { it.status == ChangeStatus.Missing }} 本 · 跳过 ${preview.count { it.status == ChangeStatus.Skipped }} 本")
                            }
                            items(preview, key = { it.book.id }) { item ->
                                val name = item.book.title
                                val picked = item.candidates.firstOrNull()
                                if (picked != null) Toggle("$name\n${picked.source.name} · ${picked.book.chapters.size} 章", item.book.id !in omitted) {
                                    omitted = if (it) omitted - item.book.id else omitted + item.book.id
                                } else Text(if (item.status == ChangeStatus.Skipped) "$name · 本地书，已跳过" else "$name · 未找到同名书（${item.failures} 个源失败）", Modifier.padding(vertical = 12.dp))
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(
    model: LibraryViewModel,
    row: Candidate,
    enabled: Boolean,
    applyLabel: String,
    clearsCache: Boolean,
    apply: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    val source = row.source
    val colors = MaterialTheme.colorScheme
    val words = if (row.words > 0) "本章 ${row.words} 字" else "字数未知"
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SourceCardRadius),
        color = if (enabled) colors.surface else colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (row.book.author.isNotBlank()) {
                Text(row.book.author, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(
                "${row.book.chapters.size} 章 · $words",
                modifier = Modifier.background(colors.surfaceVariant, RoundedCornerShape(BadgeRadius))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            HorizontalDivider(color = colors.outlineVariant)
            if (clearsCache && enabled) {
                Text("成功后将清空原网络书缓存。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    TextButton(onClick = { menu = true }, enabled = enabled) { Text("更多") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("置顶书源") }, { menu = false; model.moveSource(source.url, SourceMove.Top, null) })
                        DropdownMenuItem({ Text("置底书源") }, { menu = false; model.moveSource(source.url, SourceMove.Bottom, null) })
                        DropdownMenuItem({ Text("停用书源") }, { menu = false; model.setSourceEnabled(source.url, false) })
                        DropdownMenuItem({ Text("删除书源") }, { menu = false; remove = true })
                    }
                }
                PrimaryButton(if (enabled) applyLabel else "不可用", apply, enabled = enabled && !model.busy)
            }
        }
    }
    if (remove) ConfirmDialog("删除书源？", "删除 ${source.name} 的配置，保留书架、缓存和笔记。", "删除",
        { remove = false; model.deleteSource(source.url) }, { remove = false }, danger = true)
}
