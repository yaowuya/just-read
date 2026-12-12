package app.justread.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Checkbox
import app.justread.domain.Book
import app.justread.domain.BookSource
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.source.SearchHit
import app.justread.ui.BookRow
import app.justread.ui.DesignIcon
import app.justread.ui.DesignRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.SectionTitle
import app.justread.ui.TaskHeading
import app.justread.ui.theme.PageGutter

@Composable
fun SearchScreen(
    model: LibraryViewModel,
    shelfOnly: Boolean,
    onBack: () -> Unit,
    onDetails: (String) -> Unit,
    onRemote: (SearchHit) -> Unit,
    onSources: () -> Unit,
) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var onShelf by rememberSaveable { mutableStateOf(shelfOnly) }
    var versionsKey by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val available = remember(snapshot.file.sources) { snapshot.file.sources.filter { it.enabled && it.searchUrl.isNotBlank() } }
    var targets by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var choosingScope by rememberSaveable { mutableStateOf(false) }
    val scope = remember(targets, available) { targets?.toSet()?.intersect(available.mapTo(hashSetOf()) { it.url }) }
    fun runSearch(word: String, append: Boolean = false) {
        submitted = word
        keyboard?.hide()
        if (onShelf) return
        if (scope != null && scope.isEmpty()) {
            choosingScope = true
            return
        }
        model.searchSources(word, scope, append)
    }
    val submit = {
        val word = query.trim()
        if (word.isNotEmpty()) {
            runSearch(word)
        }
    }
    val word = if (onShelf) query.trim() else submitted
    val matching = remember(snapshot.file.books, snapshot.catalog, onShelf, word) {
        val local = if (onShelf) snapshot.file.books.filter { it.inShelf } else (snapshot.file.books + snapshot.catalog).distinctBy { it.id }
        if (word.isBlank()) emptyList() else local.filter { it.title.contains(word, true) || it.author.contains(word, true) }
    }
    val live = if (!onShelf && submitted.isNotEmpty() && submitted == model.activeQuery) model.hits else emptyList()
    val grouped = remember(live, submitted) { mergeSearchHits(live, submitted) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TaskHeading("搜书", onBack) {
            TextButton(onClick = submit, enabled = query.isNotBlank()) { Text("搜索") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(160) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter),
            singleLine = true,
            label = { Text("书名或作者") },
            leadingIcon = { DesignIcon(R.drawable.ic_design_search) },
            trailingIcon = { if (query.isNotEmpty()) IconAction(R.drawable.ic_design_close, "清空搜索") { query = ""; submitted = ""; model.cancelSearch() } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
        )
        Row(Modifier.padding(horizontal = PageGutter, vertical = 6.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(!onShelf, { onShelf = false; submitted = "" }, label = { Text(if (scope == null) "全部书源" else "指定书源") })
            FilterChip(onShelf, { onShelf = true; submitted = ""; model.cancelSearch() }, label = { Text("我的书架") })
            if (!onShelf) TextButton(onClick = { keyboard?.hide(); choosingScope = true }) { Text("范围 · ${scope?.size ?: available.size}") }
        }
        if (model.searchPending && !onShelf) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(horizontal = PageGutter), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                val progress = model.searchProgress
                Text(if (progress == null) "正在准备搜索…" else "已搜索 ${progress.done} / ${progress.total} 个书源" +
                    (if (progress.failures > 0) "，${progress.failures} 个失败" else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = model::cancelSearch) { Text("取消") }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = PageGutter, vertical = 8.dp)) {
            when {
                word.isBlank() && !onShelf && snapshot.file.searchHistory.isNotEmpty() -> {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            SectionTitle("最近搜索")
                            TextButton(onClick = model::clearSearchHistory) { Text("清空") }
                        }
                    }
                    items(snapshot.file.searchHistory, key = { "history:$it" }) { previous ->
                        DesignRow(R.drawable.ic_design_clock, previous, "") {
                            query = previous
                            runSearch(previous)
                        }
                    }
                }
                word.isBlank() -> item { Text("输入书名或作者开始搜索。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                matching.isEmpty() && grouped.isEmpty() -> item {
                    val hasSources = snapshot.file.sources.any { it.enabled && it.searchUrl.isNotBlank() }
                    SectionTitle(when {
                        model.searchPending && !onShelf -> "正在搜索书源…"
                        !onShelf && model.searchProgress?.failures == model.searchProgress?.total && model.searchProgress?.total != null ->
                            "所选书源都没有返回结果"
                        !onShelf && !hasSources -> "还没有可搜索的书源"
                        else -> "没有找到匹配的书"
                    })
                    if (!onShelf && !hasSources) TextButton(onClick = onSources) { Text("管理书源") }
                }
            }
            if (!onShelf && word.isEmpty()) {
                if (available.isEmpty()) item {
                    DesignRow(R.drawable.ic_design_source, "管理书源", "可先搜索本地书目，或导入文字书源。", onSources)
                } else item {
                    SectionTitle("用书名找其他版本", Modifier.padding(top = 12.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        snapshot.catalog.filter { !it.metadataOnly }.take(6).forEach { sample ->
                            FilterChip(false, { query = sample.title; runSearch(sample.title) }, label = { Text(sample.title) })
                        }
                    }
                }
            }
            if (matching.isNotEmpty()) item { SectionTitle(if (onShelf) "书架结果" else "本地书目") }
            items(matching, key = { "local:${it.id}" }) { book -> BookRow(book) { onDetails(book.id) } }
            if (grouped.isNotEmpty()) {
                item { SectionTitle("书源结果", Modifier.padding(top = 10.dp)) }
            }
            items(grouped, key = { "live:${it.first().bookUrl}" }) { versions ->
                val hit = versions.first()
                val summary = listOf(hit.author, hit.sourceName, if (versions.size > 1) "${versions.size} 个书源" else "")
                    .filter { it.isNotBlank() }.joinToString(" · ")
                DesignRow(R.drawable.ic_design_book, hit.name, summary) {
                    if (versions.size == 1) onRemote(hit) else versionsKey = hit.bookUrl
                }
            }
            if (grouped.isNotEmpty() && !model.searchPending && !model.busy) item {
                TextButton(onClick = { runSearch(submitted, append = true) }) { Text("加载更多") }
            }
            if (!onShelf && submitted.isNotBlank() && model.activeQuery == submitted && !model.searchPending && available.isNotEmpty()) {
                val progress = model.searchProgress
                if (progress != null) item {
                    Text("已查 ${progress.done} / ${progress.total} 个来源 · ${progress.failures} 个失败",
                        Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                    if (progress.failures > 0) TextButton(onClick = { runSearch(submitted) }) { Text("重新搜索") }
                }
            }
        }
    }
    if (choosingScope) SearchScopeDialog(available, scope, onClose = { choosingScope = false }, onApply = { selected ->
        model.cancelSearch()
        targets = selected
        submitted = ""
        choosingScope = false
    })
    val versions = grouped.find { it.first().bookUrl == versionsKey }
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
private fun SearchScopeDialog(sources: List<BookSource>, current: Set<String>?, onClose: () -> Unit, onApply: (List<String>?) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(current.orEmpty()) }
    val filtered = remember(query, sources) { filterSources(sources, emptyList(), query, "all", "all") }
    AlertDialog(onDismissRequest = onClose, title = { Text("搜索范围") }, text = {
        Column {
            OutlinedTextField(query, { query = it.take(100) }, singleLine = true, label = { Text("名称、网址或分组") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selected = selected + filtered.map { it.url } }, enabled = filtered.isNotEmpty()) { Text("选择筛选结果") }
                TextButton(onClick = { selected = emptySet() }) { Text("清空") }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                if (filtered.isEmpty()) item { Text("没有匹配的已启用文字书源。") }
                items(filtered, key = { it.url }) { source ->
                    val active = source.url in selected
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        selected = if (active) selected - source.url else selected + source.url
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(active, null)
                        Column(Modifier.weight(1f)) {
                            Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(source.url.substringBefore('?'), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }, dismissButton = { TextButton(onClick = { onApply(null) }) { Text("全部已启用") } },
        confirmButton = { TextButton(enabled = selected.isNotEmpty(), onClick = { onApply(selected.toList()) }) { Text("使用所选 ${selected.size} 个") } })
}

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
            primary.name.equals(keyword, ignoreCase = true) || primary.author.equals(keyword, ignoreCase = true) -> 0
            primary.category.contains(keyword, ignoreCase = true) -> 1
            primary.name.contains(keyword, ignoreCase = true) || primary.author.contains(keyword, ignoreCase = true) -> 2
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
