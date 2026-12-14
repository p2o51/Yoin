package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Apple Music's heart slot against a fake API ([AppleMusicTransport]): library membership read as Android
 * reads it (`/catalog/{sf}/songs/{id}/library`, a 404 meaning "not there" once the catalog has the song),
 * the add (`POST /v1/me/library?ids[songs]=…`, 202) confirmed by polling, sent once; no ratings, no favorites.
 */
class AppleMusicWritesTest {
    private object Tokens : AppleMusicTokenSource {
        override suspend fun developerToken() = "dev"
        override suspend fun userToken() = "user"
    }

    /** A storefront "jp" with catalog songs; [library] holds the catalog ids the user has. */
    private class FakeApi(val library: MutableSet<String> = mutableSetOf(), val addLandsAfterChecks: Int = 1) : AppleMusicTransport {
        val calls = mutableListOf<String>()
        private var checksSinceAdd = -1

        override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
            calls += "$method $path"
            assertEquals("dev", developerToken)
            assertEquals("user", userToken)
            val lib = Regex("/v1/catalog/jp/songs/(\\d+)/library").matchEntire(path)
            val song = Regex("/v1/catalog/jp/songs/(\\d+)").matchEntire(path)
            return when {
                path == "/v1/me/storefront" -> AppleMusicReply(200, """{"data":[{"id":"jp","type":"storefronts"}]}""")
                method == "POST" && path.startsWith("/v1/me/library?ids%5Bsongs%5D=") -> {
                    checksSinceAdd = 0
                    pendingAdd = path.substringAfter("=")
                    AppleMusicReply(202, "")
                }
                lib != null -> {
                    val id = lib.groupValues[1]
                    if (checksSinceAdd >= 0 && id == pendingAdd && ++checksSinceAdd > addLandsAfterChecks) library += id
                    if (id in library) {
                        AppleMusicReply(200, """{"data":[{"id":"i.$id","type":"library-songs"}]}""")
                    } else {
                        AppleMusicReply(404, """{"errors":[{"status":"404"}]}""")
                    }
                }
                song != null -> AppleMusicReply(200, """{"data":[{"id":"${song.groupValues[1]}","type":"songs"}]}""")
                else -> AppleMusicReply(500, "")
            }
        }

        var pendingAdd: String? = null
    }

    private fun item(id: String) = TrackItem(DesktopTrack(id, DesktopSource.APPLE_MUSIC, "t", "a"))

    @Test
    fun membershipIsReadFromTheLibraryRelationship() = runBlocking {
        val api = FakeApi(library = mutableSetOf("111"))
        val am = AppleMusicLibrary(Tokens, transport = api, confirmDelaysMs = listOf(0, 0, 0))
        assertEquals(LibraryMembership.ADDED, am.libraryMembership(item("111")))
        assertEquals(LibraryMembership.NOT_ADDED, am.libraryMembership(item("222")))
        assertTrue("GET /v1/catalog/jp/songs/222" in api.calls, "a 404 is only 'not there' once the catalog has the song")
        // A library song MusicKit knows no catalog id for is in the library: no call.
        val before = api.calls.size
        assertEquals(LibraryMembership.ADDED, am.libraryMembership(item("i.AbC")))
        assertEquals(before, api.calls.size)
    }

    @Test
    fun addPostsOnceAndPollsUntilAppleMusicHasIt() = runBlocking {
        val api = FakeApi(addLandsAfterChecks = 2)
        val am = AppleMusicLibrary(Tokens, transport = api, confirmDelaysMs = listOf(0, 0, 0, 0))
        assertEquals(LibraryMembership.ADDED, am.addToLibrary(item("333")))
        assertEquals(1, api.calls.count { it.startsWith("POST") })
        assertEquals("POST /v1/me/library?ids%5Bsongs%5D=333", api.calls.first { it.startsWith("POST") })
        // Already there: no second add.
        assertEquals(LibraryMembership.ADDED, am.addToLibrary(item("333")))
        assertEquals(1, api.calls.count { it.startsWith("POST") })
    }

    @Test
    fun anAddAppleMusicHasNotShownYetIsPendingAndIsNotSentAgain() = runBlocking {
        val api = FakeApi(addLandsAfterChecks = 100)
        val am = AppleMusicLibrary(Tokens, transport = api, confirmDelaysMs = listOf(0, 0))
        assertEquals(LibraryMembership.PENDING, am.addToLibrary(item("444")))
        assertEquals(LibraryMembership.PENDING, am.libraryMembership(item("444")))
        assertEquals(LibraryMembership.PENDING, am.addToLibrary(item("444")))
        assertEquals(1, api.calls.count { it.startsWith("POST") }, "rechecking an accepted add sends nothing")
    }

    @Test
    fun appleMusicTakesNoRatingAndNoFavorite() = runBlocking {
        val am = AppleMusicLibrary(Tokens, transport = FakeApi())
        assertEquals(HeartKind.LIBRARY_ADD, am.heart)
        assertFailsWith<UnsupportedOperationException> { am.setRating("1", 4) }
        assertFailsWith<UnsupportedOperationException> { am.setStarred(item("1"), true) }
        Unit
    }
}
