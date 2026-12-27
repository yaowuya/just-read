package app.justread.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
import app.justread.domain.Book
import app.justread.reader.localProgress
import app.justread.ui.theme.BadgeRadius
import app.justread.ui.theme.BodyTextStyle
import app.justread.ui.theme.BrandMarkHeaderRadius
import app.justread.ui.theme.BrandMarkHeaderSize
import app.justread.ui.theme.BrandMarkProfileSize
import app.justread.ui.theme.ButtonRadius
import app.justread.ui.theme.ButtonTextStyle
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.CardRadius
import app.justread.ui.theme.ChipRadius
import app.justread.ui.theme.CoverTone
import app.justread.ui.theme.FieldRadius
import app.justread.ui.theme.GroupRowMinHeight
import app.justread.ui.theme.GroupRowPadding
import app.justread.ui.theme.GroupTitleStyle
import app.justread.ui.theme.IconBlockRadius
import app.justread.ui.theme.IconBlockSize
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.MinTouchTarget
import app.justread.ui.theme.PageHeaderMinHeight
import app.justread.ui.theme.PageHeaderTitleStyle
import app.justread.ui.theme.RowTitleStyle
import app.justread.ui.theme.SearchFieldMinHeight
import app.justread.ui.theme.SearchFieldRadius
import app.justread.ui.theme.SegmentOptionRadius
import app.justread.ui.theme.SegmentRadius
import app.justread.ui.theme.SupportTextStyle
import app.justread.ui.theme.designColors
import java.util.Locale

// 分组卡阴影 `0 4px 18px #24486e04`、分段选中项阴影 `0 2px 7px #26476f0c`、品牌标记阴影 `0 2px 6px #238ae318`
// （个人页 `0 5px 15px #238ae321`）、toast 阴影 `0 8px 28px #0003`。这些颜色不随明暗变化。
// API 28 以下系统不支持阴影着色，会退回默认的深色阴影。
private val CardShadowColor = Color(0x0424486E)
private val CardShadowElevation = 4.dp
private val SegmentShadowColor = Color(0x0C26476F)
private val BrandShadowColor = Color(0x18238AE3)
private val BrandProfileShadowColor = Color(0x21238AE3)
private val ToastShadowColor = Color(0x33000000)

// 固定尺寸的形状提成顶层常量，组件重组时不必重新创建。
/** 书封圆角 `3px 6px 6px 3px`：书脊一侧更方。 */
private val coverShape = RoundedCornerShape(topStart = 3.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 6.dp)
private val cardShape = RoundedCornerShape(CardRadius)
private val iconBlockShape = RoundedCornerShape(IconBlockRadius)
private val buttonShape = RoundedCornerShape(ButtonRadius)
private val segmentShape = RoundedCornerShape(SegmentRadius)
private val segmentOptionShape = RoundedCornerShape(SegmentOptionRadius)
private val chipShape = RoundedCornerShape(ChipRadius)
private val fieldShape = RoundedCornerShape(FieldRadius)
private val searchFieldShape = RoundedCornerShape(SearchFieldRadius)
private val badgeShape = RoundedCornerShape(BadgeRadius)
private val toastShape = RoundedCornerShape(16.dp)

/** 设计里有专属书封色的样书：配色不在五种通用色里，图案用默认的同心圆。 */
private val SpecialCoverTones = mapOf(
    "zh_672340" to CoverTone(Color(0xFF304F79), Color(0xFFF1E6CC)),
    "zh_189169" to CoverTone(Color(0xFFC9E4F1), Color(0xFF33586F)),
)

/**
 * 书封 `.cover`：五种设计配色（蓝、粉、杏、绿、淡紫）、书脊线和装饰圆环；两本样书另有专属配色。
 *
 * 尺寸由调用方决定：宽度放在 [modifier] 里，比例用 [aspectRatio]（网格 2:2.95、续读卡 2:3、列表 58×85）。
 * 网络封面成功保存后使用缓存图片（入架时后台获取，也可手动刷新）。
 */
