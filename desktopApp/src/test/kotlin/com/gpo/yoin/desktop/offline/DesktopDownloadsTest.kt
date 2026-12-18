package com.gpo.yoin.desktop.offline

import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.MacEngine
import com.gpo.yoin.desktop.player.MacStreams
import com.gpo.yoin.desktop.player.ReplayGainMode
import com.gpo.yoin.desktop.player.TrackReplayGain
import com.gpo.yoin.shared.data.StreamQuality
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Downloads and the audio cache against a Subsonic `stream` double on 127.0.0.1 (never a real server): what is kept and
 * under which key, the Mac's transcode of what AVFoundation can't open, removing, accounts waiting their turn, failures,
 * a relaunch, the cache's size, and the player opening the file (with its ReplayGain).
 */
class DesktopDownloadsTest {
    /** `/rest/stream.view`: a few bytes per song (Content-Type by `format`), 404-like errors for [broken] ids. */
    private class StreamServer : AutoCloseable {
        val calls = CopyOnWriteArrayList<String>()
        val broken: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile var gate: java.util.concurrent.CountDownLatch? = null
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val base: String get() = "http://127.0.0.1:${server.address.port}"

        init {
            server.createContext("/rest/") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
                calls += ex.requestURI.toString()
                gate?.await(10, java.util.concurrent.TimeUnit.SECONDS)
                val id = q["id"].orEmpty()
                if (id in broken) {
                    val body = """{"subsonic-response":{"status":"failed","error":{"code":70,"message":"not found"}}}""".toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                    return@createContext
                }
                val body = ByteArray(4096 + id.length) { (it % 251).toByte() }
                ex.responseHeaders.add("Content-Type", if (q["format"] == "mp3") "audio/mpeg" else "audio/flac")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.start()
        }

        fun url(id: String, user: String = "demo", token: String = "t1") = "$base/rest/stream.view?id=$id&u=$user&t=$token&s=salt&v=1.16.1&c=Yoin&f=json"

        override fun close() = server.stop(0)
    }

    private lateinit var server: StreamServer
    private lateinit var dir: Path

    @BeforeTest
    fun setUp() {
        server = StreamServer()
        dir = Files.createTempDirectory("yoin-dl")
    }

    @AfterTest
    fun tearDown() {
        server.close()
        dir.toFile().deleteRecursively()
    }

    private fun song(id: String, suffix: String = "flac", user: String = "demo", gain: TrackReplayGain? = null, n: Int = 1) = TrackItem(
        DesktopTrack(id, DesktopSource.SUBSONIC, "Song $id", "Artist", "Album", durationMs = 200_000, streamUrl = server.url(id, user), suffix = suffix, bitRateKbps = 900, replayGain = gain),
        number = n, albumId = "al-1", coverRef = "al-1",
    )

    private fun downloads(mac: Boolean = true, cacheMb: Int? = null) = DesktopDownloads(
        dir.resolve("Downloads"), dir.resolve("cache/audio"),
        playable = if (mac) MacStreams::avPlayable else MacStreams::vlcPlayable,
        saveDelayMs = 0,
    ).also { d -> cacheMb?.let(d::setCacheLimit) }

    /** Signs like the account would: any token, the active user's. */
    private fun DesktopDownloads.attachTo(account: () -> String?, user: String = "demo") =
        attach(account) { _, songId -> server.url(songId, user, token = "fresh") }

    /** Fails naming [what] if [cond] doesn't hold within 10 s. */
    private fun waitFor(what: String, cond: () -> Boolean) = runBlocking {
        withTimeoutOrNull(10_000) { while (!cond()) delay(20) }
        assertTrue(cond(), what)
    }

    private val album = OfflineCollection(OfflineCollection.Kind.ALBUM, "al-1", "Album", "Artist", "al-1")

    @Test
    fun should_keepTheServerUserAndId_when_makingKeysFromSignedUrls() {
        val a = StreamKeys.song("https://nd.example/music/rest/stream.view?id=s1&u=demo&t=aaa&s=bbb&v=1&c=Yoin&f=json")
        val b = StreamKeys.song("https://nd.example/music/rest/stream?u=demo&t=ccc&s=ddd&id=s1&maxBitRate=320&format=mp3")
        assertEquals("https://nd.example/music|demo|s1", a)
        assertEquals(a, b, "the token, salt and transcode never change a download's key")
        assertTrue(StreamKeys.song("https://nd.example/rest/stream?id=s1&u=other&t=x&s=y") != a, "another user is another key")
        assertTrue(StreamKeys.stream(server.url("s1")) != StreamKeys.stream(server.url("s1") + "&maxBitRate=192&format=mp3"), "a cached transcode is its own entry")
        assertNull(StreamKeys.song("https://nd.example/rest/getCoverArt?id=s1"))
        assertNull(StreamKeys.song("file:///tmp/a.mp3"))
        assertFalse(StreamKeys.fileName(a!!).contains('/'))
    }

