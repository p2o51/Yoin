package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryCache
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImages
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * YOI-61 phase 4 unit tests: CoverImages size bucketing + cross-bucket hit + in-flight deduplication,
 * 0 ms localSearch + mergeSearchHits, LibraryCache keptAlbums caching, and LocalStore fast-path updates.
 */
class DesktopFeel4Test {
    private fun pngBytes(w: Int = 320, h: Int = 320, color: Int = 0xFF3B6EA5.toInt()): ByteArray {
        return Surface.makeRasterN32Premul(w, h).use { s ->
            Paint().use { p ->
                p.color = color
                s.canvas.drawRect(Rect.makeWH(w.toFloat(), h.toFloat()), p)
            }
            s.makeImageSnapshot().use { img ->
                img.encodeToData(EncodedImageFormat.PNG)!!.bytes
            }
        }
    }

    @Test
    fun coverImagesDeduplicatesInFlightAndHitsAcrossBuckets() = runBlocking {
        CoverImages.clearMemoryForTests()
        val hits = AtomicInteger(0)
        val payload = pngBytes(400, 400)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cover") { ex ->
            hits.incrementAndGet()
            Thread.sleep(60)
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/cover?id=test1&t=abc&s=xyz"
            // 8 concurrent callers for different sizes in the same bucket (256) share 1 HTTP fetch & 1 decode.
            val results = (0 until 8).map { i ->
                async { CoverImages.load(url, 180 + i * 5) }
            }.awaitAll()
            assertEquals(8, results.count { it != null })
            assertEquals(1, hits.get(), "concurrent callers for the same cover must share one HTTP request")

            // Exact bucket hit for another size inside 256 bucket.
            assertNotNull(CoverImages.cached(url, 220))
            // Cross-bucket fallback: requesting 512 bucket returns the 256 bitmap immediately (exact = false).
            val fallback = CoverImages.cachedOrBest(url, 480)
            assertNotNull(fallback)
            assertEquals(false, fallback.second, "smaller cached bucket provides instant frame-0 fallback")

            // Upgrading to 512 bucket reuses encoded bytes (still 1 HTTP request total!).
            assertNotNull(CoverImages.load(url, 480))
            assertEquals(1, hits.get(), "bucket upgrade reuses in-memory encoded bytes without another HTTP fetch")
            // Now requesting 128 bucket returns a sharper >= 128 cached bitmap directly (exact = true).
            val sharper = CoverImages.cachedOrBest(url, 112)
            assertNotNull(sharper)
            assertEquals(true, sharper.second)

            // Seed is cached synchronously once computed.
            val seed = CoverImages.seed(url)
            assertNotNull(seed)
            assertTrue(CoverImages.hasSeed(url))
            assertEquals(seed, CoverImages.cachedSeed(url))
            // Auth params are stripped consistently by fast diskName.
            val sameWithDifferentToken = "http://127.0.0.1:${server.address.port}/cover?id=test1&t=other&s=999"
            assertEquals(CoverImages.diskName(url), CoverImages.diskName(sameWithDifferentToken))
        } finally {
            server.stop(0)
            CoverImages.clearMemoryForTests()
        }
    }

    @Test
    fun localSearchRanksPrefixBeforeContainsAndMergesWithoutDuplicates() {
        val a1 = LibraryItem("a1", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")
        val a2 = LibraryItem("a2", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Cold Harbor", "The Meridians")
        val ar1 = LibraryItem("ar1", ItemKind.ARTIST, DesktopSource.SUBSONIC, "Harbor Band")
        val pl1 = LibraryItem("p1", ItemKind.PLAYLIST, DesktopSource.SUBSONIC, "Late Harbor Mix")
        val s1 = TrackItem(DesktopTrack("s1", DesktopSource.SUBSONIC, "Harbor Walk", "Kiri Ono", "Harbor Lights"))
        val s2 = TrackItem(DesktopTrack("s2", DesktopSource.SUBSONIC, "Night Ferry", "Kiri Ono", "Harbor Lights"))
        val contents = LibraryContents(
            recent = emptyList(),
            albums = listOf(a2, a1),
            artists = listOf(ar1),
            playlists = listOf(pl1),
            songs = listOf(s2, s1),
            favorites = SearchHits(),
        )

        val local = localSearch("harbor", contents)
        assertEquals(listOf("a1", "a2"), local.albums.map { it.id }, "prefix match ranks before substring match")
        assertEquals(listOf("s1", "s2"), local.songs.map { it.track.id }, "song title prefix ranks before album substring")
        assertEquals(listOf("ar1"), local.artists.map { it.id })
        assertEquals(listOf("p1"), local.playlists.map { it.id })

        val a3 = LibraryItem("a3", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Echo", "Ada Vale")
        val merged = mergeSearchHits(local, SearchHits(albums = listOf(a3, a1)))
        assertEquals(listOf("a3", "a1", "a2"), merged.albums.map { it.id }, "remote order kept first, local extras kept without duplicates")
        assertEquals(listOf("s1", "s2"), merged.songs.map { it.track.id })
    }

    @Test
    fun localStoreSkipsMigrationOnHotUpdatesYetMigratesNewAccountsAndOrphans() {
        val store = LocalStore(null)
        // Hot update when nothing is pending preserves exact data cleanly.
        store.update { d -> d.copy(libraryOpens = d.libraryOpens + ("subsonic:album:a1" to 1000L)) }
        assertEquals(1000L, store.data.value.libraryOpens["subsonic:album:a1"])

        // Adding an orphan note + an account still runs migration properly.
        val acct = Account("acc-1", AccountKind.SUBSONIC, "Demo", "http://127.0.0.1:4996", "demo")
        store.update { d ->
            d.copy(
                accounts = listOf(acct),
                activeAccountId = acct.id,
                notes = mapOf("subsonic:s1" to listOf(Note("n1", 0L, "hello", 10L, accountId = null))),
            )
        }
        assertEquals("acc-1", store.data.value.notes["subsonic:s1"]?.single()?.accountId)
    }

    @Test
    fun libraryCacheKeptAlbumsCachesDiskReadsAndInvalidatesOnForget() {
        val dir = Files.createTempDirectory("yoin-libcache-test")
        try {
            val cache = LibraryCache(dir)
            val album = LibraryItem("al-1", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")
            cache.write("acc-1", DesktopSource.SUBSONIC, LibraryContents(emptyList(), listOf(album), emptyList(), emptyList(), emptyList(), SearchHits()))
            // New instance reads from disk once and caches in memory.
            val fresh = LibraryCache(dir)
            assertEquals(listOf("al-1"), fresh.keptAlbums("acc-1").map { it.id })
            // Delete the file on disk: cached keptAlbums still answers from memory without touching disk.
            Files.list(dir).use { it.forEach(Files::deleteIfExists) }
            assertEquals(listOf("al-1"), fresh.keptAlbums("acc-1").map { it.id })
            // Forget clears the cache.
            fresh.forget("acc-1")
            assertTrue(fresh.keptAlbums("acc-1").isEmpty())
            assertNull(fresh.keptAlbums("acc-1").firstOrNull())
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