@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, aspectRatio: Float = 2f / 3f) {
    val coverTones = MaterialTheme.designColors.coverTones
    // 设计里按书给出配色；其余按 coverStyle 轮换，保证相邻书封颜色不同。
    val toneIndex = when (book.id) {
        "cihua" -> 0
        "dushu_honglou" -> 1
        "dushu_xiyou" -> 2
        "dushu_sanguo" -> 3
        "zh_957220" -> 4
        else -> book.coverStyle.mod(coverTones.size)
    }
    val special = SpecialCoverTones[book.id]
    val (paper, ink) = special ?: coverTones[toneIndex]
    // 图案跟着配色轮换；专属配色的两本用默认的同心圆。
    val artIndex = if (special == null) toneIndex else 0
    val context = LocalContext.current
    // 这里只读磁盘，不因列表滚动或重组发网；没有可用缓存时显示排版书封。
    if (book.remote && book.coverRevision != 0L) {
        val cover = androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, book.coverUrl, book.coverRevision) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val target = app.justread.data.coverFile(java.io.File(context.filesDir, "library"), book)
                try { target?.readFully()?.let { app.justread.data.decodeCover(it) } } catch (_: java.io.IOException) { null }
            }
        }.value
        if (cover != null) {
            androidx.compose.foundation.Image(cover.asImageBitmap(), null,
                modifier.aspectRatio(aspectRatio).clip(coverShape), contentScale = ContentScale.Crop)
            return
        }
    }
    val assets = context.assets
    val serif = remember(assets) { FontFamily(Font(path = "fonts/NotoSerifSC-Regular.otf", assetManager = assets)) }
    BoxWithConstraints(
        modifier.aspectRatio(aspectRatio)
            .clip(coverShape)
            .background(paper)
            .clearAndSetSemantics {},
    ) {
        val coverWidth = maxWidth.value
        val fullCover = coverWidth >= 68
        Canvas(Modifier.fillMaxSize()) {
            val faintInk = ink.copy(alpha = 0.14f)
            val unit = size.width / 100f
            drawLine(faintInk, Offset(5 * unit, 0f), Offset(5 * unit, size.height), strokeWidth = unit)
            when (artIndex) {
                1 -> {
                    val center = Offset(size.width - 25 * unit, size.height - 59 * unit)
                    rotate(-45f, pivot = center) {
                        repeat(2) { i ->
                            val y = center.y + (if (i == 0) -35 else 35) * unit
                            drawLine(faintInk, Offset(center.x - 80 * unit, y), Offset(center.x + 80 * unit, y), unit)
                            val inset = if (i == 0) 12 else 25
                            val radii = Offset((80 - inset) * unit, (34 - inset) * unit)
                            drawOval(faintInk, center - radii, Size(2 * radii.x, 2 * radii.y), style = Stroke(unit))
                        }
                    }
                }
                2 -> {
                    val center = Offset(size.width * .8f, size.height * .932f)
                    rotate(45f, pivot = center) {
                        repeat(3) { i ->
                            val side = size.width * (1.58f - i * .25f)
                            drawRect(faintInk, center - Offset(side / 2f, side / 2f), Size(side, side), style = Stroke(unit))
                        }
                    }
                }
                else -> {
                    val small = size.width < 80.dp.toPx()
                    val center = if (small) Offset(size.width * .87f, size.height * .92f)
                        else Offset(size.width - 17.5f * unit, size.height - 34.5f * unit)
                    repeat(3) { i ->
                        val radius = if (small) 63f - i * 17.5f else 57f - i * 12.5f
                        drawCircle(faintInk, radius * unit, center, style = Stroke(unit))
                    }
                }
            }
        }
        val verticalTitle = book.id == "dushu_honglou" && fullCover
        Column(Modifier.fillMaxSize().padding((coverWidth * .09f).dp)) {
            if (fullCover) {
                Text("ZHI KAN SHU / SELECTED", color = ink, fontSize = (coverWidth * .036f).sp,
                    lineHeight = 6.sp, letterSpacing = .46.sp, maxLines = 1, overflow = TextOverflow.Clip)
                Spacer(Modifier.height((coverWidth * if (verticalTitle) .07f else .09f).dp))
            }
            val titleSize = when {
                coverWidth in 68f..77f -> 15f
                coverWidth in 92f..103f && LocalNarrowLayout.current -> 18f
                coverWidth >= 92f -> 20f
                else -> (coverWidth * .206f).coerceIn(9f, 19f)
            }
            val title = if (verticalTitle) book.title.toList().joinToString("\n") else book.title
            Text(
                title,
                Modifier.align(if (verticalTitle) Alignment.End else Alignment.Start),
                fontFamily = serif, color = ink, fontSize = titleSize.sp, lineHeight = (titleSize * if (verticalTitle) 1.15f else 1.3f).sp,
                letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold,
                maxLines = if (verticalTitle) 3 else 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height((coverWidth * if (verticalTitle) .05f else .06f).dp))
            Text(book.author, color = ink, fontSize = (coverWidth * .069f).coerceIn(5f, 9f).sp,
                lineHeight = 10.sp, letterSpacing = .4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            if (fullCover) Text("LITERATURE / 阅读", color = ink, fontSize = (coverWidth * .036f).sp,
                lineHeight = 6.sp, letterSpacing = .45.sp, maxLines = 1)
        }
    }
}

