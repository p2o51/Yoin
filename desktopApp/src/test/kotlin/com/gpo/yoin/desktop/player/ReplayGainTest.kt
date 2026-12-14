package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.shared.data.model.SongAudio
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Mac 0.8 WP15: Settings › Volume leveling picks a song's ReplayGain as Android does (app/.../player/ReplayGainTest's
 * vectors: track / album / album-from-track, the +4 dB pre-amp, the peak guard, untagged and Off as they are), the
 * server's "no tag" zeros read as absent, the Mac's AVAudioMix limit (≤ full scale), and the player hands the table
 * to the Swift side per song id — at load, for songs added, and at once when the setting changes; the setting is kept.
 */
class ReplayGainTest {
    private val flac = TrackReplayGain(trackGainDb = -9.6f, trackPeak = 0.9886f)
    private val butterfly = TrackReplayGain(trackGainDb = 1.0f, trackPeak = 0.335f)
    private val albumTagged = TrackReplayGain(trackGainDb = -3f, albumGainDb = -5f, trackPeak = 0.5f, albumPeak = 0.6f)

    private fun db(linear: Float) = ReplayGainRules.linearToDb(linear)

    @Test
    fun should_pickTheValueAsAndroid_withThePreampAndThePeakGuard() {
        val track = ReplayGainRules.applied(albumTagged, ReplayGainMode.TRACK, preampDb = 0f)
        assertEquals(-3f, track.db, 1e-4f)
        assertEquals(ReplayGainSource.TRACK, track.source)
        assertEquals(-5f, ReplayGainRules.applied(albumTagged, ReplayGainMode.ALBUM, 0f).db, 1e-4f)
        val fallback = ReplayGainRules.applied(flac, ReplayGainMode.ALBUM, 0f)
        assertEquals(-9.6f, fallback.db, 1e-4f)
        assertEquals(ReplayGainSource.ALBUM_FROM_TRACK, fallback.source)
        // The default pre-amp: +4 dB.
        assertEquals(-5.6f, ReplayGainRules.applied(flac, ReplayGainMode.TRACK).db, 1e-4f)
        // +12 dB on a 0.335 peak would clip: held so the peak lands at 1.0.
        val loud = ReplayGainRules.applied(butterfly, ReplayGainMode.TRACK, preampDb = 11f)
        assertTrue(loud.peakLimited)
        assertEquals(1f, loud.linear * 0.335f, 1e-5f)
        assertEquals(db(1f / 0.335f), loud.db, 1e-4f)
        // Album gain limited by the track's own peak.
        val album = ReplayGainRules.applied(TrackReplayGain(albumGainDb = 6f, trackPeak = 0.9f, albumPeak = 0.99f), ReplayGainMode.ALBUM, 0f)
        assertTrue(album.peakLimited)
        assertEquals(1f / 0.9f, album.linear, 1e-5f)
    }

    @Test
    fun should_leaveTheSongAsItIs_whenOffOrUntagged() {
        assertEquals(AppliedReplayGain.Unity, ReplayGainRules.applied(flac, ReplayGainMode.OFF))
        assertEquals(AppliedReplayGain.Unity, ReplayGainRules.applied(null, ReplayGainMode.ALBUM))
        assertEquals(AppliedReplayGain.Unity, ReplayGainRules.applied(TrackReplayGain(albumGainDb = -6f), ReplayGainMode.TRACK))
        assertEquals(ReplayGainMode.ALBUM, ReplayGainMode.DEFAULT, "By album, as Android and iOS")
        assertEquals(4f, ReplayGainRules.PREAMP_DB)
    }

    @Test
    fun should_readTheServersZerosAsNoTag() {
        // A server that always sends the object: 0 dB with no peak is no tag.
        assertNull(TrackReplayGain.of(0f, 0f, 0f, 0f))
        assertEquals(TrackReplayGain(trackGainDb = 0f, trackPeak = 0.8f), TrackReplayGain.of(0f, 0f, 0.8f, 0f))
        assertEquals(
            TrackReplayGain(trackGainDb = -7.5f, albumGainDb = -8.25f, trackPeak = 0.98f, albumPeak = 0.99f),
            TrackReplayGain.of(SongAudio(-7.5, -8.25, 0.98, 0.99, 44_100, 16, 2)),
        )
        assertNull(TrackReplayGain.of(SongAudio(null, null, null, null, 44_100, 16, 2)), "format facts only")
    }

