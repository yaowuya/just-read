package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.reader.textLength
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.OutputStream

/** 分享面板只接收这两项公开书目信息，避免附带本地路径、备注或书源链接。 */
internal fun Book.sharedTitleAndAuthor(): String =
    if (author.isBlank()) "《$title》" else "《$title》\n$author"

/** 旧归档也可能标为本地，单章还可能被换源。只允许整份目录都来自本地文件的书。 */
internal fun Book.canExportLocalText(): Boolean {
    if (remote || archiveKey != null || metadataOnly || isExcerpt || coverUrl != null || sourceVariables.isNotEmpty()) return false
    if (chapters.isEmpty() || (tocCount != 0 && tocCount != chapters.size)) return false
    if (localChapterLengths.isNotEmpty() && localChapterLengths.size != chapters.size) return false
    val ids = hashSetOf<String>()
    return chapters.all { it.isLocalBody() && ids.add(it.id) }
}

private fun ChapterMeta.isLocalBody(): Boolean =
    id.isNotBlank() && cached && !volume && !vip && !paid && sourceId == null && url == null && sourceVariables.isEmpty()

/** 按目录读取原文，只写章节标题和段落，不带入文件来源、个人备注或阅读器显示规则。 */
internal class LocalBookText private constructor(
    private val book: Book,
    private val paragraphs: suspend (String, String) -> List<String>,
) {
    companion object {
        /** 选文件前逐章预检，缺章时不让系统创建空文档。写入时重读并复核，内存只保留当前章。 */
        suspend fun prepare(book: Book, paragraphs: suspend (String, String) -> List<String>): LocalBookText {
            require(book.canExportLocalText()) { "只能导出完整的本地书籍。" }
            val export = LocalBookText(book, paragraphs)
            for (index in book.chapters.indices) export.readChapter(index)
            return export
        }
    }

    /** 每个码点最多占 4 个 UTF-8 字节，在常见的 255 字节文件名上限内为扩展名及重名后缀留空间。 */
    val fileName: String
        get() {
            val title = book.title.replace(Regex("""[\p{Cc}\p{Cf}\\/:*?"<>|]"""), "_")
                .trim { it.isWhitespace() || it == '.' }.ifEmpty { "本地书籍" }
            val end = title.offsetByCodePoints(0, title.codePointCount(0, title.length).coerceAtMost(60))
            return title.substring(0, end) + ".txt"
        }

    private suspend fun readChapter(index: Int): List<String> {
        currentCoroutineContext().ensureActive()
        val chapter = book.chapters[index]
        val body = paragraphs(book.id, chapter.id)
        // 旧版索引可能没有章长；有记录时也检查段内截断，沿用书库计算分隔符的方式。
        val length = book.localChapterLengths.getOrNull(index)
        check(body.any { it.isNotBlank() } && (chapter.paragraphCount == 0 || body.size == chapter.paragraphCount) &&
            (length == null || body.textLength() == length)) { "第 ${index + 1} 章正文不完整，请检查本地文件。" }
        return body
    }

    /** 接管并关闭新文档的流，写入或关闭失败时由调用方提示重试。 */
    suspend fun writeTo(output: OutputStream) {
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            book.chapters.forEachIndexed { index, chapter ->
                val lines = readChapter(index)
                // 合成章名和额外空行都不能进入正文，否则大书反复导入导出会越过 2 MiB 上限。
                if (!app.justread.importing.TxtImporter.generatedHeading(book, index)) {
                    if (index > 0) writer.appendLine()
                    writer.appendLine(chapter.title)
                }
                for (line in lines) {
                    currentCoroutineContext().ensureActive()
                    writer.appendLine(line)
                }
            }
        }
    }
}
