package app.justread.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.justread.R
import app.justread.data.SourceListChange
import app.justread.data.SourceMove
import app.justread.data.hasInvalidMarks
import app.justread.data.sourceTags
import app.justread.data.validSourceGroup
import app.justread.domain.BookSource
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel
import app.justread.ui.SecondaryButton
import app.justread.ui.theme.ButtonRadius
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.PageGutter

@Composable
internal fun SourceCheckBar(progress: LibraryViewModel.CheckProgress, onCancel: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = PageGutter), verticalAlignment = Alignment.CenterVertically) {
            Text("${progress.scope} · ${progress.done} / ${progress.total}", Modifier.weight(1f), maxLines = 2)
            TextButton(onClick = onCancel, enabled = !progress.cancelling && progress.done < progress.total) {
                Text(when {
                    progress.cancelling -> "正在取消…"
                    progress.done == progress.total -> "正在保存…"
                    else -> "取消检测"
                })
            }
        }
    }
}

/** 先按可见范围生成操作对象，再同步去掉已隐藏的勾选，避免清空筛选时重新选中。 */
@Composable
internal fun <T, K> rememberVisibleSelection(
    rows: List<T>,
    keyOf: (T) -> K,
    selected: Set<K>,
    onPrune: (Set<K>) -> Unit,
): VisibleSelection<K> {
    val keys = remember(rows, keyOf) { rows.mapTo(linkedSetOf(), keyOf) }
    val selection = remember(keys, selected) { VisibleSelection(keys, selected) }
    if (selected.size != selection.checked.size) SideEffect { onPrune(selection.checked) }
    return selection
}

/** 展示批量管理操作。书源启停和发现开关独立确认，紧凑模式将主操作也收进菜单。 */
@Composable
internal fun SourceBatchMenu(
    compact: Boolean,
    enabled: Boolean,
    canExport: Boolean,
    checkCount: Int,
    selection: List<BookSource>,
    onCheck: () -> Unit,
    onExplore: (Boolean) -> Unit,
    onGroup: (Boolean) -> Unit,
    onClear: () -> Unit,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val buttonPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    Row(
        if (compact) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) {
            SecondaryButton("启用", onEnable, Modifier.weight(1f), enabled, contentPadding = buttonPadding)
            SecondaryButton("停用", onDisable, Modifier.weight(1f), enabled, contentPadding = buttonPadding)
            OutlinedButton(
                onClick = onDelete,
                enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = MinTouchTarget),
                shape = RoundedCornerShape(ButtonRadius),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ),
                border = BorderStroke(1.dp, if (enabled) colors.error.copy(alpha = 0.18f) else colors.outlineVariant),
                contentPadding = buttonPadding,
            ) {
                Text("删除")
            }
        }
        Box {
            IconButton(onClick = { open = true }, enabled = enabled) {
                DesignIcon(R.drawable.ic_design_more, label = "更多批量操作", tint = LocalContentColor.current)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                @Composable fun action(label: String, available: Boolean = true, apply: () -> Unit) {
                    DropdownMenuItem(text = { Text(label) }, enabled = available, onClick = {
                        open = false
                        apply()
                    })
                }
                if (compact) {
                    action("启用", apply = onEnable)
                    action("停用", apply = onDisable)
                    action("删除", apply = onDelete)
                    HorizontalDivider()
                }
                action("启用发现", selection.any { !it.enabledExplore }) { onExplore(true) }
                action("停用发现", selection.any { it.enabledExplore }) { onExplore(false) }
                HorizontalDivider()
                action("检测所选已启用书源 ($checkCount)", checkCount > 0, onCheck)
                action("添加分组") { onGroup(true) }
                action("移除分组") { onGroup(false) }
                action("清除失效标记", selection.any { it.hasInvalidMarks() }, onClear)
                HorizontalDivider()
                action("导出", canExport, onExport)
            }
        }
    }
}

@Composable
internal fun SourceGroupDialog(
    add: Boolean,
    selection: List<BookSource>,
    all: List<BookSource>,
    onApply: (SourceListChange) -> Unit,
    onClose: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val groups = remember(add, selection, all) {
        (if (add) all else selection).flatMap { it.sourceTags() }.filter(::validSourceGroup).distinct().sorted()
    }
    val valid = validSourceGroup(name) && (add || name.trim() in groups)
    val verb = if (add) "添加分组" else "移除分组"
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("$verb · 已选 ${selection.size} 个") },
        text = {
            LazyColumn {
                item {
                    if (!add && groups.isEmpty()) Text("所选书源没有可移除的分组。")
                    else OutlinedTextField(
                        name, { name = it }, label = { Text(if (add) "输入新分组或选择已有分组" else "选择要移除的分组") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, readOnly = !add,
                        isError = name.isNotBlank() && !valid,
                    )
                }
                items(groups) { group ->
                    Text(group, Modifier.fillMaxWidth().clickable { name = group }.padding(vertical = 14.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onApply(if (add) SourceListChange.AddGroup(name) else SourceListChange.RemoveGroup(name))
            }) { Text(verb) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
internal fun SourceDetailActions(
    source: BookSource,
    manual: List<BookSource>,
    onExplore: (Boolean) -> Unit,
    onMove: (SourceMove, String?) -> Unit,
) {
    var expanded by remember(source.url) { mutableStateOf(false) }
    var relative by remember(source.url) { mutableStateOf<SourceMove?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("在发现页显示", Modifier.weight(1f))
        Switch(checked = source.enabledExplore, onCheckedChange = onExplore)
    }
    if (manual.size < 2) return
    Box {
        TextButton(onClick = { expanded = true }) { Text("调整手动顺序") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            val canUp = manual.first().url != source.url
            val canDown = manual.last().url != source.url
            @Composable fun move(label: String, direction: SourceMove, enabled: Boolean = true) {
                DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = {
                    expanded = false
                    if (direction == SourceMove.Before || direction == SourceMove.After) relative = direction
                    else onMove(direction, null)
                })
            }
            move("置顶", SourceMove.Top, canUp)
            move("上移", SourceMove.Up, canUp)
            move("下移", SourceMove.Down, canDown)
            move("置底", SourceMove.Bottom, canDown)
            move("移到指定书源之前…", SourceMove.Before)
            move("移到指定书源之后…", SourceMove.After)
        }
    }
    relative?.let { direction ->
        var query by remember { mutableStateOf("") }
        val anchors = remember(manual, source.url, query) {
            manual.filter { it.url != source.url && (it.name.contains(query, true) || it.url.contains(query, true)) }
        }
        AlertDialog(
            onDismissRequest = { relative = null },
            title = { Text(if (direction == SourceMove.Before) "移到哪个书源之前？" else "移到哪个书源之后？") },
            text = {
                LazyColumn {
                    item { OutlinedTextField(query, { query = it }, label = { Text("搜索名称或地址") }, singleLine = true) }
                    items(anchors, key = { it.url }) { anchor ->
                        Column(Modifier.fillMaxWidth().clickable { onMove(direction, anchor.url) }.padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(anchor.name)
                            Text(anchor.url, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { relative = null }) { Text("取消") } },
        )
    }
}
