package app.justread.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.data.*
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChangeSourceSettings
import app.justread.ui.BookCover
import app.justread.ui.ChangeRequest
import app.justread.ui.DesignChip
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SourceChangeSession
import app.justread.ui.TextActionButton
import app.justread.ui.rememberChapterComparison
import app.justread.ui.rememberChapterConfirmation
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.bodyGutter
import app.justread.ui.theme.designColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private val SourceBookTitleText = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
private val SourceMetaText = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
private val SourceCaptionText = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
private val SourceRowTitleText = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
private val SourceHeadingText = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
private val SourceEmptyTitleText = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)

/** 候选排序只影响当前面板的展示顺序，不改变搜索范围或持久化设置。 */
internal enum class SourceSort(val label: String) {
    Match("匹配优先"),
    Words("字数降序"),
    Name("书源名称"),
}

/**
 * 单书换源的默认范围：全部已启用且可搜索的来源；调用方已排除当前书源。
 * 不对来源数截断，查找中可随时暂停或继续。
 */
internal fun defaultChangeScope(sources: List<BookSource>): Set<String> =
    sources.mapTo(linkedSetOf()) { it.url }

/** 候选书源在 UI 侧映射后的目标章节与可读/匹配状态。 */
internal data class CandidateView(
    val row: Candidate,
    val chapterIndex: Int,
    val chapterTitle: String,
    val confident: Boolean,
    val readable: Boolean,
)

/** 目录序号用于核对书源间的目标章。 */
internal fun candidateChapterLabel(view: CandidateView): String {
    val book = view.row.book
    val total = book.tocCount.takeIf { it > 0 } ?: book.chapters.size
    val progress = if (total > 0) "第 ${view.chapterIndex + 1}/$total 章" else "第 ${view.chapterIndex + 1} 章"
    val title = view.chapterTitle.trim()
    return if (title.isEmpty()) "章节：$progress" else "章节：$progress · $title"
}

private val bookWordCount = Regex("""(?:约\s*)?(?:\d+|\d{1,3}(?:[,，]\d{3})+)(?:\.\d+)?\s*[千万亿kKmMwW]?\s*(?:字|words?)?""")

internal fun candidateWordLabel(view: CandidateView): String {
    val measured = view.row.words
    if (measured > 0) return "本章字数：${formatCount(measured)}"
    val metadata = view.row.book.wordCount.trim()
    if (!bookWordCount.matches(metadata) || metadata.none { it in '1'..'9' }) return "本章字数：暂未获取"
    val formatted = metadata.toLongOrNull()?.let { String.format(Locale.ROOT, "%,d", it) } ?: metadata
    return "全书字数：$formatted"
}

internal fun candidateLatestLabel(view: CandidateView): String =
    view.row.book.latestChapter.trim().takeIf { it.isNotEmpty() }?.let { "最新：$it" } ?: "最新：暂无"

/**
 * 过滤并按当前排序返回候选。纯函数，便于验证匹配优先、筛选组合和同字数书源顺序。
 * [scopeUrls] 为 null 表示全部书源；否则只保留这些来源的候选。
 */
internal fun orderedCandidates(
    views: List<CandidateView>,
    sort: SourceSort,
    readableOnly: Boolean,
    confidentOnly: Boolean,
    scopeUrls: Set<String>?,
    needle: String,
    sourceOrder: Map<String, Int>,
    matchWordTiebreak: Boolean = true,
): List<CandidateView> {
    val query = needle.trim()
    val filtered = views.filter { view ->
        (!readableOnly || view.readable) &&
            (!confidentOnly || view.confident) &&
            (scopeUrls == null || view.row.source.url in scopeUrls) &&
            (query.isEmpty() ||
                view.row.source.name.contains(query, ignoreCase = true) ||
                view.chapterTitle.contains(query, ignoreCase = true) ||
                view.row.book.latestChapter.contains(query, ignoreCase = true))
    }
    return when (sort) {
        SourceSort.Match -> filtered.sortedWith(
            compareByDescending<CandidateView> { it.confident }
                .thenByDescending { it.readable }
                .thenByDescending { if (matchWordTiebreak) it.row.words else 0 }
                .thenBy { sourceOrder[it.row.source.url] ?: Int.MAX_VALUE },
        )
        SourceSort.Words -> filtered.sortedWith(
            compareByDescending<CandidateView> { it.row.words }
                .thenBy { sourceOrder[it.row.source.url] ?: Int.MAX_VALUE },
        )
        SourceSort.Name -> filtered.sortedWith(
            compareBy<CandidateView> { it.row.source.name.lowercase() }
                .thenBy { sourceOrder[it.row.source.url] ?: Int.MAX_VALUE },
        )
    }
}

private fun formatCount(value: Int): String = String.format(Locale.ROOT, "%,d", value)

@Composable
private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, null)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MigrationFields(settings: ChangeSourceSettings, change: (ChangeSourceSettings) -> Unit) = with(settings) {
    Toggle("只保留同一作者", checkAuthor) { change(copy(checkAuthor = it)) }
    Toggle("单本候选按本章字数排序", sortByWordCount) { change(copy(sortByWordCount = it)) }
    HorizontalDivider()
    Text("整本换源时保留", style = MaterialTheme.typography.titleMedium)
    Toggle("阅读进度", migrateReadingProgress) { change(copy(migrateReadingProgress = it)) }
    Toggle("作者", migrateAuthor) { change(copy(migrateAuthor = it)) }
    Toggle("封面", migrateCover) { change(copy(migrateCover = it)) }
    Toggle("分类", migrateCategory) { change(copy(migrateCategory = it)) }
    Toggle("简介", migrateRemark) { change(copy(migrateRemark = it)) }
    Toggle("换源成功后清除原网络书缓存", deleteCachedChapters) { change(copy(deleteCachedChapters = it)) }
}

