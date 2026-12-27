package app.justread.ui.media

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 验证本地漫画退出时的续读点与小屏上的图片操作。 */
class ComicReaderTest {
    @Test fun exitingBeforeTheFirstImageIsReadyLeavesTheSavedPositionUntouched() {
        val saved = mutableListOf<Int>()
        val progress = ComicProgress { saved.add(it) }
        progress.update(current = 3, settled = 3, ready = false)
        progress.update(current = 4, settled = 3, ready = true) // 首个可读页尚未停稳。
        progress.save()
        assertTrue(saved.isEmpty())
    }

    @Test fun leavingOnABadPageKeepsTheLastDisplayedPageEvenBeforeAutosave() {
        val saved = mutableListOf<Int>()
        val progress = ComicProgress { saved.add(it) }
        progress.update(current = 2, settled = 2, ready = true)
        progress.update(current = 3, settled = 2, ready = true) // 滑动中途加载的图片还未停稳。
        progress.update(current = 4, settled = 4, ready = false)
        progress.save()
        progress.save()
        assertEquals(listOf(2), saved)

        progress.update(current = 4, settled = 4, ready = true) // 重试成功后才允许更新。
        progress.save()
        assertEquals(listOf(2, 4), saved)
    }

    @Test fun longStripOpensAtTheTopAndCanPanToTheBottomAtFullWidth() {
        val zoom = ComicZoom(IntSize(360, 480))
        zoom.image = IntSize(360, 3840)
        zoom.toggle()
        assertEquals(8f, zoom.scale, 0.001f)
        assertEquals(Offset(0f, 1680f), zoom.pan)
        zoom.change(1f, Offset(100f, -9000f))
        assertEquals(Offset(0f, -1680f), zoom.pan)
        zoom.toggle()
        assertEquals(1f, zoom.scale, 0.001f)
        assertEquals(Offset.Zero, zoom.pan)
        zoom.change(12f, Offset.Zero)
        assertEquals(8f, zoom.scale, 0.001f)
    }

    @Test fun jpegOrientationUsesTheSameReadingSizeForSamplingAndZoom() {
        val rotated = comicOrientation(6)
        val size = rotated.displaySize(7680, 720)
        assertEquals(IntSize(720, 7680), size)
        assertEquals(2, comicSample(size.width, size.height, 360, 480))
        assertEquals(ComicOrientation(90), rotated)
        assertEquals(ComicOrientation(270, true), comicOrientation(5))
        assertEquals(ComicOrientation(90, true), comicOrientation(7))
        assertEquals(ComicOrientation(0), comicOrientation(0))
    }

    @Test fun standardPagesRetainCenteredDoubleTapAndFiveTimesPinchZoom() {
        val zoom = ComicZoom(IntSize(360, 480))
        zoom.image = IntSize(720, 960)
        zoom.toggle()
        assertEquals(2f, zoom.scale, 0.001f)
        assertEquals(Offset.Zero, zoom.pan)
        zoom.change(10f, Offset.Zero)
        assertEquals(5f, zoom.scale, 0.001f)
    }
}
