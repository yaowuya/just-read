package app.justread.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.domain.Book
import app.justread.ui.screens.historyChapterIndex

private enum class RecapMode(val label: String) {
    Passage("当前段落"), History("阅读回顾"), Prompts("阅读提示"),
}

@Composable
internal fun ReadingAssistant(
    model: LibraryViewModel,
    book: Book,
    chapterIndex: Int,
    paragraphIndex: Int,
    characterOffset: Int,
    onDismiss: () -> Unit,
    onOpenReference: () -> Unit,
) {
    val library by model.library.collectAsStateWithLifecycle()
    val initialChapter = book.chapters.getOrNull(chapterIndex)
    val current = library.file.books.find { it.id == book.id }
    val chapter = current?.chapters?.getOrNull(chapterIndex)
    val sameChapter = chapter != null && chapter.id == initialChapter?.id &&
        chapter.sourceOf(current) == initialChapter?.sourceOf(book)
    val raw by produceState("", book.id, chapter, paragraphIndex, sameChapter) {
        value = if (sameChapter && chapter.cached) {
            model.paragraphs(book.id, chapter.id).getOrNull(paragraphIndex).orEmpty()
        } else ""
    }
    var mode by rememberSaveable { mutableStateOf(RecapMode.Passage) }
    var question by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    val notes = library.file.notes.filter { it.bookId == book.id &&
        (it.chapterIndex < chapterIndex || (it.chapterIndex == chapterIndex && it.paragraphIndex <= paragraphIndex)) && !it.isBookmark
    }.sortedByDescending { it.createdAt }
    val visits = androidx.compose.runtime.remember(current, library.file.activities, chapterIndex) {
        if (current == null) 0 else library.file.activities.mapNotNull { current.historyChapterIndex(it) }
            .filter { it <= chapterIndex }.distinct().size
    }
    val reference = if (raw.isNotBlank() && sameChapter) "${chapter.title} · 第 ${paragraphIndex + 1} 段" else "本机暂无可核对的原文"
    val quote = shorten(raw, 90)
    val paragraphs = when (mode) {
        RecapMode.Passage -> if (quote.isEmpty()) listOf(reference) else listOf("「$quote」", reference)
        RecapMode.History -> buildList {
            add("本机记录了 $visits 个章节的阅读足迹。")
            add("当前进度及之前有 ${notes.size} 条笔记。")
            notes.firstOrNull()?.body?.let { add("最近笔记：${shorten(it, 120)}") }
        }
        RecapMode.Prompts -> if (quote.isEmpty()) listOf(reference) else listOf(
            "「$quote」", "这一段写到了哪些人、事或景物？哪一句让你停下来多读了一遍？",
        )
    }
    val result = (listOf(asked.ifBlank { mode.label }) + paragraphs).joinToString("\n")
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本地阅读助手") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("根据当前原文、阅读足迹和本机笔记回顾。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecapMode.entries.forEach { item ->
                        FilterChip(mode == item, { mode = item; asked = "" }, label = { Text(item.label) })
                    }
                }
                if (asked.isNotEmpty()) Text(asked, style = MaterialTheme.typography.titleMedium)
                paragraphs.forEach { Text(it) }
                if (asked.isNotEmpty()) Text("回答范围为这本书已保存的阅读数据。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(question, { question = it.take(180) }, Modifier.fillMaxWidth(), label = { Text("想回顾什么？") })
                Row {
                    TextButton(enabled = question.isNotBlank(), onClick = {
                        asked = question.trim()
                        mode = when {
                            listOf("回顾", "笔记", "进度").any { it in asked } -> RecapMode.History
                            listOf("概念", "说法", "留意").any { it in asked } -> RecapMode.Prompts
                            else -> RecapMode.Passage
                        }
                        question = ""
                    }) { Text("查看") }
                    TextButton(enabled = sameChapter && raw.isNotBlank(), onClick = onOpenReference) { Text("回到原文") }
                }
            }
        },
        dismissButton = { TextButton(onClick = {
            clipboard.setText(AnnotatedString(result))
            model.message = "已复制到剪贴板。"
        }) { Text("复制") } },
        confirmButton = { TextButton(enabled = sameChapter && raw.isNotBlank() && !model.busy, onClick = {
            model.addThought(book.id, chapterIndex, paragraphIndex, shorten(raw, 240, suffix = ""), result, characterOffset)
            onDismiss()
        }) { Text("保存到笔记") } },
    )
}

private fun shorten(text: String, size: Int, suffix: String = "…"): String {
    val flattened = text.trim().replace(Regex("\\s+"), " ")
    if (flattened.length <= size) return flattened
    val end = if (flattened[size].isLowSurrogate()) size - 1 else size
    return flattened.substring(0, end) + suffix
}
