package app.justread.ui.screens

import app.justread.domain.BookSource
import app.justread.source.SourceImport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class SourceManagementTest {
    private val first = BookSource("https://c.example/", "Beta", customOrder = 2, rawJson = "{}")
    private val second = BookSource("https://b.example/", "Aardvark", customOrder = -1, enabled = false, rawJson = "{}")
    private val third = BookSource("https://a.example/", "Alpha", customOrder = 2, rawJson = "{}")

    @Test
    fun displaySortHonorsSavedOrderAndStableTiesWithoutChangingTheLibrary() {
        val sources = mutableListOf(first, second, third)
        assertEquals(listOf(second, first, third), sortedSources(sources, SourceListSort.Manual))
        assertEquals(listOf(second, third, first), sortedSources(sources, SourceListSort.Name))
        assertEquals(listOf(third, second, first), sortedSources(sources, SourceListSort.Url))
        assertEquals(listOf(third, first, second), sortedSources(sources, SourceListSort.Enabled))
        assertEquals(listOf(first, second, third), sources)
    }

    @Test
    fun definitionSortsUseLatestLocalTimingsAndImportedMetadataWithZeroDefaults() {
        val a = first.copy(name = "A", rawJson = """{"weight":9,"lastUpdateTime":1700000000000,"respondTime":60,"bookSourceType":1}""")
        val b = second.copy(rawJson = """{"weight":"-1","lastUpdateTime":"1800000000000","respondTime":10}""", respondTimeMs = 80)
        val c = third.copy(rawJson = """{"weight":{},"lastUpdateTime":"missing"}""")
        val sources = listOf(a, b, c)
        assertEquals(listOf(b, c, a), sortedSources(sources, SourceListSort.Weight))
        assertEquals(listOf(b, a, c), sortedSources(sources, SourceListSort.Updated))
        assertEquals(listOf(c, a, b), sortedSources(sources, SourceListSort.Respond))
        assertEquals(listOf(b, c, a), sortedSources(listOf(c, b, a), SourceListSort.Kind))
    }

    @Test
    fun exportUsesTheDisplayedOrderAndNeverFallsBackToAllWhenSelectionsAreHidden() {
        val library = listOf(first, second, third)
        val filtered = filterSources(library, emptyList(), "", "enabled", "all")
        val visible = sortedSources(filtered, SourceListSort.Name)
        assertEquals(listOf(third, first), sourceActionTargets(visible, null))
        assertEquals(listOf(first), sourceActionTargets(visible, setOf(second.url, first.url)))
        assertEquals(emptyList<BookSource>(), sourceActionTargets(visible, setOf(second.url)))
        assertEquals(emptyList<BookSource>(), sourceActionTargets(visible, emptySet()))
        assertEquals(emptyList<BookSource>(), sourceActionTargets(emptyList(), null))
    }

    @Test
    fun jsonExportRoundTripsEditsAndPreservesRulesAndUnrecognizedFields() {
        val edited = second.copy(
            name = "测试书源", group = "科幻,短篇", comment = "新备注", enabledExplore = false,
            searchUrl = "/search?q={{key}}", exploreUrl = "/list", respondTimeMs = 76,
            rawJson = """{
                "bookSourceUrl":"https://old.example/","bookSourceName":"旧名","bookSourceGroup":"旧组",
                "enabled":true,"enabledExplore":true,"customOrder":9,"bookSourceComment":"旧备注",
                "lastUpdateTime":1800000000000,"respondTime":100,"searchUrl":"/old","exploreUrl":"/old",
                "ruleContent":{"content":".text"},"header":{"Cookie":"test=synthetic"},"extra":[1,true]
            }""".trimIndent(),
        )
        val text = sourceDefinitionBytes(listOf(edited, third)).decodeToString()
        val rows = Json.parseToJsonElement(text).jsonArray
        assertEquals(2, rows.size)
        val row = rows.first().jsonObject
        assertFalse("rawJson" in row)
        assertEquals(JsonPrimitive(1800000000000L), row["lastUpdateTime"])
        assertEquals(JsonPrimitive(76), row["respondTime"])
        assertEquals(JsonPrimitive(".text"), row.getValue("ruleContent").jsonObject["content"])
        assertEquals(JsonPrimitive("test=synthetic"), row.getValue("header").jsonObject["Cookie"])
        assertEquals("[1,true]", row["extra"].toString())
        val imported = SourceImport.parse(text).sources
        assertEquals(listOf(second.url, third.url), imported.map { it.url })
        val restored = imported.first()
        assertEquals("测试书源", restored.name)
        assertEquals("科幻,短篇", restored.group)
        assertEquals("新备注", restored.comment)
        assertFalse(restored.enabled)
        assertFalse(restored.enabledExplore)
        assertEquals(-1, restored.customOrder)
        assertEquals("/search?q={{key}}", restored.searchUrl)
        assertEquals("/list", restored.exploreUrl)
    }

    @Test
    fun exportWithoutLocalTimingsKeepsImportedResponseAndDoesNotInventAFreshRevision() {
        val source = first.copy(rawJson = """{"respondTime":47}""")
        val exported = Json.parseToJsonElement(sourceDefinitionBytes(listOf(source)).decodeToString()).jsonArray
        val row = exported.single().jsonObject
        assertEquals(JsonPrimitive(47), row["respondTime"])
        assertEquals(JsonPrimitive(0L), row["lastUpdateTime"])
    }

    @Test
    fun exportRejectsEmptyOrDamagedDefinitionsInsteadOfReportingPartialSuccess() {
        assertThrows(IllegalArgumentException::class.java) {
            sourceDefinitionBytes(listOf(first, second.copy(rawJson = "{broken")))
        }
        assertThrows(IllegalArgumentException::class.java) { sourceDefinitionBytes(emptyList()) }
    }
}
