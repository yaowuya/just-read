package app.justread.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.data.parseReplacementRules
import app.justread.domain.TextRule
import app.justread.text.TextRules
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RuleManager(model: LibraryViewModel, bookId: String?, close: () -> Unit) {
    val library by model.library.collectAsStateWithLifecycle()
    val rows = library.file.textRules.filter { it.bookId == bookId }
    val limit = if (bookId == null) TextRules.MAX_GLOBAL else TextRules.MAX_PER_BOOK
    var editing by remember { mutableStateOf<TextRule?>(null) }
    var remove by remember { mutableStateOf<TextRule?>(null) }
    var group by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val groups = listOf("") + rows.map { it.group }.filter { it.isNotBlank() }.distinct()
    val active = group.takeIf { it in groups }.orEmpty()
    ModalBottomSheet(onDismissRequest = close, sheetGesturesEnabled = false,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface) {
        SheetFrame(if (bookId == null) "全局替换规则" else "本书正文替换", close, scrollable = false, footer = {
            StickyActions("新增规则", { editing = TextRule("", "", bookId = bookId) }, rows.size < limit && !model.busy,
                secondaryLabel = if (bookId == null) "导入规则" else null, onSecondary = { importing = true })
        }) {
            Text("${rows.size} / $limit 条 · 仅改变显示，先按顺序应用全局规则，再应用本书规则。", style = MaterialTheme.typography.bodySmall)
            if (groups.size > 1) ChipRow(groups, active, { it.ifBlank { "全部分组" } }, { group = it })
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(rows.filter { active.isBlank() || it.group == active }, key = { it.id }) { rule ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (rule.name.isNotBlank()) Text(rule.name)
                            Text("${rule.needle} → ${rule.replacement.ifEmpty { "删除" }}", maxLines = 2)
                            Text(listOfNotNull(rule.group.takeIf { it.isNotEmpty() }, if (rule.isRegex) "正则" else "字面", if (rule.scopeTitle) "章名" else null, if (rule.scopeContent) "正文" else null).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(rule.enabled, { model.saveRule(rule.copy(enabled = it)) }, enabled = !model.busy)
                    }
                    Row {
                        TextButton(enabled = active.isBlank() && rows.first() != rule, onClick = { model.moveRule(rule.id, -1) }) { Text("上移") }
                        TextButton(enabled = active.isBlank() && rows.last() != rule, onClick = { model.moveRule(rule.id, 1) }) { Text("下移") }
                        TextButton(onClick = { editing = rule }) { Text("编辑") }
                        TextButton(onClick = { remove = rule }) { Text("删除") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    editing?.let { RuleEditor(it, model) { editing = null } }
    remove?.let { rule -> ConfirmDialog("删除规则？", rule.needle.take(80), "删除", { model.deleteTextRule(rule.id); remove = null }, { remove = null }, danger = true) }
    if (importing) ImportRules(model, limit - rows.size) { importing = false }
}

@Composable
private fun RuleEditor(original: TextRule, model: LibraryViewModel, close: () -> Unit) {
    var r by remember(original) { mutableStateOf(original) }
    val reason = remember(r) { runCatching { TextRules.validate(r) }.exceptionOrNull()?.message }
    AlertDialog(onDismissRequest = close, title = { Text(if (r.id.isEmpty()) "新增规则" else "编辑规则") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(r.needle, { r = r.copy(needle = it.take(2048)) }, label = { Text("查找原文") })
            OutlinedTextField(r.replacement, { r = r.copy(replacement = it.take(2048)) }, label = { Text("替换为（可留空）") })
            if (r.bookId == null) {
                CheckOption("按正则", r.isRegex) { r = r.copy(isRegex = it) }
                CheckOption("替换章名", r.scopeTitle) { r = r.copy(scopeTitle = it) }
                CheckOption("替换正文", r.scopeContent) { r = r.copy(scopeContent = it) }
                OutlinedTextField(r.name, { r = r.copy(name = it.take(64)) }, label = { Text("规则名称") }, singleLine = true)
                OutlinedTextField(r.group, { r = r.copy(group = it.take(32)) }, label = { Text("规则分组") }, singleLine = true)
                ChipRow(listOf(false,true), r.legadoScope, { if (it) "Legado 匹配" else "完整匹配" }, { r = r.copy(legadoScope = it) })
                OutlinedTextField(r.scope, { r = r.copy(scope = it.take(2048)) }, label = { Text("适用书名或书源地址") })
                OutlinedTextField(r.scopeExclude, { r = r.copy(scopeExclude = it.take(2048)) }, label = { Text("排除书名或书源地址") })
            }
            if (reason != null) Text(reason, color = MaterialTheme.colorScheme.error)
        }
    }, dismissButton = { TextButton(onClick = close) { Text("取消") } },
        confirmButton = { TextButton(enabled = reason == null && !model.busy, onClick = { model.saveRule(r, close) }) { Text("保存") } })
}

@Composable
private fun CheckOption(name: String, checked: Boolean, toggle: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, toggle); Text(name) }
}

@Composable
private fun ImportRules(model: LibraryViewModel, room: Int, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pasted by remember { mutableStateOf("") }
    var includeRegex by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(emptyList<TextRule>()) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun run(block: suspend () -> Unit) {
        busy = true; error = ""
        scope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = if (e is IllegalStateException) e.message.orEmpty() else "读取失败，请检查文件。" }
            finally { busy = false }
        }
    }
    fun preview(read: () -> String) = run {
        preview = withContext(Dispatchers.IO) { parseReplacementRules(read(), includeRegex) }
        check(preview.isNotEmpty()) { "没有可导入的规则，请检查格式和正则选项。" }
        chosen = preview.take(room).mapTo(hashSetOf()) { it.id }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) preview {
            val input = context.contentResolver.openInputStream(uri) ?: error("无法读取文件。")
            input.use {
                val bytes = ByteArray(128 * 1024 + 1)
                var size = 0
                while (size < bytes.size) {
                    val count = it.read(bytes, size, bytes.size - size)
                    if (count < 0) break
                    check(count > 0) { "无法读取文件。" }
                    size += count
                }
                check(size < bytes.size) { "文件超过 128 KiB。" }
                bytes.decodeToString(endIndex = size, throwOnInvalidSequence = true)
            }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("导入替换规则") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (preview.isEmpty()) {
                CheckOption("允许安全正则", includeRegex) { includeRegex = it }
                TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("选择 JSON 文件") }
                OutlinedTextField(pasted, { pasted = it.take(131073) }, label = { Text("粘贴规则 JSON") }, maxLines = 6)
            } else {
                Text("可导入 ${preview.size} 条，剩余名额 $room。无效或未允许的正则已跳过。")
                preview.forEach { row -> CheckOption(row.name.ifBlank { row.needle.take(50) }, row.id in chosen) {
                    if (!it) chosen -= row.id else if (chosen.size < room) chosen += row.id
                } }
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("取消") } }, confirmButton = {
        if (preview.isEmpty()) TextButton(enabled = pasted.isNotBlank() && !busy, onClick = { preview { pasted } }) { Text("预览") }
        else TextButton(enabled = chosen.isNotEmpty() && chosen.size <= room && !busy,
            onClick = { run { model.addRules(preview.filter { it.id in chosen }); close() } }) { Text("导入 ${chosen.size} 条") }
    })
}
