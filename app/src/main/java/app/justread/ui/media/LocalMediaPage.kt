package app.justread.ui.media

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.data.mediaPositionKey
import app.justread.importing.documentInfo
import app.justread.ui.GroupRow
import app.justread.ui.LibraryViewModel
import app.justread.ui.screens.GroupCard
import app.justread.ui.screens.TaskPage
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 要求系统选择器仅显示本地媒体；不申请可持久化的读取授权。 */
private class OpenLocalMedia : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: android.content.Context, input: Array<String>): android.content.Intent =
        super.createIntent(context, input).putExtra(android.content.Intent.EXTRA_LOCAL_ONLY, true)
}

/** 仅在选中文档期间保留临时授权；下次重新选中同一文档时按本机记录续读。 */
@Composable
internal fun LocalMediaPage(model: LibraryViewModel, onBack: () -> Unit) {
    var comic by rememberSaveable { mutableStateOf(false) }
    var document by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(OpenLocalMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (uri.scheme == "content") document = uri else model.message = "请从系统文件选择器打开本地文件。"
    }
    val uri = document
    fun choose(isComic: Boolean) {
        comic = isComic
        try {
            // 部分文档提供方把 CBZ 报为通用二进制类型，读取端仍要验证实际格式。
            picker.launch(if (comic) arrayOf("*/*") else arrayOf("audio/*", "application/octet-stream", "application/ogg"))
        } catch (_: android.content.ActivityNotFoundException) {
            model.message = "设备上没有可用的文件选择器。"
        } catch (_: SecurityException) {
            model.message = "系统未允许选择文件。"
        }
    }
    if (uri == null) {
        TaskPage("漫画与有声书", onBack) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bodyGutter),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GroupCard {
                    GroupRow(R.drawable.ic_design_grid, "打开本地漫画", "CBZ / ZIP 图集", showDivider = true) { choose(true) }
                    GroupRow(R.drawable.ic_design_book, "打开有声书", "本地音频文件") { choose(false) }
                }
                Text("再次选择同一文件可接着看或听。只在本机记住最近 64 份文件的位置，不把媒体加入文字书架或备份。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    key(uri, comic) {
        val close = { document = null }
        BackHandler(onBack = close)
        val context = LocalContext.current
        val id = remember { mediaPositionKey(if (comic) "comic" else "audio", uri.toString()) }
        val snapshot by model.library.collectAsStateWithLifecycle()
        // 一次打开只恢复一次。播放器回写进度后重组不能重置正在播放的音轨或页号。
        val initial = remember(id) { snapshot.file.mediaPositions.firstOrNull { it.key == id }?.position ?: 0 }
        val save = remember { { position: Int -> model.saveMediaPosition(id, position) } }
        var name by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(uri) {
            name = withContext(Dispatchers.IO) {
                documentInfo(context, uri).first.substringAfterLast('/').take(200)
            }
        }
        val title = name
        when {
            title == null -> TaskPage("正在打开文件", close) { CircularProgressIndicator(Modifier.padding(bodyGutter)) }
            comic -> ComicReader(uri, title, initial, save, close)
            else -> AudioReader(uri, title, initial, save, close)
        }
    }
}
