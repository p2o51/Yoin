package com.gpo.yoin.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.search.buildSearchPage
import com.gpo.yoin.shared.search.MatchStrength
import com.gpo.yoin.shared.search.MatchTier
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.shared.search.NoteSearchHit
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.SearchScore
import com.gpo.yoin.shared.search.fragment
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.detail.TrackMenuQuickAction
import com.gpo.yoin.ui.detail.TrackMenuRecord
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheetBody
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibrarySongsFoot
import com.gpo.yoin.ui.library.SearchAllTiles
import com.gpo.yoin.ui.library.SearchTileActions
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the 12-03 notes (not a check: skipped unless YOIN_RENDER_OUT names a folder): Library search's
 * highlighter, the Retry symbol, the song sheet's notes and rating row and the Tips' Smart assist paths, phone, light
 * and dark, into `<YOIN_RENDER_OUT>/<scene>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*Polish1203Renders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Polish1203Renders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun highlighterLightZh() = render("highlighter", "light", "zh") { Highlighter() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun highlighterDarkZh() = render("highlighter", "dark", "zh") { Highlighter() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun retryLightZh() = render("retry", "light", "zh") { Retry() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun retryDarkZh() = render("retry", "dark", "zh") { Retry() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun trackMenuLightZh() = render("trackmenu", "light", "zh") { SongSheet() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun trackMenuDarkZh() = render("trackmenu", "dark", "zh") { SongSheet() }

    @Config(qualifiers = "w393dp-h852dp-notnight-xxhdpi")
    @Test fun trackMenuLightEn() = render("trackmenu", "light", "en") { SongSheet() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun trackMenuNotesOnlyLightZh() = render("trackmenu-notes-only", "light", "zh") { SongSheet(notes = 1, about = 0, rating = 3.4f) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun trackMenuUnratedDarkZh() = render("trackmenu-unrated", "dark", "zh") { SongSheet(notes = 0, about = 0, rating = null) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun trackMenuTenLightZh() = render("trackmenu-10", "light", "zh") { SongSheet(notes = 12, about = 3, rating = 10f) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun trackMenuTenDarkZh() = render("trackmenu-10", "dark", "zh") { SongSheet(notes = 12, about = 3, rating = 10f) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun trackMenuOneLightZh() = render("trackmenu-1", "light", "zh") { SongSheet(notes = 0, about = 1, rating = 1f) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun trackMenuOneDarkZh() = render("trackmenu-1", "dark", "zh") { SongSheet(notes = 0, about = 1, rating = 1f) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun trackMenuUnratedLightZh() = render("trackmenu-unrated", "light", "zh") { SongSheet(notes = 0, about = 0, rating = null) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun tipsLightZh() = render("tips", "light", "zh") { Tips() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun tipsDarkZh() = render("tips", "dark", "zh") { Tips() }

    @Config(qualifiers = "w393dp-h852dp-notnight-xxhdpi")
    @Test fun tipsLightEn() = render("tips", "light", "en") { Tips() }

    private fun render(scene: String, theme: String, lang: String, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 393, heightDp = 852) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = 32.dp),
                    ) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$scene-$theme-$lang.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ── scenes ──────────────────────────────────────────────────────────────────────────────────────────

    /** The owner's screenshot: Library search for "grwm", the song and a note that names it. */
    @Composable
    private fun Highlighter() {
        val word = "grwm"
        val query = SearchQuery(word)
        val tracks = listOf(track(1, "GRWM (Get Ready With Me)", "ILLIT"), track(2, "Magnetic", "ILLIT"))
        val noteText = "出门前循环 GRWM，副歌那句一响就开始化妆"
        val note = NoteSearchHit(
            entryId = "n1",
            profileId = "p",
            provider = MediaId.PROVIDER_SUBSONIC,
            songId = tracks[0].id.rawId,
            trackTitle = tracks[0].title,
            album = null,
            positionMs = 132_000L,
            fragment = query.fragment(query.match(noteText)) ?: SearchFragment(noteText, IntRange.EMPTY),
            score = SearchScore(MatchTier.Body, MatchStrength.WordPrefix),
            at = 0L,
            isOtherAccount = false,
        )
        val page = buildSearchPage(
            query = query,
            results = SearchResults(tracks = tracks),
            memories = MemorySearchMatches(notes = listOf(note)),
            attachments = emptyMap(),
            activeProfileId = "p",
        )
        SearchAllTiles(
            page = page,
            query = query,
            providerName = null,
            listState = rememberLazyListState(),
            actions = NoActions,
            coverArtUrlBuilder = null,
        )
    }

    /** Where a Retry wears a symbol: Library's Songs foot after a failed page. */
    @Composable
    private fun Retry() {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("LibrarySongsFoot", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LibrarySongsFoot(failed = true, onRetry = {})
        }
    }

    /** The song sheet as the album page's long-press opens it. */
    @Composable
    private fun SongSheet(notes: Int = 4, about: Int = 2, rating: Float? = 9.2f) {
        val track = track(1, "GRWM (Get Ready With Me)", "ILLIT")
        val queue = TrackMenuQuickAction(stringResource(R.string.detail_menu_add_to_queue), { rememberVectorPainter(YoinSymbols.Queue) }, keepsOpen = true) {}
        val favorite = TrackMenuQuickAction(stringResource(R.string.track_menu_favorited), { rememberVectorPainter(YoinSymbols.FavoriteFilled) }, keepsOpen = true, checked = true) {}
        val share = TrackMenuQuickAction(stringResource(R.string.track_menu_share), { rememberVectorPainter(YoinSymbols.Share) }, keepsOpen = false) {}
        val rows = listOf(
            listOf(TrackMenuRow(stringResource(R.string.detail_menu_add_to_playlist), YoinSymbols.Playlist) {}),
            listOf(
                TrackMenuRow(stringResource(R.string.track_menu_go_to_album), YoinSymbols.Album) {},
                TrackMenuRow(stringResource(R.string.track_menu_go_to_artist), YoinSymbols.Artist) {},
            ),
        )
        SheetFrame {
            TrackMenuSheetBody(
                track = track,
                coverUrl = null,
                groups = rows,
                onRowClick = {},
                bottomPadding = 24.dp,
                quickActions = listOf(queue, favorite, share),
                record = TrackMenuRecord(
                    songId = track.id.toString(),
                    notes = notes,
                    about = about,
                    rating = rating,
                    onRatingCommit = {},
                    onOpenScrapbook = {},
                ),
            )
        }
    }

    /** The two Tips that name a Settings page. */
    @Composable
    private fun Tips() {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TipCard(R.string.home_tip_labs_title, R.string.home_tip_labs)
            TipCard(R.string.home_tip_ai_services_title, R.string.home_tip_ai_services)
        }
    }

    @Composable
    private fun TipCard(title: Int, body: Int) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    /** A modal sheet's surface over a scrim, as the song sheet sits on a page. */
    @Composable
    private fun SheetFrame(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 220.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(top = 22.dp),
            ) {
                content()
                Box(Modifier.height(400.dp))
            }
        }
    }

    private fun track(n: Int, title: String, artist: String) = Track(
        id = MediaId.subsonic("t$n"),
        title = title,
        artist = artist,
        artistId = MediaId.subsonic("illit"),
        album = "I'LL LIKE YOU",
        albumId = MediaId.subsonic("a1"),
        coverArt = null,
        durationSec = 180,
        trackNumber = n,
        year = 2024,
        genre = null,
        userRating = null,
    )

    private companion object {
        val NoActions = SearchTileActions(
            onSong = {},
            onSongLongClick = null,
            onNote = { _, _ -> },
            onAlbum = { _, _ -> },
            onLedgerAlbum = {},
            onArtist = {},
            onPlaylist = {},
            onShowAll = {},
        )
    }
}
