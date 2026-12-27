package app.justread.importing

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** 用文档提供方返回的元数据验证扫描范围、筛选和选择，不需要存储权限或真实文件。 */
class BookDirectoryScanTest {
    @Test fun scanningOneFolderSkipsItsSubfoldersAndFiltersByFileNameOnly() {
        val scan = scanBookDirectory("root", includeSubfolders = false) { parent, visit ->
            assertEquals("root", parent)
            visit("folder", "书单.txt", -1L, true)
            visit("a", "长河.TXT", -1L, false)
            visit("b", "Travel.EpUb", 1024L, false)
            visit("c", "Travel.txt.zip", 4L, false)
        }

        assertEquals(setOf("a", "b"), scan.books.map { it.id }.toSet())
        assertEquals(-1L, scan.matches("长河").single().size)
        assertEquals("b", scan.matches("  traVEL ").single().id)
        assertEquals(scan.books, scan.matches(" "))
        assertFalse(scan.truncated)
    }

    @Test fun foldersMayLinkBackToParentsAndDifferentBooksMayShareAName() {
        val queried = mutableSetOf<String>()
        val scan = scanBookDirectory("root", includeSubfolders = true) { parent, visit ->
            assertTrue(queried.add(parent))
            when (parent) {
                "root" -> {
                    visit("node:1", "小说", -1L, true)
                    visit("first", "旧事.txt", 12L, false)
                }
                "node:1" -> {
                    visit("root", "返回", -1L, true)
                    visit("first", "旧事.txt", 12L, false)
                    visit("node:2", "上卷", -1L, true)
                }
                "node:2" -> visit("second", "旧事.txt", 18L, false)
            }
        }
        assertEquals(2, scan.books.size)
        assertEquals(mapOf("first" to "", "second" to "小说/上卷"), scan.books.associate { it.id to it.folder })
        assertTrue(scan.matches("小说").isEmpty())
    }

    @Test fun unsupportedAndDuplicateRowsStillConsumeTheScanBudget() {
        var rows = 0
        val scan = scanBookDirectory("root", includeSubfolders = true) { parent, visit ->
            assertEquals("root", parent)
            visit("folder", "下一层", -1L, true)
            visit("novel", "保留.epub", 10L, false)
            while (rows < 10_000) {
                rows++
                if (!visit("image", "插图.jpg", 20L, false)) break
            }
        }
        assertTrue(rows < 10_000)
        assertTrue(scan.truncated)
        assertEquals("novel", scan.books.single().id)
    }

    @Test fun evenAnEndlessChainOfUniqueEmptyFoldersHasABoundedQueryCount() {
        var queried = 0
        val scan = scanBookDirectory("root", includeSubfolders = true) { _, visit ->
            assertTrue(++queried < 500)
            visit("d$queried", "目录", -1L, true)
            visit("b$queried", "书.txt", 5L, false)
        }
        assertTrue(scan.truncated)
        assertEquals(queried, scan.books.size)
    }

    @Test fun inaccessibleSubfolderDoesNotHideReadableSiblings() {
        val scan = scanBookDirectory("root", includeSubfolders = true) { parent, visit ->
            when (parent) {
                "root" -> {
                    visit("gone", "已删除", -1L, true)
                    visit("ok", "可访问", -1L, true)
                }
                "gone" -> throw IOException()
                "ok" -> visit("book", "小城.txt", 9L, false)
            }
        }
        assertEquals("book", scan.books.single().id)
        assertEquals(1, scan.failedFolders)
    }

    @Test fun selectionAllowsFiveBooksAndExactly32MiBWithUnknownSizesLeftForPreview() {
        val mib = 1024L * 1024
        val books = listOf(
            ScannedBook("1", "一.EPUB", 20 * mib, ""),
            ScannedBook("2", "二.epub", 10 * mib, ""),
            ScannedBook("3", "三.TXT", 2 * mib, ""),
            ScannedBook("4", "四.txt", -1L, ""),
            ScannedBook("5", "五.txt", -1L, ""),
        )
        fun select(files: List<ScannedBook>) = files.fold(BookScanSelection()) { state, book -> state.check(book, true) }
        val full = select(books)
        assertNull(full.warning)
        assertEquals(5, full.books.size)
        assertTrue(full.check(ScannedBook("6", "六.txt", 1L, ""), true).warning!!.contains("5"))
        assertTrue(select(books.dropLast(1) + books.last().copy(size = 1L)).warning!!.contains("32 MiB"))
        assertTrue(select(listOf(books.first().copy(size = Long.MAX_VALUE))).warning!!.contains("20 MiB"))
        assertTrue(select(listOf(books.last().copy(size = 2 * mib + 1))).warning!!.contains("2 MiB"))
    }

    @Test fun filteringAndRejectedPicksPreserveOnlyThePreviouslyCheckedFilesForPreview() {
        val scan = scanBookDirectory("root", false) { _, visit ->
            visit("one", "春.epub", 20L * 1024 * 1024, false)
            visit("two", "夏.epub", 15L * 1024 * 1024, false)
            visit("three", "秋.txt", 128L, false)
        }
        val first = scan.matches("春").single()
        val selected = BookScanSelection().check(first, true).check(first, true)
        val refused = selected.check(scan.matches("夏").single(), true)
        assertTrue(refused.warning!!.contains("32 MiB"))
        assertEquals(listOf("one"), refused.books.map { it.id })
        val revised = refused.check(scan.matches("秋").single(), true).check(first, false)
        assertNull(revised.warning)
        assertEquals(listOf("three"), revised.books.map { it.id })
    }

    @Test(expected = SecurityException::class)
    fun deniedRootIsNotAnEmptyDirectory() {
        scanBookDirectory("root", true) { _, _ -> throw SecurityException() }
    }

    @Test(expected = CancellationException::class)
    fun cancellationInASubfolderNeverReturnsPartialResults() {
        scanBookDirectory("root", true) { parent, visit ->
            if (parent != "root") throw CancellationException()
            visit("nested", "下一层", -1L, true)
        }
    }
}
