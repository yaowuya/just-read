package app.justread.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.importing.documentInfo
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SegmentedChoice
import app.justread.ui.theme.BadgeRadius
import app.justread.ui.theme.ButtonRadius
import app.justread.ui.theme.FieldRadius
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.bodyGutter
import app.justread.ui.theme.designColors
import java.net.URI

private val importTabs = listOf("url" to "链接", "json" to "JSON 内容", "file" to "文件")
private val previewFilters = listOf("all" to "全部", "new" to "新增", "duplicate" to "重复", "invalid" to "无效")
private const val SOURCE_FILE_LIMIT_BYTES = app.justread.source.SourceImport.MAX_BYTES
private const val SOURCE_FILE_LIMIT_MB = SOURCE_FILE_LIMIT_BYTES / (1024 * 1024)
private val sourceImportShape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius)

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

/** 链接、JSON 内容和文件沿用同一份选择预览，由读者确认后才保存。 */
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
            error = "文件超过 $SOURCE_FILE_LIMIT_MB MB，请选择较小的配置文件。"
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
        shape = sourceImportShape,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
        // 由原生弹层消费系统栏和输入法安全区，让正文和底栏在同一可用高度内测量。
        contentWindowInsets = { WindowInsets.safeDrawing },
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
            SegmentedChoice(
                options = importTabs,
                selected = importTabs.first { it.first == tab },
                label = { it.second },
                modifier = Modifier.fillMaxWidth(),
                onSelect = { next ->
                    if (next.first != tab) {
                        tab = next.first
                        reset()
                    }
                },
            )
            val colors = MaterialTheme.colorScheme
            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceVariant,
                unfocusedContainerColor = colors.surfaceVariant,
                unfocusedBorderColor = colors.outlineVariant,
            )
            val fieldShape = RoundedCornerShape(FieldRadius)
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
                    shape = fieldShape,
                    colors = fieldColors,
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
                    shape = fieldShape,
                    colors = fieldColors,
                )
                else -> GroupCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fileName.ifBlank { "选择 JSON 书源文件" }, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "最大 $SOURCE_FILE_LIMIT_MB MB。只读取配置，不执行其中的脚本。",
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
                PrimaryButton(
                    label = "预览导入",
                    onClick = { requestPreview() },
                    enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 展示订阅读取的配置，沿用导入弹层的选择和去重控件，保存或取消由读者确认。 */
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
        shape = sourceImportShape,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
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
    // 列表使用 SheetFrame 留给正文的高度，滚动到末尾也不会被保存底栏覆盖。
    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Notice(origin, modifier = Modifier.weight(1f))
                if (onReparse != null) TextButton(onClick = onReparse) { Text("重新选择") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewStat("新增", newCount, Modifier.weight(1f), highlighted = true)
                PreviewStat("重复", duplicateCount, Modifier.weight(1f))
                PreviewStat("无效", invalidCount, Modifier.weight(1f))
            }
        }
        if (rows.any { it.existing }) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget)
                        .toggleable(state.updateDuplicates, role = Role.Checkbox) { state.updateDuplicates = it },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = state.updateDuplicates, onCheckedChange = null)
                    Text(
                        "更新已有规则，保留本地启用状态和排序",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item {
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
private fun PreviewStat(label: String, value: Int, modifier: Modifier, highlighted: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val border = if (highlighted) colors.primary.copy(alpha = 0.22f).compositeOver(colors.outlineVariant) else colors.outlineVariant
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(FieldRadius),
        color = if (highlighted) colors.secondaryContainer else colors.surfaceVariant,
        border = BorderStroke(1.dp, border),
    ) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), style = MaterialTheme.typography.headlineMedium,
                color = if (highlighted) colors.onSecondaryContainer else colors.onSurface)
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PreviewRow(row: SourcePreviewRow, eligible: Boolean, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val duplicate = row.existing || row.batchDuplicate
    val reason = when {
        row.batchDuplicate -> "本次内容中地址重复，保留第一条。"
        row.existing -> "已有相同地址的配置。"
        else -> "可以新增。"
    }
    val container = when {
        checked -> colors.secondaryContainer
        !eligible -> colors.surfaceVariant
        else -> colors.surface
    }
    val border = if (checked) colors.primary.copy(alpha = 0.22f).compositeOver(colors.outlineVariant) else colors.outlineVariant
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FieldRadius),
        color = container,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 76.dp)
                .toggleable(checked, enabled = eligible, role = Role.Checkbox, onValueChange = onChecked)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = eligible)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    row.source.name.ifBlank { "未命名配置" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.source.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(reason, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(
                if (duplicate) "重复" else "新增",
                modifier = Modifier
                    .align(Alignment.Top)
                    .background(if (duplicate) colors.surfaceVariant else colors.secondaryContainer, RoundedCornerShape(BadgeRadius))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = if (duplicate) colors.onSurfaceVariant else colors.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun SourcePreviewFooter(selectedCount: Int, busy: Boolean, onSave: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = bodyGutter, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel, enabled = !busy) { Text("取消") }
            Button(
                onClick = onSave,
                enabled = selectedCount > 0 && !busy,
                modifier = Modifier.weight(1f).heightIn(min = MinTouchTarget),
                shape = RoundedCornerShape(ButtonRadius),
            ) {
                Text(if (selectedCount > 0) "确认保存 $selectedCount 条" else "先选择要保存的书源")
            }
        }
    }
}
