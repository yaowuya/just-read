package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.reader.Anchor
import app.justread.reader.ChapterOffsets
import app.justread.ui.shelfStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPositionFinishedTest {
    private val body = listOf("第一段内容", "第二段内容")

    private fun finishedBook(chapterIndex: Int) = Book(
        id = "net-book",
        title = "长篇连载",
        author = "作者",
        sourceId = "https://source.example",
        url = "https://source.example/book",
        chapters = listOf(
            ChapterMeta("c-0", "第一章", "https://source.example/0"),
            ChapterMeta("c-1", "第二章", "https://source.example/1"),
            ChapterMeta("c-2", "第三章", "https://source.example/2"),
            ChapterMeta("c-3", "第四章", "https://source.example/3"),
        ),
        tocCount = 4,
        chapterIndex = chapterIndex,
        paragraphIndex = 0,
        characterOffset = 0,
        chapterFraction = 1f,
        lastOpenedAt = 100L,
        finished = true,
    )

    @Test fun advancingToLaterChapterClearsFinishedAndRestoresProgressDisplay() {
        val saved = finishedBook(chapterIndex = 1).withSavedPosition(
            chapterIndex = 2,
            paragraphIndex = 0,
            characterOffset = 0,
            body = body,
            now = 200L,
        )

        assertFalse(saved.finished)
        assertEquals(200L, saved.lastOpenedAt)
        assertEquals("已读 50.0%", shelfStatus(saved))
        assertEquals(
            50,
            ChapterOffsets(body).percent(saved.chapterIndex, saved.chapters.size, Anchor(saved.paragraphIndex, saved.characterOffset), saved.finished),
        )
    }

    @Test fun stayingOnSameChapterOrMovingBackwardKeepsFinished() {
        val book = finishedBook(chapterIndex = 2)

        val stayed = book.withSavedPosition(chapterIndex = 2, paragraphIndex = 1, characterOffset = 2, body = body, now = 200L)
        assertTrue(stayed.finished)
        assertEquals("已读完", shelfStatus(stayed))

        val backward = book.withSavedPosition(chapterIndex = 1, paragraphIndex = 0, characterOffset = 0, body = body, now = 201L)
        assertTrue(backward.finished)
        assertEquals("已读完", shelfStatus(backward))
    }
}
