package app.justread.source

/** Bounded retry for one request; only transient transport failures are retried. */
internal object RetryPolicy {
    /** Default attempts when a source declares no `retry`; a declared retry sets the attempt count. */
    const val MAX_ATTEMPTS = 3
    private val backoffMs = longArrayOf(0L, 300L, 800L, 1_500L)

    fun isRetryable(error: Throwable): Boolean =
        error is SourceTransportException &&
            (error.transient || (error.kind == SourceTransportException.Kind.HTTP_STATUS && error.status in 500..599))

    fun delayBefore(attempt: Int): Long = backoffMs.getOrElse(attempt) { 0L }
}
