package app.justread.source

import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined

/**
 * One book-source script, with no network and no Java host objects.
 *
 * The program only sees `result`, `baseUrl` and the plain string globals the caller passes.
 * Scripts that name fetch, Java, Packages, XMLHttpRequest or WebSocket are refused before they
 * run. A script that does not finish within [TIME_BUDGET_MS] is stopped.
 *
 * The budget is wall time in interpreted mode; it stands in for the 250 ms native worker budget
 * of the reference runtime, which is several times faster than this engine on a phone. Heap and
 * stack are bounded by the host process, so the source-size and result-size caps below are the
 * limits this sandbox can enforce itself.
 */
object ScriptSandbox {
    const val MAX_SOURCE = 64 * 1024
    const val MAX_RESULT = 2 * 1024 * 1024
    const val TIME_BUDGET_MS = 1_000L

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 32) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    private val bridge = Regex(
        """@webjs:|<webjs>|\b(?:java|Packages|fetch|XMLHttpRequest|WebSocket)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val factory = object : ContextFactory() {
        override fun makeContext(): Context {
            val context = super.makeContext()
            context.optimizationLevel = -1
            context.instructionObserverThreshold = 10_000
            context.setClassShutter { false }
            return context
        }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            val deadline = cx.getThreadLocal("deadline") as? Long ?: return
            if (System.nanoTime() > deadline) {
                throw IllegalStateException("书源脚本超时。")
            }
        }
    }

    fun isSandboxed(value: String): Boolean {
        val text = value.trim()
        return text.isNotEmpty() && text.length <= MAX_SOURCE && !bridge.containsMatchIn(text)
    }

    fun evaluate(
        script: String,
        result: String,
        library: String = "",
        baseUrl: String = "",
        globals: Map<String, String> = emptyMap(),
    ): String {
        if (!isSandboxed(script) || (library.isNotBlank() && !isSandboxed(library))) {
            error("书源规则脚本依赖不支持的宿主接口，或超过沙箱限制。")
        }
        val program = if (library.isBlank()) script.trim() else library.trim() + ";\n" + script.trim()
        if (program.length > MAX_SOURCE) error("书源脚本超过 64 KiB 限制。")
        val cx = factory.enterContext()
        val outcome = try {
            val scope = cx.initSafeStandardObjects(null, true)
            ScriptableObject.putProperty(scope, "result", result)
            ScriptableObject.putProperty(scope, "baseUrl", baseUrl)
            globals.forEach { (name, value) ->
                if (name.isNotEmpty() && name.length <= 64 && name.all { it.isLetterOrDigit() || it == '_' || it == '$' }) {
                    ScriptableObject.putProperty(scope, name, value)
                }
            }
            cx.putThreadLocal("deadline", System.nanoTime() + TIME_BUDGET_MS * 1_000_000L)
            val encoded = jsonString(program)
            // Serialise arrays and objects as JSON so list rules can hand rows to the caller.
            val wrapper = "(function(){var v=eval($encoded);" +
                "if(v===null||v===undefined)return '';" +
                "if(typeof v==='object'){try{return JSON.stringify(v)}catch(e){return String(v)}}" +
                "return String(v)})()"
            val value = try {
                cx.evaluateString(scope, wrapper, "source-rule", 1, null)
            } catch (error: IllegalStateException) {
                throw error
            } catch (error: Exception) {
                error("书源脚本没有跑完：${error.message ?: error.javaClass.simpleName}")
            }
            val text = when {
                value == null || value is Undefined -> ""
                value is String -> value
                value is Number || value is Boolean -> Context.toString(value)
                else -> Context.toString(value)
            }
            if (text.length > MAX_RESULT) error("脚本处理结果过大。")
            text
        } finally {
            Context.exit()
        }
        return outcome
    }
}
