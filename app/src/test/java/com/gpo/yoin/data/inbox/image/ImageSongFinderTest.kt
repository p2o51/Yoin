package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.LinkedPlaylistReader
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.inbox.image.AccountAsking
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        ).songs!!
        // The weak lone word goes; the bracketed name with its artist stays (as not found, to search for by hand).
        assertEquals(listOf("Lemon"), songs.map { it.candidateTitle })
        assertEquals(ImageSong.NOT_FOUND, songs.single().state)
    }

    @Test
    fun should_keepAWeakName_when_theSearchFindsIt() = runBlocking {
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("mid"), title = "Midnight", artist = "Kiri Ono")))
        val songs = finder.find(listOf(SongCandidate("Midnight", null, CandidateRule.Layout, lines = listOf(0))), "Midnight\nKiri Ono").songs!!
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

    // ---- The Pixel 11 Pro retest (2026-12-21) ----

    @Test
    fun should_dropADoubtfulName_unlessTheSearchBacksIt() = runBlocking {
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("x"), title = "了不起的女孩", artist = "硬糖少女303")))
        val songs = finder.find(
            listOf(
                SongCandidate("了不起的女孩", "硬糖少女303", CandidateRule.Model),
                SongCandidate("小鹿不吃香菜", null, CandidateRule.Model, doubtful = true),
                SongCandidate("了不起的女孩!", null, CandidateRule.Model, doubtful = true),
            ),
            "小鹿不吃香菜\n下班路上随机到硬糖少女303的\n《了不起的女孩》",
        ).songs!!
        assertEquals(listOf("了不起的女孩", "了不起的女孩!"), songs.map { it.candidateTitle })
    }

    @Test
    fun should_checkATitleMissingItsSubtitle() = runBlocking {
        nav.fakeLibrary.searchResults = SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("c"), title = "Cherish (My Love)", artist = "ILLIT")))
        val songs = finder.find(listOf(SongCandidate("Cherish", "ILLIT", CandidateRule.Model)), "Cherish\nILLIT").songs!!
        assertEquals(ImageSong.REVIEW, songs.single().state)
        assertEquals("c", songs.single().mediaId)
    }

    // ---- An account that wants to be left alone (YOI-226) ----

    /** [ids], each in its own service; [answers] says what each does with a search. */
    private fun finder(scheduler: TestCoroutineScheduler, vararg ids: String, answers: suspend (String, String) -> SearchResults) = ImageSongFinder(
        object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = ids.map { testProfile(id = it, provider = MediaId.PROVIDER_SUBSONIC) }
            override fun activeProfileId(): String = ids.first()
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? {
                val source = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = profileId)
                source.fakeLibrary.onSearch = { answers(profileId, it) }
                return block(source)
            }
        },
        asking = AccountAsking(restOf = LinkedPlaylistReader::rateLimitWaitMs, now = { scheduler.currentTime }),
    )

    private val chart = (1..20).map { SongCandidate("Sketch No. ${'A' + it}", "Kohaku", CandidateRule.Dash, listOf(it - 1)) }
    private val chartText = chart.joinToString("\n") { "${it.title} - ${it.artist}" }

    private fun has(query: String) = SearchResults(
        tracks = listOf(testTrack(id = MediaId.subsonic(query), title = query.removeSuffix(" Kohaku"), artist = "Kohaku")),
    )

    @Test
    fun should_waitAndGoOn_when_spotifySaysThereWereTooMany() = runTest {
        var searches = 0
        val looked = finder(testScheduler, "spotify") { _, query ->
            delay(100)
            if (++searches == 8) throw SpotifyRateLimitException(retryAfterSeconds = 20, endpoint = "search")
            has(query)
        }.find(chart, chartText)
        assertEquals(chart.map { ImageSong.FOUND }, looked.songs!!.map { it.state })
        assertEquals(emptyMap<SongCandidate, ImageSong>(), looked.left)
        assertTrue(testScheduler.currentTime in 20_000L..23_000L)
    }

    @Test
    fun should_leaveTheRest_neverAsNotFound_when_theWaitIsLong() = runTest {
        var searches = 0
        val finder = finder(testScheduler, "apple") { _, query ->
            if (++searches > 8) throw AppleMusicApiException(AppleMusicApiFailure.RateLimited, 429)
            has(query)
        }
        val looked = finder.find(chart, chartText)
        assertEquals(chart.take(8).map { it.title }, looked.songs!!.map { it.candidateTitle })
        assertEquals(chart.drop(8), looked.left.keys.toList())
        assertEquals(setOf(ImageSong.UNLOOKED), looked.left.values.map { it.state }.toSet())
        assertFalse(looked.failed)
        assertEquals(finder.restMs("apple"), looked.restMs)
        assertTrue(looked.restMs!! > 60_000)
        // Nor for one song of the page, and nothing goes out to it meanwhile.
        val asked = searches
        assertNull(finder.answerIn("apple", ImageSong.unlooked(chart.last()), chartText))
        assertEquals(asked, searches)
    }

    @Test
    fun should_leaveAName_when_oneAccountHasntItAndTheOtherRests() = runTest {
        val looked = finder(testScheduler, "nav", "spotify") { id, _ ->
            if (id == "spotify") throw SpotifyRateLimitException(retryAfterSeconds = 600, endpoint = "search") else SearchResults()
        }.find(chart.take(1), chartText)
        val left = looked.left.values.single()
        assertEquals(ImageSong.UNLOOKED, left.state)
        assertEquals(ImageSong.NOT_FOUND, left.inAccount("nav").state)
        assertEquals(ImageSong.UNLOOKED, left.inAccount("spotify").state)
        assertEquals(600_000L, looked.restMs)
    }

    @Test
    fun should_keepWhatWasAnswered_when_theTimeIsUp() = runTest {
        val looked = finder(testScheduler, "nav") { _, query ->
            delay(1_000)
            has(query)
        }.find(chart, chartText, timeoutMs = 3_500)
        assertEquals(chart.take(9).map { it.title }, looked.songs!!.map { it.candidateTitle })
        assertEquals(chart.drop(9), looked.left.keys.toList())
        assertTrue(looked.failed)
    }

    @Test
    fun should_openTheFixSheet_onTheSongTheSearchFound() {
        val review = ImageSong(
            "水时计", "水时计", "冈乐正续", ImageSong.REVIEW, profileId = "nav", provider = MediaId.PROVIDER_SUBSONIC,
            mediaId = "sw", title = "水时计", artist = "乐正绫",
        )
        assertEquals("水时计 乐正绫", review.fixQuery)
        val notFound = ImageSong("夜に駆ける", "夜に駆ける", "YOASOBI", ImageSong.NOT_FOUND)
        assertEquals("夜に駆ける YOASOBI", notFound.fixQuery)
    }

    @Test
    fun should_lookDeep_when_addingAllToAPlaylist() = runBlocking {
        val song = ImageSong("lemon", "Lemon", "米津玄師", ImageSong.FOUND, profileId = "spotify", provider = MediaId.PROVIDER_SPOTIFY, mediaId = "sp", title = "Lemon", artist = "米津玄師")
        val others = (1..12).map { testTrack(id = MediaId.subsonic("o$it"), title = "Lemon", artist = "Singer $it") }
        nav.fakeLibrary.searchResults = SearchResults(tracks = others + testTrack(id = MediaId.subsonic("nav-lemon"), title = "Lemon", artist = "米津玄師"))
        assertEquals(MediaId.subsonic("nav-lemon"), finder.idIn("nav", song, ""))
    }

    @Test
    fun should_askForMoreSongs_onlyInTheArtistAloneSearch() = runBlocking {
        // 潘多拉パンドーラー is JUSF周存's 22nd song: past search3's default 20.
        nav.fakeLibrary.searchResults = SearchResults()
        nav.fakeLibrary.songSearchResults = SearchResults(
            tracks = (1..21).map { testTrack(id = MediaId.subsonic("j$it"), title = "Song $it", artist = "JUSF周存") } +
                testTrack(id = MediaId.subsonic("pandora"), title = "潘多拉パンドーラー", artist = "JUSF周存"),
        )
        val songs = finder.find(listOf(SongCandidate("藩多粒パンドーラー", "JUSF周存", CandidateRule.Model)), "藩多粒パンドーラー\nJUSF周存").songs!!
        assertEquals(ImageSong.REVIEW, songs.single().state)
        assertEquals("pandora", songs.single().mediaId)
        assertEquals(listOf("藩多粒パンドーラー JUSF周存", "藩多粒パンドーラー"), nav.fakeLibrary.searchQueries)
        assertEquals(listOf("JUSF周存" to 25), nav.fakeLibrary.songSearches)
    }

    @Test
    fun should_checkTheSongTheMendedTitleFinds_when_theArtistsSongsRunPastThePage() = runBlocking {
        // JUSF周存's songs run past 25; 潘多拉パンドーラー (read 藩多粒) is found by its title as it likely was.
        nav.fakeLibrary.searchResults = SearchResults()
        nav.fakeLibrary.songSearchResults = SearchResults(tracks = (1..25).map { testTrack(id = MediaId.subsonic("j$it"), title = "Song $it", artist = "JUSF周存") })
        nav.fakeLibrary.searchAnswers = mapOf(
            "潘多拉パンドーラー JUSF周存" to SearchResults(tracks = listOf(testTrack(id = MediaId.subsonic("pandora"), title = "潘多拉パンドーラー", artist = "JUSF周存"))),
        )
        val songs = finder.find(listOf(SongCandidate("藩多粒パンドーラー", "JUSF周存", CandidateRule.Model)), "藩多粒パンドーラー\nJUSF周存").songs!!
        assertEquals(ImageSong.REVIEW, songs.single().state)
        assertEquals("pandora", songs.single().mediaId)
        assertEquals(listOf("藩多粒パンドーラー JUSF周存", "藩多粒パンドーラー", "潘多拉パンドーラー JUSF周存"), nav.fakeLibrary.searchQueries)
        assertEquals(listOf("JUSF周存" to 25), nav.fakeLibrary.songSearches)
    }
}
