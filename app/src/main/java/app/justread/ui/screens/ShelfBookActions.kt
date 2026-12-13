package app.justread.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
import app.justread.domain.Book
import app.justread.domain.ShelfGroup
import app.justread.ui.BookCover
import app.justread.ui.DesignIcon
import app.justread.ui.PrimaryButton
import app.justread.ui.shelfStatus
import app.justread.ui.theme.SheetRadius
import app.justread.ui.theme.designColors
import java.text.Normalizer

private val SheetLabel = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(550))
private val SheetBookTitle = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight(650))
private val SheetMeta = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
private val SheetTiny = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
private val SheetAction = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight(550))
private val SheetQuick = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(500))
private val SheetButton = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight(550))

private val GroupWhitespace = Regex("""\s+""")

private enum class ShelfActionScreen { Actions, Group, Create, Remove }

/**
 * 书架单书操作弹层（v1.5）。四页共用同一次会话，父层负责动作后的关闭、提示与撤销；
 * 本组件只负责草稿、校验、页面切换和回调。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShelfBookActionsSheet(
    book: Book,
    books: List<Book>,
    groups: List<ShelfGroup>,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    onNotes: () -> Unit,
    onPin: () -> Unit,
    onFinish: () -> Unit,
    onMove: (String?) -> Unit,
    onCreateGroup: (String, (String?, String?) -> Unit) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var screen by remember(book.id) { mutableStateOf(ShelfActionScreen.Actions) }
    var groupDraft by remember(book.id) { mutableStateOf(initialGroupDraft(book)) }
    var groupTouched by remember(book.id) { mutableStateOf(false) }
    var groupName by remember(book.id) { mutableStateOf("") }
    var createError by remember(book.id) { mutableStateOf<String?>(null) }
    var creating by remember(book.id) { mutableStateOf(false) }

    fun goBack() {
        if (creating) return
        screen = when (screen) {
            ShelfActionScreen.Actions -> ShelfActionScreen.Actions
            ShelfActionScreen.Group -> ShelfActionScreen.Actions
            ShelfActionScreen.Create -> ShelfActionScreen.Group
            ShelfActionScreen.Remove -> ShelfActionScreen.Actions
        }
    }

    fun openGroupPicker() {
        groupDraft = initialGroupDraft(book)
        groupTouched = false
        screen = ShelfActionScreen.Group
    }

    fun openCreateGroup() {
        groupName = ""
        createError = null
        screen = ShelfActionScreen.Create
    }

    BackHandler(enabled = screen != ShelfActionScreen.Actions) { goBack() }

    ModalBottomSheet(
        // 新建分组写入期间不关闭面板，避免分组落盘后没有选中反馈。
        onDismissRequest = { if (!creating) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        shape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius),
        containerColor = colors.surface,
        scrimColor = MaterialTheme.designColors.scrim,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val maxSheetHeight = maxHeight * 0.88f
            Column(Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                ShelfSheetHeader(
                    screen = screen,
                    creating = creating,
                    onBack = ::goBack,
                    onClose = { if (!creating) onDismiss() },
                )
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                ) {
                    when (screen) {
                        ShelfActionScreen.Actions -> ActionsPage(
                            book = book,
                            groups = groups,
                            onDetails = onDetails,
                            onNotes = onNotes,
                            onPin = onPin,
                            onFinish = onFinish,
                            onGroup = ::openGroupPicker,
                            onRemove = { screen = ShelfActionScreen.Remove },
                        )
                        ShelfActionScreen.Group -> GroupPage(
                            book = book,
                            books = books,
                            groups = groups,
                            draft = groupDraft,
                            touched = groupTouched,
                            onSelect = { groupId ->
                                groupDraft = groupId
                                groupTouched = true
                            },
                            onCreate = ::openCreateGroup,
                        )
                        ShelfActionScreen.Create -> CreateGroupPage(
                            name = groupName,
                            error = createError,
                            onName = {
                                groupName = it.take(40)
                                createError = null
                            },
                        )
                        ShelfActionScreen.Remove -> RemovePage(book = book)
                    }
                }
                ShelfSheetFooter(
                    screen = screen,
                    canSaveGroup = groupDraftChanged(book, groupDraft, groupTouched),
                    creating = creating,
                    onCancel = {
                        when (screen) {
                            ShelfActionScreen.Actions -> onDismiss()
                            else -> screen = ShelfActionScreen.Actions
                        }
                    },
                    onBackPage = ::goBack,
                    onSaveGroup = { onMove(groupDraft) },
                    onRemove = onRemove,
                    onSubmitCreate = {
                        val clean = normalizeGroupName(groupName)
                        val error = groupNameError(groupName, groups)
                        if (error != null) {
                            createError = error
                        } else {
                            creating = true
                            createError = null
                            onCreateGroup(clean) { id, message ->
                                creating = false
                                if (screen == ShelfActionScreen.Create) {
                                    if (id != null) {
                                        groupDraft = id
                                        groupTouched = true
                                        groupName = ""
                                        createError = null
                                        screen = ShelfActionScreen.Group
                                    } else {
                                        createError = message ?: "无法创建分组。"
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ShelfSheetHeader(
    screen: ShelfActionScreen,
    creating: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = when (screen) {
        ShelfActionScreen.Actions -> "书籍操作"
        ShelfActionScreen.Group -> "分组到"
        ShelfActionScreen.Create -> "新建分组"
        ShelfActionScreen.Remove -> "移出书架？"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .padding(start = if (screen == ShelfActionScreen.Actions) 20.dp else 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (screen != ShelfActionScreen.Actions) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(enabled = !creating, role = Role.Button) { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                DesignIcon(R.drawable.ic_design_back, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = if (screen == ShelfActionScreen.Actions) 0.dp else 4.dp),
            style = SheetLabel,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(enabled = !creating, role = Role.Button) { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(36.dp).background(colors.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                DesignIcon(
                    R.drawable.ic_design_close, Modifier.size(18.dp), "关闭",
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ActionsPage(
    book: Book,
    groups: List<ShelfGroup>,
    onDetails: () -> Unit,
    onNotes: () -> Unit,
    onPin: () -> Unit,
    onFinish: () -> Unit,
    onGroup: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
        BookSummary(book)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QuickActionTile(
                icon = Icons.Outlined.PushPin,
                label = if (book.pinned) "取消置顶" else "置顶",
                selected = book.pinned,
                modifier = Modifier.weight(1f),
                onClick = onPin,
            )
            QuickActionTile(
                icon = Icons.Outlined.CheckCircle,
                label = if (book.finished) "标为未读" else "标为读完",
                selected = book.finished,
                modifier = Modifier.weight(1f),
                onClick = onFinish,
            )
            QuickActionTile(
                icon = Icons.AutoMirrored.Outlined.Notes,
                label = "笔记与书签",
                selected = false,
                modifier = Modifier.weight(1f),
                onClick = onNotes,
            )
        }
        Spacer(Modifier.height(16.dp))
        PrimaryActionCard(
            iconInfo = R.drawable.ic_design_info,
            iconGroup = R.drawable.ic_design_folder,
            groupLabel = currentGroupLabel(book, groups),
            onDetails = onDetails,
            onGroup = onGroup,
        )
        Spacer(Modifier.height(12.dp))
        RemoveRow(onClick = onRemove)
    }
}

@Composable
private fun BookSummary(book: Book) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BookCover(book, Modifier.width(53.dp), aspectRatio = 53f / 77f)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                book.title,
                style = SheetBookTitle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            if (book.author.isNotBlank()) {
                Text(
                    book.author, style = SheetMeta, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                shelfStatus(book).replace(".0%", "%"),
                style = SheetTiny,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .height(75.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) colors.secondaryContainer else colors.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            modifier = Modifier.size(23.dp),
            tint = if (selected) colors.primary else colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = SheetQuick,
            color = if (selected) colors.primary else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PrimaryActionCard(
    iconInfo: Int,
    iconGroup: Int,
    groupLabel: String,
    onDetails: () -> Unit,
    onGroup: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            ActionRow(iconInfo, "书籍信息", onClick = onDetails)
            HorizontalDivider(Modifier.padding(horizontal = 1.dp), color = colors.outlineVariant)
            ActionRow(iconGroup, "分组到", trailing = groupLabel, onClick = onGroup)
        }
    }
}

@Composable
private fun ActionRow(
    icon: Int,
    title: String,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(59.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        DesignIcon(icon, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
        Text(title, Modifier.weight(1f), style = SheetAction, color = colors.onSurface, maxLines = 1)
        if (!trailing.isNullOrBlank()) {
            Text(
                trailing, style = SheetTiny, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.Outlined.ChevronRight, contentDescription = null,
            modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun RemoveRow(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                Icons.Outlined.DeleteOutline, contentDescription = null,
                modifier = Modifier.size(22.dp), tint = colors.error,
            )
            Column(Modifier.weight(1f)) {
                Text("移出书架", style = SheetAction, color = colors.error)
                Text("阅读进度、笔记与书签会保留", style = SheetTiny, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GroupPage(
    book: Book,
    books: List<Book>,
    groups: List<ShelfGroup>,
    draft: String?,
    touched: Boolean,
    onSelect: (String?) -> Unit,
    onCreate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
        BookSummary(book)
        Spacer(Modifier.height(10.dp))
        Text("选择一个位置，收好这本书。", style = SheetMeta, color = colors.onSurfaceVariant)
        if (book.groupIds.size > 1) {
            Spacer(Modifier.height(4.dp))
            Text("当前在多个分组，选择后会替换。", style = SheetTiny, color = colors.error)
        }
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(17.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(Modifier.clip(RoundedCornerShape(17.dp))) {
                GroupOptionRow(
                    icon = R.drawable.ic_design_bookshelf,
                    title = "未分组",
                    count = groupCount(books, null),
                    selected = groupRowSelected(book, draft, touched, null),
                    onClick = { onSelect(null) },
                )
                groups.forEach { group ->
                    HorizontalDivider(Modifier.padding(horizontal = 1.dp), color = colors.outlineVariant)
                    GroupOptionRow(
                        icon = R.drawable.ic_design_folder,
                        title = group.name,
                        count = groupCount(books, group.id),
                        selected = groupRowSelected(book, draft, touched, group.id),
                        onClick = { onSelect(group.id) },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surfaceVariant)
                .clickable(role = Role.Button, onClick = onCreate),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.Add, contentDescription = null,
                    modifier = Modifier.size(20.dp), tint = colors.primary,
                )
                Text("新建分组", style = SheetQuick, color = colors.primary)
            }
        }
    }
}

@Composable
private fun GroupOptionRow(
    icon: Int,
    title: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(70.dp)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        DesignIcon(
            icon, Modifier.size(22.dp),
            tint = if (selected) colors.primary else colors.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(
                title, style = SheetAction,
                color = if (selected) colors.primary else colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("$count 本书", style = SheetTiny, color = colors.onSurfaceVariant)
        }
        if (selected) {
            Icon(
                Icons.Outlined.CheckCircle, contentDescription = null,
                modifier = Modifier.size(20.dp), tint = colors.primary,
            )
        } else {
            Icon(
                Icons.Outlined.RadioButtonUnchecked, contentDescription = null,
                modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CreateGroupPage(
    name: String,
    error: String?,
    onName: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 12.dp, bottom = 12.dp)) {
        Text("分组名称", style = SheetMeta, color = colors.onSurface)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("例如：睡前读一会儿", color = colors.onSurfaceVariant) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.primary,
                unfocusedBorderColor = colors.outlineVariant,
                focusedContainerColor = colors.surface,
                unfocusedContainerColor = colors.surface,
            ),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "最多 20 个字符，点击完成后才会保存到书籍。",
            style = SheetMeta,
            color = colors.onSurfaceVariant,
        )
        if (error != null) {
            Spacer(Modifier.height(4.dp))
            Text(error, style = SheetMeta, color = colors.error)
        }
    }
}

@Composable
private fun RemovePage(book: Book) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
        BookSummary(book)
        Spacer(Modifier.height(10.dp))
        Text("这本书会从书架中移出。", style = SheetAction, color = colors.onSurface)
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 74.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Outlined.Archive, contentDescription = null,
                modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    "已保存正文、阅读进度、笔记和书签",
                    style = SheetMeta, color = colors.onSurfaceVariant,
                )
                Text(
                    "都会保留，之后可以重新加入。",
                    style = SheetMeta, color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ShelfSheetFooter(
    screen: ShelfActionScreen,
    canSaveGroup: Boolean,
    creating: Boolean,
    onCancel: () -> Unit,
    onBackPage: () -> Unit,
    onSaveGroup: () -> Unit,
    onRemove: () -> Unit,
    onSubmitCreate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (screen) {
                ShelfActionScreen.Actions -> {
                    NeutralButton("取消", onCancel, Modifier.fillMaxWidth())
                }
                ShelfActionScreen.Group -> {
                    NeutralButton("取消", onBackPage, Modifier.weight(1f))
                    PrimaryButton(
                        "完成",
                        onSaveGroup,
                        Modifier.weight(1f).height(48.dp),
                        enabled = canSaveGroup,
                        textStyle = SheetButton,
                    )
                }
                ShelfActionScreen.Create -> {
                    NeutralButton("返回", onBackPage, Modifier.weight(1f), enabled = !creating)
                    PrimaryButton(
                        if (creating) "创建中…" else "新建并选中",
                        onSubmitCreate,
                        Modifier.weight(1f).height(48.dp),
                        enabled = !creating,
                        textStyle = SheetButton,
                    )
                }
                ShelfActionScreen.Remove -> {
                    NeutralButton("再想想", onBackPage, Modifier.weight(1f))
                    DangerButton("移出书架", onRemove, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun NeutralButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(colors.surfaceVariant)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = SheetButton, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun DangerButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(colors.error)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = SheetButton, color = colors.onError)
    }
}

/** 当前书籍的持久分组摘要；多分组时显示“多个分组”，不替用户预选。 */
internal fun currentGroupLabel(book: Book, groups: List<ShelfGroup>): String = when {
    book.groupIds.isEmpty() -> "未分组"
    book.groupIds.size > 1 -> "多个分组"
    else -> groups.firstOrNull { it.id == book.groupIds.first() }?.name ?: "未知分组"
}

