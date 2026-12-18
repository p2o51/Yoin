package com.gpo.yoin.data.notes

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMention
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-100: a mention another account owns draws that account's cover, not none. */
class MentionArtworkTest {

    private val spotifySong = NoteMention(MentionKind.Track, "spotify", "sp-t", "Juna", "Clairo", account = "sp-key")
    private val navidromeAlbum = NoteMention(MentionKind.Album, "subsonic", "al-1", "Charm", "Clairo", account = "nd-key")

    /** One account's service: covers by id, URLs on its own server. */
    private class FakeAccount(private val server: String, private val covers: Map<MediaId, CoverRef>) : MentionCoverSource {
        val asked = mutableListOf<MediaId>()

        override suspend fun cover(kind: MentionKind, id: MediaId): CoverRef? {
            asked += id
            return covers[id]
        }

        override fun url(cover: CoverRef, size: Int): String? = when (cover) {
            is CoverRef.Url -> cover.url
            is CoverRef.SourceRelative -> "$server/rest/getCoverArt?id=${cover.coverArtId}&size=$size"
        }
    }

    private fun artwork(
        played: Map<Pair<String, MediaId>, String> = emptyMap(),
        accounts: Map<String, MentionCoverSource> = emptyMap(),
        here: suspend (MentionResolution.Resolved) -> String? = { "here/${it.id.rawId}" },
        borrowed: MutableList<String> = mutableListOf(),
    ) = MentionArtwork(
        here = here,
        played = { profileId, _, id -> played[profileId to id] },
        onAccount = { profileId, block ->
            borrowed += profileId
            accounts[profileId]?.let { block(it) }
        },
        size = 240,
    )

    @Test
    fun should_drawAnotherAccountsSong_fromItsOwnPlays() = runTest {
        val borrowed = mutableListOf<String>()
        val art = artwork(
            played = mapOf(("p-spotify" to MediaId.spotify("sp-t")) to "https://i.scdn.co/image/juna"),
            borrowed = borrowed,
        )

        val url = art.urlOf(MentionResolution.Elsewhere(spotifySong, "p-spotify", MediaId.spotify("sp-t")))

        assertEquals("https://i.scdn.co/image/juna", url)
        // a URL is the cover itself: no source is borrowed for it
        assertTrue(borrowed.isEmpty())
    }

    @Test
    fun should_askTheOwningAccountsService_whenItNeverPlayedIt() = runTest {
        // The Navidrome account in use; a Spotify song it never played: Spotify's track carries its album's image.
        val spotify = FakeAccount("unused", mapOf(MediaId.spotify("sp-t") to CoverRef.Url("https://i.scdn.co/image/juna")))
        val art = artwork(accounts = mapOf("p-spotify" to spotify))

        val url = art.urlOf(MentionResolution.Elsewhere(spotifySong, "p-spotify", MediaId.spotify("sp-t")))

        assertEquals("https://i.scdn.co/image/juna", url)
        assertEquals(listOf(MediaId.spotify("sp-t")), spotify.asked)
    }

    @Test
    fun should_makeASubsonicCoverIdIntoAURL_onItsOwnServer_notTheAccountInUse() = runTest {
        val navidrome = FakeAccount("https://navidrome.home", emptyMap())
        val art = artwork(
            played = mapOf(("p-navidrome" to MediaId.subsonic("al-1")) to "al-1-cover"),
            accounts = mapOf("p-navidrome" to navidrome),
            here = { error("the account in use can't draw another account's cover") },
        )

        val url = art.urlOf(MentionResolution.Elsewhere(navidromeAlbum, "p-navidrome", MediaId.subsonic("al-1")))

        assertEquals("https://navidrome.home/rest/getCoverArt?id=al-1-cover&size=240", url)
        // the kept cover id is used as it is: the service isn't asked
        assertTrue(navidrome.asked.isEmpty())
    }

    @Test
    fun should_keepTheAccountInUsesPath_forAResolvedMention_andNoneForAnUnresolvedOne() = runTest {
        val art = artwork()

        assertEquals(
            "here/al-1",
            art.urlOf(MentionResolution.Resolved(navidromeAlbum, MediaId.subsonic("al-1"), MentionResolution.Via.Id)),
        )
        assertNull(art.urlOf(MentionResolution.Unresolved(navidromeAlbum)))
    }

    @Test
    fun should_drawNothing_whenTheOwningAccountCantBeReached() = runTest {
        val art = artwork(accounts = mapOf("p-spotify" to object : MentionCoverSource {
            override suspend fun cover(kind: MentionKind, id: MediaId): CoverRef? = error("offline")
            override fun url(cover: CoverRef, size: Int): String? = null
        }))

        assertNull(art.urlOf(MentionResolution.Elsewhere(spotifySong, "p-spotify", MediaId.spotify("sp-t"))))
        assertNull(art.urlOf(MentionResolution.Elsewhere(spotifySong, "p-gone", MediaId.spotify("sp-t"))))
    }
}
