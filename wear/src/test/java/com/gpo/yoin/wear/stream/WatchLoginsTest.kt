package com.gpo.yoin.wear.stream

import com.gpo.yoin.shared.wear.WearLoginRules
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearSubsonicLogin
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WatchLoginsTest {

    /** Robolectric has no Android Keystore: a reversible stand-in that still keeps plaintext off the disk. */
    private class XorSealer : Sealer {
        override fun seal(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5A).toByte() }

        override fun open(sealed: ByteArray) = seal(sealed)
    }

    private val dir = Files.createTempDirectory("logins").toFile()
    private val file = File(dir, "watch_logins.sealed")
    private val stamp = WearLoginRules.stamp("https://music.example.net", "gpo")
    private val login = WearSubsonicLogin("p1", "https://music.example.net", "gpo", "0123456789abcdeftoken", "c19b2dsalt", stamp)

    @Test
    fun should_keepTheGrantSealed_when_writtenToDisk() {
        WatchLogins(file, XorSealer()).put(login)
        val onDisk = file.readText()
        assertFalse(onDisk.contains(login.token))
        assertFalse(onDisk.contains("gpo"))
        // A fresh store (process restart) reads it back.
        assertEquals(login, WatchLogins(file, XorSealer()).get("p1"))
    }

    @Test
    fun should_forgetTheGrant_when_theAccountIsRemovedOrChangedOnThePhone() {
        val store = WatchLogins(file, XorSealer())
        store.put(login)
        store.put(login.copy(profileId = "p2"))
        val profiles = listOf(WearProfile("p1", "gpo", null, "subsonic", watchPlayable = true, loginStamp = stamp))
        assertEquals(setOf("p2"), store.retain(profiles, listKnown = true))
        assertEquals(setOf("p1"), store.logins.value.keys)
        assertEquals(setOf("p1"), store.retain(listOf(profiles[0].copy(loginStamp = "elsewhere")), listKnown = true))
        assertFalse(file.exists())
    }

    @Test
    fun should_startOver_when_theSealedFileCantBeOpened() {
        file.writeText("not base64 at all ***")
        val store = WatchLogins(file, XorSealer())
        assertNull(store.get("p1"))
        assertFalse(file.exists())
        store.put(login)
        assertTrue(file.exists())
    }
}
