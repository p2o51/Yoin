package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.pages.releaseDateText
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The scrapbook's About from the phone's rows (Mac 0.8 WP6): Android's forms, the language shown, the date line. */
class AlbumAboutViewTest {
    private fun row(lang: String, kind: String, key: String, answer: String, at: Long, album: String = "al-1", prompt: String? = null) =
        AlbumAboutRecord(lang, "subsonic", album, "Album", "Artist", kind, key, prompt, null, answer, at, at)

    private fun view(vararg rows: AlbumAboutRecord) = AlbumAboutView.of(rows.toList(), "subsonic:album:al-1", listOf("Label Co"), "2021")

    @Test
    fun formsFollowAndroid() {
        assertEquals(AlbumAboutView.Form.NONE, view().form)
        assertEquals(AlbumAboutView.Form.NONE, view(row("English", "canonical", "blurb", "Elsewhere", 1, album = "al-2")).form, "another album's rows")
        assertEquals(AlbumAboutView.Form.CARD, view(row("English", "canonical", "blurb", "A paragraph.", 1)).form)
        // Asked and the AI knew nothing: canonical rows with an empty paragraph.
        assertEquals(AlbumAboutView.Form.EMPTY, view(row("English", "canonical", "blurb", "", 1), row("English", "canonical", "credits", "{}", 1)).form)
        assertEquals(AlbumAboutView.Form.ASK, view(row("English", "ask", "q", "An answer.", 1, prompt = "Q?")).form)
    }

    @Test
    fun theLanguageThePhoneWroteInLastIsShown() {
        val v = view(row("English", "canonical", "blurb", "Old English text.", 1), row("简体中文", "canonical", "blurb", "新的中文介绍。", 5))
        assertEquals("简体中文", v.language)
        assertEquals("新的中文介绍。", v.content.blurb)
    }

    @Test
    fun theServicesLabelLeadsTheCredits() {
        val v = view()
        assertEquals(listOf(listOf("Label Co")), v.credits.map { it.names })
    }

    @Test
    fun releaseDatesReadInTheLocalesStyle() {
        assertEquals("May 3, 2021", releaseDateText("2021-05-03", Locale.ENGLISH))
        assertEquals("2021年5月3日", releaseDateText("2021-05-03", Locale.SIMPLIFIED_CHINESE))
        assertEquals("May 2021", releaseDateText("2021-05", Locale.ENGLISH))
        assertEquals("2021年5月", releaseDateText("2021-05", Locale.SIMPLIFIED_CHINESE))
        assertEquals("2021", releaseDateText("2021", Locale.ENGLISH))
        assertNull(releaseDateText(" ", Locale.ENGLISH))
    }
}
