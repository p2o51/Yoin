package com.gpo.yoin.ui.settings

import com.gpo.yoin.data.profile.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileCardsTest {
    private fun plex(id: String, server: String?, library: String?) =
        ProfileCard(id, "Mira", server, ProviderKind.PLEX, isActive = false, library = library)

    @Test
    fun should_nameTheLibrary_when_twoAccountsAreOnOneServer() {
        val cards = listOf(plex("1", "Attic", "Music"), plex("2", "Attic", "Scores"), plex("3", "Cellar", "Music"))

        assertEquals(listOf("Attic · Music", "Attic · Scores", "Cellar"), cards.tellingLibrariesApart().map { it.subtitle })
    }

    @Test
    fun should_leaveTheLineAlone_when_nothingIsShared() {
        val cards = listOf(
            plex("1", "Attic", "Music"),
            plex("2", null, null),
            plex("3", null, null),
            ProfileCard("4", "mira", "Attic", ProviderKind.SUBSONIC, isActive = true),
        )

        assertEquals(cards, cards.tellingLibrariesApart())
    }
}