/**
 * 展示换源选项、查找进度和候选。选定候选后由 ViewModel 校验正文并应用结果。
 * 单书按 v1.5 排布书籍、搜索筛选、进度和候选。标题随列表上滑，关闭入口和页脚固定。
 * 单书允许横滑或系统返回关闭，纵向拖动只用于滚动；应用换源结果时不能关闭。
 * 单书打开即恢复上次结果，或在没有缓存时查找全部可搜索来源；
 * 用户可在来源选择器缩小范围，缩小后在筛选面板仍可用“查找全部”恢复全量；
 * [chapterTitle] 是阅读器当前章节标题；[topContent] 显示在候选之后；
 * [onManageSources] 由宿主提供，为空时筛选区和空态退回“重新选择来源”，避免死入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeSourceSheet(
    model: LibraryViewModel, ids: List<String>, onClose: () -> Unit,
    singleMode: String? = null, onSwitched: (Book, String) -> Unit = { _, _ -> },
    chapterTitle: String? = null,
    topContent: (@Composable () -> Unit)? = null,
    onManageSources: (() -> Unit)? = null,
) {
    val single = singleMode != null
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val books = remember(ids, file.books) { file.books.filter { it.id in ids && it.inShelf } }
    val current = books.firstOrNull()
    val currentSource = remember(file.sources, current?.sourceId) {
        file.sources.firstOrNull { it.url == current?.sourceId }
    }
    val readingTitle = remember(chapterTitle, current?.id, current?.chapterIndex) {
        chapterTitle?.takeIf { it.isNotBlank() }
            ?: current?.let { it.chapters.getOrNull(it.chapterIndex)?.title }.orEmpty()
    }
    val task = model.sourceChanges
    val input = task.request?.takeIf { it.ids == ids && it.single == single }
    val blockedByBackground = task.backgroundBlocks(ids, single)
    val preview = if (input == null) null else task.preview
    val pending = task.searching && input != null
    val scope = rememberCoroutineScope()
    val confirm = rememberChapterConfirmation()
    val compare = if (single) rememberChapterComparison() else null
    var applying by remember { mutableStateOf(false) }
    var transferred by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(input?.options ?: file.changeSource) }
    var expanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val keyword = remember(input?.keyword, current?.title) {
        input?.keyword?.takeIf { it.isNotBlank() } ?: current?.title.orEmpty()
    }
    val sources = remember(file.sources, current?.sourceId, single) {
        file.sources.filter { it.enabled && it.searchUrl.isNotBlank() && (!single || it.url != current?.sourceId) }.sortedBy { it.customOrder }
    }
    val allSourceUrls = remember(sources) { sources.mapTo(hashSetOf()) { it.url } }
    val defaultScope = remember(sources) { defaultChangeScope(sources) }
    var selected by remember {
        mutableStateOf(input?.sources?.takeIf { it.isNotEmpty() } ?: if (single) defaultScope else emptySet())
    }
    var omitted by remember { mutableStateOf(emptySet<String>()) }
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ChangeSummary?>(null) }
    var mode by remember { mutableStateOf(singleMode ?: "book") }
    var scopeMode by remember { mutableStateOf("all") }
    var picking by remember { mutableStateOf(false) }
    var manualReload by remember { mutableStateOf(false) }
    var readableOnly by remember { mutableStateOf(false) }
    var confidentOnly by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(SourceSort.Match) }
    var filtersExpanded by remember { mutableStateOf(false) }
    var showMigration by remember { mutableStateOf(false) }
    val filtered = remember(sources, filter, single, picking) {
        if (single && !picking) emptyList() else filterSources(sources, emptyList(), filter, "all", "all")
    }
    val targets = remember(selected, allSourceUrls) { selected.intersect(allSourceUrls) }
    val matches = preview.orEmpty().count { it.candidates.isNotEmpty() && it.book.id !in omitted }
    val clearsNetworkCache = mode == "book" && settings.deleteCachedChapters
    val groupTags = remember(currentSource) { currentSource?.sourceTags()?.toSet().orEmpty() }
    val groupSources = remember(sources, groupTags) {
        if (groupTags.isEmpty()) emptyList() else sources.filter { it.sourceTags().any(groupTags::contains) }
    }
    val groupUrls = remember(groupSources) { groupSources.mapTo(hashSetOf()) { it.url } }
    val modeOptions = listOfNotNull("book" to "整本换源", if (current?.remote == true) "chapter" to "只换本章" else null, "copy" to "存为副本")
    // 宿主可能传入当前书不适用的模式（例如本地书带 chapter），先归一化到面板可见的选项。
    LaunchedEffect(modeOptions) {
        if (modeOptions.none { it.first == mode }) mode = modeOptions.first().first
    }
    val resetPosition = resetsReadingProgress(mode, settings)
    fun requestFor(range: Set<String>, options: ChangeSourceSettings): ChangeRequest {
        return ChangeRequest(ids, range, options, single, keyword.takeIf { single },
            resetPosition = resetsReadingProgress(mode, options),
            allSources = single && range == allSourceUrls)
    }
    // 重新打开优先接回正在运行的任务，或复用已完成候选；换章和切换应用模式不触网。
    var didOpen by remember { mutableStateOf(input != null) }
    LaunchedEffect(single, input, sources, blockedByBackground) {
        if (!single || didOpen || blockedByBackground || current == null) return@LaunchedEffect
        val range = defaultScope
        selected = range
        status = ""
        omitted = emptySet()
        manualReload = false
        val request = requestFor(range, settings)
        task.open(request, current, sources)
        didOpen = true
    }
    LaunchedEffect(groupUrls) {
        if (groupUrls.isEmpty() && scopeMode == "group") scopeMode = "all"
    }
    fun close() {
        if (applying) return
        task.close(input)
        onClose()
    }
    fun continueInBackground() {
        if (applying || !task.continueInBackground(input)) return
        transferred = true
        onClose()
    }
    val ownedRequest by rememberUpdatedState(input)
    DisposableEffect(task, ids, single) {
        onDispose {
            if (!transferred) task.close(ownedRequest)
        }
    }
    fun startSearch(range: Set<String>, manual: Boolean, options: ChangeSourceSettings) {
        val available = range.intersect(allSourceUrls)
        if (available.isEmpty() || applying || !task.start(requestFor(available, options), current)) return
        selected = available
        status = ""
        omitted = emptySet()
        manualReload = manual
        picking = false
    }
    fun showSourcePicker() {
        if (blockedByBackground) return
        val previous = input?.sources.orEmpty().intersect(allSourceUrls)
        if (input != null && task.request === input) task.clear()
        status = ""
        filter = ""
        picking = true
        scopeMode = "all"
        readableOnly = false
        confidentOnly = false
        filtersExpanded = false
        selected = previous.ifEmpty { defaultScope }
    }
    fun refresh(manual: Boolean, options: ChangeSourceSettings) {
        val range = if (input == null || input.allSources) defaultScope else input.sources.intersect(allSourceUrls)
        // 旧范围已停用时让用户重新选源，避免重试无反馈或擅自扩大范围。
        if (range.isEmpty() && allSourceUrls.isNotEmpty()) showSourcePicker()
        else startSearch(range, manual, options)
    }
    fun apply(rows: List<SourceChange>, targetMode: String) {
        if (applying || input == null) return
        val refreshCatalog = task.fromCache
        mode = targetMode
        applying = true
        status = ""
        scope.launch {
            try {
                var completed: Book? = null
                val summary = applySourceChangesReporting(rows) { item, picked ->
                    status = "正在验证《${item.book.title}》的目标正文…"
                    model.applyChange(item, picked, targetMode, settings, confirm, compare = compare, refreshCatalog = refreshCatalog)
                        ?.also { completed = it.book }
                }
                if (single && completed != null) {
                    val notes = if (summary.unmigratedNotes > 0) " · ${summary.unmigratedNotes} 条笔记未迁移" else ""
                    val marks = if (summary.unmigratedMarks > 0) " · ${summary.unmigratedMarks} 条标注未迁移" else ""
                    val done = when (targetMode) {
                        "chapter" -> "已更新本章正文"
                        "copy" -> "已另存版本"
                        else -> "已更换书源"
                    }
                    model.message = done + notes + marks
                    if (task.request === input) task.clear()
                    onSwitched(checkNotNull(completed), targetMode)
                } else if (single) status = summary.reasons.firstOrNull() ?: "已保留原版。"
                else result = summary
            } finally { applying = false }
        }
    }
    val state = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val corner = if (single) 28.dp else SheetRadius
    ModalBottomSheet(
        // 单书纵向拖动留给列表，返回手势沿用系统派发；批量面板保留默认交互。
        onDismissRequest = ::close,
        sheetState = state,
        sheetGesturesEnabled = !single,
        properties = if (single) {
            ModalBottomSheetProperties(
                shouldDismissOnBackPress = !applying,
                shouldDismissOnClickOutside = false,
            )
        } else {
            ModalBottomSheetProperties()
        },
        shape = RoundedCornerShape(topStart = corner, topEnd = corner),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        if (!single) {
            BatchSourceSheet(
                model = model,
                books = books,
                preview = preview,
                pending = pending,
                result = result,
                applying = applying,
                status = status,
                filter = filter,
                onFilter = { filter = it },
                expanded = expanded,
                onExpanded = { expanded = !expanded },
                settings = settings,
                onSettings = { settings = it },
                selected = selected,
                onSelected = { selected = it },
                filtered = filtered,
                targets = targets,
                matches = matches,
                clearsNetworkCache = clearsNetworkCache,
                omitted = omitted,
                onOmitted = { omitted = it },
                mode = mode,
                task = task,
                onClose = ::close,
                onBackground = ::continueInBackground,
                blockedByBackground = blockedByBackground,
                onApply = ::apply,
                onStart = { range ->
                    status = ""
                    omitted = emptySet()
                    task.start(ChangeRequest(ids, range, settings, false, null))
                },
            )
            return@ModalBottomSheet
        }
        val colors = MaterialTheme.colorScheme
        val activeChange = if (input == null) null else (preview ?: task.partial).firstOrNull { it.book.id == current?.id }
        val candidates = remember(activeChange, sources) { currentSourceCandidates(activeChange?.candidates.orEmpty(), sources) }
        val matchStart = remember(current, resetPosition) { current?.let { sourceChangeStart(it, mode, settings) } }
        val allViews = remember(matchStart, candidates) { candidateViews(matchStart, candidates) }
        val sourceOrder = remember(sources) { sources.withIndex().associate { it.value.url to it.index } }
        val scopeUrls = if (scopeMode == "group" && groupUrls.isNotEmpty()) groupUrls else null
        val needle = filter.trim()
        val orderedViews = remember(allViews, sortMode, readableOnly, confidentOnly, scopeUrls, needle, sourceOrder, settings.sortByWordCount) {
            orderedCandidates(allViews, sortMode, readableOnly, confidentOnly, scopeUrls, needle, sourceOrder,
                matchWordTiebreak = settings.sortByWordCount)
        }
        val filtering = needle.isNotEmpty() || readableOnly || confidentOnly || scopeUrls != null
        val activeFilterCount = (if (scopeUrls != null) 1 else 0) + (if (confidentOnly) 1 else 0)
        val stopped = input != null && task.stopped
        val fromCache = input != null && task.fromCache
        val searchError = task.searchError.takeIf { input != null }
        val failures = if (input == null) 0 else task.failedSources
        val resultState = sourceResultsState(pending, stopped, allViews.isNotEmpty(), orderedViews.isNotEmpty(), filtering, searchError != null)
        val sourceLabel = currentSource?.name ?: current?.sourceLabel.orEmpty()
        val progressLabel = when {
            applying -> status.ifBlank { "正在切换书源" }
            blockedByBackground -> "已有后台查找任务"
            pending && task.inBackground -> "后台查找中"
            pending -> if (manualReload) "正在重新查找" else "正在查找"
            stopped -> "已暂停"
            searchError != null -> "查找失败"
            fromCache -> if (allViews.isEmpty()) "上次查找完成" else "上次候选已展示"
            preview != null -> "本次查找完成"
            else -> "等待查找"
        }
        val progressFraction = when {
            applying -> null
            blockedByBackground -> null
            (pending || stopped) && task.progressTotal > 0 ->
                (task.progressDone.toFloat() / task.progressTotal).coerceIn(0f, 1f)
            pending -> null
            stopped || (preview == null && searchError == null) -> 0f
            else -> 1f
        }
        val scanCount = if ((pending || stopped) && task.progressTotal > 0) {
            "${formatCount(task.progressDone)} / ${formatCount(task.progressTotal)}"
        } else ""
        val failureText = if (failures > 0) "${formatCount(failures)} 个书源失败" else null
        val actionLabel = when {
            applying -> null
            pending -> "暂停"
            stopped -> "继续查找"
            resultState == SourceResultsState.Candidates -> "重新查找"
            else -> null
        }
        val onScanAction: () -> Unit = {
            if (!applying) {
                when {
                    pending -> task.stop()
                    stopped -> {
                        manualReload = false
                        if (!task.resume()) refresh(true, settings)
                    }
                    else -> refresh(true, settings)
                }
            }
        }
        val retry = { refresh(true, settings) }
        val warning = when {
            resultState == SourceResultsState.Failed -> null
            searchError != null -> searchError
            else -> null
        }
        key(picking) {
            SourceSheetLayout(
                onClose = ::close,
                closeEnabled = !applying,
                footer = {
                    if (picking) {
                        StickyActions(
                            "查找 · ${formatCount(targets.size)} 个源",
                            {
                                filter = ""
                                startSearch(targets, false, settings)
                            },
                            targets.isNotEmpty(),
                        )
                    } else {
                        if (!applying && status.isNotBlank()) {
                            Text(
                                status, style = SourceCaptionText, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }
                        if (pending && !task.inBackground && !applying) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.CenterEnd) {
                                TextActionButton("后台继续查找", ::continueInBackground)
                            }
                        }
                        SourceSwitchNote()
                    }
                },
            ) {
                if (current != null) item("book-context") { ChangeBookContext(current, readingTitle, sourceLabel) }
                item("source-search") {
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 7.dp)) {
                        SourceFilterField(filter, { filter = it }, if (picking) "筛选书源" else "搜索书源或章节")
                    }
                }
                if (picking) {
                    sourcePickerItems(
                        filtered, selected, targets.size, sources.size,
                        onSelectAll = { selected = allSourceUrls },
                        onClear = { selected = emptySet() },
                        onSelected = { url, checked -> selected = if (checked) selected + url else selected - url },
                    )
                } else if (blockedByBackground) {
                    item("source-background-busy") {
                        Notice("另一个换源任务正在后台运行，可回书架查看进度。", Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                } else {
                    item("source-main-filters") {
                        SourcePrimaryFilters(
                            readableOnly, { readableOnly = it }, sortMode, { sortMode = it },
                            activeFilterCount, filtersExpanded, { filtersExpanded = !filtersExpanded }, !applying,
                        )
                    }
                    if (filtersExpanded) item("source-extra-filters") {
                        SourceFilterPanel(
                            scopeMode = scopeMode,
                            groupAvailable = groupUrls.isNotEmpty(),
                            onScope = { scopeMode = it },
                            confidentOnly = confidentOnly,
                            onConfidentOnly = { confidentOnly = it },
                            modeOptions = modeOptions,
                            mode = mode,
                            onMode = { mode = it },
                            onReselect = ::showSourcePicker,
                            onOptions = { showMigration = true },
                            onManage = onManageSources,
                            enabled = !applying,
                            lookupScope = "本次查找 ${formatCount(targets.size)} / ${formatCount(allSourceUrls.size)} 个来源",
                            onFindAll = if (targets.size < allSourceUrls.size) {
                                {
                                    filtersExpanded = false
                                    startSearch(allSourceUrls, true, settings)
                                }
                            } else null,
                        )
                    }
                    item("source-progress") {
                        SourceScanProgress(
                            progressLabel, scanCount, failureText, progressFraction, actionLabel, onScanAction, !applying,
                        )
                    }
                    sourceResultItems(
                        state = resultState, current = current, sourceLabel = sourceLabel, readingTitle = readingTitle,
                        candidates = orderedViews, warning = warning, searchError = searchError,
                        onClearFilters = {
                            filter = ""
                            readableOnly = false
                            confidentOnly = false
                            scopeMode = "all"
                        },
                        onRetry = retry.takeIf { allSourceUrls.isNotEmpty() },
                        onManage = onManageSources,
                        canSwitch = { !applying && it.row.source.url in allSourceUrls },
                        onSwitch = { picked ->
                            current?.let { apply(listOf(SourceChange(it, listOf(picked))), mode) }
                        },
                    )
                    if (topContent != null) item("source-local-versions") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) { topContent() }
                    }
                }
            }
        }
    }
    if (showMigration) {
        var draft by remember { mutableStateOf(settings) }
        AlertDialog(
            onDismissRequest = { showMigration = false },
            title = { Text("搜索选项与保留项") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    MigrationFields(draft) { draft = it }
                }
            },
            confirmButton = {
                TextButton({
                    val previous = settings
                    settings = draft
                    showMigration = false
                    model.saveChangeSettings(draft)
                    if (previous.sortByWordCount != draft.sortByWordCount) {
                        sortMode = if (draft.sortByWordCount) SourceSort.Words else SourceSort.Match
                    }
                    if (!picking && previous.checkAuthor != draft.checkAuthor) {
                        refresh(true, draft)
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton({ showMigration = false }) { Text("取消") } },
        )
    }
}

/** 只复用仍启用、规则未改且不是现用来源的候选；名称和排序等展示信息取当前来源。 */
internal fun currentSourceCandidates(rows: List<Candidate>, eligible: List<BookSource>): List<Candidate> {
    val sources = eligible.associateBy { it.url }
    return rows.mapNotNull { row ->
        val source = sources[row.source.url] ?: return@mapNotNull null
        if (source.rawJson != row.source.rawJson || source.searchUrl != row.source.searchUrl) return@mapNotNull null
        row.copy(source = source)
    }
}

