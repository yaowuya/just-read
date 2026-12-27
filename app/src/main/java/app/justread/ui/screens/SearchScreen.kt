package app.justread.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.source.SearchHit
import app.justread.ui.BookCover
import app.justread.ui.DesignBadge
import app.justread.ui.DesignIcon
import app.justread.ui.DesignRow
import app.justread.ui.GroupRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.SegmentedChoice
import app.justread.ui.TaskHeading
import app.justread.ui.TextActionButton
import app.justread.ui.theme.BadgeRadius
import app.justread.ui.theme.BodyTextStyle
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.SearchFieldMinHeight
import app.justread.ui.theme.SearchFieldRadius
import app.justread.ui.theme.SegmentOptionRadius
import app.justread.ui.theme.SegmentRadius
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.SheetTitleStyle
import app.justread.ui.theme.WideBreakpoint
import app.justread.ui.theme.bodyGutter
import app.justread.ui.theme.designColors
import java.io.Serializable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 远程详情的入口：主结果，加上同名书在其它书源上的搜索命中（换源候选）。 */
data class RemoteBook(val hit: SearchHit, val candidates: List<SearchHit> = emptyList())

/** 草稿可匹配在架书的书名、作者和备注。提交后才请求所选书源，结果分组和筛选仅在本地生效。 */
@Composable
fun SearchScreen(
    model: LibraryViewModel,
    onBack: () -> Unit,
    onDetails: (String) -> Unit,
    onRemote: (RemoteBook) -> Unit,
    onSources: () -> Unit,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val available = remember(file.sources) { file.sources.filter { it.enabled && it.searchUrl.isNotBlank() } }
    val groupsBySource = remember(available) { available.associate { it.url to sourceGroups(listOf(it)) } }
    var selection by rememberSaveable { mutableStateOf(SearchSelection()) }
    val targets = remember(groupsBySource, selection) { selection.targets(groupsBySource) }
    var choosingScope by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var exact by rememberSaveable { mutableStateOf(false) }
    val draft = query.trim()
    val hasRun = submitted.isNotEmpty() && submitted == draft && (targets.isEmpty() || model.activeQuery == submitted)
    val shelf = remember(file.books) { file.books.filter { it.inShelf } }
    val local = remember(shelf, draft, exact, hasRun, targets.isEmpty()) {
        if (draft.isEmpty() || (hasRun && targets.isNotEmpty())) emptyList()
        else shelf.filter { it.matchesLocalSearch(draft, exact) }
    }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty() && !choosingScope) fieldFocus.requestFocus() }
    fun hideKeyboard() {
        focus.clearFocus()
        keyboard?.hide()
    }
    fun abandon() {
        submitted = ""
        model.cancelSearch()
    }
    fun submit(value: String, urls: Set<String> = targets, append: Boolean = false) {
        val word = value.trim().take(160)
        if (word.isEmpty()) return
        hideKeyboard()
        query = word
        submitted = word
        // 空集合仍记录历史，绝不能把失效的指定范围转成代表全部书源的 null。
        model.searchSources(word, urls, append)
    }
    fun openScope() {
        hideKeyboard()
        choosingScope = true
    }
    fun manageSources() {
        choosingScope = false
        hideKeyboard()
        abandon()
        onSources()
    }
    fun back() {
        hideKeyboard()
        abandon()
        onBack()
    }
    BackHandler(onBack = ::back)
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = WideBreakpoint).fillMaxSize()) {
            SearchControls(query, fieldFocus, selection.label(file.sources), exact,
                onChange = { value ->
                    query = value.take(160)
                    if (submitted.isNotEmpty() && query.trim() != submitted) abandon()
                },
                onSubmit = { submit(query) }, onBack = ::back, onScope = ::openScope, onExact = { exact = it })
            if (hasRun) {
                key(submitted, selection) {
                    SearchResults(model, submitted, targets, exact, local, shelf,
                        onDetails = { hideKeyboard(); onDetails(it) }, onRemote = { hideKeyboard(); onRemote(it) },
                        onRetry = { submit(submitted) }, onMore = { submit(submitted, append = true) },
                        onDisableExact = { exact = false }, onScope = ::openScope, onManage = ::manageSources)
                }
            } else {
                SearchHistory(draft, file.searchHistory, local, targets.size, onDetails,
                    onSearch = { submit(it) }, onRemove = { model.removeSearchHistory(it) },
                    onClear = { model.clearSearchHistory() }, onManage = ::manageSources)
            }
        }
    }
    if (choosingScope) SearchScopeSheet(available, groupsBySource, selection,
        onClose = { choosingScope = false }, onManage = ::manageSources, onApply = { next ->
            choosingScope = false
            if (next != selection) {
                selection = next
                // 更改范围只重查已提交的关键词，不把尚在编辑的内容发给书源。
                if (hasRun) submit(submitted, next.targets(groupsBySource)) else abandon()
            }
        })
}

