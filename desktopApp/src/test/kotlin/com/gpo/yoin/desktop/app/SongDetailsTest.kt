package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AppleMusicLibrary
import com.gpo.yoin.desktop.data.AppleMusicReply
import com.gpo.yoin.desktop.data.AppleMusicTransport
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxAudio
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxMatchRecord
import com.gpo.yoin.desktop.data.InboxSongRecord
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.detailsOfEach
import com.gpo.yoin.desktop.data.lacksDetails
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.MacPlayerEvent
import com.gpo.yoin.desktop.player.MacEngine
import com.gpo.yoin.desktop.player.PlayMode
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * A song played from the Inbox has its artist, album, cover and length: what its entry and match know at once, the rest
 * looked up while it plays already, with nothing loaded again and nothing that is there overwritten.
 */
class SongDetailsTest {
    private val server = FakeSubsonicServer().apply {
        albumCount = 1
        songsPerAlbum = 2
        looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Slow Tide", "Night Ferry"))
        listOf("s1", "s2", "s3").forEach { songLooks[it] = """"albumId":"al-$it","coverArt":"art-$it","duration":201""" }
    }
    private val native = FakeMacPlayerNative()

    @AfterTest
    fun tearDown() = server.close()

    private fun app(vararg inbox: InboxEntryRecord): YoinApp {
        val store = LocalStore(null)
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome", server.url, "demo")), activeAccountId = "nav", inbox = inbox.toList()) }
        store.settings { it.copy(playMode = PlayMode.REPEAT_ALL.name) }
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        return YoinApp(store, secrets, NoAppleMusicTokens, MacDesktopPlayer(native), readClipboard = { null }, readClipboardThing = { null })
    }

    private fun until(what: String, ok: () -> Boolean) {
        repeat(500) {
            if (ok()) return
            Thread.sleep(10)
        }
        assertTrue(ok(), what)
    }

    private fun found(id: String, album: String? = null) = mapOf("nav" to InboxMatchRecord(DesktopSource.SUBSONIC, id, album))

    private val YoinApp.now get() = playback.value.current!!

    @Test
    fun should_playASongWithWhatItsEntryKnows_atOnce_andLookTheCoverUpAfter() {
        val gate = CountDownLatch(1)
        server.songGate = gate
        val entry = InboxEntryRecord(kind = InboxEntries.KIND_SONG, title = "Slow Tide", artist = "Kiri Ono", addedAt = 1, durationSec = 187, matches = found("s1", "Harbor Lights"))
        val app = app(entry)
        app.inboxOpen(entry)
        // The server hasn't said a word yet, and the song was handed to the engine.
        assertEquals(1, native.queues.size)
        assertEquals(listOf("Slow Tide", "Kiri Ono", "Harbor Lights", null, 187_000L), app.now.run { listOf(title, artist, album, coverUrl, durationMs) })
        native.emit(MacPlayerEvent.State(MacEngine.AV, native.lastQueue.generation, true, 0, 1_500, null, "s1"))
        val entryIds = app.playback.value.entryIds
        val calls = native.calls.toList()

        gate.countDown()
        until("its cover came") { app.now.coverUrl != null }
        assertTrue("art-s1" in app.now.coverUrl!!)
        assertEquals(listOf("Slow Tide", "Kiri Ono", "Harbor Lights", 187_000L), app.now.run { listOf(title, artist, album, durationMs) }, "what was there stays")
        assertEquals(entryIds, app.playback.value.entryIds)
        assertEquals(1_500, app.playback.value.positionMs)
        assertEquals(1, native.queues.size, "nothing is loaded again")
        assertEquals(calls, native.calls.toList())
        assertEquals(app.now.coverUrl, native.nowPlaying.last().artworkUrl, "the system shows it too")
        assertEquals("al-s1", app.itemFor(app.now).albumId)
        // The play kept meanwhile has its cover too, and is one play.
        until("the play kept is filled in") { app.store.data.value.plays.singleOrNull()?.track?.coverRef == "art-s1" }
        assertEquals(187_000L, app.store.data.value.plays.single().track.durationMs)
    }

    @Test
    fun should_playAListsSongs_withAllTheSearchGave_andLookUpTheOnesFoundBefore() {
        val list = InboxEntryRecord(
            kind = InboxEntries.KIND_PLAYLIST, title = "List", artist = "", addedAt = 1,
            songs = listOf(
                InboxSongRecord("Slow Tide", "Kiri Ono"),
                InboxSongRecord("Found Before", "Kiri Ono", "Its Album", durationSec = 90, matches = found("s2")),
            ),
        )
        val app = app(list)
        runBlocking { app.inboxPlaySongs(list) }
        val (fresh, before) = app.playback.value.queue
        assertEquals("al-0000-1", fresh.id)
        assertEquals(listOf("Harbor Lights", 200_000L), listOf(fresh.album, fresh.durationMs))
        assertTrue("al-0000" in fresh.coverUrl!!)
        assertEquals(listOf("Found Before", "Kiri Ono", "Its Album", 90_000L), before.run { listOf(title, artist, album, durationMs) })
        until("the other's cover came") { app.playback.value.queue[1].coverUrl != null }
        assertEquals(1, native.queues.size)
        assertEquals(1, server.songCalls.count { it == "s2" })
        assertEquals("art-s2", app.itemFor(app.playback.value.queue[1]).coverRef)
    }

