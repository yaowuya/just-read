package app.justread.ui.screens

import app.justread.domain.Book

/** 先匹配书籍和全文关键词，再分摘记、书签两个标签页。章节名只取自已核对的位置。 */
internal fun filterNoteRecords(
    records: List<NoteRecord>,
    books: Map<String, Book>,
    activeBook: String,
    query: String,
): List<NoteRecord> {
    val needle = query.trim()
    return records.filter { record ->
        val note = record.note
        if (activeBook.isNotBlank() && note.bookId != activeBook) return@filter false
        val book = books[note.bookId]
        val chapter = record.chapterIndex?.let { book?.chapters?.getOrNull(it) }
        needle.isEmpty() || book?.title?.contains(needle, true) == true || chapter?.title?.contains(needle, true) == true ||
            record.quote.contains(needle, true) || note.body.contains(needle, true)
    }
}

/** 未开启多选时导出两页的筛选结果。开启后只取交集，即使所有勾选项都已移出范围。 */
internal fun notesForExport(filtered: List<NoteRecord>, checked: Set<String>?): List<NoteRecord> =
    if (checked == null) filtered else filtered.filter { it.selectionKey in checked }

/** 按时间沿用笔记页的最新优先顺序，按章节时先分书，再按目录排列。 */
internal enum class NoteGrouping(val label: String) {
    Recent("按时间"), ByBook("按书籍"), ByChapter("按章节"),
}

/** 标题仅用于展示。记录保留原有身份和锚点，供回跳、编辑和删除复用。 */
internal data class NoteSection(
    val records: List<NoteRecord>,
    val bookTitle: String? = null,
    val chapterTitle: String? = null,
)

/** 同名书按书籍身份分组。只认 [resolveNoteRecords] 核对过的位置，失效记录放在本书最后。 */
internal fun groupNoteRecords(
    records: List<NoteRecord>,
    books: Map<String, Book>,
    grouping: NoteGrouping,
): List<NoteSection> {
    if (records.isEmpty()) return emptyList()
    if (grouping == NoteGrouping.Recent) return listOf(NoteSection(records))
    val byBook = records.groupBy { it.note.bookId }
    val titles = bookFilterOptions(byBook.keys.toList(), books)
    return byBook.flatMap { (id, rows) ->
        val title = titles[id] ?: "已移除的书籍"
        if (grouping == NoteGrouping.ByBook) return@flatMap listOf(NoteSection(rows, title))
        val chapters = books[id]?.chapters.orEmpty()
        rows.groupBy { it.chapterIndex }.entries.sortedBy { it.key ?: Int.MAX_VALUE }.map { (index, entries) ->
            val chapter = index?.let { chapters.getOrNull(it) }
            NoteSection(entries, title, chapter?.title ?: "无法定位原文")
        }
    }
}

/** 打开系统文件选择器时固定范围。只导出显示用的书名、章名、摘录和已保存的文字。 */
internal class NoteExport(
    private val records: List<NoteRecord>,
    private val books: Map<String, Book>,
    private val collection: Boolean,
) {
    val count = records.size
    val fileName = if (collection) "只看书_摘抄集.md" else "只看书_笔记与书签.md"

    /** 原格式仍由笔记页原有的序列化函数生成，摘抄集按已核对的章节分节。 */
    fun markdown(): String {
        if (!collection) return notesExportText(records.map { it.forExport() }, books.values.toList())
        return buildString {
            appendLine("# 只看书 · 摘抄集")
            var lastBook: String? = null
            for (section in groupNoteRecords(records, books, NoteGrouping.ByChapter)) {
                val bookId = section.records.first().note.bookId
                if (bookId != lastBook) {
                    appendLine("\n## ${section.bookTitle.heading()}")
                    lastBook = bookId
                }
                appendLine("\n### ${section.chapterTitle.heading()}")
                section.records.forEach { appendRecord(it) }
            }
        }
    }
}

// 书名、原文和用户输入均为纯文字，不能把其中的标题、图片链接等解释成摘抄集的结构。
private val markdownSyntax = Regex("""[\\`*_\[\]<>#|~&=+.-]""")
private fun String.literal() = markdownSyntax.replace(this) { "\\${it.value}" }
private fun String?.heading() = orEmpty().lineSequence().joinToString(" ").literal()

private fun StringBuilder.appendRecord(record: NoteRecord) {
    appendLine("\n**${record.kind}**\n")
    val mark = record.mark
    if (!record.hasExcerpt) {
        appendLine(record.quote.literal())
    } else {
        record.quote.lineSequence().forEach { appendLine("> ${it.literal()}") }
    }
    val body = mark?.note ?: record.note.body
    if (body.isNotBlank()) {
        val label = if (mark == null) "想法" else "备注"
        appendLine("\n$label：${body.literal().lineSequence().joinToString("  \n")}")
    }
}