@Composable
private fun SearchControls(
    query: String,
    fieldFocus: FocusRequester,
    label: String,
    exact: Boolean,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onScope: () -> Unit,
    onExact: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val gutter = bodyGutter
    TaskHeading("搜书", onBack)
    // 提交按钮与输入框同排同高，页头只保留返回与标题。
    Row(
        Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchInput(
            query,
            "搜索书名、作者",
            onChange,
            Modifier.weight(1f).focusRequester(fieldFocus),
            onSubmit,
        )
        PrimaryButton("搜索", onSubmit, Modifier.heightIn(min = SearchFieldMinHeight), enabled = query.isNotBlank())
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 10.dp)
            .background(colors.surfaceVariant, RoundedCornerShape(SegmentRadius))
            .padding(horizontal = 5.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = MinTouchTarget).clip(RoundedCornerShape(SegmentOptionRadius))
                .background(colors.surface)
                .clickable(role = Role.Button, onClickLabel = "选择搜索范围", onClick = onScope)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Layers, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Text(
                label, Modifier.weight(1f, fill = false), color = colors.primary, style = CaptionStyle,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        SearchToggle("精确搜索", exact, onExact)
    }
    HorizontalDivider(color = colors.outlineVariant)
}

@Composable
private fun SearchToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = MinTouchTarget).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(label, Modifier.padding(start = 2.dp), style = CaptionStyle,
            color = if (checked) colors.primary else colors.onSurfaceVariant)
    }
}

// 只有主输入框可提交关键词。范围和结果筛选都用输入法的“完成”结束本地编辑。
@Composable
private fun SearchInput(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier, onSubmit: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(SearchFieldRadius)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value,
        onChange,
        modifier.heightIn(min = SearchFieldMinHeight).background(colors.surfaceVariant, shape)
            .border(1.dp, if (focused) colors.primary else colors.outlineVariant, shape),
        textStyle = BodyTextStyle.copy(color = colors.onSurface),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit == null) ImeAction.Done else ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = SearchFieldMinHeight).padding(start = 13.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DesignIcon(R.drawable.ic_design_search, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, style = BodyTextStyle, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (value.isNotEmpty()) {
                    val clearLabel = if (onSubmit == null) "清空筛选" else "清空搜索"
                    IconAction(R.drawable.ic_design_close, clearLabel, colors.onSurfaceVariant) { onChange("") }
                }
            }
        },
    )
}

