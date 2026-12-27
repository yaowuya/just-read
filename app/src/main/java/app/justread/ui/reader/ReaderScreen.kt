package app.justread.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.data.MarkTarget
import app.justread.domain.ReaderMark
import app.justread.domain.matches
import app.justread.domain.markDisplay
import app.justread.domain.ReaderSettings
import app.justread.reader.Anchor
import app.justread.reader.ChapterJump
import app.justread.reader.ChapterLanding
import app.justread.reader.ChapterOffsets
import app.justread.reader.ChapterTurnTarget
import app.justread.reader.EdgeTurnConnection
import app.justread.reader.boundaryTurnAllowed
import app.justread.reader.chapterTurnTarget
import app.justread.reader.LocalProgressIndex
import app.justread.reader.PageSelection
import app.justread.reader.PageSlice
import app.justread.reader.anchorOfPage
import app.justread.reader.itemOfAnchor
import app.justread.reader.pageOfAnchor
import app.justread.reader.paginate
import app.justread.reader.paragraphGap
import app.justread.reader.readerChapterProgress
import app.justread.reader.readerPageProgress
import app.justread.reader.scrollSlices
import app.justread.text.TextRules
import app.justread.ui.LibraryViewModel
import app.justread.ui.isNight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReaderSheet { Toc, Notes, Editor, Typography, Source, More, Search, Mark, Speak, Help, Settings, RefreshError, LoadError, Finish, Assistant }

private val anchorSaver = Saver<Anchor, IntArray>(
    save = { intArrayOf(it.paragraph, it.offset) }, restore = { Anchor(it[0], it[1]) },
)

internal data class FailedChapter(val jump: ChapterJump, val reason: String)
private class LoadedChapter(val id: String, val text: List<String>, val prepared: PreparedLayout? = null)

/** Both the visible chapter and the pending destination use identical page measurements. */
private data class ReaderPagination(val typesetter: ReaderTypesetter, val height: Int, val gap: Int) {
    fun measure(paragraphs: List<String>, checkpoint: () -> Unit): List<List<PageSlice>> =
        paginate(paragraphs, height, gap, indentOpening = true) { text, indent ->
            checkpoint()
            typesetter.heightOf(text, indent)
        }
}

private data class LandingLayout(
    val display: (String) -> String,
    val pagination: ReaderPagination?,
    val ready: Boolean,
)

private data class PreparedLayout(val layout: LandingLayout, val landing: ChapterLanding)

/** 页缓存只留最近几章的预分页结果：整章段落与切片体积大，不能随已读章节无限累积。 */
private const val PAGE_CACHE_LIMIT = 5

/** 按书库记录和字符锚点打开正文。纸色可随应用切换；切换不改变阅读位置。 */
@Composable
fun ReaderScreen(
    model: LibraryViewModel,
    bookId: String,
    initialChapter: Int,
    initialParagraph: Int,
    onBack: () -> Unit,
    onManageSources: () -> Unit,
    initialOffset: Int = 0,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val settings = snapshot.file.settings
    val tones = readerTones(settings.displayedPaper(isNight()))
    var switchedId by rememberSaveable(bookId) { mutableStateOf<String?>(null) }
    val activeId = switchedId ?: bookId
    val book = snapshot.file.books.find { it.id == activeId }
    if (book == null) {
        ReaderNotice(tones, "没有找到这本书", "它可能已经从书架移除。", onBack)
        return
    }
    if (book.chapters.isEmpty()) {
        ReaderNotice(tones, "还没有可读正文", "目录可以查看；载入正文后，再从这里开始阅读。", onBack)
        return
    }
    key(activeId) {
        ReaderContent(
            model = model,
            file = snapshot.file,
            archive = snapshot.catalogVariants[activeId].orEmpty(),
            book = book,
            settings = settings,
            tones = tones,
            initialChapter = if (switchedId == null) initialChapter else -1,
            initialParagraph = if (switchedId == null) initialParagraph else -1,
            initialOffset = initialOffset,
            onBack = onBack,
            onSwitchBook = { next -> switchedId = next },
            onManageSources = onManageSources,
        )
    }
}