    @Test
    fun should_downloadAnAlbumAndPlayItFromDisk_when_theAccountIsActive() {
        val d = downloads()
        d.attachTo({ "nav" })
        val tracks = listOf(song("s1", n = 1), song("s2", n = 2))
        assertEquals(2, d.download("nav", tracks, album))
        waitFor("both songs downloaded") { d.libraryOf("nav").statusOf(album.key) == OfflineStatus.Downloaded }
        // Signed by the account as each download starts (the queued entry holds no token), at 320 kbps by default.
        assertTrue(server.calls.all { "t=fresh" in it && "maxBitRate=320" in it && "format=mp3" in it }, server.calls.toString())
        val kept = d.index.value.songs
        assertTrue(kept.all { it.suffix == "mp3" && it.bytes > 0 && it.file != null })
        assertFalse(d.index.value.songs.toString().contains("fresh"), "no credential in the index")
        // The player gets the file whatever streaming quality is chosen now.
        val uri = d.localUri(tracks[0].track, MacStreams.streamUrl(tracks[0].track, StreamQuality.Original)!!, MacStreams::avPlayable)
        assertNotNull(uri)
        assertTrue(uri.startsWith("file:") && Path.of(URI(uri)).exists(), uri)
        assertEquals(setOf(StreamKeys.song(server.url("s1")), StreamKeys.song(server.url("s2"))), d.doneKeys.value)
        d.save()
        assertTrue(Files.readString(dir.resolve("Downloads/offline.json")).contains("\"al-1\""))
    }

    @Test
    fun should_keepTheFileAsItIs_when_theQualityIsOriginalAndTheEngineDecodesIt() {
        val d = downloads(mac = false)
        d.setQuality(StreamQuality.Original)
        d.attachTo({ "nav" })
        d.download("nav", listOf(song("o1", suffix = "opus")), album)
        waitFor("downloaded") { d.libraryOf("nav").isDownloaded("o1") }
        assertFalse(server.calls.single().contains("maxBitRate"), "libVLC plays Opus: the file as it is")
        assertEquals("opus", d.index.value.songs.single().suffix)
    }

    @Test
    fun should_transcodeToMp3_when_theMacCantOpenTheOriginal() {
        val d = downloads(mac = true)
        d.setQuality(StreamQuality.Original)
        d.attachTo({ "nav" })
        d.download("nav", listOf(song("o1", suffix = "opus"), song("f1", suffix = "flac")), album)
        waitFor("downloaded") { d.libraryOf("nav").statusOf(album.key) == OfflineStatus.Downloaded }
        val bySong = d.index.value.songs.associate { it.songId to it.suffix }
        assertEquals("mp3", bySong["o1"], "AVFoundation can't open Opus")
        assertEquals("flac", bySong["f1"])
    }

    @Test
    fun should_keepASongAnotherDownloadHolds_when_removingAnAlbum() {
        val d = downloads()
        d.attachTo({ "nav" })
        val playlist = OfflineCollection(OfflineCollection.Kind.PLAYLIST, "pl-1", "Mix")
        d.download("nav", listOf(song("s1"), song("s2")), album)
        d.download("nav", listOf(song("s2")), playlist)
        waitFor("downloaded") { d.libraryOf("nav").statusOf(album.key) == OfflineStatus.Downloaded }
        val files = { dir.resolve("Downloads").listDirectoryEntries().map { it.name }.filterNot { it.startsWith(DesktopDownloads.INDEX_FILE) } }
        assertEquals(2, files().size)
        d.remove("nav", album.key)
        assertEquals(listOf("s2"), d.index.value.songs.map { it.songId })
        assertEquals(1, files().size, "s1's file went, s2 is still the playlist's")
        assertEquals(OfflineStatus.Downloaded, d.libraryOf("nav").statusOf(playlist.key))
        assertEquals(OfflineStatus.None, d.libraryOf("nav").statusOf(album.key))
        d.removeAll()
        assertTrue(d.index.value.songs.isEmpty() && files().isEmpty())
    }

