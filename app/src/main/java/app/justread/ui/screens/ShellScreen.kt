package app.justread.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import app.justread.source.RuleEngine
import app.justread.source.SearchHit
import app.justread.ui.DesignIcon
import app.justread.ui.DesignRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.QuietCard
import app.justread.ui.SectionTitle
import app.justread.ui.estimatedReadingMinutes
import app.justread.ui.theme.PageGutter
import app.justread.ui.theme.WideBreakpoint
import java.net.URLEncoder

/** 承载书架、发现和我的，保留各页状态，书架与发现共用同一个搜书入口。 */
@Composable
fun ShellScreen(
    model: LibraryViewModel,
    onImport: () -> Unit,
    onSources: () -> Unit,
    onImportSources: () -> Unit,
    onNotes: () -> Unit,
    onHistory: () -> Unit,
    onOffline: () -> Unit,
    onAbout: () -> Unit,
    onBackup: () -> Unit,
    onRss: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onDetails: (String) -> Unit,
    onRemote: (SearchHit) -> Unit,
    onOpenBook: (Book) -> Unit,
) {
    val library by model.library.collectAsStateWithLifecycle()
    val file = library.file
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var managing by rememberSaveable { mutableStateOf(false) }
    val tabState = rememberSaveableStateHolder()
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= WideBreakpoint
        val navInset = if (maxHeight <= 700.dp) 8.dp else 21.dp
        val navHeight = if (!wide && !managing) 70.dp + navInset else 10.dp
        Row(Modifier.widthIn(max = 1180.dp).fillMaxSize()) {
            if (wide) {
                Column(Modifier.width(182.dp).fillMaxHeight().padding(horizontal = 16.dp, vertical = 16.dp)
                    .selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Wordmark(Modifier.padding(12.dp))
                    TabEntries(tab) { tab = it; managing = false }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                tabState.SaveableStateProvider(tab) {
                    when (tab) {
                        0 -> ShelfTab(file, model, managing, { managing = it }, navHeight, wide,
                            onSearch = onSearch, onImport = onImport,
                            onDetails = onDetails, onContinue = onOpenBook)
                        1 -> DiscoverTab(file, model, navHeight, onSearch = onSearch,
                            onRemote = onRemote, onSources = onSources, onImportSources = onImportSources,
                            onImport = onImport, onSettings = onSettings, onRss = onRss)
                        else -> ProfileTab(file, navHeight, model::setProfileName, onSources, onNotes, onHistory,
                            onOffline, onAbout, onBackup, onSettings)
                    }
                }
                if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                if (!wide && !managing) {
                    Surface(
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 15.dp)
                            .padding(bottom = navInset).fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(38.dp), shadowElevation = 4.dp,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.selectableGroup().padding(7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            TabEntries(tab) { tab = it }
                        }
                    }
                }
            }
        }
    }
}

private data class MainTab(@param:DrawableRes val icon: Int, val title: String)

private val mainTabs = listOf(
    MainTab(R.drawable.ic_design_bookshelf, "书架"),
    MainTab(R.drawable.ic_design_compass, "发现"),
    MainTab(R.drawable.ic_design_user, "我的"),
)

@Composable
private fun RowScope.TabEntries(current: Int, onSelect: (Int) -> Unit) {
    mainTabs.forEachIndexed { index, tab ->
        TabEntry(tab, current == index, Modifier.weight(1f), onSelect = { onSelect(index) })
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TabEntries(current: Int, onSelect: (Int) -> Unit) {
    mainTabs.forEachIndexed { index, tab ->
        TabEntry(tab, current == index, Modifier.fillMaxWidth(), onSelect = { onSelect(index) })
    }
}

@Composable
private fun TabEntry(tab: MainTab, active: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(27.dp))
        .background(if (active) scheme.secondaryContainer else scheme.surface.copy(alpha = 0f))
        .selectable(selected = active, role = Role.Tab, onClick = onSelect).padding(horizontal = 5.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        val tint = if (active) scheme.onSurface else scheme.onSurfaceVariant
        DesignIcon(tab.icon, tint = tint)
        Text(tab.title, color = tint, fontSize = 14.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("只看书", fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.width(4.dp))
        Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(50)))
    }
}

/** 主页面共用的应用标识与当前页面操作，外观由应用主题统一管理。 */
@Composable
internal fun AppHeader(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Wordmark(Modifier.weight(1f))
        content()
    }
}

