package app.justread.ui.media

import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.CancellationSignal
import android.os.SystemClock
import android.system.Os
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 加载失败时保留位置，由用户决定重试或返回。 */
internal enum class AudioStatus(val label: String, val failed: Boolean = false) {
    Loading("正在读取音频…"), Ready("点播放开始听书"), Playing("正在播放"), Paused("已暂停"),
    Interrupted("音频被其他应用占用，已暂停"), TimedOut("定时结束，已暂停"),
    Invalid("无法读取音频。请检查文件和访问权限，或返回选择本地音频文件。", true),
    Unseekable("此音频不支持定位，请选择其他本地音频文件。", true),
    Unavailable("没有可用的音频输出或无法获取音频焦点，请检查设备后重试。", true),
    Failed("播放中断。请检查文件是否完整，或尝试使用正常倍速。", true),
}

/** 每个页面独占一个播放器。IO 线程绑定文档后交给主线程，回调、播放控制和停止都在主线程执行。 */
internal class AudioPlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val uri: Uri,
    private val title: String,
    val timeline: AudioTimeline,
) {
    var status by mutableStateOf(AudioStatus.Loading)
        private set
    var rate by mutableFloatStateOf(1f)
        private set
    val sleep = AudioSleepTimer(scope, SystemClock::elapsedRealtime) { stop(AudioStatus.TimedOut) }
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var foreground = false
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var opening: CancellationSignal? = null
    private var loadJob: Job? = null
    private var timeout: Job? = null
    private var pendingSeek: Int? = null
    private var appliedRate = 1f

    /** 首次进入只读取时长。回到前台时绝不自行恢复声音。 */
    fun enter() {
        foreground = true
        if (timeline.duration == 0 && !status.failed) load(play = false)
    }

    /** 在 ON_PAUSE、页面销毁和主动返回时同步停止，重复调用安全。 */
    fun leave() {
        foreground = false
        sleep.set(0)
        stop(if (status.failed || timeline.duration == 0) status else AudioStatus.Paused)
    }

    /** 即使上次失败发生在播放中，重试也只载入文件。 */
    fun retry() = load(play = false)

    private fun load(play: Boolean) {
        if (!foreground || opening != null) return
        status = AudioStatus.Loading
        val signal = CancellationSignal()
        opening = signal
        armTimeout()
        loadJob = scope.launch(Dispatchers.Main.immediate) {
            // IO 完成到主线程接收结果之间也可能取消。单独跟踪未交接的实例，等 IO 退出后再释放。
            var pending: MediaPlayer? = null
            try {
                val active = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    require(uri.scheme == ContentResolver.SCHEME_CONTENT && !uri.authority.isNullOrBlank())
                    require(acceptsAudioDocument(uri.scheme, resolver.getType(uri), title))
                    requireNotNull(resolver.openAssetFileDescriptor(uri, "r", signal)).use { file ->
                        signal.throwIfCanceled()
                        val length = file.length
                        checkHeader(file, length)
                        signal.throwIfCanceled()
                        MediaPlayer().also {
                            pending = it
                            bind(it, file, length)
                        }
                    }
                }
                if (opening === signal) {
                    player = active
                    pending = null
                    attach(active, play)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (opening === signal) stop(AudioStatus.Invalid)
            } finally {
                pending?.let { runCatching { it.release() } }
            }
        }
    }

    private fun checkHeader(file: AssetFileDescriptor, length: Long) {
        val offset = file.startOffset
        if (length == AssetFileDescriptor.UNKNOWN_LENGTH) require(offset == 0L)
        else require(length >= 12 && offset in 0..Long.MAX_VALUE - length)
        // pread 既不改变共享游标，也不会从容器文件开头读取其他文档的内容。
        val bytes = ByteArray(12)
        require(Os.pread(file.fileDescriptor, bytes, 0, bytes.size, offset) == bytes.size && isAudioHeader(bytes))
    }

    private fun bind(active: MediaPlayer, file: AssetFileDescriptor, length: Long) {
        // setDataSource 同步复制 FD，保留提供方限定的文档区间，返回后即可关闭原描述符。
        active.setAudioAttributes(attributes)
        if (length == AssetFileDescriptor.UNKNOWN_LENGTH) active.setDataSource(file.fileDescriptor)
        else active.setDataSource(file.fileDescriptor, file.startOffset, length)
    }

    private fun attach(active: MediaPlayer, play: Boolean) {
        active.setOnErrorListener { source, _, _ ->
            if (source === player) stop(if (status == AudioStatus.Loading) AudioStatus.Invalid else AudioStatus.Failed)
            true
        }
        active.setOnInfoListener { source, what, _ ->
            if (source !== player || what != MediaPlayer.MEDIA_INFO_NOT_SEEKABLE) return@setOnInfoListener false
            timeline.rejectUnseekable()
            stop(AudioStatus.Unseekable)
            true
        }
        active.setOnPreparedListener { source ->
            if (source === player) guarded(AudioStatus.Invalid) {
                check(source.trackInfo.any { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO })
                timeline.prepare(source.duration)
                opening = null
                timeout?.cancel()
                status = AudioStatus.Ready
                if (play) begin(source)
            }
        }
        active.setOnSeekCompleteListener { source ->
            if (source === player && pendingSeek != null) guarded { finishSeek(source) }
        }
        active.setOnCompletionListener { source ->
            if (source === player && pendingSeek == null && status == AudioStatus.Playing) {
                timeline.seek(timeline.duration)
                sleep.set(0)
                stop(AudioStatus.Paused, sample = false)
            }
        }
        active.prepareAsync()
    }

    /** 仅由播放按钮发起。中断后播放器已经释放，重新打开仍受前台和本次请求的约束。 */
    fun toggle() {
        if (!foreground || status.failed || status == AudioStatus.Loading) return
        if (status == AudioStatus.Playing) stop(AudioStatus.Paused)
        else player?.let(::begin) ?: load(play = true)
    }

    private fun audioOutput(): AudioManager? = context.getSystemService(AudioManager::class.java)
        ?.takeIf { it.getDevices(AudioManager.GET_DEVICES_OUTPUTS).isNotEmpty() }

    private fun begin(active: MediaPlayer) = guarded(AudioStatus.Unavailable) {
        val audio = requireNotNull(audioOutput())
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                if (change < 0 && player === active) stop(AudioStatus.Interrupted)
            }.build()
        focus = request
        check(audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        timeline.replayIfFinished()
        status = AudioStatus.Playing
        guarded {
            if (timeline.position.value == 0) start(active) else sendSeek(active)
        }
    }

    private fun start(active: MediaPlayer) {
        active.start()
        applySpeed(active)
    }

    private fun applySpeed(active: MediaPlayer) {
        // start() 返回时解码器可能还没开始播放，保持待应用状态交给轮询重试。
        if (rate == appliedRate || !active.isPlaying) return
        active.playbackParams = active.playbackParams.setSpeed(rate)
        appliedRate = rate
    }

    /** Android 在暂停时设置非零倍速会自行播放，未播放时只记住用户的选择。 */
    fun speed(value: Float) {
        rate = value
        val active = player ?: return
        if (status == AudioStatus.Playing && pendingSeek == null) guarded { applySpeed(active) }
    }

    /** 暂停时只更新书签，播放中等最后一次定位确认后提交。 */
    fun seek(value: Int) {
        if (!foreground || status.failed || status == AudioStatus.Loading) return
        timeline.seek(value, waitForDecoder = status == AudioStatus.Playing)
        if (timeline.position.value == timeline.duration) {
            sleep.set(0)
            stop(AudioStatus.Paused, sample = false)
        } else if (status == AudioStatus.Playing && pendingSeek == null) guarded {
            val active = requireNotNull(player)
            active.pause()
            sendSeek(active)
        }
    }

    private fun sendSeek(active: MediaPlayer) {
        val at = timeline.position.value
        pendingSeek = at
        armTimeout()
        active.seekTo(at.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    private fun finishSeek(active: MediaPlayer) {
        // 回调没有定位序号。保持单次在途，连续点击只在上次回调后执行最新目标。
        if (pendingSeek != timeline.position.value) return sendSeek(active)
        pendingSeek = null
        timeout?.cancel()
        timeline.checkpoint()
        start(active)
    }

    private fun armTimeout() {
        timeout?.cancel()
        timeout = scope.launch {
            delay(15_000)
            stop(AudioStatus.Invalid)
        }
    }

    /** 失去全部输出时停止。等待定位期间只检查输出，避免旧时间戳覆盖目标或倍速设置意外恢复播放。 */
    fun poll() {
        if (status != AudioStatus.Playing) return
        guarded {
            if (audioOutput() == null) {
                stop(AudioStatus.Unavailable)
            } else if (pendingSeek == null) {
                val active = requireNotNull(player)
                applySpeed(active)
                timeline.sample(active.currentPosition)
            }
        }
    }

    private inline fun guarded(error: AudioStatus = AudioStatus.Failed, action: () -> Unit) {
        try {
            action()
        } catch (_: Exception) {
            stop(error)
        }
    }

    private fun stop(next: AudioStatus, sample: Boolean = true) {
        val active = player
        player = null // 先撤销回调归属，再释放资源；旧文件或旧焦点的迟到回调不能控制新会话。
        timeout?.cancel()
        loadJob?.cancel()
        runCatching { opening?.cancel() }
        opening = null
        releasePlayer(active, sample && !next.failed)
        focus?.let { request ->
            runCatching { context.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request) }
        }
        focus = null
        pendingSeek = null
        appliedRate = 1f
        if (next.failed) {
            rate = 1f
            sleep.set(0)
        }
        status = next
        timeline.checkpoint()
    }

    private fun releasePlayer(active: MediaPlayer?, sample: Boolean) {
        active ?: return
        if (sample && status == AudioStatus.Playing && pendingSeek == null) runCatching {
            active.pause()
            timeline.sample(active.currentPosition)
        }
        runCatching { active.release() }
    }
}
