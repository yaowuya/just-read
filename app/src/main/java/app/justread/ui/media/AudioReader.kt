package app.justread.ui.media

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.justread.ui.PrimaryButton
import app.justread.ui.TextActionButton
import app.justread.ui.screens.BusyBar
import app.justread.ui.screens.GroupCard
import app.justread.ui.screens.PageColumn
import app.justread.ui.screens.TaskPage
import app.justread.ui.screens.TaskRow
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.GroupTitleStyle
import app.justread.ui.theme.SupportTextStyle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 播放系统选择的本地音频。初始位置与回传位置均为毫秒，由调用方按文档持久化。 */
@Composable
internal fun AudioReader(
    uri: Uri,
    title: String,
    initialPosition: Int,
    onProgress: (Int) -> Unit,
    onBack: () -> Unit,
) {
    // 文档切换时连同进度回调一起隔离。外部保存引起的重组不重置同一本书的播放位置。
    key(uri) {
        val context = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val save by rememberUpdatedState(onProgress)
        val player = remember { AudioPlayer(context, scope, uri, title, AudioTimeline(initialPosition) { save(it) }) }
        LifecycleResumeEffect(player) {
            player.enter()
            onPauseOrDispose { player.leave() }
        }
        LaunchedEffect(player.status) {
            if (player.status == AudioStatus.Playing) {
                while (true) {
                    delay(500)
                    player.poll()
                }
            }
        }
        val leave = {
            player.leave()
            onBack()
        }
        BackHandler(onBack = leave)
        TaskPage("本地听书", onBack = leave) {
            PageColumn {
                AudioControls(player, title, leave)
                if (!player.status.failed && player.status != AudioStatus.Loading) {
                    AudioOptions(player)
                    Text("离开此页或切到后台会暂停播放并保留进度。", style = CaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AudioControls(player: AudioPlayer, title: String, leave: () -> Unit) {
    val status = player.status
    val cursor = player.timeline
    val position by cursor.position.collectAsState()
    val finished = position == cursor.duration && (status == AudioStatus.Ready || status == AudioStatus.Paused)
    val colors = MaterialTheme.colorScheme
    GroupCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Headphones, null, Modifier.size(32.dp), tint = colors.primary)
            Text(title.ifBlank { "本地音频" }, style = GroupTitleStyle, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (finished) "播放完毕" else status.label, style = SupportTextStyle,
                color = if (status.failed) colors.error else colors.onSurfaceVariant, textAlign = TextAlign.Center)
            when {
                status.failed -> {
                    PrimaryButton("重试", player::retry)
                    TextActionButton("返回上一页", leave)
                }
                status == AudioStatus.Loading -> {
                    BusyBar(true)
                    TextActionButton("取消", leave)
                }
                else -> AudioTransport(player, position)
            }
        }
    }
}

@Composable
private fun AudioTransport(player: AudioPlayer, position: Int) {
    val cursor = player.timeline
    val duration = cursor.duration
    var drag by remember { mutableStateOf<Float?>(null) }
    val at = drag?.roundToInt() ?: position
    val elapsed = audioClock(at / 1000)
    val total = audioClock(duration / 1000)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = drag ?: position.toFloat(), valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { player.seek(it.roundToInt()) }
                drag = null
            },
            modifier = Modifier.semantics {
                contentDescription = "播放进度"
                stateDescription = "$elapsed / $total"
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(elapsed, style = CaptionStyle)
            Text(total, style = CaptionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(enabled = position > 0, onClick = { player.seek(cursor.skipTarget(forward = false)) },
            modifier = Modifier.weight(1f)) { Text("后退 15 秒", textAlign = TextAlign.Center) }
        FilledIconButton(onClick = player::toggle, modifier = Modifier.size(60.dp)) {
            val iconSize = Modifier.size(32.dp)
            when {
                player.status == AudioStatus.Playing -> Icon(Icons.Outlined.Pause, "暂停", iconSize)
                position == duration -> Icon(Icons.Outlined.Replay, "重新播放", iconSize)
                else -> Icon(Icons.Outlined.PlayArrow, "播放", iconSize)
            }
        }
        TextButton(enabled = position < duration, onClick = { player.seek(cursor.skipTarget(forward = true)) },
            modifier = Modifier.weight(1f)) { Text("前进 15 秒", textAlign = TextAlign.Center) }
    }
}

@Composable
private fun AudioOptions(player: AudioPlayer) {
    val seconds by player.sleep.seconds.collectAsState()
    GroupCard {
        AudioOption(Icons.Outlined.Speed, "播放倍速", "${player.rate}×", listOf(.75f, 1f, 1.25f, 1.5f, 1.75f, 2f),
            { "$it×" }, player::speed)
        HorizontalDivider(Modifier.padding(horizontal = 15.dp), color = MaterialTheme.colorScheme.outlineVariant)
        AudioOption(Icons.Outlined.Bedtime, "睡眠定时", if (seconds > 0) "还剩 ${audioClock(seconds)}" else "未开启",
            listOf(0, 1, 5, 15, 30, 45, 60), { if (it == 0) "关闭定时" else "$it 分钟" }, player.sleep::set)
    }
}

@Composable
private fun <T> AudioOption(
    icon: ImageVector, title: String, value: String, choices: List<T>, label: (T) -> String, select: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TaskRow(icon, title, trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = SupportTextStyle, color = MaterialTheme.colorScheme.primary)
                Icon(Icons.Outlined.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, onClick = { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(label(choice)) }, onClick = {
                    expanded = false
                    select(choice)
                })
            }
        }
    }
}