/** 未分组用 null 表示；计数按书籍现有 groupIds 计算。 */
internal fun groupCount(books: List<Book>, groupId: String?): Int = books.count { book ->
    if (groupId == null) book.groupIds.isEmpty() else groupId in book.groupIds
}

/** 单组书籍直接预选；多组书籍不预选，必须显式点选后才能保存。 */
internal fun initialGroupDraft(book: Book): String? = book.groupIds.singleOrNull()

internal fun groupRowSelected(book: Book, draft: String?, touched: Boolean, groupId: String?): Boolean =
    draft == groupId && (book.groupIds.size <= 1 || touched)

internal fun groupDraftChanged(book: Book, draft: String?, touched: Boolean): Boolean =
    if (book.groupIds.size > 1) touched else draft != book.groupIds.singleOrNull()

/** NFKC、trim 和空白折叠，与新建分组校验保持一致。 */
internal fun normalizeGroupName(raw: String): String =
    Normalizer.normalize(raw, Normalizer.Form.NFKC).trim().replace(GroupWhitespace, " ")

/** 返回第一个用户可见错误；null 表示可以提交。 */
internal fun groupNameError(raw: String, groups: List<ShelfGroup>): String? {
    val name = normalizeGroupName(raw)
    return when {
        name.isEmpty() -> "给分组起一个名字吧。"
        name.length > 20 -> "名称不能超过 20 个字符。"
        name == "未分组" || name == "全部书籍" -> "这个名称已用于系统入口，请换一个名字。"
        groups.any { normalizeGroupName(it.name).equals(name, ignoreCase = true) } ->
            "已有同名分组，返回后可以直接选择。"
        else -> null
    }
}
