package app.justread.rss

import app.justread.domain.SubscriptionDef
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubscriptionDefinitionsTest {
    private val definition = SubscriptionDef(17L, "日报", "https://example.org/feed", 3, -2)
    private val json = """[{"id":17,"name":"日报","url":"https://example.org/feed","type":3,"customOrder":-2,"autoUpdate":true,"update":123}]"""

    @Test
    fun invalidEntriesFailTheWholePreviewBeforeWriting() {
        val row = json.drop(1).dropLast(1)
        for (bad in listOf(
            "{}", "[]", json.replace("\"type\":3", "\"type\":4"), json.replace("17", "\"17\""),
            json.replace("true", "\"true\""), json.replace("日报", " "), json.replace("日报", "字".repeat(257)),
            json.replace("example.org", "localhost"), json.replace("example.org", "me@example.org"),
            json.replace("example.org", "192.168.1.2"), json.replace("https://", "file://"),
            "[$row,$row]", "[$row,{}]", "[".repeat(40) + json + "]".repeat(40),
        )) {
            assertThrows(IllegalStateException::class.java) { SubscriptionDefinitions.parse(bad) }
        }
    }

    @Test
    fun fileAndPasteLimitsApplyToUtf8BytesEvenWhenReportedSizeIsUnknown() {
        assertThrows(IllegalStateException::class.java) { SubscriptionDefinitions.read(byteArrayOf(0xFF.toByte()).inputStream()) }
        val oversized = json.replace("日报", "新".repeat(350_000))
        assertThrows(IllegalStateException::class.java) { SubscriptionDefinitions.read(oversized.byteInputStream()) }
        assertThrows(IllegalStateException::class.java) { SubscriptionDefinitions.parse(oversized) }
    }

    @Test
    fun mergeReplacesByIdRetainsOrderAndRejectsDuplicateUrlsOrExcessEntries() {
        val old = definition.copy(name = "旧名称", customOrder = 10)
        val other = definition.copy(id = 99L, url = "https://example.org/other", customOrder = 3)
        val saved = listOf(other, old)
        val merged = SubscriptionDefinitions.merge(saved, listOf(definition))
        assertEquals(listOf(definition, other), merged)
        assertEquals("旧名称", saved.last().name)
        assertThrows(IllegalStateException::class.java) {
            SubscriptionDefinitions.merge(saved, listOf(definition.copy(url = "https://EXAMPLE.org:443/other#new")))
        }
        val full = (1L..200L).map { other.copy(id = it + 200, url = "https://example.org/$it") }
        assertThrows(IllegalStateException::class.java) { SubscriptionDefinitions.merge(full, listOf(definition)) }
    }

    @Test
    fun flutterMetadataSurvivesImportReorderEditAndExportWithoutImplicitFetch() {
        val incoming = SubscriptionDefinitions.read(("\uFEFF" + json).byteInputStream())
        val edited = incoming.single().copy(name = "\u6539\u540D", customOrder = 9)
        val merged = SubscriptionDefinitions.merge(incoming, listOf(edited))
        val exported = SubscriptionDefinitions.encode(merged)
        val row = Json.parseToJsonElement(exported.decodeToString()).jsonArray.single().jsonObject
        assertEquals("true", row["autoUpdate"].toString())
        assertEquals("123", row["update"].toString())
        assertEquals(merged, SubscriptionDefinitions.read(exported.inputStream()))
    }

    @Test fun legacyAndroidDefaultsAndLargeDartTimestampsStayExact() {
        val legacy = Json.decodeFromString<SubscriptionDef>("""{"id":17,"name":"\u65E5\u62A5","url":"https://example.org/feed","type":3,"customOrder":-2}""")
        assertEquals(definition, legacy)
        val old = Json.parseToJsonElement(SubscriptionDefinitions.encode(listOf(legacy)).decodeToString()).jsonArray.single().jsonObject
        assertEquals("false", old["autoUpdate"].toString())
        assertEquals("0", old["update"].toString())
        val saved = SubscriptionDefinitions.parse(json.replace("123", Long.MAX_VALUE.toString()))
        val encoded = Json.parseToJsonElement(SubscriptionDefinitions.encode(saved).decodeToString()).jsonArray.single().jsonObject
        assertEquals(Long.MAX_VALUE.toString(), encoded["update"].toString())
    }
}
