package com.gpo.yoin.data.inbox

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.player.buildMediaItem
import com.gpo.yoin.player.localMediaSourceFactory
import com.gpo.yoin.player.replayGainRenderersFactory
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * An .m4a shared into the Inbox plays (YOI-97), end to end: shared under a name with no extension and Android's type
 * for an .m4a ("audio/mpeg"), it is kept as an M4A, and its copy plays to the end through the player's own setup
 * (the app's media source factory and renderers), AAC in MP4, plain and fragmented.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class InboxM4aPlaybackTest {

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        var n = 0
        repository = InboxRepository(database, newId = { "e${++n}" })
    }

    @After
    fun tearDown() = database.close()

    private fun fixture(name: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("inbox/$name")!!.use { it.readBytes() }

    private fun files() = InboxAudioFiles(dir = File(folder.root, "inbox-audio"), repository = repository, tags = { InboxAudioTags() })

    private fun shared(bytes: ByteArray, name: String?, mime: String?) =
        InboxAudioFiles.SharedAudio(name = name, mimeType = mime, sizeBytes = bytes.size.toLong(), open = { ByteArrayInputStream(bytes) })

    @Test
    fun should_keepItAsAnM4a_when_sharedWithNoExtensionAndAndroidsMp3Type() = runBlocking {
        val kept = files().import(shared(fixture("tiny-aac.m4a"), name = "1000012345", mime = "audio/mpeg"), appName = null)
            as InboxAudioFiles.Imported.Kept
        assertEquals("m4a", kept.format)
        val original = repository.original(kept.entryId)!!
        assertEquals("m4a", original.format)
        assertTrue(original.filePath!!.endsWith(".m4a"))
        assertTrue(original.playable)
        // No half-copy left behind.
        assertTrue(File(folder.root, "inbox-audio").listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test
    fun should_keepIt_when_itsTypeIsAnotherAacName() = runBlocking {
        val kept = files().import(shared(fixture("tiny-aac.m4a"), name = null, mime = "audio/mp4a-latm"), appName = null)
        assertEquals("m4a", (kept as InboxAudioFiles.Imported.Kept).format)
    }

    @Test
    fun should_playToTheEnd_when_anM4aIsShared() = runBlocking {
        listOf("tiny-aac.m4a", "tiny-aac-fragmented.m4a").forEach { name ->
            val kept = files().import(shared(fixture(name), name = name, mime = "audio/mp4"), appName = "Files")
                as InboxAudioFiles.Imported.Kept
            val entry = repository.entry(kept.entryId)!!
            val original = repository.original(kept.entryId)!!
            val track = InboxTemporaryTracks.of(entry, original, from = null).single()
            assertEquals(name, MimeTypes.AUDIO_AAC, play(buildMediaItem(track, InboxTemporarySource)))
        }
    }

    /** Plays [item] through the app's player setup to its end; the audio track's sample type. */
    private fun play(item: androidx.media3.common.MediaItem): String? {
        val player = TestExoPlayerBuilder(context)
            .setRenderersFactory(replayGainRenderersFactory(context))
            .setMediaSourceFactory(localMediaSourceFactory(context, OkHttpDataSource.Factory(OkHttpClient())))
            .build()
        var error: PlaybackException? = null
        player.addListener(
            object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = e
                }
            },
        )
        try {
            player.setMediaItem(item)
            player.prepare()
            player.play()
            TestPlayerRunHelper.run(player).untilState(Player.STATE_ENDED)
            assertNull(error)
            return player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }?.getTrackFormat(0)?.sampleMimeType
        } finally {
            player.release()
        }
    }
}
