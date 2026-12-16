package app.justread.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {
    @Test fun onlyTransientFailuresAreRetried() {
        assertTrue(RetryPolicy.isRetryable(SourceTransportException(SourceTransportException.Kind.TIMEOUT, "timeout")))
        assertTrue(RetryPolicy.isRetryable(SourceTransportException(SourceTransportException.Kind.NETWORK, "network")))
        assertTrue(RetryPolicy.isRetryable(SourceTransportException(SourceTransportException.Kind.HTTP_STATUS, "server", 503)))
        assertFalse(RetryPolicy.isRetryable(SourceTransportException(SourceTransportException.Kind.HTTP_STATUS, "missing", 404)))
        assertFalse(RetryPolicy.isRetryable(IllegalStateException("not transport")))
    }

    @Test fun attemptsAndDelaysAreBounded() {
        assertEquals(3, RetryPolicy.MAX_ATTEMPTS)
        assertEquals(0L, RetryPolicy.delayBefore(0))
        assertEquals(300L, RetryPolicy.delayBefore(1))
        assertEquals(800L, RetryPolicy.delayBefore(2))
        assertEquals(1500L, RetryPolicy.delayBefore(3))
        assertEquals(0L, RetryPolicy.delayBefore(99))
    }
}
