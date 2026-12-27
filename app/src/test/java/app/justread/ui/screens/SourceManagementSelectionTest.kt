package app.justread.ui.screens

import app.justread.data.SourceListChange
import app.justread.data.changeSources
import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import app.justread.domain.SubscriptionDef
import app.justread.rss.SubscriptionDefinitions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 批量操作只使用筛选结果，发现开关与书源本身的启用状态互不影响。 */
class SourceManagementSelectionTest {
    @Test
    fun definitionSearchCombinesTypeAndUpdateMarkAndKeepsTheDisplayedOrder() {
        val a = SubscriptionDef(1, "科幻 RSS", "https://a.example", 1, customOrder = 3, autoUpdate = true)
        val b = SubscriptionDef(2, "图书", "https://b.example/rss", 1, customOrder = 2, autoUpdate = true)
        val unmarked = a.copy(id = 3, url = "https://c.example", autoUpdate = false)
        val otherType = a.copy(id = 4, url = "https://d.example", type = 0)
        val unrelated = a.copy(id = 5, url = "https://e.example", name = "精选")
        val rows = listOf(a, b, unmarked, otherType, unrelated)

        val visible = filterSubscriptions(rows, "  rSs ", 1, true)
        assertEquals(listOf(b, a), visible)
        assertEquals(listOf(unmarked), filterSubscriptions(rows, "", -1, false))
        assertEquals(listOf(b, a, unmarked, otherType, unrelated), filterSubscriptions(rows, "", -1, null))
        val selection = VisibleSelection(visible.map { it.id }.toSet(), setOf(a.id, otherType.id))
        assertEquals(setOf(b.id), selection.inverted())
        assertEquals(setOf(a.id, b.id), selection.toggleAll())
    }

    @Test
    fun exportContainsOnlyVisibleCheckedDefinitionsAndKeepsTheUpdateMetadata() {
        val first = SubscriptionDef(1, "诗歌", "https://one.example.org/rss", 1)
        val other = SubscriptionDef(2, "小说", "https://two.example.org/books", 0)
        val second = SubscriptionDef(3, "文章", "https://three.example.org/rss", 1, autoUpdate = true, update = 5000)
        val visible = filterSubscriptions(listOf(first, other, second), "", 1, null)
        val selection = VisibleSelection(visible.map { it.id }.toSet(), setOf(first.id, other.id))
        val targets = selectionTargets(visible, selection.inverted(), SubscriptionDef::id)
        val bytes = SubscriptionDefinitions.encode(targets)

        assertEquals(listOf(second), SubscriptionDefinitions.parse(bytes.decodeToString()))
        assertEquals(emptyList<SubscriptionDef>(), selectionTargets(visible, setOf(other.id), SubscriptionDef::id))
        assertEquals(emptyList<SubscriptionDef>(), selectionTargets(visible, emptySet(), SubscriptionDef::id))
        assertEquals(listOf(first, second), selectionTargets(visible, null, SubscriptionDef::id))
    }

    @Test
    fun narrowingThenClearingTheFilterDoesNotRestoreHiddenChecks() {
        val ids = setOf(1L, 2L, 3L)
        val narrowed = VisibleSelection(setOf(1L), ids)
        assertEquals(emptySet<Long>(), narrowed.toggleAll())
        assertEquals(emptySet<Long>(), narrowed.inverted())
        val restored = VisibleSelection(ids, narrowed.checked)
        assertEquals(setOf(1L), restored.checked)
        val empty = VisibleSelection(emptySet(), restored.checked)
        assertFalse(empty.allChecked)
        assertEquals(emptySet<Long>(), empty.inverted())
        assertEquals(emptySet<Long>(), empty.toggleAll())
    }

    @Test
    fun exploreFilterReadsTheSavedSwitchAndKeepsTheNameAndGroupConstraints() {
        val on = BookSource("https://a.example", "科幻甲", group = "短篇,文学", enabled = false, rawJson = "{}")
        val off = on.copy(url = "https://b.example", name = "科幻乙", enabled = true, enabledExplore = false)
        val rows = listOf(on, off, off.copy(url = "https://c.example", name = "选集"),
            off.copy(url = "https://d.example", group = "长篇"))
        val visible = filterManagedSources(rows, emptyList(), "科幻", "exploreOff", "短篇")
        assertEquals(listOf(off), visible)
        assertEquals(listOf(on), filterManagedSources(rows, emptyList(), "甲", "exploreOn", "短篇"))
        val file = LibraryFile(sources = listOf(on, off))
        val (updated, _) = file.changeSources(visible, SourceListChange.Explore(true))
        assertEquals(listOf(on, off.copy(enabledExplore = true)), updated.sources)
    }

    @Test
    fun invertedGroupChangesOnlyTheRemainingVisibleSourceEvenWhenSearchIsOff() {
        val first = BookSource("https://a.example", "甲", group = "散文", rawJson = "{}")
        val second = first.copy(url = "https://b.example", name = "乙", enabled = false)
        val hidden = first.copy(url = "https://c.example", name = "丙", group = "诗词")
        val file = LibraryFile(sources = listOf(first, second, hidden))
        val rows = filterSources(file.sources, emptyList(), "", "all", "散文")
        val selection = VisibleSelection(rows.map { it.url }.toSet(), setOf(first.url, hidden.url))

        assertEquals(setOf(first.url), selection.checked)
        assertEquals(setOf(first.url, second.url), selection.toggleAll())
        val targets = sourceActionTargets(rows, selection.inverted())
        val (updated, count) = file.changeSources(targets, SourceListChange.Explore(false))
        assertEquals(1, count)
        assertEquals(listOf(first, second.copy(enabledExplore = false), hidden), updated.sources)
    }
}
