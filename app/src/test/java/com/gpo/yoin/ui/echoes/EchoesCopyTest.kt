package com.gpo.yoin.ui.echoes

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How 回响's things are worded on Home, in English and Chinese. */
@RunWith(RobolectricTestRunner::class)
class EchoesCopyTest {

    private val resources get() = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun should_wordTheSampleDay_when_english() {
        val copy = EchoesCopy.of(EchoesSamples.day(zh = false), resources)

        assertEquals(
            listOf(
                "1 year ago · Note",
                "2 years ago · Review · 8.6",
                "Released today · Turns 25",
                "Released today · Turns 17",
                "Released today · Turns 2",
                "3 years ago · Played that day",
            ),
            copy.cards.map { it.label },
        )
        assertEquals(listOf("1 year ago", "2 years ago", "Turns 25", "Turns 17", "Turns 2", "3 years ago"), copy.cards.map { it.band })
        assertEquals("Clairo · 2:33", copy.cards.first().subtitle)
        assertEquals("Slow Dance", copy.cards.first().title)
        assertEquals("Review · 8.6", copy.cards[1].detail)
        assertEquals("Cocteau Twins · 12 plays", copy.cards.last().subtitle)
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_wordTheSampleDay_when_chinese() {
        val copy = EchoesCopy.of(EchoesSamples.day(zh = true), resources)

        assertEquals("2 年前 · 乐评 · 8.6", copy.cards[1].label)
        assertEquals("2 周年", copy.cards[4].band)
        assertEquals("3 年前 · 这天听了什么", copy.cards.last().label)
        assertEquals("这天听了什么", copy.cards.last().detail)
    }

    @Test
    fun should_openOnlyTheAccountInUsesAlbums_when_tapped() {
        val card = EchoesCopy.of(EchoesSamples.day(zh = false), resources).cards.first()

        assertEquals("sample:clairo", card.openable("sample").toString())
        assertEquals(null, card.openable("someone-else"))
    }
}
