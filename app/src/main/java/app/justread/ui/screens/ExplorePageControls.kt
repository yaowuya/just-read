package app.justread.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import app.justread.ui.LibraryViewModel
import app.justread.ui.TextActionButton

/** 保留追加式翻页；刷新和指定页跳转只在用户主动点击后请求。 */
@Composable
internal fun ExplorePageControls(model: LibraryViewModel) {
    val number = model.explorePageNumber
    var editing by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextActionButton("收起结果", model::closeExplore)
        TextActionButton("刷新", { model.goToExplorePage(number) }, enabled = !model.busy)
        if (model.explorePaged) {
            TextActionButton("第 $number 页 ▾", { editing = true }, enabled = !model.busy)
            if (model.exploreHasNext) TextActionButton("下一页", model::nextExplore, enabled = !model.busy)
        }
    }
    if (editing && model.explorePaged) {
        var input by rememberSaveable(number) { mutableStateOf("") }
        val page = input.toIntOrNull() ?: 0
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("跳到指定页") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) input = it },
                    label = { Text("页码（1–9999）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextActionButton("跳转", { editing = false; model.goToExplorePage(page) }, enabled = page > 0 && !model.busy)
            },
            dismissButton = { TextActionButton("取消", { editing = false }) },
        )
    }
}
