package app.justread.importing

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import java.nio.charset.StandardCharsets

data class ImportedBook(
    val book: Book,
    val paragraphs: Map<String, List<String>>,
)

object TxtImporter {
    const val MAX_BYTES = 2 * 1024 * 1024
    private const val TXT_ORIGIN = "由你导入的本地 TXT，未上传到任何服务器。"

    /** 旧版 TXT 没有单独记录标题来源。只在本导入器生成的书中跳过合成标题，不猜测 EPUB 章名。 */
    internal fun generatedHeading(book: Book, index: Int): Boolean {
        if (book.provenance != TXT_ORIGIN) return false
        val title = book.chapters[index].title
        return if (index == 0) title == "正文" || title == "引言" else title == "正文 · ${index + 1}"
    }

    private val heading = Regex(
        """^(第[零〇一二三四五六七八九十百千万两0-9]{1,12}[章节卷回部集篇].{0,45}|(?:序言|前言|后记|尾声|楔子)(?:\s.*)?)$""",
    )

    fun parse(bytes: ByteArray, fileName: String, id: String, now: Long): ImportedBook {
        if (bytes.isEmpty()) error("文件为空，请选择有正文的 TXT。")
        if (bytes.size > MAX_BYTES) error("TXT 不能超过 2 MiB，请拆分后导入。")
        val text = decode(bytes).replace("\r\n", "\n").replace('\r', '\n')
        if (text.trim().isEmpty()) error("文件中没有可阅读的正文。")
        if (text.indexOf('\u0000') >= 0) error("文件编码不受支持，请转换为 UTF-8。")

        val title = fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""\.txt$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifEmpty { "未命名书籍" }
        val lines = text.split('\n').map { it.trim() }
        val hasHeadings = lines.any { heading.matches(it) }
        val chapters = mutableListOf<Pair<String, List<String>>>()
        var chapterTitle = "正文"
        var paragraphs = mutableListOf<String>()
        var length = 0

        fun flush() {
            if (paragraphs.isEmpty()) return
            chapters += chapterTitle to paragraphs.toList()
            paragraphs = mutableListOf()
            length = 0
        }

        for (line in lines) {
            if (line.isEmpty()) continue
            if (heading.matches(line)) {
                if (chapters.isEmpty() && paragraphs.isNotEmpty() && chapterTitle == "正文") {
                    chapterTitle = "引言"
                }
                flush()
                chapterTitle = line
            } else {
                if (!hasHeadings && length >= 6000) {
                    flush()
                    chapterTitle = "正文 · ${chapters.size + 1}"
                }
                paragraphs += line
                length += line.length
            }
        }
        flush()
        if (chapters.isEmpty()) error("只找到章节标题，没有正文内容。")

        val metas = chapters.mapIndexed { index, (name, body) ->
            ChapterMeta(
                id = "$id-$index",
                title = name,
                paragraphCount = body.size,
                cached = true,
            )
        }
        val bodies = metas.mapIndexed { index, meta -> meta.id to chapters[index].second }.toMap()
        return ImportedBook(
            book = Book(
                id = id,
                title = title,
                author = "本地文件",
                description = "从 $fileName 导入的本地文字。",
                category = "本地",
                coverStyle = 5,
                sourceLabel = "本地导入",
                provenance = TXT_ORIGIN,
                addedAt = now,
                chapters = metas,
            ),
            paragraphs = bodies,
        )
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return decodeUtf16(bytes, littleEndian = true)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return decodeUtf16(bytes, littleEndian = false)
        }
        return try {
            String(bytes, StandardCharsets.UTF_8).trimStart('\uFEFF').also { text ->
                val encoded = text.toByteArray(StandardCharsets.UTF_8)
                val raw = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
                    bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
                ) {
                    bytes.copyOfRange(3, bytes.size)
                } else {
                    bytes
                }
                if (!encoded.contentEquals(raw) && !String(raw, StandardCharsets.UTF_8)
                        .toByteArray(StandardCharsets.UTF_8).contentEquals(raw)
                ) {
                    error("文件不是 UTF-8 或带 BOM 的 UTF-16，请转换编码后重试。")
                }
            }
        } catch (error: IllegalStateException) {
            throw error
        } catch (_: Exception) {
            error("文件不是 UTF-8 或带 BOM 的 UTF-16，请转换编码后重试。")
        }
    }

    private fun decodeUtf16(bytes: ByteArray, littleEndian: Boolean): String {
        if (bytes.size % 2 != 0) error("UTF-16 文件不完整，请重新导出。")
        val units = ArrayList<Int>((bytes.size - 2) / 2)
        var index = 2
        while (index < bytes.size) {
            val hi = bytes[index].toInt() and 0xFF
            val lo = bytes[index + 1].toInt() and 0xFF
            units += if (littleEndian) hi or (lo shl 8) else (hi shl 8) or lo
            index += 2
        }
        var cursor = 0
        while (cursor < units.size) {
            val unit = units[cursor]
            if (unit in 0xD800..0xDBFF) {
                val next = units.getOrNull(++cursor)
                if (next == null || next !in 0xDC00..0xDFFF) {
                    error("UTF-16 文件包含不完整的字符，请重新导出。")
                }
            } else if (unit in 0xDC00..0xDFFF) {
                error("UTF-16 文件包含不完整的字符，请重新导出。")
            }
            cursor++
        }
        return String(units.map { it.toChar() }.toCharArray()).trimStart('\uFEFF')
    }
}
