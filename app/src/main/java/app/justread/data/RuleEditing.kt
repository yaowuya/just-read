package app.justread.data

import app.justread.domain.LibraryFile
import app.justread.domain.TextRule
import app.justread.source.BoundedJson
import app.justread.text.TextRules
import kotlinx.serialization.json.*

internal fun LibraryFile.withTextRule(rule: TextRule): LibraryFile {
    TextRules.validate(rule)
    val previous = textRules.firstOrNull { it.id == rule.id }
    if (previous != null) {
        check(previous.bookId == rule.bookId) { "不能改变规则归属。" }
        return copy(textRules = textRules.map { if (it.id == rule.id) rule else it })
    }
    val limit = if (rule.bookId == null) TextRules.MAX_GLOBAL else TextRules.MAX_PER_BOOK
    check(textRules.count { it.bookId == rule.bookId } < limit) { "当前范围最多保存 $limit 条规则。" }
    return copy(textRules = textRules + rule)
}

internal fun LibraryFile.shiftTextRule(id: String, step: Int): LibraryFile {
    require(step == 1 || step == -1)
    val index = textRules.indexOfFirst { it.id == id }
    if (index < 0) return this
    val rule = textRules[index]
    val range = if (step == 1) index + 1..textRules.lastIndex else index - 1 downTo 0
    val other = range.firstOrNull { textRules[it].bookId == rule.bookId } ?: return this
    return copy(textRules = textRules.toMutableList().also { it[index] = it[other]; it[other] = rule })
}

/** Never run imported patterns while generating the review. Persist only explicitly chosen entries. */
internal fun parseReplacementRules(raw: String, includeRegex: Boolean): List<TextRule> {
    check(raw.length <= 131072 && raw.toByteArray().size <= 131072) { "替换规则文件不能超过 128 KiB。" }
    val root = BoundedJson.parse(raw.removePrefix(0xFEFF.toChar().toString()), maxDepth = 32)
    val rows = if (root is JsonArray) root else listOf(root)
    check(rows.size in 1..100) { "一次可导入 1 到 100 条替换规则。" }
    return rows.mapIndexedNotNull { index, item ->
        val obj = item as? JsonObject ?: return@mapIndexedNotNull null
        fun text(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        fun flag(key: String, fallback: Boolean): Boolean {
            val value = obj[key] ?: return fallback
            return (value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: error("规则开关无效。")
        }
        try {
            val regex = flag("isRegex", true)
            if (regex && !includeRegex) return@mapIndexedNotNull null
            val order = ((obj["order"] ?: obj["sortOrder"]) as? JsonPrimitive)?.doubleOrNull ?: Int.MIN_VALUE.toDouble()
            val rule = TextRule("preview-$index", text("pattern").ifBlank { text("regex") }, text("replacement"),
                enabled = flag("isEnabled", true), name = text("name"), scope = text("scope"), group = text("group"),
                scopeExclude = text("excludeScope"), scopeTitle = flag("scopeTitle", false), scopeContent = flag("scopeContent", true),
                isRegex = regex, legadoScope = true)
            TextRules.validate(rule)
            order to rule
        } catch (_: IllegalStateException) { null }
    }.sortedBy { it.first }.map { it.second }
}
