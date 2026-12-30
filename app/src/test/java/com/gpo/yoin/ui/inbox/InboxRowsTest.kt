package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxItem
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.inbox.InboxOriginalTrack
import com.gpo.yoin.data.inbox.InboxPlaylistMatch
import com.gpo.yoin.data.inbox.InboxPlaylistTrackMatch
import com.gpo.yoin.data.inbox.InboxSearchKey
import com.gpo.yoin.data.inbox.InboxUnsavable
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.data.openin.OpenInWay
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
    fun should_addAPlaylistWhole_onlyWhen_everySongOfItIsSure() {
        val item = InboxItem(entry.copy(kind = InboxKind.Playlist, origin = InboxOrigin.Text), emptyMap())
        fun song(position: Int, status: String) = InboxPlaylistTrackMatch(position, status, trackId = "spotify:t$position")
        fun row(checked: Int, vararg songs: InboxPlaylistTrackMatch): InboxRowUi {
            val match = InboxPlaylistMatch("e1", "sp", MediaId.PROVIDER_SPOTIFY, checked, 2, songs.toList(), completed = checked == 2, updatedAt = 0)
            return inboxRows(listOf(item), profiles, "sp", emptySet(), playlistMatches = mapOf("e1" to mapOf("sp" to match))) { null }.single()
        }
        val sure = song(0, InboxPlaylistTrackMatch.STATUS_MATCHED)

        assertEquals(InboxPlaylistAdd.Whole, row(2, sure, song(1, InboxPlaylistTrackMatch.STATUS_PICKED)).playlistAdd)
        assertEquals(InboxPlaylistAdd.Whole, row(2, sure, song(1, InboxPlaylistTrackMatch.STATUS_REMOVED)).playlistAdd)
        assertEquals(InboxPlaylistAdd.Review, row(2, sure, song(1, InboxPlaylistTrackMatch.STATUS_UNCERTAIN)).playlistAdd)
        assertEquals(InboxPlaylistAdd.Review, row(2, sure, song(1, InboxPlaylistTrackMatch.STATUS_NOT_FOUND)).playlistAdd)
        assertEquals("still looking", InboxPlaylistAdd.Review, row(1, sure).playlistAdd)
        assertFalse(row(1, sure).canAddHere)
        // Nothing found yet, and an entry that is no list of songs.
        assertEquals(InboxPlaylistAdd.Review, inboxRows(listOf(item), profiles, "sp", emptySet()) { null }.single().playlistAdd)
        assertNull(inboxRows(listOf(InboxItem(entry, emptyMap())), profiles, "sp", emptySet()) { null }.single().playlistAdd)
    }

    @Test
    fun should_openFromTheLink_when_aSharedPlaylistOrALinkNotReadYetIsListed() {
        val url = "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d"
        val playlist = entry.copy(kind = InboxKind.Playlist, title = "City Pop Essentials", origin = InboxOrigin.Shared, linkUrl = url)
        val pending = entry.copy(id = "e2", title = "", artist = "", origin = InboxOrigin.Shared, originService = "Spotify", linkUrl = url)
        val rows = inboxRows(listOf(InboxItem(playlist, emptyMap()), InboxItem(pending, emptyMap())), profiles, "sp", emptySet()) { null }

        // Not looked for per account: no lines; the row's end opens it from its link.
        rows.forEach { row ->
            assertTrue(row.accounts.isEmpty())
            assertTrue(row.opensFromLink)
        }
        assertFalse(rows[1].canAddHere)
        assertFalse(rows[0].pending)
        assertTrue(rows[1].pending)
        // A song shared and read is matched as any other.
        val read = inboxRows(listOf(InboxItem(entry.copy(linkUrl = url), emptyMap())), profiles, "sp", emptySet()) { null }.single()
        assertEquals(3, read.accounts.size)
        assertFalse(read.opensFromLink)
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

    private fun pageOf(entry: InboxEntry, active: String? = "sp", vararg found: Pair<String, String>, original: InboxOriginal? = null) = inboxRows(
        listOf(
            InboxItem(
                entry,
                found.associate { (profile, id) ->
                    val provider = profiles.first { it.id == profile }.provider
                    profile to InboxMatch(provider, InboxMatch.State.Found(id, entry.title, null))
                },
            ),
        ),
        profiles,
        active,
        emptySet(),
        originals = original?.let { mapOf(entry.id to it) }.orEmpty(),
    ) { null }.single().page

    @Test
    fun should_openAnAlbumsPage_only_when_theAccountInUseHasIt() {
        val album = entry.copy(kind = InboxKind.Album)
        assertEquals(InboxPage.Detail(InboxKind.Album, "spotify:al1"), pageOf(album, "sp", "sp" to "al1", "nav" to "al2"))
        // In another account only, or in none yet: its card says what can be done.
        assertNull(pageOf(album, "sp", "nav" to "al2"))
        assertNull(pageOf(album, "sp"))
    }

    @Test
    fun should_openAPlaylistsPage_when_itsLinkIsOfTheAccountInUse() {
        val url = "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d"
        val playlist = entry.copy(kind = InboxKind.Playlist, origin = InboxOrigin.Shared, linkUrl = url)
        assertEquals(InboxPage.Detail(InboxKind.Playlist, "spotify:37i9dQZF1DXdbXrPNafg9d"), pageOf(playlist, "sp"))
        assertNull(pageOf(playlist, "nav"))
        // Yoin reads this one's songs itself, whatever account is in use.
        val netease = playlist.copy(linkUrl = "https://music.163.com/playlist?id=19723756")
        assertEquals(InboxPage.Songs, pageOf(netease, "nav"))
    }

    @Test
    fun should_takePartInTheSwipe_when_aSpotifyPlaylistsSongsAreKept() {
        val url = "https://open.spotify.com/playlist/3cEYpjA9oz9GiPac4AsH4n"
        val link = entry.copy(kind = InboxKind.Playlist, origin = InboxOrigin.Shared, linkUrl = url)
        fun row(
            entry: InboxEntry,
            active: String,
            checked: Int = 2,
            status: String = InboxPlaylistTrackMatch.STATUS_MATCHED,
            unsavable: Set<InboxUnsavable> = emptySet(),
        ) = inboxRows(
            listOf(InboxItem(entry, emptyMap())),
            profiles,
            active,
            emptySet(),
            playlistMatches = mapOf(
                entry.id to mapOf(
                    active to InboxPlaylistMatch(
                        entry.id, active, "x", checkedCount = checked, totalTracks = 2,
                        tracks = (0 until checked).map { InboxPlaylistTrackMatch(it, status, trackId = "spotify:$it") },
                        completed = checked == 2, updatedAt = 0,
                    ),
                ),
            ),
            unsavable = unsavable,
        ) { null }.single()

        // On its own service the playlist itself is saved, whatever is known of its songs.
        val kept = link.copy(songsKept = true)
        val missing = InboxPlaylistTrackMatch.STATUS_NOT_FOUND
        for (own in listOf(row(link, "sp"), row(link.copy(title = ""), "sp"), row(kept, "sp"), row(kept, "sp", checked = 1), row(kept, "sp", status = missing))) {
            assertEquals(InboxPlaylistAdd.Original, own.playlistAdd)
            assertTrue(own.canAddHere)
        }
        // On another, a copy: nothing before its songs are kept.
        for (other in listOf("nav", "am")) {
            assertNull(row(link, other).playlistAdd)
            assertFalse(row(link, other).canAddHere)
            assertEquals(InboxPlaylistAdd.Whole, row(kept, other).playlistAdd)
            assertEquals(InboxPlaylistAdd.Review, row(kept, other, checked = 1).playlistAdd)
            assertEquals(InboxPlaylistAdd.Review, row(kept, other, status = missing).playlistAdd)
        }
        // And where the service said it can't save it.
        val refused = setOf(InboxUnsavable(link.id, "sp"))
        assertNull(row(link, "sp", unsavable = refused).playlistAdd)
        assertEquals(InboxPlaylistAdd.Whole, row(kept, "sp", unsavable = refused).playlistAdd)
        assertEquals(InboxPlaylistAdd.Review, row(kept, "sp", checked = 1, unsavable = refused).playlistAdd)

        // A tap still opens its own page on its service, unless there are songs to look over.
        assertEquals(InboxPage.Detail(InboxKind.Playlist, "spotify:3cEYpjA9oz9GiPac4AsH4n"), row(link, "sp").page)
        assertEquals(InboxPage.Detail(InboxKind.Playlist, "spotify:3cEYpjA9oz9GiPac4AsH4n"), row(kept, "sp").page)
        assertEquals(InboxPage.Songs, row(kept, "sp", checked = 1).page)
        assertEquals(InboxPage.Songs, row(kept, "nav").page)
    }

    @Test
    fun should_keepTheCard_when_itIsASong_orItsLinkIsNotReadYet() {
        assertNull(pageOf(entry, "sp", "sp" to "t1"))
        val url = "https://open.spotify.com/album/x"
        assertNull(pageOf(entry.copy(kind = InboxKind.Album, title = "", artist = "", origin = InboxOrigin.Shared, linkUrl = url), "sp"))
    }

    @Test
    fun should_openTheSongs_when_aShareHasSeveral() {
        val share = entry.copy(kind = InboxKind.Album, origin = InboxOrigin.Shared, linkUrl = "https://music.friend.example/share/AbC123xyz0")
        fun original(tracks: Int) = InboxOriginal(
            entryId = entry.id, type = InboxOriginal.Type.NavidromeShare, pageUrl = share.linkUrl,
            tracks = List(tracks) { InboxOriginalTrack(title = "$it", source = "$it") },
            coverUrl = null, downloadable = false, format = null, appName = null, filePath = null, sizeBytes = null, expired = false, readAt = 0,
        )
        assertEquals(InboxPage.Songs, pageOf(share, original = original(3)))
        assertNull(pageOf(share.copy(kind = InboxKind.Song), original = original(1)))
    }

    private fun prompt(kind: YoinMusicLinkKind, title: String?, fromShare: Boolean) = OpenInPrompt(
        serial = 1,
        link = YoinMusicLink(YoinMusicLinkService.Spotify, kind, "x", storefront = null, url = "https://example.invalid/x"),
        target = OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY),
        way = OpenInWay.Routed,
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
