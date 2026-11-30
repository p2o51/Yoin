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
        // The explicit edition of each pair, newest first by date; the E stays on it. "girl, get up." is dated a
        // day apart and listed apart; the 42-track "SOS Deluxe: LANA" pair (seven weeks apart) is one row, the
        // explicit copy under its own 2024 beside the 38-track edition (tablet 11-30: not in the clean copy's
        // 2025 slot).
        assertEquals(
            listOf("girl-e", "pt-cruiser", "lana-e38", "lana-e42", "saturn", "sos-e", "shirt-e", "ctrl-e"),
            content.albums.map { MediaId.parse(it.id).rawId },
        )
        // Year headers stay in order, and "Latest" (the first row) is the newest release.
        assertEquals(listOf(2025, 2025, 2024, 2024, 2024, 2022, 2022, 2017), content.albums.map { it.year })
        assertEquals(listOf(true, true, true, true, false, true, true, true), content.albums.map { it.isExplicit })
        // The raw name stays the service's; the row drops " - Single" (ArtistReleaseRow).
        assertEquals("girl, get up. - Single", content.albums[0].name)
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
        // The clean copy is listed in its own place (2025-12-29), still the newest release.
        assertEquals(
            listOf("girl-c", "pt-cruiser", "lana-e38", "lana-e42", "saturn", "sos-e", "shirt-e", "ctrl-e"),
            content.albums.map { MediaId.parse(it.id).rawId },
        )
        assertEquals(false, content.albums[0].isExplicit)
    }

    private fun sza() = ArtistDetail(
        id = ARTIST_ID,
        name = "SZA",
        albumCount = 13,
        coverArt = null,
        // SZA's Apple Music releases (US catalogue, 2026-11-30), in the order the owner's page listed them.
        albums = listOf(
            amAlbum("girl-e", "girl, get up. - Single", ContentRating.Explicit, ReleaseDate(2025, 12, 30), 1, ReleaseType.Single),
            amAlbum("pt-cruiser", "PT Cruiser - Single", ContentRating.Explicit, ReleaseDate(2025, 10, 15), 1, ReleaseType.Single),
            amAlbum("lana-c42", "SOS Deluxe: LANA", ContentRating.Clean, ReleaseDate(2025, 2, 8), 42, ReleaseType.Album),
            amAlbum("girl-c", "girl, get up. - Single", ContentRating.Clean, ReleaseDate(2025, 12, 29), 1, ReleaseType.Single),
            amAlbum("lana-e38", "SOS Deluxe: LANA", ContentRating.Explicit, ReleaseDate(2024, 12, 20), 38, ReleaseType.Album),
            amAlbum("lana-e42", "SOS Deluxe: LANA", ContentRating.Explicit, ReleaseDate(2024, 12, 20), 42, ReleaseType.Album),
            amAlbum("saturn", "Saturn - Single", null, ReleaseDate(2024, 2, 22), 5, ReleaseType.Single),
            amAlbum("sos-e", "SOS", ContentRating.Explicit, ReleaseDate(2022, 12, 9), 23, ReleaseType.Album),
            amAlbum("sos-c", "SOS", ContentRating.Clean, ReleaseDate(2022, 12, 9), 23, ReleaseType.Album),
            amAlbum("shirt-e", "Shirt - Single", ContentRating.Explicit, ReleaseDate(2022, 10, 28), 1, ReleaseType.Single),
            amAlbum("shirt-c", "Shirt - Single", ContentRating.Clean, ReleaseDate(2022, 10, 28), 1, ReleaseType.Single),
            amAlbum("ctrl-e", "Ctrl", ContentRating.Explicit, ReleaseDate(2017, 6, 9), 14, ReleaseType.Album),
            amAlbum("ctrl-c", "Ctrl", ContentRating.Clean, ReleaseDate(2017, 6, 9), 14, ReleaseType.Album),
        ),
    )

    private fun amAlbum(rawId: String, name: String, rating: ContentRating?, date: ReleaseDate, tracks: Int, kind: ReleaseType) =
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
