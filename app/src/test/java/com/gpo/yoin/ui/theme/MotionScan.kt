package com.gpo.yoin.ui.theme

/**
 * Finds motion that doesn't go through YoinMotion in Kotlin source ([MotionGuardrailTest]'s eyes). Two kinds: a spec
 * or transition made in place (`spring<Float>(`, `tween(`, `expandVertically(`), and an animation that names no spec
 * and so runs on Compose's default (`animateContentSize()`, `AnimatedVisibility(visible = open)`). It reads whole
 * calls, over as many lines as they take, and skips comments and strings.
 */
internal object MotionScan {

    /** [code]: the call's line as written, which is what the baseline knows it by (line numbers move). */
    data class Hit(val line: Int, val rule: String, val code: String, val why: String)

    private val raw = listOf(
        "spring", "tween", "keyframes", "keyframesWithSpline",
        "fadeIn", "fadeOut", "scaleIn", "scaleOut",
        "slideIn", "slideOut", "slideInHorizontally", "slideOutHorizontally", "slideInVertically", "slideOutVertically",
        "expandIn", "shrinkOut", "expandHorizontally", "shrinkHorizontally", "expandVertically", "shrinkVertically",
    )
    private val rawCall = Regex("""(?<!YoinMotion\.)\b(${raw.joinToString("|")})\s*(?:<[^(){};=]*>)?\s*([({])""")

    /** Compose's own only: an app's helper with such a name picks its spec inside. */
    private const val COMPOSE_STATES = "animate(?:Float|Color|Dp|Int|Offset|Size|IntOffset|IntSize|Rect|Value)AsState"

    /** Calls that take a spec: the names it can go by, and where it stands when they are passed in order. */
    private class SpecCall(val names: List<String>, val positional: Int)

    private val specCalls = mapOf(
        "animateContentSize" to SpecCall(listOf("animationSpec"), positional = 1),
        "AnimatedVisibility" to SpecCall(listOf("enter", "exit"), positional = 4),
        "AnimatedContent" to SpecCall(listOf("transitionSpec"), positional = 3),
        "Crossfade" to SpecCall(listOf("animationSpec"), positional = 3),
    )
    private val asState = SpecCall(listOf("animationSpec"), positional = 2)
    private val specCall = Regex("""\b(${specCalls.keys.joinToString("|")}|$COMPOSE_STATES)\s*(?:<[^(){};=]*>)?\s*([({])""")
    private val declaration = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.<>]+\.)?$""")
    private val allow = Regex("""//.*\bmotion-allow:\s*\S""")

    fun scan(source: String): List<Hit> {
        val code = blankCommentsAndStrings(source)
        val lines = source.lines()
        val hits = mutableListOf<Hit>()

        fun add(at: Int, rule: String, why: String) {
            val line = source.substring(0, at).count { it == '\n' }
            val above = lines.getOrNull(line - 1)?.trim().orEmpty()
            if (allow.containsMatchIn(lines[line]) || (above.startsWith("//") && allow.containsMatchIn(above))) return
            hits += Hit(line + 1, rule, lines[line].trim(), why)
        }

        fun declared(at: Int) = declaration.containsMatchIn(code.substring(code.lastIndexOf('\n', at) + 1, at))

        rawCall.findAll(code).forEach { match ->
            val name = match.groupValues[1]
            // Only the keyframes builders are called with a lambda alone.
            if (match.groupValues[2] == "{" && !name.startsWith("keyframes")) return@forEach
            if (!declared(match.range.first)) add(match.range.first, name, "uses $name(")
        }
        specCall.findAll(code).forEach { match ->
            val name = match.groupValues[1]
            if (declared(match.range.first)) return@forEach
            val call = specCalls[name] ?: asState
            val arguments = if (match.groupValues[2] == "(") arguments(code, match.range.last) else emptyList()
            val named = arguments.mapNotNull { argumentName.find(it)?.groupValues?.get(1) }
            val inOrder = arguments.size - named.size
            if (inOrder < call.positional && !named.containsAll(call.names)) {
                add(match.range.first, name, "calls $name without ${call.names.joinToString(" and ")}")
            }
        }
        return hits.sortedBy { it.line }
    }

    private val argumentName = Regex("""^\s*(\w+)\s*=(?!=)""")

    /** The top-level arguments of the call whose bracket opens at [open]. */
    private fun arguments(code: String, open: Int): List<String> {
        val arguments = mutableListOf<String>()
        var depth = 0
        var start = open + 1
        for (i in open until code.length) {
            when (code[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                ',' -> if (depth == 1) {
                    arguments += code.substring(start, i)
                    start = i + 1
                }
            }
            if (depth == 0) {
                arguments += code.substring(start, i)
                break
            }
        }
        return arguments.filter { it.isNotBlank() }
    }

    /** [source] with its comments and strings (templates included) as spaces, every other character where it was. */
    private fun blankCommentsAndStrings(source: String): String {
        val out = StringBuilder(source)

        fun blank(from: Int, to: Int) {
            for (i in from until minOf(to, source.length)) if (source[i] != '\n') out.setCharAt(i, ' ')
        }

        fun endOfString(from: Int): Int {
            val quote = if (source.startsWith("\"\"\"", from)) "\"\"\"" else "\""
            var i = from + quote.length
            while (i < source.length) {
                when {
                    source.startsWith(quote, i) -> {
                        i += quote.length
                        // """" ends a raw string whose last character is a quote.
                        while (quote.length == 3 && i < source.length && source[i] == '"') i++
                        return i
                    }
                    quote.length == 1 && source[i] == '\\' -> i += 2
                    source.startsWith("\${", i) -> {
                        var depth = 1
                        i += 2
                        while (i < source.length && depth > 0) {
                            when (source[i]) {
                                '"' -> i = endOfString(i) - 1
                                '{' -> depth++
                                '}' -> depth--
                            }
                            i++
                        }
                    }
                    else -> i++
                }
            }
            return i
        }

        fun endOfBlockComment(from: Int): Int {
            var depth = 0
            var i = from
            while (i < source.length) {
                when {
                    source.startsWith("/*", i) -> { depth++; i += 2 }
                    source.startsWith("*/", i) -> { depth--; i += 2 }
                    else -> i++
                }
                if (depth == 0) return i
            }
            return i
        }

        var i = 0
        while (i < source.length) {
            val end = when {
                source.startsWith("//", i) -> source.indexOf('\n', i).let { if (it < 0) source.length else it }
                source.startsWith("/*", i) -> endOfBlockComment(i)
                source[i] == '"' -> endOfString(i)
                source.startsWith("'\\", i) -> source.indexOf('\'', i + 3) + 1
                source[i] == '\'' && source.getOrNull(i + 2) == '\'' -> i + 3
                else -> 0
            }
            if (end > i) {
                blank(i, end)
                i = end
            } else {
                i++
            }
        }
        return out.toString()
    }
}
