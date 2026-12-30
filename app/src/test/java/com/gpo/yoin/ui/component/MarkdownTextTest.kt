package com.gpo.yoin.ui.component

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTextTest {
    @Test
    fun should_renderBoldSpan_when_doubleAsteriskMarkersPresent() {
        val text = markdownBoldAnnotatedString("This is **important**.")

        assertEquals("This is important.", text.text)
        assertTrue(
            text.spanStyles.any { range ->
                range.start == 8 &&
                    range.end == 17 &&
                    range.item.fontWeight == FontWeight.Bold
            },
        )
    }

    @Test
    fun should_renderBoldSpan_when_doubleUnderscoreMarkersPresent() {
        val text = markdownBoldAnnotatedString("Made by __Brian Eno__ in 1977.")

        assertEquals("Made by Brian Eno in 1977.", text.text)
        assertTrue(
            text.spanStyles.any { range ->
                range.start == 8 &&
                    range.end == 17 &&
                    range.item.fontWeight == FontWeight.Bold
            },
        )
    }

    @Test
    fun should_preserveMarker_when_closingMarkerMissing() {
        val text = markdownBoldAnnotatedString("This **never closes")

        assertEquals("This **never closes", text.text)
        assertTrue(text.spanStyles.isEmpty())
    }

    @Test
    fun should_turnSourcesIntoLinks_when_theyAreCitedInline() {
        val rendered = markdownBoldAnnotatedString(
            "Written in 2018 ([Wiki](https://en.wikipedia.org/x))[Two](http://b.example/y) [no](javascript:x) [L]",
        )

        assertEquals("Written in 2018 (Wiki)Two [no](javascript:x) [L]", rendered.text)
        val links = rendered.getLinkAnnotations(0, rendered.length)
        assertEquals(
            listOf("https://en.wikipedia.org/x", "http://b.example/y"),
            links.map { (it.item as LinkAnnotation.Url).url },
        )
        assertEquals(listOf("Wiki", "Two"), links.map { rendered.text.substring(it.start, it.end) })
    }
}
