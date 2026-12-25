package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.detail.AlbumLinkPickerContent
import com.gpo.yoin.ui.detail.previewLinkPickerState
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.LyricsSearchProviderUi
import com.gpo.yoin.ui.nowplaying.LyricsSearchResultUi
import com.gpo.yoin.ui.nowplaying.LyricsSearchSheet
import com.gpo.yoin.ui.nowplaying.LyricsSearchState
import com.gpo.yoin.ui.nowplaying.PickerLikedKind
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerContent
import com.gpo.yoin.ui.nowplaying.PlaylistPickerRow
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import com.gpo.yoin.ui.nowplaying.SaveHandle
import com.gpo.yoin.ui.settings.backup.PlaylistRestoreSheet
import com.gpo.yoin.ui.settings.backup.RestoreReviewFixtures
import com.gpo.yoin.ui.settings.backup.RestoreSearchState
import com.gpo.yoin.ui.shareelsewhere.RepickContent
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereFixtures
import com.gpo.yoin.ui.shareelsewhere.SourceReference
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.SearchOtherAccountDemo
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of every place with a small search field, not a check: skipped unless YOIN_RENDER_OUT names a
 * folder. A phone 412dp wide, light, into `<YOIN_RENDER_OUT>/<place>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*SmallSearchFieldRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-xhdpi")
class SmallSearchFieldRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    // ── Lyrics ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun lyrics() = render("lyrics") { Lyrics(lyricsState(LyricsRows)) }

    @Test fun lyricsLoading() = render("lyrics-loading") { Lyrics(lyricsState(LyricsRows).copy(loading = true)) }

    @Test fun lyricsFailed() = render("lyrics-failed") {
        Lyrics(lyricsState(emptyList()).copy(errorMessage = UiText.Res(R.string.np_msg_couldnt_search), searchFailed = true))
    }

    @Test fun lyricsOneSourceFailed() = render("lyrics-one-source-failed") {
        val failed = LyricsSearchProviderUi("netease", errorMessage = UiText.Res(R.string.np_msg_couldnt_search))
        Lyrics(lyricsState(LyricsRows.take(1) + failed))
    }

    private fun lyricsState(rows: List<LyricsSearchProviderUi>) =
        LyricsSearchState(isOpen = true, query = "Harbour Lights Night Band", providers = rows)

    @Composable
    private fun Lyrics(state: LyricsSearchState) =
        LyricsSearchSheet(state = state, onQueryChange = {}, onSearch = {}, onSelect = {}, onDismiss = {})

    // ── Album link ──────────────────────────────────────────────────────────────────────────────────────

    @Test fun albumLink() = render("album-link") {
        Sheet { AlbumLinkPickerContent(previewLinkPickerState().copy(query = "Lover"), onQueryChange = {}, onPick = {}) }
    }

    // ── Add to playlist ─────────────────────────────────────────────────────────────────────────────────

    @Test fun playlistPicker() = render("playlist-picker") { PlaylistPicker() }

    @Test fun playlistPickerTyped() = render("playlist-picker-typed") { PlaylistPicker(query = "mix") }

    @Test fun playlistPickerScrolled() = render(
        "playlist-picker-scrolled",
        before = { rule.onNode(hasScrollToIndexAction()).performScrollToIndex(14) },
    ) { PlaylistPicker() }

    @Composable
    private fun PlaylistPicker(query: String = "") {
        val rows = PlaylistNames.mapIndexed { i, name ->
            val id = MediaId.spotify("pl$i")
            PlaylistPickerRow(id.toString(), id, name, 6 + i * 7, null, null, i, false)
        }
        Sheet(handle = false) {
            SaveHandle(onClick = {})
            PlaylistPickerContent(
                state = PlaylistPickerUiState(
                    targets = listOf(MediaId.spotify("t1")),
                    likedKind = PickerLikedKind.LikedSongs,
                    rows = rows.associateBy { it.key },
                    order = rows.map { it.key },
                    list = PlaylistPickerUiState.ListState.Ready,
                    query = query,
                    picks = PlaylistPicks(
                        holding = rows.associate { it.key to (it.libraryIndex == 1) },
                        likedInitial = true,
                    ),
                    canCreate = true,
                ),
                actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, {}),
            )
        }
    }

    // ── Share elsewhere ─────────────────────────────────────────────────────────────────────────────────

    @Test fun shareRepick() = render("share-repick") {
        val state = share()
        val service = state.slots.first { it.result is ServiceResult.Found }.service
        Repick(service, state)
    }

    @Test fun shareSource() = render("share-source") {
        val state = share()
        Sheet { SourceReference(state.subject, state.query, onSearch = {}, initiallyEditing = true) }
    }

    private fun share(): ShareElsewhereState = ShareElsewhereFixtures { null }.state(ShareElsewhereFixtures.Scenario.Track)

    @Composable
    private fun Repick(service: YoinMusicLinkService, state: ShareElsewhereState) = Sheet {
        RepickContent(service, state, onSearch = {}, onPick = {}, onRetry = {}, bottomPadding = 0.dp)
    }

    // ── Playlist restore ────────────────────────────────────────────────────────────────────────────────

    @Test fun playlistRestore() = render("playlist-restore") { Restore(loading = false) }

    @Test fun playlistRestoreLoading() = render("playlist-restore-loading") { Restore(loading = true) }

    @Composable
    private fun Restore(loading: Boolean) {
        val results = RestoreReviewFixtures.rows.filter { it.candidates.isNotEmpty() }.take(4)
            .map { it.candidates.first() }
        PlaylistRestoreSheet(
            state = RestoreReviewFixtures.review,
            backup = RestoreReviewFixtures.backup,
            targets = listOf(RestoreReviewFixtures.target),
            search = RestoreSearchState(position = 8, query = "color niwathegarden", results = results, loading = loading),
            onChooseTarget = {},
            onCheck = { _, _ -> },
            onChoose = { _, _ -> },
            onOpenSearch = { _, _ -> },
            onSearchQuery = {},
            onPick = {},
            onCloseSearch = {},
            onCreate = {},
            onChangeTarget = {},
            onDismiss = {},
        )
    }

    // ── The search tip ──────────────────────────────────────────────────────────────────────────────────

    @Test fun tipSearch() = render("tip-search", settleMs = 1_550) { SearchOtherAccountDemo(playing = true) }

    // ── Frame ───────────────────────────────────────────────────────────────────────────────────────────

    @Composable
    private fun Sheet(handle: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 48.dp)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .fillMaxWidth()
                    .padding(top = if (handle) 24.dp else 0.dp),
                horizontalAlignment = if (handle) Alignment.Start else Alignment.CenterHorizontally,
                content = content,
            )
        }
    }

    private fun render(place: String, settleMs: Long = 3_000, before: () -> Unit = {}, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { ProvidePreviewWindow(widthDp = 412, heightDp = 915) { content() } } }
        // Idle in between: a window of its own is laid out only then.
        repeat(5) {
            rule.mainClock.advanceTimeBy(settleMs / 5)
            rule.waitForIdle()
        }
        before()
        rule.mainClock.advanceTimeBy(500)
        val bitmap = captured()
        File(dir, "$place.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The page; a window of its own (the restore's search, the lyrics search) as that window draws itself. */
    private fun captured(): Bitmap {
        val decor = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
            ?: return rule.onRoot().captureToImage().asAndroidBitmap()
        return Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(Color.WHITE)
            rule.runOnUiThread { decor.draw(Canvas(bitmap)) }
        }
    }

    private companion object {
        val LyricsRows = listOf("qq", "netease").map { source ->
            LyricsSearchProviderUi(
                source,
                listOf("Harbour Lights", "Harbour Lights (Live)", "Harbour Lights, Pt. 2").mapIndexed { i, title ->
                    LyricsSearchResultUi(source, "$source$i", title, "Night Band")
                },
            )
        }

        val PlaylistNames = listOf(
            "Late drives", "Harbour at night", "Road Trip", "Rainy Sunday", "Daily Mix 1", "Daily Mix 2", "Slow mornings",
            "Focus", "Kitchen", "Summer 2026", "Running", "Old favourites", "Piano", "City pop", "Quiet mix", "Party", "New finds",
        )
    }
}