@Composable
private fun DiscoverTab(
    file: LibraryFile,
    model: LibraryViewModel,
    bottom: Dp,
    onSearch: () -> Unit,
    onRemote: (SearchHit) -> Unit,
    onSources: () -> Unit,
    onImportSources: () -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
    onRss: () -> Unit,
) {
    val sources = remember(file.sources) { file.sources.filter { it.enabled } }
    val explore = remember(sources) { sources.filter { it.enabledExplore && it.exploreUrl.isNotBlank() } }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    var categoryQuery by rememberSaveable { mutableStateOf("") }
    var categoryGroup by rememberSaveable { mutableStateOf("all") }
    val groups = remember(explore) { sourceGroups(explore) }
    val group = categoryGroup.takeIf { it in groups } ?: "all"
    androidx.activity.compose.BackHandler(showCategories || model.exploreHits.isNotEmpty()) {
        if (model.exploreHits.isNotEmpty()) model.closeExplore() else showCategories = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = PageGutter, end = PageGutter, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { AppHeader { IconAction(R.drawable.ic_design_settings, "设置", onSettings) } }
        item {
            Text("下一本，待定。", modifier = Modifier.padding(top = 9.dp, bottom = 10.dp), style = MaterialTheme.typography.headlineLarge)
            SearchEntry("搜索书名或作者", onSearch)
        }
        item {
            QuietCard(Modifier.padding(vertical = 10.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("从一个书源，\n开始新的阅读。", style = MaterialTheme.typography.headlineMedium)
                    Text("链接 · JSON · 本地文件", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onImportSources, modifier = Modifier.heightIn(min = 44.dp)) { Text("导入书源") }
                }
            }
        }
        item { DesignRow(R.drawable.ic_design_source, "我的书源", "${sources.size} 个已启用 · 共 ${file.sources.size} 个", onSources) }
        if (model.exploreHits.isNotEmpty()) {
            item { SectionTitle("发现结果", Modifier.padding(top = 10.dp)) }
            item {
                Row {
                    TextButton(onClick = model::closeExplore) { Text("收起结果") }
                    if (model.exploreHasNext) TextButton(enabled = !model.busy, onClick = model::nextExplore) { Text("下一页") }
                }
            }
            items(model.exploreHits.distinctBy { it.sourceUrl to it.bookUrl }) { hit ->
                DesignRow(R.drawable.ic_design_book, hit.name, "${hit.author} · ${hit.sourceName}") { onRemote(hit) }
            }
        }
        if (explore.isNotEmpty()) {
            item {
                DesignRow(R.drawable.ic_design_grid, "书源分类", if (showCategories) "收起分类" else "浏览 ${explore.size} 个来源") {
                    showCategories = !showCategories
                }
            }
            if (showCategories) {
                item {
                    OutlinedTextField(categoryQuery, { categoryQuery = it }, Modifier.fillMaxWidth(),
                        label = { Text("查找分类来源") }, singleLine = true)
                    if (groups.isNotEmpty()) {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("all") + groups.filterNot { it == "all" }) { label ->
                                FilterChip(group == label, { categoryGroup = label }, label = { Text(if (label == "all") "全部分组" else label) })
                            }
                        }
                    }
                }
                val matched = filterSources(explore, emptyList(), categoryQuery, "all", group)
                if (matched.isEmpty()) item { Text("这个分组下没有符合条件的书源。") }
                items(matched, key = { "explore:${it.url}" }) { source -> ExploreSource(source, model) }
            }
        }
        item {
            DesignRow(R.drawable.ic_design_upload, "带上自己的书", "TXT / EPUB", onImport)
            DesignRow(R.drawable.ic_design_compass, "订阅", "RSS / Atom", onRss)
        }
    }
}

