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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.domain.Book
import app.justread.domain.markDisplay
import app.justread.reader.Anchor
import app.justread.reader.SpeechCursor
import app.justread.reader.SpeechQueue
import app.justread.reader.sameChapter
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 从当前阅读锚点开始离线听书。只有退出前手动选定的有效章节会交给正文跳转。 */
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
    var queue by remember { mutableStateOf(SpeechQueue(chapter)) }
    val index = queue.index
    var directory by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var autoLoading by remember { mutableStateOf(false) }
    var resumeNext by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val stale = !entry.sameChapter(book, index) || entry.canListen(index) != book.canListen(index)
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

    fun currentBook() = model.library.value.file.books.find { it.id == entry.id }
    fun bound(target: Int): Boolean {
        val current = currentBook() ?: return false
        return entry.sameChapter(current, target) && current.canListen(target)
    }
    fun close() {
        player.close()
        val selected = queue.destination
        if (selected != null && bound(selected)) onChapter(selected) else onClose()
    }
    fun switchTo(target: SpeechQueue, automatic: Boolean) {
        if (loading || stale || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        message = ""
        loading = true
        autoLoading = automatic
        // 同一主线程事件内登记切章，避免先暂停或定时到点、后启动加载的竞态。
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                player.changeChapter {
                    check(bound(target.index)) { "目录已变更，请返回正文。" }
                    val script = model.speechCursor(entry, target.index, automatic)
                    if (automatic) {
                        check(queue.nextCached(entry, currentBook()) == target) { "后续章节已变更，已停止连读。" }
                    } else {
                        check(bound(target.index)) { "目录已变更，请返回正文。" }
                    }
                    script
                }
                queue = target
                resumeNext = false
                if (automatic) player.play()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "加载章节失败，请重试。"
            } finally {
                loading = false
                autoLoading = false
            }
        }
    }
    fun select(target: Int, fromDirectory: Boolean = false) {
        if (loading || stale) return
        directory = false
        switchTo(queue.select(target, fromDirectory), automatic = false)
    }
    val cursor = player.cursor
    // 所有定位动作都属于渲染它们时的游标。切章后到达的按钮和拖动回调不操作新正文。
    fun control(action: () -> Unit) {
        if (!loading && !stale && cursor === player.cursor && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) action()
    }
    val position by cursor.positions.collectAsStateWithLifecycle()
    var drag by remember(cursor) { mutableStateOf<Float?>(null) }
    SideEffect {
        player.onChapterFinished = finished@{
            val after = queue.completed() ?: return@finished
            queue = after
            if (drag != null || directory) return@finished
            val target = after.nextCached(entry, currentBook())
            if (target == null) message = "后续没有可连续朗读的本地章节。"
            else {
                // 睡眠定时或手动暂停可能发生在载入期间，只有成功换章才能清除续读意图。
                resumeNext = true
                switchTo(target, automatic = true)
            }
        }
    }
    val at = drag?.roundToInt() ?: position
    val length = cursor.text.length
    val navigate = !stale && !loading
    val playing = player.active || autoLoading
    val enabled = navigate && player.voice != null && remember(cursor) { cursor.text.isNotBlank() }
    val previousParagraph = if (enabled) cursor.adjacentParagraph(forward = false) else null
    val nextParagraph = if (enabled) cursor.adjacentParagraph(forward = true) else null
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
                    onValueChangeFinished = { control { drag?.let { player.seek(it.roundToInt()) } }; drag = null },
                )
                Text("约 ${clock(at)} / ${clock(length)} · $at / $length 字", fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = navigate && previous != null, onClick = { previous?.let { select(it) } }) {
                        Icon(Icons.Outlined.SkipPrevious, "上一章")
                    }
                    IconButton(enabled = enabled && at > 0, onClick = { control { player.seek(cursor.skip(-15, player.rate)) } }) {
                        Text("−15s", Modifier.semantics { contentDescription = "后退 15 秒（估算）" })
                    }
                    FilledIconButton(enabled = enabled || autoLoading, onClick = {
                        message = ""
                        // 加载后续章时同样允许暂停，撤销尚未返回的自动播放。
                        if (playing) {
                            player.pause()
                            autoLoading = false
                        } else control {
                            val target = queue.startingBody(entry, currentBook(), resumeNext && cursor.position >= cursor.text.length)
                            when {
                                target == null -> message = "没有可连续朗读的本地正文。"
                                target.index != index -> switchTo(target, automatic = true)
                                else -> player.play()
                            }
                        }
                    }) {
                        if (playing) Icon(Icons.Outlined.Pause, "暂停朗读") else Icon(Icons.Outlined.PlayArrow, "开始朗读")
                    }
                    IconButton(enabled = enabled && at < length, onClick = { control { player.seek(cursor.skip(15, player.rate)) } }) {
                        Text("+15s", Modifier.semantics { contentDescription = "前进 15 秒（估算）" })
                    }
                    IconButton(enabled = navigate && next != null, onClick = { next?.let { select(it) } }) {
                        Icon(Icons.Outlined.SkipNext, "下一章")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = previousParagraph != null, onClick = { previousParagraph?.let { control { player.seek(it) } } }) {
                        Text("上一段")
                    }
                    TextButton(enabled = navigate, onClick = { control { directory = true } }) { Text("目录", color = tones.ink) }
                    TextButton(enabled = nextParagraph != null, onClick = { nextParagraph?.let { control { player.seek(it) } } }) {
                        Text("下一段")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SpeechOption(enabled, tones, "${player.rate}×", listOf(.75f, 1f, 1.25f, 1.5f, 2f), { "$it × 语速" }) {
                        control { player.seek(cursor.position, rate = it) }
                    }
                    SpeechOption(enabled, tones, if (player.minutes == 0) "定时关闭" else "${player.minutes} 分钟",
                        listOf(0, 15, 30, 45, 60), { if (it == 0) "不开启" else "$it 分钟" }, player::timer)
                }
                SpeechOption(enabled, tones, "范围 · ${speechRangeLabel(queue.remaining)}",
                    listOf(1, 2, 3, 5, null), ::speechRangeLabel) { count ->
                    queue = queue.copy(remaining = count)
                    message = ""
                }
                if (player.voices.isNotEmpty()) {
                    SpeechOption(enabled, tones, "离线声音 · ${player.voice?.name}", player.voices, { it.name }) {
                        control { player.seek(cursor.position, voice = it) }
                    }
                }
                Text("连读仅限本地已有正文，章数含本章。时间为估算值，退出即停，只有手动选章会改变阅读位置。",
                    fontSize = 12.sp, lineHeight = 19.sp)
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
                    val available = navigate && entry.canListen(i)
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

private suspend fun LibraryViewModel.speechCursor(entry: Book, target: Int, automatic: Boolean): SpeechCursor {
    // 缓存标记和文件可能不同步。只有用户手动切章才允许 ensureChapter 回源。
    val raw = if (automatic) paragraphs(entry.id, entry.chapters[target].id) else ensureChapter(entry.id, target)
    val file = library.value.file
    return withContext(Dispatchers.Default) {
        val display = if (file.settings.cleanText) raw.map { file.markDisplay(entry, it) } else raw
        val script = SpeechCursor(display)
        check(script.text.isNotBlank()) {
            if (automatic) "下一章没有可朗读的本地正文，已停止连读。" else "本章暂无可朗读正文。"
        }
        script
    }
}

private fun speechRangeLabel(chapters: Int?) = when (chapters) {
    null -> "连续朗读缓存章节"
    1 -> "仅朗读本章"
    else -> "读完 $chapters 章停止"
}

@Composable
private fun <T> SpeechOption(
    enabled: Boolean, tones: ReaderTones, title: String, options: List<T>, label: (T) -> String, choose: (T) -> Unit,
) {
    var expanded by remember(enabled) { mutableStateOf(false) }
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
