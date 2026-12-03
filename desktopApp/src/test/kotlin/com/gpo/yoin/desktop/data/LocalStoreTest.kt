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
    fun scoresClampAndClear() {
        val s = LocalStore(null)
        s.setRating("k", 12f)
        assertEquals(10f, s.data.value.ratings["k"])
        s.setRating("k", null)
        assertTrue("k" !in s.data.value.ratings)
    }

    @Test
    fun savesOwnerOnlyAndReadsBack() {
        val dir = Files.createTempDirectory("yoin-store")
        val f = dir.resolve("store.json")
        val s = LocalStore(f)
        s.toggleLike("subsonic:1")
        s.addNote("subsonic:1", Note(atMs = 1000, text = "hi"))
        s.flush()
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f)))
        val again = LocalStore(f)
        assertTrue("subsonic:1" in again.data.value.likes)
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
