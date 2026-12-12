package app.justread

import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.domain.ReaderSettings
import app.justread.domain.paletteOf
import app.justread.source.SourceImport
import app.justread.ui.progressInBook
import app.justread.ui.screens.alreadyOnShelf
import app.justread.ui.screens.filterSources
import app.justread.ui.screens.sourceGroups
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

    @Test fun pureWhiteIsARealReaderOption() {
        assertEquals("white", ReaderSettings(theme = "white").clamped().theme)
        assertEquals(0xFFFFFFFFL, paletteOf("white").background)
        assertEquals(0xFFF6EED9L, paletteOf("paper").background)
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
