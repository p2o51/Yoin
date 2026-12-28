package com.gpo.yoin.data.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun should_giveBackAPlexSignIn_when_readFromTheStore() {
        val store = FileBackedProfileCredentialsStore(
            storageDir = tempFolder.newFolder("yoin-enc-plex"),
            codec = EncryptedProfileCredentialsCodec(InMemoryCredentialsCipher()),
        )
        val plex = plexCredentials()

        store.write("profile-1", plex)

        assertEquals(plex, store.read("profile-1"))
        assertFalse(plex.toString(), plex.toString().contains("token"))
    }

    private fun plexCredentials() = ProfileCredentials.Plex(
        accountToken = "account-token",
        userId = "uuid",
        userName = "mira",
        server = ProfileCredentials.Plex.Server(
            id = "0123456789abcdef",
            name = "Attic",
            owned = true,
            accessToken = "server-token",
            connections = listOf(ProfileCredentials.Plex.Connection("https://192-168-1-20.abc.plex.direct:32400", "LOCAL")),
        ),
        libraryId = "3",
        libraryTitle = "Music",
    )
}
