package app.justread.ui.screens

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.justread.data.validBookRemark
import app.justread.domain.Book
import app.justread.domain.MAX_BOOK_REMARK
import app.justread.ui.DesignField
import app.justread.ui.LibraryViewModel
import app.justread.ui.TextActionButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.IOException

/** 清空只改草稿。取消直接丢弃，提交后仅在书库保存成功的回调里关闭。 */
@Composable
internal fun BookRemarkDialog(book: Book, model: LibraryViewModel, onClose: () -> Unit) {
    var draft by rememberSaveable(book.id) { mutableStateOf(book.remark) }
    var submitted by remember { mutableStateOf(false) }
    val saving = submitted && model.busy
    val count = draft.codePointCount(0, draft.length)
    val valid = validBookRemark(draft)
    val error = when {
        !valid -> "最多 $MAX_BOOK_REMARK 个字，不能包含空字符。"
        submitted && !saving -> "保存失败，请重试。"
        else -> null
    }
    fun update(value: String) {
        if (saving) return
        draft = value
        submitted = false
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text("整书备注") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DesignField(
                    value = draft,
                    onValueChange = ::update,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 168.dp).semantics { contentDescription = "备注内容" },
                    placeholder = "写下对这本书的想法",
                    singleLine = false,
                    minLines = 3,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("$count / $MAX_BOOK_REMARK", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextActionButton("清空", { update("") }, enabled = draft.isNotEmpty() && !saving)
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        dismissButton = { TextActionButton("取消", onClose, enabled = !saving) },
        confirmButton = {
            TextActionButton(if (saving) "保存中…" else "保存", onClick = {
                submitted = true
                model.saveBookRemark(book.id, draft, onSaved = onClose)
            }, enabled = valid && !model.busy && draft.trim() != book.remark)
        },
    )
}

private enum class ExportStep { Checking, Choosing, Writing }

/** 预检后只让用户选择一次保存位置，取消或离开页面会终止当前导出。 */
@Composable
internal fun BookTextExportDialog(book: Book, model: LibraryViewModel, onClose: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    var step by rememberSaveable(book.id) { mutableStateOf(ExportStep.Checking) }
    var prepared by remember(book) { mutableStateOf<LocalBookText?>(null) }
    var target by remember(book.id) { mutableStateOf<Uri?>(null) }
    var activeTask by remember { mutableStateOf<Job?>(null) }
    val contract = remember { CreateLocalDocument("text/plain") }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        if (uri == null) onClose() else {
            target = uri
            step = ExportStep.Writing
        }
    }
    if (step == ExportStep.Choosing) return
    LaunchedEffect(book.id, step) {
        activeTask = coroutineContext.job
        val message = try {
            if (step == ExportStep.Checking) {
                val text = withContext(Dispatchers.IO) { LocalBookText.prepare(book, model::paragraphs) }
                prepared = text
                step = ExportStep.Choosing
                picker.launch(text.fileName)
                return@LaunchedEffect
            }
            resolver.writeBookText(target, prepared, book, model)
            "已导出 TXT。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: ActivityNotFoundException) {
            "设备上没有可用的文件选择器。"
        } catch (failure: Exception) {
            if (step == ExportStep.Checking && failure is IllegalStateException) failure.message ?: "无法读取正文。"
            else "导出失败，请检查本地正文和保存位置后重试。"
        }
        ensureActive()
        model.message = message
        onClose()
    }
    fun cancelExport() {
        // 立即取消，避免用户已点取消而界面尚未离开组合时仍发布成功提示。
        activeTask?.cancel()
        if (step == ExportStep.Writing) model.message = "已取消导出，所选位置可能保留不完整的文件。"
        onClose()
    }
    AlertDialog(
        onDismissRequest = ::cancelExport,
        title = { Text(if (step == ExportStep.Checking) "正在检查正文…" else "正在导出 TXT…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("只导出章节标题和原文，不含备注或笔记。")
            }
        },
        confirmButton = { TextActionButton("取消", ::cancelExport) },
    )
}

private suspend fun ContentResolver.writeBookText(uri: Uri?, prepared: LocalBookText?, book: Book, model: LibraryViewModel) {
    // 选文件期间重建页面可重新预检。写入途中重建则不重用旧 URI，避免重复覆盖。
    val destination = uri ?: throw IOException()
    withContext(Dispatchers.IO) {
        val text = prepared ?: LocalBookText.prepare(book, model::paragraphs)
        val stream = openOutputStream(destination, "wt") ?: throw IOException()
        text.writeTo(stream)
    }
}
