package app.justread.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.ReaderSettings
import app.justread.domain.paletteOf
import app.justread.ui.GroupRow
import app.justread.ui.LibraryViewModel
import app.justread.ui.SegmentedChoice
import app.justread.ui.isNight
import java.util.Locale

private val readerThemes = listOf("paper", "white", "light", "sage", "mist", "dark").filter { it in ReaderSettings.THEMES }
private val marginChoices = listOf(18f to "窄", 26f to "标准", 34f to "宽")
private val flowChoices = listOf("paged" to "左右翻页", "scrolling" to "上下滚动")
private val fontChoices = listOf(true to "宋体 · 书页感", false to "黑体 · 清晰")
private val appearanceChoices = listOf("system" to "跟随系统", "light" to "白天", "dark" to "夜晚")

/**
 * Reading typography and habits. Shared by the settings page and the reader's full settings sheet,
 * so both always edit the same saved values.
 */
@Composable
fun ReaderSettingsForm(model: LibraryViewModel) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val settings = file.settings
    fun update(next: ReaderSettings) = model.updateSettings(next.clamped())

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AutoNightPaperSwitch(settings.autoNightPaper) { update(settings.copy(autoNightPaper = it)) }
        Text("纸色", style = MaterialTheme.typography.labelLarge)
        ChipRow(
            options = readerThemes,
            selected = settings.theme,
            label = { paletteOf(it).label },
            onSelect = { update(settings.copy(theme = it)) },
        )
        SettingSlider(
            label = "字号",
            value = settings.fontSize,
            range = 16f..32f,
            steps = 15,
            display = { it.toInt().toString() },
            onCommit = { update(settings.copy(fontSize = it)) },
        )
        SettingSlider(
            label = "行距",
            value = settings.lineHeight,
            range = 1.4f..2.4f,
            steps = 19,
            display = { String.format(Locale.CHINA, "%.2f", it) },
            onCommit = { update(settings.copy(lineHeight = it)) },
        )
        SettingSlider(
            label = "段距",
            value = settings.paragraphSpacing,
            range = 0f..40f,
            steps = 39,
            display = { it.toInt().toString() },
            onCommit = { update(settings.copy(paragraphSpacing = it)) },
        )
        Text("页边距", style = MaterialTheme.typography.labelLarge)
        ChipRow(
            options = marginChoices,
            selected = marginChoices.firstOrNull { it.first == settings.margin } ?: marginChoices[1],
            label = { it.second },
            onSelect = { update(settings.copy(margin = it.first)) },
        )
        Text("阅读方式", style = MaterialTheme.typography.labelLarge)
        ChipRow(
            options = flowChoices,
            selected = flowChoices.firstOrNull { it.first == settings.flow } ?: flowChoices[0],
            label = { it.second },
            onSelect = { update(settings.copy(flow = it.first)) },
        )
        Text("字体", style = MaterialTheme.typography.labelLarge)
        ChipRow(
            options = fontChoices,
            selected = fontChoices.firstOrNull { it.first == settings.serif } ?: fontChoices[0],
            label = { it.second },
            onSelect = { update(settings.copy(serif = it.first)) },
        )
        SwitchRow("加粗正文", settings.boldText) { update(settings.copy(boldText = it)) }
        SettingSlider(
            label = "阅读亮度",
            value = settings.brightness,
            range = 65f..100f,
            steps = 34,
            display = { "${it.toInt()}%" },
            onCommit = { update(settings.copy(brightness = it)) },
        )
        Text(
            "只改变阅读页的亮度，不改变系统亮度。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow("阅读工具自动收起", settings.autoHideTools, "翻页后自动回到沉浸阅读。") {
            update(settings.copy(autoHideTools = it))
        }
        SwitchRow("阅读时保持亮屏", settings.keepScreenOn, "仅在前台阅读正文时生效。") {
            update(settings.copy(keepScreenOn = it))
        }
        SwitchRow("音量键翻页", settings.volumePageTurn, "分页阅读时，音量加翻上一页，音量减翻下一页。") {
            update(settings.copy(volumePageTurn = it))
        }
        if (settings.volumePageTurn) {
            SwitchRow("反转音量键方向", settings.reverseVolume) { update(settings.copy(reverseVolume = it)) }
        }
        SwitchRow("手柄上下键翻页", settings.verticalPageTurn, "分页阅读时，也可使用键盘上下方向键。") {
            update(settings.copy(verticalPageTurn = it))
        }
        SwitchRow("点按立即翻页", settings.instantPageTurn, "点按或按键翻页时跳过滑动动画。") {
            update(settings.copy(instantPageTurn = it))
        }
        TapZoneSettings(settings.tapZones) { update(settings.copy(tapZones = it)) }
        QuickToolSettings(settings.quickTools) { update(settings.copy(quickTools = it)) }
        SwitchRow("显示时去掉空白段", settings.cleanText) { update(settings.copy(cleanText = it)) }
        SwitchRow("预读只用 Wi-Fi", settings.wifiOnlyDownloads) { update(settings.copy(wifiOnlyDownloads = it)) }
        TextButton(
            onClick = {
                update(
                    settings.copy(
                        theme = "paper",
                        flow = "paged",
                        fontSize = ReaderSettings.DEFAULT_FONT,
                        lineHeight = ReaderSettings.DEFAULT_LINE,
                        paragraphSpacing = ReaderSettings().paragraphSpacing,
                        brightness = 100f,
                        serif = true,
                        boldText = false,
                        margin = 26f,
                        autoHideTools = true,
                    ),
                )
            },
        ) {
            Text("恢复默认排版")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("版式预设", style = MaterialTheme.typography.labelLarge)
        var preset by remember { mutableStateOf("") }
        LaunchedEffect(file.presets.size) { preset = "" }
        OutlinedTextField(
            value = preset,
            onValueChange = { preset = it },
            label = { Text("把当前版式存为预设") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { model.savePreset(preset) }, enabled = preset.isNotBlank()) { Text("保存预设") }
        file.presets.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { model.applyPreset(item.id) }) { Text("应用") }
                TextButton(onClick = { model.deletePreset(item.id) }) { Text("删除") }
            }
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    display: (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    var current by remember(value) { mutableFloatStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(display(current), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = current,
            onValueChange = { current = it },
            valueRange = range,
            steps = steps,
            onValueChangeFinished = { onCommit(current) },
        )
    }
}

