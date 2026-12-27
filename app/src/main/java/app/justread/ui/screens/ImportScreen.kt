package app.justread.ui.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.importing.BookPreview
import app.justread.importing.IMPORT_BATCH_LIMIT
import app.justread.ui.BookImportState
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.TextActionButton
import app.justread.ui.theme.GroupTitleStyle
import app.justread.ui.theme.designColors

/** 选择器取消时保留原预览；只有明确确认后才把本批成功解析的书籍加入书架。 */
@Composable
internal fun ImportPage(model: LibraryViewModel, onBack: () -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val state = model.bookImport
    val preview = state as? BookImportState.Preview
    val batch = preview?.batch
    val previews = batch?.previews.orEmpty()
    var awaitingPick by rememberSaveable { mutableStateOf(false) }
    // 目录授权只在本次选择中使用。退出扫描前不替换旧预览，也不将 URI 放进可恢复状态。
    var directory by remember { mutableStateOf<Uri?>(null) }
    val tree = directory
    if (tree != null) {
        BookDirectoryPage(
            tree = tree,
            enabled = !model.busy,
            onCancel = { directory = null },
            onPreview = { uris ->
                if (directory == tree && uris.isNotEmpty() && !model.busy) {
                    directory = null
                    model.stageImport(uris)
                }
            },
        )
        return
    }
    val leave = {
        model.leaveImport()
        onBack()
    }
    BackHandler(onBack = leave)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val expected = awaitingPick
        awaitingPick = false
        if (expected && uris.isNotEmpty()) model.stageImport(uris)
    }
    val browse = {
        awaitingPick = true
        picker.launch(arrayOf("text/plain", "application/epub+zip", "application/zip", "application/octet-stream"))
    }

    TaskPage(
        title = "导入书籍",
        onBack = leave,
        bottomBar = {
            if (previews.isNotEmpty()) {
                StickyActions(
                    primaryLabel = if (preview?.saving == true) "正在放入…" else "放入书架",
                    onPrimary = model::confirmImport,
                    primaryEnabled = !model.busy,
                    secondaryLabel = if (model.busy) null else "取消",
                    onSecondary = model::cancelImport,
                )
            }
        },
    ) {
        // 确认、重选后从新内容顶部开始，避免短屏沿用上一批预览的滚动位置。
        key(batch) {
            PageColumn {
                BusyBar(model.busy)
                when {
                    state is BookImportState.Done -> ImportResult(state.added, leave, model::cancelImport)
                    batch == null -> PickLocalBooks {
                        BookPickActions("浏览文件", !model.busy, browse) { directory = it }
                    }
                    else -> {
                        if (previews.isNotEmpty()) {
                            SectionLabel("导入预览")
                            Text(
                                "已解析 ${previews.size} 个文件，确认后才会放入书架。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            previews.forEach { row ->
                                ImportPreviewCard(row, alreadyOnShelf(row.imported.book, snapshot.file.books))
                            }
                        }
                        if (batch.problems.isNotEmpty()) {
                            SectionLabel(if (previews.isEmpty()) "没有可导入的书" else "未导入的文件")
                            batch.problems.forEach { problem ->
                                Notice(problem, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad)
                            }
                        }
                        BookPickActions("重新选择", !model.busy, browse) { directory = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookPickActions(fileLabel: String, enabled: Boolean, browse: () -> Unit, onDirectory: (Uri) -> Unit) {
    var issue by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) onDirectory(tree)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SecondaryButton(fileLabel, browse, Modifier.weight(1f), enabled)
        SecondaryButton("扫描目录", {
            issue = null
            try {
                picker.launch(null)
            } catch (_: ActivityNotFoundException) {
                issue = "系统没有可用的目录选择器，请改用文件选择。"
            } catch (_: SecurityException) {
                issue = "系统未允许选择目录，请改用文件选择。"
            }
        }, Modifier.weight(1f), enabled)
    }
    issue?.let { Notice(it, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad) }
}

@Composable
private fun PickLocalBooks(actions: @Composable () -> Unit) {
    GroupCard {
        Column(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 18.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DesignIcon(R.drawable.ic_design_file, modifier = Modifier.size(22.dp))
            Text("选择本地文件", style = GroupTitleStyle)
            Text(
                "TXT / EPUB · 每次最多 $IMPORT_BATCH_LIMIT 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            actions()
        }
    }
    Notice("TXT 不超过 2 MiB，EPUB 不超过 20 MiB，每批合计不超过 32 MiB。文件只在本机解析。")
}

@Composable
private fun ImportResult(added: Int, onBack: () -> Unit, onContinue: () -> Unit) {
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.designColors.success)
                Text(
                    if (added == 0) "所选书籍已在书架中。" else "已将 $added 本书放入书架。",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                "阅读设置和已有笔记没有改动。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("返回", onBack)
                TextActionButton("继续导入", onContinue)
            }
        }
    }
}

@Composable
private fun ImportPreviewCard(row: BookPreview, duplicate: Boolean) {
    val book = row.imported.book
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium)
            Text(
                "${row.fileName} · ${book.author} · ${book.chapters.size} 章 · ${row.charCount} 字 · ${formatBytes(row.bytes.toLong())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (duplicate) StatusPill("书架里已有同名同作者的书，不会重复放入", StatusTone.Neutral)
            val excerpt = importedExcerpt(row.imported.paragraphs)
            if (excerpt.isNotBlank()) {
                Text(excerpt, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
