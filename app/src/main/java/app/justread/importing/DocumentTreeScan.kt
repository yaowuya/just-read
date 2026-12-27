package app.justread.importing

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.ensureActive
import java.io.IOException

private val directoryScans = DocumentScanRunner()

private val scanColumns = arrayOf(
    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
)

/** 只查询本次临时授权树中的元数据。30 秒内未完成时返回 null，页面取消时丢弃整次结果。 */
internal suspend fun scanDocumentTree(
    resolver: ContentResolver,
    tree: Uri,
    includeSubfolders: Boolean,
): BookDirectoryScan? {
    val signal = CancellationSignal()
    return directoryScans.scan(signal::cancel) {
        val root = DocumentsContract.getTreeDocumentId(tree)
        scanBookDirectory(root, includeSubfolders) { parent, visit ->
            ensureActive()
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            val cursor = resolver.query(uri, scanColumns, null, null, null, signal) ?: throw IOException()
            cursor.use {
                // 提供方可能忽略取消并迟到返回游标，此时只关闭游标，不再请求行数据。
                ensureActive()
                it.visitDocuments { id, name, size, directory ->
                    ensureActive()
                    visit(id, name, size, directory)
                }
            }
        }
    }
}

private fun Cursor.visitDocuments(visit: VisitDocument) {
    // 部分提供方在异步加载期间先交回空游标，不能将其当成空目录。
    val status = extras
    if (status.getBoolean(DocumentsContract.EXTRA_LOADING) || !status.getString(DocumentsContract.EXTRA_ERROR).isNullOrBlank()) {
        throw IOException()
    }
    val id = getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
    val name = getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
    val mime = getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
    val size = getColumnIndex(Document.COLUMN_SIZE)
    while (moveToNext()) {
        val bytes = if (size < 0 || isNull(size)) -1L else getLong(size)
        val directory = getString(mime) == Document.MIME_TYPE_DIR
        if (!visit(getString(id).orEmpty(), getString(name).orEmpty(), bytes, directory)) break
    }
}