fun progressInBook(book: Book): Float {
    if (book.finished) return 1f
    val chapter = book.chapters.getOrNull(book.chapterIndex) ?: return 0f
    val withinChapter = book.chapterFraction ?: (book.paragraphIndex.toFloat() / chapter.paragraphCount.coerceAtLeast(1))
    book.localProgress(book.chapterIndex, withinChapter)?.let { return it }
    val catalogCount = book.tocCount.takeIf { it > 0 } ?: book.chapters.size.coerceAtLeast(1)
    return ((book.chapterIndex + withinChapter.coerceIn(0f, 1f)) / catalogCount).coerceIn(0f, 1f)
}

/** 续读卡可直接复用进度条的数值，避免为文字再扫描一次目录。 */
fun shelfStatus(book: Book, progress: Float? = null): String = when {
    book.metadataOnly -> "已收录目录"
    book.finished -> "已读完"
    book.lastOpenedAt == null -> "还未开始"
    else -> "已读 ${String.format(Locale.ROOT, "%.1f", (progress ?: progressInBook(book)) * 100)}%"
}

/** 书架列表行（`.as-list .book-card`）：58×85 书封、书名、作者、阅读状态和箭头。 */
@Composable
fun BookRow(book: Book, onClick: () -> Unit) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book, Modifier.width(58.dp), aspectRatio = 58f / 85f)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(book.title, style = RowTitleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(book.author, style = CaptionStyle, color = secondary)
            Text(shelfStatus(book), style = CaptionStyle, color = secondary)
        }
        DesignIcon(R.drawable.ic_design_chevron_right, Modifier.size(16.dp), tint = secondary.copy(alpha = 0.65f))
    }
}

/**
 * 设计图标（`.icon-button`、`.row` 等处的线性图标）：24 单位视框、1.7 描边。
 * 不传 [modifier] 时显示设计默认的 22dp；传了 [modifier] 就完全按调用方的尺寸显示
 * （没给尺寸时是图标自身的 24dp）。[label] 非空时作为无障碍描述。
 */
@Composable
fun DesignIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, label: String? = null, tint: Color = MaterialTheme.colorScheme.onSurface) {
    // 图标 drawable 的固有尺寸是 24dp，只抬下限拦不住它，所以不传 modifier 时显式给 22dp。
    val sizing = if (modifier === Modifier) Modifier.size(22.dp) else modifier
    Icon(painterResource(icon), label, sizing, tint = tint)
}

