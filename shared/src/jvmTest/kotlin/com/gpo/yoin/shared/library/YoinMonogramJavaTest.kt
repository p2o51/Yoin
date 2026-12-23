package com.gpo.yoin.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals

/** The rule moved here from Android's monogramOf, which read `java.lang.Character`: every code point still reads the same. */
class YoinMonogramJavaTest {
    @Test
    fun should_matchJavasCharacterRule_when_anyCodePointLeads() {
        val differing = (0..Character.MAX_CODE_POINT).filter { cp ->
            val java = if (Character.isLetterOrDigit(cp)) String(Character.toChars(Character.toTitleCase(cp))) else ""
            YoinMonogram.of(String(Character.toChars(cp))) != java
        }
        assertEquals(emptyList(), differing.map { it.toString(16) })
    }
}
