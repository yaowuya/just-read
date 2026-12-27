package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 笔记页与摘抄集共用核对过的章节位置，导出只包含用户确认的记录。 */
class NoteCollectionTest {
    private val book = Book("book-private", "同名书", "甲", chapters = listOf(
        ChapterMeta("first-private", "开篇"), ChapterMeta("second-private", "重逢"),
    ))
    private val other = book.copy(id = "other-private", author = "乙")
    private val books = listOf(book, other).associateBy { it.id }
    private val note = Note("note-private", book.id, 0, 2, "摘录", "想法", 12L)
    private val moved = NoteRecord(note, chapterIndex = 1)
    private val bookmark = NoteRecord(note.copy(id = "bookmark-private", quote = "书签原文", body = ""), chapterIndex = 0)
    private val another = NoteRecord(note.copy(id = "another-private", bookId = other.id), chapterIndex = 0)

    private val mark = ReaderMark(note.id, book.id, null, "second-private", 2, "fingerprint-private", "mint", createdAt = 15L)
    private val highlight = NoteRecord(note.copy(body = ""), mark, chapterIndex = 1, quote = "原文 Highlight")

    @Test
    fun exportUsesBothFilteredTabsOrOnlyCheckedRowsStillInScope() {
        val rows = listOf(highlight, moved, bookmark, another)
        val filtered = filterNoteRecords(rows, books, book.id, " 同名书 ")
        assertEquals(listOf(highlight, moved, bookmark), notesForExport(filtered, null))
        val checked = setOf(highlight.selectionKey, bookmark.selectionKey, another.selectionKey)
        assertEquals(listOf(highlight, bookmark), notesForExport(filtered, checked))
        assertEquals(emptyList<NoteRecord>(), notesForExport(filtered, emptySet()))
        assertEquals(emptyList<NoteRecord>(), notesForExport(filtered, setOf(another.selectionKey)))
        assertEquals(listOf(highlight), filterNoteRecords(rows, books, "", "highlight"))
        assertEquals(listOf(highlight, moved), filterNoteRecords(rows, books, "", "重逢"))
        assertEquals(listOf(moved), filterNoteRecords(rows, books, book.id, "想法"))
    }

    @Test
    fun collectionSeparatesQuotesThoughtsBareHighlightsAndBookmarksWithoutPrivateMetadata() {
        val source = book.copy(
            provenance = "file:///private/book.epub", sourceId = "source-private",
            url = "https://reader.invalid/path?token=private", sourceVariables = mapOf("cookie" to "private"),
        )
        val excerpt = moved.copy(quote = "第一行\r\n第二行𠀀")
        val export = NoteExport(listOf(highlight, excerpt, bookmark), mapOf(book.id to source), collection = true)
        assertEquals("只看书_摘抄集.md", export.fileName)
        assertEquals(
            "# 只看书 · 摘抄集\n\n## 同名书\n\n### 开篇\n\n**书签**\n\n> 书签原文\n\n" +
                "### 重逢\n\n**标注**\n\n> 原文 Highlight\n\n**摘记**\n\n> 第一行\n> 第二行𠀀\n\n想法：想法\n",
            export.markdown(),
        )
    }

    @Test
    fun checkedRangeExportsOnlyItsSavedSelectionAndRemarkEvenIfTheSourceLaterChanges() = runTest {
        val paragraph = "前文，选中的句子，后文。"
        val range = mark.copy(paragraphIndex = 0, fingerprint = ReaderMark.fingerprint(paragraph),
            selectedText = "选中的句子", note = "稍后重读")
        val file = LibraryFile(books = listOf(book), notes = listOf(note), marks = listOf(range),
            noteDrafts = mapOf("edit:${note.id}" to "未保存的草稿"))
        suspend fun export(raw: String): NoteExport {
            val rows = resolveNoteRecords(file, book.id) { _, _ -> listOf(raw) }
            val selected = notesForExport(rows, setOf(rows.single { it.mark == range }.selectionKey))
            return NoteExport(selected, books, collection = true)
        }
        val current = export(paragraph)
        assertEquals(1, current.count)
        val content = "\n\n**标注**\n\n> 选中的句子\n\n备注：稍后重读\n"
        assertEquals("# 只看书 · 摘抄集\n\n## 同名书\n\n### 重逢$content", current.markdown())
        val stale = export("章节内容已替换")
        assertEquals("# 只看书 · 摘抄集\n\n## 同名书\n\n### 无法定位原文$content", stale.markdown())
    }

    @Test
    fun missingParagraphIsNotAQuotationAndSpecialCharactersCannotInventASection() {
        val missing = highlight.copy(
            mark = mark.copy(note = "备注\n## 不是章节"), chapterIndex = null, quote = "本机没有可核对的原文",
        )
        val export = NoteExport(listOf(missing), emptyMap(), collection = true)
        assertEquals(
            "# 只看书 · 摘抄集\n\n## 已移除的书籍\n\n### 无法定位原文\n\n**标注**\n\n" +
                "本机没有可核对的原文\n\n备注：备注  \n\\#\\# 不是章节\n",
            export.markdown(),
        )
    }

    @Test
    fun multilineExcerptAndBodyCannotInsertMarkdownSectionsOrEntities() {
        val lines = "正文\n---\n===\n&amp;\n+ 插入\n1. 列表"
        val row = moved.copy(note = moved.note.copy(body = lines), quote = lines)
        val text = NoteExport(listOf(row), books, collection = true).markdown()
        for (line in listOf("---", "===", "&amp;", "+ 插入", "1. 列表")) {
            assertFalse(text.contains("\n$line"))
            assertFalse(text.contains("\n> $line"))
        }
    }

    @Test
    fun originalFormatRetainsBothSectionsAndMarksABareHighlightAsAnAnnotation() {
        val export = NoteExport(listOf(highlight, bookmark), books, collection = false)
        assertEquals("只看书_笔记与书签.md", export.fileName)
        assertEquals(
            "# 只看书 · 笔记与书签\n\n# 摘记\n\n## 同名书\n\n> 原文 Highlight\n\n【标注】\n\n重逢\n" +
                "\n# 书签\n\n## 同名书\n\n> 书签原文\n\n开篇\n",
            export.markdown(),
        )
    }

    @Test
    fun groupingKeepsEditionsSeparateAndNeverUsesAnUnverifiedChapterIndex() {
        val stale = NoteRecord(note.copy(id = "stale-private"))
        val rows = listOf(moved, another, stale, bookmark)
        assertEquals(rows, groupNoteRecords(rows, books, NoteGrouping.Recent).single().records)
        val byBook = groupNoteRecords(rows, books, NoteGrouping.ByBook)
        assertEquals(listOf("同名书 · 甲", "同名书 · 乙"), byBook.map { it.bookTitle })
        assertEquals(listOf(moved, stale, bookmark), byBook.first().records)

        val chapters = groupNoteRecords(rows, books, NoteGrouping.ByChapter)
        assertEquals(listOf("开篇", "重逢", "无法定位原文", "开篇"), chapters.map { it.chapterTitle })
        assertEquals(listOf(bookmark, moved, stale, another), chapters.map { it.records.single() })
    }
}
