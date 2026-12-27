package app.justread.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.justread.domain.INITIAL_TAP_ZONES
import app.justread.domain.TapAction
import app.justread.domain.validTapZones

/** 每次只编辑草稿；点保存才替换整套映射，取消和系统返回都不动原配置。 */
@Composable
internal fun TapZoneSettings(saved: String, onSave: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val custom = saved.validTapZones()
    TextButton(onClick = { editing = true }) {
        Text(if (custom) "点击区域 · 自定义九宫格" else "点击区域 · 默认左右翻页")
    }
    if (!editing) return
    var draft by rememberSaveable { mutableStateOf(if (custom) saved else INITIAL_TAP_ZONES) }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("分页点击区域") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("轻点格子切换操作。保存后正文按九格等分，中间始终打开菜单。", style = MaterialTheme.typography.bodyMedium)
                repeat(3) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(3) { col ->
                            val index = 3 * row + col
                            val action = TapAction.entries.first { it.code == draft[index] }
                            val center = index == 4
                            Box(
                                modifier = Modifier.weight(1f).heightIn(min = 56.dp).clip(MaterialTheme.shapes.small)
                                    .background(if (center) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.secondaryContainer)
                                    .semantics { contentDescription = "第${row + 1}行第${col + 1}列，${action.title}" }
                                    .clickable(enabled = !center, role = Role.Button, onClickLabel = "切换操作") {
                                        val next = TapAction.entries[(action.ordinal + 1) % TapAction.entries.size]
                                        draft = draft.replaceRange(index, index + 1, next.code.toString())
                                    }.padding(4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(action.title, style = MaterialTheme.typography.labelLarge,
                                    color = if (center) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                }
                if (custom) TextButton(onClick = { onSave(""); editing = false }) { Text("恢复默认左右翻页") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft); editing = false }) { Text("保存") } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
    )
}
