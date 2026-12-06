package com.gpo.yoin.data.source.spotify

import java.io.IOException
import java.lang.reflect.Modifier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotify's radios for Made For You (sections and ids as the Pixel Tablet listed them, 2026-12-05). */
class SpotifyRadiosTest {

    private fun playlist(id: String, title: String, subtitle: String = "", image: String? = null) =
        SpotifyContentItem(uri = "spotify:playlist:$id", title = title, subtitle = subtitle, imageUrl = image, playable = true)

    private fun section(id: String, title: String) =
        SpotifyContentItem(uri = "spotify:section:$id", title = title, subtitle = "", imageUrl = null, playable = false)

    private fun radio(id: String, title: String, subtitle: String = "", image: String? = null) =
        MadeForYouPlaylist(rawId = id, title = title, subtitle = subtitle, imageUrl = image, kind = MadeForYouKind.Radio)

    private fun daily(n: Int) = MadeForYouPlaylist(
        rawId = "37i9dQZF1E3600000000000$n",
        title = "Daily Mix $n",
        subtitle = "",
        imageUrl = null,
        kind = MadeForYouKind.DailyMix,
    )

    /** A browser over a fixed Home: sections and their children; records every read. */
    private class FakeHome(
        val sections: List<SpotifyContentItem>,
        val children: Map<String, List<SpotifyContentItem>>,
        val failing: Set<String> = emptySet(),
        val recommendedFails: Boolean = false,
    ) : SpotifyContentBrowser {
        val reads = mutableListOf<String>()

        override suspend fun children(uri: String, limit: Int, offset: Int): Result<SpotifyContentPage> {
            reads += uri
            if (uri in failing) return Result.failure(IOException("no answer for $uri"))
            val items = children[uri].orEmpty()
            return Result.success(SpotifyContentPage(items.drop(offset).take(limit), items.size))
        }

        override suspend fun recommended(type: String): Result<SpotifyContentPage> {
            reads += "recommended:$type"
            if (recommendedFails) return Result.failure(IOException("App Remote is not connected"))
            return Result.success(SpotifyContentPage(sections, sections.size))
        }
    }

    private val goodAfternoon = section("0JQ5DAIiKWzVFULQfUm85Y", "Good afternoon")
    private val madeForYouSection = section("0JQ5DAUnp4wcj0bCb3wh3S", "Made For You")
    private val stations = section("0JQ5DAnM3wGh0gz1MXnu3R", "Recommended Stations")
    private val moreLikeKim = section("0JQ5DAnM3wGh0gz1MXnu4S", "More like Kim Petras")

    private val home = FakeHome(
        sections = listOf(goodAfternoon, madeForYouSection, stations, moreLikeKim),
        children = mapOf(
            goodAfternoon.uri to listOf(
                SpotifyContentItem("spotify:album:5z3r0mH5guiXBrN8z3iEWh", "Detour", "Kim Petras", null, true),
                playlist("37i9dQZF1EP6YuccBxUcC1", "daylist"),
                playlist("37i9dQZF1E8NrE3co9wTLn", "More Radio", "ILLIT, CORTIS, NewJeans, Hearts2Hearts, A2O LITE"),
            ),
            madeForYouSection.uri to listOf(
                playlist("37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1", "DJ_Dave, Rebecca Black, 2hollis and more"),
            ),
            stations.uri to listOf(
                playlist("37i9dQZF1E8LLxDWxGgfkT", "5:20AM Radio", "董唧唧, Winnie Jiang", "https://i.scdn.co/520"),
                playlist("37i9dQZF1E4nqqvBGCBXrj", "Caroline Polachek Radio", "Charli xcx, Hayley Williams"),
                playlist("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers, Troye Sivan"),
            ),
            moreLikeKim.uri to listOf(
                playlist("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers, Troye Sivan"),
                playlist("37i9dQZF1DWXfwy0qpZrKJ", "Gay Music Video Night", "Lady Gaga, Britney Spears"),
            ),
        ),
    )

    @Test
    fun should_tellRadios_by_idPrefix() {
        assertEquals(MadeForYouKind.Radio, madeForYouKind("37i9dQZF1E4nqqvBGCBXrj"))
        assertEquals(MadeForYouKind.Radio, madeForYouKind("37i9dQZF1E8NrE3co9wTLn"))
        assertEquals(MadeForYouKind.DailyMix, madeForYouKind("37i9dQZF1E36GY2ncdnlLE"))
    }

