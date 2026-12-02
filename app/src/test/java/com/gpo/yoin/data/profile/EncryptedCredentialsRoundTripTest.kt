package com.gpo.yoin.data.profile

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedCredentialsRoundTripTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encrypted_store_round_trip_preserves_credentials() {
        val tempDir = tempFolder.newFolder("yoin-enc-roundtrip")
        val codec = EncryptedProfileCredentialsCodec(InMemoryCredentialsCipher())
        val store = FileBackedProfileCredentialsStore(storageDir = tempDir, codec = codec)
        val original = ProfileCredentials.Subsonic(
            serverUrl = "https://music.example",
            username = "alice",
            password = "secret",
        )

        store.write("profile-1", original)
        val restored = store.read("profile-1")

        assertEquals(original, restored)
    }
}