/** 两个排版入口使用同一控件，区分自动夜读和手选纸色。 */
@Composable
internal fun AutoNightPaperSwitch(checked: Boolean, onChecked: (Boolean) -> Unit) {
    SwitchRow("自动切换夜间纸色", checked, "应用进入夜晚时使用夜读纸色，白天恢复手选纸色。", onChecked)
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    description: String? = null,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChecked)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.minimumInteractiveComponentSize())
    }
}

/** 外观、排版、书架分组和替换规则设置。外观与阅读纸色分开保存。 */
@Composable
internal fun SettingsPage(
    model: LibraryViewModel,
    onBack: () -> Unit,
    onSources: (() -> Unit)? = null,
    onBackup: (() -> Unit)? = null,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    var group by remember { mutableStateOf("") }
    var pendingGroup by remember { mutableStateOf<app.justread.domain.ShelfGroup?>(null) }
    var ruleEditor by remember { mutableStateOf(false) }
    LaunchedEffect(file.groups.size) { group = "" }
    if (ruleEditor) RuleManager(model, null) { ruleEditor = false }

    TaskPage(title = "设置", onBack = onBack) {
        PageColumn {
            BusyBar(model.busy)
            SectionLabel("外观")
            // white/未知旧值没有对应选项，按实际外观回退到跟随系统。
            val selectedAppearance = appearanceChoices.firstOrNull { it.first == file.appearance } ?: appearanceChoices.first()
            SegmentedChoice(
                options = appearanceChoices,
                selected = selectedAppearance,
                label = { it.second },
                onSelect = { model.setAppearance(it.first) },
                modifier = Modifier.fillMaxWidth(),
            )
            val appearanceHint = if (selectedAppearance.first == "system") {
                if (isNight()) "已跟随系统：夜晚。" else "已跟随系统：白天。"
            } else {
                "已固定为${selectedAppearance.second}，不随系统切换。"
            }
            Text(
                "$appearanceHint 可在「阅读排版」调整纸色是否随应用进入夜间。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onSources != null || onBackup != null) {
                GroupCard {
                    if (onSources != null) {
                        GroupRow(
                            R.drawable.ic_design_source,
                            "书源管理",
                            "导入、启用和批量整理",
                            showDivider = onBackup != null,
                            onClick = onSources,
                        )
                    }
                    if (onBackup != null) {
                        GroupRow(R.drawable.ic_design_archive, "备份与同步", "阅读位置、笔记与配置", onClick = onBackup)
                    }
                }
            }
            SectionLabel("阅读排版")
            GroupCard {
                Column(Modifier.padding(16.dp)) { ReaderSettingsForm(model) }
            }
            SectionLabel("书架分组")
            GroupCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = group,
                        onValueChange = { group = it },
                        label = { Text("新的书架分组") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { model.createGroup(group) }, enabled = group.isNotBlank()) { Text("创建分组") }
                    file.groups.forEachIndexed { index, item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            TextButton(enabled = index > 0, onClick = { model.shiftGroup(item.id, -1) }) { Text("上移") }
                            TextButton(enabled = index < file.groups.lastIndex, onClick = { model.shiftGroup(item.id, 1) }) { Text("下移") }
                            TextButton(onClick = { pendingGroup = item }) { Text("删除") }
                        }
                    }
                    if (file.groups.isEmpty()) {
                        Text(
                            "还没有分组。创建后可以在书架的书籍操作里把书放进去。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            SectionLabel("正文替换")
            GroupCard {
                TaskRow(R.drawable.ic_design_type, "全局替换规则", "${file.textRules.count { it.bookId == null }} 条 · 导入、编辑与排序",
                    onClick = { ruleEditor = true })
            }
        }
    }

    pendingGroup?.let { item ->
        val members = file.books.count { item.id in it.groupIds }
        ConfirmDialog(
            title = "删除分组「${item.name}」？",
            body = if (members > 0) {
                "组内 $members 本书会回到未分组。书籍、进度和笔记不受影响。"
            } else {
                "这个分组里还没有书。"
            },
            confirmLabel = "删除分组",
            danger = true,
            onConfirm = {
                pendingGroup = null
                model.deleteGroup(item.id)
            },
            onDismiss = { pendingGroup = null },
        )
    }
}
