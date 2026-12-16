package app.justread.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
import app.justread.ui.DesignChip
import app.justread.ui.DesignIcon
import app.justread.ui.DesignToast
import app.justread.ui.GroupCardSurface
import app.justread.ui.GroupRowContent
import app.justread.ui.IconAction
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.TaskHeading
import app.justread.ui.TextActionButton
import app.justread.ui.theme.ButtonTextStyle
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.EmptyIconBlockRadius
import app.justread.ui.theme.EmptyIconBlockSize
import app.justread.ui.theme.GroupTitleStyle
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.SheetTitleStyle
import app.justread.ui.theme.SupportTextStyle
import app.justread.ui.theme.bodyGutter
import app.justread.ui.theme.designColors

/** 任务页的公共框架：返回、标题、可选操作、可选副标题和底部操作栏。 */
@Composable
fun TaskPage(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        TaskHeading(title, onBack, actions)
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                modifier = Modifier.padding(horizontal = bodyGutter, vertical = 2.dp),
                style = CaptionStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            content()
        }
        bottomBar()
    }
}

/** 短表单用的可滚动页面主体，左右留白按 `.body-scroll` 取 [bodyGutter]；长列表直接用 LazyColumn。 */
@Composable
fun PageColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = bodyGutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun BusyBar(busy: Boolean, modifier: Modifier = Modifier) {
    if (busy) LinearProgressIndicator(modifier = modifier.fillMaxWidth())
}

/** 分组小标题 `.section-label`：14sp/600、正文色；顶部自带 8dp 间距，其余外边距由调用方给。 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = 8.dp),
        style = MaterialTheme.typography.labelLarge,
    )
}

/**
 * 分组卡 `.group-card`：panel 底、1dp 边线、圆角 20dp、轻阴影。
 * 左右内边距 15dp 由行组件承担（见 [GroupRowContent]），卡片本身不加水平内边距。
 */
@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupCardSurface(modifier) { Column(content = content) }
}

/**
 * 分组行 `.row`，放在 [GroupCard] 里；行底分隔线由调用方在行间自己画，
 * 要 15dp 内缩的分隔线用 app.justread.ui.GroupRow(showDivider = true)。
 */
@Composable
fun TaskRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    GroupRowContent(
        leading = { tint -> DesignIcon(icon, Modifier.size(20.dp), tint = tint) },
        title = title,
        summary = subtitle,
        onClick = onClick,
        enabled = enabled,
        trailing = trailing,
    )
}

/** 同 [TaskRow]，图标用 Material 图标，供设计图标集没有覆盖的操作使用。 */
@Composable
fun TaskRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    GroupRowContent(
        leading = { tint -> Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp)) },
        title = title,
        summary = subtitle,
        onClick = onClick,
        enabled = enabled,
        trailing = trailing,
    )
}

/**
 * 提示条 `.notice`：panel-soft 底、1dp 边线、圆角 14dp、13sp 次级色。
 * [tone] 为 Bad 或 Warn 时图标换成危险色，Bad 时边线也换成 50% 危险色。
 */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: StatusTone = StatusTone.Neutral,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (tone == StatusTone.Bad || tone == StatusTone.Warn) colors.error else colors.onSurfaceVariant
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, if (tone == StatusTone.Bad) colors.error.copy(alpha = 0.5f) else colors.outlineVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Text(text, style = SupportTextStyle, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * 空状态 `.empty`：66dp 图标块（圆角 21dp、tint 底、action 色图标）、标题 17sp/600、说明 13sp 居中。
 */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(EmptyIconBlockSize)
                .clip(RoundedCornerShape(EmptyIconBlockRadius))
                .background(MaterialTheme.designColors.tint),
            contentAlignment = Alignment.Center,
        ) {
            DesignIcon(icon, tint = colors.primary)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = GroupTitleStyle.copy(fontWeight = FontWeight.SemiBold))
        Spacer(Modifier.height(12.dp))
        Text(
            text,
            modifier = Modifier.widthIn(max = 290.dp),
            style = SupportTextStyle.copy(lineHeight = 25.sp),
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.padding(top = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions()
        }
    }
}

