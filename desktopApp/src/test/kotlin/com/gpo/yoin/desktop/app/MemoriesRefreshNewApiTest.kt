package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.memories.MacMemories
import com.gpo.yoin.desktop.data.memories.MemoryProseLanguage
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

/** Memories read again in place: what is on the table stays there. */
class MemoriesRefreshNewApiTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun key(album: String) = "album:nav:subsonic:$album"

    @Test
    fun theCardShownStaysWhenItsReviewIsTakenAwayElsewhere() {
        FakeSubsonicServer().apply { albumCount = 3; songsPerAlbum = 6 }.use { server ->
            val store = LocalStore(null)
            val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
            store.update {
                it.copy(
                    accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", server.url, "demo")),
                    activeAccountId = "nav",
                    albumRatings = listOf("al-0000", "al-0001").map { a -> AlbumRatingRecord("nav", "subsonic", a, 9f, "Words.", 1_000L, 1_000L) },
                )
            }
            store.settings { it.copy(volume = 0f) }
            val app = YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
            val memories = app.memories
            runBlocking {
                memories.open(key("al-0001"))
                val dealt = memories.deck
                assertEquals(listOf(key("al-0001"), key("al-0000")), dealt)
                val following = launch { memories.follow() }
                store.setAlbumReview("nav", "subsonic", "al-0001", null, now = NOW)
                store.setAlbumReview("nav", "subsonic", "al-0002", "New words.", now = NOW)
                withTimeout(15_000) { while (memories.pool.orEmpty().none { it.ref.key == key("al-0002") }) delay(20) }
                following.cancel()
                assertTrue(memories.pool.orEmpty().none { it.ref.key == key("al-0001") }, "no longer a Memory")
                assertEquals(dealt + key("al-0002"), memories.deck)
                assertEquals(0, memories.page)
                assertNotNull(memories.resolve(store.data.value, key("al-0001"), MemoryProseLanguage.EN), "its card can still be drawn")
                // Back from a page: the same deck at the same card.
                memories.page = 1
                val table = memories.deck
                memories.open()
                assertEquals(table, memories.deck)
                assertEquals(1, memories.page)
            }
        }
    }

    @Test
    fun albumsThatCouldNotBeRead_areAskedForAgainOnlyOnceTheLibraryIsReadAgain() {
        FakeSubsonicServer().apply { albumCount = 0; songsPerAlbum = 6 }.use { server ->
            val store = LocalStore(null)
            val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
            store.update {
                it.copy(
                    accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", server.url, "demo")),
                    activeAccountId = "nav",
                    albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "al-0000", 9f, "Words.", 1_000L, 1_000L)),
                    // Its name while the server doesn't answer for it.
                    albumNotes = mapOf("subsonic:album:al-0000" to listOf(Note(id = "a1", text = "x", accountId = "nav", title = "Harbor Lights", createdAt = 1_000L))),
                )
            }
            store.settings { it.copy(volume = 0f) }
            val app = YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
            val memories = app.memories
            fun songs() = memories.pool.orEmpty().single().detail?.tracks?.size
            runBlocking {
                memories.open()
                assertEquals(null, songs())
                val asked = server.albumCalls.size
                // Something else changes: the pool is read again, the album isn't.
                store.setAlbumReview("nav", "subsonic", "al-0000", "Other words.", now = NOW)
                memories.open()
                assertEquals(asked, server.albumCalls.size)
                server.albumCount = 1
                app.reload()
                // Left for another page before the album is read: that page asks for it, without waiting for the first to end.
                val gate = CountDownLatch(1)
                server.albumGate = gate
                val left = launch { memories.open() }
                withTimeout(10_000) { while (server.albumCalls.size == asked) delay(10) }
                left.cancel()
                val next = launch { memories.open() }
                yield()
                gate.countDown()
                joinAll(left, next)
                assertEquals(6, songs())
            }
        }
    }

    @Test
    fun homesHandKeepsItsOrderAndTheCardInFront() {
        assertEquals(listOf("a", "b", "c", "d", "e"), MacMemories.hand(emptyList(), null, listOf("a", "b", "c", "d", "e", "f")))
        // A new best album joins at the end; the ones on the table stay in order.
        assertEquals(listOf("a", "b", "new"), MacMemories.hand(listOf("a", "b"), "b", listOf("new", "b", "a")))
        // With five on the table the least gives way, but never the one in front.
        assertEquals(listOf("a", "b", "c", "e", "new"), MacMemories.hand(listOf("a", "b", "c", "d", "e"), "e", listOf("new", "a", "b", "c", "d", "e")))
        // No longer a Memory: it goes even from the front.
        assertEquals(listOf("b"), MacMemories.hand(listOf("a", "b"), "a", listOf("b")))
    }

    private companion object {
        const val NOW = 1_790_000_000_000L
    }
}