/**
 * 图标按钮 `.icon-button`：44×44dp、圆形点击区，图标用正文色。
 * 不用 Material 3 的 IconButton：它会把点击区撑到 48×48dp（最小交互尺寸），比设计大 4dp。
 */
@Composable
fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    IconAction(icon, label, MaterialTheme.colorScheme.onSurface, onClick)
}

/** 同 [IconAction]，图标用 [tint]（弹层关闭按钮传次级色）。单独重载是为了让原有调用的尾随 lambda 仍然绑定到点击事件。 */
@Composable
fun IconAction(@DrawableRes icon: Int, label: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(MinTouchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        DesignIcon(icon, label = label, tint = tint)
    }
}

/** 页面头 `.page-header`：最小高 62dp、底部 1dp 边线、标题 19sp/650、返回图标按钮；[actions] 在标题右侧，各项间距 8dp。 */
@Composable
fun TaskHeading(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = PageHeaderMinHeight).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconAction(R.drawable.ic_design_back, "返回", onBack)
            Text(title, Modifier.weight(1f), style = PageHeaderTitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            actions()
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** 分组标题 `.section-head h2`：17sp/650。 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = GroupTitleStyle)
}

/** 分组卡 `.group-card` 的外观：panel 底、1dp 边线、圆角 20dp、轻阴影。 */
@Composable
internal fun GroupCardSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier.fillMaxWidth().shadow(CardShadowElevation, cardShape, ambientColor = CardShadowColor, spotColor = CardShadowColor),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        content = content,
    )
}

/** 分组卡 `.group-card`；内边距由调用方给定。 */
@Composable
fun QuietCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    GroupCardSurface(modifier, content)
}

/**
 * 分组行 `.row` 的骨架，[GroupRow]、[DesignRow] 与任务页的 TaskRow 共用；行底分隔线只在 [showDivider] 为真时画。
 *
 * [inGroupCard] 为真（默认）时是分组卡里的行：首个图标放在 36dp 图标块里（[iconBackground] 底、图标用 [iconTint]），
 * 左右内边距 15dp、行内间距 13dp，分隔线左右各内缩 15dp，与 `.group-card` 的内边距对齐。
 * 为假时是分组卡外的独立行：图标直接显示（用 [iconTint]），左右不加内边距，行内间距 12dp，分隔线通栏。
 * 标题 15sp/550，摘要 12sp 次级色；可点击且没有自定义尾部时显示 16dp 的次级色箭头（约 65% 不透明度）。
 */
@Composable
internal fun GroupRowContent(
    leading: @Composable (tint: Color) -> Unit,
    title: String,
    summary: String?,
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    showDivider: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBackground: Color = MaterialTheme.designColors.tint,
    inGroupCard: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val horizontalPadding = if (inGroupCard) GroupRowPadding else 0.dp
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (onClick != null && enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .heightIn(min = GroupRowMinHeight)
                .padding(horizontal = horizontalPadding, vertical = GroupRowPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (inGroupCard) 13.dp else 12.dp),
        ) {
            if (inGroupCard) {
                Box(Modifier.size(IconBlockSize).background(iconBackground, iconBlockShape), contentAlignment = Alignment.Center) {
                    leading(iconTint)
                }
            } else {
                leading(iconTint)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = RowTitleStyle, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
                if (!summary.isNullOrBlank()) Text(summary, style = CaptionStyle, color = colors.onSurfaceVariant)
            }
            when {
                trailing != null -> trailing()
                onClick != null -> DesignIcon(
                    R.drawable.ic_design_chevron_right,
                    Modifier.size(16.dp),
                    tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                )
            }
        }
        if (showDivider) HorizontalDivider(Modifier.padding(horizontal = horizontalPadding), color = colors.outlineVariant)
    }
}

/**
 * 分组行 `.row`：图标块 + 标题 + 摘要 + 箭头，放在分组卡里。
 *
 * [showDivider] 为真时在行底画左右各内缩 15dp 的 1dp 边线，最后一行传 false；[iconTint] 与 [iconBackground] 用于
 * 「笔记与书签」「离线内容」这类带辅助强调色的入口；[trailing] 给出时不再显示箭头。
 */
