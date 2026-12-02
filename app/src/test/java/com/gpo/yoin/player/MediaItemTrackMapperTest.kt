package com.gpo.yoin.player

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.gpo.yoin.data.model.AudioFormat
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.ReplayGain
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Round-trip and timeline-ordering unit tests for `MediaItemTrackMapper.kt`. */
@RunWith(RobolectricTestRunner::class)
class MediaItemTrackMapperTest {

    @Test
    fun should_roundTripAllTrackFieldsAndFlags_when_buildingSubsonicMediaItem() = runTest {
        val original = Track(
            id = MediaId.subsonic("t42"),
            title = "Midnight",
            artist = "Halcyon",
            artistId = MediaId.subsonic("ar1"),
            album = "Afterglow",
            albumId = MediaId.subsonic("al1"),
            coverArt = CoverRef.SourceRelative("cov-99"),
            durationSec = 245,
            trackNumber = 3,
            year = 2025,
            genre = "Electronic",
            userRating = 5,
            isStarred = true,
            extras = mapOf("subsonic.contentType" to "audio/flac", "subsonic.suffix" to "flac"),
            audioFormat = AudioFormat(
                codec = "FLAC",
                bitRateKbps = 980,
                bitDepth = 24,
                sampleRateHz = 96_000,
                channels = 2,
            ),
            replayGain = ReplayGain(trackGainDb = -4.5f, albumGainDb = -5.0f, trackPeak = 0.95f),
            discNumber = 2,
            contentRating = ContentRating.Explicit,
        )
        val source = mockk<MusicSource>(relaxed = true).also { src ->
            every { src.id } returns MediaId.PROVIDER_SUBSONIC
            every { src.resolveCoverUrl(CoverRef.SourceRelative("cov-99"), any()) } returns "https://srv/cov-99"
            every { src.playback() } returns object : MusicPlayback {
                override suspend fun handleFor(track: Track): PlaybackHandle =
                    PlaybackHandle.DirectStream("https://srv/stream/t42")
            }
        }

        val item = buildMediaItem(original, source, userQueued = true)
        val restored = item.toTrack()

        assertEquals(original, restored)
        assertEquals("https://srv/stream/t42", item.localConfiguration?.uri?.toString())
        assertEquals("audio/flac", item.localConfiguration?.mimeType)
        assertEquals("https://srv/cov-99", item.mediaMetadata.artworkUri?.toString())
        assertTrue(item.isUserQueued())
        assertNotEquals("i0", item.queueEntryId(0))
    }

    @Test
    fun should_omitStreamUriAndStoreCatalogId_when_buildingAppleMusicKitMediaItem() = runTest {
        val appleTrack = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440857701"),
            title = "Song",
            artist = "Artist",
            artistId = null,
            album = "Album",
            albumId = null,
            coverArt = CoverRef.Url("https://is1-ssl.mzstatic.com/art.jpg"),
            durationSec = 200,
            trackNumber = 1,
            year = 2024,
            genre = "Pop",
            userRating = null,
        )
        val source = mockk<MusicSource>(relaxed = true).also { src ->
            every { src.id } returns MediaId.PROVIDER_APPLE_MUSIC
            every { src.resolveCoverUrl(any(), any()) } returns "https://is1-ssl.mzstatic.com/art.jpg"
            every { src.playback() } returns object : MusicPlayback {
                override suspend fun handleFor(track: Track): PlaybackHandle =
                    PlaybackHandle.ExternalController(PlaybackHandle.ControllerType.APPLE_MUSIC_KIT, "cat-999")
            }
        }

        val item = buildMediaItem(appleTrack, source, userQueued = false)

        assertNull(item.localConfiguration)
        assertEquals("cat-999", item.mediaMetadata.extras?.getString(EXTRA_APPLE_MUSIC_CATALOG_ID))
        assertFalse(item.isUserQueued())
        assertEquals(appleTrack, item.toTrack())
    }

    @Test
    fun should_fallBackToLegacyContentTypeExtra_when_trackExtrasBundleIsAbsent() {
        val legacyItem = MediaItem.Builder()
            .setMediaId("legacy-raw-id")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Legacy")
                    .setExtras(Bundle().apply { putString("subsonic_content_type", "audio/mpeg") })
                    .build(),
            )
            .build()

        val restored = legacyItem.toTrack()

        assertEquals(MediaId.subsonic("legacy-raw-id"), restored.id)
        assertEquals(mapOf("subsonic.contentType" to "audio/mpeg"), restored.extras)
        assertEquals("i7", legacyItem.queueEntryId(7))
    }

    @Test
    fun should_returnSequentialAndShuffledUpcomingIndices_when_computingUpcomingOrder() {
        val timeline = object : Timeline() {
            override fun getWindowCount(): Int = 4
            override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window
            override fun getPeriodCount(): Int = 4
            override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period
            override fun getIndexOfPeriod(uid: Any): Int = 0
            override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex

            override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
                if (shuffleModeEnabled) {
                    return when (windowIndex) {
                        1 -> 3
                        3 -> 0
                        0 -> 2
                        else -> C.INDEX_UNSET
                    }
                }
                return if (windowIndex + 1 < windowCount) windowIndex + 1 else C.INDEX_UNSET
            }
        }

        assertEquals(listOf(2, 3), upcomingOrder(timeline, current = 1, shuffle = false))
        assertEquals(listOf(3, 0, 2), upcomingOrder(timeline, current = 1, shuffle = true))
        assertEquals(emptyList<Int>(), upcomingOrder(timeline, current = -1, shuffle = false))
        assertEquals(emptyList<Int>(), upcomingOrder(timeline, current = 4, shuffle = false))
    }

    @Test
    fun should_maskStreamCredentials_when_formattingTraceLabels() {
        val direct = PlaybackHandle.DirectStream("https://user:pass@music.example/rest/stream?id=1&t=secret")
        val external = PlaybackHandle.ExternalController(PlaybackHandle.ControllerType.SPOTIFY_APP_REMOTE, "id")

        assertTrue(direct.traceLabel().startsWith("stream "))
        assertFalse(direct.traceLabel().contains("secret"))
        assertEquals("controller SPOTIFY_APP_REMOTE", external.traceLabel())
    }
}
