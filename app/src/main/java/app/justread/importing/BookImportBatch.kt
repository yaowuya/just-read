package app.justread.importing

import kotlinx.coroutines.CancellationException
import java.util.UUID

internal const val IMPORT_BATCH_LIMIT = 5
private const val BATCH_BYTES = 32 * 1024 * 1024

/** 预览信息跟随解析成功的文件，不按选择列表下标回填。字数在后台统计一次。 */
internal class BookPreview(val imported: ImportedBook, val fileName: String, val bytes: Int) {
    val charCount = imported.paragraphs.values.sumOf { lines -> lines.sumOf { it.length } }
}

/** 未确认的本地导入结果。跳过原因只用于本次预览，不随书籍写入书库。 */
internal class BookImportBatch(val previews: List<BookPreview>, val problems: List<String>)

private data class PickedBook<T>(val input: T, val name: String, val size: Long, val limit: Int)

/**
 * 在 IO 线程处理系统选取的文件。先限制数量和已知总量；提供方可能不报大小，
 * 因此 [read] 还必须按单文件上限读取，整批再累加实际字节。取消任务不算单个文件失败。
 */
internal fun <T> stageBookImport(
    inputs: List<T>,
    info: (T) -> Pair<String, Long>,
    read: (T, limit: Int) -> ByteArray,
): BookImportBatch {
    if (inputs.size > IMPORT_BATCH_LIMIT) {
        return BookImportBatch(emptyList(), listOf("一次最多选择 $IMPORT_BATCH_LIMIT 个文件，这次选了 ${inputs.size} 个。请重新选择。"))
    }
    val problems = mutableListOf<String>()
    val picked = inputs.mapNotNull { input ->
        val (name, size) = info(input)
        val limit = when {
            name.endsWith(".epub", true) -> EpubImporter.MAX_BYTES
            name.endsWith(".txt", true) -> TxtImporter.MAX_BYTES
            else -> {
                problems += "$name：只支持 TXT 和 EPUB 文件。"
                return@mapNotNull null
            }
        }
        if (size > limit) {
            problems += "$name：文件超过 ${limit / (1024 * 1024)} MiB。"
            return@mapNotNull null
        }
        PickedBook(input, name, size, limit)
    }
    fun overflow() = BookImportBatch(emptyList(), problems + "这一批文件合计不能超过 32 MiB，请分批导入。")
    if (picked.sumOf { it.size.coerceAtLeast(0L) } > BATCH_BYTES) return overflow()

    val previews = mutableListOf<BookPreview>()
    var total = 0L
    for (file in picked) {
        try {
            val bytes = read(file.input, file.limit)
            total += bytes.size
            if (total > BATCH_BYTES) return overflow()
            val id = "local-${UUID.randomUUID()}"
            val now = System.currentTimeMillis()
            val book = if (file.name.endsWith(".epub", true)) EpubImporter.parse(bytes, file.name, id, now)
                else TxtImporter.parse(bytes, file.name, id, now)
            previews += BookPreview(book, file.name, bytes.size)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            problems += "${file.name}：${error.message ?: "无法读取"}"
        }
    }
    return BookImportBatch(previews, problems)
}
