package app.justread.ui.reader

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import app.justread.domain.QuickTool

/** 底栏和「更多」共用动作目标，不因隐藏按钮而失去原入口。 */
internal val QuickTool.sheet: ReaderSheet get() = when (this) {
    QuickTool.CONTENTS -> ReaderSheet.Toc
    QuickTool.NOTES -> ReaderSheet.Notes
    QuickTool.SOURCE -> ReaderSheet.Source
    QuickTool.STYLE -> ReaderSheet.Typography
    QuickTool.SEARCH -> ReaderSheet.Search
    QuickTool.SPEAK -> ReaderSheet.Speak
}

internal val QuickTool.icon get() = when (this) {
    QuickTool.CONTENTS -> Icons.AutoMirrored.Outlined.FormatListBulleted
    QuickTool.NOTES -> Icons.Outlined.EditNote
    QuickTool.SOURCE -> Icons.Outlined.SwapHoriz
    QuickTool.STYLE -> Icons.Outlined.TextFields
    QuickTool.SEARCH -> Icons.Outlined.Search
    QuickTool.SPEAK -> Icons.AutoMirrored.Outlined.VolumeUp
}