@Composable
internal fun SearchEntry(label: String, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 49.dp).clip(shape)
        .background(color.surfaceVariant).border(1.dp, color.outlineVariant, shape)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        DesignIcon(R.drawable.ic_design_search, tint = color.onSurfaceVariant)
        Text(label, color = color.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ExploreSource(source: BookSource, model: LibraryViewModel) {
    var expanded by rememberSaveable(source.url) { mutableStateOf(false) }
    var values by remember(source.url) { mutableStateOf<Map<String, String>>(emptyMap()) }
    Column {
        DesignRow(R.drawable.ic_design_compass, source.name, source.group) { expanded = !expanded }
        if (!expanded) return@Column
        val kinds = remember(source.exploreUrl, source.url) { RuleEngine.exploreKinds(source.exploreUrl, source.url) }
        if (kinds.isEmpty()) Text("当前书源没有可用的分类。")
        kinds.forEach { kind ->
            when (kind.type) {
                "text" -> OutlinedTextField(values[kind.title].orEmpty(), { values = values + (kind.title to it) },
                    Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(kind.title) }, singleLine = true)
                "select", "toggle" -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(kind.title, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodySmall)
                    kind.options.ifEmpty { listOf("开", "关") }.forEach { option ->
                        FilterChip(values[kind.title] == option, { values = values + (kind.title to option) }, label = { Text(option) })
                    }
                }
                else -> when {
                    kind.needsScript -> Text("${kind.title} · 此分类需要脚本", style = MaterialTheme.typography.bodySmall)
                    kind.url != null -> TextButton(onClick = {
                        val filled = values.entries.fold(kind.url) { url, (key, value) ->
                            url.replace("{{$key}}", URLEncoder.encode(value, Charsets.UTF_8.name()))
                        }
                        model.openExplore(source.url, filled)
                    }) { Text(kind.title) }
                    else -> Text(kind.title, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ProfileTab(
    file: LibraryFile,
    bottom: Dp,
    onSaveName: (String) -> Unit,
    onSources: () -> Unit,
    onNotes: () -> Unit,
    onHistory: () -> Unit,
    onOffline: () -> Unit,
    onAbout: () -> Unit,
    onBackup: () -> Unit,
    onSettings: () -> Unit,
) {
    var editingName by rememberSaveable { mutableStateOf(false) }
    // 让内容从悬浮导航后方自然滚过，页脚始终可以完整滚到导航上方。
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 21.dp, end = 21.dp, bottom = bottom + 12.dp)) {
        item {
            AppHeader { IconAction(R.drawable.ic_design_settings, "设置", onSettings) }
            Text("我的。", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineLarge)
            Text("读过的，都留在这里。", Modifier.padding(top = 10.dp, bottom = 20.dp),
                style = MaterialTheme.typography.bodySmall, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ProfileIdentity(file.profileName) { editingName = true }
            ProfileStats(file)
        }
        item {
            val bookmarks = file.notes.count { it.isBookmark }
            GroupCard {
                ProfileRow(R.drawable.ic_design_notes, "笔记与书签", "${file.notes.size - bookmarks} 条摘记 · $bookmarks 个书签", onClick = onNotes)
                ProfileDivider()
                ProfileRow(R.drawable.ic_design_source, "书源管理", "${file.sources.size} 个书源 · ${file.sources.count { it.enabled }} 个已启用", onClick = onSources)
                ProfileDivider()
                ProfileRow(R.drawable.ic_design_clock, "阅读记录", "每一本都有自己的进度", onClick = onHistory)
            }
        }
        item {
            GroupCard(Modifier.padding(top = 18.dp)) {
                ProfileRow(R.drawable.ic_design_type, "阅读设置", "字号、行距、翻页与背景", onClick = onSettings)
                ProfileDivider()
                ProfileRow(R.drawable.ic_design_download, "离线内容", "查看已收录的正文", onClick = onOffline)
                ProfileDivider()
                ProfileRow(R.drawable.ic_design_archive, "备份与同步", "导出数据，或从备份恢复", onClick = onBackup)
                ProfileDivider()
                ProfileRow(R.drawable.ic_design_info, "帮助与关于", "手势、导入和数据说明", onClick = onAbout)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(13.dp)) {
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                Text("一页一页，慢慢读。", fontFamily = FontFamily.Serif, fontSize = 17.sp, color = color, textAlign = TextAlign.Center)
                Text("只看书 · 素雅版", fontFamily = FontFamily.Serif, fontSize = 10.sp, letterSpacing = 2.sp,
                    style = MaterialTheme.typography.bodySmall, color = color, textAlign = TextAlign.Center)
            }
        }
    }
    if (editingName) {
        ProfileNameSheet(file.profileName, onClose = { editingName = false }, onSave = onSaveName)
    }
}

@Composable
private fun ProfileRow(@DrawableRes icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        DesignIcon(icon, Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, lineHeight = 21.sp)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, lineHeight = 19.sp, color = colors.onSurfaceVariant)
        }
        DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun ProfileDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun ProfileIdentity(name: String, onEdit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "编辑昵称", onClick = onEdit)
            .padding(top = 12.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(57.dp).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            DesignIcon(R.drawable.ic_design_book, Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge, fontSize = 21.sp, lineHeight = 32.sp)
            Text("与书相处，也与自己相处。", style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
                lineHeight = 20.sp, color = colors.onSurfaceVariant)
        }
        DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun ProfileStats(file: LibraryFile) {
    val readingMinutes = remember(file.activities) { estimatedReadingMinutes(file.activities) }
    val border = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.padding(top = 7.dp, bottom = 23.dp)) {
        HorizontalDivider(color = border)
        Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("藏书", file.books.count { it.inShelf }.toLong())
            Stat("读完", file.books.count { it.finished }.toLong())
            Stat("阅读分钟", readingMinutes)
        }
        HorizontalDivider(color = border)
    }
}

@Composable
private fun RowScope.Stat(label: String, value: Long) {
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(value.toString(), style = MaterialTheme.typography.headlineMedium, fontSize = 27.sp,
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
        Text(label, style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileNameSheet(name: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var draft by rememberSaveable(name) { mutableStateOf(name) }
    val trimmed = draft.trim()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface) {
        SheetFrame(title = "怎么称呼你", onClose = onClose) {
            OutlinedTextField(
                value = draft,
                // 按 Unicode 码点计数，避免把一个扩展汉字算作两个字符。
                onValueChange = { if (it.codePointCount(0, it.length) <= 20) draft = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("昵称") },
                isError = trimmed.isEmpty(),
                supportingText = { Text(if (trimmed.isEmpty()) "写一个你喜欢的名字吧。" else "只用于这个阅读空间。") },
            )
            Button(
                onClick = { onSave(trimmed); onClose() },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存") }
        }
    }
}
