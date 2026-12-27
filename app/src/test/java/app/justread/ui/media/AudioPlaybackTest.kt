package app.justread.ui.media

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 只用内存中的文件头和毫秒位置验证听书规则，不访问文件提供方和音频设备。 */
class AudioPlaybackTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun replacingOrCancellingSleepDoesNotLeaveAnOldPausePending() = runTest {
        var pauses = 0
        val timer = AudioSleepTimer(this, { testScheduler.currentTime }) { pauses++ }
        timer.set(1)
        advanceTimeBy(20_000)
        timer.set(1)
        advanceTimeBy(40_000)
        runCurrent()
        assertEquals(0, pauses)
        assertEquals(20, timer.seconds.value)
        timer.set(0)
        advanceTimeBy(60_000)
        assertEquals(0, pauses)
        timer.set(1)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, timer.seconds.value)
        assertEquals(1, pauses)
    }

    @Test fun aLongRecordingShowsElapsedHoursWithoutWrappingAfterOneDay() {
        assertEquals("00:00", audioClock(0))
        assertEquals("59:59", audioClock(3599))
        assertEquals("1:00:00", audioClock(3600))
        assertEquals("27:04:05", audioClock(97_445))
    }

    @Test fun pollingDoesNotWriteAndPauseThenExitOnlySavesOnce() {
        val saved = mutableListOf<Int>()
        val audio = AudioTimeline(12_345) { saved.add(it) }
        audio.checkpoint() // 取消加载时保留原有进度
        audio.prepare(42_000)
        assertEquals(12_345, audio.position.value)
        audio.sample(13_111)
        audio.sample(14_234)
        assertTrue(saved.isEmpty())
        audio.checkpoint()
        audio.checkpoint()
        audio.seek(9_001)
        audio.checkpoint()
        assertEquals(listOf(14_234, 9_001), saved)
    }

    @Test fun failedDeviceSampleKeepsLastPositionAndFailedSaveCanRetryOnExit() {
        val saved = mutableListOf<Int>()
        var fail = true
        val audio = AudioTimeline(15_000) {
            check(!fail)
            saved.add(it)
        }
        audio.prepare(45_000)
        audio.sample(21_056)
        audio.sample(-1)
        audio.checkpoint()
        fail = false
        audio.checkpoint()
        assertEquals(listOf(21_056), saved)
        audio.seek(-1)
        assertEquals(0, audio.position.value)
    }

    @Test fun unseekableAudioKeepsTheLastBookmarkOnExitAndRetry() {
        val saved = mutableListOf<Int>()
        val audio = AudioTimeline(18_500) { saved.add(it) }
        audio.prepare(42_000)
        audio.sample(0) // 部分解码器先报告开头，随后才通知无法定位。
        audio.rejectUnseekable()
        audio.checkpoint()
        audio.prepare(42_000)
        assertEquals(18_500, audio.position.value)
        assertTrue(saved.isEmpty())
    }

    @Test fun rejectedSeekNeverPersistsTheUnconfirmedTarget() {
        val saved = mutableListOf<Int>()
        val audio = AudioTimeline(12_000) { saved.add(it) }
        audio.prepare(64_000)
        audio.seek(27_000, waitForDecoder = true)
        assertEquals(27_000, audio.position.value)
        audio.rejectUnseekable()
        audio.checkpoint()
        assertEquals(12_000, audio.position.value)
        assertTrue(saved.isEmpty())
    }

    @Test fun confirmingOrLeavingDuringASeekSavesOnlyTheLatestTarget() {
        val saved = mutableListOf<Int>()
        val audio = AudioTimeline(12_000) { saved.add(it) }
        audio.prepare(64_000)
        audio.seek(27_000, waitForDecoder = true)
        audio.seek(42_000, waitForDecoder = true)
        assertTrue(saved.isEmpty())
        audio.checkpoint()
        audio.checkpoint()
        assertEquals(listOf(42_000), saved)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aStreamWithoutFiniteDurationIsNotPlayable() {
        AudioTimeline(0) {}.prepare(-1)
    }

    @Test fun skipUsesAudioTimeAndReplayOnlyResetsOnExplicitStart() {
        val saved = mutableListOf<Int>()
        val audio = AudioTimeline(-500) { saved.add(it) }
        audio.prepare(Int.MAX_VALUE)
        assertEquals(0, audio.skipTarget(forward = false))
        audio.seek(16_050)
        assertEquals(1_050, audio.skipTarget(forward = false))
        assertEquals(31_050, audio.skipTarget(forward = true))
        audio.sample(Int.MAX_VALUE - 2)
        assertEquals(Int.MAX_VALUE, audio.skipTarget(forward = true))
        audio.prepare(88_500) // 同一文件实际时长变短
        assertEquals(88_500, audio.position.value)
        audio.checkpoint()
        assertEquals(listOf(16_050, 88_500), saved)
        audio.replayIfFinished()
        assertEquals(0, audio.position.value)
        assertEquals(listOf(16_050, 88_500, 0), saved)
        audio.seek(88_499)
        audio.replayIfFinished()
        assertEquals(88_499, audio.position.value)
    }

    @Test fun aRenamedRemotePlaylistIsRejectedEvenWithAudioMime() {
        assertTrue(isAudioHeader("RIFF0000WAVE".toByteArray()))
        assertTrue(isAudioHeader("\u0000\u0000\u0000\u001cftypM4A ".toByteArray()))
        assertTrue(isAudioHeader(byteArrayOf(-1, -5, 0, 1)))
        assertFalse(isAudioHeader("#EXTM3U\nhttp".toByteArray()))
        assertFalse(isAudioHeader("[playlist]\nF".toByteArray()))
        assertFalse(isAudioHeader("RIFF0000AVI ".toByteArray()))
        assertFalse(isAudioHeader("RIFF".toByteArray()))
        assertFalse(isAudioHeader(byteArrayOf()))
    }

    @Test fun onlyLocalAudioDocumentsCanReachTheDecoder() {
        assertTrue(acceptsAudioDocument("content", "audio/x-wav", "第一章.WAV"))
        assertTrue(acceptsAudioDocument("content", "audio/m4b", "有声书.m4b"))
        assertTrue(acceptsAudioDocument("content", "application/octet-stream", "小说.m4b"))
        assertFalse(acceptsAudioDocument("https", "audio/mpeg", "第一章.mp3"))
        assertFalse(acceptsAudioDocument("file", "audio/mpeg", "第一章.mp3"))
        assertFalse(acceptsAudioDocument("content", "audio/x-mpegurl", "伪装.mp3"))
        assertFalse(acceptsAudioDocument("content", "audio/mpeg", "频道.M3U8"))
        assertFalse(acceptsAudioDocument("content", "application/xspf+xml", "播放列表"))
        assertFalse(acceptsAudioDocument("content", "video/mp4", "视频.mp4"))
    }
}
