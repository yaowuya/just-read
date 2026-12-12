package app.justread.data

import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import app.justread.domain.ReaderSettings
import app.justread.rss.FeedDefinitions
import app.justread.source.SearchHit
import app.justread.ui.screens.mergeSearchHits
import app.justread.ui.screens.sourcePreviewRows
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FlowContractTest {
    @Test fun archiveHasSevenBooksAndOnlyPublicDomainText() {
        val data = ArchiveCatalog.decode(File("src/main/assets/books/archive.json").readText())
        assertEquals(7, data.books.size)
        assertEquals(3, data.books.count { it.book.metadataOnly })
        data.books.filter { it.book.metadataOnly }.forEach {
            assertTrue(it.paragraphs.isEmpty())
            assertTrue(it.book.chapters.none { c -> c.cached })
            assertTrue(it.book.url?.startsWith("https://") == true)
        }
        val editions = data.alternatives.getValue("dushu_honglou")
        assertEquals(listOf(120, 108, 121), editions.map { it.book.tocCount })
        assertEquals(listOf(2, 2, 0), editions.map { it.paragraphs.size })
    }

    @Test fun backupFromAnotherBundledEditionCanRestoreToAFreshShelfOnlyWithAuthenticProse() {
        val data = ArchiveCatalog.decode(File("src/main/assets/books/archive.json").readText())
        val editions = data.alternatives.getValue("dushu_honglou")
        val primary = editions.first().book
        val alternate = editions[1].book.copy(id = primary.id, tocCount = 120, lastOpenedAt = 500, chapterIndex = 1)
        val catalog = editions.map { it.book }
        val bodies = editions.associate { it.book.id to it.paragraphs }
        val origin = editions.first().paragraphs.entries.first()
        val saved = editions[1].paragraphs + (origin.key to origin.value)
        val restored = restoreArchiveEdition(primary, alternate, saved, catalog, bodies)
        assertEquals(108, restored?.chapters?.size)
        assertEquals(120, restored?.tocCount)
        assertEquals(1, restored?.chapterIndex)
        assertEquals(primary.archiveKey, restoreArchiveEdition(primary.copy(lastOpenedAt = 600), alternate, saved, catalog, bodies)?.archiveKey)
        assertNull(restoreArchiveEdition(primary, alternate, saved + (origin.key to listOf("改写的原文")), catalog, bodies))
        assertNull(restoreArchiveEdition(primary, alternate.copy(archiveKey = "unknown"), saved, catalog, bodies))
    }

    @Test fun catalogOnlyBooksAreNotPresentedAsUnreadText() {
        val data = ArchiveCatalog.decode(File("src/main/assets/books/archive.json").readText())
        data.books.filter { it.book.metadataOnly }.forEach {
            assertEquals("已收录目录", app.justread.ui.shelfStatus(it.book))
        }
    }

    @Test fun localShelfProgressUsesTheSameTextLengthAsTheDesignPrototype() {
        val data = ArchiveCatalog.decode(File("src/main/assets/books/archive.json").readText())
        val ci = data.books.first { it.book.id == "cihua" }.book
        assertEquals(110f / 849f, app.justread.ui.progressInBook(ci), 0.0001f)
        val red = data.books.first { it.book.id == "dushu_honglou" }.book
        assertEquals(1f / 120f, app.justread.ui.progressInBook(red.copy(chapterIndex = 1)), 0.0001f)
    }

    @Test fun whiteAppearanceAndPaperSurviveBackupRoundTrip() {
        val payload = BackupPayload(appearance = "white", settings = ReaderSettings(theme = "white"))
        assertEquals(payload, BackupCodec.decode(BackupCodec.encode(payload, null), null))
    }

    @Test fun mergedBooksKeepSourceOrderWithoutCountingDuplicates() {
        val main = SearchHit("https://s.example", "S", "月下", "甲", "https://s.example/1")
        val other = main.copy(sourceUrl = "https://t.example", bookUrl = "https://t.example/2")
        val same = main.copy(name = "月下（别名）")
        val match = main.copy(name = "日出", bookUrl = "https://s.example/3")
        assertEquals(listOf(listOf(match), listOf(main, other)), mergeSearchHits(listOf(main, same, other, match), "日出"))
    }

    @Test fun bulkPreviewDistinguishesPreviouslySavedAndBatchDuplicates() {
        val row = BookSource("https://a.example", "甲", rawJson = "{}")
        val rows = sourcePreviewRows(listOf(row, row, row.copy(url = "https://b.example")), listOf(row))
        assertTrue(rows[0].existing && !rows[0].batchDuplicate)
        assertTrue(rows[1].batchDuplicate)
        assertFalse(rows[2].existing || rows[2].batchDuplicate)
    }

    @Test fun multiFeedImportIncludesEveryDistinctDefinition() {
        val input = """[{"sourceUrl":"https://feeds.example/a","sourceName":"甲"},{"sourceUrl":"https://feeds.example/b","sourceName":"乙"},{"sourceUrl":"https://feeds.example/a","sourceName":"甲"}]"""
        assertEquals(listOf("甲", "乙"), FeedDefinitions.parse(input).map { it.name })
        assertTrue(runCatching { FeedDefinitions.parse("[{}]") }.isFailure)
    }
}