@Composable
private fun ReaderContent(
    model: LibraryViewModel,
    file: LibraryFile,
    archive: List<Book>,
    book: Book,
    settings: ReaderSettings,
    tones: ReaderTones,
    initialChapter: Int,
    initialParagraph: Int,
    initialOffset: Int,
    onBack: () -> Unit,
    onSwitchBook: (String) -> Unit,
    onManageSources: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val margin = settings.margin.coerceIn(12f, 48f).dp
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val shortScreen = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() <= 700.dp }

    var chapter by rememberSaveable {
        mutableIntStateOf((if (initialChapter >= 0) initialChapter else book.chapterIndex).coerceIn(0, book.chapters.lastIndex))
    }
    var anchor by rememberSaveable(stateSaver = anchorSaver) {
        mutableStateOf(
            if (initialParagraph >= 0) Anchor(initialParagraph, initialOffset)
            else Anchor(book.paragraphIndex, book.characterOffset),
        )
    }
    var loaded by remember { mutableStateOf<LoadedChapter?>(null) }
    var pending by remember { mutableStateOf<ChapterJump?>(null) }
    var failed by remember { mutableStateOf<FailedChapter?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var jumpToken by remember { mutableIntStateOf(0) }

    var chrome by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<ReaderSheet?>(null) }
    var markTarget by remember { mutableStateOf<MarkTarget?>(null) }
    var selection by remember { mutableStateOf<PageSelection?>(null) }
    var selectionOrigin by remember { mutableStateOf<PageSelection?>(null) }
    var autoSeconds by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var handledRefresh by remember { mutableIntStateOf(0) }
    var refreshError by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<NoteEditorTarget?>(null) }
    var readerHint by remember { mutableStateOf<String?>(null) }
    // 每次提示都换 token：文案相同也要重新计时，不能让上一次的 2.2 秒延时提前收掉它。
    var readerHintToken by remember { mutableIntStateOf(0) }
    var hintBottomBarHeight by remember { mutableIntStateOf(0) }
    var hintSelectionBarHeight by remember { mutableIntStateOf(0) }
    var hintFooterHeight by remember { mutableIntStateOf(0) }

    fun showReaderHint(text: String) {
        readerHint = text
        readerHintToken++
    }

    // 阅读器打开时由这里接住 model.message，显示在正文上方的轻提示里，不再走全宽 Snackbar。
    val incomingMessage = model.message
    LaunchedEffect(incomingMessage) {
        if (!incomingMessage.isNullOrBlank()) {
            showReaderHint(incomingMessage)
            if (model.message == incomingMessage) model.clearMessage()
        }
    }
    LaunchedEffect(readerHintToken) {
        if (readerHint != null) {
            delay(2200)
            readerHint = null
        }
    }

    val meta: ChapterMeta = book.chapters.getOrNull(chapter) ?: book.chapters.last()
    val visibleChapter = loaded?.takeIf { it.id == meta.id }
    val body = visibleChapter?.text
    val request = pending
    val target = (request?.chapter ?: chapter).coerceIn(0, book.chapters.lastIndex)
    val targetMeta = book.chapters[target]
    val loading = body == null || request != null
    val display = remember(file.textRules, settings.cleanText, book.id, book.title, book.sourceId) {
        { raw: String -> file.markDisplay(book, raw) }
    }
    val prepared = visibleChapter?.prepared?.takeIf { it.layout.display === display }
    val paragraphs = remember(body, display) {
        prepared?.landing?.paragraphs ?: if (settings.cleanText) body.orEmpty().map(display) else body.orEmpty()
    }
    val offsets = remember(paragraphs) { ChapterOffsets(paragraphs) }
    val hasText = remember(paragraphs) { paragraphs.any { it.isNotBlank() } }
    val chapterSourceId = meta.sourceId ?: book.sourceId
    val sourceName = remember(book.sourceId, meta.sourceId, book.sourceLabel, book.archiveKey, file.sources) {
        val source = file.sources.find { it.url == chapterSourceId }
        when {
            book.archiveKey != null && book.archiveKey != "local" && book.sourceLabel.isNotBlank() -> book.sourceLabel
            !book.remote -> "本地书籍"
            source != null -> source.name
            book.sourceLabel.isNotBlank() -> book.sourceLabel
            else -> "未选择书源"
        }
    }
    val chapterTitle = remember(meta.title, file.textRules, book.id, settings.cleanText) {
        TextRules.apply(meta.title, file.textRules, book, title = true, clean = settings.cleanText)
    }

    // --- text measurement -------------------------------------------------
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val typeface by key(settings.serif) {
        produceState<Typeface?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching { ReaderFonts.load(context, settings.serif) }
                    .getOrDefault(if (settings.serif) Typeface.SERIF else Typeface.SANS_SERIF)
            }
        }
    }
    val fontPx = with(density) { settings.fontSize.sp.toPx() }
    val linePx = fontPx * settings.lineHeight
    val gapPx = with(density) { settings.paragraphSpacing.dp.roundToPx() }
    val typesetter = remember(typeface, fontPx, linePx, viewport.width, settings.boldText) {
        typeface?.takeIf { viewport.width > 0 }?.let { ReaderTypesetter(it, fontPx, linePx, viewport.width, settings.boldText) }
    }
    val paged = settings.flow != "scrolling"
    val pagination = typesetter?.takeIf { paged && viewport.height > 0 }?.let { ReaderPagination(it, viewport.height, gapPx) }
    val landingLayout by rememberUpdatedState(LandingLayout(display, pagination, if (paged) pagination != null else typesetter != null))
    // 只有分页参数相等才复用：字型、字重、字号、行距或宽高改变都会改变 ReaderPagination；主题只换配色，不参与分页。
    val pageCache = remember(book.id) { mutableMapOf<String, PreparedLayout>() }
    fun cachePrepared(id: String, prepared: PreparedLayout) {
        pageCache.remove(id)
        pageCache[id] = prepared
        while (pageCache.size > PAGE_CACHE_LIMIT) pageCache.remove(pageCache.keys.first())
    }
    // A new chapter comes with measured pages; ordinary layout changes still reflow from the current anchor.
    val layoutState = remember(paragraphs, pagination, meta.volume) {
        mutableStateOf(prepared?.takeIf { it.layout.pagination == pagination }?.landing?.pages.orEmpty())
    }
    val pages by layoutState
    LaunchedEffect(layoutState) {
        if (pagination == null || meta.volume || !hasText || pages.isNotEmpty()) return@LaunchedEffect
        layoutState.value = withContext(Dispatchers.Default) { pagination.measure(paragraphs) { ensureActive() } }
    }
    val markColors = remember(file.marks, book.id, book.sourceId, meta, body, paragraphs) {
        markHighlights(file.marks, book, meta, body.orEmpty(), paragraphs)
    }
    fun editMark(index: Int, quote: String? = null) {
        val raw = body?.getOrNull(index)
        val text = paragraphs.getOrNull(index)
        if (loading || refreshing || raw.isNullOrBlank() || text.isNullOrBlank() || meta.volume) {
            model.message = "当前没有可标注的原文。"
            return
        }
        if (quote != null && (!ReaderMark.validSelection(quote) || !ReaderMark.hasUniqueOccurrence(raw, quote) ||
                (text != raw && text != raw.trim()) || !text.contains(quote))) {
            model.message = "请选择同一段内唯一的原文，最多 240 个字符。"
            return
        }
        val existing = file.marks.firstOrNull {
            it.matches(book, meta) && it.paragraphIndex == index && it.selectedText == quote && it.offset(raw, text) != null
        }
        markTarget = MarkTarget(book, chapter, index, raw, quote, existing)
        selection = null
        sheet = ReaderSheet.Mark
    }

    // The directory can shrink under the reader (a restored backup, a new source).
    LaunchedEffect(book.id, book.chapters.size) {
        if (chapter > book.chapters.lastIndex) chapter = book.chapters.lastIndex
    }

    // --- chapter loading --------------------------------------------------
    val loadVersion = reloadToken
    val loadAttempt = remember(request, target, targetMeta.id, targetMeta.url, targetMeta.sourceOf(book), book.url, loadVersion) { Any() }
    val activeAttempt by rememberUpdatedState(loadAttempt)
    LaunchedEffect(loadAttempt) {
        if (request == null && body != null) return@LaunchedEffect
        val jump = request ?: ChapterJump(target, anchor)
        fun stillRequested() = pending === request && reloadToken == loadVersion && activeAttempt === loadAttempt
        loadError = null
        selection = null
        try {
            val text = model.ensureChapter(book.id, target)
            ensureActive()
            if (!stillRequested()) return@LaunchedEffect
            if (text.none { it.isNotBlank() }) error("这一章还没有正文。")
            while (true) {
                val layout = snapshotFlow { landingLayout }.first { it.ready || targetMeta.volume }
                val cached = pageCache[targetMeta.id]?.takeIf {
                    it.layout.display === layout.display && it.layout.pagination == layout.pagination
                }
                val landing = cached?.landing ?: withContext(Dispatchers.Default) {
                    jump.prepareLanding(text, display = { ensureActive(); layout.display(it) }) { paragraphs ->
                        if (targetMeta.volume) emptyList() else layout.pagination?.measure(paragraphs) { ensureActive() }.orEmpty()
                    }
                }
                ensureActive()
                if (!stillRequested()) return@LaunchedEffect
                if (layout != landingLayout) continue
                // Publish the new body, anchor and measured pages together. A reflow never re-fetches the chapter.
                val prepared = PreparedLayout(layout, landing)
                loaded = LoadedChapter(targetMeta.id, text, prepared)
                cachePrepared(targetMeta.id, prepared)
                chapter = target
                anchor = if (cached == null) landing.anchor else jump.resolve(landing.paragraphs)
                pending = null
                jumpToken++
                model.record(book, target, if (target == book.chapterIndex) "open" else "switch")
                break
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            ensureActive()
            if (!stillRequested()) return@LaunchedEffect
            val reason = error.message ?: "这一章暂时还不能阅读。"
            autoSeconds = 0
            if (body != null) {
                pending = null
                failed = FailedChapter(jump, reason)
                sheet = ReaderSheet.LoadError
            } else {
                loadError = reason
            }
        }
    }

    // --- refresh ----------------------------------------------------------
    LaunchedEffect(refreshToken, chapter, meta.id, request, reloadToken) {
        if (loading || refreshToken == handledRefresh) {
            refreshing = false
            return@LaunchedEffect
        }
        handledRefresh = refreshToken
        refreshing = true
        refreshError = null
        try {
            val reloaded = model.refreshChapter(book.id, chapter)
            ensureActive()
            if (pending != null || loaded?.id != meta.id) return@LaunchedEffect
            if (reloaded.none { it.isNotBlank() }) error("这一章还没有正文。")
            anchor = ChapterJump(chapter, anchor).resolve(reloaded, display)
            loaded = LoadedChapter(meta.id, reloaded)
            pageCache.remove(meta.id)
            selection = null
            jumpToken++
            model.message = "已重新载入本章"
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            ensureActive()
            if (pending != null || loaded?.id != meta.id) return@LaunchedEffect
            refreshError = error.message ?: "这次没有完成重新载入，请重试。"
            sheet = ReaderSheet.RefreshError
        } finally {
            refreshing = false
        }
    }

    // --- position ---------------------------------------------------------
    fun savePosition() {
        val displayed = loaded ?: return
        val current = model.library.value.file.books.find { it.id == book.id } ?: return
        if (current.chapters.getOrNull(chapter)?.id != displayed.id) return
        model.savePosition(book.id, chapter, anchor.paragraph, anchor.offset)
    }
    LaunchedEffect(chapter, anchor, body != null, sheet == ReaderSheet.Source) {
        if (body == null) return@LaunchedEffect
        if (sheet != ReaderSheet.Source) delay(400)
        savePosition()
    }
    DisposableEffect(book.id) {
        onDispose {
            savePosition()
            model.stopPrefetch(book.id)
        }
    }

    fun openChapter(index: Int, at: Anchor, toEnd: Boolean = false, query: String? = null) {
        val jump = ChapterJump(index.coerceIn(book.chapters.indices), at, toEnd, query)
        selection = null
        selectionOrigin = null
        loadError = null
        failed = null
        if (jump.chapter == chapter && body != null) {
            pending = null
            anchor = jump.resolve(paragraphs)
            jumpToken++
        } else {
            if (settings.autoHideTools) chrome = false
            pending = jump
            reloadToken++
        }
    }

    fun openBook(next: Book) {
        if (!scope.isActive || next.id == book.id || next.chapters.isEmpty()) return
        onSwitchBook(next.id)
    }

    // --- paged reader state -----------------------------------------------
    // A chapter commit starts the pager on its resolved page, never on the prior chapter's page number.
    val pager = key(chapter, meta.id, jumpToken) {
        rememberPagerState(initialPage = pageOfAnchor(pages, anchor)) { pages.size.coerceAtLeast(1) }
    }
    val autoHide by rememberUpdatedState(settings.autoHideTools)
    LaunchedEffect(pages, jumpToken, loading) {
        if (loading || pages.isEmpty()) return@LaunchedEffect
        val generation = jumpToken
        var last = pageOfAnchor(pages, anchor)
        pager.scrollToPage(last)
        // Observe only after restoration. A jump may refer to the middle of the page.
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page == last || page !in pages.indices || pending != null || generation != jumpToken) return@collect
            last = page
            anchor = anchorOfPage(pages, page)
            selection = null
            if (autoHide) chrome = false
        }
    }
    val pauseAuto = loading || refreshing || sheet != null || selection != null || pager.isScrollInProgress
    var scrolling by remember { mutableStateOf(false) }
    val contentMoving = if (paged) pager.isScrollInProgress else scrolling
    val readyToPrefetch = !loading && hasText && (!paged || meta.volume || pages.isNotEmpty())
    // 首屏就绪后才预读；翻页、弹层或退后台时暂停派发新请求。
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(book.id, chapter, loaded?.id, sheet, readyToPrefetch, refreshing, contentMoving, lifecycleState) {
        model.stopPrefetch(book.id)
        if (sheet != null || !readyToPrefetch || refreshing || contentMoving || lifecycleState != Lifecycle.State.RESUMED) {
            return@LaunchedEffect
        }
        delay(120)
        model.prefetch(book.id, chapter)
    }
    // 相邻章已缓存时，提前在后台把分页结果算好；切章直接命中页缓存，不再整章重排。
    LaunchedEffect(book.id, loaded?.id, pagination, display, loading, book.chapters) {
        val measure = pagination ?: return@LaunchedEffect
        if (loading || loaded?.id != meta.id || pages.isEmpty()) return@LaunchedEffect
        for (index in intArrayOf(chapter - 1, chapter + 1)) {
            val near = book.chapters.getOrNull(index) ?: continue
            if (index == chapter || !near.cached || near.volume) continue
            if (pageCache[near.id]?.layout?.let { it.display === display && it.pagination == measure } == true) continue
            val text = model.paragraphs(book.id, near.id)
            if (text.isEmpty()) continue
            val landing = withContext(Dispatchers.Default) {
                ChapterJump(index, Anchor()).prepareLanding(
                    text,
                    display = { ensureActive(); display(it) },
                ) { paragraphs -> measure.measure(paragraphs) { ensureActive() } }
            }
            cachePrepared(near.id, PreparedLayout(LandingLayout(display, measure, true), landing))
        }
    }
    LaunchedEffect(autoSeconds, pager.settledPage, pages, chapter, pauseAuto, jumpToken) {
        if (autoSeconds <= 0 || pauseAuto || pages.isEmpty()) return@LaunchedEffect
        delay(autoSeconds * 1000L)
        when {
            pager.currentPage < pages.lastIndex -> scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            else -> when (val target = chapterTurnTarget(chapter, book.chapters.lastIndex, 1, allowFinish = false)) {
                is ChapterTurnTarget.Open -> openChapter(target.chapter, Anchor())
                else -> autoSeconds = 0
            }
        }
    }

    fun finish() {
        autoSeconds = 0
        model.setFinished(book.id, true)
        sheet = ReaderSheet.Finish
    }

    /** 手动点按、键盘和底栏共用同一个章节决策；自动翻页不允许在末章静默完结。 */
    fun moveChapter(delta: Int, allowFinish: Boolean): Boolean {
        if (loading || pending != null) return false
        return when (val target = chapterTurnTarget(chapter, book.chapters.lastIndex, delta, allowFinish)) {
            is ChapterTurnTarget.Open -> {
                openChapter(target.chapter, Anchor(0, 0), toEnd = target.toEnd)
                true
            }
            ChapterTurnTarget.Finish -> {
                finish()
                true
            }
            ChapterTurnTarget.First -> {
                model.message = "已经是第一章"
                true
            }
            ChapterTurnTarget.None -> false
        }
    }

    fun turn(delta: Int) {
        if (loading || pending != null) return
        selection = null
        if (paged && !meta.volume) {
            if (pages.isEmpty()) return
            val current = pager.currentPage
            if (delta > 0 && current < pages.lastIndex) {
                scope.launch { pager.animateScrollToPage(current + 1) }
                return
            }
            if (delta < 0 && current > 0) {
                scope.launch { pager.animateScrollToPage(current - 1) }
                return
            }
        }
        moveChapter(delta, allowFinish = true)
    }

    val canEdgeTurn by rememberUpdatedState(
        boundaryTurnAllowed(
            chrome = chrome,
            sheetOpen = sheet != null,
            selecting = selection != null,
            loading = loading,
            pending = pending != null,
        )
    )
    val edgeTurnAction by rememberUpdatedState<(Int) -> Unit> { delta -> moveChapter(delta, allowFinish = true) }
    // 同章查找和目录跳转也会重建 pager，页数未变不代表仍停在原来的边缘。
    val edgeTurn = remember(pager, pages.size, density) {
        EdgeTurnConnection(
            threshold = with(density) { 64.dp.toPx() },
            canTurn = { canEdgeTurn },
            atStart = { pager.currentPage == 0 },
            atEnd = { pager.currentPage == pages.lastIndex },
            onEdge = { delta -> edgeTurnAction(delta) },
        )
    }

    val chapterCount = maxOf(book.tocCount, book.chapters.size)
    val currentPage = pager.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val pageSlices = pages.getOrNull(currentPage).orEmpty()
    val displayAnchor = if (paged && pageSlices.isNotEmpty()) anchorOfPage(pages, currentPage) else anchor
    // 保存位置会生成新的 Book；只在完读状态、目录完整性或章长变化时重建索引。
    val progressIndex = remember(book.finished, book.remote, book.chapters.size, book.tocCount, book.localChapterLengths) {
        LocalProgressIndex.from(book)
    }
    val weighted = progressIndex?.progress(chapter, offsets.localFraction(displayAnchor))
    val percent = weighted?.let { (it * 100 + .5f).toInt().coerceIn(0, 99) }
        ?: offsets.percent(chapter, chapterCount, displayAnchor, book.finished)
    var showChapterWait by remember(loadAttempt) { mutableStateOf(false) }
    LaunchedEffect(loadAttempt, body != null) {
        // Cached jumps usually finish before the hint is needed. Do not delay the chapter itself.
        if (request != null && body != null) {
            delay(250)
            showChapterWait = true
        }
    }
    val headerLabel = when {
        loadError != null -> "加载失败"
        body == null -> "加载中"
        showChapterWait -> "正在切章…"
        !paged -> "滚动阅读"
        pages.isEmpty() -> "排版中"
        else -> readerChapterProgress(chapter, chapterCount)
    }
    val footerLabel = if (paged && pages.isNotEmpty()) {
        readerPageProgress(percent, currentPage, pages.size)
    } else {
        "$percent%"
    }
    fun slicesOf(page: Int): List<PageSlice> = if (paged) {
        pages.getOrNull(page).orEmpty()
    } else {
        paragraphs.getOrNull(page)?.let { listOf(PageSlice(page, it, page != 0, 0, it.length)) }.orEmpty()
    }
    LaunchedEffect(layoutState, book.sourceId, meta.id) {
        selectionOrigin = null
        selection = null
    }
    fun startSelection(page: Int, located: Located) {
        selectionOrigin = PageSelection(page, located.slice, located.offset, located.slice, located.offset)
        selection = selectionOrigin
    }
    fun dragSelection(page: Int, located: Located) {
        selectionOrigin?.takeIf { it.page == page }?.let { selection = extend(it, located) }
    }
    fun endSelection() {
        selectionOrigin = null
        selection = selection?.let { it.withDefaultRange(slicesOf(it.page)) }?.takeUnless { it.empty }
    }
    fun cancelSelection() {
        selectionOrigin = null
        selection = null
    }
    val selectedQuote = selection?.takeIf { selectionOrigin == null && !it.empty }?.let { it.quote(slicesOf(it.page)) }.orEmpty()

    val canCancelJump = request != null && body != null
    BackHandler(enabled = sheet != null || chrome || selection != null || canCancelJump) {
        when {
            sheet != null -> sheet = null
            canCancelJump -> { pending = null; autoSeconds = 0 }
            selection != null -> selection = null
            else -> chrome = false
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val pageTop = statusTop + (if (shortScreen) 42.dp else 48.dp)
    val pageBottom = navBottom + (if (shortScreen) 41.dp else 48.dp)
    val pageContentModifier = Modifier
        .fillMaxSize()
        .padding(horizontal = margin)
        .padding(top = pageTop, bottom = pageBottom)

    Box(
        Modifier
            .fillMaxSize()
            .background(tones.background)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || sheet != null || loading) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionRight, Key.PageDown, Key.Spacebar -> if (chrome) false else { turn(1); true }
                    Key.DirectionLeft, Key.PageUp -> if (chrome) false else { turn(-1); true }
                    Key.Escape, Key.Enter -> { chrome = !chrome; true }
                    else -> false
                }
            }
            .drawWithContent {
                drawContent()
                val dim = 1f - settings.brightness / 100f
                if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    viewport = IntSize(
                        (size.width - with(density) { (margin * 2).roundToPx() }).coerceAtLeast(0),
                        (size.height - with(density) { (pageTop + pageBottom).roundToPx() }).coerceAtLeast(0),
                    )
                },
        ) {
            when {
                loadError != null -> Box(pageContentModifier) {
                    ReaderStateBlock(
                        tones = tones,
                        title = "这一章暂时还不能阅读",
                        text = loadError.orEmpty(),
                        note = if (book.metadataOnly && !meta.cached) "这本书只保存了书目与目录，没有可读正文。" else "可以重试、换源，或回到目录选择已有章节。",
                        primary = "重试" to { reloadToken++; failed = null },
                        secondary = listOf(
                            "换源" to { sheet = ReaderSheet.Source },
                            "目录" to { sheet = ReaderSheet.Toc },
                            "返回" to onBack,
                        ),
                    )
                }
                // Waiting for a chapter jump must not replace an already visible page.
                body == null -> Box(pageContentModifier) {
                    ReaderStateBlock(
                        tones = tones,
                        title = if (targetMeta.volume) "卷" else "正在载入这一章",
                        text = targetMeta.title,
                        note = "当前阅读位置会为你保留。",
                        busy = true,
                    )
                }
                meta.volume -> Box(pageContentModifier) {
                    Text(
                        chapterTitle,
                        color = tones.ink,
                        fontSize = settings.fontSize.sp,
                        modifier = Modifier.align(Alignment.Center).clickable(enabled = !loading) { chrome = !chrome }.padding(32.dp),
                    )
                }
                !hasText -> Box(pageContentModifier) {
                    ReaderStateBlock(
                        tones = tones,
                        title = "这一章还没有正文",
                        text = chapterTitle,
                        note = "目录里其他已保存的章节仍然可以阅读。",
                        primary = "目录" to { sheet = ReaderSheet.Toc },
                        secondary = listOf("换源" to { sheet = ReaderSheet.Source }, "返回" to onBack),
                    )
                }
                !paged -> Box(pageContentModifier) {
                    key(chapter, meta.id, jumpToken) {
                        ScrollReader(
                            paragraphs = paragraphs,
                            typesetter = typesetter,
                            tones = tones,
                            gapPx = gapPx,
                            markColors = markColors,
                            selection = selection,
                            anchor = anchor,
                            interactive = !loading,
                            onAnchor = { next -> if (pending == null) anchor = next },
                            onMoving = { scrolling = it },
                            onTap = { chrome = !chrome },
                            onLongPress = ::startSelection,
                            onDrag = ::dragSelection,
                            onLongPressEnd = ::endSelection,
                            onLongPressCancel = ::cancelSelection,
                            description = chapterTitle,
                            onContinue = if (chapter < book.chapters.lastIndex) {
                                { moveChapter(1, allowFinish = true) }
                            } else null,
                        )
                    }
                }
                pages.isEmpty() -> Box(pageContentModifier) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = tones.muted, strokeWidth = 1.7.dp)
                }
                else -> HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize().nestedScroll(edgeTurn),
                    userScrollEnabled = !loading,
                ) { page ->
                    val setter = typesetter
                    if (setter == null) return@HorizontalPager
                    Box(pageContentModifier) {
                        ReaderPageCanvas(
                            placed = rememberPlaced(setter, pages.getOrNull(page).orEmpty(), gapPx, tones.ink),
                            tones = tones,
                            marks = markColors,
                            selection = selection?.takeIf { it.page == page },
                            description = "$chapterTitle，第 ${page + 1} 页，共 ${pages.size} 页。轻点中间显示工具，轻点左右翻页。",
                            onTap = { fraction ->
                                when {
                                    chrome -> chrome = false
                                    fraction < 0.22f -> turn(-1)
                                    fraction > 0.78f -> turn(1)
                                    else -> chrome = true
                                }
                            },
                            onLongPress = { startSelection(page, it) },
                            onDrag = { dragSelection(page, it) },
                            onLongPressEnd = ::endSelection,
                            onLongPressCancel = ::cancelSelection,
                            // Canvas measures to zero without a size, so the page must fill its pager slot.
                            modifier = Modifier.fillMaxSize(),
                            interactive = !loading,
                        )
                    }
                }
            }
        }

        // Running header and footer sit outside the measured text area.
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = margin)
                .padding(top = statusTop + if (shortScreen) 7.dp else 10.dp)
                .heightIn(min = 23.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                chapterTitle,
                color = tones.muted,
                fontSize = 11.sp,
                lineHeight = 17.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(headerLabel, color = tones.muted, fontSize = 11.sp, lineHeight = 17.6.sp, maxLines = 1)
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { hintFooterHeight = it.height }
                .fillMaxWidth()
                .padding(horizontal = margin)
                .padding(bottom = navBottom + if (shortScreen) 10.dp else 14.dp)
                .heightIn(min = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "${book.title} · $sourceName",
                color = tones.muted,
                fontSize = 11.sp,
                lineHeight = 17.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(footerLabel, color = tones.muted, fontSize = 11.sp, lineHeight = 17.6.sp, maxLines = 1)
        }

        if (selectedQuote.isNotEmpty()) {
            val chosen = selection!!
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { hintSelectionBarHeight = it.height }
                    .padding(bottom = navBottom + 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tones.ink)
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                SelectionAction("复制", Icons.Outlined.ContentCopy, tones.background) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("只看书", selectedQuote))
                    model.message = "已复制选中文字"
                    selection = null
                }
                SelectionAction("标注", Icons.Outlined.BorderColor, tones.background) {
                    val slice = slicesOf(chosen.page).getOrNull(chosen.startSlice)
                    if (slice == null || chosen.startSlice != chosen.endSlice) {
                        model.message = "标注需要选择同一段内的文字。"
                    } else editMark(slice.paragraphIndex, selectedQuote)
                }
                SelectionAction("写摘记", Icons.Outlined.EditNote, tones.background) {
                    val slice = slicesOf(chosen.page).getOrNull(chosen.startSlice)
                    selection = null
                    if (slice != null) {
                        editor = NoteEditorTarget(
                            noteId = null,
                            chapter = chapter,
                            paragraph = slice.paragraphIndex,
                            offset = chosen.start,
                            quote = selectedQuote,
                        )
                        sheet = ReaderSheet.Editor
                    }
                }
            }
        }

        if (chrome) {
            Column(Modifier.fillMaxSize()) {
                ReaderTopBar(
                    tones = tones,
                    title = book.title,
                    label = sourceName,
                    refreshing = refreshing,
                    canRefresh = !meta.volume && !meta.locked && !loading,
                    onBack = onBack,
                    onRefresh = { if (!refreshing) refreshToken++ },
                    onMore = { sheet = ReaderSheet.More },
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures { chrome = false } },
                )
                ReaderBottomBar(
                    tones = tones,
                    previousLabel = "上一章",
                    nextLabel = if (chapter >= book.chapters.lastIndex) "完结" else "下一章",
                    previousEnabled = chapter > 0 && !loading && pending == null,
                    nextEnabled = !loading && pending == null,
                    location = "第 ${chapter + 1} / $chapterCount 章",
                    onPrevious = { moveChapter(-1, allowFinish = true) },
                    onNext = { moveChapter(1, allowFinish = true) },
                    onToc = { sheet = ReaderSheet.Toc },
                    onSource = { sheet = ReaderSheet.Source },
                    onNotes = { sheet = ReaderSheet.Notes },
                    onTypography = { sheet = ReaderSheet.Typography },
                    sourceEnabled = book.remote || book.archiveKey != null,
                    modifier = Modifier.onSizeChanged { hintBottomBarHeight = it.height },
                )
            }
        }

        readerHint?.let { text ->
            ReaderHintCard(
                text = text,
                tones = tones,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp)
                    .padding(
                        bottom = with(density) {
                            readerHintBottomInset(
                                chrome = chrome,
                                selecting = selectedQuote.isNotEmpty(),
                                bottomBarHeight = hintBottomBarHeight,
                                selectionBarHeight = hintSelectionBarHeight,
                                footerHeight = hintFooterHeight,
                                gap = 12.dp.roundToPx(),
                            ).toDp()
                        },
                    ),
            )
        }
    }

    ReaderSheets(
        sheet = sheet,
        onClose = { sheet = null },
        onSheet = { if (it == ReaderSheet.Mark) editMark(anchor.paragraph) else sheet = it },
        model = model,
        file = file,
        archive = archive,
        book = book,
        settings = settings,
        tones = tones,
        chapter = chapter,
        anchor = anchor,
        markTarget = markTarget,
        onMarkJump = { jump ->
            // Commit the verified local body directly. A second fetch could replace the checked text.
            if (jump.book.id == book.id && pending == null && !refreshing && sheet == ReaderSheet.Notes) {
                cancelSelection()
                pageCache.clear()
                loaded = LoadedChapter(jump.book.chapters[jump.chapter].id, jump.body)
                chapter = jump.chapter
                anchor = Anchor(jump.paragraph, jump.offset)
                loadError = null
                failed = null
                jumpToken++
                sheet = null
                chrome = false
                model.record(jump.book, jump.chapter, "switch")
            } else model.message = "阅读位置正在变化，请稍后再试。"
        },
        paragraphs = paragraphs,
        pageSlices = pageSlices,
        paged = paged,
        chapterTitle = chapterTitle,
        sourceName = sourceName,
        autoSeconds = autoSeconds,
        onAutoSeconds = { autoSeconds = it },
        refreshError = refreshError,
        failed = failed,
        editor = editor,
        onEditor = { editor = it },
        onJump = { target, at, query -> openChapter(target, at, toEnd = false, query = query); sheet = null; chrome = false },
        onRetryFailed = {
            sheet = null
            failed?.jump?.let { openChapter(it.chapter, it.anchor, it.toEnd, it.query) }
        },
        onRetryRefresh = { sheet = null; if (!refreshing) refreshToken++ },
        onRestart = { sheet = null; model.setFinished(book.id, false); openChapter(0, Anchor()) },
        onFinish = { finish() },
        onHideChrome = { chrome = false },
        onBack = onBack,
        onSwitched = switched@{ updated, mode ->
            if (!scope.isActive || updated.chapters.isEmpty()) return@switched
            if (mode == "copy") {
                if (sheet == ReaderSheet.Source) openBook(updated)
                return@switched
            }
            if (updated.id != book.id) return@switched
            sheet = null
            chrome = false
            selection = null
            chapter = updated.chapterIndex.coerceIn(updated.chapters.indices)
            anchor = Anchor(updated.paragraphIndex, updated.characterOffset)
            pageCache.clear()
            loaded = null
            pending = null
            failed = null
            loadError = null
            reloadToken++
        },
        onOpenVariant = { variant -> if (sheet == ReaderSheet.Source) openBook(variant) },
        onManageSources = onManageSources,
    )
}

