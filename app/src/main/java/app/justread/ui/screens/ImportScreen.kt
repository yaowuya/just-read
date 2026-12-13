package app.justread.ui.screens

import android.net.Uri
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.importing.ImportedBook
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel
import app.justread.ui.PrimaryButton
import app.justread.ui.SecondaryButton
import app.justread.ui.TextActionButton
import app.justread.ui.theme.GroupTitleStyle
import app.justread.ui.theme.designColors

private data class PickedDoc(
    val uri: Uri,
    val name: String,
    val size: Long,
    val verdict: PickVerdict,
)

/**
 * Imports local TXT and EPUB through the system picker. Cancelling the picker keeps the current
 * preview, and an explicit confirmation is required to put the staged books on the shelf.
 */
@Composable
internal fun ImportPage(model: LibraryViewModel, onBack: () -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val staged = model.stagedBooks
    var awaitingPick by rememberSaveable { mutableStateOf(false) }
    var accepted by remember { mutableStateOf<List<PickedDoc>>(emptyList()) }
    var rejected by remember { mutableStateOf<List<PickedDoc>>(emptyList()) }
    var pickError by remember { mutableStateOf<String?>(null) }
    var stageError by remember { mutableStateOf<String?>(null) }
    var staging by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val expected = awaitingPick
        awaitingPick = false
        if (!expected || uris.isEmpty()) return@rememberLauncherForActivityResult
        // 收到新批次后旧预览即失效，即使这次的文件检查失败也不能确认上一批。
        model.cancelImport()
        val docs = uris.map { uri ->
            val (name, size) = documentInfo(context, uri)
            PickedDoc(uri, name, size, classifyPick(name, size))
        }
        done = false
        stageError = null
        if (docs.size > IMPORT_BATCH_LIMIT) {
            accepted = emptyList()
            rejected = emptyList()
            pickError = "一次最多选择 $IMPORT_BATCH_LIMIT 个文件，这次选了 ${docs.size} 个。请重新选择。"
            return@rememberLauncherForActivityResult
        }
        val usable = docs.filter { it.verdict == PickVerdict.Ok }
        accepted = usable
        rejected = docs.filter { it.verdict != PickVerdict.Ok }
        if (usable.isEmpty()) {
            pickError = "没有可以导入的文件。"
            return@rememberLauncherForActivityResult
        }
        if (usable.sumOf { it.size.coerceAtLeast(0L) } > IMPORT_BATCH_LIMIT_BYTES) {
            accepted = emptyList()
            pickError = "这一批文件合计不能超过 32 MiB，请分批导入。"
            return@rememberLauncherForActivityResult
        }
        pickError = null
        staging = true
        model.stageImport(usable.map { it.uri })
    }

    LaunchedEffect(staging, model.busy, staged) {
        if (staging && !model.busy) {
            staging = false
            if (staged == null) stageError = "没有读到可导入的书。请检查文件内容后重新选择。"
        }
    }
    LaunchedEffect(confirming, model.busy, staged) {
        if (confirming && !model.busy) {
            confirming = false
            if (staged == null) {
                done = true
                accepted = emptyList()
                rejected = emptyList()
            } else {
                stageError = "这次没有放入书架，已保留预览。可以重试。"
            }
        }
    }

    TaskPage(
        title = "导入书籍",
        onBack = onBack,
        bottomBar = {
            if (staged != null) {
                StickyActions(
                    primaryLabel = if (confirming) "正在放入…" else "放入书架",
                    onPrimary = {
                        stageError = null
                        confirming = true
                        model.confirmImport()
                    },
                    primaryEnabled = !model.busy && !confirming,
                    secondaryLabel = if (model.busy || confirming) null else "取消",
                    onSecondary = {
                        model.cancelImport()
                        accepted = emptyList()
                        rejected = emptyList()
                        stageError = null
                    },
                )
            }
        },
    ) {
        PageColumn {
            BusyBar(model.busy)
            GroupCard {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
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
                    SecondaryButton(
                        label = "浏览文件",
                        enabled = !model.busy,
                        onClick = {
                            awaitingPick = true
                            picker.launch(
                                arrayOf("text/plain", "application/epub+zip", "application/zip", "application/octet-stream"),
                            )
                        },
                    )
                }
            }
            Notice("TXT 不超过 2 MiB，EPUB 不超过 20 MiB，每批合计不超过 32 MiB。文件只在本机解析。")
            pickError?.let { Notice(it, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad) }
            stageError?.let { Notice(it, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad) }
            if (rejected.isNotEmpty()) {
                SectionLabel("需要处理的文件")
                GroupCard {
                    rejected.forEachIndexed { index, doc ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(doc.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when (doc.verdict) {
                                    PickVerdict.TooLarge -> "文件超过大小上限（${formatBytes(doc.size)}）。"
                                    else -> "只支持 TXT 和 EPUB，这个格式不会导入。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
            if (done) {
                GroupCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.designColors.success)
                            Text("已放入书架。", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "阅读设置和已有笔记没有改动。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrimaryButton("返回", onBack)
                            TextActionButton("继续导入", { done = false })
                        }
                    }
                }
            }
            if (staged != null) {
                SectionLabel("导入预览")
                Text(
                    "${staged.size} 个文件已解析，确认后才会放入书架。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                staged.forEachIndexed { index, imported ->
                    ImportPreviewCard(
                        imported = imported,
                        fileName = accepted.getOrNull(index)?.name,
                        size = accepted.getOrNull(index)?.size ?: -1L,
                        duplicate = alreadyOnShelf(imported.book, snapshot.file.books),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportPreviewCard(imported: ImportedBook, fileName: String?, size: Long, duplicate: Boolean) {
    val book = imported.book
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    if (!fileName.isNullOrBlank()) append("$fileName · ")
                    append("${book.author} · ${book.chapters.size} 章 · ${importedCharCount(imported.paragraphs)} 字")
                    if (size >= 0L) append(" · ${formatBytes(size)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (duplicate) StatusPill("书架里已有同名同作者的书，不会重复放入", StatusTone.Neutral)
            val excerpt = importedExcerpt(imported.paragraphs)
            if (excerpt.isNotBlank()) {
                Text(
                    excerpt,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
