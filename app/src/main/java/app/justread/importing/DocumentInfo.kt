package app.justread.importing

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException

/** 一次查询选中文档的文件名和大小。提供方不报告大小时返回 -1，实际读取仍需限额。 */
internal fun documentInfo(context: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment ?: "未命名文件"
    var size = -1L
    try {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // 部分文档提供方允许读流，但不支持查询元数据，保留 URI 提供的后备名称。
    }
    return name to size
}
