package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxItem
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxSearchKey
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.testProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxRowsTest {

    private val entry = InboxEntry(
        id = "e1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective", album = null,
        artworkUrl = null, coverKey = null, coverProfileId = null, isrc = null, upc = null, durationSec = null,
        origin = InboxOrigin.Searched, originService = null, originProvider = null, originId = null,
        addedAt = 0, listedAt = 0,
    )
    private val profiles = listOf(
        testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC),
        testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY),
        testProfile(id = "am", provider = MediaId.PROVIDER_APPLE_MUSIC),
    )

    @Test
    fun should_putTheAccountInUseFirst_and_readUnansweredAccountsAsSearching() {
        val item = InboxItem(
            entry,
            mapOf(
                "sp" to InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Ajala", "Album")),
                "nav" to InboxMatch(MediaId.PROVIDER_SUBSONIC, InboxMatch.State.NotFound),
            ),
        )
        val row = inboxRows(listOf(item), profiles, "sp", searching = setOf(InboxSearchKey("e1", "nav"))) { null }.single()

        assertEquals(listOf("sp", "nav", "am"), row.accounts.map { it.profileId })
        assertTrue(row.accounts[0].state is InboxAccountState.Found)
        // A search running again reads as searching, over its old answer.
        assertEquals(InboxAccountState.Searching, row.accounts[1].state)
        assertEquals(InboxAccountState.Searching, row.accounts[2].state)
        assertTrue(row.canAddHere)
    }

    @Test
    fun should_offerNoAdd_when_theAccountInUseHasNoMatch() {
        val item = InboxItem(entry, mapOf("sp" to InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.NotFound)))
        assertFalse(inboxRows(listOf(item), profiles, "sp", emptySet()) { null }.single().canAddHere)
    }

    @Test
    fun should_beFull_at_theCap() {
        val row = inboxRows(listOf(InboxItem(entry, emptyMap())), profiles, "sp", emptySet()) { null }.single()
        assertFalse(InboxUiState(List(9) { row.copy(id = "$it") }, limit = 10).full)
        assertTrue(InboxUiState(List(10) { row.copy(id = "$it") }, limit = 10).full)
        assertFalse(InboxUiState(List(30) { row.copy(id = "$it") }, limit = null).full)
    }

    private fun prompt(kind: YoinMusicLinkKind, title: String?, fromShare: Boolean) = OpenInPrompt(
        serial = 1,
        link = YoinMusicLink(YoinMusicLinkService.Spotify, kind, "x", storefront = null, url = "https://example.invalid/x"),
        target = OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY),
        metadata = MusicLinkMetadata(kind, title, "Ezra Collective", album = "Where I'm Meant to Be", artworkUrl = "https://i/x.jpg"),
        fromShare = fromShare,
    )

    @Test
    fun should_keepASharedSong_asASharedEntry() {
        val draft = OpenInInbox.draftOf(prompt(YoinMusicLinkKind.Track, "Ajala", fromShare = true), "Spotify")
        assertEquals(
            InboxDraft(
                kind = InboxKind.Song,
                title = "Ajala",
                artist = "Ezra Collective",
                album = "Where I'm Meant to Be",
                artworkUrl = "https://i/x.jpg",
                origin = InboxOrigin.Shared,
                originService = "Spotify",
            ),
            draft,
        )
    }

    @Test
    fun should_keepACopiedAlbum_asALinkEntry_and_skipPlaylistsAndUntitledLinks() {
        assertEquals(InboxOrigin.Link, OpenInInbox.draftOf(prompt(YoinMusicLinkKind.Album, "Blue Rev", false), "Spotify")?.origin)
        assertNull(OpenInInbox.draftOf(prompt(YoinMusicLinkKind.Playlist, "Mix", false), "Spotify"))
        assertNull(OpenInInbox.draftOf(prompt(YoinMusicLinkKind.Track, null, false), "Spotify"))
    }
}
