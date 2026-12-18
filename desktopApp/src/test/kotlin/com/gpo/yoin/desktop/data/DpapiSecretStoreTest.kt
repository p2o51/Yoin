package com.gpo.yoin.desktop.data

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [DpapiSecretStore] with a stand-in for DPAPI (it runs on Windows only): one encrypted file per account, never plain. */
class DpapiSecretStoreTest {
    private val dir = Files.createTempDirectory("secrets")
    private val store = DpapiSecretStore(
        dir,
        protect = { b -> b.map { (it.toInt() xor 0x5a).toByte() }.toByteArray() },
        unprotect = { b -> b.map { (it.toInt() xor 0x5a).toByte() }.toByteArray() },
    )

    @Test
    fun keepsReadsAndDeletesASecretPerAccount() {
        assertNull(store.get("subsonic:1"))
        assertTrue(store.put("subsonic:1", """{"token":"t0k","salt":"s"}"""))
        assertTrue(store.put("spotify/2", "refresh"))
        assertEquals("""{"token":"t0k","salt":"s"}""", store.get("subsonic:1"))
        assertEquals("refresh", store.get("spotify/2"))
        val files = Files.list(dir).use { s -> s.toList() }
        assertEquals(2, files.size)
        files.forEach { f -> assertFalse("t0k" in Files.readAllBytes(f).decodeToString() || "refresh" in Files.readAllBytes(f).decodeToString(), "$f is plain") }
        assertTrue(files.none { '/' in it.fileName.toString() || ':' in it.fileName.toString() })
        store.delete("subsonic:1")
        assertNull(store.get("subsonic:1"))
        assertEquals("refresh", store.get("spotify/2"))
    }

    @Test
    fun aSecretThatCantBeDecryptedIsNone() {
        val broken = DpapiSecretStore(dir, protect = { it }, unprotect = { error("not this user's") })
        assertTrue(broken.put("a", "x").not())
        assertNull(broken.get("a"))
    }
}
