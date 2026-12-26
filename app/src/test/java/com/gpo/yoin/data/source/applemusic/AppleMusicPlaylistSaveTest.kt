package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.source.PlaylistNotSavableException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A catalog playlist saved to the library itself. Apple's 202 says nothing of whether it went in. */
class AppleMusicPlaylistSaveTest {
    private lateinit var server: MockWebServer
    private lateinit var source: AppleMusicSource
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** What the catalog playlist's `library` relationship answers, one read after another; the last one stays. */
    private var relationship = mutableListOf(MISSING)
    private var catalog: () -> MockResponse = { json("""{"data":[{"id":"$ID","type":"playlists"}]}""") }
    private var listed: () -> MockResponse = { json("""{"data":[]}""") }
    private var add = 202

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    return when (request.requestUrl!!.encodedPath) {
                        "/v1/me/storefront" -> json("""{"data":[{"id":"jp"}]}""")
                        "/v1/catalog/jp/playlists/$ID/library" ->
                            answer(if (relationship.size > 1) relationship.removeAt(0) else relationship.single())
                        "/v1/catalog/jp/playlists/$ID" -> catalog()
                        "/v1/me/library/playlists" -> listed()
                        "/v1/me/library" -> MockResponse().setResponseCode(add)
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        source = AppleMusicSource(
            ProfileCredentials.AppleMusic("https://token.test", "user"),
            api = AppleMusicApiClient({ "developer" }, { "user" }, baseUrl = server.url("/")),
        )
    }

    @After fun tearDown() = server.shutdown()

    private fun json(body: String) = MockResponse().setBody(body)

    private fun answer(how: Int) = when (how) {
        SAVED -> json("""{"data":[{"id":"p.saved","type":"library-playlists"}]}""")
        EMPTY -> json("""{"data":[]}""")
        else -> MockResponse().setResponseCode(how)
    }

    private fun inTheList() {
        listed = {
            json(
                """{"data":[{"id":"p.mine","type":"library-playlists","attributes":{"name":"Mine",""" +
                    """"playParams":{"id":"p.mine","kind":"playlist","globalId":"$ID"}}}]}""",
            )
        }
    }

    private val posts get() = requests.filter { it.method == "POST" }

    private suspend fun save(raw: String = ID) = source.savePlaylist(MediaId(MediaId.PROVIDER_APPLE_MUSIC, raw))

    @Test fun should_addThePlaylistItself_andWaitForItToShow_when_itIsNotInTheLibrary() = runTest {
        relationship = mutableListOf(MISSING, EMPTY, SAVED)

        assertEquals(LibraryMembership.Added, save().getOrThrow())

        val post = posts.single()
        assertEquals("/v1/me/library", post.requestUrl!!.encodedPath)
        assertEquals(ID, post.requestUrl!!.queryParameter("ids[playlists]"))
        assertEquals("user", post.getHeader("Music-User-Token"))
    }

    @Test fun should_addNothing_when_itIsInTheLibraryAlready() = runTest {
        relationship = mutableListOf(SAVED)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(LibraryMembership.Added, save("library:p.mine").getOrThrow())
        assertTrue(posts.isEmpty())
    }

    @Test fun should_addNothing_when_theLibrarysListHoldsIt() = runTest {
        inTheList()
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertTrue(posts.isEmpty())
    }

    @Test fun should_countTheListsWord_when_theRelationshipNeverShowsIt() = runTest {
        var asked = 0
        listed = { if (++asked == 1) json("""{"data":[]}""") else json("""{"data":[{"id":"p.1","type":"library-playlists","attributes":{"name":"A","playParams":{"globalId":"$ID"}}}]}""") }
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(1, posts.size)
    }

    @Test fun should_failThenSayItCannotBeSaved_when_appleAcceptsItAndLeavesItOut() = runTest {
        val first = save().exceptionOrNull()
        assertTrue("$first", first is java.io.IOException && first !is AppleMusicApiException)

        assertTrue(save().exceptionOrNull() is PlaylistNotSavableException)
        assertEquals("asked for once", 1, posts.size)
    }

    @Test fun should_beDone_when_itShowsAfterTheWait_andIsAskedForAgain() = runTest {
        assertTrue(save().isFailure)
        relationship = mutableListOf(SAVED)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(1, posts.size)
    }

    @Test fun should_bePending_when_acceptedAndTheLibraryCannotBeAsked() = runTest {
        relationship = mutableListOf(MISSING, 500)
        assertEquals(LibraryMembership.Pending, save().getOrThrow())
    }

    @Test fun should_sayItCannotBeSaved_when_theStorefrontDoesNotHaveIt_orAppleRefusesTheId() = runTest {
        catalog = { MockResponse().setResponseCode(404) }
        assertTrue(save().exceptionOrNull() is PlaylistNotSavableException)
        assertTrue(save("not-a-playlist").exceptionOrNull() is PlaylistNotSavableException)
        assertTrue(posts.isEmpty())

        catalog = { json("""{"data":[]}""") }
        add = 400
        assertTrue(save().exceptionOrNull() is PlaylistNotSavableException)
    }

    @Test fun should_failWithApplesReason_when_accessIsDenied_orTheServerFails() = runTest {
        for (status in listOf(403, 500)) {
            add = status
            assertTrue(save().exceptionOrNull() is AppleMusicApiException)
        }
        relationship = mutableListOf(403)
        val before = posts.size
        assertTrue(save().exceptionOrNull() is AppleMusicApiException)
        assertEquals(before, posts.size)
    }

    @Test fun should_neverDelete_when_saving() = runTest {
        relationship = mutableListOf(MISSING, SAVED)
        save()
        assertFalse(requests.any { it.method == "DELETE" })
    }

    private companion object {
        const val ID = "pl.u-shared"
        const val MISSING = 404
        const val SAVED = 200
        const val EMPTY = 204
    }
}