/** 带图标的状态文字，状态不只靠颜色区分：成功用成功色，警告与失败用危险色。 */
@Composable
fun StatusPill(label: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val color = when (tone) {
        StatusTone.Good -> MaterialTheme.designColors.success
        StatusTone.Warn, StatusTone.Bad -> MaterialTheme.colorScheme.error
        StatusTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (tone) {
        StatusTone.Good -> Icons.Outlined.CheckCircle
        StatusTone.Warn -> Icons.Outlined.Warning
        StatusTone.Bad -> Icons.Outlined.ErrorOutline
        StatusTone.Neutral -> Icons.AutoMirrored.Outlined.HelpOutline
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** 筛选胶囊行 `.chips`：整行可横向滚动，单选。 */
@Composable
fun <T> ChipRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            DesignChip(label(option), option == selected, { onSelect(option) })
        }
    }
}

/** 底栏按钮的文字与内边距：`.sticky-actions>*` 把按钮本身的 14sp / 19dp 覆盖成 13sp / 10dp。 */
private val StickyButtonTextStyle = ButtonTextStyle.copy(fontSize = 13.sp, lineHeight = 18.sp)
private val StickyButtonPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)

/**
 * 底部操作条 `.sticky-actions`：上边线、panel 底、内边距 14×19×25（窄屏左右 15）。
 * 子项等分，主按钮略宽；没有次按钮时主按钮占满整行。按钮文字 13sp、左右内边距 10dp。
 * 页面底栏与弹层底栏共用。
 */
@Composable
fun StickyActions(
    primaryLabel: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val horizontal = if (LocalNarrowLayout.current) 15.dp else 19.dp
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(start = horizontal, end = horizontal, top = 14.dp, bottom = 25.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (secondaryLabel != null && onSecondary != null) {
                SecondaryButton(secondaryLabel, onSecondary, Modifier.weight(1f), textStyle = StickyButtonTextStyle, contentPadding = StickyButtonPadding)
                PrimaryButton(primaryLabel, onPrimary, Modifier.weight(1.4f), primaryEnabled, StickyButtonTextStyle, StickyButtonPadding)
            } else {
                PrimaryButton(primaryLabel, onPrimary, Modifier.weight(1f), primaryEnabled, StickyButtonTextStyle, StickyButtonPadding)
            }
        }
    }
}

/** 设计：弹层多高就多高，最多占可用高度的 94%；上、左、右三边各 1dp 边线，底边贴着屏幕底不画。 */
private const val SheetMaxHeightRatio = 0.94f
private val sheetShape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius)
private val sheetInnerShape = RoundedCornerShape(topStart = SheetRadius - 1.dp, topEnd = SheetRadius - 1.dp)

/**
 * 底部弹层 `.sheet` 的内容框架：高度随内容，最多占可用高度的 94%；顶部圆角 27dp、panel 底、三边 1dp 边线。
 * 标题 20sp/650（窄屏 19sp），关闭图标按钮 44dp、次级色；主体可滚动；[footer] 固定在底部。
 * 遮罩与拖拽由宿主的 ModalBottomSheet 负责；阅读页弹层与主页面弹层共用这一套层级。
 * footer 需要上边线时自己画（[StickyActions] 自带）。
 */
@Composable
fun SheetFrame(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val titleStyle = if (LocalNarrowLayout.current) SheetTitleStyle.copy(fontSize = 19.sp) else SheetTitleStyle
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 外层铺边线色、内层缩进 1dp，得到只有上、左、右三边的边线。
        Column(
            Modifier
                .heightIn(max = maxHeight * SheetMaxHeightRatio)
                .clip(sheetShape)
                .background(colors.outlineVariant)
                .padding(start = 1.dp, top = 1.dp, end = 1.dp),
        ) {
            Column(Modifier.fillMaxWidth().clip(sheetInnerShape).background(colors.surface)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .padding(start = 23.dp, end = 17.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        style = titleStyle,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconAction(R.drawable.ic_design_close, "关闭", colors.onSurfaceVariant, onClose)
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(start = 23.dp, end = 23.dp, top = 5.dp, bottom = 31.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
                if (footer != null) {
                    footer()
                }
            }
        }
    }
}

/**
 * 上一步可撤销操作的短暂提示，外观同 toast。
 * 默认左右各留 16dp（`.toast` 的 left / right），让圆角提示浮在内容之上而不是贴边；宿主需要通栏时传 [modifier]。
 */
@Composable
fun UndoBar(message: String, onUndo: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier.padding(horizontal = 16.dp)) {
    DesignToast(message, modifier, actionLabel = "撤销", onAction = onUndo, onDismiss = onDismiss)
}

/** 确认对话框；[danger] 为真时确认按钮用危险色。 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextActionButton(confirmLabel, onConfirm, danger = danger) },
        dismissButton = { TextActionButton("取消", onDismiss) },
    )
}
