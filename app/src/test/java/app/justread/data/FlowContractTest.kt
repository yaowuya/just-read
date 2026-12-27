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
    @Test fun firstInstallRequiresNeitherBundledBooksNorAnOnboardingChoice() {
        val state = LibraryFile()
        assertTrue("First launch should go straight to an empty shelf", state.welcomeDone)
        assertTrue(state.books.isEmpty())
        assertTrue(state.searchHistory.isEmpty())
    }

    @Test fun productionAssetsContainNoBookCatalogOrSampleText() {
        val bundled = File("src/main/assets/books").walkTopDown().filter { it.isFile }.toList()
        assertTrue("Remove shipped demo content: $bundled", bundled.isEmpty())
    }

    @Test fun newAndLegacyLibrariesWithoutExplicitAppearanceFollowSystem() {
        val old = kotlinx.serialization.json.Json.decodeFromString<LibraryFile>("{}")
        assertEquals("system", old.appearance)
        assertEquals("system", LibraryFile().appearance)
    }

    @Test fun profileNameIsReadFromTheLocalLibrary() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val saved = json.decodeFromString<LibraryFile>("""{"profileName":"小茶"}""")
        val index = json.encodeToString(LibraryFile.serializer(), saved)
        assertTrue("Profile name disappeared on save", index.contains("小茶"))
    }

    @Test fun originalArchiveFixtureHasSevenBooksAndOnlyPublicDomainText() {
        val data = ArchiveCatalog.decode(File("src/test/resources/books/archive.json").readText())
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
        val data = ArchiveCatalog.decode(File("src/test/resources/books/archive.json").readText())
        val editions = data.alternatives.getValue("dushu_honglou")
        val primary = editions.first().book
        val alternate = editions[1].book.copy(id = primary.id, tocCount = 120, lastOpenedAt = 500, chapterIndex = 1)
        val origin = editions.first().paragraphs.entries.first()
        val saved = editions[1].paragraphs + (origin.key to origin.value)
        val restored = restoreArchiveEdition(primary, alternate, saved)
        assertEquals(108, restored?.chapters?.size)
        assertEquals(120, restored?.tocCount)
        assertEquals(1, restored?.chapterIndex)
        assertEquals(primary.archiveKey, restoreArchiveEdition(primary.copy(lastOpenedAt = 600), alternate, saved)?.archiveKey)
        assertEquals("旧书札记", restoreArchiveEdition(primary.copy(lastOpenedAt = 600), alternate.copy(remark = "旧书札记"), saved)?.remark)
        assertNull(restoreArchiveEdition(primary, alternate, saved + (origin.key to listOf("改写的原文"))))
        assertNull(restoreArchiveEdition(primary, alternate.copy(archiveKey = "unknown"), saved))
        assertEquals(alternate, restoreArchiveEdition(null, alternate, saved))
        val empty = LibraryFile().withRestoredArchive(null, alternate, restored!!)
        assertEquals(1, empty.books.size)
        assertTrue(empty.archiveEditions.isEmpty())
        val merged = empty.withRestoredArchive(alternate, primary, restored)
        assertEquals(2, merged.archiveEditions.getValue(primary.id).map { it.id }.distinct().size)
    }

    @Test fun catalogOnlyBooksAreNotPresentedAsUnreadText() {
        val data = ArchiveCatalog.decode(File("src/test/resources/books/archive.json").readText())
        data.books.filter { it.book.metadataOnly }.forEach {
            assertEquals("已收录目录", app.justread.ui.shelfStatus(it.book))
        }
    }

    @Test fun localShelfProgressUsesTheSameTextLengthAsTheDesignPrototype() {
        val data = ArchiveCatalog.decode(File("src/test/resources/books/archive.json").readText())
        val ci = data.books.first { it.book.id == "cihua" }.book
        assertEquals(110f / 849f, app.justread.ui.progressInBook(ci), 0.0001f)
        val red = data.books.first { it.book.id == "dushu_honglou" }.book
        assertEquals(1f / 120f, app.justread.ui.progressInBook(red.copy(chapterIndex = 1)), 0.0001f)
    }

    @Test fun whiteAppearanceAndPaperSurviveInBackupsFromOlderVersions() {
        val payload = BackupPayload(appearance = "white", settings = ReaderSettings(theme = "white"))
        // 0.2.2 及更早版本的备份不带外观版本号，按旧形状手写；新版编码器只写当前三项，不会再写出 white。
        val old = kotlinx.serialization.json.Json.encodeToString(BackupEnvelope.serializer(), BackupEnvelope(payload = payload))
        assertEquals(payload, BackupCodec.decode(old.encodeToByteArray(), null))
    }

    @Test fun searchDistinguishesWholeTitleOrAuthorFromPartialMatches() {
        val title = "  My Alice  "
        val author = " 林小茶 "
        assertTrue(app.justread.ui.screens.matchesSearch(title, author, "my ALICE", exact = true))
        assertTrue(app.justread.ui.screens.matchesSearch(title, author, "林小茶", exact = true))
        assertFalse(app.justread.ui.screens.matchesSearch(title, author, "alice", exact = true))
        assertTrue(app.justread.ui.screens.matchesSearch(title, author, "alice", exact = false))
        assertFalse(app.justread.ui.screens.matchesSearch(title, author, "  ", exact = false))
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
