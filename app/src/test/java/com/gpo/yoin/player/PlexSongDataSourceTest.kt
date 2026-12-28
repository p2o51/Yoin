package com.gpo.yoin.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.plex.PlexUrls
import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import com.gpo.yoin.testutil.FakePlexServer.Companion.rawId
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlexSongDataSourceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val credentials = server.credentials()
    private val sessions = PlexSessions(server.http, scope, { credentials.takeIf { _ -> it == "p1" } }, { _, _ -> }, {})
    private var settings = StreamQualitySettings(wifi = StreamQuality.Original, mobile = StreamQuality.Kbps128)
    private var unmetered = true
    private val streams = PlexSongStreams(sessions, { settings }, { unmetered }, { AudioOutputKind.Wired })
    private val song = PlexUrls.song("p1", PlexItemId(SERVER_ID, "301", null), 912, server.songBytes.size.toLong(), 240_000)
    private lateinit var database: StandaloneDatabaseProvider
    private lateinit var cache: SimpleCache

    @Before
    fun setUp() {
        database = StandaloneDatabaseProvider(ApplicationProvider.getApplicationContext<Context>())
        cache = SimpleCache(temp.newFolder(), NoOpCacheEvictor(), database)
    }

    @After
    fun tearDown() {
        cache.release()
        database.close()
        scope.cancel()
        server.close()
    }

    private fun source() = PlexSongDataSource(streams, cache, OkHttpDataSource.Factory(server.http.media))

    private fun spec(position: Long = 0) = DataSpec.Builder().setUri(Uri.parse(song)).setPosition(position).build()

    private fun read(position: Long = 0): ByteArray {
        val source = source()
        return try {
            source.open(spec(position))
            DataSourceUtil.readToEnd(source)
        } finally {
            source.close()
        }
    }

    private val file get() = server.asked("/library/parts/7/1/file.flac")

    @Test
    fun should_playTheFileItself_when_theQualityIsOriginal() {
        assertArrayEquals(server.songBytes, read())

        assertEquals("server-token-1", file.single().token)
        assertEquals(false, streams.deliveryFor(rawId("301"))?.transcoded)
        assertTrue(cache.keys.single(), cache.keys.single().startsWith("plex://$SERVER_ID/song/301"))
    }

    @Test
    fun should_seekInTheFile_when_askedFromLaterOn() {
        assertArrayEquals(server.songBytes.copyOfRange(30_000, 40_000), read(position = 30_000))
        assertEquals("bytes=30000-", file.single().range)
    }

    @Test
    fun should_playWithNoServer_when_theWholeFileIsStored() {
        read()
        streams.retainOnly(emptySet())
        server.instead = { MockResponse().setResponseCode(500) }
        val asked = server.requests.size

        assertArrayEquals(server.songBytes, read())
        assertEquals(asked, server.requests.size)
    }

    @Test
    fun should_convertAndNotKeepIt_when_onMobileData() {
        unmetered = false

        assertArrayEquals(server.mp3Bytes, read())

        assertEquals(128, streams.deliveryFor(rawId("301"))?.maxBitRateKbps)
        assertTrue(cache.keys.isEmpty())
        assertEquals("128", server.asked("/music/:/transcode/universal/start.mp3").single().query["musicBitrate"])
    }

    @Test
    fun should_keepTheConversion_when_theNetworkChangesMidSong() {
        unmetered = false
        read()
        unmetered = true

        read(position = PlexMp3Position.at(1_000))

        val again = server.asked("/music/:/transcode/universal/start.mp3").last()
        assertEquals("1.000", again.query["offset"])
        assertEquals("128", again.query["musicBitrate"])
        assertTrue(file.isEmpty())
    }

    @Test
    fun should_sayHowLongTheConvertedSongIs_when_itsDurationIsKnown() {
        unmetered = false
        val source = source()
        // Its bytes don't: the rate varies.
        assertEquals(C.LENGTH_UNSET.toLong(), source.open(spec()))
        assertEquals(listOf("240000"), source.responseHeaders[PlexMp3ExtractorsFactory.DURATION_HEADER])
        source.close()
    }

    @Test
    fun should_takeTheMp3_when_theServerWontSendTheFile() {
        server.convertsOnly = true

        assertArrayEquals(server.mp3Bytes, read())
        assertEquals(true, streams.deliveryFor(rawId("301"))?.transcoded)
    }

    @Test
    fun should_askForTheMp3_when_theDeviceCantDecodeTheFile() {
        val wma = PlexUrls.song("p1", PlexItemId(SERVER_ID, "301", null), 128, 40_000, 240_000, codec = "wma")
        val source = source()
        source.open(DataSpec(Uri.parse(wma)))
        assertArrayEquals(server.mp3Bytes, DataSourceUtil.readToEnd(source))
        source.close()
        assertEquals("320", server.asked("/music/:/transcode/universal/start.mp3").single().query["musicBitrate"])
        assertTrue(file.isEmpty())
    }

    @Test
    fun should_downloadTheFile_when_theServerCantStreamItYet() {
        server.instead = {
            val fresh = it.path.startsWith("/library/parts") && it.query["download"] == null
            if (fresh || it.path.endsWith("/decision")) MockResponse().setResponseCode(500) else null
        }
        assertArrayEquals(server.songBytes, read())
        assertArrayEquals(server.songBytes, read())
        assertEquals(listOf(null, "1"), file.map { it.query["download"] })
    }

    @Test
    fun should_openAgainWithTheNewToken_when_theFileIsRefused() {
        read(position = 39_000)
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"

        assertArrayEquals(server.songBytes, read())
        assertEquals("server-token-2", file.last().token)
    }

    @Test
    fun should_sayTheSignInIsOver_when_plexTurnsItDown() {
        server.serverToken = "another"
        server.accountToken = "another"
        val error = assertThrows(PlexSignInOverException::class.java) { read() }
        // As a media session passes a player's error on.
        val passed = PlaybackException.fromBundle(PlaybackException("Source error", error, 2000).toBundle())
        assertTrue("${passed.cause}", passed.cause is PlexSignInOverException)
    }

    @Test
    fun should_notSendTheTokenOn_when_theFileIsSentElsewhere() {
        FakePlexServer().use { other ->
            server.instead = {
                if (it.path.startsWith("/library/parts")) {
                    MockResponse().setResponseCode(302).setHeader("Location", other.url + "/file")
                } else {
                    null
                }
            }
            assertThrows(IOException::class.java) { read() }
            assertTrue(other.requests.isEmpty())
        }
    }

    @Test
    fun should_nameOnlyTheSong_when_thePlayerAsksWhatIsOpen() {
        val source = source()
        source.open(spec())
        assertEquals(song, source.uri.toString())
        source.close()
        assertNull(source.uri)
        assertFalse(song.contains("token"))
    }

    @Test
    fun should_fail_when_theSongsAccountIsGone() {
        val other = PlexUrls.song("gone", PlexItemId(SERVER_ID, "301", null), 912, null, 240_000)
        val source = source()
        assertThrows(IOException::class.java) { source.open(DataSpec(Uri.parse(other))) }
        source.close()
    }
}