/** 可切换性按实际准备切换的章节判断，另有章节可读也不能代替当前目标章。 */
internal fun candidateViews(current: Book?, rows: List<Candidate>): List<CandidateView> = rows.map { row ->
    val chapters = row.book.chapters
    val choice = if (current != null && !row.book.metadataOnly && chapters.any { it.canLoadSourceChapter() }) {
        matchEdition(current, row.book)
    } else null
    val index = choice?.index ?: 0
    val chapter = chapters.getOrNull(index)
    val readable = choice != null && chapter.canLoadSourceChapter()
    CandidateView(
        // 字数是按某一目标章量的；换源目标章变了，别的章的旧字数不能继续展示。
        row = if (readable && row.wordChapterId == chapter?.id) row else row.copy(words = 0),
        chapterIndex = index,
        chapterTitle = chapter?.title.orEmpty(),
        confident = readable && choice?.confident == true,
        readable = readable,
    )
}

internal enum class SourceResultsState { Candidates, Filtered, Loading, Failed, Paused, Empty }

/** 查找暂未结束时保留已到达的候选，筛空、暂停和查找失败分别给出可执行操作。 */
internal fun sourceResultsState(
    searching: Boolean,
    stopped: Boolean,
    hasCandidates: Boolean,
    hasVisibleCandidates: Boolean,
    filtering: Boolean,
    failed: Boolean,
): SourceResultsState = when {
    hasVisibleCandidates -> SourceResultsState.Candidates
    hasCandidates -> SourceResultsState.Filtered
    searching -> SourceResultsState.Loading
    failed -> SourceResultsState.Failed
    stopped -> SourceResultsState.Paused
    filtering -> SourceResultsState.Filtered
    else -> SourceResultsState.Empty
}

