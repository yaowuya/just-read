package app.justread.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.justread.domain.DEFAULT_QUICK_TOOLS
import app.justread.domain.QuickTool
import app.justread.domain.quickToolList

/** 选择顺序就是底栏顺序，未选择的工具仍可从右上角更多选项访问。 */
@Composable
internal fun QuickToolSettings(saved: String, onSave: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { editing = true }) { Text("自定义阅读底栏") }
    if (!editing) return
    var selected by rememberSaveable { mutableStateOf(saved) }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("阅读底栏") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("按点击顺序排列 1–4 项。再次点击可移除，其他工具在「更多」中。")
                Text(selected.quickToolList().joinToString(" · ") { it.label }.ifEmpty { "至少选择一项" },
                    color = MaterialTheme.colorScheme.primary)
                QuickTool.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { tool ->
                            val active = tool.code in selected
                            FilterChip(
                                selected = active, enabled = active || selected.length < 4,
                                onClick = { selected = if (active) selected.replace(tool.code.toString(), "") else selected + tool.code },
                                label = { Text(tool.label) }, modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                TextButton(onClick = { selected = DEFAULT_QUICK_TOOLS }) { Text("恢复默认顺序") }
            }
        },
        confirmButton = {
            TextButton(enabled = selected.isNotEmpty(), onClick = { onSave(selected); editing = false }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
    )
}
