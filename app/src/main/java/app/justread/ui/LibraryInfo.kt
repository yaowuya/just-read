package app.justread.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.domain.ActivityEntry
import app.justread.ui.theme.bodyGutter

/** 与书库写入和恢复时的保留上限一致。 */
internal const val READING_HISTORY_LIMIT = 200

/** 先确定最近的足迹，再做书籍、日期或事件筛选，确保各入口的统计范围一致。 */
internal fun recentReadingEntries(entries: List<ActivityEntry>): List<ActivityEntry> =
    entries.sortedByDescending { it.at }.take(READING_HISTORY_LIMIT)

/** null 表示没有可用的前台计时。打开即退出的 0 毫秒仍是一次计时。 */
internal fun measuredReadingMillis(entries: List<ActivityEntry>): Long? =
    entries.mapNotNull { it.durationMillis }.takeIf { it.isNotEmpty() }?.sum()

/** 「我的」只在全部足迹都来自旧版时沿用相邻间隔估时，避免将暂停时间重复计入。 */
internal fun estimatedReadingMinutes(entries: List<ActivityEntry>): Long {
    val recent = recentReadingEntries(entries)
    val millis = measuredReadingMillis(recent) ?: recent.zipWithNext()
        .sumOf { (end, start) -> (end.at - start.at).takeIf { it in 1..1_800_000L } ?: 0L }
    return millis / 60_000L
}

@Composable
internal fun OfflineLibrary(model: LibraryViewModel, onBack: () -> Unit, onBook: (String) -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val cached = remember(snapshot.file.books) {
        snapshot.file.books.mapNotNull { book ->
            val count = book.chapters.count { it.cached }
            if (count > 0) book to count else null
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TaskHeading("离线内容", onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 12.dp)) {
            if (cached.isEmpty()) item { Text("暂无可离线阅读的正文。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(cached, key = { it.first.id }) { (book, count) ->
                DesignRow(R.drawable.ic_design_download, book.title, "$count 章已保存在本机") { onBook(book.id) }
            }
        }
    }
}

@Composable
internal fun AboutReading(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TaskHeading("帮助与关于", onBack)
        LazyColumn(contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                SectionTitle("阅读手势")
                Text("点正文左右两侧翻页，点中间打开工具。目录、换源、笔记和排版都在底部。", Modifier.padding(top = 6.dp))
            }
            item {
                SectionTitle("书源与内容")
                Text("首次安装时书架为空。在「发现」导入自己的书源后搜书，或直接导入 TXT / EPUB 文件。", Modifier.padding(top = 6.dp))
            }
            item {
                SectionTitle("阅读数据")
                Text(
                    "书架、阅读进度和笔记保存在设备上，可从「备份与同步」导出。阅读时长按最近 $READING_HISTORY_LIMIT 条足迹中正文在前台的时间累计。" +
                        "只有旧版足迹时，按相邻足迹的间隔估算总时长。",
                    Modifier.padding(top = 6.dp),
                )
            }
            item {
                SectionTitle("只看书")
                Text("方案 B · Android ${app.justread.BuildConfig.VERSION_NAME}\nNoto Serif SC 采用 SIL Open Font License 1.1；黑体使用系统自带 sans-serif。", Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