@Composable
fun GroupRow(
    @DrawableRes icon: Int,
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    showDivider: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBackground: Color = MaterialTheme.designColors.tint,
    onClick: (() -> Unit)? = null,
) {
    GroupRowContent(
        leading = { tint -> DesignIcon(icon, Modifier.size(20.dp), tint = tint) },
        title = title,
        summary = summary,
        onClick = onClick,
        enabled = enabled,
        trailing = trailing,
        showDivider = showDivider,
        iconTint = iconTint,
        iconBackground = iconBackground,
    )
}

/** 独立行 `.row`（不在分组卡里）：22dp 正文色图标、间距 12dp、标题 15sp/550、摘要 12sp；行底分隔线由调用方自己画。 */
@Composable
fun DesignRow(@DrawableRes icon: Int, title: String, summary: String, onClick: () -> Unit) {
    GroupRowContent(
        leading = { tint -> DesignIcon(icon, tint = tint) },
        title = title,
        summary = summary,
        onClick = onClick,
        iconTint = MaterialTheme.colorScheme.onSurface,
        inGroupCard = false,
    )
}

/** `.primary` / `.secondary` 的默认内边距：10×19dp。 */
private val ButtonContentPadding = PaddingValues(horizontal = 19.dp, vertical = 10.dp)

/**
 * `.primary` / `.secondary` / `.danger-fill` 的公共外形：内容内边距 10×19dp、圆角 15dp；
 * Material Surface 会把可点击区域补到 48dp 的平台最小交互高度。禁用时整体 45% 不透明度且不带阴影。
 * 阴影颜色由调用方给定：Modifier.shadow 的默认色是黑色，这里必须显式传设计的颜色与透明度。
 */
@Composable
private fun DesignButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    background: Color,
    foreground: Color,
    shadowColor: Color,
    textStyle: TextStyle,
    contentPadding: PaddingValues,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                // 透明阴影色在 API 26–27 不会被 RenderNode 着色，直接调用会退化成默认深色投影。
                if (enabled && shadowColor.alpha > 0f) {
                    Modifier.shadow(CardShadowElevation, buttonShape, ambientColor = shadowColor, spotColor = shadowColor)
                } else Modifier
            ),
        shape = buttonShape,
        color = background,
        contentColor = foreground,
    ) {
        Box(Modifier.padding(contentPadding), contentAlignment = Alignment.Center) {
            Text(label, style = textStyle, textAlign = TextAlign.Center)
        }
    }
}

/**
 * 主按钮 `.primary`：action 底、action-text 字，带轻阴影。
 * [textStyle] 与 [contentPadding] 默认是按钮本身的设计值（14sp/600、10×19dp），底栏等场景按 `.sticky-actions>*` 覆盖。
 */
@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = ButtonTextStyle,
    contentPadding: PaddingValues = ButtonContentPadding,
) {
    val colors = MaterialTheme.colorScheme
    DesignButton(label, onClick, modifier, enabled, colors.primary, colors.onPrimary, colors.primary.copy(alpha = 0.09f), textStyle, contentPadding)
}

/**
 * 次按钮 `.secondary`：selected 底、action 字。
 * [textStyle] 与 [contentPadding] 的含义同 [PrimaryButton]。
 */
@Composable
fun SecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = ButtonTextStyle,
    contentPadding: PaddingValues = ButtonContentPadding,
) {
    val colors = MaterialTheme.colorScheme
    DesignButton(label, onClick, modifier, enabled, colors.secondaryContainer, colors.primary, Color.Transparent, textStyle, contentPadding)
}

/** 危险实心按钮 `.danger-fill`：#BD3D4C 底、白字，明暗一致。 */
@Composable
fun DangerButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val design = MaterialTheme.designColors
    DesignButton(label, onClick, modifier, enabled, design.dangerFill, design.dangerFillText, Color.Transparent, ButtonTextStyle, ButtonContentPadding)
}

