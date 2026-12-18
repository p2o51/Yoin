package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The picture's names looked up (YOI-97 next): a name only a weak rule picked out (a lone word, a line's place) is
 * kept only when the search backs it; and 全部收进歌单 takes each song as the account in use has it.
 */
class ImageSongFinderTest {

    private val nav = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "nav")
    private val profiles = listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC, displayName = "Navidrome"))

    private val finder = ImageSongFinder(
        object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = profiles
            override fun activeProfileId(): String = "nav"
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(nav)
        },
    )

    @Test
    fun should_dropAWeakName_when_theSearchDoesNotBackIt() = runBlocking {
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("x"), title = "Something Else", artist = "Nobody")))
        val read = "Midnight\nposted 3h ago\n《Lemon》米津玄師"
        val songs = finder.find(
            listOf(
                SongCandidate("Midnight", null, CandidateRule.Layout, lines = listOf(0)),
                SongCandidate("Lemon", "米津玄師", CandidateRule.Possessive, lines = listOf(2)),
            ),
            read,
        )!!
        // The weak lone word goes; the bracketed name with its artist stays (as not found, to search for by hand).
        assertEquals(listOf("Lemon"), songs.map { it.candidateTitle })
        assertEquals(ImageSong.NOT_FOUND, songs.single().state)
    }

    @Test
    fun should_keepAWeakName_when_theSearchFindsIt() = runBlocking {
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("mid"), title = "Midnight", artist = "Kiri Ono")))
        val songs = finder.find(listOf(SongCandidate("Midnight", null, CandidateRule.Layout, lines = listOf(0))), "Midnight\nKiri Ono")!!
        assertEquals(ImageSong.FOUND, songs.single().state)
        assertEquals("mid", songs.single().mediaId)
    }

    @Test
    fun should_takeEachSongAsTheAccountInUseHasIt() = runBlocking {
        val own = ImageSong("a", "Lemon", "米津玄師", ImageSong.FOUND, profileId = "nav", provider = MediaId.PROVIDER_SUBSONIC, mediaId = "lemon", title = "Lemon", artist = "米津玄師")
        assertEquals(MediaId.subsonic("lemon"), finder.idIn("nav", own, ""))

        // Found in another account: looked for here by its name, the picture's judge deciding.
        val elsewhere = own.copy(profileId = "spotify", provider = MediaId.PROVIDER_SPOTIFY, mediaId = "sp-lemon")
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("nav-lemon"), title = "Lemon", artist = "米津玄師")))
        assertEquals(MediaId.subsonic("nav-lemon"), finder.idIn("nav", elsewhere, "《Lemon》米津玄師"))

        // Only a song by someone else under that name: left out.
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("other"), title = "Lemonade", artist = "Someone")))
        assertNull(finder.idIn("nav", elsewhere, "《Lemon》米津玄師"))
    }
}
