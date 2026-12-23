package com.gpo.yoin.ui.theme

/**
 * Finds motion that doesn't go through YoinMotion in Kotlin source ([MotionGuardrailTest]'s eyes). Two kinds: a spec
 * or transition made in place (`spring<Float>(`, `tween(`, `expandVertically(`), and an animation that names no spec
 * and so runs on Compose's default (`animateContentSize()`, `AnimatedVisibility(visible = open)`). It reads whole
 * calls, over as many lines as they take, and skips comments and strings. A scanned name imported under another one
 * is a hit too.
 *
 * It does not see `animateTo(1f)`, `transition.animateFloat(label = …) { … }`, `Modifier.animateItem()` or
 * `Modifier.animateBounds(…)` left without a spec: those are for a reader to catch.
 */
internal object MotionScan {

    /** [code]: the call's line as written, which is what the baseline knows it by (line numbers move). */
    data class Hit(val line: Int, val rule: String, val code: String, val why: String)

    private val raw = listOf(
        "spring", "tween", "keyframes", "keyframesWithSpline",
        "fadeIn", "fadeOut", "scaleIn", "scaleOut",
        "slideIn", "slideOut", "slideInHorizontally", "slideOutHorizontally", "slideInVertically", "slideOutVertically",
        "expandIn", "shrinkOut", "expandHorizontally", "shrinkHorizontally", "expandVertically", "shrinkVertically",
        "SpringSpec", "TweenSpec", "KeyframesSpec", "FloatSpringSpec", "FloatTweenSpec",
    )

    /** These can be called with a lambda alone, everything else about them left to Compose: `slideInVertically { it }`. */
    private val lambdaAlone = Regex("^(keyframes|slide|expand|shrink)")
    private val rawCall = Regex("""(?<!YoinMotion\.)\b(${raw.joinToString("|")})\s*(?:<[^(){};=]*>)?\s*([({])""")

    /** Compose's own only: an app's helper with such a name picks its spec inside. */
    private const val COMPOSE_STATES = "animate(?:Float|Color|Dp|Int|Offset|Size|IntOffset|IntSize|Rect|Value)AsState"

    /** A call that takes a spec, or two: their names, and where each stands when it is passed in order. */
    private class SpecCall(vararg val specs: Pair<String, Int>)

    private val specCalls = mapOf(
        "animateContentSize" to SpecCall("animationSpec" to 0),
        "AnimatedVisibility" to SpecCall("enter" to 2, "exit" to 3),
        "AnimatedContent" to SpecCall("transitionSpec" to 2),
        "Crossfade" to SpecCall("animationSpec" to 2),
    )
    private val asState = SpecCall("animationSpec" to 1)
    private val valueAsState = SpecCall("animationSpec" to 2)

    /** Called on a transition these take no target, so the spec stands one place earlier. */
    private val onTransition = setOf("AnimatedContent", "Crossfade")
    private val specCall = Regex("""\b(${specCalls.keys.joinToString("|")}|$COMPOSE_STATES)\s*(?:<[^(){};=]*>)?\s*([({])""")
    private val alias =
        Regex("""\bimport\s+androidx\.compose\.animation\.(?:core\.)?(${(raw + specCalls.keys).joinToString("|")}|$COMPOSE_STATES)\s+as\s""")
    private val declaration = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.<>]+\.)?$""")
    private val allow = Regex("""//.*\bmotion-allow:\s*\S""")

    fun scan(source: String): List<Hit> {
        val code = blankCommentsAndStrings(source)
        val lines = source.lines()
        val hits = mutableListOf<Hit>()

        fun add(at: Int, rule: String, why: String) {
            val line = source.substring(0, at).count { it == '\n' }
            // The call's own line, or the comment right above it, however many lines that takes.
            val comment = (line - 1 downTo 0).asSequence().map { lines[it].trim() }.takeWhile { it.startsWith("//") }
            if ((sequenceOf(lines[line]) + comment).any(allow::containsMatchIn)) return
            hits += Hit(line + 1, rule, lines[line].trim(), why)
        }

        fun declared(at: Int) = declaration.containsMatchIn(code.substring(code.lastIndexOf('\n', at) + 1, at))

        alias.findAll(code).forEach { add(it.range.first, it.groupValues[1], "imports ${it.groupValues[1]} under another name") }
        rawCall.findAll(code).forEach { match ->
            val name = match.groupValues[1]
            if (match.groupValues[2] == "{" && !lambdaAlone.containsMatchIn(name)) return@forEach
            if (!declared(match.range.first)) add(match.range.first, name, "uses $name(")
        }
        specCall.findAll(code).forEach { match ->
            val name = match.groupValues[1]
            if (declared(match.range.first)) return@forEach
            val call = specCalls[name] ?: if (name == "animateValueAsState") valueAsState else asState
            val arguments = if (match.groupValues[2] == "(") arguments(code, match.range.last) else emptyList()
            val names = arguments.map { argumentName.find(it)?.groupValues?.get(1) }
            val before = code.substring(0, match.range.first).trimEnd()
            val shift = if (name in onTransition && before.endsWith(".") && !before.endsWith("animation.")) 1 else 0
            val missing = call.specs.filterNot { (spec, place) ->
                spec in names || (place - shift in names.indices && names[place - shift] == null)
            }
            if (missing.isNotEmpty()) {
                add(match.range.first, name, "calls $name without ${missing.joinToString(" and ") { it.first }}")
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
