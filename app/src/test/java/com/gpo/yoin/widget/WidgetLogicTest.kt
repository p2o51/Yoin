package com.gpo.yoin.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The widgets' pure rules: size buckets, where Continue playing resumes, what it shows, the small layouts. */
class WidgetLogicTest {

    private fun track(id: String, provider: String = MediaId.PROVIDER_SUBSONIC, album: String? = "Titanic Rising", seconds: Int? = 240) =
        Track(
            id = MediaId(provider, id),
            title = "Song $id",
            artist = "Weyes Blood",
            artistId = null,
            album = album,
            albumId = null,
            coverArt = null,
            durationSec = seconds,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )

    private fun point(trackId: String, index: Int, positionMs: Long, kind: WidgetResumePoint.Kind = WidgetResumePoint.Kind.Album) =
        WidgetResumePoint(
            profileId = "p1",
            provider = MediaId.PROVIDER_SUBSONIC,
            context = kind,
            contextId = "album-1",
            contextName = if (kind == WidgetResumePoint.Kind.Playlist) "Slow at Night" else "Titanic Rising",
            trackId = MediaId(MediaId.PROVIDER_SUBSONIC, trackId).toString(),
            trackTitle = "Song $trackId",
            artistName = "Weyes Blood",
            albumName = "Titanic Rising",
            trackIndex = index,
            positionMs = positionMs,
        )