    @Test
    fun should_askAboutASongOnce_andNeverAboutAnInboxFile() {
        server.songLooks.remove("s3") // The server has no cover for it, and no length.
        val lacking = TrackItem(DesktopTrack("s3", DesktopSource.SUBSONIC, "Bare", "Someone", "Album", streamUrl = "http://x/s3"))
        val file = TrackItem(DesktopTrack("${InboxAudio.ID_PREFIX}f", DesktopSource.SUBSONIC, "File", "", streamUrl = "http://x/f"))
        assertTrue(lacking.lacksDetails)
        assertFalse(file.lacksDetails)
        val app = app()
        // The heart is read as a song starts, with the same request: the file plays, so that only the look-up asks.
        app.play(listOf(file, lacking))
        until("it was asked about") { server.songCalls.count { it == "s3" } == 1 }
        app.play(listOf(file, lacking))
        app.play(listOf(file, lacking, file))
        Thread.sleep(200)
        assertEquals(1, server.songCalls.count { it == "s3" })
    }

    @Test
    fun should_keepAQueuedSongsOwnName_whenNoRowOfItIsKept() {
        val app = app()
        // Handed over with the queue alone, and the server has another name for it.
        app.player.play(listOf(DesktopTrack("s1", DesktopSource.SUBSONIC, "Its Own Name", "Someone", streamUrl = "http://x/s1")), 0)
        until("its cover came") { app.now.coverUrl != null }
        assertEquals("Its Own Name", app.now.title)
        assertEquals(app.now, app.itemFor(app.now).track)
        assertEquals("art-s1", app.itemFor(app.now).coverRef)
    }

    @Test
    fun should_fillAShuffledQueue_soItsGivenOrderHasItToo() {
        val player = MacDesktopPlayer(native)
        fun t(i: Int) = DesktopTrack("t$i", DesktopSource.SUBSONIC, "T$i", "A", streamUrl = "http://x/t$i")
        player.play(List(5, ::t), 2)
        player.setPlayMode(PlayMode.SHUFFLE)
        player.fill((0..4).associate { "subsonic:t$it" to t(it).copy(title = "Other", coverUrl = "http://x/c$it", durationMs = 5_000) })
        player.setPlayMode(PlayMode.REPEAT_ALL)
        assertEquals((0..4).map { "http://x/c$it" }, player.state.value.queue.map { it.coverUrl })
        assertEquals((0..4).map { "T$it" }, player.state.value.queue.map { it.title })
        assertEquals("t2", player.state.value.current?.id)
    }

    @Test
    fun should_askAgainLater_forWhatCouldntBeAsked() = runBlocking<Unit> {
        fun failure(reason: LibraryException.Reason, status: Int? = null) = LibraryException(reason, "no", status = status)
        val item = TrackItem(DesktopTrack("a", DesktopSource.SUBSONIC, "A", "B"))
        val answer = detailsOfEach(listOf("a", "gone", "busy", "after")) {
            when (it) {
                "gone" -> throw failure(LibraryException.Reason.NOT_FOUND)
                "busy" -> throw failure(LibraryException.Reason.OTHER, 429)
                else -> item
            }
        }
        assertEquals(setOf("a", "gone"), answer.keys)
        assertEquals(item, answer["a"])
        assertNull(answer["gone"])
    }

    @Test
    fun should_askAppleForAllInOneRequest_theLibrarysApart() = runBlocking<Unit> {
        val asked = mutableListOf<String>()
        val apple = AppleMusicLibrary(
            object : AppleMusicTokenSource {
                override suspend fun developerToken() = "dev"
                override suspend fun userToken() = "user"
            },
            transport = object : AppleMusicTransport {
                override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
                    asked += path
                    fun song(id: String, type: String) = """{"id":"$id","type":"$type","attributes":{"name":"Song $id","artistName":"Glass Orchard",
                        "albumName":"Night Ferry","durationInMillis":201000,"artwork":{"url":"https://art.example/$id/{w}x{h}bb.jpg"}}}"""
                    return when {
                        path == "/v1/me/storefront" -> AppleMusicReply(200, """{"data":[{"id":"jp","type":"storefronts"}]}""")
                        path.startsWith("/v1/catalog/jp/songs") -> AppleMusicReply(200, """{"data":[${song("11", "songs")}]}""")
                        else -> AppleMusicReply(200, """{"data":[${song("i.12", "library-songs")}]}""")
                    }
                }
            },
        )
        val answer = apple.songDetails(listOf("11", "i.12", "13"))
        assertEquals(listOf("/v1/catalog/jp/songs?ids=11,13", "/v1/me/library/songs?ids=i.12"), asked.filter { "ids=" in it }.sorted())
        assertEquals(setOf("11", "i.12", "13"), answer.keys)
        assertNull(answer["13"])
        assertEquals(201_000L, assertNotNull(answer["11"]).track.durationMs)
        assertEquals("Song i.12", answer["i.12"]?.track?.title)
    }
}
