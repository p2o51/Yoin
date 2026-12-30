package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.AlbumNotSavableException
import com.gpo.yoin.data.source.LibraryAddUnconfirmedException
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A whole album put into the library. Apple's 202 says nothing of whether it, or all of it, went in. */
class AppleMusicAlbumSaveTest {
    private lateinit var server: MockWebServer
    private lateinit var source: AppleMusicSource
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** The catalog's songs; those in [unreleased] are listed and not offered yet. */
    private var songs = listOf("1", "2", "3")
    private var unreleased = emptySet<String>()

    /** What the library has of them, one read after another; the last one stays. Null: Apple fails the read. */
    private var library: MutableList<List<String>?> = mutableListOf(emptyList())
    private var reading: List<String> = emptyList()
    private var catalogStatus = 200
    private var add: () -> MockResponse = { MockResponse().setResponseCode(202) }

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    return when (request.requestUrl!!.encodedPath) {
                        "/v1/me/storefront" -> json("""{"data":[{"id":"jp"}]}""")
                        "/v1/catalog/jp/albums/$ID/library" -> relationship()
                        "/v1/me/library/albums/l.copy/tracks" -> json("""{"data":[${reading.joinToString(",", transform = ::copyOf)}]}""")
                        "/v1/catalog/jp/albums/$ID" -> if (catalogStatus == 200) catalog() else status(catalogStatus)
                        "/v1/me/library" -> add()
                        else -> status(404)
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

    private fun status(code: Int) = MockResponse().setResponseCode(code)

    /** Apple answers 404 while the library has nothing of the album, and its library album from the first song on. */
    private fun relationship(): MockResponse {
        reading = (if (library.size > 1) library.removeAt(0) else library.single()) ?: return status(500)
        return if (reading.isEmpty()) status(404) else json("""{"data":[{"id":"l.copy","type":"library-albums"}]}""")
    }

    private fun catalog(): MockResponse {
        val tracks = songs.joinToString(",") { id ->
            val offered = if (id in unreleased) "" else ""","playParams":{"id":"$id","kind":"song"}"""
            """{"id":"$id","type":"songs","attributes":{"name":"S$id","url":"https://music.apple.com/jp/song/$id"$offered}}"""
        }
        return json(
            """{"data":[{"id":"$ID","type":"albums","attributes":{"name":"A","trackCount":${songs.size}},""" +
                """"relationships":{"tracks":{"data":[$tracks]}}}]}""",
        )
    }

    private fun copyOf(id: String) =
        """{"id":"i.$id","type":"library-songs","attributes":{"name":"S$id","playParams":{"id":"i.$id","catalogId":"$id"}}}"""

    private val posts get() = requests.filter { it.method == "POST" }

    private fun id(raw: String) = MediaId(MediaId.PROVIDER_APPLE_MUSIC, raw)

    private suspend fun save(raw: String = ID) = source.saveAlbum(Album(id(raw), "A", null, null, null, null, null, null, null))

    private suspend fun read(raw: String = ID) = source.albumInLibrary(id(raw))

    @Test fun should_sendTheAlbumInOneRequest_andWaitForAllOfIt_when_itIsNotInTheLibrary() = runTest {
        library = mutableListOf(emptyList(), emptyList(), listOf("1"), listOf("1", "2", "3"))

        assertEquals(LibraryMembership.Added, save().getOrThrow())

        val post = posts.single()
        assertEquals("/v1/me/library", post.requestUrl!!.encodedPath)
        assertEquals(ID, post.requestUrl!!.queryParameter("ids[albums]"))
        assertEquals("user", post.getHeader("Music-User-Token"))
        assertFalse(requests.any { it.method == "DELETE" })
    }

    @Test fun should_sendNothing_when_allOfItIsThere() = runTest {
        library = mutableListOf(songs)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(LibraryMembership.Added, save("library:l.mine").getOrThrow())
        assertTrue(posts.isEmpty())
    }

    @Test fun should_notCallAPartOfItTheAlbum_andStillAddTheRest() = runTest {
        library = mutableListOf(listOf("2"))
        assertEquals(AlbumInLibrary(LibraryMembership.NotAdded, setOf(id("2"))), read().getOrThrow())

        library = mutableListOf(listOf("2"), listOf("2"), songs)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(1, posts.size)
    }

    @Test fun should_countOnlyWhatCanBeInALibrary_when_someSongsAreStillToComeOut() = runTest {
        unreleased = setOf("3")
        library = mutableListOf(listOf("1", "2"))
        assertEquals(LibraryMembership.Added, read().getOrThrow().membership)
        library = mutableListOf(listOf("1"))
        assertEquals(LibraryMembership.NotAdded, read().getOrThrow().membership)
    }

    @Test fun should_failThenSayItCannotBeSaved_when_appleAcceptsItAndLeavesItOut() = runTest {
        assertTrue(save().exceptionOrNull() is LibraryAddUnconfirmedException)
        assertTrue(save().exceptionOrNull() is AlbumNotSavableException)
        assertEquals("asked for once", 1, posts.size)
    }

    @Test fun should_beDone_when_itShowsAfterTheWait_andIsAskedForAgain() = runTest {
        assertTrue(save().isFailure)
        library = mutableListOf(songs)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(1, posts.size)

        // Removed in Apple Music since: it can be added again.
        library = mutableListOf(emptyList(), songs)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
        assertEquals(2, posts.size)
    }

    @Test fun should_sayItCannotBeSaved_when_theStorefrontDoesNotHaveIt_orAppleRefusesTheId() = runTest {
        catalogStatus = 404
        assertTrue(save().exceptionOrNull() is AlbumNotSavableException)
        assertTrue(save("not-an-album").exceptionOrNull() is AlbumNotSavableException)
        assertTrue(posts.isEmpty())

        catalogStatus = 200
        for (status in listOf(400, 404)) {
            add = { status(status) }
            assertTrue(save().exceptionOrNull() is AlbumNotSavableException)
        }
    }

    @Test fun should_failWithApplesReason_when_accessIsDenied_orTheServerFails() = runTest {
        for (status in listOf(403, 500)) {
            add = { status(status) }
            assertTrue(save().exceptionOrNull() is AppleMusicApiException)
        }
    }

    @Test fun should_sendOnce_when_savedTwiceAtOnce() = runTest {
        library = mutableListOf(emptyList(), emptyList(), songs)
        val both = List(2) { async { save().getOrThrow() } }.awaitAll()
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.Added), both)
        assertEquals(1, posts.size)
    }

    @Test fun should_failAndSendNothing_when_offline() = runTest {
        server.shutdown()
        assertTrue(save().exceptionOrNull() is IOException)
        assertTrue(read().isFailure)
        assertTrue(posts.isEmpty())
    }

    @Test fun should_fail_when_theConnectionGoesDuringTheAdd() = runTest {
        add = { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
        assertTrue(save().exceptionOrNull() is IOException)
    }

    @Test fun should_bePending_when_acceptedAndTheLibraryCannotBeAsked() = runTest {
        library = mutableListOf(emptyList(), null)
        assertEquals(LibraryMembership.Pending, save().getOrThrow())
    }

    @Test fun should_getOverOneFailedRead_when_waitingForTheAlbum() = runTest {
        library = mutableListOf(emptyList(), null, songs)
        assertEquals(LibraryMembership.Added, save().getOrThrow())
    }

    @Test fun should_countByApplesOwnTotal_when_theSongsDidNotAllComeAlong() = runTest {
        songs = List(301) { "${it + 1}" }
        val listed = songs
        server.dispatcher.let { base ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.requestUrl!!.encodedPath == "/v1/catalog/jp/albums/$ID") {
                        json(
                            """{"data":[{"id":"$ID","type":"albums","attributes":{"name":"A","trackCount":301},"relationships":""" +
                                """{"tracks":{"next":"/v1/catalog/jp/albums/$ID/tracks?offset=300","data":[{"id":"1","type":"songs"}]}}}]}""",
                        )
                    } else {
                        base.dispatch(request)
                    }
            }
        }
        library = mutableListOf(listed.dropLast(1))
        assertEquals(LibraryMembership.NotAdded, read().getOrThrow().membership)
        library = mutableListOf(listed)
        assertEquals(LibraryMembership.Added, read().getOrThrow().membership)
    }

    private companion object {
        const val ID = "1440857781"
    }
}
