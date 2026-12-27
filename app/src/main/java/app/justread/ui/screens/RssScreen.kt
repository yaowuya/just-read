package app.justread.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.RssSource
import app.justread.domain.SubscriptionDef
import app.justread.rss.RssFeedParser
import app.justread.rss.RssItem
import app.justread.rss.SubscriptionDefinitions
import app.justread.rss.SubscriptionPreview
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val subscriptionTypes = mapOf(0 to "书源", 1 to "RSS", 2 to "替换规则", 3 to "自动识别")
private val pageSlot = Regex("""\{\{\s*page\s*\}\}""")

/** 只在本地筛选和管理订阅。批量导出和删除限当前勾选项，用户主动获取或读取时才联网。 */
@Composable
internal fun SubscriptionsPage(model: LibraryViewModel, onBack: () -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    var showDefinitions by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableIntStateOf(-1) }
    var updateMark by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var openedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingSource by remember { mutableStateOf<RssSource?>(null) }
    var deletingDef by remember { mutableStateOf<SubscriptionDef?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var pendingRemoval by remember { mutableStateOf(emptyList<SubscriptionDef>()) }
    var request by remember { mutableStateOf<Job?>(null) }
    var batch by remember { mutableStateOf<SubscriptionPreview.Batch?>(null) }
    var from by remember { mutableStateOf<SubscriptionDef?>(null) }
    var previewOrigin by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(model) { onDispose { request?.cancel() } }

    fun fetch(def: SubscriptionDef) {
        if (model.busy || request?.isActive == true) return
        request = model.fetchSubscription(def.id) { preview ->
            when (preview) {
                is SubscriptionPreview.Books -> previewOrigin = "订阅获取 · ${def.name}"
                is SubscriptionPreview.Batch -> { from = def; batch = preview }
            }
        }
    }

    val sources = remember(file.rssSources, query) {
        val needle = query.trim()
        file.rssSources.filter {
            it.name.contains(needle, true) || it.url.contains(needle, true) || it.group.contains(needle, true)
        }.sortedBy { it.customOrder }
    }
    val definitions = remember(file.subscriptions, query, type, updateMark) {
        filterSubscriptions(file.subscriptions, query, type, updateMark)
    }
    val selection = rememberVisibleSelection(if (selecting) definitions else emptyList(), SubscriptionDef::id, selectedIds) {
        selectedIds = it
    }
    val targets = selectionTargets(definitions, if (selecting) selection.checked else null, SubscriptionDef::id)
    val filtered = query.isNotBlank() || showDefinitions && (type != -1 || updateMark != null)
    fun endSelection() { selectedIds = emptySet(); selecting = false }
    androidx.activity.compose.BackHandler(selecting) { endSelection() }
    val hasSaved = if (showDefinitions) file.subscriptions.isNotEmpty() else file.rssSources.isNotEmpty()
    val hasResults = if (showDefinitions) definitions.isNotEmpty() else sources.isNotEmpty()

    fun reviewLocal(preview: SubscriptionPreview.Batch) {
        from = null
        batch = preview
    }

    TaskPage(
        title = "订阅",
        onBack = { if (selecting) endSelection() else onBack() },
        actions = {
            if (showDefinitions) SubscriptionFileActions(
                model = model,
                exportRows = targets,
                filtered = filtered,
                onFinishSelection = if (selecting) ::endSelection else null,
                onPreview = ::reviewLocal,
            )
        },
        bottomBar = {
            if (selecting) {
                SourceSelectionBar(selection, compact = true, onChange = { selectedIds = it }) {
                    TextButton(
                        onClick = { pendingRemoval = targets },
                        enabled = targets.isNotEmpty() && !model.busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("删除") }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            ChipRow(
                options = listOf(false, true), selected = showDefinitions,
                label = { if (it) "订阅定义 ${file.subscriptions.size}" else "订阅源 ${file.rssSources.size}" },
                onSelect = { if (it != showDefinitions) { request?.cancel(); endSelection(); showDefinitions = it; query = "" } },
                modifier = Modifier.padding(start = bodyGutter, top = 12.dp, end = bodyGutter),
            )
            BusyBar(model.busy)
            key(showDefinitions) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (showDefinitions) {
                        item {
                            if (request?.isActive == true && model.busy) {
                                TextButton(onClick = { request?.cancel(); request = null }) { Text("取消获取") }
                            } else if (!selecting) {
                                Notice("自动更新标记仅作记录。点“手动获取”才会联网，预览确认后保存。")
                            }
                        }
                        if (!selecting) item { SubscriptionEditor(model, null) }
                    } else {
                        item { Notice("支持标准 RSS、Atom 和声明式列表规则。点“读取”后才会访问订阅站点。") }
                        item { AddRssSource(model, file.rssSources, ::reviewLocal) }
                    }
                    if (hasSaved) {
                        item {
                            OutlinedTextField(
                                value = query, onValueChange = { query = it },
                                placeholder = { Text(if (showDefinitions) "搜索名称或地址" else "搜索名称、地址或分组") },
                                leadingIcon = { DesignIcon(R.drawable.ic_design_search) },
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (showDefinitions) {
                        if (file.subscriptions.isNotEmpty()) {
                            item {
                                ChipRow(listOf(-1) + subscriptionTypes.keys, type,
                                    { subscriptionTypes[it] ?: "全部" }, { type = it })
                            }
                            item {
                                ChipRow(
                                    options = listOf(null, true, false),
                                    selected = updateMark,
                                    label = { when (it) {
                                        null -> "全部标记"
                                        true -> "有自动更新标记"
                                        false -> "无自动更新标记"
                                    } },
                                    onSelect = { updateMark = it },
                                )
                            }
                            if (!selecting) item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${definitions.size} 条定义", Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = { selecting = true }, enabled = hasResults && !model.busy) {
                                        Text("批量管理")
                                    }
                                }
                            }
                        }
                        items(definitions, key = { it.id }) { def ->
                            if (selecting) {
                                val checked = def.id in selection.checked
                                Row(
                                    Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                                        selectedIds = if (it) selectedIds + def.id else selectedIds - def.id
                                    }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Checkbox(checked, onCheckedChange = null)
                                    Column(Modifier.weight(1f)) {
                                        Text(def.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(def.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            } else SubscriptionCard(
                                model = model, def = def,
                                moveUp = !filtered && def != definitions.first(),
                                moveDown = !filtered && def != definitions.last(),
                                onFetch = { fetch(def) },
                                onDelete = { deletingDef = def },
                            )
                        }
                    } else {
                        items(sources, key = { it.url }) { source ->
                            RssSourceCard(source, onRead = { openedUrl = source.url }, onDelete = { deletingSource = source })
                        }
                    }
                    if (!hasResults) {
                        item {
                            EmptyState(
                                icon = R.drawable.ic_design_source,
                                title = when {
                                    filtered -> "没有匹配的订阅"
                                    showDefinitions -> "还没有订阅定义"
                                    else -> "还没有订阅"
                                },
                                text = when {
                                    filtered -> "试试其他关键词，或重置筛选。"
                                    showDefinitions -> "添加定义后，可以按需获取书源、RSS 或替换规则。"
                                    else -> "添加一个 RSS 或 Atom 地址，或从 JSON 保存订阅源。"
                                },
                            ) {
                                if (filtered) TextButton(onClick = {
                                    query = ""
                                    if (showDefinitions) {
                                        type = -1
                                        updateMark = null
                                    }
                                }) { Text("重置筛选") }
                            }
                        }
                    }
                }
            }
        }
    }

    deletingSource?.let { source ->
        ConfirmDialog("删除订阅源？", "从本机移除“${source.name}”，保留订阅定义。", "删除",
            onConfirm = { model.deleteRss(source.url); deletingSource = null },
            onDismiss = { deletingSource = null }, danger = true)
    }
    if (pendingRemoval.isNotEmpty()) {
        ConfirmDialog("删除选中的 ${pendingRemoval.size} 条订阅定义？", "只删除当前筛选结果里选中的定义。已导入的内容保留。", "删除",
            onConfirm = { model.deleteSubscriptions(pendingRemoval); pendingRemoval = emptyList(); endSelection() },
            onDismiss = { pendingRemoval = emptyList() }, danger = true)
    }
    deletingDef?.let { def ->
        ConfirmDialog("删除订阅定义？", "移除“${def.name}”的定义，保留已经导入的内容。", "删除",
            onConfirm = { model.deleteSubscription(def.id); deletingDef = null },
            onDismiss = { deletingDef = null }, danger = true)
    }
    batch?.let { preview ->
        SubscriptionReviewSheet(model, file, preview, from, onClose = { batch = null; from = null })
    }
    file.rssSources.find { it.url == openedUrl }?.let { source ->
        RssFeedSheet(model, source, onClose = { openedUrl = null })
    }
    previewOrigin?.let { origin ->
        if (model.stagedSources != null) SourcePreviewSheet(model, origin, onClose = { previewOrigin = null })
    }
}

@Composable
private fun AddRssSource(model: LibraryViewModel, sources: List<RssSource>, onPreview: (SubscriptionPreview.Feeds) -> Unit) {
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var form by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var paste by remember { mutableStateOf("") }
    var replacing by remember { mutableStateOf(false) }
    fun save() {
        model.saveRss(url.trim(), name.trim())
        form = ""
        url = ""
        name = ""
    }
    GroupCard {
        TaskRow(R.drawable.ic_design_more, "添加订阅", "RSS 或 Atom 地址", onClick = { form = if (form == "url") "" else "url" })
        if (form == "url") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名称（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val valid = isPlainHttpUrl(url.replace(pageSlot, "1"))
                AddressField(url, { url = it }, valid)
                Button(onClick = {
                    if (sources.any { it.url == url.trim() }) replacing = true else save()
                }, enabled = valid && !model.busy) { Text("保存订阅") }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TaskRow(R.drawable.ic_design_file, "从 JSON 添加", "需要 sourceUrl 和 sourceName",
            onClick = { form = if (form == "json") "" else "json" })
        if (form == "json") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(paste, { paste = it }, label = { Text("RSS 订阅源 JSON") }, minLines = 3, maxLines = 8,
                    enabled = !preparing, modifier = Modifier.fillMaxWidth())
                TextButton(enabled = paste.isNotBlank() && !model.busy && !preparing, onClick = {
                    val input = paste
                    preparing = true
                    scope.launch {
                        try {
                            val preview = withContext(Dispatchers.Default) { SubscriptionPreview.parse(1, input) }
                            if (form == "json" && preview is SubscriptionPreview.Feeds) onPreview(preview)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            model.message = failure.message ?: "无法预览 RSS 订阅源。"
                        } finally {
                            preparing = false
                        }
                    }
                }) { Text(if (preparing) "解析中…" else "预览订阅源") }
            }
        }
    }
    if (replacing) {
        ConfirmDialog("替换现有订阅源？", "这个地址已保存。继续会覆盖原有名称、分组和读取规则。", "替换",
            onConfirm = { replacing = false; save() }, onDismiss = { replacing = false }, danger = true)
    }
}

@Composable
private fun AddressField(url: String, onChange: (String) -> Unit, valid: Boolean = isPlainHttpUrl(url)) {
    OutlinedTextField(url, onChange, label = { Text("地址") }, placeholder = { Text("https://") },
        singleLine = true, isError = url.isNotBlank() && !valid, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun RssSourceCard(source: RssSource, onRead: () -> Unit, onDelete: () -> Unit) {
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleMedium)
            val kind = if (source.ruleArticles.isNotBlank()) "声明式列表" else "RSS / Atom"
            Text(listOf(source.group, kind, source.comment).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(source.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onRead) { Text("读取") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun SubscriptionEditor(model: LibraryViewModel, def: SubscriptionDef?) {
    var editing by rememberSaveable(def) { mutableStateOf(false) }
    val title = if (def == null) "添加订阅定义" else "编辑"
    if (!editing) {
        TextButton(onClick = { editing = true }, enabled = !model.busy) { Text(title) }
        return
    }
    var name by rememberSaveable(def) { mutableStateOf(def?.name.orEmpty()) }
    var url by rememberSaveable(def) { mutableStateOf(def?.url.orEmpty()) }
    var type by rememberSaveable(def) { mutableIntStateOf(def?.type ?: 0) }
    val validUrl = remember(url) { SubscriptionDefinitions.urlKey(url.trim()) != null }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, label = { Text("定义名称") }, isError = name.trim().length > 256,
            singleLine = true, modifier = Modifier.fillMaxWidth())
        AddressField(url, { url = it }, validUrl)
        if (url.isNotBlank() && !validUrl) Text("请输入无账号密码的公开 HTTP(S) 地址。", color = MaterialTheme.colorScheme.error)
        ChipRow(subscriptionTypes.keys.toList(), type, { subscriptionTypes.getValue(it) }, { type = it })
        if (type == 3) Text("仅在手动获取时识别 JSON 类型，不会自动更新。", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = name.trim().length in 1..256 && validUrl && type in subscriptionTypes && !model.busy,
                onClick = {
                    if (def == null) model.saveSubscription(name.trim(), url.trim(), type)
                    else model.updateSubscription(def.id, name.trim(), url.trim(), type)
                    editing = false
                },
            ) { Text(if (def == null) "保存定义" else "保存修改") }
            TextButton(onClick = { editing = false }) { Text("取消") }
        }
    }
}

internal fun SubscriptionDef.updateLabel(): String {
    val time = if (update == 0L) "未记录" else stampLabel(update)
    return "自动更新标记：${if (autoUpdate) "是" else "否"} · 更新时间：$time"
}

@Composable
private fun SubscriptionCard(
    model: LibraryViewModel,
    def: SubscriptionDef,
    moveUp: Boolean,
    moveDown: Boolean,
    onFetch: () -> Unit,
    onDelete: () -> Unit,
) {
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(def.name, style = MaterialTheme.typography.titleMedium)
            Text("${subscriptionTypes[def.type] ?: "类型未支持"} · ${def.url}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(def.updateLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SubscriptionEditor(model, def)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onFetch, enabled = !model.busy && def.type in subscriptionTypes) { Text("手动获取") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete, enabled = !model.busy) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
            if (moveUp || moveDown) {
                Row {
                    TextButton(onClick = { model.moveSubscription(def.id, true) }, enabled = moveUp && !model.busy) { Text("上移") }
                    TextButton(onClick = { model.moveSubscription(def.id, false) }, enabled = moveDown && !model.busy) { Text("下移") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RssFeedSheet(model: LibraryViewModel, source: RssSource, onClose: () -> Unit) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val categories = remember(source) {
        val sortUrl = source.sortUrl.replace(pageSlot, "{{page}}")
        RssFeedParser.categories(source.copy(sortUrl = sortUrl))
    }
    var category by remember(source) { mutableStateOf(categories.first()) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface) {
        key(source, category) {
            var feed by remember { mutableStateOf(FeedSession.start(source, category.second)) }
            var request by remember { mutableIntStateOf(0) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf<String?>(null) }
            var article by remember { mutableStateOf<RssItem?>(null) }
            val listState = rememberLazyListState()
            LaunchedEffect(request) {
                loading = true
                error = null
                try {
                    val url = feed.nextUrl ?: kotlin.error("订阅地址无效。")
                    feed = feed.append(model.loadFeedUrl(source, url))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "读取失败。"
                } finally {
                    loading = false
                }
            }
            SheetFrame(title = feed.title, onClose = onClose, scrollable = false) {
                val current = article
                if (current != null) {
                    ArticlePane(model, source, current, onBack = { article = null })
                } else {
                    if (categories.size > 1) ChipRow(categories, category, { it.first }, { category = it })
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false), state = listState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(feed.items, key = { it.link }) { item ->
                            Column(
                                Modifier.fillMaxWidth().clickable { article = item }.padding(vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium)
                                if (item.summary.isNotBlank()) {
                                    Text(item.summary, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                                if (item.published.isNotBlank()) {
                                    Text(item.published, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        item {
                            when {
                                loading -> ReadingIndicator()
                                error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                                feed.items.isEmpty() -> Text("这个分类没有返回条目。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!loading && feed.nextUrl != null) {
                                TextButton(onClick = { request++ }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (error == null) "下一页" else "重试")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingIndicator() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Text("正在读取…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ColumnScope.ArticlePane(model: LibraryViewModel, source: RssSource, item: RssItem, onBack: () -> Unit) {
    var paragraphs by remember(item.link) { mutableStateOf<List<String>?>(null) }
    var error by remember(item.link) { mutableStateOf<String?>(null) }
    var retry by remember(item.link) { mutableIntStateOf(0) }
    LaunchedEffect(source.url, item.link, retry) {
        paragraphs = null
        error = null
        try {
            paragraphs = model.openArticle(source, item.link)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "读取失败。"
        }
    }
    TextButton(onClick = onBack) { Text("返回列表") }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(item.title, style = MaterialTheme.typography.headlineMedium) }
        when {
            error != null -> item {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { retry++ }) { Text("重试") }
            }
            paragraphs == null -> item { ReadingIndicator() }
            paragraphs.isNullOrEmpty() -> item { Text("没有读到正文。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> items(paragraphs.orEmpty()) { paragraph -> Text(paragraph, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}
