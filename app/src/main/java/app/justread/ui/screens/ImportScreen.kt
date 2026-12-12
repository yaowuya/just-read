package app.justread.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.importing.ImportedBook
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel

private data class PickedDoc(
    val uri: Uri,
    val name: String,
    val size: Long,
    val verdict: PickVerdict,
)

/**
 * Local file import: system picker, staged preview, explicit confirmation.
 * Nothing is written to the shelf until the reader confirms, and cancelling keeps the page open.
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
        model.cancelImport()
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
                    secondaryLabel = "取消",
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
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    DesignIcon(
                        R.drawable.ic_design_folder,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Text("把你的书，带进来", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "喜欢的文字，不必重新寻找。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GroupCard {
                TaskRow(
                    icon = R.drawable.ic_design_folder,
                    title = "选择本地文件",
                    subtitle = "TXT / EPUB · 每次最多 $IMPORT_BATCH_LIMIT 个",
                    enabled = !model.busy,
                    onClick = {
                        awaitingPick = true
                        picker.launch(
                            arrayOf("text/plain", "application/epub+zip", "application/zip", "application/octet-stream"),
                        )
                    },
                )
            }
            Notice("TXT 不超过 2 MiB，EPUB 不超过 20 MiB。文件只在本机解析，不上传。导入不会改动阅读设置和已有笔记。")
            pickError?.let { Notice(it, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad) }
            stageError?.let { Notice(it, icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad) }
            if (rejected.isNotEmpty()) {
                SectionLabel("需要处理的文件")
                GroupCard {
                    rejected.forEachIndexed { index, doc ->
                        if (index > 0) androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("已放入书架。", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "阅读设置和已有笔记没有改动。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onBack) { Text("返回") }
                            TextButton(onClick = { done = false }) { Text("继续导入") }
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