    @Test
    fun should_capAtFullScaleOnTheMac_andListOnlyLeveledSubsonicSongs() {
        // +1 dB + 4 dB = ×1.78 on Android; the Mac's AVAudioMix plays it at full scale.
        assertEquals(1f, ReplayGainRules.applied(butterfly, ReplayGainMode.TRACK).macVolume)
        val queue = listOf(
            song("a", flac), song("b", butterfly), song("c", null),
            DesktopTrack("am1", DesktopSource.APPLE_MUSIC, "Apple", "x"),
        )
        val table = ReplayGainRules.table(queue, ReplayGainMode.TRACK)
        assertEquals(setOf("a"), table.keys, "boosted, untagged and Apple Music songs have no mix")
        assertEquals(ReplayGainRules.dbToLinear(-5.6f), table.getValue("a"), 1e-5f)
        assertEquals(emptyMap(), ReplayGainRules.table(queue, ReplayGainMode.OFF))
    }

    private fun song(id: String, gain: TrackReplayGain?) = DesktopTrack(
        id, DesktopSource.SUBSONIC, "Song $id", "Artist", "Album", null, 200_000L,
        streamUrl = "http://nd/rest/stream?id=$id&t=tok&s=salt", suffix = "flac", replayGain = gain,
    )

    @Test
    fun should_handTheTableToTheSwiftPlayer_atLoadForAddedSongsAndWhenTheSettingChanges() {
        val native = FakeMacPlayerNative()
        val player = MacDesktopPlayer(native)
        player.setReplayGainMode(ReplayGainMode.ALBUM)
        assertEquals(listOf(emptyMap()), native.gains, "an empty queue: nothing leveled")
        player.play(listOf(song("a", flac), song("b", albumTagged)))
        // Before the queue reaches the engine, so each item is made with its gain.
        val atLoad = native.gains.last()
        assertEquals(setOf("a", "b"), atLoad.keys)
        assertEquals(ReplayGainRules.dbToLinear(-1f), atLoad.getValue("b"), 1e-5f, "album −5 dB + 4 dB")
        player.addToQueue(listOf(song("c", TrackReplayGain(trackGainDb = -12f, trackPeak = 1f))))
        assertEquals(setOf("a", "b", "c"), native.gains.last().keys)
        // By track: the playing song follows at once.
        player.setReplayGainMode(ReplayGainMode.TRACK)
        assertFalse("b" in native.gains.last(), "track −3 dB + 4 dB = +1 dB: full scale, no mix")
        assertEquals(ReplayGainRules.dbToLinear(-5.6f), native.gains.last().getValue("a"), 1e-5f)
        player.setReplayGainMode(ReplayGainMode.OFF)
        assertEquals(emptyMap(), native.gains.last())
        val sent = native.gains.size
        player.setReplayGainMode(ReplayGainMode.OFF)
        assertEquals(sent, native.gains.size, "an unchanged table isn't sent again")
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    @Test
    fun should_keepTheSetting_andApplyItAtLaunch() {
        val store = LocalStore(null).also { s -> s.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome", "http://127.0.0.1:1", "demo"))) } }
        assertEquals("album", store.data.value.settings.volumeLeveling, "By album by default")
        val native = FakeMacPlayerNative()
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, MacDesktopPlayer(native))
        assertEquals(ReplayGainMode.ALBUM, app.volumeLeveling)
        app.setVolumeLeveling(ReplayGainMode.TRACK)
        assertEquals("track", store.data.value.settings.volumeLeveling)
        // A new launch over the same store starts By track.
        val native2 = FakeMacPlayerNative()
        val again = YoinApp(store, InMemorySecretStore(), NoTokens, MacDesktopPlayer(native2))
        assertEquals(ReplayGainMode.TRACK, again.volumeLeveling)
        again.player.play(listOf(song("b", albumTagged)))
        assertTrue(native2.gains.isEmpty() || "b" !in native2.gains.last(), "track −3 + 4 = +1 dB: full scale, no mix")
        again.player.play(listOf(song("a", flac)))
        assertEquals(ReplayGainRules.dbToLinear(-5.6f), native2.gains.last().getValue("a"), 1e-5f)
    }
}
