package com.gpo.yoin.strings

/** The Kotlin written for a shared UI module's strings: the names in common code, and each platform's way to the text. */
class UiTextSources(private val packageName: String, private val rClass: String) {

    /** `UiText` and `UiPlural`: one entry per resource, so a name that isn't there doesn't compile. */
    fun common(strings: AndroidStrings): String = file {
        appendLine("/** The shared UI's texts (src/sharedRes/values/strings*.xml). Read one with uiText. */")
        appendLine("enum class UiText { ${strings.texts.keys.joinToString()} }")
        appendLine()
        appendLine("/** The shared UI's texts that depend on a number. Read one with uiPlural. */")
        appendLine("enum class UiPlural { ${strings.plurals.keys.joinToString()} }")
    }

    /** Android keeps its own resources: the system picks the language, and lint and the shrinker see them. */
    fun android(strings: AndroidStrings): String = file {
        idOf("UiText", "string", strings.texts.keys)
        appendLine()
        idOf("UiPlural", "plurals", strings.plurals.keys)
    }

    /** The desktop has no resource table: its texts are compiled in, English and Chinese. */
    fun jvm(english: AndroidStrings, chinese: AndroidStrings): String = file {
        appendLine("internal fun UiText.text(chinese: Boolean): String = when (this) {")
        english.texts.forEach { (name, text) ->
            appendLine("    UiText.$name -> if (chinese) ${literal(chinese.texts.getValue(name))} else ${literal(text)}")
        }
        if (english.texts.isEmpty()) appendLine("    else -> error(\"No texts\")")
        appendLine("}")
        appendLine()
        appendLine("internal fun UiPlural.text(count: Int, chinese: Boolean): String = when (this) {")
        english.plurals.forEach { (name, items) ->
            val other = items.getValue("other")
            appendLine("    UiPlural.$name -> when {")
            appendLine("        chinese -> ${literal(chinese.plurals.getValue(name).getValue("other"))}")
            appendLine("        count == 1 -> ${literal(items["one"] ?: other)}")
            appendLine("        else -> ${literal(other)}")
            appendLine("    }")
        }
        if (english.plurals.isEmpty()) appendLine("    else -> error(\"No plurals\")")
        appendLine("}")
    }

    private fun StringBuilder.idOf(type: String, resource: String, names: Set<String>) {
        appendLine("internal val $type.id: Int")
        appendLine("    get() = when (this) {")
        names.forEach { appendLine("        $type.$it -> $rClass.$resource.$it") }
        if (names.isEmpty()) appendLine("        else -> error(\"No $resource\")")
        appendLine("    }")
    }

    private fun file(body: StringBuilder.() -> Unit): String = buildString {
        appendLine("// Generated from src/sharedRes by generateUiText. Don't edit.")
        // A module may have no plurals: the empty enum still needs its `else`.
        appendLine("@file:Suppress(\"REDUNDANT_ELSE_IN_WHEN\")")
        appendLine()
        appendLine("package $packageName")
        appendLine()
        body()
    }

    private fun literal(text: String): String = buildString {
        append('"')
        text.forEach { c ->
            when (c) {
                '\\', '"', '$' -> append('\\').append(c)
                '\n' -> append("\\n")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }
}