    @Test
    fun should_collectRadiosFromEverySection_inSpotifysOrder_onceEach() = runTest {
        val radios = home.spotifyRadios().getOrThrow()

        assertEquals(
            listOf("More Radio", "5:20AM Radio", "Caroline Polachek Radio", "Kim Petras Radio"),
            radios.map { it.title },
        )
        assertTrue(radios.all { it.kind == MadeForYouKind.Radio })
        assertEquals("ILLIT, CORTIS, NewJeans, Hearts2Hearts, A2O LITE", radios.first().subtitle)
        assertEquals("https://i.scdn.co/520", radios[1].imageUrl)
        assertEquals(listOf("recommended:default") + home.sections.map { it.uri }, home.reads)
    }

    @Test
    fun should_stopReadingSections_once_itHasEnough() = runTest {
        val radios = home.spotifyRadios(max = 2).getOrThrow()

        assertEquals(listOf("More Radio", "5:20AM Radio"), radios.map { it.title })
        // "More like Kim Petras" is never read: two radios were in hand after the stations.
        assertEquals(listOf("recommended:default", goodAfternoon.uri, madeForYouSection.uri, stations.uri), home.reads)
    }

    @Test
    fun should_acceptLocalizedRadios_and_everyPersonalPlaylistInAStationsSection() = runTest {
        val zhStations = section("zh", "推荐电台")
        val browser = FakeHome(
            sections = listOf(section("other", "下午好"), zhStations),
            children = mapOf(
                "spotify:section:other" to listOf(
                    playlist("37i9dQZF1EZzzzzzzzzzzzzz", "周杰伦 电台"),
                    playlist("37i9dQZF1EYyyyyyyyyyyyyy", "ヨルシカ ラジオ"),
                    playlist("37i9dQZF1EXxxxxxxxxxxxxx", "아이유 라디오"),
                    // daylist's title may end in "radio": its id says daylist.
                    playlist("37i9dQZF1EP6YuccBxUcC1", "talk radio"),
                    // An editorial playlist titled like a radio isn't the account's.
                    playlist("37i9dQZF1DX0000000000000", "Pop Radio"),
                ),
                zhStations.uri to listOf(playlist("37i9dQZF1EWwwwwwwwwwwwww", "陶喆")),
            ),
        )

        val titles = browser.spotifyRadios().getOrThrow().map { it.title }

        assertEquals(listOf("周杰伦 电台", "ヨルシカ ラジオ", "아이유 라디오", "陶喆"), titles)
    }

    @Test
    fun should_skipASectionThatFails_and_failOnlyWhenNothingCouldBeRead() = runTest {
        val partly = FakeHome(home.sections, home.children, failing = setOf(goodAfternoon.uri))
        assertEquals(
            listOf("5:20AM Radio", "Caroline Polachek Radio", "Kim Petras Radio"),
            partly.spotifyRadios().getOrThrow().map { it.title },
        )

        val none = FakeHome(home.sections, home.children, failing = home.sections.map { it.uri }.toSet())
        assertTrue(none.spotifyRadios().isFailure)

        val notConnected = FakeHome(home.sections, home.children, recommendedFails = true)
        assertTrue(notConnected.spotifyRadios().isFailure)

        // A browser without the recommended read (an older one) fails rather than guessing.
        val childrenOnly = SpotifyContentBrowser { _, _, _ -> Result.success(SpotifyContentPage(emptyList(), 0)) }
        assertTrue(childrenOnly.spotifyRadios().isFailure)
    }

    @Test
    fun should_tellThePlayingRadio_fromSpotifysPlayerContext() {
        val more = radioPlaying(SpotifyPlayingContext("spotify:playlist:37i9dQZF1E8NrE3co9wTLn", "More Radio"))
        assertEquals("37i9dQZF1E8NrE3co9wTLn", more?.rawId)
        assertEquals(MadeForYouKind.Radio, more?.kind)
        assertEquals("More Radio", more?.title)

        assertNull(radioPlaying(SpotifyPlayingContext("spotify:playlist:37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1")))
        assertNull(radioPlaying(SpotifyPlayingContext("spotify:album:5z3r0mH5guiXBrN8z3iEWh", "Detour Radio")))
        assertNull(radioPlaying(SpotifyPlayingContext("spotify:playlist:4uLU6hMCjMI75M1A2tKUQC", "My Radio")))
        assertNull(radioPlaying(null))
    }

