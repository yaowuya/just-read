package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.importing.TxtImporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

/** 只通过本地章节读取和文档流验证用户拿到的 TXT。 */
class LocalBookTextTest {
    private val first = ChapterMeta("b", "第一章", paragraphCount = 2, cached = true)
    private val last = ChapterMeta("a", "第二章", paragraphCount = 1, cached = true)
    private val book = Book(
        "local", "江南", "林青", chapters = listOf(first, last),
        description = "本机文件名", provenance = "导入路径", remark = "私人备注",
    )
    private val bodies = mapOf("b" to listOf("　春水", "𠀀字"), "a" to listOf("结尾  "))

    @Test fun rejectsRemoteArchiveExcerptAndIncompleteCatalogsBeforeReadingAnyBody() = runTest {
        val mixed = listOf(
            last.copy(sourceId = "other"), last.copy(url = "https://example.org/chapter"),
            last.copy(sourceVariables = mapOf("key" to "value")), last.copy(vip = true),
            last.copy(paid = true), last.copy(volume = true), last.copy(cached = false), first,
        ).map { book.copy(chapters = listOf(first, it)) }
        val excluded = listOf(
            book.copy(sourceId = "web"), book.copy(url = "https://example.org/book"),
            book.copy(archiveKey = "local"), book.copy(isExcerpt = true), book.copy(metadataOnly = true),
            book.copy(chapters = emptyList()), book.copy(tocCount = 3), book.copy(localChapterLengths = listOf(8)),
        ) + mixed
        for (candidate in excluded) {
            var read = false
            val failure = runCatching {
                LocalBookText.prepare(candidate) { _, id -> read = true; bodies.getValue(id) }
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertFalse(read)
        }
    }

    @Test fun preflightDetectsMissingOrTruncatedTextEvenWhenMarkedCached() = runTest {
        val indexed = book.copy(tocCount = 2, localChapterLengths = listOf(8, 4))
        val invalid = listOf(emptyList(), listOf("    "), listOf("结"), listOf("结", "尾"))
        for (body in invalid) {
            val failure = runCatching {
                LocalBookText.prepare(indexed) { _, id -> if (id == last.id) body else bodies.getValue(id) }
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertTrue(failure?.message.orEmpty().contains("第 2 章"))
        }
    }

    @Test fun missingChapterAfterPickerOrCancelledReadDoesNotFinishExport() = runTest {
        val onDisk = bodies.toMutableMap()
        val text = LocalBookText.prepare(book) { _, id -> onDisk[id].orEmpty() }
        onDisk.remove(last.id)
        val missing = runCatching { text.writeTo(ByteArrayOutputStream()) }.exceptionOrNull()
        assertTrue(missing is IllegalStateException)
        val cancelled = runCatching {
            LocalBookText.prepare(book) { _, _ -> throw CancellationException() }
        }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
    }

    @Test fun providerFailureOnCloseStillFailsTheExport() = runTest {
        val text = LocalBookText.prepare(book) { _, id -> bodies.getValue(id) }
        val output = object : ByteArrayOutputStream() {
            override fun close() = throw IOException("无法提交")
        }
        assertTrue(runCatching { text.writeTo(output) }.exceptionOrNull() is IOException)
    }

    @Test fun suggestedNameIsSafeAndDoesNotSplitSupplementaryCharacters() = runTest {
        val title = "卷/" + "𠀀".repeat(80)
        val text = LocalBookText.prepare(book.copy(title = title)) { _, id -> bodies.getValue(id) }
        assertTrue(text.fileName.startsWith("卷_𠀀"))
        assertTrue(text.fileName.endsWith(".txt"))
        assertTrue(text.fileName.toByteArray().size <= 255)
        assertEquals(text.fileName, text.fileName.toByteArray().decodeToString())
    }

    @Test fun sharingIncludesOnlyTitleAndOptionalAuthor() {
        assertEquals("《江南》\n林青", book.sharedTitleAndAuthor())
        assertEquals("《江南》", book.copy(author = " ").sharedTitleAndAuthor())
    }

    @Test fun splittingNearTheImportLimitDoesNotGrowTheBook() = runTest {
        val bytes = ("桥".repeat(100) + "\n").repeat(6967).toByteArray()
        val original = TxtImporter.parse(bytes, "长篇.txt", "long", 1L)
        val output = ByteArrayOutputStream()
        LocalBookText.prepare(original.book) { _, id -> original.paragraphs.getValue(id) }.writeTo(output)
        assertArrayEquals(bytes, output.toByteArray())
    }

    @Test fun generatedHeadingsNeverBecomeNewParagraphsOnRoundTrip() = runTest {
        for (content in listOf("清晨\n夜晚", "引子\n第一章 晓\n正文", "桥".repeat(6001) + "\n船")) {
            val original = TxtImporter.parse(content.toByteArray(), "测试.txt", "a", 1L)
            val output = ByteArrayOutputStream()
            LocalBookText.prepare(original.book) { _, id -> original.paragraphs.getValue(id) }.writeTo(output)
            val restored = TxtImporter.parse(output.toByteArray(), "测试.txt", "b", 2L)
            assertEquals(original.paragraphs.values.toList(), restored.paragraphs.values.toList())
            assertEquals(original.book.chapters.map { it.title }, restored.book.chapters.map { it.title })
        }
    }

    @Test fun reimportKeepsOriginalChapterTitlesAndParagraphsWithoutExtraIntroduction() = runTest {
        val original = "第一章 晓\r\n第一段\r\n\r\n第二段\r\n第二章 夜\r\n月色"
        val imported = TxtImporter.parse(original.toByteArray(), "晨昏.txt", "local", 1L)
        val export = LocalBookText.prepare(imported.book) { _, id -> imported.paragraphs.getValue(id) }
        val output = ByteArrayOutputStream()
        export.writeTo(output)
        val restored = TxtImporter.parse(output.toByteArray(), export.fileName, "other", 2L)
        assertEquals("晨昏", restored.book.title)
        assertEquals(listOf("第一章 晓", "第二章 夜"), restored.book.chapters.map { it.title })
        assertEquals(listOf(listOf("第一段", "第二段"), listOf("月色")),
            restored.book.chapters.map { restored.paragraphs.getValue(it.id) })
    }

    @Test fun writesOnlyHeadingsAndRawParagraphsInCatalogOrderAsUtf8() = runTest {
        val text = LocalBookText.prepare(book) { bookId, chapterId ->
            if (bookId == "local") bodies.getValue(chapterId) else emptyList()
        }
        val output = ByteArrayOutputStream()
        text.writeTo(output)
        assertArrayEquals("第一章\n　春水\n𠀀字\n\n第二章\n结尾  \n".toByteArray(Charsets.UTF_8), output.toByteArray())
    }
}
