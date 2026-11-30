package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.repository.AlbumEngagement
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The artist page lists an explicit release and its clean twin once (owner 2026-11-27, SZA on Apple Music): the
 * shared golden vectors (shared/src/commonTest/resources/golden/release-twins.json) replayed through Android's own
 * path (an [Album] made into an AlbumCopy), and the view model keeping the edition the user played.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ArtistReleaseTwinsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val repository = mockk<YoinRepository>(relaxed = true)

    @Before
    fun setUp() {
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.resolveCoverUrl(any(), any()) } returns null
        coEvery { repository.getArtistListening(any(), any(), any(), any()) } returns null
        coEvery { repository.getAlbumEngagement(any()) } returns emptyMap()
    }

    @Test
    fun should_answerEveryCollapseVector_when_releasesComeAsAlbums() {
        val vectors = golden.getValue("collapse").jsonArray.map { it.jsonObject }
        vectors.forEachIndexed { i, v ->
            val releases = v.getValue("releases").jsonArray.map { it.jsonObject }
            val albums = releases.mapIndexed { n, r -> album("al-$n", r.getValue("copy").jsonObject) }
            val engagement = releases.mapIndexed { n, r ->
                albums[n].id to AlbumEngagement(r.getValue("plays").jsonPrimitive.int, r.getValue("rated").jsonPrimitive.boolean)
            }.toMap()
            val expected = v.getValue("kept").jsonArray.map { it.jsonPrimitive.int }
            assertEquals("collapse[$i]", expected, albums.explicitTwinsKept(engagement, v.getValue("preferClean").jsonPrimitive.boolean))
        }
    }

    @Test
    fun should_listEachTwinOnce_when_theServiceListsAnExplicitAndACleanEdition() = runTest {
        coEvery { repository.getArtist(any()) } returns sza()

        val viewModel = ArtistDetailViewModel(ARTIST_ID.toString(), repository)
        advanceUntilIdle()

        val content = viewModel.uiState.value as ArtistDetailUiState.Content
        // The explicit edition of each pair, in the newest-first order; the E stays on it.
        assertEquals(listOf("applemusic:lana-e", "applemusic:girl-e", "applemusic:sos"), content.albums.map { it.id })
        assertEquals(listOf(true, true, true), content.albums.map { it.isExplicit })
        // The raw name stays the service's; the row drops " - Single" (ArtistReleaseRow).
        assertEquals("girl, get up. - Single", content.albums[1].name)
    }

    @Test
    fun should_keepTheCleanEdition_when_theUserPlayedIt() = runTest {
        coEvery { repository.getArtist(any()) } returns sza()
        coEvery { repository.getAlbumEngagement(any()) } returns mapOf(
            MediaId(MediaId.PROVIDER_APPLE_MUSIC, "girl-c") to AlbumEngagement(plays = 3, rated = false),
        )

        val viewModel = ArtistDetailViewModel(ARTIST_ID.toString(), repository)
        advanceUntilIdle()

        val content = viewModel.uiState.value as ArtistDetailUiState.Content
        assertEquals(listOf("applemusic:lana-e", "applemusic:girl-c", "applemusic:sos"), content.albums.map { it.id })
        assertEquals(listOf(true, false, true), content.albums.map { it.isExplicit })
    }

    private fun sza() = ArtistDetail(
        id = ARTIST_ID,
        name = "SZA",
        albumCount = 5,
        coverArt = null,
        albums = listOf(
            amAlbum("lana-e", "SOS Deluxe: LANA", ContentRating.Explicit, ReleaseDate(2024, 12, 20), 15, ReleaseType.Album),
            amAlbum("lana-c", "SOS Deluxe: LANA", ContentRating.Clean, ReleaseDate(2024, 12, 20), 15, ReleaseType.Album),
            amAlbum("girl-e", "girl, get up. - Single", ContentRating.Explicit, ReleaseDate(2024, 10, 11), 1, ReleaseType.Single),
            amAlbum("girl-c", "girl, get up. - Single", ContentRating.Clean, ReleaseDate(2024, 10, 11), 1, ReleaseType.Single),
            amAlbum("sos", "SOS", ContentRating.Explicit, ReleaseDate(2022, 12, 9), 23, ReleaseType.Album),
        ),
    )

    private fun amAlbum(rawId: String, name: String, rating: ContentRating, date: ReleaseDate, tracks: Int, kind: ReleaseType) =
        Album(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, rawId),
            name = name,
            artist = "SZA",
            artistId = ARTIST_ID,
            coverArt = null,
            songCount = tracks,
            durationSec = null,
            year = date.year,
            genre = null,
            releaseType = kind,
            releaseDate = date,
            contentRating = rating,
        )

    /** A golden copy as the [Album] a service maps: the date at its precision, the rest as given. */
    private fun album(rawId: String, copy: JsonObject): Album {
        val date = ReleaseDate.parseIso(copy.string("releaseDate"))
        return Album(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, rawId),
            name = copy.string("name")!!,
            artist = copy.string("artist"),
            artistId = null,
            coverArt = null,
            songCount = (copy["trackCount"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull,
            durationSec = (copy["durationSec"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull,
            year = date?.year,
            genre = null,
            releaseType = copy.string("kind")?.let(ReleaseType::valueOf),
            releaseDate = date,
            contentRating = copy.string("rating")?.let(ContentRating::valueOf),
        )
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private companion object {
        val ARTIST_ID = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "sza")

        val golden: JsonObject = Json.parseToJsonElement(
            File(
                generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile },
                "shared/src/commonTest/resources/golden/release-twins.json",
            ).readText(),
        ).jsonObject
    }
}