@Composable
private fun SearchHistory(
    draft: String, history: List<String>, local: List<Book>, sourceCount: Int, onDetails: (String) -> Unit,
    onSearch: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit, onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val gutter = bodyGutter
    val previous = history.filter { it.contains(draft, ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 22.dp)) {
        if (local.isNotEmpty()) {
            item { SectionLabel("书架与本地", Modifier.padding(top = 10.dp)) }
            localSearchRows(local, onDetails)
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 15.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (history.isNotEmpty()) TextActionButton("清空", onClear)
            }
        }
        if (previous.isEmpty()) item {
            Text(if (draft.isEmpty()) "暂无搜索记录" else "没有匹配的历史记录", Modifier.padding(vertical = 15.dp),
                color = colors.onSurfaceVariant, style = CaptionStyle)
        }
        items(previous, key = { "history:$it" }) { word ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(role = Role.Button) { onSearch(word) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    DesignIcon(R.drawable.ic_design_clock, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    Text(word, color = colors.onSurface, style = BodyTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconAction(R.drawable.ic_design_close, "删除搜索记录 $word", colors.onSurfaceVariant) { onRemove(word) }
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
        item {
            val help = if (sourceCount == 0) "输入书名、作者或备注，查找在架书籍。"
            else "输入时也会匹配书架备注。\n点击搜索会将关键词发送给 $sourceCount 个书源。"
            EmptyState(R.drawable.ic_design_search, "从一本想读的书开始", help) {
                if (sourceCount == 0) SecondaryButton("管理书源", onManage)
            }
        }
    }
}

private fun LazyListScope.localSearchRows(books: List<Book>, onDetails: (String) -> Unit) {
    items(books, key = { "local:${it.id}" }) { book ->
        val colors = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().clickable { onDetails(book.id) }.padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BookCover(book, Modifier.width(30.dp), aspectRatio = 30f / 42f)
            Column(Modifier.weight(1f)) {
                Text(book.title, color = colors.onSurface, fontSize = 13.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(book.author, color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(16.dp), tint = colors.outline)
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun SearchResults(
    model: LibraryViewModel, word: String, targets: Set<String>, exact: Boolean, local: List<Book>, shelf: List<Book>,
    onDetails: (String) -> Unit, onRemote: (RemoteBook) -> Unit, onRetry: () -> Unit, onMore: () -> Unit,
    onDisableExact: () -> Unit, onScope: () -> Unit, onManage: () -> Unit,
) {
    val localOnly = targets.isEmpty()
    val hits = if (localOnly) emptyList() else model.hits
    val merged = remember(hits, word, targets) { mergeSearchHits(hits.filter { it.sourceUrl in targets }, word) }
    val results = remember(merged, exact, word) {
        if (!exact) merged else merged.filter { group -> group.any { matchesSearch(it.name, it.author, word, true) } }
    }
    val saved = remember(shelf) { shelf.filter { it.remote }.associateBy { it.sourceId to it.url } }
    var bySource by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    var hideSaved by rememberSaveable { mutableStateOf(false) }
    val groups = remember(results, bySource, filter, hideSaved, saved, exact, word) {
        searchResultGroups(results, bySource, filter, if (hideSaved) saved.keys else emptySet(), word.takeIf { exact })
    }
    val colors = MaterialTheme.colorScheme
    val pending = !localOnly && model.searchPending
    val paused = !localOnly && model.searchPaused
    val progress = if (localOnly) null else model.searchProgress
    val total = progress?.total ?: targets.size
    val failures = progress?.failures ?: 0
    val count = if (localOnly) local.size else groups.values.sumOf { it.size }
    val gutter = bodyGutter
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 22.dp)) {
        item {
            SearchProgressHeader(count, progress?.done ?: 0, total, failures, pending, paused, bySource && !localOnly,
                onStop = { model.pauseSearch() }, onContinue = { model.resumeSearch() }, onRetry = onRetry)
        }
        if (results.isNotEmpty()) item {
            SearchResultControls(bySource, filter, hideSaved,
                onGroup = { bySource = it }, onFilter = { filter = it.take(160) }, onHideSaved = { hideSaved = it })
            if (groups.isEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("没有符合筛选条件的书", Modifier.weight(1f), color = colors.onSurfaceVariant, style = CaptionStyle)
                    TextActionButton("清除筛选", { filter = ""; hideSaved = false })
                }
            }
        } else if (count == 0) item {
            SearchEmpty(pending, paused, localOnly, exact, failures > 0 && failures == total, onDisableExact, onScope, onManage)
        }
        localSearchRows(local, onDetails)
        for ((source, books) in groups) {
            if (source != null) item(key = "source:$source") {
                SearchSourceHeading(books.first().hit.sourceName.ifBlank { source }, books.size)
            }
            itemsIndexed(books, key = { _, book -> book.resultKey }) { index, book ->
                val inShelf = saved[book.hit.shelfKey]
                val sourceCount = if (source == null) book.candidates.size else 1
                SearchResultRow(book.hit, sourceCount, index, inShelf) {
                    if (inShelf != null) onDetails(inShelf.id) else onRemote(book)
                }
            }
        }
        if (local.isNotEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("当前范围没有可搜索的书源，以上为本地匹配。", style = CaptionStyle,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                TextActionButton("管理书源", onManage)
            }
        }
        if (paused && results.isNotEmpty()) item {
            Notice("搜索已停止，已找到的结果会保留。", Modifier.padding(top = 18.dp))
        }
        // 筛选清空了可见列表时，下一页仍可能有符合条件的书。
        if (results.isNotEmpty() && !pending && !paused) item {
            TextActionButton("加载更多", onMore, Modifier.fillMaxWidth(), enabled = !model.busy)
        }
    }
}

@Composable
private fun SearchResultControls(
    bySource: Boolean, filter: String, hideSaved: Boolean,
    onGroup: (Boolean) -> Unit, onFilter: (String) -> Unit, onHideSaved: (Boolean) -> Unit,
) {
    SegmentedChoice(
        options = listOf(false, true), selected = bySource,
        label = { if (it) "按书源分组" else "合并结果" }, onSelect = onGroup, modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SearchInput(filter, "筛选书名或作者", onFilter,
            Modifier.weight(1f).semantics { contentDescription = "在结果中筛选书名或作者" })
        SearchToggle("隐藏已在架", hideSaved, onHideSaved)
    }
}

@Composable
private fun SearchSourceHeading(name: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        DesignBadge("$count 本")
    }
}

@Composable
private fun SearchProgressHeader(
    count: Int, done: Int, total: Int, failures: Int, pending: Boolean, paused: Boolean, bySource: Boolean,
    onStop: () -> Unit, onContinue: () -> Unit, onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // 进度与失败数同排；长数字时允许缩小字号，但保持单行，避免把“失败”拆到下一行。
    val metaStyle = CaptionStyle.copy(fontSize = 11.sp, lineHeight = 16.sp)
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)) { append("$count") }
            append(if (bySource) " 个版本" else " 本书")
            append(if (total == 0) " · 书架与本地" else " · 已搜索 $done/$total 个源")
            // 失败数与进度同排，沿用换源进度条的说明文字颜色，不用红色单独强调。
            if (failures > 0) append(" · $failures 个源失败")
        }, Modifier.weight(1f), color = colors.onSurfaceVariant, style = metaStyle, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis)
        when {
            pending -> TextActionButton("停止", onStop)
            paused -> TextActionButton("继续", onContinue)
            failures > 0 -> TextActionButton("重新搜索", onRetry)
            else -> Text(if (total == 0) "仅搜索本地" else "搜索完成", color = colors.onSurfaceVariant, style = CaptionStyle)
        }
    }
    if (pending) LinearProgressIndicator(progress = { done.toFloat() / total.coerceAtLeast(1) },
        modifier = Modifier.fillMaxWidth().height(2.dp).clip(CircleShape),
        color = colors.primary, trackColor = colors.primaryContainer, gapSize = 0.dp, drawStopIndicator = {})
}