    @Test
    fun should_waitForItsAccount_when_anotherAccountIsActive() {
        var active: String? = "other"
        val d = downloads()
        d.attachTo({ active })
        d.download("nav", listOf(song("s1")), album)
        runBlocking { delay(300) }
        assertTrue(server.calls.isEmpty(), "another account's download waits")
        assertEquals(DownloadState.QUEUED, d.index.value.songs.single().state)
        assertEquals(OfflineStatus.None, d.libraryOf("other").statusOf(album.key), "each account sees its own")
        active = "nav"
        d.kick()
        waitFor("downloaded once its account is back") { d.libraryOf("nav").isDownloaded("s1") }
    }

    @Test
    fun should_markItFailedAndTryAgain_when_theServerRefusesASong() {
        val d = downloads()
        d.attachTo({ "nav" })
        server.broken += "bad"
        d.download("nav", listOf(song("ok"), song("bad")), album)
        waitFor("ended") { d.libraryOf("nav").statusOf(album.key) is OfflineStatus.Failed }
        assertEquals(OfflineStatus.Failed(1, 2), d.libraryOf("nav").statusOf(album.key))
        assertTrue(dir.resolve("Downloads").listDirectoryEntries().none { it.name.endsWith(".part") }, "no half file left")
        server.broken.clear()
        d.download("nav", listOf(song("ok"), song("bad")), album)
        waitFor("retried") { d.libraryOf("nav").statusOf(album.key) == OfflineStatus.Downloaded }
    }

