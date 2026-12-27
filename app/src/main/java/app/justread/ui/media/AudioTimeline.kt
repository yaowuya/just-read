package app.justread.ui.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 播放与定时共用的秒数显示，跨小时的音轨保留总小时数。 */
internal fun audioClock(seconds: Int): String {
    val hours = seconds / 3600
    val minutes = (seconds / 60 % 60).toString().padStart(2, '0')
    val rest = (seconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:$minutes:$rest" else "$minutes:$rest"
}

/** 一个本地文档的毫秒进度。轮询只更新显示，定位和暂停等节点才提交给外部。 */
internal class AudioTimeline(initialPosition: Int, private val onProgress: (Int) -> Unit) {
    private var saved = initialPosition.coerceAtLeast(0)
    private val cursor = MutableStateFlow(saved)
    val position = cursor.asStateFlow()
    var duration = 0
        private set

    /** 每次打开都以实际时长为准。正时长不保证解码器支持定位。 */
    fun prepare(length: Int) {
        require(length > 0)
        duration = length
        sample(cursor.value)
    }

    /** 解码器可能先返回零点再报告不可定位，丢弃本次采样，避免停止或退出时覆盖旧书签。 */
    fun rejectUnseekable() {
        cursor.value = saved
    }

    /** 部分设备以负数表示时间戳不可用，保留上次成功读取的位置。 */
    fun sample(value: Int) {
        if (value >= 0) cursor.value = value.coerceAtMost(duration)
    }

    /** 立即显示目标。播放中的定位等解码器确认或用户退出后再提交，以便撤销不支持的跳转。 */
    fun seek(value: Int, waitForDecoder: Boolean = false) {
        cursor.value = value.coerceIn(0, duration)
        if (!waitForDecoder) checkpoint()
    }

    /** 按音轨前后跳 15 秒，与倍速无关。长音频末尾先用 Long 相加以免溢出。 */
    fun skipTarget(forward: Boolean): Int =
        (cursor.value + if (forward) 15_000L else -15_000L).coerceIn(0L, duration.toLong()).toInt()

    /** 完播保留终点，直到用户再次点击播放。 */
    fun replayIfFinished() {
        if (cursor.value == duration) seek(0)
    }

    /** 加载取消、暂停后再退出等场景不会覆盖已有记录。 */
    fun checkpoint() {
        val at = cursor.value
        if (duration > 0 && at != saved) {
            runCatching { onProgress(at) }.onSuccess { saved = at }
        }
    }
}

/** 按设备单调时钟倒计时，暂停播放或切换倍速不改变已选的截止时间。 */
internal class AudioSleepTimer(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val onTimeout: () -> Unit,
) {
    private var timer: Job? = null
    private val remaining = MutableStateFlow(0)
    val seconds = remaining.asStateFlow()

    /** 替换原定时，传入 0 取消。 */
    fun set(minutes: Int) {
        timer?.cancel()
        remaining.value = minutes * 60
        if (minutes == 0) return
        val end = now() + minutes * 60_000L
        timer = scope.launch {
            while (true) {
                val left = end - now()
                if (left <= 0) break
                remaining.value = ((left + 999) / 1000).toInt()
                delay(minOf(1000L, left))
            }
            remaining.value = 0
            onTimeout()
        }
    }
}
