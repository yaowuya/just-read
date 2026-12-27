package app.justread.importing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull

/** 让页面只等待扫描结果。同步的文档提供方可能忽略取消，不能让页面协程负责等待它退出。 */
internal class DocumentScanRunner {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slot = Semaphore(1)

    /** 超时返回 null，页面离开时继续传播取消。后台查询只持有本次授权所需的参数。 */
    suspend fun scan(
        cancelQuery: () -> Unit,
        query: CoroutineScope.() -> BookDirectoryScan,
    ): BookDirectoryScan? = withTimeoutOrNull(30_000L) {
        // 等待也计入时限。只有提供方真正退出后才让下一次查询启动，避免反复切换范围堆积阻塞调用。
        slot.acquire()
        val task = worker.async { query() }
        task.invokeOnCompletion { slot.release() }
        try {
            task.await()
        } finally {
            if (task.isActive) {
                task.cancel()
                // 取消也可能涉及阻塞的跨进程调用，不能放在页面线程上执行。
                worker.launch {
                    try {
                        cancelQuery()
                    } catch (_: RuntimeException) {
                        // 即使提供方拒绝取消通知，也已停止等待，查询退出后才会释放名额。
                    }
                }
            }
        }
    }
}
