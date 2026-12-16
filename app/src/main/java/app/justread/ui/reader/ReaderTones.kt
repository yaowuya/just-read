package app.justread.ui.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import app.justread.domain.paletteOf
import app.justread.ui.theme.DarkColors
import app.justread.ui.theme.DarkDesignColors
import app.justread.ui.theme.LightColors
import app.justread.ui.theme.LightDesignColors
import app.justread.ui.theme.LocalDesignColors
import app.justread.ui.theme.LocalNightAppearance

/** 正文和阅读工具共用一套纸色。弹层与纸面各有独立的表面层级。 */
data class ReaderTones(
    val key: String,
    val background: Color,
    val ink: Color,
    val muted: Color,
    val panel: Color,
    val line: Color,
) {
    /** Text selection wash from the design (`#8b907846`). */
    val selection: Color get() = Color(0x468B9078)
}

/** 由保存的纸色解析正文和工具栏颜色，未识别的纸色沿用暖纸的底色和字色。 */
fun readerTones(theme: String): ReaderTones {
    val palette = paletteOf(theme)
    val paper = Color(palette.background)
    val ink = Color(palette.ink)
    val muted = Color(palette.muted)
    // reader.css 的阅读工具面板与正文纸面使用各自的颜色。
    val (panel, line) = when (theme) {
        "paper" -> Color(0xFFF8F0DB) to Color(0xFFDED8C7)
        "white" -> paper to Color(0xFFE1E4E1)
        "light" -> Color(0xFFF7F6F2) to Color(0xFFE2E0D8)
        "sage" -> Color(0xFFEDF1E9) to Color(0xFFD0D8CB)
        "dark" -> Color(0xFF282A26) to Color(0xFF41433B)
        else -> paper to muted.copy(alpha = 0.28f)
    }
    return ReaderTones(theme, paper, ink, muted, panel, line)
}

// reader.css 的夜读弹层复用蓝灰基础色，仅覆盖与 App 夜间色不同的角色。
private val NightSheetError = Color(0xFFF09AA6)
private val NightSheetColors = DarkColors.copy(
    inversePrimary = DarkColors.primary,
    error = NightSheetError,
    errorContainer = NightSheetError.copy(alpha = 0.08f).compositeOver(DarkColors.surface),
    onErrorContainer = NightSheetError,
)
private val NightSheetDesignColors = DarkDesignColors.copy(
    brand = DarkColors.primary,
    tint = DarkColors.secondaryContainer,
    success = Color(0xFF81D5B1),
)

/** 按纸色为阅读弹层及其中的共享组件提供配色，保留弹层已有的组合与输入状态。 */
@Composable
internal fun ReaderSheetTheme(theme: String, content: @Composable () -> Unit) {
    val night = paletteOf(theme).dark
    CompositionLocalProvider(
        LocalNightAppearance provides night,
        LocalDesignColors provides if (night) NightSheetDesignColors else LightDesignColors,
    ) {
        MaterialTheme(colorScheme = if (night) NightSheetColors else LightColors, content = content)
    }
}
