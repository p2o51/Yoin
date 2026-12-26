package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * The password changed on the server: signing in again as the same user takes the account that is there (its id, so its
 * scores and reviews) and gives it the new password, instead of adding a second one.
 */
class SignInAgainTest {
    private val server = FakeSubsonicServer()
    private val secrets = InMemorySecretStore()
    private val old = SubsonicSecret("old-token", "old-salt").encode()

    @AfterTest
    fun tearDown() = server.close()

    private fun app(vararg accounts: Account, active: String): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(
                accounts = accounts.toList(), activeAccountId = active,
                localRatings = listOf(LocalRating("nav", "subsonic", "song-1", 8f, 4, needsSync = false, updatedAt = 1)),
            )
        }
        store.setAlbumReview("nav", "subsonic", "al-0000", "Best on a night ferry.", now = 1)
        accounts.forEach { secrets.put(it.id, old) }
        return YoinApp(store, secrets, NoAppleMusicTokens, FakeDesktopPlayer())
    }

    /** Subsonic's token: md5(password + salt). */
    private fun token(password: String, salt: String) = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest((password + salt).toByteArray()))

    private fun account(id: String, username: String = "demo", createdAt: Long? = 1) =
        Account(id, AccountKind.SUBSONIC, "Navidrome · $username", server.url, username, createdAt = createdAt)

    @Test
    fun theSameUserOnTheSameServerKeepsTheAccountAndItsScores() = runBlocking {
        val app = app(account("nav", createdAt = null), account("other", username = "guest"), active = "nav")
        // As typed the second time: a slash at the end, spaces around the name.
        assertNull(app.signInSubsonic("${server.url}/", " demo ", "new password"))

        val data = app.store.data.value
        assertEquals(listOf("nav", "other"), data.accounts.map { it.id }, "no second account")
        assertEquals("nav", data.activeAccount?.id)
        assertNull(data.accounts.first().createdAt)
        assertEquals(8f, data.ratings["subsonic:song-1"])
        assertEquals("Best on a night ferry.", data.albumRatingRow("nav", "subsonic", "al-0000")?.review)
        // The new password is the one kept, the other account's sign-in is its own.
        val secret = assertNotNull(SubsonicSecret.decode(secrets.get("nav")))
        assertEquals(token("new password", secret.salt), secret.token)
        assertEquals(old, secrets.get("other"))
        assertNotNull(app.library.value)
        Unit
    }

    @Test
    fun theLibrarysSongsStreamWithTheNewPassword() = runBlocking {
        server.albumCount = 1
        val app = app(account("nav"), active = "nav")
        suspend fun songs(): List<String> {
            app.libraryFeed.open()
            return withTimeout(10_000) {
                app.libraryFeed.state.first { !it.refreshing && it.contents?.songs?.isNotEmpty() == true }
            }.contents!!.songs.mapNotNull { it.track.streamUrl }
        }
        assertTrue(songs().all { "old-token" in it })
        assertNull(app.signInSubsonic(server.url, "demo", "new password"))
        val token = assertNotNull(SubsonicSecret.decode(secrets.get("nav"))).token
        val now = songs()
        assertTrue(now.isNotEmpty() && now.all { token in it }, "no address of the last sign-in: $now")
    }

    @Test
    fun ofTwoAlreadyThereTheOneInUseIsSignedInAndNoneGoes() = runBlocking {
        val app = app(account("nav", createdAt = 1), account("nav-2", createdAt = 2), active = "nav-2")
        assertNull(app.signInSubsonic(server.url, "demo", "new password"))
        val data = app.store.data.value
        assertEquals(listOf("nav", "nav-2"), data.accounts.map { it.id })
        assertEquals("nav-2", data.activeAccount?.id)
        assertNotEquals(old, secrets.get("nav-2"))
        assertTrue(data.localRatings.any { it.accountId == "nav" }, "the older account's scores stay")
    }
}
