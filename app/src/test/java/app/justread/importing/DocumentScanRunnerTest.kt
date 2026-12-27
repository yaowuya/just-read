package app.justread.importing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

/** 用虚拟时钟控制页面等待时间，阻塞的提供方由测试主动释放。 */
@OptIn(ExperimentalCoroutinesApi::class)
class DocumentScanRunnerTest {
    @Test fun timeoutDoesNotWaitForQueryOrCancellationAndDiscardsLateBooks() = runTest {
        val runner = DocumentScanRunner()
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val release = CountDownLatch(1)
        val returned = CountDownLatch(1)
        val scan = async {
            runner.scan(cancelQuery = {
                cancelled.countDown()
                release.await(5, SECONDS)
            }) {
                started.countDown()
                release.await(5, SECONDS)
                returned.countDown()
                books("old")
            }
        }
        try {
            runCurrent()
            assertTrue(started.await(5, SECONDS))
            advanceTimeBy(29_999L)
            assertFalse(scan.isCompleted)
            advanceTimeBy(1L)
            runCurrent()
            assertTrue(scan.isCompleted)
            assertNull(scan.await())
            assertTrue(cancelled.await(5, SECONDS))
            assertEquals(1L, returned.count)
        } finally {
            release.countDown()
        }
        assertTrue(returned.await(5, SECONDS))
        assertNull(scan.await())
    }

    @Test fun cancelledQueryKeepsItsSlotAndAnExpiredRetryNeverStarts() = runTest {
        val runner = DocumentScanRunner()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val retryStarted = CountDownLatch(1)
        val original = async {
            runner.scan(cancelled::countDown) {
                started.countDown()
                release.await(5, SECONDS)
                books("old")
            }
        }
        try {
            runCurrent()
            assertTrue(started.await(5, SECONDS))
            original.cancel()
            runCurrent()
            assertTrue(original.isCompleted && original.isCancelled)
            assertTrue(cancelled.await(5, SECONDS))

            val retry = async {
                runner.scan({}) {
                    retryStarted.countDown()
                    books("expired")
                }
            }
            runCurrent()
            // IO 线程独立于虚拟时钟，先给错误并发的查询留出实际启动机会。
            assertFalse(retryStarted.await(100, MILLISECONDS))
            advanceTimeBy(30_000L)
            runCurrent()
            assertTrue(retry.isCompleted)
            assertNull(retry.await())
        } finally {
            release.countDown()
        }
        // 等最新一次扫描通过同一查询入口，确保排队超时的任务没有在释放后执行。
        val latest = withContext(Dispatchers.Default) { runner.scan({}) { books("latest") } }
        assertEquals("latest", latest?.books?.single()?.id)
        assertEquals(1L, retryStarted.count)
    }

    @Test fun permissionFailureReachesPageAndDoesNotDisableFutureScans() = runBlocking {
        val runner = DocumentScanRunner()
        val failure = runCatching { runner.scan({}) { throw SecurityException() } }.exceptionOrNull()
        assertTrue(failure is SecurityException)
        assertEquals("new", runner.scan({}) { books("new") }?.books?.single()?.id)
    }

    private fun books(id: String) = scanBookDirectory("root", false) { _, visit ->
        visit(id, "$id.txt", 1L, false)
    }
}
