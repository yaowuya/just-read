package app.justread.reader

/** Consecutive prefetch failures per chapter, so a permanently broken chapter is not retried forever. */
internal class PrefetchFailures(private val maxFailures: Int = 3) {
    // Chapter id, not index: a catalog or source change can move a different chapter to the
    // failed index, and that chapter must not inherit the old failure count.
    private val counts = mutableMapOf<Pair<String, String>, Int>()

    fun shouldTry(bookId: String, chapterId: String): Boolean =
        (counts[bookId to chapterId] ?: 0) < maxFailures

    fun success(bookId: String, chapterId: String) {
        counts.remove(bookId to chapterId)
    }

    fun failure(bookId: String, chapterId: String) {
        val key = bookId to chapterId
        counts[key] = (counts[key] ?: 0) + 1
    }

    /** Forget every chapter of [bookId] after its catalog or source changed. */
    fun reset(bookId: String) {
        counts.keys.removeAll { it.first == bookId }
    }
}
