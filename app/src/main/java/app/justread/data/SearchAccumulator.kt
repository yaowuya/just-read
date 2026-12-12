package app.justread.data

import app.justread.source.SearchHit

/** One owner per query. Only publish snapshots, never expose the mutable index to Compose. */
internal class SearchAccumulator(previous: List<SearchHit>) {
    private val index = linkedMapOf<Pair<String, String>, SearchHit>()
    private var lastPublished: Long? = null
    private var publishedSize = previous.size
    val size: Int get() = index.size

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

/** 当前检索页的工作集。空结果和失败也算完成，暂停时未返回的书源仍可继续。 */
internal class SearchPage(targets: Set<String>, previous: List<SearchHit>) {
    private val unfinished = targets.toMutableSet()
    private val results = SearchAccumulator(previous)
    private val initialSize = results.size
    val remaining: Set<String> get() = unfinished.toSet()
    var progress = SearchProgress(0, unfinished.size, 0)
        private set

    /** 续搜沿用整页开始时的结果数。有书源失败时也不能断言没有更多结果。 */
    val completedWithoutNewHits: Boolean
        get() = unfinished.isEmpty() && progress.failures == 0 && results.size == initialSize

    /** 续搜只收窄原范围；后来启用的来源要等下一次主动提交。 */
    fun restrictTo(enabled: Set<String>) {
        unfinished.retainAll(enabled)
        progress = progress.copy(total = progress.done + unfinished.size)
    }

    fun record(url: String, response: Result<List<SearchHit>>, now: Long): List<SearchHit>? {
        if (!unfinished.remove(url)) return null
        progress = progress.copy(done = progress.done + 1,
            failures = progress.failures + if (response.isFailure) 1 else 0,
            error = response.exceptionOrNull()?.message ?: progress.error)
        return results.add(response.getOrDefault(emptyList()), now, finished = unfinished.isEmpty())
    }

    /** 暂停也必须发布最后一小批结果，否则继续时这些来源已算完成。 */
    fun flush(): List<SearchHit>? = results.add(emptyList(), 0L, finished = true)
}
