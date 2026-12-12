package app.justread.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import app.justread.ui.BackupState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.justread.R
import app.justread.ui.DesignIcon
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Local export and restore with a preview before anything is written.
 * The WebDAV section stores an address on this device only; no connection is made or faked.
 */
@Composable
internal fun BackupPage(model: LibraryViewModel, onBack: () -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = model.backupState
    val preview = (state as? BackupState.Preview)?.payload
    val restoring = state == BackupState.Restoring
    var exporting by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val busy = exporting || restoring || state == BackupState.Reading
    DisposableEffect(model) { onDispose { model.cancelBackup() } }
    var password by remember { mutableStateOf("") }
    var includeSettings by rememberSaveable { mutableStateOf(false) }
    var webDavOpen by rememberSaveable { mutableStateOf(false) }
    var awaitingExport by rememberSaveable { mutableStateOf(false) }
    var awaitingImport by rememberSaveable { mutableStateOf(false) }
    var endpoint by remember(file.webDavEndpoint) { mutableStateOf(file.webDavEndpoint.orEmpty()) }

    fun save(uri: Uri?) {
        val secret = password.takeIf { it.isNotEmpty() }?.toCharArray()
        exporting = true
        saveError = null
        scope.launch {
            try {
                val destination = withContext(Dispatchers.IO) {
                    val bytes = model.exportBackup(secret)
                    if (uri != null) {
                        writeDocument(context, uri, bytes)
                        "备份已写入所选位置。"
                    } else if (android.os.Build.VERSION.SDK_INT >= 29) {
                        saveToDownloads(context, "只看书_备份_${System.currentTimeMillis()}.json", "application/json", bytes)
                        "备份已保存到下载文件夹。"
                    } else error("请用系统文件选择器指定保存位置。")
                }
                model.message = destination
                password = ""
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                saveError = if (failure is IllegalStateException) failure.message ?: "无法创建备份。"
                    else "此位置不能写入。请选择设备上的 Documents 文件夹，或改用其他位置。"
            } finally {
                secret?.fill('\u0000')
                exporting = false
            }
        }
    }

    val exporter = rememberLauncherForActivityResult(CreateLocalDocument("application/json")) { uri: Uri? ->
        val expected = awaitingExport
        awaitingExport = false
        if (expected && uri != null) save(uri)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val expected = awaitingImport
        awaitingImport = false
        if (!expected || uri == null) return@rememberLauncherForActivityResult
        val secret = password.takeIf { it.isNotEmpty() }?.toCharArray()
        password = ""
        saveError = null
        model.stageBackup(uri, secret)
    }

    TaskPage(title = "备份与同步", onBack = onBack) {
        PageColumn {
            BusyBar(busy)
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    DesignIcon(
                        R.drawable.ic_design_archive,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Text("把阅读留住。", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "本地书、阅读位置和笔记，一起带走。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GroupCard {
                TaskRow(
                    icon = R.drawable.ic_design_download,
                    title = "导出备份",
                    subtitle = "生成当前阅读数据的 JSON 文件",
                    enabled = !busy,
                    onClick = {
                        awaitingExport = true
                        exporter.launch("只看书_备份_${stampLabel(System.currentTimeMillis()).substringBefore(' ')}.json")
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TaskRow(
                    icon = R.drawable.ic_design_upload,
                    title = "从备份恢复",
                    subtitle = "先预览内容，再确认恢复",
                    enabled = !busy,
                    onClick = {
                        awaitingImport = true
                        importer.launch(arrayOf("application/json", "*/*"))
                    },
                )
            }
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("密码，可留空") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "包含本地书、笔记、标注、分组、阅读记录和设置。网络书和书源需单独管理。请记好备份密码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (saveError != null) {
                Notice(saveError.orEmpty(), icon = Icons.Outlined.ErrorOutline, tone = StatusTone.Bad)
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    OutlinedButton(onClick = { save(null) }, enabled = !busy) { Text("保存到下载文件夹") }
                }
            }
            if (state is BackupState.Failed) {
                Notice(
                    state.reason,
                    icon = Icons.Outlined.ErrorOutline,
                    tone = StatusTone.Bad,
                )
            }
            if (state is BackupState.Done) {
                GroupCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("恢复完成。", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "新增 ${state.added} 本书，已合并相同版本的阅读记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onBack) { Text("返回") }
                            TextButton(onClick = model::cancelBackup) { Text("继续") }
                        }
                    }
                }
            }
            if (preview != null) {
                GroupCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("恢复前，先看一眼", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${preview.books.size} 本本地书 · ${preview.notes.size} 条笔记与书签 · ${preview.marks.size} 条标注",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        preview.books.take(5).forEach { book ->
                            Text(
                                "《${book.title}》 · ${book.author}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (preview.books.size > 5) {
                            Text(
                                "等共 ${preview.books.size} 本",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = includeSettings && preview.settings != null,
                                onCheckedChange = { includeSettings = it },
                                enabled = preview.settings != null,
                            )
                            Text(
                                if (preview.settings != null) "同时恢复阅读设置" else "这份备份不含阅读设置",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            "将添加新书，并合并相同版本的笔记和较新的阅读位置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    model.cancelBackup()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("取消")
                            }
                            Button(
                                onClick = {
                                    model.confirmBackup(includeSettings && preview.settings != null)
                                },
                                enabled = (preview.books.isNotEmpty() || includeSettings && preview.settings != null) && !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (restoring) "正在恢复…" else "确认恢复")
                            }
                        }
                    }
                }
            }
            SectionLabel("云同步")
            GroupCard {
                TaskRow(
                    icon = Icons.Outlined.CloudOff,
                    title = "WebDAV",
                    subtitle = if (file.webDavEndpoint.isNullOrBlank()) {
                        "连接自己的存储空间（只保存地址）"
                    } else {
                        "已保存服务器地址：${file.webDavEndpoint}"
                    },
                    onClick = { webDavOpen = !webDavOpen },
                )
                if (webDavOpen) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatusPill("未连接", StatusTone.Neutral)
                        OutlinedTextField(
                            value = endpoint,
                            onValueChange = { endpoint = it },
                            label = { Text("服务器地址") },
                            placeholder = { Text("https://…/dav/") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { model.saveWebDav(endpoint) }) { Text("保存到本机") }
                            TextButton(
                                onClick = {
                                    endpoint = ""
                                    model.saveWebDav("")
                                },
                            ) {
                                Text("清除地址")
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(file.webDavAutomatic, { model.setWebDavAutomatic(it) })
                            Text("记住自动备份偏好。当前不会上传。", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            Notice("WebDAV 地址只保存在本机。当前版本不上传文件，也不保存账号或密码。")
        }
    }
}
