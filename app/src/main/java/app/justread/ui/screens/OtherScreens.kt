package app.justread.ui.screens

import androidx.compose.runtime.Composable
import app.justread.domain.Book
import app.justread.ui.LibraryViewModel

/**
 * Entry points of the task pages reached from the shell and the reader.
 *
 * The implementations live next to this file so each page can be read on its own:
 * [ImportPage], [SourcePage] with [SourceImportSheet], [NotesPage], [HistoryPage],
 * [BackupPage], [SubscriptionsPage] and [SettingsPage] (which also exposes [ReaderSettingsForm]
 * for the reader's full settings sheet). Shared pieces are in TaskPage.kt and TaskLogic.kt.
 */

@Composable
fun ImportScreen(model: LibraryViewModel, onBack: () -> Unit) {
    ImportPage(model, onBack)
}

@Composable
fun SourceScreen(model: LibraryViewModel, onBack: () -> Unit) {
    SourcePage(model, onBack)
}

@Composable
fun NotesScreen(
    model: LibraryViewModel,
    bookId: String?,
    onBack: () -> Unit,
    onOpen: (Book, Int, Int, Int) -> Unit,
) {
    NotesPage(model, bookId, onBack, onOpen)
}

@Composable
fun HistoryScreen(model: LibraryViewModel, onBack: () -> Unit, onOpen: (Book, Int, Int) -> Unit) {
    HistoryPage(model, onBack, onOpen)
}

@Composable
fun BackupScreen(model: LibraryViewModel, onBack: () -> Unit) {
    BackupPage(model, onBack)
}

@Composable
fun RssScreen(model: LibraryViewModel, onBack: () -> Unit) {
    SubscriptionsPage(model, onBack)
}

@Composable
fun SettingsScreen(model: LibraryViewModel, onBack: () -> Unit) {
    SettingsPage(model, onBack)
}