/** 标题随列表滚走，关闭按钮留在独立区域，避免覆盖正在滚动的候选操作。 */
@Composable
private fun SourceSheetLayout(
    onClose: () -> Unit,
    closeEnabled: Boolean,
    footer: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val showTitle by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val dismiss by rememberUpdatedState(onClose)
    val swipe = if (closeEnabled) Modifier.dismissOnSourceSwipe { dismiss() } else Modifier
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).then(swipe)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).clipToBounds()) {
            if (showTitle) {
                Text(
                    "换源",
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp, end = 66.dp)
                        .offset { IntOffset(0, -listState.firstVisibleItemScrollOffset) },
                    style = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 18.dp)
                    .size(44.dp).clip(CircleShape).clickable(enabled = closeEnabled, role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(30.dp).background(colors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                    DesignIcon(R.drawable.ic_design_close, Modifier.size(20.dp), "关闭换源", tint = colors.onSurfaceVariant)
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(bottom = 18.dp),
            content = content,
        )
        footer()
    }
}

private fun Modifier.dismissOnSourceSwipe(onDismiss: () -> Unit): Modifier = pointerInput(Unit) {
    val dismissDistance = 72.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var displacement = Offset.Zero
        var vertical = false
        // Let nested controls handle their own drags first, and never steal a drag that started vertically.
        val start = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
            if (abs(overSlop.y) >= abs(overSlop.x)) vertical = true
            if (!vertical) {
                displacement = overSlop
                change.consume()
            }
        } ?: return@awaitEachGesture
        val completed = drag(start.id) { change ->
            displacement += change.positionChange()
            change.consume()
        }
        // Use net travel on release so a short drag or a swipe that reverses is not a dismissal.
        val horizontal = abs(displacement.x)
        if (completed && horizontal >= dismissDistance && horizontal > abs(displacement.y)) onDismiss()
    }
}

