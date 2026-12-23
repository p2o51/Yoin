package com.gpo.yoin.ui.tips

import com.gpo.yoin.ui.memories.decks.buildMemoryCards
import com.gpo.yoin.ui.memories.decks.groupMemoryDecks
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The All Memories tip opens the newest deck and swipes to its last card: the deck has to be that deep any day. */
class TipMemoryLedgerSceneTest {
    @Test
    fun should_putTheSameCardsInTheNewestDeck_whateverTheDay() {
        listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 23), LocalDate.of(2027, 1, 31), LocalDate.of(2027, 3, 15))
            .forEach { today ->
                val state = demoLedgerState(DemoAlbums.map { it.name }, today)
                val cards = buildMemoryCards(state.entries, tracksOf = { state.albumTracks[it.key] })
                val decks = groupMemoryDecks(
                    cards,
                    dateOf = { Instant.ofEpochMilli(it.at).atZone(state.zone).toLocalDate() },
                )
                assertEquals("$today", DemoDeckCards, decks.first().items.size)
                assertTrue("$today", decks.size >= 3)
                assertTrue("$today", state.entries.none { Instant.ofEpochMilli(it.at).atZone(state.zone).toLocalDate() > today })
            }
    }
}
