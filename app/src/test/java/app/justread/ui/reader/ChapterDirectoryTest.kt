package app.justread.ui.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 目录的可见行始终引用原目录下标，选章不受卷、搜索和排序影响。 */
class ChapterDirectoryTest {
    private val chapters = listOf(
        ChapterMeta("preface", "序", cached = true),
        ChapterMeta("v1", "上卷", volume = true, cached = true),
        ChapterMeta("a", "初见", cached = true),
        ChapterMeta("b", "重逢"),
        ChapterMeta("v2", "下卷", volume = true),
        ChapterMeta("c", "归途", cached = true),
        ChapterMeta("d", "重逢"),
    )
    private val directory = ChapterDirectory(chapters)

    @Test
    fun collapsingKeepsPrefaceAndHeadingsAndDescendingKeepsEachHeadingAboveItsOwnChapters() {
        assertEquals(listOf(0, 1, 4, 5, 6), directory.rows(collapsed = setOf(1)))
        assertEquals(listOf(4, 6, 5, 1, 0), directory.rows(collapsed = setOf(1), descending = true))
        assertEquals(listOf(4, 1, 0), directory.rows(collapsed = directory.volumes, descending = true))
        assertEquals(listOf(4, 6, 5, 1, 3, 2, 0), directory.rows(descending = true))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), directory.rows())
    }

    @Test
    fun searchAndFiltersRevealMatchingChaptersWithoutChangingFoldsOrRenumbering() {
        val collapsed = directory.volumes
        assertEquals(listOf(6, 3), directory.rows(collapsed, descending = true, query = " 重逢 "))
        assertEquals(listOf(1), directory.rows(collapsed, query = "上卷"))
        assertEquals(listOf(0, 2, 5), directory.rows(collapsed, filter = DirectoryFilter.Cached))
        assertEquals(emptyList<Int>(), directory.rows(collapsed, query = "重逢", filter = DirectoryFilter.Cached))
        assertEquals(listOf(6, 5), directory.rows(collapsed, descending = true, filter = DirectoryFilter.Later, currentChapter = 3))
        assertEquals(listOf(0, 1, 4), directory.rows(collapsed, query = "  "))
    }

    @Test
    fun cachedVolumeHeadingStaysSearchableButIsNeverCountedAsOfflineText() {
        val mixed = ChapterDirectory(listOf(
            chapters[1], ChapterMeta("intro", "Prologue", cached = true), ChapterMeta("vip", "附录", vip = true),
        ))
        assertEquals(listOf(1), mixed.rows(mixed.volumes, query = "PROLOGUE", filter = DirectoryFilter.Cached))
        assertEquals(listOf(2), mixed.rows(mixed.volumes, query = "付费"))
        assertEquals(listOf(0), mixed.rows(mixed.volumes, query = "上卷"))
        assertTrue(mixed.rows(mixed.volumes, query = "上卷", filter = DirectoryFilter.Cached).isEmpty())
    }

    @Test
    fun locatingAnOriginalNumberRevealsOnlyItsVolumeEvenWhenReversed() {
        val target = requireNotNull(directory.indexForNumber(" 04 "))
        assertEquals(3, target)
        val collapsed = directory.reveal(directory.volumes, target)
        assertEquals(listOf(4, 1, 3, 2, 0), directory.rows(collapsed, descending = true))
        assertEquals(setOf(4), directory.reveal(directory.volumes, 1))
        assertEquals(setOf(1, 4), directory.reveal(directory.volumes, 0))
    }

    @Test
    fun numbersAndFiltersAlsoWorkForLocalBooksWithNoVolumes() {
        val local = ChapterDirectory(listOf(chapters[0], chapters[2], chapters[5]))
        assertTrue(local.volumes.isEmpty())
        assertEquals(listOf(2, 1, 0), local.rows(descending = true))
        assertEquals(listOf(2), local.rows(filter = DirectoryFilter.Later, currentChapter = 1))
        assertEquals(0, local.indexForNumber("1"))
        assertEquals(2, local.indexForNumber("3"))
        for (invalid in listOf("", "0", "-1", "+1", "4", "1.5", "1章", "2147483648")) {
            assertNull(invalid, local.indexForNumber(invalid))
        }
    }

    @Test
    fun emptyAndAdjacentVolumeHeadingsNeverHideAnUnrelatedChapter() {
        val empty = ChapterDirectory(emptyList())
        assertTrue(empty.rows().isEmpty())
        assertNull(empty.indexForNumber("1"))
        val sparse = ChapterDirectory(listOf(chapters[1], chapters[4], chapters[5], chapters[1]))
        assertEquals(setOf(1), sparse.volumes)
        assertEquals(listOf(3, 1, 0), sparse.rows(sparse.volumes, descending = true))
    }

    @Test
    fun directJumpUsesTheSameAccessRulesAsTappingAChapter() {
        val book = Book("id", "书", "作者", sourceId = "source")
        val network = ChapterMeta("n", "免费", url = "https://example.invalid/n")
        assertTrue(network.canOpenFromDirectory(book, allowVolumes = false))
        assertFalse(network.copy(vip = true).canOpenFromDirectory(book, allowVolumes = true))
        assertFalse(network.canOpenFromDirectory(book.copy(sourceId = null), allowVolumes = true))
        assertFalse(chapters[0].canOpenFromDirectory(book.copy(metadataOnly = true), allowVolumes = true))
        assertTrue(chapters[0].canOpenFromDirectory(book, allowVolumes = false))
        assertTrue(chapters[1].canOpenFromDirectory(book, allowVolumes = true))
        assertFalse(chapters[1].canOpenFromDirectory(book, allowVolumes = false))
    }
}