    @Test
    fun should_rememberPlayedRadios_latestFirst_keepingWhatWasKnown() {
        val kim = radio("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers", "https://i.scdn.co/kim")
        val yves = radio("37i9dQZF1E4ve3cX73IjxB", "Yves Radio")
        val more = radio("37i9dQZF1E8NrE3co9wTLn", "More Radio")

        var remembered = rememberRadio(emptyList(), kim)
        remembered = rememberRadio(remembered, yves)
        remembered = rememberRadio(remembered, more)
        // Kim Petras Radio plays again, as its player context gives it: no subtitle, no cover.
        remembered = rememberRadio(remembered, radio(kim.rawId, kim.title), max = 3)

        assertEquals(listOf(kim.rawId, more.rawId, yves.rawId), remembered.map { it.rawId })
        assertEquals("https://i.scdn.co/kim", remembered.first().imageUrl)
        assertEquals("The Chainsmokers", remembered.first().subtitle)

        val capped = (1..6).fold(emptyList<MadeForYouPlaylist>()) { list, n -> rememberRadio(list, radio("37i9dQZF1E8000000000000$n", "Song $n Radio")) }
        assertEquals(REMEMBERED_RADIO_MAX, capped.size)
        assertEquals("Song 6 Radio", capped.first().title)
    }

    @Test
    fun should_orderTheShelf_ownFirst_thenPlaying_played_recommended_onceEach_capped() {
        val own = listOf(daily(1), daily(2))
        val playing = radio("37i9dQZF1E8NrE3co9wTLn", "More Radio")
        val played = listOf(radio("37i9dQZF1E4ve3cX73IjxB", "Yves Radio"), playing)
        val recommended = listOf(
            radio("37i9dQZF1E8LLxDWxGgfkT", "5:20AM Radio"),
            radio("37i9dQZF1E8NrE3co9wTLn", "More Radio", "ILLIT, CORTIS", "https://i.scdn.co/more"),
            radio("37i9dQZF1E4ve3cX73IjxB", "Yves Radio"),
            radio("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio"),
        )

        val shelf = madeForYouShelf(own, playing, played, recommended)

        assertEquals(
            listOf("Daily Mix 1", "Daily Mix 2", "More Radio", "Yves Radio", "5:20AM Radio", "Kim Petras Radio"),
            shelf.map { it.title },
        )
        // The playing radio carries what Recommended Stations knew of it.
        assertEquals("https://i.scdn.co/more", shelf[2].imageUrl)
        assertEquals("ILLIT, CORTIS", shelf[2].subtitle)

        val capped = madeForYouShelf(own, playing, played, recommended, maxRadios = 2)
        assertEquals(listOf("Daily Mix 1", "Daily Mix 2", "More Radio", "Yves Radio"), capped.map { it.title })

        // Nothing playing, nothing played: the recommended radios, after the account's own.
        assertEquals(
            listOf("Daily Mix 1", "Daily Mix 2", "5:20AM Radio", "More Radio", "Yves Radio", "Kim Petras Radio"),
            madeForYouShelf(own, null, emptyList(), recommended).map { it.title },
        )
        // The default cap.
        val many = (1..20).map { radio("37i9dQZF1E8000000000${it.toString().padStart(3, '0')}", "Song $it Radio") }
        assertEquals(own.size + HOME_RADIO_MAX, madeForYouShelf(own, null, emptyList(), many).size)
    }

    @Test
    fun should_findACover_fromTheRadiosFirstSong() = runTest {
        val asked = mutableListOf<Triple<String, Int, Int>>()
        val browser = SpotifyContentBrowser { uri, limit, offset ->
            asked += Triple(uri, limit, offset)
            Result.success(
                SpotifyContentPage(
                    listOf(SpotifyContentItem("spotify:track:43qlhwe1QGcr1T7eeXcRqn", "More", "ILLIT", "https://i.scdn.co/song", true)),
                    total = 50,
                ),
            )
        }

        assertEquals("https://i.scdn.co/song", browser.firstSongCover("37i9dQZF1E8NrE3co9wTLn"))
        assertEquals(listOf(Triple("spotify:playlist:37i9dQZF1E8NrE3co9wTLn", 1, 0)), asked)
    }

    /**
     * The no-playback guard, data side: what Made For You reads Spotify through has the two content reads
     * and nothing else — no play, queue, skip, pause or seek to call by mistake.
     */
    @Test
    fun should_offerReadsOnly_on_theContentBrowser() {
        val methods = SpotifyContentBrowser::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic && '$' !in it.name }
            // Kotlin mangles the names of functions returning Result ("children-BWLJW6A").
            .map { it.name.substringBefore('-') }
            .toSet()
        assertEquals(setOf("children", "recommended"), methods)
    }
}
