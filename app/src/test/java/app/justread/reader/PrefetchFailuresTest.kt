package app.justread.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefetchFailuresTest {
    @Test fun skipsAfterThreeConsecutiveFailuresAndClearsOnSuccess() {
        val tracker = PrefetchFailures()
        assertTrue(tracker.shouldTry("book", "chapter-4"))
        repeat(3) { tracker.failure("book", "chapter-4") }
        assertFalse(tracker.shouldTry("book", "chapter-4"))
        assertTrue(tracker.shouldTry("book", "chapter-5"))

        tracker.success("book", "chapter-4")
        assertTrue(tracker.shouldTry("book", "chapter-4"))
    }

    @Test fun chapterIdentitySeparatesMovedChaptersAndResetClearsABook() {
        val tracker = PrefetchFailures()
        repeat(3) { tracker.failure("book", "old-chapter") }
        assertFalse(tracker.shouldTry("book", "old-chapter"))
        assertTrue(tracker.shouldTry("book", "new-chapter"))

        tracker.reset("book")
        assertTrue(tracker.shouldTry("book", "old-chapter"))
    }
}
