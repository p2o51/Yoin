package com.gpo.yoin.wear

import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.shared.wear.WearOutputKind
import com.gpo.yoin.ui.settings.ProfileCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearSnapshotsTest {

    private fun track(provider: String = MediaId.PROVIDER_SUBSONIC, rawId: String = "tr-1") = Track(
        id = MediaId(provider, rawId),
        title = "Satellites",
        artist = "The Meridians",
        artistId = null,
        album = "Glass Orchard",
        albumId = null,
        coverArt = null,
        durationSec = 214,
        trackNumber = 1,
        year = null,
        genre = null,
        userRating = null,
    )

    private val output = PhoneAudio.Output(WearOutputKind.HEADPHONES, "Pixel Buds Pro")
    private val volume = PhoneAudio.Volume(9, 15)
    private val extras = TrackExtras(
        trackId = MediaId(MediaId.PROVIDER_SUBSONIC, "tr-1"),
        rating = 8.6f,
        favorite = true,
        canFavorite = true,
        seedArgb = 1,
        coverKey = "k",
    )

    private fun snapshot(
        state: PlaybackState,
        profileId: String? = "p1",
        positionMs: Long = 10_000,
        nowMs: Long = 1_000
    ) = WearSnapshots.nowPlaying(state, profileId, extras, output, volume, positionMs, nowMs)

    @Test
    fun should_publishNothingLoaded_when_noTrack() {
        val np = snapshot(PlaybackState())
        assertNull(np.trackId)
        assertEquals(15, np.maxVolume)
    }

    @Test
    fun should_carryRatingHeartAndOutput_when_aTrackPlays() {
        val np =
            snapshot(PlaybackState(currentTrack = track(), isPlaying = true, connectionPhase = ConnectionPhase.Ready))
        assertEquals("subsonic:tr-1", np.trackId)
        assertEquals("p1", np.profileId)
        assertTrue(np.playing)
        assertFalse(np.connecting)
        assertEquals(8.6f, np.rating)
        assertTrue(np.canRate)
        assertTrue(np.canFavorite)
        assertEquals(214_000L, np.durationMs)
        assertEquals("Pixel Buds Pro", np.outputName)
    }

    @Test
    fun should_showConnecting_and_notPlaying_when_onlyAPendingTrack() {
        val np =
            snapshot(
                PlaybackState(
                    pendingTrack = track(),
                    playWhenReady = true,
                    connectionPhase = ConnectionPhase.Connecting
                )
            )
        assertEquals("subsonic:tr-1", np.trackId)
        assertTrue(np.connecting)
        assertFalse(np.playing)
    }

    @Test
    fun should_rateSpotifyTracksStartedFromYoin_but_notTheUnknownPlaceholder() {
        val spotify =
            snapshot(
                PlaybackState(
                    currentTrack = track(MediaId.PROVIDER_SPOTIFY, "abc"),
                    connectionPhase = ConnectionPhase.Ready
                )
            )
        assertTrue(spotify.canRate)
        val unknown = snapshot(
            PlaybackState(
                currentTrack = track(MediaId.PROVIDER_SPOTIFY, WearSnapshots.REMOTE_UNKNOWN_TRACK_ID),
                connectionPhase = ConnectionPhase.Ready,
            ),
        )
        assertFalse(unknown.canRate)
        assertFalse(unknown.canFavorite)
        assertFalse(snapshot(PlaybackState(currentTrack = track()), profileId = null).canRate)
    }

    @Test
    fun should_dropThePreviousSongsExtras_when_theStateMovedOnFirst() {
        val next = PlaybackState(
            currentTrack = track(rawId = "tr-2"),
            isPlaying = true,
            connectionPhase = ConnectionPhase.Ready,
        )
        val np = snapshot(next, positionMs = 0)
        assertEquals("subsonic:tr-2", np.trackId)
        assertNull(np.rating)
        assertNull(np.coverKey)
        assertNull(np.seedArgb)
        assertFalse(np.canFavorite)
        assertEquals(0L, np.positionMs)
    }

    @Test
    fun should_publish_when_theNextSongStarts() {
        val state = PlaybackState(currentTrack = track(), isPlaying = true, connectionPhase = ConnectionPhase.Ready)
        val late = snapshot(state, positionMs = 190_000, nowMs = 0)
        val next = snapshot(state.copy(currentTrack = track(rawId = "tr-2")), positionMs = 0, nowMs = 500)
        assertTrue(WearSnapshots.shouldPublish(late, next))
    }

    @Test
    fun should_skipThePublish_when_onlyTheClockRanOn() {
        val state = PlaybackState(currentTrack = track(), isPlaying = true, connectionPhase = ConnectionPhase.Ready)
        val first = snapshot(state, positionMs = 10_000, nowMs = 0)
        val later = snapshot(state, positionMs = 15_000, nowMs = 5_000)
        assertFalse(WearSnapshots.shouldPublish(first, later))
        val seeked = snapshot(state, positionMs = 90_000, nowMs = 5_000)
        assertTrue(WearSnapshots.shouldPublish(first, seeked))
        val paused = snapshot(state.copy(isPlaying = false, playWhenReady = false), positionMs = 15_000, nowMs = 5_000)
        assertTrue(WearSnapshots.shouldPublish(first, paused))
        assertTrue(WearSnapshots.shouldPublish(null, first))
    }

    @Test
    fun should_sendTheNewestNotesAsPlainText_when_theSongHasNotes() {
        fun note(id: String, content: String, at: Long, position: Long? = null) = SongNote(
            id = id,
            profileId = "p1",
            trackId = "tr-1",
            content = content,
            createdAt = at,
            updatedAt = at,
            title = "Satellites",
            artist = "The Meridians",
            positionMs = position,
        )
        val notes = WearSnapshots.notes(
            listOf(
                note("a", "old", 1),
                note("b", "**bold** line", 5, position = 61_000),
                note("c", "   ", 9),
                note("d", "middle", 3),
                note("e", "older", 2),
            ),
        )
        assertEquals(listOf("bold line", "middle", "older"), notes.map { it.text })
        assertEquals(61_000L, notes.first().positionMs)
    }

    @Test
    fun should_listTheAccounts_withoutLocal_when_publishingProfiles() {
        val cards = listOf(
            ProfileCard(
                "p1",
                "Home server",
                "music.example.net",
                ProviderKind.SUBSONIC,
                isActive = true,
                title = "gpo"
            ),
            ProfileCard("p2", "Chen", null, ProviderKind.SPOTIFY, isActive = false, unavailableReason = "No Client ID"),
            ProfileCard("p3", "Files", null, ProviderKind.LOCAL, isActive = false),
        )
        val profiles = WearSnapshots.profiles(cards).items
        assertEquals(listOf("p1", "p2"), profiles.map { it.id })
        assertEquals("gpo", profiles[0].title)
        assertEquals("subsonic", profiles[0].provider)
        assertTrue(profiles[0].active)
        assertFalse(profiles[1].available)
        // Without a readable sign-in nothing is streamable on the watch.
        assertFalse(profiles[0].watchPlayable)
    }

    @Test
    fun should_markOnlySubsonicAccountsWatchPlayable_when_stampsAreGiven() {
        val cards = listOf(
            ProfileCard("p1", "Home", "h", ProviderKind.SUBSONIC, isActive = true, title = "gpo"),
            ProfileCard("p2", "Chen", null, ProviderKind.SPOTIFY, isActive = false),
        )
        val profiles = WearSnapshots.profiles(cards, mapOf("p1" to "stamp1", "p2" to "bogus")).items
        assertTrue(profiles[0].watchPlayable)
        assertEquals("stamp1", profiles[0].loginStamp)
        assertFalse(profiles[1].watchPlayable)
        assertEquals(null, profiles[1].loginStamp)
    }
}
