package app.justread.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import app.justread.data.ConfirmChapter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private class ChapterPrompt(val description: String, val result: CompletableDeferred<Boolean>)

/** Owned by the open source chooser. Leaving the screen always declines a pending switch. */
@Composable
internal fun rememberChapterConfirmation(): ConfirmChapter {
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf<ChapterPrompt?>(null) }
    DisposableEffect(Unit) { onDispose { prompt?.result?.complete(false) } }
    prompt?.let { question ->
        AlertDialog(
            onDismissRequest = { question.result.complete(false) },
            title = { Text("确认对应章节") },
            text = { Text(question.description, maxLines = 10, overflow = TextOverflow.Ellipsis) },
            dismissButton = { TextButton(onClick = { question.result.complete(false) }) { Text("保留原版") } },
            confirmButton = { TextButton(onClick = { question.result.complete(true) }) { Text("使用这章") } },
        )
    }
    return { current, target, source ->
        withContext(Dispatchers.Main.immediate) {
            if (!scope.isActive || prompt != null) return@withContext false
            val answer = CompletableDeferred<Boolean>()
            prompt = ChapterPrompt("书目或章节没有完全匹配。\n当前：${current.take(48)}\n目标：${target.take(48)}\n来源：${source.take(60)}", answer)
            try { answer.await() } finally { prompt = null }
        }
    }
}