    // ── size buckets ─────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_pickTheOwnersSizes_when_givenLauncherCells() {
        assertEquals(WidgetSizeClass.StripCompact, widgetSizeClass(DpSize(180.dp, 92.dp)))
        assertEquals(WidgetSizeClass.Strip, widgetSizeClass(DpSize(368.dp, 92.dp)))
        assertEquals(WidgetSizeClass.Square, widgetSizeClass(DpSize(180.dp, 192.dp)))
        assertEquals(WidgetSizeClass.Wide, widgetSizeClass(DpSize(368.dp, 192.dp)))
        assertEquals(WidgetSizeClass.Large, widgetSizeClass(DpSize(368.dp, 392.dp)))
    }

    @Test
    fun should_keepTheNearerLayout_when_sizeFallsBetweenCells() {
        assertEquals(WidgetSizeClass.Strip, widgetSizeClass(DpSize(260.dp, 120.dp)))
        assertEquals(WidgetSizeClass.Square, widgetSizeClass(DpSize(250.dp, 250.dp)))
        assertEquals(WidgetSizeClass.Wide, widgetSizeClass(DpSize(470.dp, 200.dp)))
        assertEquals(WidgetSizeClass.Large, widgetSizeClass(DpSize(300.dp, 300.dp)))
    }

    // ── resume ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_resumeAtTheSongAndSpot_when_theQueueStillHoldsIt() {
        val tracks = listOf(track("a"), track("b"), track("c"))
        assertEquals(WidgetResumeStart(1, 61_000L), widgetResumeStart(point("b", index = 1, positionMs = 61_000L), tracks))
    }

    @Test
    fun should_findTheSongById_when_thePlaylistMovedIt() {
        val tracks = listOf(track("c"), track("a"), track("b"))
        assertEquals(WidgetResumeStart(2, 5_000L), widgetResumeStart(point("b", index = 1, positionMs = 5_000L), tracks))
    }

    @Test
    fun should_playTheNextSong_when_stoppedAtTheVeryEnd() {
        val tracks = listOf(track("a", seconds = 200), track("b"))
        assertEquals(WidgetResumeStart(1, 0L), widgetResumeStart(point("a", index = 0, positionMs = 198_000L), tracks))
    }

    @Test
    fun should_restartTheLastSong_when_stoppedAtTheEndOfTheLast() {
        val tracks = listOf(track("a"), track("b", seconds = 200))
        assertEquals(WidgetResumeStart(1, 0L), widgetResumeStart(point("b", index = 1, positionMs = 199_500L), tracks))
    }

    @Test
    fun should_startItsOldPlaceFromTheTop_when_theSongIsGone() {
        val tracks = listOf(track("a"), track("c"))
        assertEquals(WidgetResumeStart(1, 0L), widgetResumeStart(point("b", index = 4, positionMs = 30_000L), tracks))
        assertNull(widgetResumeStart(point("b", index = 0, positionMs = 0L), emptyList()))
    }

    @Test
    fun should_keepThePlayingContext_when_savingAPoint() {
        val context = ActivityContext.Playlist(playlistId = "subsonic:pl-9", playlistName = "Slow at Night")
        val saved = WidgetResumePoint.of("p1", track("b"), trackIndex = 3, positionMs = 12_000L, durationMs = 240_000L, activityContext = context, now = 1L)
        assertEquals(WidgetResumePoint.Kind.Playlist, saved.context)
        assertEquals(context, saved.activityContext())
        assertTrue(saved.isMidway)
        assertFalse(saved.copy(trackIndex = 0, positionMs = 1_000L).isMidway)
    }

    // ── what Continue playing shows ──────────────────────────────────────────────────────────────────

    private val from = { name: String -> "从「$name」继续播放" }

    private fun item(id: String, entity: WidgetEntity) =
        PlayItem(entity, MediaId(MediaId.PROVIDER_SUBSONIC, id), "Title $id", "Artist", "cover://$id")

    @Test
    fun should_showTheSongAndWhereItPlaysFrom_when_stopped() {
        val ui = ContinuePlayingData.build(from, live = null, point = point("b", 1, 30_000L), recents = emptyList()) { "cover://$it" }!!
        assertEquals(ContinuePlayingMode.Resume, ui.mode)
        assertEquals("Song b", ui.lead.title)
        assertEquals("从「Titanic Rising」继续播放", ui.lead.subtitle)
        assertEquals(ContinuePlayingPlay.Resume, ui.play)
        assertFalse(ui.hasNext)
    }

    @Test
    fun should_showTheAlbumOnSmallSizes_when_stoppedInAPlaylist() {
        val recents = listOf(item("album-1", WidgetEntity.PLAYLIST), item("x", WidgetEntity.ALBUM))
        val ui = ContinuePlayingData.build(from, null, point("b", 1, 30_000L, WidgetResumePoint.Kind.Playlist), recents) { "cover://$it" }!!
        assertEquals(WidgetEntity.PLAYLIST, ui.lead.entity)
        assertEquals("从「Slow at Night」继续播放", ui.lead.subtitle)
        assertEquals(WidgetEntity.ALBUM, ui.albumLead.entity)
        assertEquals("从「Titanic Rising」继续播放", ui.albumLead.subtitle)
        // The playlist is the lead: it is not repeated among the recents.
        assertEquals(listOf("x"), ui.recents.map { it.id.rawId })
    }

    @Test
    fun should_offerPauseAndNextInTheBackground_when_aLocalSongPlays() {
        val state = PlaybackState(currentTrack = track("b"), isPlaying = true, connectionPhase = ConnectionPhase.Ready)
        val live = WidgetLiveTrack.of(state, ActivityContext.None)!!
        val ui = ContinuePlayingData.build(from, live, point = null, recents = emptyList()) { null }!!
        assertEquals(ContinuePlayingMode.Playing, ui.mode)
        assertTrue(ui.hasNext)
        assertEquals(ContinuePlayingPlay.Transport(inBackground = true), ui.play)
        assertEquals("Titanic Rising · Weyes Blood", ui.lead.subtitle)
    }

    @Test
    fun should_dropAppleMusicsKindSuffix_when_namingTheAlbum() {
        val apple = MediaId.PROVIDER_APPLE_MUSIC
        val state = PlaybackState(currentTrack = track("a", apple, album = "Andromeda - Single"), isPlaying = true, connectionPhase = ConnectionPhase.Ready)
        val live = ContinuePlayingData.build(from, WidgetLiveTrack.of(state, ActivityContext.None), null, emptyList()) { null }!!
        assertEquals("Andromeda · Weyes Blood", live.lead.subtitle)

        val stopped = point("a", 1, 30_000L).copy(
            provider = apple,
            contextName = "Andromeda - EP",
            albumName = "Andromeda - EP",
            trackTitle = null,
        )
        assertEquals("Andromeda", stopped.displayTitle)
        val ui = ContinuePlayingData.build(from, null, stopped, emptyList()) { null }!!
        assertEquals("从「Andromeda」继续播放", ui.lead.subtitle)

        // Another service's album may really end in " - EP": kept.
        assertEquals("Live - EP", point("b", 0, 0L).copy(context = WidgetResumePoint.Kind.None, albumName = "Live - EP", trackTitle = null).displayTitle)
    }

    @Test
    fun should_routeThroughTheHostActivity_when_spotifyPlays() {
        val state = PlaybackState(currentTrack = track("s", MediaId.PROVIDER_SPOTIFY), isPlaying = false, connectionPhase = ConnectionPhase.Ready)
        val ui = ContinuePlayingData.build(from, WidgetLiveTrack.of(state, ActivityContext.None), null, emptyList()) { null }!!
        assertEquals(ContinuePlayingMode.Paused, ui.mode)
        assertEquals(ContinuePlayingPlay.Transport(inBackground = false), ui.play)
    }

    @Test
    fun should_notTreatAConnectingPlayerAsLive() {
        val state = PlaybackState(pendingTrack = track("b"), connectionPhase = ConnectionPhase.Connecting)
        assertNull(WidgetLiveTrack.of(state, ActivityContext.None))
    }

    @Test
    fun should_preferTheLatestAlbum_when_thereIsNoResumePointYet() {
        val recents = listOf(item("pl", WidgetEntity.PLAYLIST), item("al", WidgetEntity.ALBUM), item("ar", WidgetEntity.ARTIST))
        val ui = ContinuePlayingData.build(from, null, null, recents) { null }!!
        assertEquals("Title al", ui.lead.title)
        assertEquals(ContinuePlayingPlay.Item(recents[1]), ui.play)
        assertNull(ContinuePlayingData.build(from, null, null, listOf(item("ar", WidgetEntity.ARTIST))) { null })
    }

    // ── the owner's small layouts ────────────────────────────────────────────────────────────────────

    @Test
    fun should_makeThePillJustOverHalfTheBacking_when_laidOut1x2() {
        val layout = ContinuePlayingSmallLayout.oneByTwo(180f, 92f, 3f)
        val ratio = layout.pill.h / layout.backing.h
        assertTrue("pill/backing = $ratio", ratio in 0.5f..0.56f)
        assertTrue(layout.cover.intersects(layout.backing))
        assertTrue(layout.cover.y < layout.backing.y)
        assertInside(layout.cover, 180f, 92f)
        assertInside(layout.pill, 180f, 92f)
    }

    @Test
    fun should_putThePillOverTheCoversCorner_when_laidOut2x2() {
        val layout = ContinuePlayingSmallLayout.square(180f, 192f, 3f)
        assertTrue(layout.pill.intersects(layout.cover))
        assertTrue(layout.pill.right > layout.cover.right)
        assertTrue(layout.backing.x < layout.cover.x && layout.backing.bottom > layout.cover.bottom)
        assertInside(layout.backing, 180f, 192f)
        assertInside(layout.pill, 180f, 192f)
    }

    @Test
    fun should_keepTheWordsClearOfThePill_when_laidOut1x4() {
        val layout = ContinuePlayingSmallLayout.strip(368f, 92f, 3f)
        val text = layout.text!!
        assertFalse(text.intersects(layout.pill))
        assertTrue(text.x > layout.cover.right)
        assertEquals(368f - 3f, layout.pill.right, 0.01f)
        assertEquals(92f - 3f, layout.pill.bottom, 0.01f)
        assertTrue(layout.pill.right > layout.backing.right)
    }

    private fun assertInside(rect: WidgetRect, width: Float, height: Float) {
        assertTrue("$rect", rect.x >= -0.01f && rect.y >= -0.01f && rect.right <= width + 0.01f && rect.bottom <= height + 0.01f)
    }

    // ── previews ─────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_publishPreviewsAtMostHourly() {
        val hour = 60 * 60 * 1000L
        assertTrue(WidgetPreviews.due(0L, 10L))
        assertFalse(WidgetPreviews.due(1_000L, 1_000L + hour - 1))
        assertTrue(WidgetPreviews.due(1_000L, 1_000L + hour))
        assertTrue(WidgetPreviews.due(5_000L, 1_000L))
        assertFalse(WidgetPreviews.due(1_000L, 2_000L))
        // Another drawing, language or theme: at once.
        assertTrue(WidgetPreviews.due(1_000L, 2_000L, changed = true))
    }

    @Test
    fun should_composePickerPreviewsAtTheirDefaultSpansLayout_when_thePickerShowsThem() {
        // RemoteViews takes at most 16 sizes.
        assertTrue(WidgetPreviewSizes.Strip.size <= 16)
        assertTrue(WidgetPreviewSizes.Square.size <= 16)
        // Continue playing's 4×1 preview is the strip at every size the picker may pick.
        WidgetPreviewSizes.Strip.forEach { assertEquals("$it", WidgetSizeClass.Strip, widgetSizeClass(it)) }
        // Memories' 2×2: the square up to the width a 2×2 cell has, the 4×2 / 4×4 layouts past it.
        val squares = WidgetPreviewSizes.Square.filter { it.width == it.height && it.width.value < WIDGET_SQUARE_MAX_WIDTH_DP }
        assertTrue(squares.size >= 8)
        squares.forEach { assertEquals("$it", WidgetSizeClass.Square, widgetSizeClass(it)) }
        // A Pixel phone's 2×2 frame gets a square within a step (~7%) of its shorter side.
        val frame = DpSize(198.dp, 220.dp)
        val best = WidgetPreviewSizes.Square.filter { it.width <= frame.width && it.height <= frame.height }
            .minBy { (frame.width - it.width).value.let { d -> d * d } + (frame.height - it.height).value.let { d -> d * d } }
        assertTrue("$best", best.width.value >= 198f * 0.93f)
    }
}
