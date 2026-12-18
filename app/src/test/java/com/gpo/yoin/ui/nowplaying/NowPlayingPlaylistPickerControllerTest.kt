package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.playlist.FakePlaylistBackend
import com.gpo.yoin.data.playlist.FakePlaylistBackend.Call
import com.gpo.yoin.shared.playlist.PlaylistPickerSort
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingPlaylistPickerControllerTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val song = MediaId.subsonic("t1")
    private val currentSongId = MutableStateFlow<MediaId?>(song)
    private var mutations = 0

    @After
    fun tearDown() {
        testScope.cancel()
    }

    private fun track(id: MediaId) = Track(
        id = id, title = "Song", artist = "Artist", artistId = null, album = null, albumId = null, coverArt = null,
        durationSec = null, trackNumber = null, year = null, genre = null, userRating = null,
    )

    private fun controller(
        backend: FakePlaylistBackend,
        sheetScope: CoroutineScope = testScope,
    ) = NowPlayingPlaylistPickerController(
        scope = sheetScope,
        writeScope = testScope,
        currentSongId = currentSongId,
        currentTrack = { track(song) },
        backend = backend,
        onPlaylistMutated = { mutations++ },
    )

    private fun key(raw: String, provider: String = MediaId.PROVIDER_SUBSONIC) = MediaId(provider, raw).toString()

    @Test
    fun should_putHeldPlaylistsInSavedIn_andSortTheRestNewestChangeFirst_when_opened() = runTest {
        val backend = FakePlaylistBackend()
        backend.playlist("old", "Old", songs = listOf("x"), updatedAt = "2026-01-01T00:00:00Z")
        backend.playlist("held", "Held", songs = listOf("t1"), updatedAt = "2026-06-01T00:00:00Z")
        backend.playlist("new", "New", songs = emptyList(), updatedAt = "2026-12-01T00:00:00Z")
        val controller = controller(backend)

        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()

        val state = controller.picker.value!!
        assertEquals(listOf(key("held")), state.sections.savedIn)
        assertEquals(listOf(key("new"), key("old")), state.sections.others)
        assertTrue(state.picks.isOn(key("held")))
        assertFalse(state.checking)
        assertEquals(PickerLikedKind.Favorites, state.likedKind)
        assertEquals("Song", state.songTitle)

        controller.setSort(PlaylistPickerSort.Alphabetical)
        assertEquals(listOf(key("held"), key("new"), key("old")), controller.picker.value!!.order)
    }

    @Test
    fun should_carryTheOpenersNote_underTheTitle_andDropIt_forTheNextSheet() = runTest {
        val backend = FakePlaylistBackend()
        backend.playlist("p", "P", songs = emptyList())
        val controller = controller(backend)
        val note = UiText.Plural(R.plurals.inbox_image_add_all_left_out, 1, listOf(1))

        controller.requestAddTracksToPlaylist(listOf(song, MediaId.subsonic("t2")), note = note)
        advanceUntilIdle()
        assertEquals(note, controller.picker.value!!.note)

        controller.commit()
        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()
        assertNull(controller.picker.value!!.note)
    }

    @Test
    fun should_sortSpotifyByNewestAddedSong_onceTheScanHasDatedThem() = runTest {
        val backend = FakePlaylistBackend(provider = MediaId.PROVIDER_SPOTIFY)
        val first = backend.playlist("first", "First in library", snapshot = "a")
        val second = backend.playlist("second", "Second", snapshot = "b")
        backend.addedAt[first.id] = "2025-01-01T00:00:00Z"
        backend.addedAt[second.id] = "2026-11-30T00:00:00Z"
        val controller = controller(backend)

        controller.requestAddTracksToPlaylist(listOf(MediaId.spotify("t1")))
        advanceUntilIdle()

        assertEquals(listOf(key("second", "spotify"), key("first", "spotify")), controller.picker.value!!.order)
    }

    @Test
    fun should_notMoveRows_when_theScanFinishesAfterTheUserStarted() = runTest {
        val backend = FakePlaylistBackend(provider = MediaId.PROVIDER_SPOTIFY)
        val first = backend.playlist("first", "First", snapshot = "a")
        val second = backend.playlist("second", "Second", snapshot = "b")
        backend.addedAt[second.id] = "2026-11-30T00:00:00Z"
        backend.readDelayMs = 1_000
        val controller = controller(backend)
        controller.requestAddTracksToPlaylist(listOf(MediaId.spotify("t1")))
        runCurrent() // the list is in, the scan still reading
        assertTrue(controller.picker.value!!.checking)
        controller.toggle(first.id.toString())
        advanceUntilIdle()

        assertEquals(listOf(first.id.toString(), second.id.toString()), controller.picker.value!!.order)
    }

    @Test
    fun should_useTheCachedAnswer_andNotReadAgain_when_snapshotsAreUnchanged() = runTest {
        val backend = FakePlaylistBackend(provider = MediaId.PROVIDER_SPOTIFY)
        backend.playlist("a", "A", songs = listOf("t1"), snapshot = "s1")
        val controller = controller(backend)
        controller.requestAddTracksToPlaylist(listOf(MediaId.spotify("t1")))
        advanceUntilIdle()
        controller.commit() // dismissed with nothing staged
        controller.requestAddTracksToPlaylist(listOf(MediaId.spotify("t1")))
        advanceUntilIdle()

        assertEquals(1, backend.contentReads.size)
        assertTrue(controller.picker.value!!.picks.isOn(key("a", "spotify")))
    }

    @Test
    fun should_applyAddsAndRemoves_when_dismissed_withOneSummaryAndUndo() = runTest {
        val backend = FakePlaylistBackend()
        val held = backend.playlist("held", "Held", songs = listOf("t1", "x"))
        val road = backend.playlist("road", "Road")
        val night = backend.playlist("night", "Night")
        val controller = controller(backend)
        val notices = mutableListOf<PlaylistNotice>()
        testScope.launch { controller.playlistNotices.collect { notices += it } }

        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()
        controller.toggle(held.id.toString())
        controller.toggle(road.id.toString())
        controller.toggle(night.id.toString())
        controller.toggle(night.id.toString()) // back: no change
        controller.commit() // a swipe down, the scrim or back
        advanceUntilIdle()

        assertNull(controller.picker.value)
        assertEquals(
            setOf(Call("remove", "held", listOf("t1")), Call("add", "road", listOf("t1"))),
            backend.calls.toSet(),
        )
        assertEquals(UiText.Plural(R.plurals.np_msg_updated_playlists, 2, listOf(2)), notices.single().text)
        assertEquals(1, mutations)

        // Undo puts both back.
        backend.calls.clear()
        notices.single().undo!!.invoke()
        advanceUntilIdle()
        assertEquals(
            setOf(Call("add", "held", listOf("t1")), Call("remove", "road", listOf("t1"))),
            backend.calls.toSet(),
        )
        assertEquals(UiText.Res(R.string.np_msg_playlist_undone), notices.last().text)
    }

    @Test
    fun should_closeSilently_when_dismissedWithNothingChanged() = runTest {
        val backend = FakePlaylistBackend()
        val road = backend.playlist("road", "Road")
        val controller = controller(backend)
        val notices = mutableListOf<PlaylistNotice>()
        testScope.launch { controller.playlistNotices.collect { notices += it } }
        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()
        controller.toggle(road.id.toString())
        controller.toggle(road.id.toString())
        controller.toggleLiked()
        controller.toggleLiked()
        controller.stageNewPlaylist("Fresh")
        controller.unstageNewPlaylist("Fresh")

        controller.commit()
        advanceUntilIdle()

        assertTrue(backend.calls.isEmpty())
        assertTrue(notices.isEmpty())
        assertEquals(0, mutations)
        assertNull(controller.picker.value)
    }

    @Test
    fun should_finishTheWrites_when_theSheetsWindowGoesAway() = runTest {
        val backend = FakePlaylistBackend()
        val road = backend.playlist("road", "Road")
        val sheetScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
        val controller = controller(backend, sheetScope)
        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()
        controller.toggle(road.id.toString())

        controller.commit()
        sheetScope.cancel() // the page closed right after the swipe
        advanceUntilIdle()

        assertEquals(listOf(Call("add", "road", listOf("t1"))), backend.calls)
    }

    @Test
    fun should_showTheIndicator_whileSavedInIsBeingRead() = runTest {
        val backend = FakePlaylistBackend()
        backend.playlist("road", "Road", updatedAt = "2026-12-01T00:00:00Z")
        backend.readDelayMs = 1_000
        val controller = controller(backend)

        controller.requestAddCurrentToPlaylist()
        runCurrent()
        assertTrue(controller.picker.value!!.checking)
        advanceUntilIdle()
        assertFalse(controller.picker.value!!.checking)

        // Reopened with every answer fresh: nothing to read, no indicator.
        controller.commit()
        controller.requestAddCurrentToPlaylist()
        runCurrent()
        assertFalse(controller.picker.value!!.checking)
    }

    @Test
    fun should_createTheNewPlaylistOnDismiss_andNameEachFailedPlaylist() = runTest {
        val backend = FakePlaylistBackend()
        val road = backend.playlist("road", "Road")
        val night = backend.playlist("night", "Night")
        backend.failAdd += setOf(road.id, night.id)
        val controller = controller(backend)
        val notices = mutableListOf<PlaylistNotice>()
        testScope.launch { controller.playlistNotices.collect { notices += it } }

        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()
        controller.stageNewPlaylist("  Fresh ")
        assertEquals(listOf("Fresh"), controller.picker.value!!.picks.creates)
        controller.toggle(road.id.toString())
        controller.toggle(night.id.toString())
        controller.commit()
        advanceUntilIdle()

        assertEquals(listOf("t1"), backend.songs[MediaId.subsonic("new-1")])
        assertEquals(2, notices.size)
        val failure = notices.last()
        assertNull(failure.undo)
        val text = failure.text as UiText.Res
        assertEquals(R.string.np_msg_couldnt_update_playlists, text.id)
        assertEquals(UiText.Res(R.string.np_msg_list_join, listOf("Road", "Night")), text.args.single())
        // Saved in no longer shows the failed adds.
        assertFalse(backend.membership.peek("profile-1", road)!!.contents.trackIds.contains("t1"))
    }

    @Test
    fun should_flipTheHeart_fromTheLikedRow() = runTest {
        val backend = FakePlaylistBackend()
        backend.liked.value = true
        val controller = controller(backend)
        val notices = mutableListOf<PlaylistNotice>()
        testScope.launch { controller.playlistNotices.collect { notices += it } }
        controller.requestAddCurrentToPlaylist()
        advanceUntilIdle()
        assertTrue(controller.picker.value!!.picks.likedOn)

        controller.toggleLiked()
        controller.commit()
        advanceUntilIdle()

        assertEquals(listOf(Call("unlike", "t1")), backend.calls)
        assertEquals(
            UiText.Res(R.string.np_msg_removed_from, listOf(UiText.Res(R.string.cmp_playlist_favorites))),
            notices.single().text,
        )
    }

    @Test
    fun should_showNoChecksOrLikedRow_when_addingSeveralSongs() = runTest {
        val backend = FakePlaylistBackend()
        backend.playlist("held", "Held", songs = listOf("t1"))
        val controller = controller(backend)

        controller.requestAddTracksToPlaylist(listOf(MediaId.subsonic("t1"), MediaId.subsonic("t2"), MediaId.subsonic("t1")))
        advanceUntilIdle()

        val state = controller.picker.value!!
        assertEquals(2, state.targets.size)
        assertFalse(state.single)
        assertNull(state.likedKind)
        assertFalse(state.picks.isOn(key("held")))
        assertNotNull(state.rows[key("held")])
    }
}