private fun extend(selection: PageSelection, located: Located): PageSelection {
    val forward = located.slice > selection.startSlice ||
        (located.slice == selection.startSlice && located.offset >= selection.start)
    return if (forward) {
        selection.copy(endSlice = located.slice, end = located.offset)
    } else {
        selection.copy(startSlice = located.slice, start = located.offset, endSlice = selection.startSlice, end = selection.start)
    }
}

@Composable
private fun ScrollReader(
    paragraphs: List<String>,
    typesetter: ReaderTypesetter?,
    tones: ReaderTones,
    gapPx: Int,
    markColors: Map<Int, List<MarkHighlight>>,
    selection: PageSelection?,
    anchor: Anchor,
    interactive: Boolean,
    onAnchor: (Anchor) -> Unit,
    onMoving: (Boolean) -> Unit,
    onTap: () -> Unit,
    onLongPress: (Int, Located) -> Unit,
    onDrag: (Int, Located) -> Unit,
    onLongPressEnd: () -> Unit,
    onLongPressCancel: () -> Unit,
    description: String,
    onContinue: (() -> Unit)? = null,
) {
    val setter = typesetter ?: return
    val density = LocalDensity.current
    val slices = remember(paragraphs) { scrollSlices(paragraphs, indentOpening = true) }
    if (slices.isEmpty()) return
    val visible = remember(slices, setter) { mutableStateMapOf<Int, PlacedSlice>() }
    val initial = remember(visible, gapPx) { anchor.clamped(paragraphs) }
    val first = remember(visible, initial) { itemOfAnchor(slices.size, initial) { slices[it] } }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = first)
    val report by rememberUpdatedState(onAnchor)
    val reportMovement by rememberUpdatedState(onMoving)
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { reportMovement(it) }
    }
    fun gap(index: Int) = paragraphGap(index, slices[index].start, gapPx)

    LaunchedEffect(visible, gapPx) {
        val slice = slices[first]
        val shift = if (initial.offset <= slice.start) 0 else {
            val layout = visible[first]?.layout ?: withContext(Dispatchers.Default) {
                setter.layout(slice.text, slice.indent)
            }
            val offset = initial.offset - slice.start
            gap(first) + setter.leading / 2 + layout.getLineTop(layout.getLineForOffset(offset.coerceIn(0, layout.text.length)))
        }
        state.scrollToItem(first, shift)
        // A line may start before the exact bookmarked character, especially at the end of a chapter.
        // Keep that character until the first visible line actually changes.
        snapshotFlow {
            val index = state.firstVisibleItemIndex
            val item = visible[index] ?: return@snapshotFlow null
            val y = (state.firstVisibleItemScrollOffset - gap(index) - item.top).coerceAtLeast(0)
            val line = item.layout.getLineForVertical(y)
            Anchor(item.slice.paragraphIndex, item.paragraphOffset(item.layout.getLineStart(line)))
        }.filterNotNull().drop(1).collect { report(it) }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), userScrollEnabled = interactive) {
        itemsIndexed(slices) { index, slice ->
            val placed = rememberPlaced(setter, listOf(slice), 0, tones.ink)
            val item = placed.single()
            DisposableEffect(visible, index, item) {
                visible[index] = item
                onDispose { visible.remove(index) }
            }
            ReaderPageCanvas(
                placed = placed,
                tones = tones,
                marks = markColors,
                selection = selection?.takeIf { it.page == slice.paragraphIndex },
                description = if (index == 0) description else "",
                onTap = { onTap() },
                onLongPress = { located -> onLongPress(slice.paragraphIndex, located) },
                onDrag = { located -> onDrag(slice.paragraphIndex, located) },
                onLongPressEnd = onLongPressEnd,
                onLongPressCancel = onLongPressCancel,
                interactive = interactive,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = with(density) { gap(index).toDp() })
                    .height(with(density) { (item.layout.height + setter.leading).toDp() }),
            )
        }
        if (onContinue != null) {
            item("continue-next") {
                TextButton(
                    onClick = onContinue,
                    enabled = interactive,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                ) {
                    Text("继续阅读下一章", color = tones.muted, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ReaderTopBar(
    tones: ReaderTones,
    title: String,
    label: String,
    refreshing: Boolean,
    canRefresh: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onMore: () -> Unit,
) {
    val refreshTint = if (canRefresh || refreshing) tones.ink else tones.muted
    Row(
        Modifier
            .fillMaxWidth()
            .background(tones.panel)
            .statusBarsPadding()
            .padding(horizontal = 10.dp)
            .height(58.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "退出阅读", tint = tones.ink)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = tones.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, color = tones.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier
                .sizeIn(minWidth = 68.dp, minHeight = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = canRefresh && !refreshing, onClick = onRefresh),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.7.dp, color = refreshTint)
            } else {
                Icon(Icons.Outlined.Refresh, null, tint = refreshTint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text(if (refreshing) "载入中" else "刷新", color = refreshTint, fontSize = 12.sp)
        }
        IconButton(onClick = onMore, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.MoreVert, "阅读更多选项", tint = tones.ink)
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
}

@Composable
private fun ReaderBottomBar(
    tones: ReaderTones,
    previousLabel: String,
    nextLabel: String,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    location: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToc: () -> Unit,
    onSource: () -> Unit,
    onNotes: () -> Unit,
    onTypography: () -> Unit,
    sourceEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().background(tones.panel)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(tones.line))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(min = 45.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StepButton(previousLabel, Icons.Outlined.ChevronLeft, true, previousEnabled, tones, onPrevious)
            TextButton(onClick = onToc) { Text(location, color = tones.muted, fontSize = 12.sp, maxLines = 1) }
            StepButton(nextLabel, Icons.Outlined.ChevronRight, false, nextEnabled, tones, onNext)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(tones.line))
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton("目录", Icons.Outlined.FormatListBulleted, tones, onToc, Modifier.weight(1f))
            ToolButton("笔记", Icons.Outlined.EditNote, tones, onNotes, Modifier.weight(1f))
            ToolButton("换源", Icons.Outlined.SwapHoriz, tones, onSource, Modifier.weight(1f), enabled = sourceEnabled)
            ToolButton("排版", Icons.Outlined.TextFields, tones, onTypography, Modifier.weight(1f))
        }
        Spacer(Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(15.dp)))
    }
}

