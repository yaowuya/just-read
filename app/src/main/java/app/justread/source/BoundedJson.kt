package app.justread.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** A rule, address or document the runtime refuses instead of half-processing. */
class RuleFormatException(message: String) : IllegalStateException(message)

/**
 * Depth- and size-bounded JSON reading.
 *
 * The JSON tree reader recurses once per nesting level, so deeply nested input has to be
 * rejected by a flat scan before it is parsed. The parsed tree is then walked iteratively to
 * enforce the node budget.
 */
object BoundedJson {
    const val MAX_IMPORT_DEPTH = 64
    const val MAX_TREE_NODES = 25_000
    const val MAX_TREE_DEPTH = 128

    private val json = Json { ignoreUnknownKeys = true }

    /** Largest nesting depth of [text], counting objects and arrays only. */
    fun depth(text: String): Int {
        var depth = 0
        var max = 0
        var inString = false
        var escaped = false
        for (char in text) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > max) max = depth
                }
                '}', ']' -> if (depth > 0) depth--
            }
        }
        return max
    }

    /** Returns the parsed tree, or null when [text] is not JSON inside the limits. */
    fun parseOrNull(
        text: String,
        maxDepth: Int = MAX_TREE_DEPTH,
        maxNodes: Int = MAX_TREE_NODES,
    ): JsonElement? = try {
        parse(text, maxDepth, maxNodes)
    } catch (_: IllegalStateException) {
        null
    }

    fun parse(
        text: String,
        maxDepth: Int = MAX_TREE_DEPTH,
        maxNodes: Int = MAX_TREE_NODES,
    ): JsonElement {
        if (depth(text) > maxDepth) throw RuleFormatException("JSON 结构过深，已停止解析。")
        val root = try {
            json.parseToJsonElement(text)
        } catch (_: Exception) {
            throw RuleFormatException("内容不是有效的 JSON。")
        }
        checkTree(root, maxNodes, maxDepth)
        return root
    }

    fun checkTree(root: JsonElement, maxNodes: Int = MAX_TREE_NODES, maxDepth: Int = MAX_TREE_DEPTH) {
        val pending = ArrayDeque<Pair<JsonElement, Int>>()
        pending.addLast(root to 0)
        var visited = 0
        while (pending.isNotEmpty()) {
            val (value, level) = pending.removeLast()
            if (++visited > maxNodes || level > maxDepth) {
                throw RuleFormatException("JSON 结构过深或节点过多。")
            }
            when (value) {
                is JsonObject -> value.values.forEach { pending.addLast(it to level + 1) }
                is JsonArray -> value.forEach { pending.addLast(it to level + 1) }
                else -> Unit
            }
        }
    }
}