    @Test
    fun should_pickUpWhereItWas_when_theAppStartsAgain() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val d = downloads()
        d.attachTo({ "nav" })
        d.download("nav", listOf(song("s1")), album)
        waitFor("done") { d.libraryOf("nav").isDownloaded("s1") }
        server.gate = gate
        d.download("nav", listOf(song("s2")), album)
        waitFor("s2 under way") { d.index.value.songs.any { it.songId == "s2" && it.state == DownloadState.DOWNLOADING } }
        // Quit mid-song: the index is written as it was.
        d.close()
        // The cut-off request ends in the old (cancelled) run at once, though the server still holds the answer: it
        // deletes its part file and queues s2 again. Wait for that, not for "no part file" (none is written yet): a
        // run still going would write and delete the same part file the relaunch below downloads into.
        waitFor("the cut-off download stopped") { d.index.value.songs.single { it.songId == "s2" }.state != DownloadState.DOWNLOADING }
        server.gate = null
        gate.countDown()
        assertTrue(dir.resolve("Downloads").listDirectoryEntries().none { it.name.endsWith(".part") }, "no half file")
        // A new launch reads the index: s1 is kept, s2 is queued again.
        val again = DesktopDownloads(dir.resolve("Downloads"), null, saveDelayMs = 0)
        val states = again.index.value.songs.associate { it.songId to it.state }
        assertEquals(DownloadState.DONE, states["s1"])
        assertEquals(DownloadState.QUEUED, states["s2"])
        assertNotNull(again.downloadedFile(song("s1").track))
        again.attachTo({ "nav" })
        waitFor("s2 finished after the relaunch") { again.libraryOf("nav").isDownloaded("s2") }
        again.close()
    }

    @Test
    fun should_keepPlayedSongsAndDropTheOldest_when_theCacheIsFull() {
        val d = downloads(cacheMb = 1)
        val t = song("c1").track
        val url = MacStreams.streamUrl(t, StreamQuality.Kbps192)!!
        assertNull(d.cachedFile(url))
        d.cacheFill(t, url)
        waitFor("cached") { d.cachedFile(url) != null }
        assertTrue(d.cacheBytes.value > 0)
        // The same song at another quality is another entry; Original isn't cached yet.
        assertNull(d.cachedFile(MacStreams.streamUrl(t, StreamQuality.Original)!!))
        assertEquals("mp3", d.cachedFile(url)!!.name.substringAfterLast('.'))
        val uri = d.localUri(t, url, MacStreams::avPlayable)
        assertTrue(uri != null && uri.startsWith("file:"))
        d.setCacheLimit(0)
        waitFor("pruned past the limit") { d.cachedFile(url) == null }
        d.setCacheLimit(DownloadSettings.DEFAULT_CACHE_MB)
        d.cacheFill(t, url)
        waitFor("cached again") { d.cachedFile(url) != null }
        d.clearCache()
        assertNull(d.cachedFile(url))
        assertEquals(0L, d.cacheBytes.value)
    }

    @Test
    fun should_playTheFileWithItsGain_when_aQueuedSongIsDownloaded() {
        val d = downloads()
        d.attachTo({ "nav" })
        val gain = TrackReplayGain.of(-6f, -6f, 0.9f, 0.9f)
        val kept = song("s1", gain = gain)
        val streamed = song("s2", gain = gain)
        d.download("nav", listOf(kept), album)
        waitFor("downloaded") { d.libraryOf("nav").isDownloaded("s1") }
        val native = FakeMacPlayerNative()
        val player = MacDesktopPlayer(native)
        player.setLocalAudio(d)
        player.setReplayGainMode(ReplayGainMode.TRACK)
        player.play(listOf(kept.track, streamed.track), 0, 0)
        val items = native.queues.last().items
        assertTrue(items[0].startsWith("file:"), "the download plays from disk: $items")
        assertTrue(items[1].startsWith("http"), "the other one streams")
        val gains = native.gains.last()
        assertEquals(gains["s1"], gains[items[0]], "the file is leveled like its stream")
        assertTrue(gains.containsKey("s2"))
        assertEquals(native.queues.last().engine, MacEngine.AV)
    }

    @Test
    fun should_keepDownloadsInLocalAppData_when_onWindows() {
        val store = dir.resolve("Roaming/Yoin/store.json")
        val local = dir.resolve("Local/Yoin")
        assertEquals(local.resolve("Downloads"), DesktopDownloads.defaultDownloadsDir(store, local = true) { local })
        assertEquals(dir.resolve("Roaming/Yoin/Downloads"), DesktopDownloads.defaultDownloadsDir(store, local = false) { local })
    }

    @Test
    fun should_moveRoamingDownloadsOnce_when_theLocalFolderIsNew() {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        fun write(folder: Path, vararg songs: DownloadedSong) {
            Files.createDirectories(folder)
            Files.writeString(folder.resolve(DesktopDownloads.INDEX_FILE), json.encodeToString(OfflineIndex.serializer(), OfflineIndex(songs = songs.toList())))
            songs.forEach { s -> s.file?.let { Files.write(folder.resolve(it), byteArrayOf(1, 2, 3)) } }
        }
        fun name(id: String) = StreamKeys.fileName("k-$id") + ".mp3"
        fun done(id: String, title: String = id) =
            DownloadedSong(key = "k-$id", accountId = "nav", songId = id, title = title, state = DownloadState.DONE, file = name(id), suffix = "mp3", bytes = 3)
        val roaming = dir.resolve("Roaming/Downloads")
        val local = dir.resolve("Local/Downloads")
        write(roaming, done("s1"), done("s2", "old title"))
        Files.write(roaming.resolve("half.part"), byteArrayOf(9))
        write(local, done("s2", "new title"))

        assertEquals(local, DesktopDownloads.migrateDownloads(roaming, local))
        assertFalse(roaming.exists(), "the roaming folder goes once it's moved")
        assertEquals(setOf(name("s1"), name("s2"), DesktopDownloads.INDEX_FILE), local.listDirectoryEntries().map { it.name }.toSet())
        val merged = json.decodeFromString(OfflineIndex.serializer(), Files.readString(local.resolve(DesktopDownloads.INDEX_FILE)))
        assertEquals(listOf("s2" to "new title", "s1" to "s1"), merged.songs.map { it.songId to it.title }, "the local entry wins")

        // Next launch: nothing left to move.
        assertEquals(local, DesktopDownloads.migrateDownloads(roaming, local))
        // The new folder's downloads open as they were.
        val d = DesktopDownloads(local, null, dispatcher = kotlinx.coroutines.Dispatchers.IO)
        assertEquals(setOf("s1", "s2"), d.index.value.songs.filter { it.state == DownloadState.DONE }.map { it.songId }.toSet())
        d.close()
    }

    @Test
    fun should_keepUsingTheRoamingFolder_when_theLocalOneCantBeMade() {
        val roaming = dir.resolve("Roaming/Downloads")
        Files.createDirectories(roaming)
        Files.write(roaming.resolve("s1.mp3"), byteArrayOf(1))
        val blocked = dir.resolve("Local")
        Files.write(blocked, byteArrayOf(0)) // a file where the folder should go
        assertEquals(roaming, DesktopDownloads.migrateDownloads(roaming, blocked.resolve("Downloads")))
        assertTrue(roaming.resolve("s1.mp3").exists(), "nothing is lost")
    }
}
