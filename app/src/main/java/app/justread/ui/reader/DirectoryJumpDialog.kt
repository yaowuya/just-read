package app.justread.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.justread.domain.Book

/** 按完整目录的序号预览标题。定位仅滚动目录，明确选择阅读才打开可读章节。 */
@Composable
internal fun DirectoryJumpDialog(
    book: Book,
    directory: ChapterDirectory,
    allowVolumes: Boolean,
    onLocate: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var number by rememberSaveable { mutableStateOf("") }
    val index = directory.indexForNumber(number)
    val chapter = index?.let { book.chapters[it] }
    val readable = chapter?.canOpenFromDirectory(book, allowVolumes) == true
    val invalid = number.isNotEmpty() && index == null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurfaceVariant,
        title = { Text("按章号跳转") },
        text = {
            val focus = remember { FocusRequester() }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    number, { number = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("目录序号（1 至 ${book.chapters.size}）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, isError = invalid,
                )
                when {
                    invalid -> Text("请输入范围内的整数", color = colors.error)
                    chapter == null -> Text("按目录左侧的序号查找，倒序和筛选不改变序号。")
                    else -> {
                        Text(chapter.catalogLabel.ifBlank { "第 ${index + 1} 章" }, color = colors.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!readable) Text("这一项只能在目录中定位。")
                    }
                }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Row {
                TextButton(onClick = { index?.let(onLocate) }, enabled = index != null) { Text("定位") }
                TextButton(onClick = { index?.let(onOpen) }, enabled = readable) { Text("阅读") }
            }
        },
    )
}
