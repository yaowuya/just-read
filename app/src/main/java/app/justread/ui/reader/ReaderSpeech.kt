package app.justread.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.justread.domain.Book
import app.justread.reader.Anchor
import app.justread.reader.SpeechCursor
import app.justread.reader.sameChapter
import app.justread.text.TextRules
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun SpeakDialog(
    model: LibraryViewModel, book: Book, chapter: Int, anchor: Anchor, paragraphs: List<String>,
    tones: ReaderTones, onClose: () -> Unit, onChapter: (Int) -> Unit,
) {
    val entry = remember { book }
    val player = remember { OfflineSpeech(SpeechCursor(paragraphs, anchor)) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var index by remember { mutableIntStateOf(chapter) }
    var destination by remember { mutableStateOf<Int?>(null) }
    var directory by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val stale = !entry.sameChapter(book, index)
    DisposableEffect(player) {
        player.connect(context)
        onDispose { player.close() }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(stale) { if (stale) player.pause() }

    fun bound(target: Int) = entry.sameChapter(model.library.value.file.books.find { it.id == entry.id }, target)
    fun close() {
        player.close()
        // Never send a timing estimate, pause, or seek back to the reading page.
        val selected = destination
        if (selected != null && bound(selected)) onChapter(selected) else onClose()
    }
    fun select(target: Int, fromDirectory: Boolean = false) {
        directory = false
        if (loading || stale) return
        message = ""
        loading = true
        scope.launch {
            try {
                player.changeChapter {
                    check(bound(target)) { "目录已变更，请返回正文。" }
                    val raw = model.ensureChapter(entry.id, target)
                    val file = model.library.value.file
                    val script = withContext(Dispatchers.Default) {
                        val display = if (!file.settings.cleanText) raw else raw.map {
                            TextRules.apply(it.trim(), file.textRules, entry, title = false, clean = true)
                        }
                        SpeechCursor(display)
                    }
                    check(bound(target)) { "目录已变更，请返回正文。" }
                    check(script.text.isNotBlank()) { "本章暂无可朗读正文。" }
                    script
                }
                index = target
                destination = target.takeIf { fromDirectory || it != chapter }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "加载章节失败，请重试。"
            } finally {
                loading = false
            }
        }
    }
    val cursor = player.cursor
    val position by cursor.positions.collectAsState()
    var drag by remember(cursor) { mutableStateOf<Float?>(null) }
    val at = drag?.roundToInt() ?: position
    val length = cursor.text.length
    val navigate = !stale && !loading
    val enabled = navigate && player.voice != null && remember(cursor) { cursor.text.isNotBlank() }
    val previous = remember(index) { (index - 1 downTo 0).firstOrNull { entry.canListen(it) } }
    val next = remember(index) { (index + 1 until entry.chapters.size).firstOrNull { entry.canListen(it) } }
    fun clock(offset: Int): String {
        val seconds = cursor.seconds(offset, player.rate)
        return "%02d:%02d".format(seconds / 60, seconds % 60)
    }
    AlertDialog(
        onDismissRequest = ::close, containerColor = tones.panel, titleContentColor = tones.ink, textContentColor = tones.muted,
        title = { Text("听书 · ${entry.title}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.chapters[index].title, color = tones.ink, fontSize = 17.sp)
                Text(when {
                    stale -> "书籍或来源已变更，请返回正文。"
                    loading -> "正在加载章节…"
                    length == 0 -> "暂无可朗读正文。"
                    else -> player.state.label
                })
                if (message.isNotEmpty()) Text(message)
                Slider(
                    value = drag ?: position.toFloat(), valueRange = 0f..length.coerceAtLeast(1).toFloat(), enabled = enabled,
                    onValueChange = { drag = it },
                    onValueChangeFinished = { drag?.let { player.seek(it.roundToInt()) }; drag = null },
                )
                Text("约 ${clock(at)} / ${clock(length)} · $at / $length 字", fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = navigate && previous != null, onClick = { previous?.let { select(it) } }) {
                        Icon(Icons.Outlined.SkipPrevious, "上一章")
                    }
                    IconButton(enabled = enabled && at > 0, onClick = { player.seek(cursor.skip(-15, player.rate)) }) {
                        Text("−15s", Modifier.semantics { contentDescription = "后退 15 秒（估算）" })
                    }
                    FilledIconButton(enabled = enabled, onClick = {
                        message = ""
                        if (player.active) player.pause() else player.play()
                    }) {
                        if (player.active) Icon(Icons.Outlined.Pause, "暂停朗读") else Icon(Icons.Outlined.PlayArrow, "开始朗读")
                    }
                    IconButton(enabled = enabled && at < length, onClick = { player.seek(cursor.skip(15, player.rate)) }) {
                        Text("+15s", Modifier.semantics { contentDescription = "前进 15 秒（估算）" })
                    }
                    IconButton(enabled = navigate && next != null, onClick = { next?.let { select(it) } }) {
                        Icon(Icons.Outlined.SkipNext, "下一章")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SpeechOption(enabled, tones, "${player.rate}×", listOf(.75f, 1f, 1.25f, 1.5f, 2f), { "$it × 语速" }) {
                        player.seek(cursor.position, rate = it)
                    }
                    SpeechOption(enabled, tones, if (player.minutes == 0) "定时关闭" else "${player.minutes} 分钟",
                        listOf(0, 15, 30, 45, 60), { if (it == 0) "不开启" else "$it 分钟" }, player::timer)
                    TextButton(enabled = navigate, onClick = { directory = true }) { Text("目录", color = tones.ink) }
                }
                if (player.voices.isNotEmpty()) {
                    SpeechOption(enabled, tones, "离线声音 · ${player.voice?.name}", player.voices, { it.name }) {
                        player.seek(cursor.position, voice = it)
                    }
                }
                Text("时间按字数和语速估算。退出后停止，只有切换章节会改变阅读位置。", fontSize = 12.sp, lineHeight = 19.sp)
            }
        },
        confirmButton = { TextButton(onClick = ::close) { Text("回到正文", color = tones.ink) } },
    )
    if (directory) AlertDialog(
        onDismissRequest = { directory = false }, containerColor = tones.panel, titleContentColor = tones.ink,
        title = { Text("听书目录") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), state = rememberLazyListState(index)) {
                items(entry.chapters.size) { i ->
                    val available = entry.canListen(i)
                    Text(
                        (if (i == index) "当前 · " else "") + entry.chapters[i].catalogLabel,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = available) { select(i, true) }.padding(vertical = 14.dp),
                        color = if (available) tones.ink else tones.muted,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { directory = false }) { Text("关闭", color = tones.ink) } },
    )
}

private fun Book.canListen(index: Int) = chapters[index].let { !it.volume && !it.locked }

@Composable
private fun <T> SpeechOption(
    enabled: Boolean, tones: ReaderTones, title: String, options: List<T>, label: (T) -> String, choose: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled = enabled, onClick = { expanded = true }) {
            Text(title, color = if (enabled) tones.ink else tones.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { value ->
                DropdownMenuItem(text = { Text(label(value)) }, onClick = { expanded = false; choose(value) })
            }
        }
    }
}
