package com.gpo.yoin.player

import android.content.Context
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.plex.PlexUrls
import com.gpo.yoin.player.sing.SingSourceReader
import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import com.gpo.yoin.testutil.FakePlexServer.Companion.rawId
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Sing reads a Plex song beside the player, which must not notice. */
@RunWith(RobolectricTestRunner::class)
class PlexSingStreamsTest {
    @get:Rule
    val temp = TemporaryFolder()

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

    private fun DataSource.Factory.read(position: Long = 0): ByteArray {
        val source = createDataSource()
        return try {
            source.open(DataSpec.Builder().setUri(Uri.parse(song)).setPosition(position).build())
            DataSourceUtil.readToEnd(source)
        } finally {
            source.close()
        }
    }

    private val player get() = streams.sourcesForPlayer(cache)
    private val sing get() = streams.sourcesForSing(cache)
    private fun singReader() = SingSourceReader(sing, Uri.parse(song))

    private val delivery get() = streams.deliveryFor(rawId("301"))
    private val decisions get() = server.asked("/music/:/transcode/universal/decision")
    private val files get() = server.asked("/library/parts/7/1/file.flac")
    private val conversions get() = server.asked("/music/:/transcode/universal/start.mp3")

    @Test
    fun should_readTheFileThePlayerPlays_when_singing() {
        player.read(position = 39_000)

        assertArrayEquals(server.songBytes.copyOfRange(30_000, 40_000), sing.read(position = 30_000))
        assertEquals("at the player's address", 1, decisions.size)
        val asked = server.requests.size
        player.read(position = 30_000)
        assertEquals("out of the shared cache", asked, server.requests.size)
    }

    @Test
    fun should_needNoServer_when_thePlayerPlaysTheStoredFile() {
        player.read()
        streams.retainOnly(emptySet())
        player.read(position = 100)
        val asked = server.requests.size

        assertArrayEquals(server.songBytes, sing.read())
        assertEquals(asked, server.requests.size)
    }

    @Test
    fun should_convertTheSameWayInASessionOfItsOwn_when_thePlayerHasAnMp3() {
        unmetered = false
        player.read()
        // Home again: the player keeps its mp3 until the song is over, so Sing takes one too.
        unmetered = true

        assertArrayEquals(server.mp3Bytes, sing.read())

        assertEquals(listOf("128", "128"), conversions.map { it.query["musicBitrate"] })
        val (played, sung) = conversions.map { it.query.getValue("transcodeSessionId") }
        assertNotEquals("the server ends a session asked for again", played, sung)
        assertTrue(server.asked("/:/timeline").isEmpty() && server.asked("/:/scrobble").isEmpty())
    }

    @Test
    fun should_neverJoinTwoConversions_when_askedForTheMiddleOfOne() {
        unmetered = false
        player.read()
        assertThrows(IOException::class.java) { sing.read(position = 4_000) }
        assertEquals("only the player's", 1, conversions.size)
    }

    @Test
    fun should_failRatherThanGoOn_when_theConversionBreaksOff() {
        unmetered = false
        player.read()
        val long = ByteArray(400_000) { 5 }
        server.instead = {
            if (it.path.endsWith("/start.mp3")) {
                MockResponse().setBody(Buffer().write(long)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            } else {
                null
            }
        }
        val reader = singReader()
        val block = ByteArray(SingSourceReader.BLOCK)
        assertEquals(block.size, reader.readAt(0, block, 0, block.size))

        val rest = runCatching { (1L..6L).forEach { reader.readAt(it * block.size, block, 0, block.size) } }
        val again = runCatching { reader.readAt(3L * block.size, block, 0, block.size) }

        assertTrue("${rest.exceptionOrNull()}", rest.exceptionOrNull() is IOException)
        assertTrue("${again.exceptionOrNull()}", again.exceptionOrNull() is IOException)
        assertEquals("no second one for Sing", 2, conversions.size)
    }

    @Test
    fun should_knowHowLongTheSongIs_when_itIsConverted() {
        unmetered = false
        player.read()
        val reader = singReader()
        reader.readAt(0, ByteArray(10), 0, 10)
        assertEquals(240_000L, reader.durationMs)
    }

    @Test
    fun should_leaveThePlayerItsAddress_when_singStopsOrFails() {
        val opened = player.createDataSource()
        opened.open(DataSpec(Uri.parse(song)))
        DataSourceUtil.readExactly(opened, 1_000)
        val answered = AtomicInteger()
        server.instead = {
            if (it.path.startsWith("/library/parts/") && answered.getAndIncrement() == 0) {
                MockResponse().setBody(Buffer().write(server.songBytes)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            } else {
                null
            }
        }
        runCatching { sing.read() }
        val reader = singReader()
        reader.readAt(0, ByteArray(10), 0, 10)
        reader.abort()

        val before = decisions.size
        opened.close()
        assertArrayEquals(server.songBytes.copyOfRange(35_000, 40_000), player.read(position = 35_000))
        assertEquals("the player asks nothing anew", before, decisions.size)
        assertEquals(false, delivery?.transcoded)
    }

    @Test
    fun should_notChooseForThePlayer_when_singAsksFirst() {
        assertThrows(IOException::class.java) { sing.read() }
        assertNull(delivery)
        assertTrue(server.requests.none { it.path.contains("transcode") })
    }

    @Test
    fun should_leaveTheChoiceToThePlayer_when_theServerNowOnlyConverts() {
        player.read(position = 39_000)
        server.convertsOnly = true
        // Another way to the server: the address the player had is no longer good.
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"

        assertThrows(IOException::class.java) { sing.read() }

        assertEquals(false, delivery?.transcoded)
        assertTrue(conversions.isEmpty())
    }
}