/**
 * 阅读器轻提示的底部留白（像素）：工具栏或选区操作条正在显示时整段让到它的上方，
 * 其余时候只越过页脚。三个高度均由各自布局的 onSizeChanged 实测，会随系统字号与导航栏高度变化。
 */
internal fun readerHintBottomInset(
    chrome: Boolean,
    selecting: Boolean,
    bottomBarHeight: Int,
    selectionBarHeight: Int,
    footerHeight: Int,
    gap: Int,
): Int = when {
    chrome && bottomBarHeight > 0 -> bottomBarHeight + gap
    selecting && selectionBarHeight > 0 -> selectionBarHeight + gap
    else -> footerHeight + gap
}

/** 阅读器自己的轻量提示：短胶囊浮在正文上方，用当前纸色取色，不占满整行。 */
@Composable
private fun ReaderHintCard(text: String, tones: ReaderTones, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .widthIn(max = 320.dp)
            .shadow(6.dp, shape)
            .clip(shape)
            .background(tones.panel)
            .border(1.dp, tones.line, shape)
            .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 轻提示没有单独的类型参数，“已…”是成功反馈的既有文案约定，其余按中性提示配图标。
        val confirmation = text.startsWith("已")
        Icon(
            if (confirmation) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
            null,
            tint = tones.ink,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text,
            color = tones.ink,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun StepButton(label: String, icon: ImageVector, leading: Boolean, enabled: Boolean, tones: ReaderTones, onClick: () -> Unit) {
    Row(
        Modifier
            .sizeIn(minWidth = 44.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val tint = if (enabled) tones.muted else tones.muted.copy(alpha = 0.45f)
        if (leading) Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = tint, fontSize = 12.sp, maxLines = 1)
        if (!leading) {
            Spacer(Modifier.width(4.dp))
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ToolButton(label: String, icon: ImageVector, tones: ReaderTones, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val tint = if (enabled) tones.ink else tones.muted
    Column(
        modifier
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(7.dp))
        Text(label, color = tint, fontSize = 11.sp)
    }
}

@Composable
private fun SelectionAction(label: String, icon: ImageVector, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .sizeIn(minHeight = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
        Text(label, color = tint, fontSize = 13.sp, maxLines = 1)
    }
}

/** Initial loading and recovery states for a chapter without visible text. */
@Composable
private fun ReaderStateBlock(
    tones: ReaderTones,
    title: String,
    text: String,
    note: String,
    busy: Boolean = false,
    primary: Pair<String, () -> Unit>? = null,
    secondary: List<Pair<String, () -> Unit>> = emptyList(),
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(29.dp), strokeWidth = 1.7.dp, color = tones.muted)
            Spacer(Modifier.height(18.dp))
        }
        Text(title, color = tones.ink, fontSize = 19.sp, fontWeight = FontWeight.Medium, lineHeight = 30.sp)
        Spacer(Modifier.height(9.dp))
        Text(text, color = tones.muted, fontSize = 14.sp, lineHeight = 26.sp)
        Spacer(Modifier.height(9.dp))
        Text(note, color = tones.muted, fontSize = 12.sp, lineHeight = 20.sp)
        if (primary != null || secondary.isNotEmpty()) {
            Spacer(Modifier.height(23.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                primary?.let { (label, action) ->
                    Button(
                        onClick = action,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = tones.ink, contentColor = tones.background),
                    ) { Text(label) }
                }
                secondary.forEach { (label, action) ->
                    TextButton(onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                        Text(label, color = tones.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderNotice(tones: ReaderTones, title: String, text: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(tones.background).statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = tones.ink, fontSize = 19.sp)
        Spacer(Modifier.height(9.dp))
        Text(text, color = tones.muted, fontSize = 14.sp, lineHeight = 26.sp)
        Spacer(Modifier.height(18.dp))
        TextButton(onClick = onBack) { Text("返回", color = tones.ink) }
    }
}
