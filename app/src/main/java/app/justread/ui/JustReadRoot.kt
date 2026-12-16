package app.justread.ui

import androidx.activity.compose.LocalActivity
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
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
import app.justread.domain.paletteOf
import app.justread.ui.reader.ReaderScreen
import app.justread.ui.screens.BackupScreen
import app.justread.ui.screens.BookDetails
import app.justread.ui.screens.HistoryScreen
import app.justread.ui.screens.ImportScreen
import app.justread.ui.screens.NotesScreen
import app.justread.ui.screens.RemoteBook
import app.justread.ui.screens.RemoteBookPage
import app.justread.ui.screens.RssScreen
import app.justread.ui.screens.SearchScreen
import app.justread.ui.screens.SettingsPage
import app.justread.ui.screens.ShellScreen
import app.justread.ui.screens.SourcePage
import app.justread.ui.theme.JustReadTheme
import app.justread.ui.theme.LocalNarrowLayout
import app.justread.ui.theme.NarrowBreakpoint

private const val ReaderReturnDurationMs = 200
private const val ReaderReturnFadeMs = 140

/** 书架与发现共用搜索页，启动只读取当前用户的书库。阅读页的系统栏图标与保存的纸色配对。 */
@Composable
fun JustReadRoot(model: LibraryViewModel) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    JustReadTheme(snapshot.file.appearance) { NarrowLayoutProvider {
        val nav = rememberNavController()
        val route by nav.currentBackStackEntryAsState()
        val snackbar = remember { SnackbarHostState() }
        val message = model.message
        val reader = route?.destination?.route?.startsWith("reader/") == true
        val readerPalette = if (reader) paletteOf(snapshot.file.settings.theme) else null
        val darkBars = readerPalette?.dark ?: isNight()
        val barBackground = readerPalette?.background?.toInt() ?: MaterialTheme.colorScheme.background.toArgb()
        val window = LocalActivity.current?.window
        // Activity 会在系统明暗变化时重设系统栏，即使当前外观固定，也要恢复这里的图标对比度。
        val uiMode = LocalConfiguration.current.uiMode
        LaunchedEffect(window, darkBars, barBackground, uiMode) {
            if (window != null) {
                // Android 8–9 的三键导航有不透明底，不能保留由系统明暗决定的遮罩。
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < 29) window.navigationBarColor = barBackground
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkBars
                    isAppearanceLightNavigationBars = !darkBars
                }
            }
        }
        // 阅读器会在正文上方显示自己的轻提示；全局 Snackbar 只在其他页面接管。
        LaunchedEffect(message, reader) {
            if (!reader && !message.isNullOrBlank()) {
                snackbar.showSnackbar(message)
                if (model.message == message) model.clearMessage()
            }
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier.navigationBarsPadding()
                        .padding(bottom = if (route?.destination?.route == "shell") 74.dp else 0.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) { data ->
                    DesignToast(
                        message = data.visuals.message,
                        actionLabel = data.visuals.actionLabel,
                        onAction = data::performAction,
                        onDismiss = if (data.visuals.withDismissAction) data::dismiss else null,
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (!snapshot.loaded) {
                    androidx.compose.foundation.layout.Column(Modifier.align(Alignment.Center).padding(24.dp)) {
                        Text(snapshot.failure ?: "正在打开书架…")
                        if (snapshot.failure != null) androidx.compose.material3.Button(onClick = model::retryLibrary) { Text("重试") }
                    }
                } else {
                    var remote by remember { mutableStateOf<RemoteBook?>(null) }
                    NavHost(
                        navController = nav,
                        startDestination = "shell",
                        predictivePopEnterTransition = { _ ->
                            if (initialState.destination.route?.startsWith("reader/") == true) {
                                slideIntoContainer(
                                    AnimatedContentTransitionScope.SlideDirection.End,
                                    tween(ReaderReturnDurationMs),
                                ) + fadeIn(tween(ReaderReturnFadeMs))
                            } else {
                                // 其他页面沿用 NavHost 的默认预测返回入场。
                                fadeIn(spring(stiffness = 1600f))
                            }
                        },
                        predictivePopExitTransition = { _ ->
                            if (initialState.destination.route?.startsWith("reader/") == true) {
                                slideOutOfContainer(
                                    AnimatedContentTransitionScope.SlideDirection.End,
                                    tween(ReaderReturnDurationMs),
                                ) + fadeOut(tween(ReaderReturnFadeMs))
                            } else {
                                // 其他页面沿用 NavHost 的默认预测返回退场。
                                scaleOut(targetScale = 0.7f)
                            }
                        },
                    ) {
                        composable("shell",
                            exitTransition = {
                                if (targetState.destination.route?.startsWith("reader/") == true) {
                                    slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(320)) + fadeOut(tween(220))
                                } else fadeOut(tween(700))
                            },
                            popEnterTransition = {
                                if (initialState.destination.route?.startsWith("reader/") == true) {
                                    slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(ReaderReturnDurationMs)) + fadeIn(tween(ReaderReturnFadeMs))
                                } else fadeIn(tween(700))
                            },
                        ) {
                            ShellScreen(model,
                                onImport = { nav.navigate("import") },
                                onSources = { nav.navigate("sources") },
                                onImportSources = { nav.navigate("sources/import") },
                                onNotes = { nav.navigate("notes") },
                                onNotesForBook = { nav.navigate("notes/${Uri.encode(it)}") },
                                onHistory = { nav.navigate("history") },
                                onOffline = { nav.navigate("offline") },
                                onAbout = { nav.navigate("about") },
                                onBackup = { nav.navigate("backup") },
                                onRss = { nav.navigate("rss") },
                                onSettings = { nav.navigate("settings") },
                                onSearch = { nav.navigate("search") },
                                onDetails = nav::details,
                                onRemote = { remote = RemoteBook(it) },
                                onOpenBook = { nav.read(it, it.chapterIndex, it.paragraphIndex, it.characterOffset) },
                            )
                        }
                        composable("search") {
                            SearchScreen(model, onBack = { nav.popBackStack() },
                                onDetails = nav::details, onRemote = { remote = it }, onSources = { nav.navigate("sources") })
                        }
                        composable("detail/{bookId}", arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
                            BookDetails(model, entry.arguments?.getString("bookId").orEmpty(), onBack = { nav.popBackStack() }, onRead = nav::read,
                                onSources = { nav.navigate("sources") })
                        }
                        composable("reader/{bookId}/{chapter}/{paragraph}/{offset}", arguments = listOf(
                            navArgument("bookId") { type = NavType.StringType },
                            navArgument("chapter") { type = NavType.IntType },
                            navArgument("paragraph") { type = NavType.IntType },
                            navArgument("offset") { type = NavType.IntType },
                        ),
                            enterTransition = {
                                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(320)) + fadeIn(tween(220))
                            },
                            exitTransition = {
                                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(320)) + fadeOut(tween(220))
                            },
                            popEnterTransition = {
                                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(320)) + fadeIn(tween(220))
                            },
                            popExitTransition = {
                                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(ReaderReturnDurationMs)) + fadeOut(tween(ReaderReturnFadeMs))
                            },
                        ) { entry ->
                            ReaderScreen(model,
                                bookId = entry.arguments?.getString("bookId").orEmpty(),
                                initialChapter = entry.arguments?.getInt("chapter") ?: -1,
                                initialParagraph = entry.arguments?.getInt("paragraph") ?: -1,
                                onBack = { nav.popBackStack() },
                                initialOffset = entry.arguments?.getInt("offset") ?: 0,
                                onManageSources = { nav.navigate("sources") },
                            )
                        }
                        composable("import") { ImportScreen(model, onBack = { nav.popBackStack() }) }
                        composable("sources") { SourcePage(model, onBack = { nav.popBackStack() }) }
                        composable("sources/import") { SourcePage(model, onBack = { nav.popBackStack() }, initialImport = true) }
                        composable("notes") { NotesScreen(model, bookId = null, onBack = { nav.popBackStack() }, onOpen = nav::read) }
                        composable("notes/{bookId}", arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
                            NotesScreen(
                                model,
                                bookId = entry.arguments?.getString("bookId"),
                                onBack = { nav.popBackStack() },
                                onOpen = nav::read,
                            )
                        }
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
                    remote?.let { target ->
                        RemoteBookPage(target, model, onBack = { remote = null }) { book, chapter, paragraph, offset ->
                            if (remote == target) {
                                remote = null
                                if (chapter == null) nav.details(book.id) else nav.read(book, chapter, paragraph, offset)
                            }
                        }
                    }
                }
            }
        }
    } // Scaffold
    } // NarrowLayoutProvider
} // JustReadTheme

/**
 * 根节点按可用宽度提供窄屏标记（宽度 ≤ 370dp），页面据此取窄屏数值。
 * 只包住现有内容，不改变导航与页面逻辑。
 */
@Composable
private fun NarrowLayoutProvider(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalNarrowLayout provides (maxWidth <= NarrowBreakpoint), content = content)
    }
}

private fun NavController.details(id: String) {
    navigate("detail/${Uri.encode(id)}") { launchSingleTop = true }
}

private fun NavController.read(book: Book, chapter: Int, paragraph: Int, offset: Int) {
    navigate("reader/${Uri.encode(book.id)}/$chapter/$paragraph/$offset") { launchSingleTop = true }
}
