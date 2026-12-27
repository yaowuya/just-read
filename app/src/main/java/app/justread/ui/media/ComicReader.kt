package app.justread.ui.media

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.justread.ui.TaskHeading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 阅读系统文件选择器授予的本地 CBZ/ZIP。只回报已显示的零基图片下标，界面页码从 1 开始。 */
@Composable
internal fun ComicReader(
    uri: Uri,
    title: String,
    initialPosition: Int,
    onProgress: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val heading = title.ifBlank { "本地漫画" }
    var attempt by remember(uri) { mutableIntStateOf(0) }
    key(uri, attempt) {
        var archive by remember { mutableStateOf<ComicArchive?>(null) }
        var problem by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            tryComic("无法打开漫画，请检查文件和读取权限。", { problem = it }) {
                holdComic(context, uri) { archive = it }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                val comic = archive
                if (comic == null || problem != null) {
                    BackHandler(onBack = onBack)
                    TaskHeading(heading, onBack)
                    ComicStatus(problem, "正在打开漫画…") { attempt++ }
                } else {
                    ComicPages(comic, heading, initialPosition, onProgress, onBack)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ComicPages(
    comic: ComicArchive,
    title: String,
    initialPosition: Int,
    onProgress: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val pager = rememberPagerState(initialPage = initialPosition.coerceIn(0, comic.pageCount - 1)) { comic.pageCount }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val current = pager.currentPage
    val settled = pager.settledPage
    val zoom = remember(current, viewport) { ComicZoom(viewport) }
    val progress = rememberComicProgress(pager, onProgress)
    LaunchedEffect(progress, current, settled, zoom.ready) {
        delay(2500)
        progress.save()
    }
    fun back() {
        progress.save()
        onBack()
    }
    BackHandler(onBack = ::back)
    TaskHeading(title, ::back) {
        TextButton(enabled = zoom.ready, onClick = { zoom.toggle() }) {
            Text(if (zoom.scale > 1f) "还原" else "放大")
        }
    }
    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxWidth().weight(1f).onSizeChanged { viewport = it },
        userScrollEnabled = !zoom.ready || zoom.scale == 1f,
    ) { page ->
        if (viewport.width > 0 && viewport.height > 0) {
            key(page, viewport) {
                ComicPage(comic, page, viewport, zoom.takeIf { page == current }) { ready ->
                    progress.update(page, settled, ready)
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    ComicNavigation(pager)
}

/** 每次打开独立记录已显示的页，尚未显示任何图片时不覆盖上次续读点。 */
internal class ComicProgress(private val onProgress: (Int) -> Unit) {
    private var displayed: Int? = null
    private var saved: Int? = null

    /** 滑动过程中预先解码的邻页、加载中和失败页都保留上一张有效图片。 */
    fun update(current: Int, settled: Int, ready: Boolean) {
        if (ready && current == settled) displayed = current
    }

    /** 延时提交、暂停和退出共用同一续读点，同一页只回报一次。 */
    fun save() {
        val page = displayed ?: return
        if (page == saved) return
        onProgress(page)
        saved = page
    }
}

/** 暂停和离开不等待延时提交，立即补交最后一张已显示的图片。 */
@Composable
private fun rememberComicProgress(pager: PagerState, onProgress: (Int) -> Unit): ComicProgress {
    val callback by rememberUpdatedState(onProgress)
    val progress = remember(pager) { ComicProgress { callback(it) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, progress) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) progress.save() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            progress.save()
        }
    }
    return progress
}

@Composable
private fun ComicNavigation(pager: PagerState) {
    val scope = rememberCoroutineScope()
    var jumping by remember { mutableStateOf(false) }
    val current = pager.currentPage
    val count = pager.pageCount
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(enabled = current > 0, onClick = { scope.launch { pager.animateScrollToPage(current - 1) } }) {
            Text("上一页")
        }
        TextButton(onClick = { jumping = true }, enabled = count > 1) {
            Text("${current + 1} / $count${if (count > 1) "  跳页" else ""}", maxLines = 1)
        }
        TextButton(enabled = current < count - 1, onClick = { scope.launch { pager.animateScrollToPage(current + 1) } }) {
            Text("下一页")
        }
    }
    if (jumping) {
        ComicJump(count, onDismiss = { jumping = false }) { target ->
            jumping = false
            scope.launch { pager.scrollToPage(target) }
        }
    }
}

@Composable
private fun ComicJump(count: Int, onDismiss: () -> Unit, onJump: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val page = input.toIntOrNull()?.takeIf { it in 1..count }
    fun jump() {
        if (page != null) onJump(page - 1)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转到指定页") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) input = it },
                label = { Text("页码（1 至 $count）") },
                singleLine = true,
                isError = input.isNotEmpty() && page == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { jump() }),
            )
        },
        confirmButton = { TextButton(enabled = page != null, onClick = ::jump) { Text("跳转") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ComicPage(
    comic: ComicArchive,
    page: Int,
    viewport: IntSize,
    zoom: ComicZoom?,
    onDisplay: (Boolean) -> Unit,
) {
    var image by remember { mutableStateOf<ComicImage?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        problem = null
        tryComic("无法读取这页图片，可以翻到其他页。", { problem = it }) {
            image = comic.decodePage(page, viewport)
        }
    }
    val decoded = image
    // 当前页提交到界面时同步记录，预加载的邻页没有缩放控制权，也不参与续读。
    if (zoom != null) SideEffect { onDisplay(decoded != null) }
    if (decoded == null) {
        ComicStatus(problem, "正在加载第 ${page + 1} 页…") { attempt++ }
        return
    }
    val gestures = if (zoom == null) Modifier else {
        DisposableEffect(zoom, decoded) {
            zoom.image = decoded.size
            onDispose { zoom.image = null }
        }
        val state = rememberTransformableState { factor, pan, _ -> zoom.change(factor, pan) }
        Modifier.transformable(state, canPan = { zoom.scale > 1f })
            .pointerInput(zoom) { detectTapGestures(onDoubleTap = { zoom.toggle() }) }
    }
    val fit = comicFit(viewport, decoded.size)
    Canvas(Modifier.fillMaxSize().clipToBounds().then(gestures).semantics {
        role = Role.Image
        contentDescription = "漫画第 ${page + 1} 页"
    }) {
        // 始终在视口大小的画布上变换采样图，避免给旋转或放大的长图分配新位图。
        val position = center + (zoom?.pan ?: Offset.Zero)
        val factor = fit * (zoom?.scale ?: 1f)
        val bitmap = decoded.bitmap
        withTransform({
            translate(position.x, position.y)
            rotate(decoded.orientation.degrees.toFloat(), Offset.Zero)
            scale(if (decoded.orientation.mirrorX) -factor else factor, factor, Offset.Zero)
            translate(-bitmap.width / 2f, -bitmap.height / 2f)
        }) {
            drawImage(bitmap)
        }
    }
}

/** 放大和拖动均以整页适配视口后的尺寸为基准，图片按阅读方向计宽高。 */
internal class ComicZoom(private val viewport: IntSize) {
    var image by mutableStateOf<IntSize?>(null)
    val ready get() = image != null
    var scale by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set

    /** 普通图片居中放大两倍，长条图放到适宽并从顶部开始；再点一次还原。 */
    fun toggle() {
        val size = image ?: return
        scale = if (scale > 1f) 1f else maxOf(2f, widthZoom(size))
        pan = if (scale > 2f) Offset(0f, limits(size, scale).y) else Offset.Zero
    }

    /** 捏合至少可达到适宽倍率；拖动不越过图边，也不额外分配放大后的位图。 */
    fun change(factor: Float, shift: Offset) {
        val size = image ?: return
        val next = (scale * factor).coerceIn(1f, maxOf(5f, widthZoom(size)))
        val limit = limits(size, next)
        val moved = pan * (next / scale) + shift
        pan = Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y))
        scale = next
    }

    private fun widthZoom(size: IntSize) = (viewport.width.toFloat() / size.width) / comicFit(viewport, size)

    private fun limits(size: IntSize, zoom: Float): Offset {
        val factor = comicFit(viewport, size) * zoom
        return Offset(
            ((size.width * factor - viewport.width) / 2).coerceAtLeast(0f),
            ((size.height * factor - viewport.height) / 2).coerceAtLeast(0f),
        )
    }
}

private fun comicFit(viewport: IntSize, image: IntSize) =
    minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)

@Composable
private fun ComicStatus(problem: String?, loading: String, retry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (problem == null) CircularProgressIndicator()
        Text(problem ?: loading, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (problem != null) TextButton(onClick = retry) { Text("重试") }
    }
}

private suspend fun tryComic(fallback: String, fail: (String) -> Unit, load: suspend () -> Unit) {
    try {
        load()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (problem: ComicProblem) {
        fail(problem.hint)
    } catch (_: OutOfMemoryError) {
        fail("可用内存不足，请关闭其他应用后重试。")
    } catch (_: Exception) {
        fail(fallback)
    }
}
