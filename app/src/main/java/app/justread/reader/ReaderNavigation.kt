package app.justread.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

/** One chapter-level navigation decision shared by taps, keyboard, the bottom bar and auto-page. */
internal sealed interface ChapterTurnTarget {
    data class Open(val chapter: Int, val toEnd: Boolean) : ChapterTurnTarget
    data object Finish : ChapterTurnTarget
    data object First : ChapterTurnTarget
    data object None : ChapterTurnTarget
}

/**
 * Resolves a chapter turn without looking at pagination state.
 *
 * [allowFinish] is false for automatic page turns, so reaching the last chapter stops the timer
 * instead of silently marking the book finished. Manual taps, keys and the bottom bar pass true.
 */
internal fun chapterTurnTarget(
    chapter: Int,
    lastIndex: Int,
    delta: Int,
    allowFinish: Boolean,
): ChapterTurnTarget = when {
    delta > 0 && chapter < lastIndex -> ChapterTurnTarget.Open(chapter + 1, toEnd = false)
    delta > 0 && allowFinish -> ChapterTurnTarget.Finish
    delta > 0 -> ChapterTurnTarget.None
    delta < 0 && chapter > 0 -> ChapterTurnTarget.Open(chapter - 1, toEnd = true)
    delta < 0 -> ChapterTurnTarget.First
    else -> ChapterTurnTarget.None
}

/** Top-right reader label: current chapter position out of the whole catalog. */
internal fun readerChapterProgress(chapter: Int, chapterCount: Int): String =
    "${chapter + 1} / $chapterCount"

/** Bottom-right reader label: whole-book percentage plus the current chapter page. */
internal fun readerPageProgress(percent: Int, page: Int, pageCount: Int): String =
    "$percent% · ${page + 1}/$pageCount"

/** Keep the current chapter row visible with a little context above it when opening/locating the TOC. */
internal fun tocFocusRow(chapterCount: Int, chapter: Int, descending: Boolean): Int {
    if (chapterCount <= 0) return 0
    val index = chapter.coerceIn(0, chapterCount - 1)
    val display = if (descending) chapterCount - 1 - index else index
    return (display - 2).coerceAtLeast(0)
}

/** Edge swipes must not compete with the tool chrome, sheets, text selection, or a pending load. */
internal fun boundaryTurnAllowed(
    chrome: Boolean,
    sheetOpen: Boolean,
    selecting: Boolean,
    loading: Boolean,
    pending: Boolean,
): Boolean = !chrome && !sheetOpen && !selecting && !loading && !pending

/**
 * Turns an unconsumed horizontal drag at the first/last page into one chapter change.
 * The pager consumes normal page swipes; only leftover drag at an edge reaches here.
 */
internal class EdgeTurnConnection(
    private val threshold: Float,
    private val canTurn: () -> Boolean,
    private val atStart: () -> Boolean,
    private val atEnd: () -> Boolean,
    private val onEdge: (Int) -> Unit,
) : NestedScrollConnection {
    private var accumulated = 0f
    private var triggered = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || triggered || !canTurn()) return Offset.Zero
        val dx = available.x
        if (dx == 0f) return Offset.Zero
        if (accumulated != 0f && (accumulated > 0f) != (dx > 0f)) accumulated = 0f
        accumulated += dx
        if (abs(accumulated) < threshold) return Offset.Zero
        when {
            atStart() && !atEnd() -> {
                triggered = true
                onEdge(-1)
            }
            atEnd() && !atStart() -> {
                triggered = true
                onEdge(1)
            }
            atStart() && atEnd() -> {
                triggered = true
                // available.x follows the raw pointer delta: a leftward swipe (forward) is
                // negative, a rightward swipe (backward) is positive.
                onEdge(if (accumulated < 0f) 1 else -1)
            }
        }
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        accumulated = 0f
        triggered = false
        return Velocity.Zero
    }
}
