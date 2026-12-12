package app.justread.data

import app.justread.source.SearchHit

/** One owner per query. Only publish snapshots, never expose the mutable index to Compose. */
internal class SearchAccumulator(previous: List<SearchHit>) {
    private val index = linkedMapOf<Pair<String, String>, SearchHit>()
    private var lastPublished: Long? = null
    private var publishedSize = previous.size

    init { previous.forEach { index[it.sourceUrl to it.bookUrl] = it } }

    fun add(batch: List<SearchHit>, now: Long, finished: Boolean = false): List<SearchHit>? {
        batch.forEach { index.putIfAbsent(it.sourceUrl to it.bookUrl, it) }
        if (index.size == publishedSize) return null
        val last = lastPublished
        if (!finished && last != null && now - last < 150) return null
        lastPublished = now
        publishedSize = index.size
        return index.values.toList()
    }
}
