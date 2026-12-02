package com.gpo.yoin.ui.echoes

import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How 回响's things are worded on Home, in English and Chinese, and which go on big cards. */
@RunWith(RobolectricTestRunner::class)
class EchoesCopyTest {

    private val resources get() = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun should_putTheWrittenOnBigCardsAndTheRestInTheRow_when_english() {
        val copy = EchoesCopy.of(EchoesSamples.day(zh = false), resources)

        assertEquals(listOf("Slow Dance", "Titanic Rising", "Oil of Every Pearl's Un-Insides"), copy.cards.map { it.title })
        assertEquals("1 year ago today · you wrote", copy.cards[0].eyebrow)
        assertEquals("Clairo · Charm", copy.cards[0].byline)
        assertEquals("Note · 2025", copy.cards[0].footer)
        assertTrue(copy.cards[0].song)
        assertEquals("sample:Slow Dance", copy.cards[0].songId.toString())
        assertEquals("2 years ago today · you wrote", copy.cards[1].eyebrow)
        assertEquals("Review · 2024", copy.cards[1].footer)
        assertEquals(8.6f, copy.cards[1].score)
        assertEquals(
            listOf("Turns 10", "Turns 25", "Turns 17", "Turns 2", "3 years ago"),
            copy.row.map { it.band },
        )
        assertEquals("Halsey · 2024", copy.row[3].subtitle)
        assertEquals("12 plays that day", copy.row.last().subtitle)
        assertEquals(EchoesHomeMode.Cards, copy.mode(fallbackCount = 0))
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_wordTheBigCard_when_chinese() {
        val copy = EchoesCopy.of(EchoesSamples.day(zh = true), resources)

        assertEquals("1 年前的今天 · 你写下", copy.cards[0].eyebrow)
        assertEquals("笔记 · 2025 年", copy.cards[0].footer)
        assertEquals("乐评 · Weyes Blood", copy.cards[1].subtitle)
        assertEquals("2 周年", copy.row[3].band)
        assertEquals("那天听了 12 次", copy.row.last().subtitle)
    }

    @Test
    fun should_promoteAnniversariesToCardsOrFallBack_when_nothingIsWritten() {
        val anniversaries = EchoesCopy.of(EchoesSamples.anniversariesOnly(), resources)
        assertEquals(3, anniversaries.cards.size)
        assertEquals(1, anniversaries.row.size)
        assertEquals(EchoesHomeMode.Cards, anniversaries.mode(fallbackCount = 5))

        val empty = EchoesCopy.of(EchoesSamples.empty(), resources)
        assertEquals(EchoesHomeMode.Fallback, empty.mode(fallbackCount = 5))
        assertEquals(EchoesHomeMode.Hidden, empty.mode(fallbackCount = 0))
    }

    @Test
    fun should_openOnlyTheAccountInUsesAlbums_when_tapped() {
        val card = EchoesCopy.of(EchoesSamples.day(zh = false), resources).cards.first()

        assertEquals("sample:clairo", card.openable("sample").toString())
        assertEquals(null, card.openable("someone-else"))
    }
}
