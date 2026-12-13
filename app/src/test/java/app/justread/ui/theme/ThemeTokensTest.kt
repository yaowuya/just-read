package app.justread.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 把设计包 1.4.0 的色值表钉在两套配色上。事实源是 docs/zhikanshu-plan-b/src/base.css 的 `.phone`
 * （白天）与 `html[data-theme=dark] .phone`（夜晚），以及 assets/design-tokens.json。
 *
 * Material 3 的角色只要漏设一个就会落回默认紫色，所以这里逐个角色比对色值，并确认 ColorScheme
 * 的角色集合与色值表完全一致（新增或减少角色都会失败）；没有 Material 3 角色的扩展颜色同样逐项比对。
 * 色值漂移或新增角色未覆盖都会失败。
 */
class ThemeTokensTest {

    /** 设计语义色：白天与夜晚各一套。 */
    private data class Tokens(
        val bg: Color,
        val panel: Color,
        val panelSoft: Color,
        val text: Color,
        val secondary: Color,
        val border: Color,
        val action: Color,
        val actionText: Color,
        val selected: Color,
        val danger: Color,
        val brand: Color,
        val tint: Color,
        val success: Color,
    )

    private val day = Tokens(
        bg = Color(0xFFFFFFFF),
        panel = Color(0xFFFFFFFF),
        panelSoft = Color(0xFFF1F5FA),
        text = Color(0xFF19243A),
        secondary = Color(0xFF606E84),
        border = Color(0xFFE5EBF3),
        action = Color(0xFF1769DB),
        actionText = Color(0xFFFFFFFF),
        selected = Color(0xFFEAF3FF),
        danger = Color(0xFFC44654),
        brand = Color(0xFF279DF4),
        tint = Color(0xFFEDF5FF),
        success = Color(0xFF208260),
    )

    private val night = Tokens(
        bg = Color(0xFF131B28),
        panel = Color(0xFF1C2738),
        panelSoft = Color(0xFF253247),
        text = Color(0xFFEDF3FC),
        secondary = Color(0xFFADBBD0),
        border = Color(0xFF344258),
        action = Color(0xFF79B8FF),
        actionText = Color(0xFF102340),
        selected = Color(0xFF263F60),
        danger = Color(0xFFFF9CA9),
        brand = Color(0xFF67B9FF),
        tint = Color(0xFF1B304A),
        success = Color(0xFF76D8B2),
    )

    /** 两套外观共用的固定色：toast 底与字、遮罩 `#14233966`、危险实心按钮。 */
    private val toastBackground = Color(0xFF20334E)
    private val toastText = Color(0xFFF4F8FF)
    private val scrim = Color(0x66142339)

    private val coverTones = listOf(
        CoverTone(Color(0xFFDCEAF8), Color(0xFF244C78)),
        CoverTone(Color(0xFFEEC8CE), Color(0xFF783E51)),
        CoverTone(Color(0xFFF5D9A6), Color(0xFF6D4B25)),
        CoverTone(Color(0xFFCBDED2), Color(0xFF355B49)),
        CoverTone(Color(0xFFD9D1EE), Color(0xFF5A467B)),
    )

    /** 危险容器底：`color-mix(in srgb, danger 8%, panel)`，按 sRGB 8 位取整。 */
    private val dayErrorContainer = Color(0xFFFAF0F1)
    private val nightErrorContainer = Color(0xFF2E3041)

