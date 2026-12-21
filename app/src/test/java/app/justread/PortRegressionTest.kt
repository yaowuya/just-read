package app.justread

import androidx.compose.ui.graphics.Color
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.domain.ReaderSettings
import app.justread.source.SourceImport
import app.justread.ui.progressInBook
import app.justread.ui.reader.readerTones
import app.justread.ui.screens.alreadyOnShelf
import app.justread.ui.screens.filterSources
import app.justread.ui.screens.sourceGroups
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PortRegressionTest {
    private val book = Book("test", "明信片", "作者", chapters = listOf(ChapterMeta("one", "序", paragraphCount = 1)))
    private fun source(group: String) = BookSource("https://book.example.org/", "书源", group = group, rawJson = "{}")

    @Test fun sourceIconsNeverContainAnUnpairedSurrogate() {
        assertEquals("📂", app.justread.ui.screens.sourceInitial("📂书源"))
        assertEquals("源", app.justread.ui.screens.sourceInitial("\uD83D"))
        assertEquals("月", app.justread.ui.screens.sourceInitial(" 月下"))
    }

    @Test fun sourceGroupsAreIndividualTags() {
        val source = source("精选,古典，精选")
        assertEquals(setOf("精选", "古典"), sourceGroups(listOf(source)).toSet())
        assertEquals(listOf(source), filterSources(listOf(source), emptyList(), "", "all", "古典"))
    }

    @Test fun reimportingARemovedBookIsPossible() {
        assertFalse(alreadyOnShelf(book, listOf(book.copy(inShelf = false))))
    }

    @Test fun aLongSingleParagraphHasProgressEvenBeforeItsEnd() {
        assertEquals(.43f, progressInBook(book.copy(characterOffset = 43, chapterFraction = .43f)), .0001f)
    }

    @Test fun savedReaderChoicesResolveToTheirPaperAndInk() {
        fun assertPaper(theme: String, background: Long, ink: Long) {
            val saved = ReaderSettings(theme = theme).clamped()
            assertEquals(theme, saved.theme)
            val tones = readerTones(saved.theme)
            assertEquals("$theme paper", Color(background), tones.background)
            assertEquals("$theme ink", Color(ink), tones.ink)
        }

        assertEquals("paper", ReaderSettings().theme)
        assertPaper("paper", 0xFFF6EED9, 0xFF30312D)
        assertPaper("white", 0xFFFFFFFF, 0xFF242621)
        assertPaper("light", 0xFFFDFCF8, 0xFF30312D)
        assertPaper("sage", 0xFFE7ECE3, 0xFF343B32)
        assertPaper("mist", 0xFFEDF2F5, 0xFF29313A)
        assertPaper("dark", 0xFF20211F, 0xFFD5D6CD)
    }

    @Test fun existingReaderSettingsTemporarilyUseDarkPaperWhenAppEntersNight() {
        val saved = Json.decodeFromString<ReaderSettings>("""{"theme":"sage"}""").clamped()

        assertEquals("sage", saved.displayedPaper(appNight = false))
        val atNight = readerTones(saved.displayedPaper(appNight = true))
        assertEquals(Color(0xFF20211F), atNight.background)
        assertEquals(Color(0xFFD5D6CD), atNight.ink)
        assertEquals("sage", saved.theme)
        assertEquals("sage", saved.displayedPaper(appNight = false))
    }

    @Test fun disablingAutomaticNightPaperPersistsAnExplicitPaperChoice() {
        val fixed = ReaderSettings(theme = "white", autoNightPaper = false)
        val saved = Json.decodeFromString<ReaderSettings>(Json.encodeToString(fixed)).clamped()

        assertFalse(saved.autoNightPaper)
        assertEquals("white", saved.displayedPaper(appNight = true))
        assertEquals("white", saved.displayedPaper(appNight = false))
        assertEquals("dark", ReaderSettings(theme = "dark").displayedPaper(appNight = false))
    }

    @Test fun wrappedDeclarativeSelectorsEvaluateAlternativesWithoutExecutingCode() {
        val rule = kotlinx.serialization.json.buildJsonObject {
            put("content", kotlinx.serialization.json.JsonPrimitive("{{@css:.chapter .original@text||.chapter@text}}"))
        }
        val preferred = "<div class='chapter'><i>译文</i><p class='original'>One</p><p class='original'>Two</p></div>"
        val fallback = "<div class='chapter'>Only paragraph</div>"
        val page = "https://book.example.org/a"
        assertEquals(listOf("One", "Two"), app.justread.source.RuleEngine.paragraphs(preferred, page, rule))
        assertEquals(listOf("Only paragraph"), app.justread.source.RuleEngine.paragraphs(fallback, page, rule))
    }

    @Test fun acceptsUtf8SourceFileWithBom() {
        val src = SourceImport.parse("\uFEFF" + """[{"bookSourceName":"📖古典","bookSourceUrl":"https://book.example.org/"}]""")
        assertEquals("📖古典", src.sources.single().name)
    }
}