@Composable
private fun SearchEmpty(
    pending: Boolean, paused: Boolean, localOnly: Boolean, exact: Boolean, failed: Boolean,
    onDisableExact: () -> Unit, onScope: () -> Unit, onManage: () -> Unit,
) {
    val (title, help) = when {
        pending -> "正在查找这本书" to "已返回的结果会陆续显示在这里。"
        paused -> "搜索已停止" to "点击继续，查找剩余书源。"
        localOnly -> "当前没有可搜索的书源" to "书架与本地书籍仍然可以查找。"
        failed -> "所选书源都没有返回结果" to "请检查网络或重新搜索。"
        exact -> "没有完全匹配的书名或作者" to "试试关闭精确搜索，扩大匹配范围。"
        else -> "没有找到相关书籍" to "可以换个关键词，或调整书源范围。"
    }
    EmptyState(R.drawable.ic_design_search, title, help) {
        when {
            pending || paused || failed -> Unit
            localOnly -> SecondaryButton("管理书源", onManage)
            exact -> SecondaryButton("关闭精确搜索", onDisableExact)
            else -> SecondaryButton("调整搜索范围", onScope)
        }
    }
}

// 搜索列表用排版书封和已有缓存，滚动时无需请求第三方图片。
@Composable
private fun SearchCover(hit: SearchHit, index: Int) {
    val tones = MaterialTheme.designColors.coverTones
    val (paper, ink) = tones[index % tones.size]
    Box(Modifier.size(59.dp, 86.dp).clip(RoundedCornerShape(6.dp)).background(paper)) {
        Canvas(Modifier.fillMaxSize()) {
            val line = ink.copy(alpha = .15f)
            val stroke = Stroke(1.dp.toPx())
            val w = size.width
            val h = size.height
            if (index % 2 == 0) repeat(8) { i ->
                val oval = Size(w * .9f + (13 * i).dp.toPx(), h * .25f + (8 * i).dp.toPx())
                val center = Offset(w * .74f, h * .73f + (7 * i).dp.toPx())
                drawOval(line, center - Offset(oval.width / 2, oval.height / 2), oval, style = stroke)
            } else repeat(7) { i ->
                val curve = Path().apply {
                    moveTo(w * .22f + (8 * i).dp.toPx(), h)
                    quadraticTo(w * .3f + (14 * i).dp.toPx(), h * .6f, w * 1.15f, h * .48f + (10 * i).dp.toPx())
                }
                drawPath(curve, line, style = stroke)
            }
        }
        Column(Modifier.padding(start = 8.dp, end = 7.dp, top = 10.dp).clearAndSetSemantics {}) {
            Text(hit.name, fontSize = 11.5.sp, lineHeight = 16.7.sp, letterSpacing = 1.sp,
                color = ink, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(hit.author, Modifier.padding(top = 4.dp), fontSize = 9.sp, lineHeight = 14.sp,
                color = ink.copy(alpha = .9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchResultRow(hit: SearchHit, sourceCount: Int, index: Int, saved: Book?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            if (saved != null && saved.coverRevision != 0L) {
                BookCover(saved, Modifier.width(59.dp), aspectRatio = 59f / 86f)
            } else SearchCover(hit, index)
            if (saved != null) Icon(Icons.Default.Check, "已在书架", Modifier.align(Alignment.TopEnd).offset(4.dp, (-5).dp)
                .size(18.dp).border(2.dp, colors.background, CircleShape).background(colors.primary, CircleShape).padding(4.dp), tint = colors.onPrimary)
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hit.name, Modifier.weight(1f), color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sourceCount > 1) DesignBadge("$sourceCount 个源")
            }
            Spacer(Modifier.height(7.dp))
            if (hit.author.isNotBlank()) Text(hit.author, color = colors.onSurfaceVariant, style = CaptionStyle,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hit.latestChapter.isNotBlank()) Text("最新：${hit.latestChapter}", Modifier.padding(top = 2.dp),
                color = colors.onSurfaceVariant, style = CaptionStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hit.intro.trim().ifBlank { "暂无简介" }, Modifier.padding(top = 9.dp), color = colors.onSurfaceVariant,
                style = CaptionStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val tags = listOf(hit.category.trim().ifEmpty { "网络" }, hit.wordCount.trim(), saved?.updatedAt.orEmpty(),
                    saved?.chapters?.size?.takeIf { it > 0 }?.let { "$it 章" }.orEmpty()).filter { it.isNotEmpty() }.distinct()
                for (tag in tags) Text(tag, Modifier.border(1.dp, colors.outlineVariant, RoundedCornerShape(BadgeRadius))
                    .padding(horizontal = 6.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
            }
        }
        DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(color = colors.outlineVariant)
}

// 保存用户勾选的原始名称或地址，书源暂时不可用时仍能区分「全部」和「所选范围为空」。
private data class SearchSelection(val bySource: Boolean = false, val values: Set<String> = emptySet()) : Serializable {
    fun targets(groupsBySource: Map<String, List<String>>): Set<String> = when {
        values.isEmpty() -> groupsBySource.keys
        bySource -> values.intersect(groupsBySource.keys)
        else -> groupsBySource.filterValues { it.any(values::contains) }.keys
    }

    fun label(sources: List<BookSource>): String = when {
        values.isEmpty() -> "全部书源"
        values.size > 1 -> if (bySource) "${values.size} 个书源" else "${values.size} 个分组"
        bySource -> sources.firstOrNull { it.url in values }?.name ?: "所选书源"
        else -> values.first()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchScopeSheet(
    sources: List<BookSource>, groupsBySource: Map<String, List<String>>, current: SearchSelection,
    onClose: () -> Unit, onManage: () -> Unit, onApply: (SearchSelection) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(current) }
    var bySource by rememberSaveable { mutableStateOf(current.bySource) }
    val groupCounts = remember(groupsBySource) { groupsBySource.values.flatten().groupingBy { it }.eachCount().toSortedMap() }
    val groups = remember(groupCounts, query) { groupCounts.keys.filter { it.contains(query.trim(), ignoreCase = true) } }
    val filtered = remember(sources, query, bySource) { if (bySource) filterSources(sources, emptyList(), query, "all", "all") else emptyList() }
    val checked = if (selected.bySource == bySource) selected.values else emptySet()
    fun toggle(value: String) {
        val next = if (value in checked) checked - value else checked + value
        selected = if (next.isEmpty()) SearchSelection() else SearchSelection(bySource, next)
    }
    val colors = MaterialTheme.colorScheme
    val gutter = bodyGutter
    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        shape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius),
        scrimColor = colors.scrim,
        dragHandle = null,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).padding(horizontal = gutter)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_design_close, "取消范围选择", colors.onSurfaceVariant, onClose)
                Text("搜索范围", Modifier.weight(1f), textAlign = TextAlign.Center, style = SheetTitleStyle,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextActionButton("完成", { onApply(selected) }, Modifier.widthIn(min = MinTouchTarget))
            }
            SearchInput(query, "筛选分组或书源", { query = it.take(100) }, Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                item {
                    SearchScopeOption("全部书源", "${sources.size} 个已启用", selected.values.isEmpty()) { selected = SearchSelection() }
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.End) {
                        SegmentedChoice(
                            options = listOf(false, true),
                            selected = bySource,
                            label = { if (it) "书源" else "分组" },
                            onSelect = { bySource = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (filtered.isNotEmpty()) {
                            TextActionButton("选择筛选结果", { selected = SearchSelection(true, checked + filtered.map { it.url }) })
                        }
                    }
                }
                if (bySource) {
                    items(filtered, key = { "source:${it.url}" }) { source ->
                        SearchScopeOption(source.name, sourceGroupLabel(source), source.url in checked) { toggle(source.url) }
                    }
                } else {
                    items(groups, key = { "group:$it" }) { group ->
                        SearchScopeOption(group, "${groupCounts.getValue(group)} 个书源", group in checked) { toggle(group) }
                    }
                }
                if (if (bySource) filtered.isEmpty() else groups.isEmpty()) item {
                    Text("没有符合条件的书源或分组", Modifier.padding(vertical = 22.dp), style = CaptionStyle, color = colors.onSurfaceVariant)
                }
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("可多选分组或书源，点击完成后生效。", style = CaptionStyle,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                TextActionButton("管理书源", onManage)
            }
        }
    }
}

@Composable
private fun SearchScopeOption(title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { onToggle() }.heightIn(min = 67.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (checked) colors.primary else colors.onSurface, style = BodyTextStyle,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = colors.onSurfaceVariant, style = CaptionStyle,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(checked, null)
    }
    HorizontalDivider(color = colors.outlineVariant)
}

/** 去掉首尾空白、忽略大小写后，书名或作者任一命中即可。空关键词不匹配任何书。 */
internal fun matchesSearch(title: String, author: String, keyword: String, exact: Boolean): Boolean {
    val word = keyword.trim()
    if (word.isEmpty()) return false
    return if (exact) title.trim().equals(word, ignoreCase = true) || author.trim().equals(word, ignoreCase = true)
    else title.contains(word, ignoreCase = true) || author.contains(word, ignoreCase = true)
}

/** 合并同地址或同名同作者的结果，每个书源保留一个版本，按匹配程度及书源数排序。 */
internal fun mergeSearchHits(hits: List<SearchHit>, keyword: String): List<List<SearchHit>> {
    val groups = linkedMapOf<Pair<String, String>, MutableList<SearchHit>>()
    val owners = hashMapOf<String, Pair<String, String>>()
    for (hit in hits) {
        val key = owners.getOrPut(hit.bookUrl) { hit.name to hit.author }
        val group = groups.getOrPut(key) { mutableListOf() }
        if (group.none { it.sourceUrl == hit.sourceUrl }) group.add(hit)
    }
    return groups.values.sortedWith(compareBy<List<SearchHit>> { group ->
        val primary = group.first()
        when {
            matchesSearch(primary.name, primary.author, keyword, exact = true) -> 0
            primary.category.contains(keyword, ignoreCase = true) -> 1
            matchesSearch(primary.name, primary.author, keyword, exact = false) -> 2
            else -> 3
        }
    }.thenByDescending { it.size })
}

/**
 * 搜索与发现结果的整页详情。先用搜索结果渲染封面和简介，目录只在需要时加载；
 * 加入书架后交给 [onOpen]（章为 null 时进入书架详情，否则从该章及段落位置开始阅读）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteBookPage(
    target: RemoteBook, model: LibraryViewModel, onBack: () -> Unit,
    onOpen: (Book, Int?, Int, Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    // 换源只替换当前来源，页面身份不变；加载状态按目标重置。
    var active by remember(target) { mutableStateOf(target.hit) }
    var loaded by remember(target) { mutableStateOf<Book?>(null) }
    var busy by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf("") }
    var catalogOpen by remember(target) { mutableStateOf(false) }
    var sourcesOpen by remember(target) { mutableStateOf(false) }
    val alternatives = remember(active, target.candidates) {
        target.candidates.filter { it.sourceUrl != active.sourceUrl }.distinctBy { it.sourceUrl }
    }
    // 搜索结果的字段足够先画封面和简介；目录加载完成后再换成书源详情页返回的书目。
    val preview = remember(active) {
        Book(
            id = "search:${active.sourceUrl}:${active.bookUrl}", title = active.name, author = active.author,
            description = active.intro, category = active.category.ifBlank { "文学" }, sourceLabel = active.sourceName,
            sourceId = active.sourceUrl, url = active.bookUrl, latestChapter = active.latestChapter, wordCount = active.wordCount,
        )
    }
    val book = loaded ?: preview
    val chapterCount = loaded?.let { it.tocCount.takeIf { count -> count > 0 } ?: it.chapters.size }
    val snapshot by model.library.collectAsStateWithLifecycle()
    // 同一来源的同一本书可能已在书架，甚至只是移出书架；继续阅读要沿用它的阅读位置。
    val existing = remember(snapshot.file.books, active) {
        snapshot.file.books.firstOrNull { it.sourceId == active.sourceUrl && it.url == active.bookUrl }
    }
    val hasProgress = existing?.let {
        it.lastOpenedAt != null || it.chapterIndex > 0 || it.paragraphIndex > 0 || it.characterOffset > 0
    } == true

    fun save() {
        if (busy) return
        error = ""
        busy = true
        scope.launch {
            try {
                val detail = loaded ?: model.previewRemote(active).also { loaded = it }
                onOpen(model.addRemote(detail), null, 0, 0)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "目录暂时不可用，请重试。" }
            finally { busy = false }
        }
    }

    fun read(index: Int?, anchor: app.justread.reader.Anchor? = null) {
        if (busy) return
        error = ""
        busy = true
        scope.launch {
            try {
                val detail = loaded ?: existing ?: model.previewRemote(active).also { loaded = it }
                // 未指定章节时优先回到上次阅读位置；否则从第一个可读章节开始，跳过卷标和未购付费章。
                val prior = existing.takeIf { index == null && hasProgress }
                val picked = index
                    ?: prior?.chapterIndex?.takeIf { i ->
                        detail.chapters.getOrNull(i)?.let { !it.volume && !it.locked } == true
                    }
                    ?: detail.chapters.indexOfFirst { !it.volume && !it.locked }
                val chapter = detail.chapters.getOrNull(picked)
                if (chapter == null || chapter.volume || (chapter.locked && !chapter.cached)) {
                    error = "这本书没有可读目录。"
                    // 当前来源没有可读目录时，直接给出其它来源，省去用户再找入口。
                    if (alternatives.isNotEmpty()) sourcesOpen = true
                } else {
                    val saved = model.addRemote(detail)
                    val at = saved.chapters.indexOfFirst { it.id == chapter.id }.takeIf { it >= 0 }
                    val resume = prior?.takeIf { it.chapterIndex == picked }
                    val destination = anchor.takeIf { at != null }
                    onOpen(saved, at, destination?.paragraph ?: resume?.paragraphIndex ?: 0,
                        destination?.offset ?: resume?.characterOffset ?: 0)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                error = failure.message ?: "目录暂时不可用，请重试。"
                if (alternatives.isNotEmpty()) sourcesOpen = true
            } finally { busy = false }
        }
    }

    fun openCatalog() {
        if (loaded != null) {
            catalogOpen = true
            return
        }
        if (busy) return
        error = ""
        busy = true
        scope.launch {
            try {
                loaded = model.previewRemote(active)
                catalogOpen = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "目录暂时不可用，请重试。" }
            finally { busy = false }
        }
    }

    /** 切换到另一个来源并立即试读目录，让用户看到这个来源是否可用。 */
    fun switchTo(candidate: SearchHit) {
        if (busy) return
        sourcesOpen = false
        active = candidate
        loaded = null
        error = ""
        busy = true
        scope.launch {
            try {
                loaded = model.previewRemote(candidate)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "这个来源暂时不可用。" }
            finally { busy = false }
        }
    }

    BackHandler(onBack = onBack)
    TaskPage(
        title = "书籍详情",
        onBack = onBack,
        bottomBar = {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = colors.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().background(colors.surface)
                        .padding(start = bodyGutter, end = bodyGutter, top = 14.dp, bottom = 25.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryButton(
                        if (existing?.inShelf == true) "已在书架" else "加入书架",
                        { save() }, Modifier.weight(1f),
                        enabled = !busy && existing?.inShelf != true,
                    )
                    PrimaryButton(
                        if (busy) "正在加载…" else if (hasProgress) "继续阅读" else "开始阅读",
                        { read(null) }, Modifier.weight(1.1f), enabled = !busy,
                    )
                    SecondaryButton("换源", { sourcesOpen = true }, Modifier.weight(0.8f), enabled = !busy)
                }
            }
        },
    ) {
        PageColumn {
            BusyBar(busy)
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCover(book, Modifier.width(112.dp), aspectRatio = 112f / 164f)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(book.title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (book.author.isNotBlank()) Text(book.author, color = colors.onSurfaceVariant)
                    Text(
                        listOf(active.sourceName, active.category, active.wordCount).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (active.latestChapter.isNotBlank()) {
                        Text("最新：${active.latestChapter}", style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailMetric(chapterCount?.toString() ?: "待加载", "在线目录", Modifier.weight(1f))
                DetailMetric(
                    when {
                        existing == null -> "0%"
                        existing.finished -> "已读完"
                        hasProgress -> "第 ${existing.chapterIndex + 1} 章"
                        else -> "0%"
                    },
                    "阅读进度", Modifier.weight(1f),
                )
                DetailMetric(if (loaded == null) "待加载" else "未缓存", "正文状态", Modifier.weight(1f))
            }
            HorizontalDivider(color = colors.outlineVariant)
            if (error.isNotBlank()) Notice(error, tone = StatusTone.Bad, icon = Icons.Outlined.ErrorOutline)
            SectionLabel("关于这本书")
            Text(
                active.intro.ifBlank { loaded?.description.orEmpty() }.ifBlank { "暂无简介。" },
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
            GroupCard {
                GroupRow(
                    R.drawable.ic_design_list, "目录",
                    if (loaded == null) "加载在线目录" else "${chapterCount ?: 0} 章 · 选章后加入书架并阅读",
                    showDivider = true, onClick = ::openCatalog,
                )
                GroupRow(R.drawable.ic_design_source, "当前书源", active.sourceName)
            }
            Notice(
                when {
                    existing?.inShelf == true && hasProgress -> "已在书架，继续阅读会从上次的位置开始。"
                    existing?.inShelf == true -> "这本书已在书架，可以随时继续阅读。"
                    hasProgress -> "这本书的阅读记录还在，加入书架后会保留；继续阅读从上次的位置开始。"
                    else -> "这本书还没有加入书架。加入后会出现在书架里，阅读位置和笔记随时可以找回。"
                }
            )
        }
    }
    val detail = loaded
    if (catalogOpen && detail != null) {
        app.justread.ui.reader.BookDirectory(
            model = model, file = snapshot.file, book = detail,
            currentChapter = existing?.chapterIndex?.takeIf { hasProgress },
            onClose = { catalogOpen = false }, allowVolumes = false,
            onSelect = { index, anchor ->
                catalogOpen = false
                read(index, anchor)
            },
        )
    }
    if (sourcesOpen) {
        ModalBottomSheet(
            onDismissRequest = { sourcesOpen = false },
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
            shape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius),
            containerColor = colors.surface,
            scrimColor = MaterialTheme.designColors.scrim,
            dragHandle = null,
        ) {
            SheetFrame("换源", onClose = { sourcesOpen = false }) {
                Text("当前书源：${active.sourceName}", style = CaptionStyle, color = colors.onSurfaceVariant)
                if (alternatives.isEmpty()) {
                    Notice("这次搜索没有其它书源。可以在书源管理里添加或启用更多来源后再试。")
                } else {
                    alternatives.forEach { candidate ->
                        DesignRow(
                            R.drawable.ic_design_source, candidate.sourceName,
                            candidate.latestChapter.ifBlank { "同名书 · 切换后立即试读目录" },
                        ) { switchTo(candidate) }
                    }
                }
            }
        }
    }
}