    /**
     * 角色到设计语义的映射。设计里没有对应物的角色（第三色、固定色）并入主操作色族，
     * 这样任何 Material 3 组件都不会带出设计之外的紫色。
     */
    private fun expectedScheme(tokens: Tokens, errorContainer: Color): Map<String, Color> = mapOf(
        "primary" to tokens.action,
        "onPrimary" to tokens.actionText,
        "primaryContainer" to tokens.selected,
        "onPrimaryContainer" to tokens.action,
        "inversePrimary" to tokens.brand,
        "secondary" to tokens.secondary,
        "onSecondary" to tokens.actionText,
        "secondaryContainer" to tokens.selected,
        "onSecondaryContainer" to tokens.action,
        "tertiary" to tokens.action,
        "onTertiary" to tokens.actionText,
        "tertiaryContainer" to tokens.selected,
        "onTertiaryContainer" to tokens.action,
        "background" to tokens.bg,
        "onBackground" to tokens.text,
        "surface" to tokens.panel,
        "onSurface" to tokens.text,
        "surfaceVariant" to tokens.panelSoft,
        "onSurfaceVariant" to tokens.secondary,
        // 抬升表面按 surfaceTint 染色；与 surface 同色时保持原色。
        "surfaceTint" to tokens.panel,
        "inverseSurface" to toastBackground,
        "inverseOnSurface" to toastText,
        "error" to tokens.danger,
        "onError" to tokens.actionText,
        "errorContainer" to errorContainer,
        "onErrorContainer" to tokens.danger,
        "outline" to tokens.secondary,
        "outlineVariant" to tokens.border,
        "scrim" to scrim,
        "surfaceBright" to tokens.panel,
        "surfaceDim" to tokens.bg,
        "surfaceContainerLowest" to tokens.bg,
        "surfaceContainerLow" to tokens.panel,
        "surfaceContainer" to tokens.panel,
        "surfaceContainerHigh" to tokens.panel,
        "surfaceContainerHighest" to tokens.panelSoft,
        "primaryFixed" to tokens.action,
        "primaryFixedDim" to tokens.action,
        "onPrimaryFixed" to tokens.actionText,
        "onPrimaryFixedVariant" to tokens.actionText,
        "secondaryFixed" to tokens.secondary,
        "secondaryFixedDim" to tokens.secondary,
        "onSecondaryFixed" to tokens.actionText,
        "onSecondaryFixedVariant" to tokens.actionText,
        "tertiaryFixed" to tokens.action,
        "tertiaryFixedDim" to tokens.action,
        "onTertiaryFixed" to tokens.actionText,
        "onTertiaryFixedVariant" to tokens.actionText,
    )

    private fun actualScheme(scheme: ColorScheme): Map<String, Color> = mapOf(
        "primary" to scheme.primary,
        "onPrimary" to scheme.onPrimary,
        "primaryContainer" to scheme.primaryContainer,
        "onPrimaryContainer" to scheme.onPrimaryContainer,
        "inversePrimary" to scheme.inversePrimary,
        "secondary" to scheme.secondary,
        "onSecondary" to scheme.onSecondary,
        "secondaryContainer" to scheme.secondaryContainer,
        "onSecondaryContainer" to scheme.onSecondaryContainer,
        "tertiary" to scheme.tertiary,
        "onTertiary" to scheme.onTertiary,
        "tertiaryContainer" to scheme.tertiaryContainer,
        "onTertiaryContainer" to scheme.onTertiaryContainer,
        "background" to scheme.background,
        "onBackground" to scheme.onBackground,
        "surface" to scheme.surface,
        "onSurface" to scheme.onSurface,
        "surfaceVariant" to scheme.surfaceVariant,
        "onSurfaceVariant" to scheme.onSurfaceVariant,
        "surfaceTint" to scheme.surfaceTint,
        "inverseSurface" to scheme.inverseSurface,
        "inverseOnSurface" to scheme.inverseOnSurface,
        "error" to scheme.error,
        "onError" to scheme.onError,
        "errorContainer" to scheme.errorContainer,
        "onErrorContainer" to scheme.onErrorContainer,
        "outline" to scheme.outline,
        "outlineVariant" to scheme.outlineVariant,
        "scrim" to scheme.scrim,
        "surfaceBright" to scheme.surfaceBright,
        "surfaceDim" to scheme.surfaceDim,
        "surfaceContainerLowest" to scheme.surfaceContainerLowest,
        "surfaceContainerLow" to scheme.surfaceContainerLow,
        "surfaceContainer" to scheme.surfaceContainer,
        "surfaceContainerHigh" to scheme.surfaceContainerHigh,
        "surfaceContainerHighest" to scheme.surfaceContainerHighest,
        "primaryFixed" to scheme.primaryFixed,
        "primaryFixedDim" to scheme.primaryFixedDim,
        "onPrimaryFixed" to scheme.onPrimaryFixed,
        "onPrimaryFixedVariant" to scheme.onPrimaryFixedVariant,
        "secondaryFixed" to scheme.secondaryFixed,
        "secondaryFixedDim" to scheme.secondaryFixedDim,
        "onSecondaryFixed" to scheme.onSecondaryFixed,
        "onSecondaryFixedVariant" to scheme.onSecondaryFixedVariant,
        "tertiaryFixed" to scheme.tertiaryFixed,
        "tertiaryFixedDim" to scheme.tertiaryFixedDim,
        "onTertiaryFixed" to scheme.onTertiaryFixed,
        "onTertiaryFixedVariant" to scheme.onTertiaryFixedVariant,
    )

    private fun assertScheme(label: String, scheme: ColorScheme, expected: Map<String, Color>) {
        val actual = actualScheme(scheme)
        expected.forEach { (role, color) -> assertEquals("$label.$role", color, actual[role]) }
    }