private fun LazyListScope.sourcePickerItems(
    sources: List<BookSource>,
    selected: Set<String>,
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onSelected: (String, Boolean) -> Unit,
) {
    item("source-picker-actions") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${formatCount(selectedCount)} / ${formatCount(totalCount)} 个书源已选",
                Modifier.weight(1f), style = SourceCaptionText, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextActionButton("全选", onSelectAll)
            TextActionButton("清空", onClear)
        }
    }
    if (sources.isEmpty()) item("source-picker-empty") {
        Notice("没有匹配的其他可搜索书源。", Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
    }
    items(sources, key = { it.url }) { source ->
        Box(Modifier.padding(horizontal = 20.dp)) {
            Toggle(source.name, source.url in selected) { onSelected(source.url, it) }
        }
    }
}

private fun LazyListScope.sourceResultItems(
    state: SourceResultsState,
    current: Book?,
    sourceLabel: String,
    readingTitle: String,
    candidates: List<CandidateView>,
    warning: String?,
    searchError: String?,
    onClearFilters: () -> Unit,
    onRetry: (() -> Unit)?,
    onManage: (() -> Unit)?,
    canSwitch: (CandidateView) -> Boolean,
    onSwitch: (Candidate) -> Unit,
) {
    val showCurrent = current != null && candidates.isNotEmpty()
    val count = candidates.size + if (showCurrent) 1 else 0
    item("source-result-title") {
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 7.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("候选来源", Modifier.weight(1f), style = SourceHeadingText, color = colors.onSurface)
            Text("${formatCount(count)} 个", style = SourceMetaText, color = colors.onSurfaceVariant)
        }
    }
    if (warning != null) item("source-result-warning") {
        Text(
            warning, style = SourceCaptionText, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
        )
    }
    when (state) {
        SourceResultsState.Candidates -> {
            if (showCurrent) item("source-result-current") {
                Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) {
                    SourceCurrentRow(checkNotNull(current), sourceLabel, readingTitle)
                }
            }
            items(candidates, key = { it.row.source.url }) { view ->
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)) {
                    SourceCandidateRow(view, canSwitch(view)) { onSwitch(view.row) }
                }
            }
        }
        SourceResultsState.Loading -> {
            items(2, key = { "source-skeleton-$it" }) {
                CandidateSkeleton(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp))
            }
            item("source-loading-hint") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val muted = MaterialTheme.colorScheme.onSurfaceVariant
                    Text("找到来源后，会出现在这里。", style = SourceMetaText, color = muted)
                    Text("已有正文仍可继续阅读", style = SourceCaptionText, color = muted)
                }
            }
        }
        SourceResultsState.Paused -> item("source-paused-hint") {
            Text(
                "查找已暂停。继续查找可搜索剩余来源。",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                style = SourceMetaText, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
        else -> item("source-empty-state") {
            SourceEmptyState(state, searchError, onClearFilters, onRetry, onManage)
        }
    }
}

