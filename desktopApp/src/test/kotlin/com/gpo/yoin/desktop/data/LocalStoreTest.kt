package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalStoreTest {
    private fun snap(id: String) = TrackSnapshot(id, DesktopSource.SUBSONIC, "t", "a")

    @Test
    fun theSameSongWithinTenMinutesIsOnePlay() {
        val s = LocalStore(null)
        s.recordPlay(PlayRecord(snap("1"), playedAt = 1_000))
        s.recordPlay(PlayRecord(snap("1"), playedAt = 60_000))
        s.recordPlay(PlayRecord(snap("2"), playedAt = 70_000))
        s.recordPlay(PlayRecord(snap("2"), playedAt = 70_000 + 11 * 60_000))
        assertEquals(listOf("2", "2", "1"), s.data.value.plays.map { it.track.id })
    }

    @Test
    fun aRatingRowIsOnePerSongAndSyncsOnlyWhileItHoldsThatScore() {
        val s = LocalStore(null)
        s.update { it.copy(accounts = listOf(Account("n", AccountKind.SUBSONIC, "N")), activeAccountId = "n") }
        s.putRating(LocalRating("n", "subsonic", "1", 7f, 4, needsSync = true, updatedAt = 1))
        s.putRating(LocalRating("n", "subsonic", "1", 9f, 5, needsSync = true, updatedAt = 2))
        assertEquals(1, s.data.value.localRatings.size)
        assertEquals(9f, s.data.value.ratings["subsonic:1"])
        assertTrue(!s.markRatingSynced("n", "subsonic", "1", 7f), "a late answer about an older score")
        assertEquals(listOf("1"), s.ratingsNeedingSync("n", "subsonic").map { it.songId })
        assertTrue(s.markRatingSynced("n", "subsonic", "1", 9f))
        assertTrue(s.ratingsNeedingSync("n", "subsonic").isEmpty())
        s.putRating(LocalRating("n", "subsonic", "1", null, 0, needsSync = true, updatedAt = 3))
        assertTrue("subsonic:1" !in s.data.value.ratings, "a clear is no score")
    }

    @Test
    fun savesOwnerOnlyAndReadsBack() {
        val dir = Files.createTempDirectory("yoin-store")
        val f = dir.resolve("store.json")
        val s = LocalStore(f)
        s.update { it.copy(accounts = listOf(Account("n", AccountKind.SUBSONIC, "N")), activeAccountId = "n") }
        s.putRating(LocalRating("n", "subsonic", "1", 8.6f, 4, needsSync = true, updatedAt = 5))
        s.addNote("subsonic:1", Note(atMs = 1000, text = "hi"))
        s.flush()
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f)))
        val again = LocalStore(f)
        assertEquals(LocalRating("n", "subsonic", "1", 8.6f, 4, needsSync = true, updatedAt = 5), again.data.value.localRatings.single())
        assertEquals(8.6f, again.data.value.ratings["subsonic:1"])
        assertEquals("hi", again.data.value.notes["subsonic:1"]!!.single().text)
    }

    @Test
    fun inMemorySecretsRoundTrip() {
        val s = InMemorySecretStore()
        assertTrue(s.put("a", "x"))
        assertEquals("x", s.get("a"))
        s.delete("a")
        assertEquals(null, s.get("a"))
    }
}
