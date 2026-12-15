package app.justread.ui

import app.justread.ui.reader.readerHintBottomInset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 阅读器轻提示的避让规则：先让开底部的工具栏或选区操作条，再落到页脚上方；高度未量到时按下一层回退。 */
class ReaderHintTest {
    @Test
    fun hintClearsTheBottomToolbarWhileChromeIsShown() {
        assertEquals(
            332,
            readerHintBottomInset(
                chrome = true,
                selecting = false,
                bottomBarHeight = 320,
                selectionBarHeight = 0,
                footerHeight = 60,
                gap = 12,
            ),
        )
    }

    @Test
    fun hintClearsTheSelectionActionBarWhileTextIsSelected() {
        assertEquals(
            192,
            readerHintBottomInset(
                chrome = false,
                selecting = true,
                bottomBarHeight = 0,
                selectionBarHeight = 180,
                footerHeight = 60,
                gap = 12,
            ),
        )
    }

    @Test
    fun hintOnlyClearsTheFooterWhenNeitherBarIsShown() {
        assertEquals(
            72,
            readerHintBottomInset(
                chrome = false,
                selecting = false,
                bottomBarHeight = 0,
                selectionBarHeight = 0,
                footerHeight = 60,
                gap = 12,
            ),
        )
    }

    @Test
    fun unmeasuredBarFallsBackToTheFooterInsteadOfTheScreenBottom() {
        val inset = readerHintBottomInset(
            chrome = true,
            selecting = false,
            bottomBarHeight = 0,
            selectionBarHeight = 0,
            footerHeight = 60,
            gap = 12,
        )
        assertEquals(72, inset)
        assertTrue(inset > 0)
    }

    @Test
    fun toolbarTakesPriorityWhenSelectionBarIsAlsoMeasured() {
        assertEquals(
            332,
            readerHintBottomInset(
                chrome = true,
                selecting = true,
                bottomBarHeight = 320,
                selectionBarHeight = 180,
                footerHeight = 60,
                gap = 12,
            ),
        )
    }
}
