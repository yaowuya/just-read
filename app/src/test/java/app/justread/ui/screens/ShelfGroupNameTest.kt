package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ShelfGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfGroupNameTest {
    private fun book(vararg groupIds: String) = Book(
        id = "book",
        title = "人间词话",
        author = "王国维",
        groupIds = groupIds.toList(),
    )

    private val groups = listOf(
        ShelfGroup("g1", "反复读", 0L),
        ShelfGroup("g2", "稍后读", 0L),
    )

    @Test fun groupNameValidationRejectsEmptyTooLongReservedAndDuplicate() {
        assertEquals("给分组起一个名字吧。", groupNameError("  ", groups))
        assertEquals("名称不能超过 20 个字符。", groupNameError("字".repeat(21), groups))
        assertNull(groupNameError("字".repeat(20), groups))
        assertEquals("这个名称已用于系统入口，请换一个名字。", groupNameError(" 未分组 ", groups))
        assertEquals("这个名称已用于系统入口，请换一个名字。", groupNameError("全部书籍", groups))
        assertEquals("已有同名分组，返回后可以直接选择。", groupNameError(" 反复读 ", groups))
        assertNull(groupNameError("睡前读一会儿", groups))
    }

    @Test fun normalizeGroupNameFoldsWidthAndWhitespace() {
        assertEquals("A 反复 读", normalizeGroupName("  Ａ　反复　读  "))
    }

    @Test fun groupCountsIncludeUngroupedAndMultipleMemberships() {
        val books = listOf(book(), book("g1"), book("g1", "g2"))
        assertEquals(1, groupCount(books, null))
        assertEquals(2, groupCount(books, "g1"))
        assertEquals(1, groupCount(books, "g2"))
    }

    @Test fun multipleGroupsStartWithoutASelection() {
        assertEquals("g1", initialGroupDraft(book("g1")))
        assertNull(initialGroupDraft(book()))
        assertNull(initialGroupDraft(book("g1", "g2")))

        assertFalse(groupDraftChanged(book("g1"), "g1", touched = false))
        assertTrue(groupDraftChanged(book("g1"), null, touched = true))
        assertFalse(groupDraftChanged(book("g1", "g2"), null, touched = false))
        assertTrue(groupDraftChanged(book("g1", "g2"), null, touched = true))

        assertFalse(groupRowSelected(book("g1", "g2"), "g1", touched = false, groupId = "g1"))
        assertTrue(groupRowSelected(book("g1", "g2"), "g1", touched = true, groupId = "g1"))
        assertFalse(groupRowSelected(book("g1", "g2"), null, touched = false, groupId = null))
        assertTrue(groupRowSelected(book("g1", "g2"), null, touched = true, groupId = null))
        assertTrue(groupRowSelected(book(), null, touched = false, groupId = null))
    }

    @Test fun currentGroupLabelSummarizesUngroupedAndMultiple() {
        assertEquals("未分组", currentGroupLabel(book(), groups))
        assertEquals("反复读", currentGroupLabel(book("g1"), groups))
        assertEquals("多个分组", currentGroupLabel(book("g1", "g2"), groups))
        assertEquals("未知分组", currentGroupLabel(book("missing"), groups))
    }
}
