package app.justread.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.justread.domain.ReaderMark
import app.justread.ui.LibraryViewModel

/** Keep the exact confirmed record for undo. Never convert a mark into a bookmark. */
internal class MarkRemoval {
    var pending by mutableStateOf<ReaderMark?>(null)
    var removed by mutableStateOf<ReaderMark?>(null)

    @Composable
    fun Controls(model: LibraryViewModel, onDismiss: () -> Unit = {}) {
        pending?.let { mark ->
            ConfirmDialog(
                title = "删除这条标注？",
                body = "只删除本机标注和备注，不影响正文、书签或阅读进度。删除后可以撤销。",
                confirmLabel = "删除", danger = true,
                onConfirm = {
                    pending = null
                    model.deleteMark(mark) { removed = mark }
                },
                onDismiss = { pending = null },
            )
        }
        removed?.let { mark ->
            UndoBar(
                message = "已删除标注。",
                onUndo = { if (!model.busy) model.deleteMark(mark, undo = true) { removed = null } },
                onDismiss = { removed = null; onDismiss() },
            )
        }
    }
}
