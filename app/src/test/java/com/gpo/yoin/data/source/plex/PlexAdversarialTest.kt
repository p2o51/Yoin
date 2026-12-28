package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.profile.InMemoryActiveIdStore
import com.gpo.yoin.data.profile.InMemoryProfileCredentialsStore
import com.gpo.yoin.data.profile.InMemoryProfileDao
import com.gpo.yoin.data.profile.PlaintextProfileCredentialsCodec
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.player.scrobble.PendingScrobble
import com.gpo.yoin.player.scrobble.PendingScrobbleStore
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.player.scrobble.SourceScrobbleTarget
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import com.gpo.yoin.testutil.FakePlexServer.Companion.rawId
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Races, refusals and bad luck around a Plex account: its session, covers, search and plays. */
class PlexAdversarialTest {
    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cover = PlexUrls.cover("p1", SERVER_ID, "/library/metadata/265/thumb/1", 300)!!
    private val deadAddress = server.credentials().let {
        it.copy(server = it.server.copy(connections = listOf(ProfileCredentials.Plex.Connection("http://127.0.0.1:1", "LOCAL"))))
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun sessions(
        credentials: ProfileCredentials.Plex = server.credentials(),
        onRenewed: suspend () -> Unit = {},
        onSignedOut: suspend () -> Unit = {},
    ) = PlexSessions(server.http, scope, { credentials.takeIf { _ -> it == "p1" } }, { _, _ -> onRenewed() }, { onSignedOut() })

    private fun PlexSessions.load(url: String = cover): Int =
        imageCalls(OkHttpClient()).newCall(Request.Builder().url(url).build()).execute().use { it.code }

    // --------------------------------------------------------------- session

    @Test
    fun should_useTheNewToken_when_aRefusalArrivesAfterTheNetworkChanged() = runBlocking {
        val sessions = sessions()
        val session = sessions.of("p1")!!
        session.client()
        val asked = AtomicInteger()
        server.instead = {
            if (it.path == "/library/sections/all" && asked.getAndIncrement() == 0) {
                MockResponse().setResponseCode(401).setHeadersDelay(300, TimeUnit.MILLISECONDS)
            } else {
                null
            }
        }
        val slow = async(Dispatchers.IO) { runCatching { session.call { it.libraries() } }.exceptionOrNull() }
        withTimeout(5_000) { while (asked.get() == 0) delay(5) }
        sessions.onNetworkChanged()
        session.client()
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"

        val tries = listOf(slow.await()) + List(3) { runCatching { session.call { it.libraries() } }.exceptionOrNull() }

        assertEquals("the renewed sign-in must work", List(4) { null }, tries)
    }

    @Test
    fun should_findTheServerLater_when_keepingItsNewAddressFailedOnce() = runBlocking {
        var full = true
        val sessions = sessions(deadAddress, onRenewed = { if (full) throw IOException("No space left on device") })
        val session = sessions.of("p1")!!
        runCatching { session.client() }
        full = false

        val next = runCatching { session.client() }.exceptionOrNull()
        sessions.onNetworkChanged()
        val afterNetworkChange = runCatching { session.client() }.exceptionOrNull()

        assertEquals(listOf(null, null), listOf(next, afterNetworkChange))
    }

    @Test
    fun should_failOnlyTheCover_when_theRenewedTokenCantBeKept() {
        // Keystore errors are runtime exceptions; OkHttp throws those on from its own thread, which ends the app.
        val sessions = sessions(server.credentials(), onRenewed = { throw java.security.ProviderException("Keystore operation failed") })
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"

        val error = runCatching { sessions.load() }.exceptionOrNull()

        assertTrue("$error", error == null || error is IOException)
    }

    @Test
    fun should_answerTheOthers_when_oneWaiterGivesUp() = runBlocking {
        server.instead = {
            if (it.path == "/identity") {
                MockResponse().setBody("""{"MediaContainer":{"machineIdentifier":"$SERVER_ID"}}""").setHeadersDelay(300, TimeUnit.MILLISECONDS)
            } else {
                null
            }
        }
        val session = sessions().of("p1")!!
        val first = launch(Dispatchers.IO) { session.client() }
        withTimeout(5_000) { while (server.asked("/identity").isEmpty()) delay(5) }
        val others = List(4) { async(Dispatchers.IO) { session.client() } }

        first.cancel()

        assertEquals(1, others.awaitAll().distinct().size)
        assertEquals(1, server.asked("/identity").size)
    }

    @Test
    fun should_lookOnceMore_when_theNetworkChangesDuringTheSearch() = runBlocking {
        val asked = AtomicInteger()
        server.instead = {
            if (it.path == "/identity" && asked.incrementAndGet() == 1) {
                MockResponse().setBody("""{"MediaContainer":{"machineIdentifier":"$SERVER_ID"}}""").setHeadersDelay(300, TimeUnit.MILLISECONDS)
            } else {
                null
            }
        }
        val sessions = sessions()
        val session = sessions.of("p1")!!
        val found = async(Dispatchers.IO) { session.client() }
        withTimeout(5_000) { while (asked.get() == 0) delay(5) }

        sessions.onNetworkChanged()

        assertEquals(server.url, found.await().connection.uri)
        assertEquals(2, asked.get())
    }

    @Test
    fun should_askPlexTvOnce_when_manyAreRefusedAtTheSameTime() = runBlocking {
        val session = sessions().of("p1")!!
        session.client()
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"

        val answers = List(8) { async(Dispatchers.IO) { session.call { it.libraries() }.size } }.awaitAll()

        assertEquals(List(8) { 1 }, answers)
        assertEquals(1, server.asked("/api/v2/resources").size)
    }

    @Test
    fun should_notAskPlexTvForEachCover_when_onlyCoversAreRefused() {
        server.instead = { if (it.path == "/photo/:/transcode") MockResponse().setResponseCode(401) else null }
        val sessions = sessions()

        (1..6).forEach { n -> runCatching { sessions.load(PlexUrls.cover("p1", SERVER_ID, "/library/metadata/$n/thumb/1", 300)!!) } }

        val asked = server.asked("/api/v2/resources").size
        assertTrue("$asked questions to plex.tv for 6 covers", asked <= 1)
    }

    // --------------------------------------------------------- signing in again

    private inner class Accounts(first: ProfileCredentials.Plex) {
        val store = InMemoryProfileCredentialsStore()
        private val dao = InMemoryProfileDao()
        val sessions: PlexSessions = PlexSessions(
            http = server.http,
            scope = scope,
            credentialsOf = { manager.credentialsFor(it) as? ProfileCredentials.Plex },
            onRenewed = { id, credentials -> manager.persistCredentialsSilently(id, credentials) },
            onSignedOut = { manager.markPlexProfileRevoked(it) },
        )
        val manager: ProfileManager

        init {
            store.write("other", ProfileCredentials.Subsonic("https://music.example", "mira", "pw"))
            store.write("p1", first)
            dao.rows["other"] = Profile("other", "subsonic", "other", ProfileManager.STORE_MARKER_V1, createdAt = 0)
            dao.rows["p1"] = Profile("p1", "plex", "mira", ProfileManager.STORE_MARKER_V1, createdAt = 1)
            manager = ProfileManager(
                profileDao = dao,
                activeIdStore = InMemoryActiveIdStore("other"),
                credentialsStore = store,
                legacyCodec = PlaintextProfileCredentialsCodec(),
                scope = scope,
                plexSessions = { sessions },
            )
        }

        val stored get() = store.read("p1") as ProfileCredentials.Plex
    }

    @Test
    fun should_showCoversAgain_when_anAccountNotInUseIsSignedInAgain() = runBlocking {
        val accounts = Accounts(server.credentials())
        server.accountToken = "account-token-2"
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"
        runCatching { accounts.sessions.load() }
        assertTrue("the old sign-in is over", accounts.stored.revoked)

        accounts.manager.update("p1", "mira", server.credentials())

        assertEquals(200, runCatching { accounts.sessions.load() }.getOrElse { it.toString() })
    }

    @Test
    fun should_keepTheNewSignIn_when_theOldOneIsTurnedDownAfterIt() = runBlocking {
        val accounts = Accounts(server.credentials())
        assertEquals(200, accounts.sessions.load())
        server.accountToken = "account-token-2"
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"
        accounts.manager.update("p1", "mira", server.credentials())

        runCatching { accounts.sessions.load() }

        assertFalse("the good new sign-in was marked as over", accounts.stored.revoked)
    }

    @Test
    fun should_keepTheNewSignIn_when_theOldOneLearnsANewAddressAfterIt() = runBlocking {
        val accounts = Accounts(deadAddress)
        accounts.sessions.of("p1")
        accounts.manager.update("p1", "mira", server.credentials().copy(accountToken = "account-token-new"))

        runCatching { accounts.sessions.load() }

        assertEquals("account-token-new", accounts.stored.accountToken)
    }

    // ----------------------------------------------------------------- search

    @Test
    fun should_sayThereIsNoMore_when_theRestIsInAnotherLibrary() = runBlocking {
        fun track(key: Int, library: Int) = """{"ratingKey":"$key","type":"track","title":"Tide $key","librarySectionID":$library}"""
        val hits = listOf(track(1, 3)) + (2..400).map { track(it, 12) }
        server.instead = { seen ->
            if (seen.path == "/hubs/search") {
                val limit = seen.query.getValue("limit").toInt()
                MockResponse().setBody(
                    """{"MediaContainer":{"Hub":[{"type":"track","more":"1","Metadata":[${hits.take(limit).joinToString(",")}]}]}}""",
                )
            } else {
                null
            }
        }
        val library = PlexMusicSource(sessions().of("p1")!!).library()
        val first = library.search("tide")
        assertEquals(1, first.tracks.size)

        // As the list does while its end is on screen.
        var rounds = 0
        var shown = first.tracks.size
        var more = SearchResultType.Tracks in first.more
        while (more && rounds < 20) {
            val page = library.searchMore("tide", SearchResultType.Tracks, shown)
            shown += page.tracks.size
            more = SearchResultType.Tracks in page.more
            rounds++
        }

        assertTrue("still asking after $rounds empty pages", rounds <= 1)
    }

    // ------------------------------------------------------------------- plays

    private class MemoryStore : PendingScrobbleStore {
        @Volatile var saved: List<PendingScrobble> = emptyList()
        override fun load() = saved
        override fun save(queue: List<PendingScrobble>) {
            saved = queue
        }
    }

    private fun reporter(store: PendingScrobbleStore): ScrobbleReporter {
        val source = PlexMusicSource(runBlocking { sessions().of("p1")!! })
        return ScrobbleReporter(scope, store, { SourceScrobbleTarget.of(source) }, { 0L }, { 0L })
    }

    private fun counted(key: String) = server.asked("/:/scrobble").count { it.query["key"] == key }

    @Test
    fun should_sendTheLaterPlays_when_theServerRefusesOneForGood() = runBlocking {
        server.instead = { if (it.path == "/:/scrobble" && it.query["key"] == "301") MockResponse().setResponseCode(403) else null }
        val store = MemoryStore()
        val reporter = reporter(store)
        reporter.submitPlayedElsewhere(PendingScrobble("p1", rawId("301"), 1))
        reporter.submitPlayedElsewhere(PendingScrobble("p1", rawId("302"), 2))
        withTimeout(5_000) { while (counted("301") < 1) delay(5) }
        reporter.flush()
        withTimeoutOrNull(1_000) { while (counted("302") == 0) delay(5) }

        assertEquals("the second play", 1, counted("302"))
    }

    // --------------------------------------------------------------------- ids

    @Test
    fun should_giveBackTheSong_when_itsKeyIsHostile() {
        listOf("a/b", "a_b", "a?b#c", "%2F", "曲", " ", "..", "a\\b").forEach { key ->
            val id = PlexItemId(SERVER_ID, key, null)
            val read = PlexUrls.songOf(PlexUrls.song("p1", id, null, null, null))
            assertTrue("$key became ${read?.ratingKey}", read == null || read.ratingKey == key)
        }
    }

    @Test
    fun should_stayOnItsServer_when_aCoversPathIsHostile() {
        val sessions = sessions()
        listOf("//evil.example/a", "/\\evil.example/a", "/../../a", "/@evil.example/a", "/a\r\nX-Evil: 1", "/a?X-Plex-Token=x").forEach { path ->
            listOf(300, null).forEach { size ->
                val url = PlexUrls.cover("p1", SERVER_ID, path, size)
                if (url != null) {
                    server.requests.clear()
                    runCatching { sessions.load(url) }
                    assertTrue("$path $size went elsewhere", server.requests.any { it.path != "/identity" })
                    assertFalse(PlexUrls.coverCacheKey(url).orEmpty(), PlexUrls.coverCacheKey(url).orEmpty().contains("=x"))
                }
            }
        }
        assertEquals(null, PlexUrls.cover("p1", SERVER_ID, "@evil.example/a", null))
    }
}
