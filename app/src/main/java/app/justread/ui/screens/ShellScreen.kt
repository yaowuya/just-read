package app.justread.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import app.justread.ui.BookCover
import app.justread.ui.BrandMark
import app.justread.ui.DesignChip
import app.justread.ui.DesignField
import app.justread.ui.DesignIcon
import app.justread.ui.DesignRow
import app.justread.ui.GroupRow
import app.justread.ui.IconAction
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.SectionTitle
import app.justread.ui.TextActionButton
import app.justread.ui.estimatedReadingMinutes
import app.justread.ui.theme.BodyTextStyle
import app.justread.ui.theme.BottomNavItemRadius
import app.justread.ui.theme.BottomNavRadius
import app.justread.ui.theme.BrandMarkProfileRadius
import app.justread.ui.theme.BrandMarkProfileSize
import app.justread.ui.theme.ButtonTextStyle
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.FieldRadius
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.NarrowPageTitleStyle
import app.justread.ui.theme.PageTitleStyle
import app.justread.ui.theme.RowTitleStyle
import app.justread.ui.theme.SearchFieldRadius
import app.justread.ui.theme.SupportTextStyle
import app.justread.ui.theme.WideBreakpoint
import app.justread.ui.theme.designColors
import app.justread.ui.theme.pageGutter
import java.net.URLEncoder

private val bottomNavInset = 21.dp
private val bottomNavShape = RoundedCornerShape(BottomNavRadius)
private val bottomNavItemShape = RoundedCornerShape(BottomNavItemRadius)
private val sidebarItemShape = RoundedCornerShape(15.dp)
private val bottomNavShadow = Color(0x1826476D)
private val importCardShape = RoundedCornerShape(23.dp)
private val importCardShadow = Color(0x151769DB)
private val importButtonShape = RoundedCornerShape(14.dp)
private val sourceArtShape = RoundedCornerShape(19.dp)
private val sourceSummaryShape = RoundedCornerShape(15.dp)
private val localImportShape = RoundedCornerShape(17.dp)
private val statShape = RoundedCornerShape(17.dp)