/** 书封、阅读章节与当前来源按 v1.5 画板排布，书籍和来源文本来自当前快照。 */
@Composable
private fun ChangeBookContext(book: Book, readingTitle: String, sourceName: String) {
    val colors = MaterialTheme.colorScheme
    val chapter = readingTitle.ifBlank { book.chapters.getOrNull(book.chapterIndex)?.title.orEmpty() }
        .ifBlank { if (book.chapters.isEmpty()) "尚无章节" else "第 ${book.chapterIndex + 1} 章" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            BookCover(book, Modifier.width(48.dp), aspectRatio = 48f / 68f)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text(book.title, style = SourceBookTitleText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (book.author.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(book.author, style = SourceMetaText, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    chapter, style = SourceMetaText, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp).background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Layers, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text("当前来源", style = SourceCaptionText, color = colors.onSurfaceVariant)
            Spacer(Modifier.width(9.dp))
            Text(
                sourceName.ifBlank { "未知来源" }, Modifier.weight(1f),
                style = SourceMetaText.copy(fontWeight = FontWeight.Medium), color = colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** 面板内压扁的搜索框：v1.5 的 44dp、13dp 圆角填充底，聚焦时才显示蓝色边线。 */
@Composable
private fun SourceFilterField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(13.dp)
    // fp-debt: 与 Components.kt 的 SearchField 一样沿用 String 版 BasicTextField 重载；
    // 上限与迁移方案见该文件。这里为了 v1.5 的紧凑填充搜索框，不能直接用 SearchField。
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.take(128)) },
        modifier = Modifier.fillMaxWidth()
            .background(colors.surfaceVariant, shape)
            .border(1.dp, if (focused) colors.primary else Color.Transparent, shape),
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurface),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        decorationBox = { inner ->
            Row(
                Modifier.heightIn(min = 44.dp).padding(start = 13.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DesignIcon(R.drawable.ic_design_search, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 20.sp),
                            color = colors.onSurfaceVariant,
                        )
                    }
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(
                        Modifier.size(44.dp).clickable(role = Role.Button) { onValueChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        DesignIcon(R.drawable.ic_design_close, Modifier.size(16.dp), "清除筛选", tint = colors.onSurfaceVariant)
                    }
                }
                Box(
                    Modifier.widthIn(min = 44.dp).heightIn(min = 44.dp)
                        .clickable(role = Role.Button) { focusManager.clearFocus() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "搜索",
                        style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
                        color = colors.primary,
                    )
                }
            }
        },
    )
}

/** 主筛选栏与候选排序共享列表状态，筛选按钮显示二级条件数量。 */
@Composable
private fun SourcePrimaryFilters(
    readableOnly: Boolean,
    onReadableOnly: (Boolean) -> Unit,
    sortMode: SourceSort,
    onSortMode: (SourceSort) -> Unit,
    activeFilters: Int,
    filtersExpanded: Boolean,
    onToggleFilters: () -> Unit,
    enabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    var sortOpen by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val segmentWidth = minOf(146.dp, maxWidth * 0.44f)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SourceReadabilityChoice(readableOnly, onReadableOnly, enabled, Modifier.width(segmentWidth))
            Spacer(Modifier.width(18.dp))
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = enabled, role = Role.Button) { sortOpen = true }
                        .padding(start = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        sortMode.label, Modifier.weight(1f, fill = false),
                        style = SourceMetaText, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
                DropdownMenu(sortOpen, { sortOpen = false }) {
                    SourceSort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = { sortOpen = false; onSortMode(option) },
                            enabled = enabled,
                            trailingIcon = { if (option == sortMode) Icon(Icons.Outlined.Check, "已选中", Modifier.size(18.dp), tint = colors.primary) },
                        )
                    }
                }
            }
            Box(
                Modifier.size(44.dp).clickable(enabled = enabled, role = Role.Button, onClick = onToggleFilters),
                contentAlignment = Alignment.Center,
            ) {
                DesignIcon(
                    R.drawable.ic_design_source_filter, Modifier.size(20.dp),
                    if (activeFilters > 0) "筛选，$activeFilters 项已启用" else "筛选",
                    tint = if (activeFilters > 0 || filtersExpanded) colors.primary else colors.onSurfaceVariant,
                )
                if (activeFilters > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 4.dp).size(14.dp)
                            .background(colors.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$activeFilters", color = colors.onPrimary, fontSize = 9.sp, lineHeight = 9.sp)
                    }
                }
            }
        }
    }
}

