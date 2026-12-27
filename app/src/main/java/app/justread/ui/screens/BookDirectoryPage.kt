package app.justread.ui.screens

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.justread.importing.BookDirectoryScan
import app.justread.importing.BookScanSelection
import app.justread.importing.IMPORT_BATCH_LIMIT
import app.justread.importing.ScannedBook
import app.justread.importing.scanDocumentTree
import app.justread.ui.SearchField
import app.justread.ui.SecondaryButton
import app.justread.ui.TextActionButton
import app.justread.ui.theme.CaptionStyle
import app.justread.ui.theme.RowTitleStyle
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.CancellationException

/** 在授权目录内选书。返回时丢弃扫描状态，只有点击预览才将勾选的文档交给原导入流程。 */
@Composable
internal fun BookDirectoryPage(tree: Uri, enabled: Boolean, onCancel: () -> Unit, onPreview: (List<Uri>) -> Unit) {
    BackHandler(onBack = onCancel)
    // 查询可能在页面退出后才结束，不能让它持有 Activity。
    val resolver = LocalContext.current.applicationContext.contentResolver
    var includeSubfolders by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var scan by remember(tree, includeSubfolders, retry) { mutableStateOf<BookDirectoryScan?>(null) }
    var error by remember(tree, includeSubfolders, retry) { mutableStateOf<String?>(null) }
    LaunchedEffect(tree, includeSubfolders, retry) {
        try {
            scan = scanDocumentTree(resolver, tree, includeSubfolders)
            if (scan == null) error = "扫描超时，请重试或选择更小的目录。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            error = "没有目录访问权限，请返回并重新选择目录。"
        } catch (_: Exception) {
            error = "暂时无法读取目录，请稍后重试或返回选择其他目录。"
        }
    }

    // 更换扫描范围即丢弃旧勾选，避免预览已移出范围的文件。文件名筛选则保留勾选。
    var selection by remember(scan) { mutableStateOf(BookScanSelection()) }
    val selected = selection.books
    var query by remember { mutableStateOf("") }
    val visible = remember(scan, query) { scan?.matches(query).orEmpty() }
    val hidden = selected.count { it !in visible }
    val loading = scan == null && error == null
    TaskPage(
        title = "扫描目录",
        subtitle = "只预览勾选的文件，确认后才放入书架。",
        onBack = onCancel,
        actions = {
            if (selected.isNotEmpty()) TextActionButton("清空勾选", { selection = BookScanSelection() })
        },
        bottomBar = {
            SelectionHint(selection.warning, hidden)
            StickyActions(
                primaryLabel = "预览所选（${selected.size}/$IMPORT_BATCH_LIMIT）",
                primaryEnabled = enabled && selected.isNotEmpty(),
                onPrimary = { onPreview(selection.books.map { DocumentsContract.buildDocumentUriUsingTree(tree, it.id) }) },
                secondaryLabel = if (loading) "取消扫描" else "取消",
                onSecondary = onCancel,
            )
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SubfolderSwitch(includeSubfolders, selected.isNotEmpty()) {
                    selection = BookScanSelection()
                    includeSubfolders = it
                }
            }
            if (loading) item {
                BusyBar(true)
                SectionLabel("正在查找 TXT 和 EPUB 文件…")
            }
            error?.let { message ->
                item { Notice(message, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad) }
                item { SecondaryButton("重新扫描", { retry++ }) }
            }
            scan?.let { result ->
                if (result.books.isNotEmpty()) item {
                    SearchField(query, {
                        query = it
                        selection = selection.copy(warning = null)
                    }, "按文件名筛选（共 ${result.books.size} 本）")
                }
                if (result.truncated) item {
                    Notice("已到扫描上限，仅显示部分文件。可返回选择更小的目录。", tone = StatusTone.Warn)
                }
                if (result.failedFolders > 0) item {
                    Notice("有 ${result.failedFolders} 个子目录无法读取，已跳过。", tone = StatusTone.Warn)
                }
                if (visible.isEmpty()) item {
                    Notice(if (result.books.isEmpty()) "未找到 TXT 或 EPUB 文件。" else "没有匹配的文件，请调整筛选词。")
                }
                items(visible, key = { it.id }) { book ->
                    ScannedBookRow(book, book in selected) { checked -> selection = selection.check(book, checked) }
                }
            }
        }
    }
}

@Composable
private fun SelectionHint(warning: String?, hidden: Int) {
    if (warning == null && hidden == 0) return
    val hiddenHint = if (hidden > 0) "另有 $hidden 本已勾选的书未显示，仍会预览。" else ""
    Text(
        warning.orEmpty() + hiddenHint,
        Modifier.padding(horizontal = bodyGutter, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = if (warning != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SubfolderSwitch(checked: Boolean, hasSelection: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("包含子目录", style = RowTitleStyle)
            if (hasSelection) Text("更改范围会清空勾选", style = CaptionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun ScannedBookRow(book: ScannedBook, checked: Boolean, onChange: (Boolean) -> Unit) {
    GroupCard {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
                .heightIn(min = 56.dp).padding(horizontal = 15.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked, onCheckedChange = null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.name, style = RowTitleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${formatBytes(book.size)} · ${book.folder.ifEmpty { "当前目录" }}",
                    style = CaptionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