/** 文字按钮 `.text-button`：无底、action 字、13sp/500；[danger] 为真时换成危险色。 */
@Composable
fun TextActionButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = MinTouchTarget).alpha(if (enabled) 1f else 0.45f),
        color = Color.Transparent,
        contentColor = if (danger) colors.error else colors.primary,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(label, style = SupportTextStyle.copy(fontWeight = FontWeight.Medium))
        }
    }
}

/**
 * 分段选择 `.segment`：外框 panel-soft、圆角 14dp、内边距 5dp；选项圆角 10dp、最小高 44dp。
 * 选中项 panel 底、action 字、加粗并带轻阴影，未选项次级字。
 */
@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .background(colors.surfaceVariant, segmentShape)
            .padding(5.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                Modifier.weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .shadow(if (active) 2.dp else 0.dp, segmentOptionShape, ambientColor = SegmentShadowColor, spotColor = SegmentShadowColor)
                    .background(if (active) colors.surface else Color.Transparent, segmentOptionShape)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(option) })
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    color = if (active) colors.primary else colors.onSurfaceVariant,
                    style = SupportTextStyle.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 筛选胶囊 `.chip`：最小高 44dp、圆角 23dp、13sp；未选 panel-soft 底次级字，
 * 选中 selected 底、action 字、加粗并带 20% action 的边线，选中状态不只靠颜色区分。
 */
@Composable
fun DesignChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .heightIn(min = MinTouchTarget)
            .defaultMinSize(minWidth = MinTouchTarget)
            .background(if (selected) colors.secondaryContainer else colors.surfaceVariant, chipShape)
            .border(1.dp, if (selected) colors.primary.copy(alpha = 0.2f) else Color.Transparent, chipShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            style = SupportTextStyle.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            maxLines = 1,
        )
    }
}

// fp-debt: 输入框沿用 BasicTextField(value, onValueChange) 这个已弃用的重载，它与全项目用 String 保存文本状态的写法一致。
// 上限：当前 Compose BOM 仍提供该重载；触发：该重载被移除，或需要输入过滤与格式化；升级：改用 TextFieldState 重载，由调用方持有状态。
/**
 * 输入框 `.field`：panel-soft 底、1dp 边线、圆角 13dp、16sp，占位文字次级色。
 * 聚焦时边线换成 action 色，并在框内加 3dp 的 12% action 光圈。
 * 多行输入要同时传 singleLine = false：singleLine 为真时 minLines 不生效。
 */
@Composable
fun DesignField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .background(colors.surfaceVariant, fieldShape)
            .border(3.dp, if (focused) colors.primary.copy(alpha = 0.12f) else Color.Transparent, fieldShape)
            .border(1.dp, if (focused) colors.primary else colors.outlineVariant, fieldShape)
            .padding(12.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        singleLine = singleLine,
        minLines = minLines,
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interaction,
        decorationBox = { inner ->
            Box {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
                inner()
            }
        },
    )
}

