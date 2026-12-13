package app.justread.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 主题、形状与字号的事实源是设计包 1.4.0 的 src/base.css（`.phone` 与 `html[data-theme=dark] .phone`）。
 * 色值逐字取自该文件，并由 ThemeTokensTest 逐项钉住。
 */

// ---- 尺寸与形状（单位与 CSS px 一一对应为 dp） ----

/** 主界面（书架、发现、我的）滚动区 `.app-scroll` 的左右留白：常规 22（视口 480 以下），窄屏见 [NarrowPageGutter]。 */
val PageGutter = 22.dp

/** 窄屏（宽度 ≤ [NarrowBreakpoint]）主界面左右留白。 */
val NarrowPageGutter = 18.dp

/** 任务页主体 `.body-scroll` 的左右留白：常规 20（视口 480 以下），窄屏 17。 */
val BodyGutter = 20.dp
val NarrowBodyGutter = 17.dp

/** 分组卡 `.group-card` 的圆角。 */
val CardRadius = 20.dp

/** 宽屏断点：达到后主界面改用侧栏导航。 */
val WideBreakpoint = 760.dp

/** 窄屏断点：设计在 370px 以下改用窄屏数值。 */
val NarrowBreakpoint = 370.dp

/** 最小触控尺寸（`.icon-button`、按钮、胶囊、分段选项的最小高度）。 */
val MinTouchTarget = 44.dp

val ButtonRadius = 15.dp
val ChipRadius = 23.dp
val SegmentRadius = 14.dp
val SegmentOptionRadius = 10.dp
val FieldRadius = 13.dp
val SearchFieldRadius = 16.dp
val SearchFieldMinHeight = 48.dp

/** 书源卡与笔记卡的圆角（约 17）。 */
val SourceCardRadius = 17.dp
val ContinueCardRadius = 23.dp
val BottomNavRadius = 30.dp
val BottomNavItemRadius = 24.dp

/** 底部弹层 `.sheet` 的顶部圆角。 */
val SheetRadius = 27.dp

/** 分组行首个图标的图标块：36dp、圆角 11dp。 */
val IconBlockSize = 36.dp
val IconBlockRadius = 11.dp

val BadgeRadius = 7.dp

/** 空状态 `.empty-icon`：66dp、圆角 21dp。 */
val EmptyIconBlockSize = 66.dp
val EmptyIconBlockRadius = 21.dp

/** 分组行 `.row`：最小高 66dp、上下内边距 15dp；15dp 同时是分组卡的左右内边距。 */
val GroupRowMinHeight = 66.dp
val GroupRowPadding = 15.dp

/** 页面头 `.page-header` 的最小高度。 */
val PageHeaderMinHeight = 62.dp

/** 品牌标记：页头 28dp / 圆角 9dp，个人页 60dp / 圆角 19dp。 */
val BrandMarkHeaderSize = 28.dp
val BrandMarkHeaderRadius = 9.dp
val BrandMarkProfileSize = 60.dp
val BrandMarkProfileRadius = 19.dp

val LocalNightAppearance = staticCompositionLocalOf { false }

/**
 * 根节点宽度是否 ≤ [NarrowBreakpoint]。由 JustReadRoot 按窗口宽度提供，
 * 页边距、书封网格、底部导航和弹层控件据此选择窄屏数值。
 *
 * 值来自布局约束，旋转或分屏会改变它，所以用动态局部（compositionLocalOf）：值一变，读取它的组件就重组。
 */
val LocalNarrowLayout = compositionLocalOf { false }

/** 当前主界面左右留白：[NarrowPageGutter] 或 [PageGutter]。 */
val pageGutter: Dp
    @Composable get() = if (LocalNarrowLayout.current) NarrowPageGutter else PageGutter

/** 当前任务页主体左右留白：[NarrowBodyGutter] 或 [BodyGutter]。 */
val bodyGutter: Dp
    @Composable get() = if (LocalNarrowLayout.current) NarrowBodyGutter else BodyGutter

// ---- 扩展颜色 ----

/** 一套书封配色：底色与字色。 */
@Immutable
data class CoverTone(val paper: Color, val ink: Color)

/**
 * 设计里有、但没有对应 Material 3 角色的颜色。取值随明暗切换，由 [LocalDesignColors] 提供。
 *
 * Material 3 角色只覆盖背景、卡片、次级底层、正文、次级文字、边线、主操作、选中底和危险；
 * 其余随明暗切换的语义都放在这里，组件直接按设计选择器取用，不从角色里借。
 * 不随明暗变化的固定色（如阴影色）留在组件里。
 */
