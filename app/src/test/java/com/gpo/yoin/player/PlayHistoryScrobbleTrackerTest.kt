package com.gpo.yoin.player

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.player.scrobble.PendingScrobble
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Unit tests for [PlayHistoryScrobbleTracker] play-history deduplication and scrobble gating. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayHistoryScrobbleTrackerTest {

    private var providerId: String? = MediaId.PROVIDER_SUBSONIC
    private var profileId: String? = "prof-1"
    private var capabilities: Set<Capability> = setOf(Capability.PLAY_REPORTING)

    private val repository = mockk<YoinRepository>(relaxed = true).also {
        every { it.currentProviderId() } answers { providerId }
        every { it.currentProfileId() } answers { profileId }
        every { it.currentCapabilities() } answers { capabilities }
    }
    private val reporter = mockk<ScrobbleReporter>(relaxed = true)

    @Test
    fun should_buildScrobbleSnapshotWithRepeatCounter_when_localProviderSupportsPlayReporting() = runTest {
        val tracker = PlayHistoryScrobbleTracker(
            scope = backgroundScope,
            repository = repository,
            scrobbleReporter = reporter,
            activeBackend = { PlaybackBackend.LOCAL },
            isSpotifyContextSettled = { true },
            currentActivityContext = { ActivityContext.None },
        )
        val song = sampleTrack(MediaId.subsonic("s1"), durationSec = 210)
        val state = PlaybackState(
            currentTrack = song,
            isPlaying = true,
            position = 15_000L,
            duration = 0L,
            queue = listOf(song),
            currentIndex = 0,
            queueEntryIds = listOf("entry-abc"),
        )

        val first = tracker.scrobbleSnapshotOf(state)
        assertEquals(
            ScrobbleSnapshot(
                profileId = "prof-1",
                songId = "s1",
                playKey = "entry-abc#0",
                isPlaying = true,
                positionMs = 15_000L,
                durationMs = 210_000L,
            ),
            first,
        )

        tracker.onRepeatTransition()
        assertEquals("entry-abc#1", tracker.scrobbleSnapshotOf(state)?.playKey)
    }

    @Test
    fun should_omitScrobbleSnapshot_when_backendOrCapabilityDoesNotQualify() = runTest {
        var backend = PlaybackBackend.SPOTIFY_REMOTE
        val tracker = PlayHistoryScrobbleTracker(
            scope = backgroundScope,
            repository = repository,
            scrobbleReporter = reporter,
            activeBackend = { backend },
            isSpotifyContextSettled = { true },
            currentActivityContext = { ActivityContext.None },
        )
        val song = sampleTrack(MediaId.subsonic("s1"), durationSec = 180)
        val state = PlaybackState(currentTrack = song, isPlaying = true, currentIndex = 0)

        assertNull(tracker.scrobbleSnapshotOf(state))

        backend = PlaybackBackend.LOCAL
        capabilities = emptySet()
        assertNull(tracker.scrobbleSnapshotOf(state))

        capabilities = setOf(Capability.PLAY_REPORTING)
        providerId = MediaId.PROVIDER_APPLE_MUSIC
        assertNull(tracker.scrobbleSnapshotOf(state))
    }

    @Test
    fun should_recordPlayOncePerTrackAndDeferUnsettledSpotifyContext_when_publishingStates() = runTest {
        var backend = PlaybackBackend.SPOTIFY_REMOTE
        var settled = false
        val albumContext = ActivityContext.Album("spotify:al1", "Album")
        val tracker = PlayHistoryScrobbleTracker(
            scope = backgroundScope,
            repository = repository,
            scrobbleReporter = reporter,
            activeBackend = { backend },
            isSpotifyContextSettled = { settled },
            currentActivityContext = { albumContext },
        )
        val song = sampleTrack(MediaId.spotify("sp1"), durationSec = null)
        tracker.onQueueStart(listOf(song.copy(durationSec = 195)))
        val playing = PlaybackState(currentTrack = song, isPlaying = true, duration = 0L)

        // Unsettled Spotify context defers recording.
        tracker.recordPlayIfDue(playing)
        runCurrent()
        coVerify(exactly = 0) { repository.recordPlay(any(), any(), any(), any()) }

        // Once settled, records once with fallback duration from queue start; duplicate state is ignored.
        settled = true
        tracker.recordPlayIfDue(playing)
        tracker.recordPlayIfDue(playing)
        runCurrent()
        coVerify(exactly = 1) { repository.recordPlay(song, 195_000L, 0f, albumContext) }

        // Paused state never records a new track.
        backend = PlaybackBackend.LOCAL
        val second = sampleTrack(MediaId.subsonic("s2"), durationSec = 120)
        tracker.recordPlayIfDue(PlaybackState(currentTrack = second, isPlaying = false))
        runCurrent()
        coVerify(exactly = 0) { repository.recordPlay(second, any(), any(), any()) }
    }

    @Test
    fun should_neverRecordOrScrobble_when_aTemporaryInboxTrackPlays() = runTest {
        val tracker = PlayHistoryScrobbleTracker(
            scope = backgroundScope,
            repository = repository,
            scrobbleReporter = reporter,
            activeBackend = { PlaybackBackend.LOCAL },
            isSpotifyContextSettled = { true },
            currentActivityContext = { ActivityContext.None },
        )
        // An Inbox entry's own audio (a friend's Navidrome share), mixed into a Subsonic queue.
        val temporary = sampleTrack(MediaId(MediaId.PROVIDER_INBOX, "e1:0"), durationSec = 200).copy(
            extras = mapOf(Track.EXTRA_INBOX_STREAM to "https://music.example.com/share/s/tok", Track.EXTRA_INBOX_ENTRY to "e1"),
        )
        // Even with the provider looking like the active one, a temporary track is never history or a scrobble.
        providerId = MediaId.PROVIDER_INBOX
        val playing = PlaybackState(currentTrack = temporary, isPlaying = true, duration = 200_000L, currentIndex = 0)

        tracker.recordPlayIfDue(playing)
        tracker.onPlaybackStatePublished(playing)
        runCurrent()

        coVerify(exactly = 0) { repository.recordPlay(any(), any(), any(), any()) }
        assertNull(tracker.scrobbleSnapshotOf(playing))

        // The next song, an account's own, records as ever.
        providerId = MediaId.PROVIDER_SUBSONIC
        val own = sampleTrack(MediaId.subsonic("s9"), durationSec = 100)
        tracker.recordPlayIfDue(PlaybackState(currentTrack = own, isPlaying = true, duration = 100_000L))
        runCurrent()
        coVerify(exactly = 1) { repository.recordPlay(own, 100_000L, 0f, ActivityContext.None) }
    }

    @Test
    fun should_isolateRepositoryErrorsAndForwardScrobbleHelpers_when_recordingAndStopping() = runTest {
        coEvery { repository.recordPlay(any(), any(), any(), any()) } throws IllegalStateException("db locked")
        val tracker = PlayHistoryScrobbleTracker(
            scope = backgroundScope,
            repository = repository,
            scrobbleReporter = reporter,
            activeBackend = { PlaybackBackend.LOCAL },
            isSpotifyContextSettled = { true },
            currentActivityContext = { ActivityContext.None },
        )
        val song = sampleTrack(MediaId.subsonic("s1"), durationSec = 180)

        tracker.onPlaybackStatePublished(PlaybackState(currentTrack = song, isPlaying = true, duration = 180_000L))
        runCurrent()

        tracker.endScrobbleSession()
        verify { reporter.onState(null) }

        tracker.reportPlayedElsewhere("prof-1", "s9", 123_456L)
        verify { reporter.submitPlayedElsewhere(PendingScrobble("prof-1", "s9", 123_456L)) }
    }

    private fun sampleTrack(id: MediaId, durationSec: Int?) = Track(
        id = id,
        title = "Title",
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = durationSec,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
    )
}
