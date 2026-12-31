package com.gpo.yoin.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.PositionHolder
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.FakeExtractorOutput
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.source.plex.PlexMusicSource
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.plex.PlexUrls
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import com.gpo.yoin.testutil.FakePlexServer.Companion.rawId
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A Plex song while its server, file, network or the listener changes under it. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlexPlaybackAdversarialTest {
    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val credentials = server.credentials()
    private val sessions = PlexSessions(server.http, scope, { credentials.takeIf { _ -> it == "p1" } }, { _, _ -> }, {})
    private var unmetered = true
    private val streams = PlexSongStreams(
        sessions,
        { StreamQualitySettings(wifi = StreamQuality.Original, mobile = StreamQuality.Kbps128) },
        { unmetered },
        { AudioOutputKind.Wired },
    )
    private val song = PlexUrls.song("p1", PlexItemId(SERVER_ID, "301", null), 912, server.songBytes.size.toLong(), 240_000)
    private lateinit var database: StandaloneDatabaseProvider
    private lateinit var cache: SimpleCache

    @Before
    fun setUp() {
        database = StandaloneDatabaseProvider(context)
        cache = SimpleCache(temp.newFolder(), NoOpCacheEvictor(), database)
        askOnceBefore()
    }

    /**
     * The app gives an address at home three seconds. The first request of all loads everything that makes requests,
     * which takes longer on a slow machine: sessions of their own make it here, and again until it is answered.
     */
    private fun askOnceBefore() = runBlocking {
        suspend fun answered() = try {
            PlexSessions(server.http, scope, { credentials }, { _, _ -> }, {}).of("p1")!!.client()
            true
        } catch (_: PlexException) {
            false
        }
        withTimeout(HANGS_MS) { while (!answered()) Unit }
        server.requests.clear()
    }

    @After
    fun tearDown() {
        cache.release()
        database.close()
        scope.cancel()
        server.close()
    }

    private fun source() = PlexSongDataSource(streams, cache, OkHttpDataSource.Factory(server.http.media))

    private fun spec(position: Long = 0, uri: String = song) = DataSpec.Builder().setUri(Uri.parse(uri)).setPosition(position).build()

    private fun read(position: Long = 0): ByteArray {
        val source = source()
        return try {
            source.open(spec(position))
            DataSourceUtil.readToEnd(source)
        } finally {
            source.close()
        }
    }

    private fun playTheFirst(bytes: Int) {
        val source = source()
        source.open(spec())
        DataSourceUtil.readExactly(source, bytes)
        source.close()
    }

    /** The file at [path] is [all]; a decision names it. */
    private fun theFileIs(path: String, all: ByteArray) {
        server.instead = { seen ->
            when {
                seen.path == path -> ranged(all, seen.range)
                seen.path.startsWith("/library/parts/") -> MockResponse().setResponseCode(404)
                seen.path.endsWith("/decision") -> MockResponse().setBody(
                    """{"MediaContainer":{"generalDecisionCode":1000,"directPlayDecisionCode":1000,"Metadata":[{"ratingKey":"301",
                        "Media":[{"Part":[{"key":"$path","decision":"directplay"}]}]}]}}""",
                )
                else -> null
            }
        }
    }

    private fun ranged(all: ByteArray, range: String?): MockResponse {
        if (range == null) return MockResponse().setBody(Buffer().write(all))
        val from = range.removePrefix("bytes=").substringBefore('-').toInt()
        if (from >= all.size) return MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */${all.size}")
        val until = range.substringAfter('-').toIntOrNull()?.plus(1)?.coerceAtMost(all.size) ?: all.size
        return MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $from-${until - 1}/${all.size}")
            .setBody(Buffer().write(all, from, until - from))
    }

    // ----------------------------------------------------------- the file changes

    @Test
    fun should_findTheFileAgain_when_itMovedOnTheServerMidSong() {
        read(position = 39_000)
        // Tagged again: Plex gives the part a new address and no longer knows the old one.
        theFileIs("/library/parts/7/2/file.flac", server.songBytes)

        val tries = List(3) { runCatching { read() }.exceptionOrNull()?.javaClass?.simpleName }

        assertEquals("still the dead address after three tries: $tries", null, tries.last())
    }

    @Test
    fun should_notJoinHalvesOfTwoFiles_when_itIsReplacedMidSong() {
        playTheFirst(20_000)
        streams.retainOnly(emptySet())
        val replaced = ByteArray(41_000) { 99 }
        theFileIs("/library/parts/7/2/file.flac", replaced)

        val played = runCatching { read() }.getOrNull()

        assertTrue(
            "half of each file",
            played == null || played.contentEquals(server.songBytes) || played.contentEquals(replaced),
        )
    }

    @Test
    fun should_notKeepTheJoinedHalves_when_theSongIsPlayedAgainLater() {
        playTheFirst(20_000)
        streams.retainOnly(emptySet())
        theFileIs("/library/parts/7/2/file.flac", ByteArray(41_000) { 99 })
        runCatching { read() }
        streams.retainOnly(emptySet())
        server.requests.clear()

        val again = runCatching { read() }.getOrNull()

        val joined = again != null && again[0] == server.songBytes[0] && again[1] == server.songBytes[1] && again.last() == 99.toByte()
        assertTrue("played from the store with ${server.requests.size} requests: the start of one file, the end of another", !joined)
    }

    @Test
    fun should_notKeepAWebPageAsTheSong_when_somethingElseAnsweredOnce() {
        val answered = AtomicInteger()
        server.instead = {
            // A proxy's maintenance page, or a hotel's sign-in page on a plain-http home address.
            if (it.path.startsWith("/library/parts/") && answered.getAndIncrement() == 0) {
                MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Back soon</html>")
            } else {
                null
            }
        }
        runCatching { read() }
        streams.retainOnly(emptySet())

        assertArrayEquals(server.songBytes, read())
    }

    @Test
    fun should_readTheRightPart_when_theServerIgnoresTheRange() {
        server.instead = { if (it.path.startsWith("/library/parts/")) ranged(server.songBytes, null) else null }
        assertArrayEquals(server.songBytes.copyOfRange(30_000, 40_000), read(position = 30_000))
    }

    @Test
    fun should_goOnFromWhereItBroke_when_theConnectionDropsMidSong() {
        val answered = AtomicInteger()
        server.instead = {
            if (it.path.startsWith("/library/parts/") && answered.getAndIncrement() == 0) {
                ranged(server.songBytes, it.range).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            } else {
                null
            }
        }
        assertThrows(IOException::class.java) { read() }
        assertArrayEquals(server.songBytes, read())
        streams.retainOnly(emptySet())
        assertArrayEquals(server.songBytes, read())
    }

    // ----------------------------------------------------------- the listener

    @Test
    fun should_leaveTheServerAlone_when_theListenerSkipsWhileTheSongOpens() {
        val answered = AtomicInteger()
        val asked = CountDownLatch(1)
        server.instead = {
            if (it.path.startsWith("/library/parts/") && answered.getAndIncrement() == 0) {
                // No answer: the song is still opening whenever the listener goes on.
                asked.countDown()
                MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            } else {
                null
            }
        }
        val source = source()
        val loader = thread {
            runCatching { source.open(spec()) }
            runCatching { source.close() }
        }
        assertTrue("the song was never asked for", asked.await(HANGS_MS, TimeUnit.MILLISECONDS))

        // As the player's Loader does for a song that is no longer wanted.
        loader.interrupt()
        loader.join(HANGS_MS)
        assertFalse("still opening", loader.isAlive)

        assertEquals(
            "searches for the server, decisions, files",
            listOf(1, 1, 1),
            listOf("/identity", "/music/:/transcode/universal/decision", "/library/parts/7/1/file.flac").map { server.asked(it).size },
        )
    }

    // ------------------------------------------------------------- the mp3

    /** Silence in 48 kHz frames of 24 ms. */
    private fun mp3(durationMs: Long, kbps: (frame: Int) -> Int): ByteArray {
        val buffer = Buffer()
        repeat((durationMs / FRAME_MS).toInt()) {
            val rate = kbps(it)
            val frame = ByteArray(rate * 3)
            frame[0] = 0xFF.toByte()
            frame[1] = 0xFB.toByte()
            frame[2] = (RATES.indexOf(rate) shl 4 or 4).toByte()
            buffer.write(frame)
        }
        return buffer.readByteArray()
    }

    private fun mp3(durationMs: Long, kbps: Int) = mp3(durationMs) { kbps }

    /** As Plex makes them: quiet frames first, then whatever the music needs. */
    private fun plexMp3(durationMs: Long) = mp3(durationMs) { if (it < 8) 32 else listOf(192, 320, 128, 64)[it % 4] }

    /** [songMs] of music, converted from wherever it is asked for. */
    private fun convertsFrom(songMs: Long): (FakePlexServer.Seen) -> MockResponse? = {
        if (it.path.endsWith("/start.mp3")) {
            val startMs = ((it.query["offset"]?.toDouble() ?: 0.0) * 1000).toLong()
            MockResponse().setChunkedBody(Buffer().write(plexMp3(songMs - startMs)), 8_000)
        } else {
            null
        }
    }

    /** How many frames the player's own extractor takes from a converted song of [realMs], as Plex tells its [toldMs]. */
    private fun framesPlayed(realMs: Long, toldMs: Long): Int = runBlocking {
        unmetered = false
        val all = plexMp3(realMs)
        server.instead = {
            when (it.path) {
                "/library/metadata/301" -> MockResponse().setBody(
                    """{"MediaContainer":{"Metadata":[{"ratingKey":"301","type":"track","title":"Low Tide","duration":$toldMs,
                        "Media":[{"bitrate":912,"Part":[{"key":"/library/parts/7/1/file.flac","size":40000}]}]}]}}""",
                )
                "/music/:/transcode/universal/start.mp3" -> MockResponse().setChunkedBody(Buffer().write(all), 8_000)
                else -> null
            }
        }
        val plex = PlexMusicSource(sessions.of("p1")!!)
        val track = plex.library().getTrack(MediaId.plex(rawId("301")))!!
        val uri = (plex.playback().handleFor(track) as PlaybackHandle.DirectStream).uri

        val source = source()
        val length = source.open(spec(uri = uri))
        val output = FakeExtractorOutput()
        val extractor = PlexMp3ExtractorsFactory(DefaultExtractorsFactory())
            .createExtractors(Uri.parse(uri), source.responseHeaders).single()
        extractor.init(output)
        val input = DefaultExtractorInput(source, 0, length)
        val position = PositionHolder()
        while (extractor.read(input, position) == Extractor.RESULT_CONTINUE) Unit
        source.close()
        output.trackOutputs[0].sampleCount
    }

    @Test
    fun should_playTheWholeConvertedSong_when_itsLengthIsNotWholeSeconds() {
        // 10.488 s of sound; the track says 10 s.
        assertEquals(10_488L, framesPlayed(realMs = 10_488, toldMs = 10_488) * FRAME_MS)
    }

    @Test
    fun should_playTheWholeConvertedSong_when_theServerDoesNotKnowItsLengthYet() {
        assertEquals(10_488L, framesPlayed(realMs = 10_488, toldMs = 0) * FRAME_MS)
    }

    @Test
    fun should_playTheWholeConvertedSong_when_theServerThinksItIsShorter() {
        assertEquals(10_488L, framesPlayed(realMs = 10_488, toldMs = 6_000) * FRAME_MS)
    }

    @Test
    fun should_goOnAtTheSameTime_when_aConvertedSongBreaksOff() {
        unmetered = false
        server.instead = convertsFrom(24_000)
        val source = source()
        source.open(spec())
        val heard = mp3Frames(DataSourceUtil.readExactly(source, 300_000))
        source.close()

        source.open(spec(position = 300_000))
        source.close()
        // Nothing of it came: the same place again.
        source.open(spec(position = 300_000))
        source.close()

        val offsets = server.asked("/music/:/transcode/universal/start.mp3").drop(1).map { it.query.getValue("offset").toDouble() }
        assertEquals(List(2) { (heard - 1) * FRAME_MS / 1000.0 }, offsets)
    }

    private fun mp3Frames(data: ByteArray): Int {
        var at = 0
        var frames = 0
        while (at < data.size) {
            at += RATES[data[at + 2].toInt() and 0xF0 shr 4] * 3
            frames++
        }
        return frames
    }

    /**
     * A conversion that is still at the song's beginning: its first [bytes] come, and nothing more until the player gives
     * it up. With all of it there the player would seek in what it has, rightly, and ask for nothing.
     */
    private class StillConverting(private val inner: DataSource, private val bytes: Int) : DataSource by inner {
        private var left: Int? = null

        override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders

        override fun open(dataSpec: DataSpec): Long {
            left = bytes.takeIf { dataSpec.position == 0L }
            return inner.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val most = left ?: return inner.read(buffer, offset, length)
            if (most == 0) {
                try {
                    CountDownLatch(1).await()
                } catch (e: InterruptedException) {
                    throw InterruptedIOException().apply { initCause(e) }
                }
            }
            return inner.read(buffer, offset, minOf(length, most)).also { left = most - it }
        }
    }

    @Test
    fun should_askForTheTime_when_theListenerSeeksInAConvertedSong() {
        unmetered = false
        server.instead = convertsFrom(24_000)
        val uri = PlexUrls.song("p1", PlexItemId(SERVER_ID, "301", null), 912, 40_000, 24_000)
        // Three to five seconds of it.
        val player = player(uri) { StillConverting(source(), bytes = 100_000) }
        try {
            player.seekTo(15_500)
            TestPlayerRunHelper.run(player).withTimeoutMs(HANGS_MS).untilState(Player.STATE_ENDED)

            assertEquals(24_000L, player.duration)
            assertTrue("${player.currentPosition}", player.currentPosition in 23_900L..24_100L)
            assertEquals(listOf(null, "15.500"), server.asked("/music/:/transcode/universal/start.mp3").map { it.query["offset"] })
        } finally {
            player.release()
        }
    }

    // ------------------------------------------------------ away from home mid-song

    /** Gives out half of the song, then loses the network once; from then on the server only sends mp3s, as over its relay. */
    private inner class LeavingHome(private val inner: DataSource, private val halfWay: Long) : DataSource by inner {
        private var given = 0L

        override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders

        override fun open(dataSpec: DataSpec): Long {
            given = dataSpec.position
            return inner.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!server.convertsOnly && given >= halfWay) {
                server.convertsOnly = true
                sessions.onNetworkChanged()
                throw IOException("Connection reset")
            }
            return inner.read(buffer, offset, length).also { given += it }
        }
    }

    private fun leavingHome(songMs: Long): ExoPlayer {
        val file = mp3(songMs, 128)
        server.instead = {
            when {
                it.path.startsWith("/library/parts/") -> ranged(file, it.range)
                else -> convertsFrom(songMs)(it)
            }
        }
        val uri = PlexUrls.song("p1", PlexItemId(SERVER_ID, "301", null), 128, file.size.toLong(), songMs)
        return player(uri) { LeavingHome(source(), halfWay = file.size / 2L) }
    }

    /**
     * The fake clock runs on while a real socket answers. On a busy machine it got past the ten minutes after which a
     * player calls itself stuck; TestPlayerRunHelper's timeout, in real time, says so when one really is.
     *
     * The decoder answers on the player's own thread: a thread of its own can wait ten seconds and more for its turn
     * while the player, whose clock costs no time, asks again and again whether there is sound yet.
     */
    private fun player(uri: String, plex: DataSource.Factory): ExoPlayer = ExoPlayer.Builder(context)
        .setClock(FakeClock(true))
        .setStuckBufferingDetectionTimeoutMs(Int.MAX_VALUE)
        .setRenderersFactory(replayGainRenderersFactory(context).forceDisableMediaCodecAsynchronousQueueing())
        .setMediaSourceFactory(
            localMediaSourceFactory(context, PlexOrOtherDataSource.Factory(plex, others = DefaultHttpDataSource.Factory())),
        )
        .build()
        .apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            play()
        }

    @Test
    fun should_playOn_when_theListenerPressesPlayAfterLeavingHome() {
        val player = leavingHome(songMs = 24_000)
        try {
            assertNotNull(TestPlayerRunHelper.run(player).withTimeoutMs(HANGS_MS).untilPlayerError())

            // The test's clock runs ahead of the loader, so where it stopped says nothing: stand half way.
            player.seekTo(12_000)
            player.prepare()
            TestPlayerRunHelper.run(player).withTimeoutMs(HANGS_MS).untilState(Player.STATE_ENDED)

            assertEquals(null, player.playerError)
            assertTrue("${player.currentPosition}", player.currentPosition > 23_000)
            assertEquals(true, streams.deliveryFor(rawId("301"))?.transcoded)
        } finally {
            player.release()
        }
    }

    @Test
    fun should_playOnByItself_when_leavingHomeMidSong() {
        val player = leavingHome(songMs = 24_000)
        val errors = AtomicInteger()
        player.addListener(PlexPlayOnListener(player))
        player.addListener(
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    errors.incrementAndGet()
                }
            },
        )
        try {
            RobolectricUtil.runMainLooperUntil(
                { player.playbackState == Player.STATE_ENDED || player.playerError != null },
                HANGS_MS,
                Clock.DEFAULT,
            )
            assertEquals("helped once", 1, errors.get())
            assertEquals(null, player.playerError)
            assertEquals(true, streams.deliveryFor(rawId("301"))?.transcoded)
        } finally {
            player.release()
        }
    }

    private companion object {
        /** In real time, and only to end a test that hangs. */
        const val HANGS_MS = 60_000L

        const val FRAME_MS = 24L

        /** kbit/s, by their number in a frame's header. */
        val RATES = listOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    }
}