    private fun assertDesignColors(label: String, actual: DesignColors, expected: DesignColors) {
        assertEquals("$label.success", expected.success, actual.success)
        assertEquals("$label.tint", expected.tint, actual.tint)
        assertEquals("$label.brand", expected.brand, actual.brand)
        assertEquals("$label.importGradient", expected.importGradient, actual.importGradient)
        assertEquals("$label.importButton", expected.importButton, actual.importButton)
        assertEquals("$label.importButtonText", expected.importButtonText, actual.importButtonText)
        assertEquals("$label.continueGradient", expected.continueGradient, actual.continueGradient)
        assertEquals("$label.scrim", expected.scrim, actual.scrim)
        assertEquals("$label.toast", expected.toast, actual.toast)
        assertEquals("$label.toastText", expected.toastText, actual.toastText)
        assertEquals("$label.dangerFill", expected.dangerFill, actual.dangerFill)
        assertEquals("$label.dangerFillText", expected.dangerFillText, actual.dangerFillText)
        assertEquals("$label.notesAccent", expected.notesAccent, actual.notesAccent)
        assertEquals("$label.notesAccentSoft", expected.notesAccentSoft, actual.notesAccentSoft)
        assertEquals("$label.offlineAccent", expected.offlineAccent, actual.offlineAccent)
        assertEquals("$label.offlineAccentSoft", expected.offlineAccentSoft, actual.offlineAccentSoft)
        assertEquals("$label.coverTones", expected.coverTones, actual.coverTones)
    }

    @Test
    fun lightSchemeMatchesDesignTokens() {
        assertScheme("light", LightColors, expectedScheme(day, dayErrorContainer))
    }

    @Test
    fun darkSchemeMatchesDesignTokens() {
        assertScheme("dark", DarkColors, expectedScheme(night, nightErrorContainer))
    }

    @Test
    fun colorSchemeHasNoRoleOutsideTheTokenTable() {
        val listed = actualScheme(LightColors).keys
        // Color 是 value class：JVM 上这些 getter 返回 long，名字带 `-0d7_KjU` 这样的重载后缀。
        val getters = ColorScheme::class.java.methods
            .filter { it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType && it.name.startsWith("get") }
            .map { it.name.removePrefix("get").substringBefore('-').replaceFirstChar { it.lowercaseChar() } }
        assertTrue("没有反射到任何角色，守卫失效", getters.isNotEmpty())
        assertEquals("ColorScheme 的角色与色值表不一致：新增的角色要在主题里显式设置并加入色值表", listed.sorted(), getters.sorted())
    }

    @Test
    fun lightDesignColorsMatchDesignTokens() {
        assertDesignColors("light", LightDesignColors, DesignColors(
            success = day.success,
            tint = day.tint,
            brand = day.brand,
            importGradient = listOf(Color(0xFF1769D8), Color(0xFF176FD6)),
            importButton = Color(0xFFFFFFFF),
            importButtonText = Color(0xFF1761C4),
            continueGradient = listOf(day.tint, day.selected),
            scrim = scrim,
            toast = toastBackground,
            toastText = toastText,
            dangerFill = Color(0xFFBD3D4C),
            dangerFillText = Color(0xFFFFFFFF),
            notesAccent = Color(0xFF7860BE),
            // base.css：`color-mix(in srgb, #8e6de8 12%, var(--panel))` 与 `color-mix(in srgb, #2c9d87 12%, var(--panel))`。
            notesAccentSoft = Color(0xFFF1EDFC),
            offlineAccent = Color(0xFF258474),
            offlineAccentSoft = Color(0xFFE6F3F1),
            coverTones = coverTones,
        ))
    }

    @Test
    fun darkDesignColorsMatchDesignTokens() {
        assertDesignColors("dark", DarkDesignColors, DesignColors(
            success = night.success,
            tint = night.tint,
            brand = night.brand,
            importGradient = listOf(Color(0xFF214A80), Color(0xFF245D9B)),
            importButton = Color(0xFFEAF3FF),
            importButtonText = Color(0xFF17497F),
            continueGradient = listOf(night.tint, night.selected),
            scrim = scrim,
            toast = toastBackground,
            toastText = toastText,
            dangerFill = Color(0xFFBD3D4C),
            dangerFillText = Color(0xFFFFFFFF),
            notesAccent = Color(0xFFC2B1F2),
            notesAccentSoft = Color(0xFF2A2F4D),
            offlineAccent = Color(0xFF88D9C7),
            offlineAccentSoft = Color(0xFF1E3541),
            coverTones = coverTones,
        ))
    }
}
