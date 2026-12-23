package com.gpo.yoin.shared.search

import com.gpo.yoin.shared.data.lyrics.traditionalToSimplified
import kotlin.test.Test
import kotlin.test.assertEquals

/** Search's own simplified / traditional table against ICU's transform (HantHansTableTest holds that one to ICU4J). */
class HanFoldTest {

    @Test
    fun everyCharacterFoldsAsIcuSimplifiesItAlone() {
        val differ = (0x3400..0x9FFF).map { it.toChar() }
            .filter { StringBuilder().also { out -> HanFold.appendTo(out, it) }.toString() != traditionalToSimplified(it.toString()) }
        assertEquals(emptyList(), differ)
    }
}