/** 画板中的 36dp 底色置于 44dp 的原生可选区域内。 */
@Composable
private fun SourceReadabilityChoice(
    readableOnly: Boolean,
    onSelect: (Boolean) -> Unit,
    enabled: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(36.dp).background(colors.surfaceVariant, RoundedCornerShape(11.dp)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp).selectableGroup()) {
            listOf(false, true).forEach { readable ->
                val selected = readable == readableOnly
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp)
                        .selectable(selected, enabled = enabled, role = Role.Tab) { onSelect(readable) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Box(Modifier.fillMaxWidth().height(30.dp).background(colors.secondaryContainer, RoundedCornerShape(9.dp)))
                    }
                    Text(
                        if (readable) "可阅读" else "全部",
                        style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (selected) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** v1.5 的二级筛选区：范围、置信、换源方式和入口。 */
@Composable
private fun SourceFilterPanel(
    scopeMode: String,
    groupAvailable: Boolean,
    onScope: (String) -> Unit,
    confidentOnly: Boolean,
    onConfidentOnly: (Boolean) -> Unit,
    modeOptions: List<Pair<String, String>>,
    mode: String,
    onMode: (String) -> Unit,
    onReselect: () -> Unit,
    onOptions: () -> Unit,
    onManage: (() -> Unit)?,
    enabled: Boolean,
    lookupScope: String,
    onFindAll: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp)
            .background(colors.surfaceVariant, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("候选分组", style = SourceCaptionText, color = colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DesignChip("全部分组", scopeMode == "all", { if (enabled) onScope("all") })
            if (groupAvailable) DesignChip("同分组", scopeMode == "group", { if (enabled) onScope("group") })
        }
        Toggle("只看高置信匹配", confidentOnly) { if (enabled) onConfidentOnly(it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(lookupScope, Modifier.weight(1f), style = SourceCaptionText, color = colors.onSurfaceVariant)
            if (onFindAll != null) TextActionButton("查找全部", onFindAll, enabled = enabled)
        }
        Text("换源方式", style = SourceCaptionText, color = colors.onSurfaceVariant)
        val selectedMode = modeOptions.firstOrNull { it.first == mode } ?: modeOptions.first()
        ChipRow(modeOptions, selectedMode, { it.second }, { if (enabled) onMode(it.first) })
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextActionButton("重新选择来源", onReselect, enabled = enabled)
            TextActionButton("搜索选项与保留项", onOptions, enabled = enabled)
            if (onManage != null) TextActionButton("管理书源", onManage, enabled = enabled)
        }
    }
}

/** 进度条贴近状态文字，动作区保留 44dp 触控高度。 */
@Composable
private fun SourceScanProgress(
    label: String,
    countText: String,
    failureText: String?,
    fraction: Float?,
    actionLabel: String?,
    onAction: () -> Unit,
    enabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 4.dp)) {
        val bar = Modifier.align(Alignment.BottomStart).padding(bottom = 6.dp)
            .fillMaxWidth().height(3.dp).clip(RoundedCornerShape(1.5.dp))
        if (fraction == null) {
            LinearProgressIndicator(bar, color = colors.primary, trackColor = colors.surfaceVariant)
        } else {
            LinearProgressIndicator(
                progress = { fraction }, modifier = bar,
                color = colors.primary, trackColor = colors.surfaceVariant, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    label, style = SourceMetaText.copy(fontWeight = FontWeight.Medium),
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (countText.isNotEmpty()) Text(countText, style = SourceMetaText, color = colors.onSurfaceVariant, maxLines = 1)
                if (failureText != null) Text(
                    failureText, Modifier.weight(1f),
                    style = SourceCaptionText.copy(fontWeight = FontWeight.Medium),
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
            }
            if (actionLabel != null) {
                Box(
                    Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clickable(enabled = enabled, role = Role.Button, onClick = onAction)
                        .padding(start = 6.dp, bottom = 8.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(actionLabel, style = SourceMetaText.copy(fontWeight = FontWeight.Medium), color = colors.primary)
                }
            }
        }
    }
}

/** 候选列表顶部的当前来源行；不可点击，不参与候选切换。 */
@Composable
private fun SourceCurrentRow(book: Book, sourceName: String, readingTitle: String) {
    val colors = MaterialTheme.colorScheme
    val chapter = readingTitle.ifBlank { book.chapters.getOrNull(book.chapterIndex)?.title.orEmpty() }
    val currentWords = book.localChapterLengths.getOrNull(book.chapterIndex) ?: 0
    val meta = when {
        currentWords > 0 -> "${formatCount(currentWords)} 字 · 已保存正文"
        book.chapters.getOrNull(book.chapterIndex)?.cached == true -> "已保存正文 · 当前来源"
        else -> "当前来源"
    }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 88.dp).background(colors.secondaryContainer, RoundedCornerShape(15.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                sourceName.ifBlank { "未知来源" },
                Modifier.weight(1f),
                style = SourceRowTitleText,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(16.dp), tint = colors.primary)
            Spacer(Modifier.width(4.dp))
            Text("使用中", style = SourceCaptionText.copy(fontWeight = FontWeight.Medium), color = colors.primary)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            chapter.ifBlank { "第 ${book.chapterIndex + 1} 章" },
            style = SourceCaptionText,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(meta, style = SourceCaptionText, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

/** 候选能验证目标正文时整行可点击；低置信候选仍在提交前打开章节对比。 */
@Composable
private fun SourceCandidateRow(
    view: CandidateView,
    enabled: Boolean,
    onSwitch: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(15.dp)
    val rowClick = if (view.readable && enabled) {
        Modifier.clickable(
            role = Role.Button,
            onClickLabel = if (view.confident) "切换到此来源" else "对比位置",
            onClick = onSwitch,
        )
    } else Modifier
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.surface)
            .border(1.dp, colors.outlineVariant, shape).then(rowClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                view.row.source.name, Modifier.weight(1f), style = SourceRowTitleText, color = colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!view.readable) {
                Spacer(Modifier.width(8.dp))
                Text("无正文", style = SourceCaptionText.copy(fontWeight = FontWeight.Medium), color = colors.onSurfaceVariant)
            } else if (enabled) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(4.dp))
        val author = view.row.book.author.trim()
        if (author.isNotEmpty()) {
            Text(
                "作者：$author", style = SourceMetaText, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
        }
        val match = if (view.readable && !view.confident) " · 需确认位置" else ""
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (view.row.book.chapters.isNotEmpty()) {
                Text(
                    candidateChapterLabel(view) + match, style = SourceMetaText, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                candidateWordLabel(view), style = SourceMetaText.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
            )
            Text(
                candidateLatestLabel(view), style = SourceCaptionText, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!view.readable) {
                Text(
                    if (view.row.book.metadataOnly) "仅收录书目与目录，暂不可切换" else "目标章节暂无可用正文，暂不可切换",
                    style = SourceCaptionText, color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/** 扫描中的骨架卡片；静态占位，不引入额外动画。 */
@Composable
private fun CandidateSkeleton(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().height(88.dp)
            .background(colors.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(15.dp))
            .padding(start = 15.dp, end = 15.dp, top = 17.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width(129.dp).height(12.dp).background(colors.outlineVariant, RoundedCornerShape(6.dp)))
        Box(Modifier.width(242.dp).height(10.dp).background(colors.outlineVariant.copy(alpha = 0.75f), RoundedCornerShape(5.dp)))
        Box(Modifier.width(172.dp).height(10.dp).background(colors.outlineVariant.copy(alpha = 0.75f), RoundedCornerShape(5.dp)))
    }
}

/** 结果为零时，筛选与扫描结束原因决定正文和下一步操作。 */
@Composable
private fun SourceEmptyState(
    state: SourceResultsState,
    errorText: String?,
    onClearFilters: () -> Unit,
    onRetry: (() -> Unit)?,
    onManage: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val failed = state == SourceResultsState.Failed
    val filtered = state == SourceResultsState.Filtered
    val icon = when {
        filtered -> R.drawable.ic_design_search
        failed -> R.drawable.ic_design_info
        else -> R.drawable.ic_design_search_book
    }
    val title = when {
        filtered -> "没有匹配的书源或章节"
        failed -> "查找失败"
        onRetry == null -> "暂无可查找的书源"
        else -> "暂时没有其他来源"
    }
    val subtitle = when {
        filtered -> "调整关键词或清除筛选查看全部候选。"
        failed -> errorText?.take(120) ?: "网络或书源暂时不可用，已保留当前书源和阅读位置。"
        onRetry == null -> "启用可搜索的书源后再查找。"
        else -> "已保留当前书源和阅读位置\n重新查找，或检查已启用的书源。"
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(54.dp).background(if (failed) colors.errorContainer else colors.secondaryContainer, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            DesignIcon(icon, Modifier.size(32.dp), tint = if (failed) colors.error else colors.primary)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = SourceEmptyTitleText, color = colors.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, style = SourceMetaText, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, lineHeight = 23.sp)
        Spacer(Modifier.height(12.dp))
        if (filtered) {
            TextActionButton("清除筛选", onClearFilters)
        } else {
            if (onRetry != null) {
                PrimaryButton(
                    label = "重新查找", onClick = onRetry, modifier = Modifier.width(206.dp).heightIn(min = 46.dp),
                    textStyle = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 18.sp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            if (onManage != null) {
                Spacer(Modifier.height(8.dp))
                ManageSourcesButton(onManage)
            }
        }
    }
}

/** v1.5 空态的管理入口：136×44 点击区、文件夹图标和 14sp 标签。 */
@Composable
private fun ManageSourcesButton(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.width(136.dp).heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(start = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DesignIcon(R.drawable.ic_design_folder, Modifier.size(18.dp), tint = colors.primary)
        Spacer(Modifier.width(8.dp))
        Text(
            "管理书源",
            style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
            color = colors.primary,
        )
    }
}

/** v1.5 固定页脚：只保留一句阅读位置说明。 */
@Composable
private fun SourceSwitchNote() {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(horizontal = 20.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(5.dp))
            Text(
                "切换后尽量保留当前阅读位置",
                style = SourceCaptionText,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 批量换源沿用原来的底部弹层结构；单书换源使用上面的 v1.5 面板。 */
@Composable
private fun BatchSourceSheet(
    model: LibraryViewModel,
    books: List<Book>,
    preview: List<SourceChange>?,
    pending: Boolean,
    result: ChangeSummary?,
    applying: Boolean,
    status: String,
    filter: String,
    onFilter: (String) -> Unit,
    expanded: Boolean,
    onExpanded: () -> Unit,
    settings: ChangeSourceSettings,
    onSettings: (ChangeSourceSettings) -> Unit,
    selected: Set<String>,
    onSelected: (Set<String>) -> Unit,
    filtered: List<BookSource>,
    targets: Set<String>,
    matches: Int,
    clearsNetworkCache: Boolean,
    omitted: Set<String>,
    onOmitted: (Set<String>) -> Unit,
    mode: String,
    task: SourceChangeSession,
    onClose: () -> Unit,
    onBackground: () -> Unit,
    blockedByBackground: Boolean,
    onApply: (List<SourceChange>, String) -> Unit,
    onStart: (Set<String>) -> Unit,
) {
    SheetFrame("批量换源", onClose = onClose, scrollable = false, footer = {
        if (!applying && result == null && preview != null && clearsNetworkCache && matches > 0) {
            Text("成功换源的网络书将清空原缓存。", Modifier.padding(horizontal = bodyGutter, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            applying -> Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    status,
                    Modifier.padding(horizontal = bodyGutter, vertical = 14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            result != null -> StickyActions("完成", onClose)
            blockedByBackground -> StickyActions("关闭", onClose)
            pending -> StickyActions("取消查找", { task.clear() }, secondaryLabel = "后台继续", onSecondary = onBackground)
            preview == null -> StickyActions("查找 · ${targets.size} 个源", { onStart(targets) }, targets.isNotEmpty(), "取消", onClose)
            else -> StickyActions("确认换源 · $matches", {
                onApply(preview.map { if (it.book.id in omitted) it.copy(candidates = emptyList()) else it }, mode)
            }, matches > 0, "重新选择", { task.clear() })
        }
    }) {
        val outcome = result
        when {
            outcome != null -> {
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val notes = if (outcome.unmigratedNotes > 0) " · ${outcome.unmigratedNotes} 条笔记未迁移" else ""
                        val marks = if (outcome.unmigratedMarks > 0) " · ${outcome.unmigratedMarks} 条标注未迁移" else ""
                        Notice("已换源 ${outcome.changed} 本 · 失败 ${outcome.failed} 本 · 跳过 ${outcome.skipped} 本$notes$marks")
                    }
                    items(outcome.reasons) {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            pending -> {
                BusyBar(true)
                Notice(task.status)
            }
            blockedByBackground -> Notice("另一个换源任务正在后台运行，可回书架查看进度。")
            preview == null -> {
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (task.status.isNotBlank()) item { Notice(task.status) }
                    item {
                        Text("已选 ${books.size} 本。跳过本地书与当前来源，先比对目录，确认后再换源。", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onExpanded) { Text(if (expanded) "收起换源选项" else "换源选项与保留项") }
                        if (expanded) {
                            MigrationFields(settings, onSettings)
                            TextButton(onClick = { model.saveChangeSettings(settings); onExpanded() }) { Text("保存换源选项") }
                        }
                        OutlinedTextField(filter, onFilter, Modifier.fillMaxWidth(), singleLine = true, label = { Text("筛选名称、地址或分组") })
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick = { onSelected(selected + filtered.map { it.url }) }) { Text("选择筛选结果") }
                            TextButton(onClick = { onSelected(emptySet()) }) { Text("清空") }
                        }
                        if (filtered.isEmpty()) Text("没有匹配的其他可搜索书源。")
                    }
                    items(filtered, key = { it.url }) { source ->
                        Toggle(source.name, source.url in selected) {
                            onSelected(if (it) selected + source.url else selected - source.url)
                        }
                    }
                }
            }
            else -> {
                // 批量换源：摘要和候选清单共用同一个滚动容器。
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Notice("可迁移 ${preview.count { it.status == ChangeStatus.Matched }} 本 · 未找到 ${preview.count { it.status == ChangeStatus.Missing }} 本 · 跳过 ${preview.count { it.status == ChangeStatus.Skipped }} 本")
                    }
                    items(preview, key = { it.book.id }) { item ->
                        val name = item.book.title
                        val picked = item.candidates.firstOrNull()
                        if (picked != null) Toggle("$name\n${picked.source.name} · ${picked.book.chapters.size} 章", item.book.id !in omitted) {
                            onOmitted(if (it) omitted - item.book.id else omitted + item.book.id)
                        } else Text(if (item.status == ChangeStatus.Skipped) "$name · 本地书，已跳过" else "$name · 未找到同名书（${item.failures} 个源失败）", Modifier.padding(vertical = 12.dp))
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
