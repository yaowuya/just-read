package app.justread.ui

import androidx.activity.compose.LocalActivity
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.justread.domain.Book
import app.justread.source.SearchHit
import app.justread.ui.reader.ReaderScreen
import app.justread.ui.screens.BackupScreen
import app.justread.ui.screens.BookDetails
import app.justread.ui.screens.HistoryScreen
import app.justread.ui.screens.ImportScreen
import app.justread.ui.screens.NotesScreen
import app.justread.ui.screens.RemoteBookDialog
import app.justread.ui.screens.RssScreen
import app.justread.ui.screens.SearchScreen
import app.justread.ui.screens.SettingsPage
import app.justread.ui.screens.ShellScreen
import app.justread.ui.screens.SourcePage
import app.justread.ui.screens.WelcomeScreen
import app.justread.ui.theme.JustReadTheme

@Composable
fun JustReadRoot(model: LibraryViewModel) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    JustReadTheme(snapshot.file.appearance) {
        val nav = rememberNavController()
        val route by nav.currentBackStackEntryAsState()
        val snackbar = remember { SnackbarHostState() }
        val message = model.message
        val reader = route?.destination?.route?.startsWith("reader/") == true
        val darkBars = isNight() || (reader && snapshot.file.settings.theme == "dark")
        val window = LocalActivity.current?.window
        SideEffect {
            if (window != null) WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !darkBars
                isAppearanceLightNavigationBars = !darkBars
            }
        }
        LaunchedEffect(message) {
            if (!message.isNullOrBlank()) {
                snackbar.showSnackbar(message)
                if (model.message == message) model.clearMessage()
            }
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(snackbar, Modifier.navigationBarsPadding().padding(bottom = if (route?.destination?.route == "shell") 74.dp else 0.dp))
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (!snapshot.loaded) {
                    androidx.compose.foundation.layout.Column(Modifier.align(Alignment.Center).padding(24.dp)) {
                        Text(snapshot.failure ?: "正在打开书架…")
                        if (snapshot.failure != null) androidx.compose.material3.Button(onClick = model::retryLibrary) { Text("重试") }
                    }
                } else {
                    var remote by remember { mutableStateOf<SearchHit?>(null) }
                    val start = remember(nav) { if (snapshot.file.welcomeDone) "shell" else "welcome" }
                    LaunchedEffect(snapshot.file.welcomeDone, route) {
                        if (snapshot.file.welcomeDone && route?.destination?.route == "welcome") {
                            nav.navigate("shell") { popUpTo("welcome") { inclusive = true } }
                        }
                    }
                    NavHost(navController = nav, startDestination = start) {
                        composable("welcome") {
                            WelcomeScreen(onEmpty = { model.chooseWelcome(false) }, onSamples = { model.chooseWelcome(true) })
                        }
                        composable("shell") {
                            ShellScreen(model,
                                onImport = { nav.navigate("import") },
                                onSources = { nav.navigate("sources") },
                                onImportSources = { nav.navigate("sources/import") },
                                onNotes = { nav.navigate("notes") },
                                onHistory = { nav.navigate("history") },
                                onOffline = { nav.navigate("offline") },
                                onAbout = { nav.navigate("about") },
                                onBackup = { nav.navigate("backup") },
                                onRss = { nav.navigate("rss") },
                                onSettings = { nav.navigate("settings") },
                                onSearch = { shelfOnly -> nav.navigate("search/$shelfOnly") },
                                onDetails = nav::details,
                                onRemote = { remote = it },
                                onOpenBook = { nav.read(it, it.chapterIndex, it.paragraphIndex, it.characterOffset) },
                            )
                        }
                        composable("search/{shelfOnly}", arguments = listOf(navArgument("shelfOnly") { type = NavType.BoolType })) { entry ->
                            SearchScreen(model, entry.arguments?.getBoolean("shelfOnly") == true, onBack = { nav.popBackStack() },
                                onDetails = nav::details, onRemote = { remote = it }, onSources = { nav.navigate("sources") })
                        }
                        composable("detail/{bookId}", arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
                            BookDetails(model, entry.arguments?.getString("bookId").orEmpty(), onBack = { nav.popBackStack() }, onRead = nav::read)
                        }
                        composable("reader/{bookId}/{chapter}/{paragraph}/{offset}", arguments = listOf(
                            navArgument("bookId") { type = NavType.StringType },
                            navArgument("chapter") { type = NavType.IntType },
                            navArgument("paragraph") { type = NavType.IntType },
                            navArgument("offset") { type = NavType.IntType },
                        )) { entry ->
                            ReaderScreen(model,
                                bookId = entry.arguments?.getString("bookId").orEmpty(),
                                initialChapter = entry.arguments?.getInt("chapter") ?: -1,
                                initialParagraph = entry.arguments?.getInt("paragraph") ?: -1,
                                onBack = { nav.popBackStack() },
                                initialOffset = entry.arguments?.getInt("offset") ?: 0,
                            )
                        }
                        composable("import") { ImportScreen(model, onBack = { nav.popBackStack() }) }
                        composable("sources") { SourcePage(model, onBack = { nav.popBackStack() }) }
                        composable("sources/import") { SourcePage(model, onBack = { nav.popBackStack() }, initialImport = true) }
                        composable("notes") { NotesScreen(model, bookId = null, onBack = { nav.popBackStack() }, onOpen = nav::read) }
                        composable("history") { HistoryScreen(model, onBack = { nav.popBackStack() }, onOpen = { book, c, p ->
                            nav.read(book, c, p, if (c == book.chapterIndex && p == book.paragraphIndex) book.characterOffset else 0)
                        }) }
                        composable("offline") { OfflineLibrary(model, onBack = { nav.popBackStack() }, onBook = nav::details) }
                        composable("about") { AboutReading(onBack = { nav.popBackStack() }) }
                        composable("backup") { BackupScreen(model, onBack = { nav.popBackStack() }) }
                        composable("rss") { RssScreen(model, onBack = { nav.popBackStack() }) }
                        composable("settings") {
                            SettingsPage(model, onBack = { nav.popBackStack() }, onSources = { nav.navigate("sources") },
                                onBackup = { nav.navigate("backup") })
                        }
                    }
                    remote?.let { hit ->
                        RemoteBookDialog(hit, model, onDismiss = { remote = null }) { book, chapter ->
                            if (remote == hit) {
                                remote = null
                                if (chapter == null) nav.details(book.id) else nav.read(book, chapter, 0, 0)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun NavController.details(id: String) {
    navigate("detail/${Uri.encode(id)}") { launchSingleTop = true }
}

private fun NavController.read(book: Book, chapter: Int, paragraph: Int, offset: Int) {
    navigate("reader/${Uri.encode(book.id)}/$chapter/$paragraph/$offset") { launchSingleTop = true }
}
