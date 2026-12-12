package app.justread.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import app.justread.ui.rememberChapterConfirmation
import kotlinx.coroutines.CancellationException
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeSourceSheet(
    model: LibraryViewModel, ids: List<String>, onClose: () -> Unit,
    singleMode: String? = null, onSwitched: (Book, String) -> Unit = { _, _ -> },
) {
    val single = singleMode != null
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val books = remember(ids, file.books) { file.books.filter { it.id in ids && it.inShelf } }
    val current = books.firstOrNull()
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
    ModalBottomSheet(onDismissRequest = ::close, sheetState = state, sheetGesturesEnabled = false,
        containerColor = MaterialTheme.colorScheme.surface) {
        SheetFrame(if (single) "查找同名书" else "批量换源", onClose = ::close, scrollable = false, footer = {
            when {
                applying -> Text(status, Modifier.padding(18.dp))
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
            val outcome = result
            when {
                outcome != null -> {
                    Text("已换源 ${outcome.changed} 本 · 失败 ${outcome.failed} 本 · 跳过 ${outcome.skipped} 本")
                    LazyColumn { items(outcome.reasons) { Text(it, Modifier.padding(vertical = 6.dp)) } }
                }
                pending -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(task.status) }
                preview == null -> {
                    if (input != null && task.status.isNotBlank()) Notice(task.status)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                val group = file.sources.firstOrNull { it.url == current?.sourceId }?.sourceTags()?.toSet().orEmpty()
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
                    if (settings.deleteCachedChapters && mode == "book") Notice("成功换源的网络书将清空原缓存。", tone = StatusTone.Warn)
                    if (status.isNotBlank()) Text(status, color = MaterialTheme.colorScheme.error)
                    if (single) {
                        val options = listOfNotNull("book" to "整本", if (current?.remote == true) "chapter" to "本章" else null, "copy" to "副本")
                        ChipRow(options, options.firstOrNull { it.first == mode } ?: options.first(), { it.second }, { mode = it.first })
                        val rows = preview.firstOrNull()?.candidates.orEmpty()
                        if (rows.isEmpty()) Text("未找到同名书，${preview.sumOf { it.failures }} 个书源请求失败。")
                        else TextButton(onClick = { byName = !byName }) { Text(if (byName) "恢复默认排序" else "按书源名称排序") }
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(if (byName) rows.sortedBy { it.source.name } else rows, key = { it.source.url }) { row ->
                                CandidateRow(model, row, file.sources.firstOrNull { it.url == row.source.url }?.enabled == true) {
                                    apply(listOf(preview.first().copy(candidates = listOf(row))))
                                }
                            }
                        }
                    } else {
                        Text("可迁移 ${preview.count { it.status == ChangeStatus.Matched }} 本 · 未找到 ${preview.count { it.status == ChangeStatus.Missing }} 本 · 跳过 ${preview.count { it.status == ChangeStatus.Skipped }} 本")
                        LazyColumn(Modifier.weight(1f, fill = false)) {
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
private fun CandidateRow(model: LibraryViewModel, row: Candidate, enabled: Boolean, apply: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    val source = row.source
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${row.book.author} · ${row.book.chapters.size} 章 · ${if (row.words > 0) "本章 ${row.words} 字" else "字数未知"}", style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = apply, enabled = enabled && !model.busy) { Text(if (enabled) "使用" else "不可用") }
        Box {
            TextButton(onClick = { menu = true }, enabled = enabled) { Text("更多") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("置顶书源") }, { menu = false; model.moveSource(source.url, SourceMove.Top, null) })
                DropdownMenuItem({ Text("置底书源") }, { menu = false; model.moveSource(source.url, SourceMove.Bottom, null) })
                DropdownMenuItem({ Text("停用书源") }, { menu = false; model.setSourceEnabled(source.url, false) })
                DropdownMenuItem({ Text("删除书源") }, { menu = false; remove = true })
            }
        }
    }
    if (remove) ConfirmDialog("删除书源？", "删除 ${source.name} 的配置，保留书架、缓存和笔记。", "删除",
        { remove = false; model.deleteSource(source.url) }, { remove = false }, danger = true)
}