@Immutable
data class DesignColors(
    /** 成功状态（`.sources-status.good`）。 */
    val success: Color,
    /** 图标块与空状态图标块的浅底。 */
    val tint: Color,
    /** 品牌强调色，只用于强调，不作按钮文字。 */
    val brand: Color,
    /** 发现页导入卡渐变（`.import-feature`，120°），白天 #1769D8→#176FD6，夜晚 #214A80→#245D9B。 */
    val importGradient: List<Color>,
    /** 导入卡上的按钮底色（`.dark-button`）。 */
    val importButton: Color,
    /** 导入卡上的按钮文字。 */
    val importButtonText: Color,
    /** 续读卡渐变（`.continue`）：tint → selected。 */
    val continueGradient: List<Color>,
    /** 弹层遮罩（`.scrim`）：#142339 约 40% 透明度。 */
    val scrim: Color,
    /** toast 底色。 */
    val toast: Color,
    /** toast 文字。 */
    val toastText: Color,
    /** 危险实心按钮底色（`.danger-fill`），不随明暗变化。 */
    val dangerFill: Color,
    /** 危险实心按钮文字。 */
    val dangerFillText: Color,
    /** 我的页「笔记与书签」图标强调色。 */
    val notesAccent: Color,
    /** 「笔记与书签」图标块底色：#8E6DE8 与面板色 12% 混合。 */
    val notesAccentSoft: Color,
    /** 我的页「离线内容」图标强调色。 */
    val offlineAccent: Color,
    /** 「离线内容」图标块底色：#2C9D87 与面板色 12% 混合。 */
    val offlineAccentSoft: Color,
    /** 书封配色：蓝、粉、杏、绿、淡紫，明暗共用。 */
    val coverTones: List<CoverTone>,
)

/**
 * 按 CSS `color-mix(in srgb, tint N%, base)` 在 sRGB 通道上混合，并取整到 8 位。
 * 设计里的容器底色都是这样算出来的，必须与浏览器结果逐位一致，所以不用 Oklab 插值。
 * 结果按 0xAARRGGBB 传入 Long 重载；ULong 重载接收的是 64 位打包格式，传入同样的数值会得到错误的颜色。
 */
