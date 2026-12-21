package app.justread.data

import app.justread.domain.*
import org.junit.Assert.*
import org.junit.Test

class RemotePreviewTest {
    private val source = BookSource("https://one.example", "甲", rawJson = "{}")
    private val candidate = Book("net-old", "小说", "作者", sourceId = source.url, url = source.url + "/1",
        chapters = listOf(ChapterMeta("chapter", "第一章", source.url + "/c")))
    @Test fun retrievingAnOldEditionAfterSwitchCannotReopenTheWrongSource() {
        val switched = candidate.copy(sourceId = "https://two.example", url = "https://two.example/2")
        val file = LibraryFile(sources = listOf(source), books = listOf(switched))
        val ready = file.bookForAddition(candidate) { "independent" }
        assertEquals("independent", ready.id)
        assertEquals(source.url, ready.sourceId)
        assertEquals(switched, file.books.single())
    }
    @Test fun previewOnlyAddsAfterConfirmationAndReusesExactEdition() {
        val saved = candidate.copy(id = "kept", inShelf = false, pinned = true, lastOpenedAt = 11L)
        val file = LibraryFile(sources = listOf(source), books = listOf(saved))
        assertEquals(saved.copy(inShelf = true), file.bookForAddition(candidate) { "unexpected" })
        assertThrows(IllegalStateException::class.java) { file.copy(sources = emptyList()).bookForAddition(candidate) { "id" } }
        assertThrows(IllegalStateException::class.java) { file.bookForAddition(candidate.copy(url = "https://other.example/1")) { "id" } }
    }
    @Test fun coverBoundsRejectOversizedOrNonImageData() {
        assertTrue(coverSampleSize(100, 150) == 1)
        assertTrue(checkNotNull(coverSampleSize(1800, 2700)) >= 4)
        assertEquals(null, coverSampleSize(0, 1000))
        assertEquals(null, coverSampleSize(16000, 16000))
    }

    @Test fun newlyShelvedCoverCanBeFetchedOnlyForTheDeclaredSource() {
        val address = "${source.url}/cover.jpg"
        val preview = candidate.copy(coverUrl = address, inShelf = false)
        val saved = LibraryFile(sources = listOf(source)).bookForAddition(preview.copy(inShelf = true)) { "new" }

        assertEquals(address, saved.pendingShelfCoverUrl())
        assertNull(preview.pendingShelfCoverUrl())
        assertNull(saved.copy(coverUrl = "https://other.example/cover.jpg").pendingShelfCoverUrl())
        assertNull(saved.copy(coverUrl = null).pendingShelfCoverUrl())
        assertNull(saved.copy(coverRevision = 1L).pendingShelfCoverUrl())
    }

    @Test fun restoringAnEditionCanUseItsNewlyDiscoveredCoverWithoutResettingProgress() {
        val prior = candidate.copy(inShelf = false, lastOpenedAt = 123L, paragraphIndex = 2)
        val file = LibraryFile(books = listOf(prior), sources = listOf(source))
        val cover = "${source.url}/cover.png"

        assertEquals(prior.copy(inShelf = true, coverUrl = cover), file.bookForAddition(candidate.copy(coverUrl = cover)) { "new" })
        assertEquals(prior.copy(inShelf = true), file.bookForAddition(candidate.copy(coverUrl = "https://other.example/cover.png")) { "new" })
    }

    @Test fun lateCoverCannotWriteOverANewerCoverOrDifferentEdition() {
        val starting = candidate.copy(coverUrl = "${source.url}/cover.jpg")

        assertTrue(starting.copy(paragraphIndex = 2).acceptsShelfCover(starting))
        assertFalse(starting.copy(inShelf = false).acceptsShelfCover(starting))
        assertFalse(starting.copy(url = "${source.url}/different").acceptsShelfCover(starting))
        assertFalse(starting.copy(coverUrl = "${source.url}/different.jpg").acceptsShelfCover(starting))
        assertFalse(starting.copy(coverRevision = 2L).acceptsShelfCover(starting))
    }
}
