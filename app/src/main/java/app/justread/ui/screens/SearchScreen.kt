package app.justread.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import app.justread.ui.DesignIcon
import app.justread.ui.DesignRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.isNight
import app.justread.ui.theme.WideBreakpoint
import java.io.Serializable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val SearchGutter = 25.dp

/** 书架和发现共用搜索页。编辑时仅筛选本地数据，提交后才按选定范围请求书源。 */
@Composable
fun SearchScreen(
    model: LibraryViewModel,
    onBack: () -> Unit,
    onDetails: (String) -> Unit,
    onRemote: (SearchHit) -> Unit,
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
        else shelf.filter { matchesSearch(it.title, it.author, draft, exact) }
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
    MaterialTheme(colorScheme = searchColors()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = WideBreakpoint).fillMaxSize()) {
                SearchControls(query, fieldFocus, selection.label(file.sources), exact,
                    onChange = { value ->
                        query = value.take(160)
                        if (submitted.isNotEmpty() && query.trim() != submitted) abandon()
                    },
                    onSubmit = { submit(query) }, onBack = ::back, onScope = ::openScope, onExact = { exact = it })
                if (hasRun) {
                    key(submitted, selection) {
                        SearchResults(model, submitted, targets, exact, local, shelf, onDetails, onRemote,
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
}

@Composable
private fun searchColors() = with(MaterialTheme.colorScheme) {
    if (isNight()) copy(primary = Color(0xFF9BC2FA), primaryContainer = Color(0xFF293A50), onPrimaryContainer = Color(0xFFA8CAFA))
    else copy(surface = Color.White, surfaceVariant = Color(0xFFF4F5F7), onSurface = Color(0xFF30333B),
        onSurfaceVariant = Color(0xFF7F8997), primary = Color(0xFF3279DC), onPrimary = Color.White,
        primaryContainer = Color(0xFFF0F4FA), onPrimaryContainer = Color(0xFF6F8CAF),
        outline = Color(0xFF979EAA), outlineVariant = Color(0xFFEEF0F3))
}

@Composable
private fun SearchControls(
    query: String, fieldFocus: FocusRequester, label: String, exact: Boolean,
    onChange: (String) -> Unit, onSubmit: () -> Unit, onBack: () -> Unit, onScope: () -> Unit, onExact: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_design_back, "返回", onBack)
        Text("搜索", Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        IconButton(onClick = onScope) { Icon(Icons.Outlined.Tune, "选择搜索范围", tint = colors.onSurface) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = SearchGutter).padding(top = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        SearchInput(query, "搜索书名、作者", onChange, Modifier.weight(1f).focusRequester(fieldFocus), onSubmit)
        TextButton(onClick = onSubmit, enabled = query.isNotBlank(), modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
            Text("搜索", fontSize = 14.sp, color = colors.primary)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = SearchGutter).padding(top = 4.dp).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onScope).heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Layers, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Text(label, Modifier.weight(1f, fill = false), color = if (isNight()) colors.onSurfaceVariant else Color(0xFF687484),
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
        }
        Row(Modifier.toggleable(exact, role = Role.Checkbox, onValueChange = onExact).heightIn(min = 48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(exact, null, Modifier.scale(.7f), colors = CheckboxDefaults.colors(
                uncheckedColor = if (isNight()) colors.onSurfaceVariant else Color(0xFFBDC5D0)))
            Text("精确搜索", Modifier.padding(start = 2.dp), fontSize = 11.sp, color = if (exact) colors.primary else colors.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
}

@Composable
private fun SearchInput(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier, onSubmit: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface, fontSize = if (onSubmit == null) 13.sp else 14.sp)
    BasicTextField(value, onChange, modifier.height(42.dp).background(colors.surfaceVariant, RoundedCornerShape(11.dp)),
        textStyle = style, singleLine = true, cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit == null) ImeAction.Done else ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
        decorationBox = { field ->
            Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                DesignIcon(R.drawable.ic_design_search, Modifier.size(18.dp), tint = colors.outline)
                Box(Modifier.weight(1f).padding(horizontal = 9.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, style = style, color = colors.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (value.isNotEmpty()) IconButton(onClick = { onChange("") }, modifier = Modifier.size(40.dp)) {
                    DesignIcon(R.drawable.ic_design_close, Modifier.size(16.dp), "清空搜索", colors.onSurfaceVariant)
                }
            }
        })
}

@Composable
private fun SearchHistory(
    draft: String, history: List<String>, local: List<Book>, sourceCount: Int, onDetails: (String) -> Unit,
    onSearch: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit, onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val previous = history.filter { it.contains(draft, ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = SearchGutter, end = SearchGutter, bottom = 22.dp)) {
        if (local.isNotEmpty()) {
            item { Text("书架与本地", Modifier.padding(top = 18.dp), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            localSearchRows(local, onDetails)
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 15.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("搜索历史", Modifier.weight(1f), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (history.isNotEmpty()) TextButton(onClick = onClear) { Text("清空", color = colors.outline, fontSize = 11.sp) }
            }
        }
        if (previous.isEmpty()) item {
            Text(if (draft.isEmpty()) "暂无搜索记录" else "没有匹配的历史记录", Modifier.padding(vertical = 15.dp), color = colors.outline, fontSize = 12.sp)
        }
        items(previous, key = { "history:$it" }) { word ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { onSearch(word) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    DesignIcon(R.drawable.ic_design_clock, Modifier.size(16.dp), tint = colors.outline)
                    Text(word, color = colors.onSurface, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onRemove(word) }) { DesignIcon(R.drawable.ic_design_close, Modifier.size(15.dp), "删除搜索记录 $word", colors.outline) }
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(50.dp).background(colors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                    DesignIcon(R.drawable.ic_design_search, tint = colors.onPrimaryContainer)
                }
                Text("从一本想读的书开始", Modifier.padding(top = 18.dp), fontSize = 14.sp, color = colors.onSurfaceVariant)
                val help = if (sourceCount == 0) "也可以查找书架与本地书籍。" else "在 $sourceCount 个已启用书源中查找。"
                Text("输入书名或作者，点击搜索。\n$help", Modifier.padding(top = 12.dp), textAlign = TextAlign.Center,
                    fontSize = 11.sp, lineHeight = 21.sp, color = colors.outline)
                if (sourceCount == 0) TextButton(onClick = onManage) { Text("管理书源") }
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
    onDetails: (String) -> Unit, onRemote: (SearchHit) -> Unit, onRetry: () -> Unit, onMore: () -> Unit,
    onDisableExact: () -> Unit, onScope: () -> Unit, onManage: () -> Unit,
) {
    val localOnly = targets.isEmpty()
    val hits = if (localOnly) emptyList() else model.hits
    val merged = remember(hits, word, targets) { mergeSearchHits(hits.filter { it.sourceUrl in targets }, word) }
    val results = remember(merged, exact, word) {
        if (!exact) merged else merged.filter { matchesSearch(it.first().name, it.first().author, word, true) }
    }
    val saved = remember(shelf) { shelf.filter { it.remote }.associateBy { it.sourceId to it.url } }
    var versionsKey by rememberSaveable { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val pending = !localOnly && model.searchPending
    val paused = !localOnly && model.searchPaused
    val progress = if (localOnly) null else model.searchProgress
    val total = progress?.total ?: targets.size
    val failures = progress?.failures ?: 0
    val count = if (localOnly) local.size else results.size
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = SearchGutter, end = SearchGutter, bottom = 22.dp)) {
        item {
            SearchProgressHeader(count, progress?.done ?: 0, total, pending, paused,
                onStop = { model.pauseSearch() }, onContinue = { model.resumeSearch() })
        }
        if (count == 0) item {
            SearchEmpty(pending, paused, localOnly, exact, failures > 0 && failures == total, onDisableExact, onScope, onManage)
        }
        localSearchRows(local, onDetails)
        itemsIndexed(results, key = { _, group -> "live:${group.first().bookUrl}" }) { index, versions ->
            val primary = versions.first()
            SearchResultRow(primary, versions.size, index, saved[primary.sourceUrl to primary.bookUrl]) {
                if (versions.size == 1) onRemote(primary) else versionsKey = primary.bookUrl
            }
        }
        if (local.isNotEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("当前范围没有可搜索的书源，以上为本地匹配。", fontSize = 11.sp, color = colors.outline)
                TextButton(onClick = onManage) { Text("管理书源") }
            }
        }
        if (paused && count > 0) item {
            Text("搜索已停止，已找到的结果会保留。", Modifier.fillMaxWidth().padding(top = 18.dp)
                .background(colors.surfaceVariant, RoundedCornerShape(7.dp)).padding(13.dp),
                textAlign = TextAlign.Center, fontSize = 11.sp, color = colors.onSurfaceVariant)
        }
        if (failures > 0) item {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$failures 个书源搜索失败", Modifier.weight(1f), color = colors.onSurfaceVariant, fontSize = 12.sp)
                if (!pending && !paused) TextButton(onClick = onRetry) { Text("重新搜索") }
            }
        }
        if (results.isNotEmpty() && !pending && !paused) item {
            TextButton(onClick = onMore, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Text("加载更多") }
        }
    }
    val versions = results.find { it.first().bookUrl == versionsKey }
    if (!versions.isNullOrEmpty()) AlertDialog(
        onDismissRequest = { versionsKey = null },
        title = { Text(versions.first().name) },
        text = {
            LazyColumn {
                items(versions, key = { it.sourceUrl + "\n" + it.bookUrl }) { candidate ->
                    DesignRow(R.drawable.ic_design_source, candidate.sourceName, candidate.latestChapter) {
                        versionsKey = null
                        onRemote(candidate)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { versionsKey = null }) { Text("关闭") } },
    )
}

@Composable
private fun SearchProgressHeader(count: Int, done: Int, total: Int, pending: Boolean, paused: Boolean, onStop: () -> Unit, onContinue: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)) { append("$count") }
            append(" 本书")
            withStyle(SpanStyle(color = colors.outline, fontSize = 10.sp)) {
                append(if (total == 0) " · 书架与本地" else " · 已搜索 $done/$total 个源")
            }
        }, Modifier.weight(1f), color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 20.sp)
        if (pending || paused) {
            TextButton(onClick = if (pending) onStop else onContinue, modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
                Text(if (pending) "停止" else "继续", fontSize = 11.sp, color = colors.outline)
            }
        } else Text(if (total == 0) "仅搜索本地" else "搜索完成", color = colors.outline, fontSize = 10.sp)
    }
    if (pending) LinearProgressIndicator(progress = { done.toFloat() / total.coerceAtLeast(1) },
        modifier = Modifier.fillMaxWidth().height(2.dp).clip(CircleShape),
        color = if (isNight()) colors.primary else Color(0xFF7EAFEA), trackColor = colors.primaryContainer,
        gapSize = 0.dp, drawStopIndicator = {})
}

@Composable
private fun SearchEmpty(
    pending: Boolean, paused: Boolean, localOnly: Boolean, exact: Boolean, failed: Boolean,
    onDisableExact: () -> Unit, onScope: () -> Unit, onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (title, help) = when {
        pending -> "正在查找这本书" to "已返回的结果会陆续显示在这里。"
        paused -> "搜索已停止" to "点击继续，查找剩余书源。"
        localOnly -> "当前没有可搜索的书源" to "书架与本地书籍仍然可以查找。"
        failed -> "所选书源都没有返回结果" to "请检查网络或重新搜索。"
        exact -> "没有完全匹配的书名或作者" to "试试关闭精确搜索，扩大匹配范围。"
        else -> "没有找到相关书籍" to "可以换个关键词，或调整书源范围。"
    }
    Column(Modifier.fillMaxWidth().padding(top = 47.dp, bottom = 27.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        DesignIcon(if (pending) R.drawable.ic_design_search else R.drawable.ic_design_book, Modifier.size(34.dp), tint = colors.onPrimaryContainer)
        Text(title, Modifier.padding(top = 22.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, color = colors.onSurface)
        Text(help, Modifier.padding(top = 14.dp, bottom = 25.dp), fontSize = 12.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        when {
            pending || paused || failed -> Unit
            localOnly -> OutlinedButton(onClick = onManage) { Text("管理书源") }
            exact -> OutlinedButton(onClick = onDisableExact) { Text("关闭精确搜索") }
            else -> OutlinedButton(onClick = onScope) { Text("调整搜索范围") }
        }
    }
}

private val resultCovers = listOf(
    Color(0xFFD9E5E0) to Color(0xFF29483E), Color(0xFFE9DDD0) to Color(0xFF6B4537),
    Color(0xFFDDE6EF) to Color(0xFF314B65), Color(0xFFE3E6D1) to Color(0xFF49543B),
    Color(0xFF364C62) to Color(0xFFF4EFE3), Color(0xFFDDD9D2) to Color(0xFF414944),
)

// Read Pilot 的搜索缩略图与书架封面不同；滚动结果列表不额外请求第三方图片。
@Composable
private fun SearchCover(hit: SearchHit, index: Int) {
    val (paper, ink) = resultCovers[index % resultCovers.size]
    Box(Modifier.size(72.dp, 101.dp).clip(RoundedCornerShape(6.dp)).background(paper)) {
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
        Column(Modifier.padding(start = 9.dp, end = 7.dp, top = 12.dp).clearAndSetSemantics {}) {
            Text(hit.name, fontSize = 11.5.sp, lineHeight = 16.7.sp, letterSpacing = 2.sp,
                color = ink, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(hit.author, Modifier.padding(top = 4.dp), fontSize = 9.sp, lineHeight = 14.sp,
                color = ink.copy(alpha = .9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchResultRow(hit: SearchHit, sourceCount: Int, index: Int, saved: Book?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 19.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box {
            if (saved != null && saved.coverRevision != 0L) {
                BookCover(saved, Modifier.width(72.dp).clip(RoundedCornerShape(6.dp)), aspectRatio = 72f / 101f)
            } else SearchCover(hit, index)
            if (saved != null) Icon(Icons.Default.Check, "已在书架", Modifier.align(Alignment.TopEnd).offset(4.dp, (-5).dp)
                .size(18.dp).border(2.dp, colors.surface, CircleShape).background(colors.primary, CircleShape).padding(4.dp), tint = colors.onPrimary)
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hit.name, Modifier.weight(1f), color = colors.onSurface, fontSize = 15.sp, lineHeight = 23.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sourceCount > 1) Text("$sourceCount 个源", Modifier.background(colors.primaryContainer, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp), color = colors.onPrimaryContainer, fontSize = 10.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.height(7.dp))
            if (hit.author.isNotBlank()) Text(hit.author, color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 20.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hit.latestChapter.isNotBlank()) Text("最新：${hit.latestChapter}", Modifier.padding(top = 2.dp),
                color = colors.outline, fontSize = 11.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hit.intro.trim().ifBlank { "暂无简介" }, Modifier.padding(top = 9.dp), color = colors.onSurfaceVariant,
                fontSize = 12.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val tags = listOf(hit.category.trim().ifEmpty { "网络" }, hit.wordCount.trim(), saved?.updatedAt.orEmpty(),
                    saved?.chapters?.size?.takeIf { it > 0 }?.let { "$it 章" }.orEmpty()).filter { it.isNotEmpty() }.distinct()
                for (tag in tags) Text(tag, Modifier.border(1.dp, colors.outlineVariant, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp), fontSize = 10.sp, lineHeight = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.outline)
            }
        }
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
    ModalBottomSheet(onDismissRequest = onClose, containerColor = colors.surface, dragHandle = null,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).padding(horizontal = SearchGutter)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_design_close, "取消范围选择", onClose)
                Text("搜索范围", Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                TextButton(onClick = { onApply(selected) }, modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) { Text("完成") }
            }
            SearchInput(query, "筛选分组或书源", { query = it.take(100) }, Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                item {
                    SearchScopeOption("全部书源", "${sources.size} 个已启用", selected.values.isEmpty()) { selected = SearchSelection() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (tab in listOf(false, true)) TextButton(onClick = { bySource = tab },
                            modifier = Modifier.background(if (bySource == tab) colors.primaryContainer else Color.Transparent, CircleShape)) {
                            Text(if (tab) "书源" else "分组", fontSize = 12.sp, color = if (bySource == tab) colors.primary else colors.onSurfaceVariant)
                        }
                        if (filtered.isNotEmpty()) TextButton(onClick = { selected = SearchSelection(true, checked + filtered.map { it.url }) }) {
                            Text("选择筛选结果", fontSize = 12.sp)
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
                    Text("没有符合条件的书源或分组", Modifier.padding(vertical = 22.dp), fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("可多选分组或书源，点击完成后生效。", color = colors.onSurfaceVariant, fontSize = 11.sp, textAlign = TextAlign.Center)
                TextButton(onClick = onManage) { Text("管理书源", fontSize = 12.sp) }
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
            Text(title, color = if (checked) colors.primary else colors.onSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = colors.outline, fontSize = 10.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
internal fun RemoteBookDialog(hit: SearchHit, model: LibraryViewModel, onDismiss: () -> Unit, onOpen: (Book, Int?) -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember(hit) { mutableStateOf<Book?>(null) }
    var busy by remember(hit) { mutableStateOf(false) }
    var error by remember(hit) { mutableStateOf("") }
    fun request(save: Boolean, index: Int? = null) {
        if (busy) return
        error = ""
        busy = true
        scope.launch {
            try {
                val book = loaded ?: model.previewRemote(hit).also { loaded = it }
                if (save) {
                    val saved = model.addRemote(book)
                    val at = index?.let { i -> saved.chapters.indexOfFirst { it.id == book.chapters[i].id }.takeIf { it >= 0 } }
                    onOpen(saved, at)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "目录暂时不可用，请重试。" }
            finally { busy = false }
        }
    }
    val book = loaded
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(book?.title ?: hit.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOf(book?.author ?: hit.author, hit.sourceName).filter(String::isNotBlank).joinToString(" · "))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (book == null) {
                    if (hit.intro.isNotBlank()) Text(hit.intro, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    if (hit.latestChapter.isNotBlank()) Text(hit.latestChapter, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { request(false) }, enabled = !busy) { Text("仅预览目录") }
                } else {
                    Text("共 ${book.chapters.size} 章 · 选章后加入书架并阅读", style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.heightIn(max = 310.dp)) {
                        items(book.chapters.size) { i ->
                            val row = book.chapters[i]
                            TextButton(onClick = { request(true, i) }, enabled = !busy && !row.volume && !row.locked) {
                                Text(row.catalogLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = { request(true) }, enabled = !busy) { Text(if (book == null) "获取目录并加入书架" else "加入书架") } },
    )
}