private fun mixSrgb(base: Color, tint: Color, tintAmount: Float): Color {
    fun channel(baseValue: Float, tintValue: Float): Int =
        ((baseValue + (tintValue - baseValue) * tintAmount) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val red = channel(base.red, tint.red)
    val green = channel(base.green, tint.green)
    val blue = channel(base.blue, tint.blue)
    return Color(0xFF000000L or (red.toLong() shl 16) or (green.toLong() shl 8) or blue.toLong())
}

private val DesignCoverTones = listOf(
    CoverTone(Color(0xFFDCEAF8), Color(0xFF244C78)),
    CoverTone(Color(0xFFEEC8CE), Color(0xFF783E51)),
    CoverTone(Color(0xFFF5D9A6), Color(0xFF6D4B25)),
    CoverTone(Color(0xFFCBDED2), Color(0xFF355B49)),
    CoverTone(Color(0xFFD9D1EE), Color(0xFF5A467B)),
)

/** 白天扩展颜色。 */
internal val LightDesignColors = DesignColors(
    success = Color(0xFF208260),
    tint = Color(0xFFEDF5FF),
    brand = Color(0xFF279DF4),
    importGradient = listOf(Color(0xFF1769D8), Color(0xFF176FD6)),
    importButton = Color(0xFFFFFFFF),
    importButtonText = Color(0xFF1761C4),
    continueGradient = listOf(Color(0xFFEDF5FF), Color(0xFFEAF3FF)),
    scrim = Color(0x66142339),
    toast = Color(0xFF20334E),
    toastText = Color(0xFFF4F8FF),
    dangerFill = Color(0xFFBD3D4C),
    dangerFillText = Color(0xFFFFFFFF),
    notesAccent = Color(0xFF7860BE),
    notesAccentSoft = mixSrgb(Color(0xFFFFFFFF), Color(0xFF8E6DE8), 0.12f),
    offlineAccent = Color(0xFF258474),
    offlineAccentSoft = mixSrgb(Color(0xFFFFFFFF), Color(0xFF2C9D87), 0.12f),
    coverTones = DesignCoverTones,
)

/** 夜晚扩展颜色。 */
internal val DarkDesignColors = DesignColors(
    success = Color(0xFF76D8B2),
    tint = Color(0xFF1B304A),
    brand = Color(0xFF67B9FF),
    importGradient = listOf(Color(0xFF214A80), Color(0xFF245D9B)),
    importButton = Color(0xFFEAF3FF),
    importButtonText = Color(0xFF17497F),
    continueGradient = listOf(Color(0xFF1B304A), Color(0xFF263F60)),
    scrim = Color(0x66142339),
    toast = Color(0xFF20334E),
    toastText = Color(0xFFF4F8FF),
    dangerFill = Color(0xFFBD3D4C),
    dangerFillText = Color(0xFFFFFFFF),
    notesAccent = Color(0xFFC2B1F2),
    notesAccentSoft = mixSrgb(Color(0xFF1C2738), Color(0xFF8E6DE8), 0.12f),
    offlineAccent = Color(0xFF88D9C7),
    offlineAccentSoft = mixSrgb(Color(0xFF1C2738), Color(0xFF2C9D87), 0.12f),
    coverTones = DesignCoverTones,
)

val LocalDesignColors = staticCompositionLocalOf { LightDesignColors }

/** 当前外观下的扩展颜色，等价于 `LocalDesignColors.current`。 */
val MaterialTheme.designColors: DesignColors
    @Composable @ReadOnlyComposable get() = LocalDesignColors.current

// ---- Material 3 配色 ----

/**
 * 白天配色。所有角色都显式给出：漏掉的角色会落回 Material 3 默认紫色。
 * 设计里没有对应物的角色（第三色、固定色）并入主操作色族，轮廓色用次级文字以保证 3:1 的边界对比度。
 * surfaceTint 与 surface 同色，抬升表面保持原色（Material 3 会按 surfaceTint 给抬升表面染色，
 * 置为透明反而会把它压暗）；inverseSurface 用 toast 色。
 */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF1769DB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEAF3FF),
    onPrimaryContainer = Color(0xFF1769DB),
    inversePrimary = Color(0xFF279DF4),
    secondary = Color(0xFF606E84),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEAF3FF),
    onSecondaryContainer = Color(0xFF1769DB),
    tertiary = Color(0xFF1769DB),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEAF3FF),
    onTertiaryContainer = Color(0xFF1769DB),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF19243A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF19243A),
    surfaceVariant = Color(0xFFF1F5FA),
    onSurfaceVariant = Color(0xFF606E84),
    surfaceTint = Color(0xFFFFFFFF),
    inverseSurface = Color(0xFF20334E),
    inverseOnSurface = Color(0xFFF4F8FF),
    error = Color(0xFFC44654),
    onError = Color(0xFFFFFFFF),
    errorContainer = mixSrgb(Color(0xFFFFFFFF), Color(0xFFC44654), 0.08f),
    onErrorContainer = Color(0xFFC44654),
    outline = Color(0xFF606E84),
    outlineVariant = Color(0xFFE5EBF3),
    scrim = Color(0x66142339),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFF1F5FA),
    primaryFixed = Color(0xFF1769DB),
    primaryFixedDim = Color(0xFF1769DB),
    onPrimaryFixed = Color(0xFFFFFFFF),
    onPrimaryFixedVariant = Color(0xFFFFFFFF),
    secondaryFixed = Color(0xFF606E84),
    secondaryFixedDim = Color(0xFF606E84),
    onSecondaryFixed = Color(0xFFFFFFFF),
    onSecondaryFixedVariant = Color(0xFFFFFFFF),
    tertiaryFixed = Color(0xFF1769DB),
    tertiaryFixedDim = Color(0xFF1769DB),
    onTertiaryFixed = Color(0xFFFFFFFF),
    onTertiaryFixedVariant = Color(0xFFFFFFFF),
)

