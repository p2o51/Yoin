package com.gpo.yoin.shared.notes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 被提及 in :shared: Android's rules (app NoteBacklinksTest) plus YOI-100's writings from another account. */
class NoteBacklinksTest {

    private val album = NoteBacklinkTarget.Album(
        provider = "subsonic", id = "al-1", title = "Titanic Rising", artist = "Weyes Blood",
        tracks = listOf(NoteBacklinkTrack("subsonic", "tr-1", "Andromeda", "Weyes Blood")),
    )

    private fun link(kind: MentionKind, provider: String, id: String, title: String, artist: String? = "Weyes Blood", album: String? = null, account: String? = null) =
        NoteMarkup.serializeMention(NoteMention(kind, provider, id, title, artist, album, account))

    private fun note(text: String, on: String = "other-song", albumId: String? = "al-2", at: Long = 1L, provider: String = "subsonic", elsewhere: Boolean = false) =
        NoteBacklinkWriting(NoteBacklinkKind.SongNote, provider, on, albumId, text, at, elsewhere, payload = on)

    @Test
    fun should_countAlbumAndTrackMentions_byIdOnTheSameProvider_newestFirst() {
        val a = note("love " + link(MentionKind.Album, "subsonic", "al-1", "Titanic Rising"), on = "x", at = 1L)
        val b = note("the " + link(MentionKind.Track, "subsonic", "tr-1", "Andromeda") + " bridge", on = "y", at = 2L)
        val c = note("nothing here", on = "z", at = 3L)
        val hits = NoteBacklinks.find(listOf(a, b, c), album, accountKey = null)
        assertEquals(listOf("y", "x"), hits.map { it.writing.payload })
        assertEquals("the Andromeda bridge", hits.first().snippet)
        assertEquals(listOf(4 until 13), hits.first().marks)
    }

    @Test
    fun should_matchOtherProvidersByName_butSubsonicIdsStayIdOnly() {
        val spotify = note(link(MentionKind.Track, "spotify", "sp-9", "Andromeda", album = "Titanic Rising"), on = "a")
        val otherId = note(link(MentionKind.Album, "subsonic", "al-other", "Titanic Rising"), on = "b")
        val hits = NoteBacklinks.find(listOf(spotify, otherId), album, accountKey = null)
        assertEquals(listOf("a"), hits.map { it.writing.payload })
    }

    @Test
    fun should_leaveOutWritingsOnTheAlbumItself_onlyWhenTheyAreThisAccounts() {
        val mention = link(MentionKind.Album, "subsonic", "al-1", "Titanic Rising")
        val onASong = note(mention, on = "tr-1", albumId = null)
        val sticky = NoteBacklinkWriting(NoteBacklinkKind.AlbumNote, "subsonic", "al-1", null, mention, 5L, false, payload = "sticky")
        val elsewhere = NoteBacklinkWriting(NoteBacklinkKind.AlbumNote, "subsonic", "al-1", null, link(MentionKind.Album, "subsonic", "al-1", "Titanic Rising", account = "s-here"), 6L, true, payload = "other account")
        val hits = NoteBacklinks.find(listOf(onASong, sticky, elsewhere), album, accountKey = "s-here")
        assertEquals(listOf("other account"), hits.map { it.writing.payload })
    }

    @Test
    fun should_takeAnotherAccountsWriting_onlyWhenItNamesThisAccountsItem() {
        val spotifyAlbum = NoteBacklinkTarget.Album("spotify", "sp-al", "Titanic Rising", "Weyes Blood")
        // Written in the Navidrome account, naming the Spotify album: a Spotify id means the same on every account.
        val fromNavidrome = note(link(MentionKind.Album, "spotify", "sp-al", "Titanic Rising"), on = "nav", elsewhere = true)
        // Another account's Subsonic mention of the same name isn't this Spotify album.
        val byName = note(link(MentionKind.Album, "subsonic", "al-9", "Titanic Rising"), on = "name", elsewhere = true)
        val hits = NoteBacklinks.find(listOf(fromNavidrome, byName), spotifyAlbum, accountKey = null)
        assertEquals(listOf("nav"), hits.map { it.writing.payload })
        assertTrue(NoteBacklinks.countsAcrossAccounts(album, NoteMention(MentionKind.Album, "subsonic", "al-1", "T", account = "s-here"), "s-here"))
    }

    @Test
    fun should_matchATrack_andSkipItsOwnNotes() {
        val track = NoteBacklinkTarget.Track("subsonic", "tr-1", "Andromeda", "Weyes Blood", "Titanic Rising")
        val own = note(link(MentionKind.Track, "subsonic", "tr-1", "Andromeda"), on = "tr-1")
        val other = note(link(MentionKind.Track, "subsonic", "tr-1", "Andromeda"), on = "tr-2")
        assertEquals(listOf("tr-2"), NoteBacklinks.find(listOf(own, other), track, null).map { it.writing.payload })
    }
}
