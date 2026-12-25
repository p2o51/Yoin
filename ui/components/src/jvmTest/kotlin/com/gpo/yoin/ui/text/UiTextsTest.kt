package com.gpo.yoin.ui.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UiTextsTest {
    @Test
    fun readsBothLanguages() {
        assertEquals("Album", UiText.release_kind_album.text(chinese = false))
        assertEquals("专辑", UiText.release_kind_album.text(chinese = true))
    }

    @Test
    fun hasEveryTextInBoth() {
        UiText.entries.forEach { text ->
            listOf(true, false).forEach { chinese -> assertTrue(text.text(chinese).isNotBlank(), "$text, chinese = $chinese") }
        }
    }
}
