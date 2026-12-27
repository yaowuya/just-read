package app.justread.importing

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookImportBatchTest {
    @Test fun skippedFileCannotLendItsNameOrSizeToTheNextPreview() {
        val files = listOf("空白.txt", "渡口.TXT")
        val text = "第一章 出发\n清晨。\n第二章 回来\n小船🛶".toByteArray()
        val queries = mutableListOf<String>()
        val result = stageBookImport(files, info = { name ->
            queries += name
            name to if (name == files.first()) 1L else -1L
        }) { name, limit ->
            assertEquals(TxtImporter.MAX_BYTES, limit)
            if (name == files.first()) " ".toByteArray() else text
        }
        assertEquals(files, queries)
        val row = result.previews.single()
        assertEquals("渡口.TXT", row.fileName)
        assertEquals(text.size, row.bytes)
        assertEquals(7, row.charCount)
        assertEquals("渡口", row.imported.book.title)
        assertEquals(2, row.imported.book.chapters.size)
        assertTrue(result.problems.single().contains("空白.txt"))
    }

    @Test fun tooManyPicksNeverQueryTheProvider() {
        val result = stageBookImport((1..6).toList(), info = { error("不应查询") }) { _, _ -> error("不应读文件") }
        assertTrue(result.previews.isEmpty())
        assertTrue(result.problems.single().contains("6"))
    }

    @Test fun declaredBatchOverflowRejectsBeforeOpeningStreams() {
        val result = stageBookImport(listOf(1, 2), info = { "$it.epub" to 17L * 1024 * 1024 }) { _, _ ->
            error("不应读文件")
        }
        assertTrue(result.previews.isEmpty())
        assertTrue(result.problems.single().contains("32 MiB"))
    }

    @Test fun largeAndUnsupportedFilesAreNotReadAndOneBrokenStreamDoesNotAbortTheBatch() {
        val reads = mutableListOf<String>()
        val result = stageBookImport(listOf("too.txt", "hidden.pdf", "lost.epub", "ok.txt"), info = {
            it to if (it == "too.txt") TxtImporter.MAX_BYTES + 1L else -1L
        }) { name, limit ->
            reads += name
            if (name == "lost.epub") {
                assertEquals(EpubImporter.MAX_BYTES, limit)
                error("无法打开")
            }
            "正文".toByteArray()
        }
        assertEquals(listOf("lost.epub", "ok.txt"), reads)
        assertEquals("ok.txt", result.previews.single().fileName)
        assertEquals(3, result.problems.size)
        assertTrue(result.problems.last().contains("无法打开"))
    }

    @Test fun providerCannotBypassTheBatchLimitByOmittingSizes() {
        val bytes = ByteArray(17 * 1024 * 1024)
        val result = stageBookImport(listOf(1, 2), info = { "$it.epub" to -1L }) { _, _ -> bytes }
        assertTrue(result.previews.isEmpty())
        assertTrue(result.problems.last().contains("32 MiB"))
    }

    @Test(expected = CancellationException::class)
    fun cancellingAnImportIsNotAFileFailure() {
        stageBookImport(listOf("a.txt"), info = { it to -1L }) { _, _ -> throw CancellationException() }
    }
}
