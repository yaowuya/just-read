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

internal fun estimatedReadingMinutes(entries: List<ActivityEntry>): Long = entries.map { it.at }.sorted()
    .zipWithNext().sumOf { (start, end) -> (end - start).takeIf { it in 1..1_800_000L } ?: 0L } / 60_000L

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
                Text("书架、阅读进度和笔记保存在设备上。可从「备份与同步」导出备份。阅读分钟按最近阅读记录估算。", Modifier.padding(top = 6.dp))
            }
            item {
                SectionTitle("只看书")
                Text("方案 B · Android ${app.justread.BuildConfig.VERSION_NAME}\nNoto Serif SC 采用 SIL Open Font License 1.1；黑体使用系统自带 sans-serif。", Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
