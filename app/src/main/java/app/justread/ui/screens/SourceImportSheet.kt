package app.justread.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.ui.LibraryViewModel
import java.net.URI

private val importTabs = listOf("url" to "链接", "json" to "JSON 内容", "file" to "文件")
private val previewFilters = listOf("all" to "全部", "new" to "新增", "duplicate" to "重复", "invalid" to "无效")
private const val SOURCE_FILE_LIMIT_BYTES = app.justread.source.SourceImport.MAX_BYTES

/** Selection state of a staged source preview. Kept per sheet so it never leaks into another page. */
internal class SourcePreviewState {
    var excluded by mutableStateOf<Set<String>>(emptySet())
    var updateDuplicates by mutableStateOf(false)
    var filter by mutableStateOf("all")
    var search by mutableStateOf("")

    fun reset() {
        excluded = emptySet()
        filter = "all"
        search = ""
        updateDuplicates = false
    }
}

/**
 * Import from a link, pasted JSON or a file. The input is parsed into a preview first;
 * nothing is saved until the reader confirms the selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceImportSheet(model: LibraryViewModel, onClose: () -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val staged = model.stagedSources
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val previewState = remember { SourcePreviewState() }
    var tab by rememberSaveable { mutableStateOf("url") }
    var url by rememberSaveable { mutableStateOf("") }
    var json by remember { mutableStateOf("") }
    var fileName by rememberSaveable { mutableStateOf("") }
    var awaitingPick by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var stagedHere by remember { mutableStateOf(false) }
    val preview = staged != null && stagedHere

    fun dismiss() {
        if (stagedHere) model.cancelSources()
        stagedHere = false
        onClose()
    }

    fun reset() {
        if (stagedHere) model.cancelSources()
        pending = false
        stagedHere = false
        previewState.reset()
        error = null
    }

    fun begin(label: String) {
        error = null
        previewState.reset()
        origin = label
        stagedHere = true
        pending = true
    }

    fun requestPreview() {
        when (tab) {
            "url" -> {
                val text = url.trim()
                if (!isPlainHttpUrl(text)) {
                    error = "请填写有效的 http / https 书源链接，不能包含账号。"
                    return
                }
                begin("链接读取 · " + (runCatching { URI(text).host }.getOrNull() ?: text))
                model.stageSourceUrl(text)
            }
            "json" -> {
                if (json.isBlank()) {
                    error = "请先粘贴 JSON 内容。"
                    return
                }
                begin("粘贴的 JSON 内容")
                model.stageSources(json)
            }
            else -> error = "请先选择 JSON 文件。"
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val expected = awaitingPick
        awaitingPick = false
        if (!expected || uri == null) return@rememberLauncherForActivityResult
        val (name, size) = documentInfo(context, uri)
        if (!name.lowercase().endsWith(".json")) {
            error = "请选择 JSON 文件。"
            return@rememberLauncherForActivityResult
        }
        if (size > SOURCE_FILE_LIMIT_BYTES) {
            error = "文件超过 20 MB，请选择较小的配置文件。"
            return@rememberLauncherForActivityResult
        }
        fileName = name
        begin("本地文件 · $name")
        model.stageSourceFile(uri)
    }

    LaunchedEffect(pending, model.sourceInputError, staged) {
        if (pending && (staged != null || model.sourceInputError != null)) {
            pending = false
            error = model.sourceInputError
        }
    }

    LaunchedEffect(saving, model.busy, staged) {
        if (saving && !model.busy) {
            saving = false
            if (staged == null) {
                stagedHere = false
                onClose()
            }
        }
    }

    val footer: (@Composable () -> Unit)? = if (preview) {
        {
            SourcePreviewFooter(
                selectedCount = previewState.selectedUrls(staged.orEmpty(), snapshot.file.sources).size,
                busy = model.busy || saving,
                onSave = {
                    saving = true
                    model.confirmSources(previewState.selectedUrls(staged.orEmpty(), snapshot.file.sources))
                },
                onCancel = { dismiss() },
            )
        }
    } else {
        null
    }

    ModalBottomSheet(
        onDismissRequest = { dismiss() },
        sheetGesturesEnabled = !preview,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(
            title = "导入书源",
            onClose = { dismiss() },
            scrollable = !preview,
            footer = footer,
        ) {
            if (preview) {
                SourcePreviewPane(model, origin, previewState, onReparse = { reset() })
                return@SheetFrame
            }
            ChipRow(
                options = importTabs,
                selected = importTabs.first { it.first == tab },
                label = { it.second },
                onSelect = { next ->
                    if (next.first != tab) {
                        tab = next.first
                        reset()
                    }
                },
            )
            when (tab) {
                "url" -> OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        if (stagedHere) reset()
                    },
                    label = { Text("书源包链接") },
                    placeholder = { Text("https://…/sources.json") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                "json" -> OutlinedTextField(
                    value = json,
                    onValueChange = {
                        json = it
                        if (stagedHere) reset()
                    },
                    label = { Text("粘贴 JSON 内容") },
                    placeholder = { Text("书源数组，或导出的配置文件") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                else -> GroupCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fileName.ifBlank { "选择 JSON 书源文件" }, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "最大 20 MB。只读取配置，不执行其中的脚本。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                awaitingPick = true
                                picker.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                        ) {
                            Text(if (fileName.isBlank()) "选择文件" else "重新选择文件")
                        }
                    }
                }
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (pending) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        "正在读取…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!pending && tab != "file") {
                Button(
                    onClick = { requestPreview() },
                    enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("预览导入")
                }
            }
        }
    }
}

/** Preview of sources staged by a subscription fetch: select, then save or cancel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourcePreviewSheet(model: LibraryViewModel, origin: String, onClose: () -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val staged = model.stagedSources
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val previewState = remember { SourcePreviewState() }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(saving, model.busy, staged) {
        if (saving && !model.busy) {
            saving = false
            if (staged == null) onClose()
        }
    }
    val footer: (@Composable () -> Unit)? = if (staged != null) {
        {
            SourcePreviewFooter(
                selectedCount = previewState.selectedUrls(staged, snapshot.file.sources).size,
                busy = model.busy || saving,
                onSave = {
                    saving = true
                    model.confirmSources(previewState.selectedUrls(staged, snapshot.file.sources))
                },
                onCancel = {
                    model.cancelSources()
                    onClose()
                },
            )
        }
    } else {
        null
    }
    ModalBottomSheet(
        onDismissRequest = {
            model.cancelSources()
            onClose()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SheetFrame(
            title = "书源预览",
            onClose = {
                model.cancelSources()
                onClose()
            },
            scrollable = false,
            footer = footer,
        ) {
            if (staged == null) {
                Text(
                    "没有读到可导入的书源。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                SourcePreviewPane(model = model, origin = origin, state = previewState, onReparse = null)
            }
        }
    }
}

internal fun SourcePreviewState.selectedUrls(
    staged: List<app.justread.domain.BookSource>,
    saved: List<app.justread.domain.BookSource>,
): Set<String> = sourcePreviewRows(staged, saved)
    .filter { row -> !row.batchDuplicate && (!row.existing || updateDuplicates) && row.source.url !in excluded }
    .map { it.source.url }
    .toSet()

@Composable
private fun ColumnScope.SourcePreviewPane(
    model: LibraryViewModel,
    origin: String,
    state: SourcePreviewState,
    onReparse: (() -> Unit)?,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val staged = model.stagedSources.orEmpty()
    val rows = remember(staged, snapshot.file.sources) { sourcePreviewRows(staged, snapshot.file.sources) }
    val newCount = rows.count { !it.existing && !it.batchDuplicate }
    val duplicateCount = rows.count { it.existing || it.batchDuplicate }
    val invalidCount = model.skippedSources
    val filtered = rows.filter { row ->
        if (state.search.isNotBlank() && !row.source.name.contains(state.search.trim(), true) &&
            !row.source.url.contains(state.search.trim(), true) && !row.source.group.contains(state.search.trim(), true)) return@filter false
        when (state.filter) {
            "new" -> !row.existing && !row.batchDuplicate
            "duplicate" -> row.existing || row.batchDuplicate
            else -> true
        }
    }
    val selectedCount = state.selectedUrls(staged, snapshot.file.sources).size

    val eligibleRows = filtered.filter { !it.batchDuplicate && (!it.existing || state.updateDuplicates) }
    val allSelected = eligibleRows.isNotEmpty() && eligibleRows.all { it.source.url !in state.excluded }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(origin, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (onReparse != null) TextButton(onClick = onReparse) { Text("重新选择") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PreviewStat("新增", newCount)
                PreviewStat("重复", duplicateCount)
                PreviewStat("无效", invalidCount)
            }
            if (rows.any { it.existing }) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(state.updateDuplicates, { state.updateDuplicates = it })
                Text("更新已有规则，保留本地启用状态和排序", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f))
            }
            ChipRow(options = previewFilters, selected = previewFilters.first { it.first == state.filter },
                label = { it.second }, onSelect = { state.filter = it.first })
        }
        if (state.filter == "invalid") {
            item {
                if (invalidCount == 0) Text("没有无效的配置。")
                else model.skippedReasons.forEach { (reason, count) -> Text("$reason · $count 条") }
            }
        } else {
            item {
                OutlinedTextField(state.search, { state.search = it.take(100) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("筛选名称、地址或分组") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        val urls = eligibleRows.mapTo(hashSetOf()) { it.source.url }
                        state.excluded = if (allSelected) state.excluded + urls else state.excluded - urls
                    }, enabled = eligibleRows.isNotEmpty()) {
                        Text(if (allSelected) "取消全选" else "全选筛选结果")
                    }
                    Text("共选 $selectedCount 条", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(filtered, key = { it.index }) { row ->
                val eligible = !row.batchDuplicate && (!row.existing || state.updateDuplicates)
                PreviewRow(row, eligible, eligible && row.source.url !in state.excluded) { checked ->
                    state.excluded = if (checked) state.excluded - row.source.url else state.excluded + row.source.url
                }
            }
        }
    }
}

@Composable
private fun PreviewStat(label: String, value: Int) {
    Column {
        Text(value.toString(), style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PreviewRow(row: SourcePreviewRow, eligible: Boolean, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val kind = if (row.existing || row.batchDuplicate) "重复" else "新增"
    val reason = when {
        row.batchDuplicate -> "本次内容中地址重复，保留第一条。"
        row.existing -> "已有相同地址的配置。"
        else -> "可以新增。"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = eligible) { onChecked(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = onChecked, enabled = eligible)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                row.source.name.ifBlank { "未命名配置" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.source.url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            kind,
            style = MaterialTheme.typography.labelSmall,
            color = if (eligible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SourcePreviewFooter(selectedCount: Int, busy: Boolean, onSave: () -> Unit, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onCancel, enabled = !busy) { Text("取消") }
        Button(
            onClick = onSave,
            enabled = selectedCount > 0 && !busy,
            modifier = Modifier.weight(1f),
        ) {
            Text(if (selectedCount > 0) "确认保存 $selectedCount 条" else "先选择要保存的书源")
        }
    }
}