/** 承载书架、发现和我的，保留各页滚动与筛选状态，导航事件交给调用方处理。 */
@Composable
fun ShellScreen(
    model: LibraryViewModel,
    onImport: () -> Unit,
    onSources: () -> Unit,
    onImportSources: () -> Unit,
    onNotes: () -> Unit,
    onNotesForBook: (String) -> Unit,
    onHistory: () -> Unit,
    onOffline: () -> Unit,
    onAbout: () -> Unit,
    onBackup: () -> Unit,
    onRss: () -> Unit,
    onMedia: () -> Unit,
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
        val showBottomNav = !wide && !managing
        // 导航覆盖在滚动区上方，预留的空间让最后一项能滚到胶囊上方。
        val navHeight = if (showBottomNav) 70.dp + bottomNavInset else 10.dp
        Row(Modifier.widthIn(max = 1180.dp).fillMaxSize()) {
            if (wide) {
                Column(
                    Modifier.width(182.dp).fillMaxHeight().padding(16.dp).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Wordmark(Modifier.padding(12.dp))
                    TabEntries(tab) {
                        tab = it
                        managing = false
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                tabState.SaveableStateProvider(tab) {
                    when (tab) {
                        0 -> ShelfTab(
                            file, model, managing, { managing = it }, navHeight, wide,
                            onSearch = onSearch, onImport = onImport, onHistory = onHistory,
                            onContinue = onOpenBook, onDetails = { onDetails(it.id) },
                            onNotesForBook = { onNotesForBook(it.id) },
                            onSources = onSources,
                        )
                        1 -> DiscoverTab(
                            file, model, navHeight, onSearch = onSearch, onDetails = onDetails, onRemote = onRemote,
                            onSources = onSources, onImportSources = onImportSources, onImport = onImport, onRss = onRss,
                            onMedia = onMedia,
                        )
                        else -> ProfileTab(
                            file, navHeight, model::setProfileName, onSources, onNotes, onHistory,
                            onOffline, onAbout, onBackup, onSettings,
                        )
                    }
                }
                if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                if (showBottomNav) BottomNavigation(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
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
private fun BottomNavigation(current: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val narrow = LocalNarrowLayout.current
    Surface(
        modifier = modifier
            .padding(horizontal = if (narrow) 12.dp else 15.dp)
            .padding(bottom = bottomNavInset)
            .fillMaxWidth()
            .shadow(6.dp, bottomNavShape, clip = false, ambientColor = bottomNavShadow, spotColor = bottomNavShadow),
        color = colors.surface.copy(alpha = 0.95f),
        shape = bottomNavShape,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        // Surface 的边线画在内部，先让出 1dp 再留设计规定的 7dp 内边距。
        Row(Modifier.selectableGroup().padding(1.dp).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            mainTabs.forEachIndexed { index, tab ->
                TabEntry(tab, current == index, Modifier.weight(1f), wide = false) { onSelect(index) }
            }
        }
    }
}

@Composable
private fun ColumnScope.TabEntries(current: Int, onSelect: (Int) -> Unit) {
    mainTabs.forEachIndexed { index, tab ->
        TabEntry(tab, current == index, Modifier.fillMaxWidth(), wide = true) { onSelect(index) }
    }
}

@Composable
private fun TabEntry(tab: MainTab, active: Boolean, modifier: Modifier, wide: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val narrow = LocalNarrowLayout.current
    val shape = if (wide) sidebarItemShape else bottomNavItemShape
    val gap = when {
        wide -> 6.dp
        narrow -> 5.dp
        else -> 7.dp
    }
    val tint = if (active) colors.primary else colors.onSurfaceVariant
    Row(
        modifier.heightIn(min = 46.dp).clip(shape)
            .background(if (active) colors.secondaryContainer else Color.Transparent)
            .selectable(selected = active, role = Role.Tab, onClick = onSelect)
            .padding(horizontal = 5.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
    ) {
        DesignIcon(tab.icon, Modifier.size(if (wide) 22.dp else 21.dp), tint = tint)
        Text(
            tab.title,
            color = tint,
            fontSize = if (narrow) 13.sp else 14.sp,
            fontWeight = when {
                !active -> FontWeight.Medium
                wide -> FontWeight.SemiBold
                else -> FontWeight(650)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BrandMark()
        Text("只看书", color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight(750), letterSpacing = 1.sp)
    }
}

/** 主页面共用的 46dp 品牌页头。[content] 放当前页面的操作，图标按钮使用次级色。 */
@Composable
internal fun AppHeader(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Wordmark(Modifier.weight(1f))
        content()
    }
}

@Composable
private fun ShellPageHeading(title: String, subtitle: String) {
    val colors = MaterialTheme.colorScheme
    val titleStyle = if (LocalNarrowLayout.current) NarrowPageTitleStyle else PageTitleStyle
    Column(Modifier.padding(top = 17.dp, bottom = 19.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(title, Modifier.semantics { heading() }, style = titleStyle, color = colors.onSurface)
        Text(subtitle, style = SupportTextStyle.copy(lineHeight = 21.sp, letterSpacing = 0.2.sp), color = colors.onSurfaceVariant)
    }
}

@Composable
private fun DiscoverTab(
    file: LibraryFile,
    model: LibraryViewModel,
    bottom: Dp,
    onSearch: () -> Unit,
    onDetails: (String) -> Unit,
    onRemote: (SearchHit) -> Unit,
    onSources: () -> Unit,
    onImportSources: () -> Unit,
    onImport: () -> Unit,
    onRss: () -> Unit,
    onMedia: () -> Unit,
) {
    val enabledSources = remember(file.sources) { file.sources.filter { it.enabled } }
    val explore = remember(enabledSources) { enabledSources.filter { it.enabledExplore && it.exploreUrl.isNotBlank() } }
    // 搜索历史只记录关键词，只有已经存入书库的网络书目才在这里展示。
    val recentBooks = remember(file.books) { file.books.filter { it.remote }.sortedByDescending { it.addedAt }.take(3) }
    val sourceNames = remember(file.sources) { file.sources.associate { it.url to it.name } }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    var categoryQuery by rememberSaveable { mutableStateOf("") }
    var categoryGroup by rememberSaveable { mutableStateOf("all") }
    val groups = remember(explore) { sourceGroups(explore) }
    val group = categoryGroup.takeIf { it in groups } ?: "all"
    val gutter = pageGutter
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    BackHandler(showCategories || model.hasExploreSession) {
        if (model.hasExploreSession) model.closeExplore() else showCategories = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = gutter, top = 8.dp, end = gutter, bottom = bottom)) {
        item {
            AppHeader { IconAction(R.drawable.ic_design_settings, "管理书源", secondary, onSources) }
            ShellPageHeading("发现好书", "下一本，读点喜欢的。")
        }
        item {
            Box(Modifier.padding(top = 4.dp, bottom = 20.dp)) {
                SearchEntry("搜索书名或作者", onSearch)
            }
        }
        item { DiscoverImportCard(onImportSources) }
        item { DiscoverSourceSection(enabledSources.size, file.sources.size, onSources, onSearch) }
        item {
            DiscoverSectionHeading("最近找到的书") {
                Text("已保存到书库", style = CaptionStyle, color = secondary)
            }
        }
        items(recentBooks, key = { "saved:${it.id}" }) { book ->
            SavedBookRow(book, book.sourceId?.let { sourceNames[it] }) { onDetails(book.id) }
        }
        item { DiscoverLocalImport(Modifier.padding(top = 21.dp), onImport) }
        exploreResults(model, onRemote)
        if (explore.isNotEmpty()) {
            item {
                GroupCard(Modifier.padding(top = 18.dp)) {
                    GroupRow(R.drawable.ic_design_grid, "书源分类", if (showCategories) "收起分类" else "浏览 ${explore.size} 个来源") {
                        showCategories = !showCategories
                    }
                }
            }
            if (showCategories) {
                item { ExploreFilters(categoryQuery, { categoryQuery = it }, groups, group) { categoryGroup = it } }
                val matched = filterSources(explore, emptyList(), categoryQuery, "all", group)
                if (matched.isEmpty()) item {
                    Text("这个分组下没有符合条件的书源。", style = SupportTextStyle, color = secondary)
                }
                items(matched, key = { "explore:${it.url}" }) { source -> ExploreSource(source, model) }
            }
        }
        item {
            GroupCard(Modifier.padding(top = 18.dp, bottom = 12.dp)) {
                GroupRow(R.drawable.ic_design_grid, "漫画与有声书", "本地文件", showDivider = true, onClick = onMedia)
                GroupRow(R.drawable.ic_design_compass, "订阅", "RSS / Atom", onClick = onRss)
            }
        }
    }
}

/** 搜书导航入口，只负责打开搜索页，点击前不弹出键盘。 */
@Composable
internal fun SearchEntry(label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(SearchFieldRadius)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape)
            .background(colors.surfaceVariant).border(1.dp, colors.outlineVariant, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 15.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DesignIcon(R.drawable.ic_design_search, tint = colors.onSurfaceVariant)
        Text(label, color = colors.onSurfaceVariant, style = BodyTextStyle)
    }
}

@Composable
private fun DiscoverImportCard(onImportSources: () -> Unit) {
    val narrow = LocalNarrowLayout.current
    val design = MaterialTheme.designColors
    Box(
        Modifier.fillMaxWidth()
            .shadow(8.dp, importCardShape, clip = false, ambientColor = importCardShadow, spotColor = importCardShadow)
            .clip(importCardShape)
            .drawWithCache {
                // CSS 120° 的轴向右下，长度取卡片在该轴上的投影，使两端角落正好各到一个渐变色标。
                val direction = Offset(0.8660254f, 0.5f)
                val halfLength = (size.width * direction.x + size.height * direction.y) / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                val gradient = Brush.linearGradient(design.importGradient, start = center - direction * halfLength, end = center + direction * halfLength)
                onDrawBehind { drawRect(gradient) }
            },
    ) {
        SourceArt(Modifier.align(Alignment.TopEnd), narrow)
        Column(Modifier.fillMaxWidth().padding(if (narrow) 20.dp else 23.dp)) {
            Text("你的阅读，由你选择", style = CaptionStyle.copy(letterSpacing = 0.4.sp), color = Color.White)
            Text(
                "好书，\n从书源开始。",
                Modifier.padding(top = 15.dp, bottom = 11.dp),
                style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.6).sp),
                color = Color.White,
            )
            Text(
                "导入链接或文件，找到想读的书。",
                Modifier.widthIn(max = 220.dp),
                style = CaptionStyle.copy(lineHeight = 22.sp),
                color = Color.White,
            )
            // 主按钮没有前置图标插槽，导入卡的按钮还需要独立的底色、字色和 14dp 圆角。
            Row(
                Modifier.padding(top = 20.dp).heightIn(min = MinTouchTarget).clip(importButtonShape)
                    .background(design.importButton).clickable(role = Role.Button, onClick = onImportSources)
                    .padding(horizontal = 17.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = design.importButtonText)
                Text("导入书源", color = design.importButtonText, style = ButtonTextStyle)
            }
        }
    }
}

@Composable
private fun SourceArt(modifier: Modifier, narrow: Boolean) {
    Box(
        modifier
            .offset(x = if (narrow) (-12).dp else (-17).dp, y = if (narrow) 55.dp else 50.dp)
            .size(width = if (narrow) 75.dp else 94.dp, height = if (narrow) 92.dp else 108.dp)
            .rotate(10f)
            .background(Color(0x12FFFFFF), sourceArtShape)
            .border(1.dp, Color(0x32FFFFFF), sourceArtShape),
        contentAlignment = Alignment.Center,
    ) {
        DesignIcon(R.drawable.ic_design_source, Modifier.size(if (narrow) 55.dp else 66.dp), tint = Color(0xAAFFFFFF))
    }
}

@Composable
private fun DiscoverSectionHeading(title: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(title, Modifier.weight(1f).semantics { heading() })
        trailing()
    }
}

@Composable
private fun DiscoverSourceSection(enabledCount: Int, sourceCount: Int, onSources: () -> Unit, onSearch: () -> Unit) {
    DiscoverSectionHeading("我的书源") { TextActionButton("管理 $sourceCount 个", onSources) }
    if (enabledCount == 0) {
        EmptyState(R.drawable.ic_design_source, "还没有启用的书源", "启用一个书源，开始寻找想读的书。") {
            SecondaryButton("去管理", onSources)
        }
    } else {
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().background(colors.surfaceVariant, sourceSummaryShape).padding(horizontal = 13.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DesignIcon(R.drawable.ic_design_source, tint = colors.primary)
                Text(enabledCount.toString(), style = SupportTextStyle.copy(fontWeight = FontWeight(650)), color = colors.primary)
                Text("个已启用", style = SupportTextStyle, color = colors.onSurfaceVariant)
            }
            TextActionButton("去搜书", onSearch)
        }
    }
}

@Composable
private fun SavedBookRow(book: Book, sourceName: String?, onClick: () -> Unit) {
    val source = sourceName?.takeIf { it.isNotBlank() } ?: book.sourceLabel.ifBlank { "已存书目" }
    val summary = listOf(book.author, source).filter { it.isNotBlank() }.joinToString(" · ")
    val count = book.tocCount.takeIf { it > 0 } ?: book.chapters.size
    val catalog = if (book.metadataOnly) "已收录目录" else "已收录 $count 个目录项"
    DiscoverResultRow(book, summary, detail = catalog, onClick = onClick)
}

@Composable
private fun DiscoverResultRow(book: Book, summary: String, detail: String? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book, Modifier.width(59.dp), aspectRatio = 59f / 86f)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(book.title, style = RowTitleStyle.copy(fontSize = 16.sp, lineHeight = 24.sp), color = colors.onSurface)
            Text(summary, style = CaptionStyle, color = colors.onSurfaceVariant)
            if (detail != null) Text(detail, style = CaptionStyle, color = colors.onSurfaceVariant)
        }
        DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(color = colors.outlineVariant)
}

@Composable
private fun DiscoverLocalImport(modifier: Modifier, onImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 76.dp).clip(localImportShape)
            .background(colors.surfaceVariant).border(1.dp, colors.outlineVariant, localImportShape)
            .clickable(role = Role.Button, onClick = onImport).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DesignIcon(R.drawable.ic_design_upload, tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("带上自己的书", style = RowTitleStyle.copy(lineHeight = 19.sp, fontWeight = FontWeight.Normal), color = colors.onSurface)
            Text("导入 TXT / EPUB，把喜欢的文字带在身边。", style = CaptionStyle.copy(lineHeight = 18.sp), color = colors.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.exploreResults(model: LibraryViewModel, onRemote: (SearchHit) -> Unit) {
    val hits = model.exploreHits
    if (!model.hasExploreSession) return
    item {
        Column(Modifier.padding(top = 20.dp)) {
            SectionTitle("发现结果", Modifier.semantics { heading() })
            ExplorePageControls(model)
            if (hits.isEmpty() && !model.busy) Text("暂无书目，可刷新或切换分类。", style = CaptionStyle)
        }
    }
    items(hits.distinctBy { it.sourceUrl to it.bookUrl }) { hit ->
        // 分类结果还不是本地书目，这里只借用书封所需的字段，打开仍走原来的在线预览。
        val cover = remember(hit) {
            Book(id = hit.bookUrl, title = hit.name, author = hit.author, coverStyle = hit.bookUrl.hashCode(), inShelf = false)
        }
        DiscoverResultRow(cover, "${hit.author} · ${hit.sourceName}") { onRemote(hit) }
    }
}

@Composable
private fun ExploreFilters(query: String, onQueryChange: (String) -> Unit, groups: List<String>, group: String, onGroupChange: (String) -> Unit) {
    Column(Modifier.padding(top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LabeledDesignField("查找分类来源", query, onQueryChange)
        if (groups.isNotEmpty()) {
            LazyRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("all") + groups.filterNot { it == "all" }) { label ->
                    DesignChip(if (label == "all") "全部分组" else label, group == label, { onGroupChange(label) })
                }
            }
        }
    }
}

@Composable
private fun ExploreSource(source: BookSource, model: LibraryViewModel) {
    var expanded by rememberSaveable(source.url) { mutableStateOf(false) }
    var values by remember(source.url) { mutableStateOf<Map<String, String>>(emptyMap()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DesignRow(R.drawable.ic_design_compass, source.name, source.group) { expanded = !expanded }
        if (!expanded) return@Column
        val kinds = remember(source.exploreUrl, source.url) { RuleEngine.exploreKinds(source.exploreUrl, source.url) }
        if (kinds.isEmpty()) Text("当前书源没有可用的分类。", style = CaptionStyle)
        kinds.forEach { kind ->
            when (kind.type) {
                "text" -> LabeledDesignField(kind.title, values[kind.title].orEmpty(), { values = values + (kind.title to it) })
                "select", "toggle" -> Row(
                    Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(kind.title, style = CaptionStyle)
                    kind.options.ifEmpty { listOf("开", "关") }.forEach { option ->
                        DesignChip(option, values[kind.title] == option, { values = values + (kind.title to option) })
                    }
                }
                else -> when {
                    kind.needsScript -> Text("${kind.title} · 此分类需要脚本", style = CaptionStyle)
                    kind.url != null -> TextActionButton(kind.title, onClick = {
                        // 只编码替换值，保留分类地址模板以及翻页占位符。
                        val filled = values.entries.fold(kind.url) { url, (key, value) ->
                            url.replace("{{$key}}", URLEncoder.encode(value, Charsets.UTF_8.name()))
                        }
                        model.openExplore(source, filled)
                    })
                    else -> Text(kind.title, style = CaptionStyle)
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
    val colors = MaterialTheme.colorScheme
    val design = MaterialTheme.designColors
    val gutter = pageGutter
    // 底色铺满滚动区，页脚可以完整滚到悬浮导航上方。
    LazyColumn(
        Modifier.fillMaxSize().background(colors.surfaceVariant),
        contentPadding = PaddingValues(start = gutter, top = 8.dp, end = gutter, bottom = bottom + 12.dp),
    ) {
        item {
            AppHeader { IconAction(R.drawable.ic_design_settings, "设置", colors.onSurfaceVariant, onSettings) }
            ShellPageHeading("我的阅读", "把喜欢的片刻，留在这里。")
            ProfileIdentity(file.profileName) { editingName = true }
            ProfileStats(file)
        }
        item {
            val bookmarks = file.notes.count { it.isBookmark }
            GroupCard {
                GroupRow(
                    R.drawable.ic_design_notes, "笔记与书签", "${file.notes.size - bookmarks} 条摘记 · $bookmarks 个书签",
                    showDivider = true, iconTint = design.notesAccent, iconBackground = design.notesAccentSoft, onClick = onNotes,
                )
                GroupRow(
                    R.drawable.ic_design_source, "书源管理", "${file.sources.size} 个书源 · ${file.sources.count { it.enabled }} 个已启用",
                    showDivider = true, onClick = onSources,
                )
                GroupRow(R.drawable.ic_design_clock, "阅读记录", "每一本都有自己的进度", onClick = onHistory)
            }
        }
        item {
            GroupCard(Modifier.padding(top = 18.dp)) {
                GroupRow(R.drawable.ic_design_type, "阅读设置", "字号、行距、翻页与背景", showDivider = true, onClick = onSettings)
                GroupRow(
                    R.drawable.ic_design_download, "离线内容", "查看已收录的正文",
                    showDivider = true, iconTint = design.offlineAccent, iconBackground = design.offlineAccentSoft, onClick = onOffline,
                )
                GroupRow(R.drawable.ic_design_archive, "备份与同步", "导出数据，或从备份恢复", showDivider = true, onClick = onBackup)
                GroupRow(R.drawable.ic_design_info, "帮助与关于", "手势、导入和数据说明", onClick = onAbout)
            }
        }
        item { ProfileFooter() }
    }
    if (editingName) ProfileNameSheet(file.profileName, onClose = { editingName = false }, onSave = onSaveName)
}

@Composable
private fun ProfileIdentity(name: String, onEdit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val narrow = LocalNarrowLayout.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "编辑昵称", onClick = onEdit)
            .padding(top = 10.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BrandMark(BrandMarkProfileSize, BrandMarkProfileRadius)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(name, color = colors.onSurface, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, lineHeight = 32.sp)
            Text(
                "今天的好心情，从一页书开始。",
                style = CaptionStyle.copy(fontSize = if (narrow) 11.sp else 12.sp, lineHeight = if (narrow) 20.sp else 22.sp),
                color = colors.onSurfaceVariant,
            )
        }
        DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(18.dp), tint = colors.onSurface)
    }
}

@Composable
private fun ProfileStats(file: LibraryFile) {
    val readingMinutes = remember(file.activities) { estimatedReadingMinutes(file.activities) }
    val gap = if (LocalNarrowLayout.current) 7.dp else 9.dp
    // 等宽等高的三张卡允许大字号下的标题换行。
    Row(
        Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 24.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        Stat("藏书", file.books.count { it.inShelf }.toLong())
        Stat("读完", file.books.count { it.finished }.toLong())
        Stat("阅读分钟", readingMinutes, highlighted = true)
    }
}

@Composable
private fun RowScope.Stat(label: String, value: Long, highlighted: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val border = if (highlighted) colors.primary.copy(alpha = 0.15f).compositeOver(colors.outlineVariant) else colors.outlineVariant
    Surface(
        modifier = Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {},
        shape = statShape,
        color = if (highlighted) colors.secondaryContainer else colors.surface,
        contentColor = if (highlighted) colors.primary else colors.onSurface,
        border = BorderStroke(1.dp, border),
    ) {
        Column(
            Modifier.padding(start = 4.dp, top = 18.dp, end = 4.dp, bottom = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.headlineMedium.copy(lineHeight = 32.sp, fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
            )
            Text(label, style = CaptionStyle.copy(lineHeight = 16.sp), color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ProfileFooter() {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("读一点，喜欢的。", color = secondary, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Text("只看书 · 清爽蓝", color = secondary, fontSize = 11.sp, letterSpacing = 1.sp, textAlign = TextAlign.Center)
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
            LabeledDesignField(
                label = "昵称",
                value = draft,
                // 按 Unicode 码点计数，避免把一个扩展汉字算作两个字符。
                onValueChange = { if (it.codePointCount(0, it.length) <= 20) draft = it },
                supportingText = if (trimmed.isEmpty()) "写一个你喜欢的名字吧。" else "只用于这个阅读空间。",
                isError = trimmed.isEmpty(),
            )
            PrimaryButton(
                "保存",
                onClick = {
                    onSave(trimmed)
                    onClose()
                },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 为共享输入框补上常显标签和错误说明，保留组件自身的输入与聚焦样式。 */
@Composable
private fun LabeledDesignField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    supportingText: String? = null,
    isError: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val errorBorder = if (isError) Modifier.border(1.dp, colors.error, RoundedCornerShape(FieldRadius)) else Modifier
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.clearAndSetSemantics {}, style = SupportTextStyle, color = colors.onSurface)
        DesignField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(errorBorder).semantics {
                contentDescription = label
                if (isError && supportingText != null) error(supportingText)
            },
        )
        if (supportingText != null) {
            Text(supportingText, style = CaptionStyle, color = if (isError) colors.error else colors.onSurfaceVariant)
        }
    }
}