/** 夜晚配色，映射规则与 [LightColors] 相同。 */
internal val DarkColors = darkColorScheme(
    primary = Color(0xFF79B8FF),
    onPrimary = Color(0xFF102340),
    primaryContainer = Color(0xFF263F60),
    onPrimaryContainer = Color(0xFF79B8FF),
    inversePrimary = Color(0xFF67B9FF),
    secondary = Color(0xFFADBBD0),
    onSecondary = Color(0xFF102340),
    secondaryContainer = Color(0xFF263F60),
    onSecondaryContainer = Color(0xFF79B8FF),
    tertiary = Color(0xFF79B8FF),
    onTertiary = Color(0xFF102340),
    tertiaryContainer = Color(0xFF263F60),
    onTertiaryContainer = Color(0xFF79B8FF),
    background = Color(0xFF131B28),
    onBackground = Color(0xFFEDF3FC),
    surface = Color(0xFF1C2738),
    onSurface = Color(0xFFEDF3FC),
    surfaceVariant = Color(0xFF253247),
    onSurfaceVariant = Color(0xFFADBBD0),
    surfaceTint = Color(0xFF1C2738),
    inverseSurface = Color(0xFF20334E),
    inverseOnSurface = Color(0xFFF4F8FF),
    error = Color(0xFFFF9CA9),
    onError = Color(0xFF102340),
    errorContainer = mixSrgb(Color(0xFF1C2738), Color(0xFFFF9CA9), 0.08f),
    onErrorContainer = Color(0xFFFF9CA9),
    outline = Color(0xFFADBBD0),
    outlineVariant = Color(0xFF344258),
    scrim = Color(0x66142339),
    surfaceBright = Color(0xFF1C2738),
    surfaceDim = Color(0xFF131B28),
    surfaceContainerLowest = Color(0xFF131B28),
    surfaceContainerLow = Color(0xFF1C2738),
    surfaceContainer = Color(0xFF1C2738),
    surfaceContainerHigh = Color(0xFF1C2738),
    surfaceContainerHighest = Color(0xFF253247),
    primaryFixed = Color(0xFF79B8FF),
    primaryFixedDim = Color(0xFF79B8FF),
    onPrimaryFixed = Color(0xFF102340),
    onPrimaryFixedVariant = Color(0xFF102340),
    secondaryFixed = Color(0xFFADBBD0),
    secondaryFixedDim = Color(0xFFADBBD0),
    onSecondaryFixed = Color(0xFF102340),
    onSecondaryFixedVariant = Color(0xFF102340),
    tertiaryFixed = Color(0xFF79B8FF),
    tertiaryFixedDim = Color(0xFF79B8FF),
    onTertiaryFixed = Color(0xFF102340),
    onTertiaryFixedVariant = Color(0xFF102340),
)

// ---- 字号 ----

/** 页面大标题 `.page-heading h1`：32sp/740。 */
val PageTitleStyle = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight(740), letterSpacing = (-0.8).sp)

/** 窄屏页面大标题：30sp。 */
val NarrowPageTitleStyle = PageTitleStyle.copy(fontSize = 30.sp, lineHeight = 36.sp)

/** 页面头标题 `.page-header h1`：19sp/650。 */
val PageHeaderTitleStyle = TextStyle(fontSize = 19.sp, lineHeight = 27.sp, fontWeight = FontWeight(650))

/** 弹层标题 `.sheet-head h2`：20sp/650。 */
val SheetTitleStyle = TextStyle(fontSize = 20.sp, lineHeight = 29.sp, fontWeight = FontWeight(650), letterSpacing = 0.3.sp)

/** 分组标题 `.section-head h2`：17sp/650。 */
val GroupTitleStyle = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight(650), letterSpacing = (-0.2).sp)

/** 行标题 `.row-copy strong`：15sp/550。 */
val RowTitleStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight(550))

/** 正文 14sp。 */
val BodyTextStyle = TextStyle(fontSize = 14.sp, lineHeight = 22.sp)

/** 辅助说明 13sp（提示条、空状态说明、分段选项）。 */
val SupportTextStyle = TextStyle(fontSize = 13.sp, lineHeight = 24.sp)

/** 摘要与标注 12sp。 */
val CaptionStyle = TextStyle(fontSize = 12.sp, lineHeight = 19.sp)

/** 按钮文字 14sp/600。 */
val ButtonTextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)

/**
 * Material 3 字号槽位到设计样式的映射。设计没有更大的展示字号，
 * display 槽位统一为页面大标题，避免未设置时落回 Material 3 默认的 57sp。
 * 15 个 `*Emphasized` 槽位有意保持 Material 3 默认：应用里没有组件读取它们。
 */
private val AppType = Typography(
    displayLarge = PageTitleStyle,
    displayMedium = PageTitleStyle,
    displaySmall = PageTitleStyle,
    headlineLarge = PageTitleStyle,
    headlineMedium = TextStyle(fontSize = 27.sp, lineHeight = 36.sp, fontWeight = FontWeight(650)),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight(650)),
    titleLarge = SheetTitleStyle,
    titleMedium = RowTitleStyle,
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 27.sp),
    bodyMedium = BodyTextStyle,
    bodySmall = CaptionStyle,
    labelLarge = ButtonTextStyle,
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
)

/**
 * 按外观决定明暗：白天、夜晚，或跟随系统。
 * 系统主题变化只会让这里的明暗翻转并触发重组，不改写保存的外观和纸色。
 */
@Composable
fun JustReadTheme(appearance: String = "system", content: @Composable () -> Unit) {
    val systemNight = isSystemInDarkTheme()
    val night = when (appearance) {
        "light" -> false
        "dark" -> true
        else -> systemNight
    }
    CompositionLocalProvider(
        LocalNightAppearance provides night,
        LocalDesignColors provides if (night) DarkDesignColors else LightDesignColors,
    ) {
        MaterialTheme(colorScheme = if (night) DarkColors else LightColors, typography = AppType, content = content)
    }
}
