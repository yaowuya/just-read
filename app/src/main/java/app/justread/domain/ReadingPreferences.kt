package app.justread.domain

/** 媒体进度按最近使用顺序存储，同页重访也刷新顺序。 */
@kotlinx.serialization.Serializable
data class MediaPosition(val key: String, val position: Int)

/** 详情页、书库写入和恢复备份共用同一上限，按 Unicode 码点计。 */
internal const val MAX_BOOK_REMARK = 500

/** 持久化使用固定代号，调整菜单顺序或文案不会改变用户的操作。 */
internal enum class TapAction(val code: Char, val title: String) {
    PREVIOUS('P', "上一页"), MENU('M', "菜单"), NEXT('N', "下一页"), CONTENTS('T', "目录"),
    SEARCH('S', "查找"), NOTES('B', "笔记"), STYLE('F', "排版"), MORE('A', "更多"), NONE('-', "无操作"),
}

internal const val INITIAL_TAP_ZONES = "PMNPMNPMN"

internal const val DEFAULT_QUICK_TOOLS = "TBXF"

/** 阅读底栏可按使用习惯展示 1–4 个操作；隐藏的操作仍可从更多菜单打开。 */
internal enum class QuickTool(val code: Char, val label: String) {
    CONTENTS('T', "目录"), NOTES('B', "笔记"), SOURCE('X', "换源"), STYLE('F', "排版"),
    SEARCH('S', "查找"), SPEAK('V', "听书"),
}

internal fun String.validQuickTools() = length in 1..4 && toSet().size == length &&
    all { code -> QuickTool.entries.any { it.code == code } }

internal fun String.quickToolList(): List<QuickTool> = mapNotNull { key -> QuickTool.entries.find { it.code == key } }

/** 居中点击同时是无障碍菜单入口，不允许被自定义布局禁用。 */
internal fun String.validTapZones(): Boolean = length == 9 && this[4] == TapAction.MENU.code &&
    all { code -> TapAction.entries.any { it.code == code } }

/** 保留旧版两侧 22% 的手势，只有选用九宫格时才按正文宽高三等分。 */
internal fun ReaderSettings.tapAction(x: Float, y: Float): TapAction {
    if (!tapZones.validTapZones()) return when {
        x < .22f -> TapAction.PREVIOUS
        x > .78f -> TapAction.NEXT
        else -> TapAction.MENU
    }
    fun cell(position: Float) = (position * 3).toInt().coerceIn(0, 2)
    val code = tapZones[cell(y) * 3 + cell(x)]
    return TapAction.entries.first { it.code == code }
}
