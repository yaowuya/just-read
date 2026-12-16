package app.justread.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderNavigationTest {
    @Test fun middleChapterMovesBothWays() {
        assertEquals(ChapterTurnTarget.Open(2, toEnd = false), chapterTurnTarget(1, 3, 1, true))
        assertEquals(ChapterTurnTarget.Open(0, toEnd = true), chapterTurnTarget(1, 3, -1, true))
    }

    @Test fun lastChapterFinishesOnlyForManualTurns() {
        assertEquals(ChapterTurnTarget.Finish, chapterTurnTarget(3, 3, 1, true))
        assertEquals(ChapterTurnTarget.None, chapterTurnTarget(3, 3, 1, false))
    }

    @Test fun firstChapterReportsTheBoundary() {
        assertEquals(ChapterTurnTarget.First, chapterTurnTarget(0, 3, -1, true))
        assertEquals(ChapterTurnTarget.First, chapterTurnTarget(0, 3, -1, false))
    }

    @Test fun zeroDeltaDoesNothing() {
        assertEquals(ChapterTurnTarget.None, chapterTurnTarget(2, 3, 0, true))
    }

    @Test fun readerChromeShowsChapterTotalAndChapterPageProgress() {
        assertEquals("1 / 253", readerChapterProgress(0, 253))
        assertEquals("188 / 188", readerChapterProgress(187, 188))
        assertEquals("0% · 1/13", readerPageProgress(0, 0, 13))
        assertEquals("99% · 24/24", readerPageProgress(99, 23, 24))
    }

    @Test fun tocFocusRowCentersCurrentChapterWithTwoRowsOfContext() {
        assertEquals(0, tocFocusRow(0, 0, descending = false))
        assertEquals(0, tocFocusRow(10, 0, descending = false))
        assertEquals(0, tocFocusRow(10, 1, descending = false))
        assertEquals(3, tocFocusRow(10, 5, descending = false))
        assertEquals(2, tocFocusRow(10, 5, descending = true))
        assertEquals(6, tocFocusRow(10, 1, descending = true))
    }

    @Test fun edgeTurnRequiresAnIdleReader() {
        assertTrue(boundaryTurnAllowed(false, false, false, false, false))
        assertFalse(boundaryTurnAllowed(true, false, false, false, false))
        assertFalse(boundaryTurnAllowed(false, true, false, false, false))
        assertFalse(boundaryTurnAllowed(false, false, true, false, false))
        assertFalse(boundaryTurnAllowed(false, false, false, true, false))
        assertFalse(boundaryTurnAllowed(false, false, false, false, true))
    }

    @Test fun edgeTurnTriggersOncePerGestureAndResetsAfterFling() = runBlocking {
        val turns = mutableListOf<Int>()
        val connection = EdgeTurnConnection(100f, { true }, { true }, { false }, { turns += it })

        connection.onPostScroll(Offset.Zero, Offset(-60f, 0f), NestedScrollSource.UserInput)
        assertTrue(turns.isEmpty())
        connection.onPostScroll(Offset.Zero, Offset(-60f, 0f), NestedScrollSource.UserInput)
        assertEquals(listOf(-1), turns)
        connection.onPostScroll(Offset.Zero, Offset(-60f, 0f), NestedScrollSource.UserInput)
        assertEquals(listOf(-1), turns)

        connection.onPostFling(Velocity.Zero, Velocity.Zero)
        connection.onPostScroll(Offset.Zero, Offset(-60f, 0f), NestedScrollSource.UserInput)
        connection.onPostScroll(Offset.Zero, Offset(-60f, 0f), NestedScrollSource.UserInput)
        assertEquals(listOf(-1, -1), turns)
    }

    @Test fun edgeTurnUsesTheEndAtTheLastPage() = runBlocking {
        val turns = mutableListOf<Int>()
        val connection = EdgeTurnConnection(100f, { true }, { false }, { true }, { turns += it })
        connection.onPostScroll(Offset.Zero, Offset(120f, 0f), NestedScrollSource.UserInput)
        assertEquals(listOf(1), turns)
    }

    @Test fun edgeTurnIgnoresChromeAndSelection() = runBlocking {
        val turns = mutableListOf<Int>()
        val connection = EdgeTurnConnection(100f, { false }, { true }, { false }, { turns += it })
        connection.onPostScroll(Offset.Zero, Offset(-200f, 0f), NestedScrollSource.UserInput)
        assertTrue(turns.isEmpty())
    }

    @Test fun singlePageUsesSwipeDirection() = runBlocking {
        val turns = mutableListOf<Int>()
        val connection = EdgeTurnConnection(100f, { true }, { true }, { true }, { turns += it })
        // A leftward/forward swipe is negative and opens the next chapter.
        connection.onPostScroll(Offset.Zero, Offset(-120f, 0f), NestedScrollSource.UserInput)
        assertEquals(listOf(1), turns)

        val backward = EdgeTurnConnection(100f, { true }, { true }, { true }, { turns += it })
        backward.onPostScroll(Offset.Zero, Offset(120f, 0f), NestedScrollSource.UserInput)
        assertEquals(listOf(1, -1), turns)
    }
}