/**
 * 搜索框 `.search-field`：圆角 16dp、最小高 48dp、panel-soft 底、1dp 边线、14sp，占满可用宽度；
 * 前置搜索图标，有内容时显示 44dp 的清除按钮。聚焦时边线换成 action 色，并在框外 2dp 处画 2dp 的 action 轮廓
 * （`.search-field:focus-within`）；轮廓画在组件边界之外，不占布局空间。
 * 同 DesignField 的 fp-debt：沿用已弃用的 BasicTextField 重载。
 */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier.drawWithContent {
            drawContent()
            if (focused) {
                // 轮廓中心在边界外 3dp（2dp 间隙 + 半条 2dp 线），圆角随之加大，与边线同心。
                val offset = 3.dp.toPx()
                drawOutline(
                    Outline.Rounded(RoundRect(-offset, -offset, size.width + offset, size.height + offset, CornerRadius(SearchFieldRadius.toPx() + offset))),
                    colors.primary,
                    style = Stroke(2.dp.toPx()),
                )
            }
        },
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = SearchFieldMinHeight)
                .background(colors.surfaceVariant, searchFieldShape)
                .border(1.dp, if (focused) colors.primary else colors.outlineVariant, searchFieldShape),
            textStyle = BodyTextStyle.copy(color = colors.onSurface),
            singleLine = true,
            cursorBrush = SolidColor(colors.primary),
            interactionSource = interaction,
            decorationBox = { inner ->
                Row(
                    Modifier.heightIn(min = SearchFieldMinHeight).padding(start = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesignIcon(R.drawable.ic_design_search, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    Box(Modifier.weight(1f).padding(vertical = 9.dp)) {
                        if (value.isEmpty()) Text(placeholder, style = BodyTextStyle, color = colors.onSurfaceVariant)
                        inner()
                    }
                    if (value.isNotEmpty()) {
                        IconAction(R.drawable.ic_design_close, "清除搜索", colors.onSurfaceVariant) { onValueChange("") }
                    }
                }
            },
        )
    }
}

/** 徽标 `.badge`：11sp、selected 底、action 字、圆角 7dp。 */
@Composable
fun DesignBadge(text: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.background(colors.secondaryContainer, badgeShape).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(text, color = colors.primary, style = CaptionStyle.copy(fontSize = 11.sp, lineHeight = 17.sp))
    }
}

/**
 * toast `.toast`：#20334E 底、#F4F8FF 字、圆角 16dp、12sp。
 * [actionLabel] 与 [onAction] 同时给出时显示带下划线的文字操作，[onDismiss] 给出时显示关闭按钮。
 * 按钮版面占 36dp，命中区是 44×44dp。
 */
@Composable
fun DesignToast(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val design = MaterialTheme.designColors
    Row(
        modifier
            .fillMaxWidth()
            .shadow(8.dp, toastShape, ambientColor = ToastShadowColor, spotColor = ToastShadowColor)
            .background(design.toast, toastShape)
            .padding(start = 15.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(message, Modifier.weight(1f), color = design.toastText, style = CaptionStyle)
        if (actionLabel != null && onAction != null) {
            ToastButton(onAction) {
                Text(
                    actionLabel,
                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    color = design.toastText,
                    style = CaptionStyle.copy(textDecoration = TextDecoration.Underline),
                    maxLines = 1,
                )
            }
        }
        if (onDismiss != null) {
            ToastButton(onDismiss) {
                DesignIcon(R.drawable.ic_design_close, Modifier.size(16.dp), "关闭提示", design.toastText)
            }
        }
    }
}

/**
 * toast 里的按钮：版面占 36dp（`.toast button`），命中区向外扩到 44×44dp（设计要求实际按钮不小于 44×44）。
 * 命中区溢出到 toast 自身的上下内边距里，不撑高 toast。
 */
@Composable
private fun ToastButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.height(36.dp).widthIn(min = 36.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(MinTouchTarget).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * 品牌标记：圆角裁切的品牌方图（`R.mipmap.ic_brand`）。
 * 页头用默认值 28dp / 圆角 9dp，个人页传 60dp / 圆角 19dp（阴影随尺寸取个人页的设计值）。
 * 默认是装饰性的、不朗读；旁边没有「只看书」文字时由调用方传 [contentDescription]。
 */
@Composable
fun BrandMark(
    size: Dp = BrandMarkHeaderSize,
    cornerRadius: Dp = BrandMarkHeaderRadius,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val profile = size >= BrandMarkProfileSize
    val shadowColor = if (profile) BrandProfileShadowColor else BrandShadowColor
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Image(
        painter = painterResource(R.mipmap.ic_brand),
        contentDescription = contentDescription,
        modifier = modifier.size(size).shadow(if (profile) 5.dp else 2.dp, shape, ambientColor = shadowColor, spotColor = shadowColor).clip(shape),
        contentScale = ContentScale.Crop,
    )
}
