package app.justread.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.justread.domain.effectivePalette
import app.justread.ui.isNight

/**
 * Colours of one reading surface. The values follow the design package
 * (docs/zhikanshu-design/assets/design-tokens.json and src/reader.css), so the
 * default paper is the warm #F6EED9 with #30312D ink. Unknown theme keys fall
 * back to [effectivePalette] so a theme added to the domain model still
 * renders.
 */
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

private fun tones(key: String, background: Long, ink: Long, muted: Long, panel: Long, line: Long) =
    ReaderTones(key, Color(background), Color(ink), Color(muted), Color(panel), Color(line))

/** Same theme choice as `effectivePalette`: system night wins for this session. */
@Composable
fun readerTones(theme: String): ReaderTones = readerTonesFor(if (isNight()) "dark" else theme, isNight())

fun readerTonesFor(theme: String, systemDark: Boolean): ReaderTones = when (theme) {
    "paper" -> tones("paper", 0xFFF6EED9, 0xFF30312D, 0xFF68695F, 0xFFF8F0DB, 0xFFDED8C7)
    "white" -> tones("white", 0xFFFFFFFF, 0xFF242621, 0xFF62645B, 0xFFFFFFFF, 0xFFE1E4E1)
    "light" -> tones("light", 0xFFFDFCF8, 0xFF30312D, 0xFF72736B, 0xFFF7F6F2, 0xFFE2E0D8)
    "sage" -> tones("sage", 0xFFE7ECE3, 0xFF343B32, 0xFF65705F, 0xFFEDF1E9, 0xFFD0D8CB)
    "dark" -> tones("dark", 0xFF20211F, 0xFFD5D6CD, 0xFFA8AAA0, 0xFF282A26, 0xFF41433B)
    else -> {
        val palette = effectivePalette(theme, systemDark)
        ReaderTones(
            key = theme,
            background = Color(palette.background),
            ink = Color(palette.ink),
            muted = Color(palette.muted),
            panel = Color(palette.background),
            line = Color(palette.muted).copy(alpha = 0.28f),
        )
    }
}
