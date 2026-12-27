package app.justread.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import app.justread.domain.LibraryFile
import app.justread.domain.SubscriptionDef
import app.justread.importing.documentInfo
import app.justread.rss.SubscriptionDefinitions
import app.justread.rss.SubscriptionPreview
import app.justread.text.TextRules
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 导入订阅定义或导出当前范围。批量模式由调用方传入可见的选中项，空选择禁用导出。 */
@Composable
internal fun SubscriptionFileActions(
    model: LibraryViewModel,
    exportRows: List<SubscriptionDef>,
    filtered: Boolean,
    onFinishSelection: (() -> Unit)?,
    onPreview: (SubscriptionPreview.Definitions) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showInput by rememberSaveable { mutableStateOf(false) }
    var paste by remember { mutableStateOf("") }
    // 文件选择期间固定导出范围。避免把带地址的定义写入 Bundle，重建后也不能回退到导出全部。
    var pendingExport by remember { mutableStateOf<List<SubscriptionDef>?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val enabled = !busy && pendingExport == null && !picking && !model.busy

    fun preview(read: () -> List<SubscriptionDef>) {
        busy = true
        error = null
        scope.launch {
            try {
                val rows = withContext(Dispatchers.IO) { read() }
                showInput = false
                paste = ""
                onPreview(SubscriptionPreview.Definitions(rows))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if (failure is IllegalStateException) failure.message else "无法读取文件，请重新选择。"
            } finally {
                busy = false
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (!picking) return@rememberLauncherForActivityResult
        picking = false
        if (uri != null && showInput) preview {
            val (_, size) = documentInfo(context, uri)
            check(size <= SubscriptionDefinitions.MAX_BYTES) { "订阅定义 JSON 不能超过 1 MiB。" }
            context.contentResolver.openInputStream(uri)?.use(SubscriptionDefinitions::read) ?: error("文件无法读取。")
        }
    }
    val exporter = rememberLauncherForActivityResult(CreateLocalDocument("application/json")) { uri ->
        val saved = pendingExport
        pendingExport = null
        if (uri == null) return@rememberLauncherForActivityResult
        if (saved.isNullOrEmpty()) {
            model.message = "导出范围已失效，请重新选择。"
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { writeDocument(context, uri, SubscriptionDefinitions.encode(saved)) }
                model.message = "已导出 ${saved.size} 条订阅定义。"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                model.message = if (failure is IllegalStateException) failure.message else "未能保存订阅定义，请选择其他位置。"
            } finally {
                busy = false
            }
        }
    }
    if (onFinishSelection == null) {
        TextButton(onClick = { error = null; showInput = true }, enabled = enabled) { Text("导入") }
    } else {
        TextButton(onClick = onFinishSelection) { Text("完成") }
    }
    val exportLabel = when {
        onFinishSelection != null -> "导出所选"
        filtered -> "导出结果"
        else -> "导出全部"
    }
    TextButton(enabled = enabled && exportRows.isNotEmpty(), onClick = {
        pendingExport = exportRows
        try {
            exporter.launch("只看书-订阅定义.json")
        } catch (_: Exception) {
            pendingExport = null
            model.message = "无法打开系统文件选择器。"
        }
    }) { Text(exportLabel) }
    if (showInput) {
        AlertDialog(
            onDismissRequest = { if (!busy) showInput = false },
            title = { Text("导入订阅定义") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("选择 UTF-8 JSON 文件或粘贴数组，最多 200 条、1 MiB。")
                    TextButton(enabled = enabled, onClick = {
                        picking = true
                        try {
                            importer.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                        } catch (_: Exception) {
                            picking = false
                            error = "无法打开系统文件选择器。"
                        }
                    }) { Text("选择 JSON 文件") }
                    OutlinedTextField(paste, { paste = it }, label = { Text("订阅定义 JSON") },
                        minLines = 3, maxLines = 6, enabled = enabled, modifier = Modifier.fillMaxWidth())
                    BusyBar(busy)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = enabled && paste.isNotBlank(), onClick = {
                    val input = paste
                    preview { SubscriptionDefinitions.parse(input) }
                }) { Text("预览") }
            },
            dismissButton = { TextButton(onClick = { showInput = false }, enabled = !busy) { Text("取消") } },
        )
    }
}

private data class ReviewRow(val title: String, val detail: String, val replaces: String? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubscriptionReviewSheet(
    model: LibraryViewModel,
    file: LibraryFile,
    batch: SubscriptionPreview.Batch,
    from: SubscriptionDef?,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val rows = remember(batch, file.subscriptions, file.rssSources) {
        when (batch) {
            is SubscriptionPreview.Definitions -> batch.definitions.map { def ->
                val old = file.subscriptions.find { it.id == def.id }
                ReviewRow(def.name, "${subscriptionTypes[def.type]} · ID ${def.id} · 排序 ${def.customOrder}\n${def.url}\n${def.updateLabel()}", old?.name)
            }
            is SubscriptionPreview.Feeds -> batch.sources.map { feed ->
                ReviewRow(feed.name, feed.url, file.rssSources.find { it.url == feed.url }?.name)
            }
            is SubscriptionPreview.Rules -> batch.entries.map { rule ->
                ReviewRow(rule.pattern, if (rule.replacement.isEmpty()) "删除匹配文字" else "替换为：${rule.replacement}")
            }
        }
    }
    val limit = if (batch is SubscriptionPreview.Rules) {
        (TextRules.MAX_GLOBAL - file.textRules.count { it.bookId == null }).coerceAtLeast(0)
    } else rows.size
    var selected by remember(batch, limit) { mutableStateOf(rows.indices.take(limit).toSet()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val chosen = remember(batch, selected) {
        when (batch) {
            is SubscriptionPreview.Definitions -> batch.copy(definitions = batch.definitions.filterIndexed { i, _ -> i in selected })
            is SubscriptionPreview.Feeds -> batch.copy(sources = batch.sources.filterIndexed { i, _ -> i in selected })
            is SubscriptionPreview.Rules -> batch.copy(entries = batch.entries.filterIndexed { i, _ -> i in selected })
        }
    }
    val conflict = remember(chosen, file.subscriptions) {
        if (chosen is SubscriptionPreview.Definitions && chosen.definitions.isNotEmpty()) {
            runCatching { SubscriptionDefinitions.merge(file.subscriptions, chosen.definitions) }.exceptionOrNull()?.message
        } else null
    }
    val title = when (batch) {
        is SubscriptionPreview.Definitions -> "订阅定义预览"
        is SubscriptionPreview.Feeds -> "RSS 订阅源预览"
        is SubscriptionPreview.Rules -> "替换规则预览"
    }
    val notice = when (batch) {
        is SubscriptionPreview.Definitions -> "保留自动更新标记与更新时间。同 ID 的定义会被替换，只有手动获取才会联网。"
        is SubscriptionPreview.Feeds -> "同地址的订阅源会被替换。已跳过 ${batch.skipped} 条重复配置。"
        is SubscriptionPreview.Rules -> "仅导入字面规则，还可添加 $limit 条。已跳过 ${batch.skipped} 条正则或无效规则。"
    }
    val close = { if (!saving) onClose() }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(title, onClose = close, scrollable = false, footer = {
            StickyActions(
                primaryLabel = if (saving) "保存中…" else "导入选中 ${selected.size} 项",
                primaryEnabled = selected.isNotEmpty() && conflict == null && !saving && !model.busy,
                onPrimary = {
                    saving = true
                    scope.launch {
                        try {
                            model.commitSubscription(chosen, from)
                            onClose()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "未能导入，请重试。"
                        } finally {
                            saving = false
                        }
                    }
                },
                secondaryLabel = "取消", onSecondary = close,
            )
        }) {
            Notice(notice)
            (conflict ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${from?.name ?: "本地导入"} · ${rows.size} 项", modifier = Modifier.weight(1f))
                TextButton(enabled = !saving && limit > 0, onClick = {
                    selected = if (selected.isEmpty()) rows.indices.take(limit).toSet() else emptySet()
                }) { Text(when { selected.isNotEmpty() -> "清空选择"; limit < rows.size -> "选前 $limit 条"; else -> "全选" }) }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(rows.size) { index ->
                    val row = rows[index]
                    val checked = index in selected
                    val enabled = !saving && (checked || selected.size < limit)
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) {
                            selected = if (it) selected + index else selected - index
                            error = null
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                        Column(Modifier.weight(1f)) {
                            Text(row.title, style = MaterialTheme.typography.titleSmall)
                            Text(row.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            row.replaces?.let { Text("将替换“$it”", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
