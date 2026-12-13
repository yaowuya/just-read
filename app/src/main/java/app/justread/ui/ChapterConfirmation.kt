package app.justread.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.justread.data.ChapterComparison
import app.justread.data.ComparisonPosition
import app.justread.data.ConfirmChapter
import app.justread.data.ConfirmChapterComparison
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** 批量和归档等调用方仍只确认章名，不在这一步读取目标正文。 */
@Composable
internal fun rememberChapterConfirmation(): ConfirmChapter {
    val ask = rememberChapterPrompt<String>("确认对应章节") { description ->
        Text(description, maxLines = 10, overflow = TextOverflow.Ellipsis)
    }
    return { current, target, source ->
        ask(
            "章节位置没有完全匹配。\n当前：${current.take(72)}\n目标：${target.take(72)}\n来源：${source.take(60)}\n\n" +
                "只有确认后才会下载目标正文并替换当前章节。",
        )
    }
}

/** 单书低置信换源在目标正文校验后核对片段，只有点击「使用这章」才接受。 */
@Composable
internal fun rememberChapterComparison(): ConfirmChapterComparison =
    rememberChapterPrompt<ChapterComparison>("核对对应章节") { comparison ->
        ChapterComparisonText(comparison)
    }

@Composable
private fun ChapterComparisonText(comparison: ChapterComparison) {
    Column(
        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("章节位置没有完全匹配，请先核对正文。")
        Text("当前：${comparison.currentChapter}", style = MaterialTheme.typography.titleSmall)
        Text(comparison.currentExcerpt ?: "没有可显示的本地阅读片段。")
        Text("目标：${comparison.targetChapter}", style = MaterialTheme.typography.titleSmall)
        Text("来源：${comparison.source}", style = MaterialTheme.typography.bodySmall)
        Text(comparison.targetExcerpt ?: "没有可显示的目标片段。")
        Text(
            when (comparison.position) {
                ComparisonPosition.Matched -> "已找到对应段落，将按阅读位置定位。"
                ComparisonPosition.Unmatched -> "未找到对应段落，将按原段落序号定位，段内从头开始。"
                ComparisonPosition.Unavailable -> "没有本地阅读锚点，将从目标章开头开始。"
                ComparisonPosition.Reset -> "本次不迁移进度，将从目标章开头开始。"
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private class ChapterPrompt<T>(val value: T, val result: CompletableDeferred<Boolean>)

// 同一个面板只等待一份确认；离开面板或关闭对话框都等同于保留原版。
@Composable
private fun <T> rememberChapterPrompt(title: String, content: @Composable (T) -> Unit): suspend (T) -> Boolean {
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf<ChapterPrompt<T>?>(null) }
    DisposableEffect(Unit) { onDispose { prompt?.result?.complete(false) } }
    prompt?.let { question ->
        AlertDialog(
            onDismissRequest = { question.result.complete(false) },
            title = { Text(title) },
            text = { content(question.value) },
            dismissButton = { TextButton(onClick = { question.result.complete(false) }) { Text("保留原版") } },
            confirmButton = { TextButton(onClick = { question.result.complete(true) }) { Text("使用这章") } },
        )
    }
    return { value ->
        withContext(Dispatchers.Main.immediate) {
            if (!scope.isActive || prompt != null) return@withContext false
            val answer = CompletableDeferred<Boolean>()
            prompt = ChapterPrompt(value, answer)
            try { answer.await() && scope.isActive } finally { prompt = null }
        }
    }
}
