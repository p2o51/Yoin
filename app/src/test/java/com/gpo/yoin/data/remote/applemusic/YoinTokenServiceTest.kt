package com.gpo.yoin.data.remote.applemusic

import com.gpo.yoin.data.profile.CredentialsCipher
import com.gpo.yoin.data.profile.EncryptedBlob
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Yoin's token service has two addresses, the first one reachable in mainland China, and its token is kept on the
 * device until it expires (YOI-165). Order: the kept token, the new address, the old one.
 */
class YoinTokenServiceTest {
    @get:Rule val folder = TemporaryFolder()

    private val new = MockWebServer()
    private val old = MockWebServer()
    private val apple = MockWebServer()
    private val store = FakeStore()
    private var now = 10_000L

    @Before
    fun start() = listOf(new, old, apple).forEach(MockWebServer::start)

    @After
    fun stop() = listOf(new, old, apple).forEach(MockWebServer::shutdown)

    // ── which address ──────────────────────────────────────────────────

    @Test
    fun should_askOnlyTheNewAddress_when_itAnswers() = runTest {
        new.enqueue(token(jwt()))

        assertEquals(jwt(), provider().token())

        assertEquals(1, new.requestCount)
        assertEquals(0, old.requestCount)
    }

    @Test
    fun should_askTheOldAddress_when_theNewOneAnswersWithoutAUsableToken() = runTest {
        val answers = listOf(
            MockResponse().setResponseCode(429),
            MockResponse().setResponseCode(503),
            MockResponse().setResponseCode(302).setHeader("Location", old.url("/elsewhere")),
            MockResponse().setBody("<html>sign in to this Wi-Fi</html>"),
            MockResponse().setBody("{}"),
            token("not-a-jwt"),
            token(jwt(exp = now - 1)),
        )
        answers.forEachIndexed { index, answer ->
            new.enqueue(answer)
            old.enqueue(token(jwt()))

            assertEquals("answer $index", jwt(), provider(store = FakeStore()).token())
            assertEquals("answer $index", index + 1, old.requestCount)
            assertEquals("/token", old.takeRequest().path)
        }
    }

    @Test
    fun should_askTheOldAddress_when_theNewOneRefusesTheConnection() = runTest {
        val dead = new.url("/token")
        new.shutdown()
        old.enqueue(token(jwt()))

        assertEquals(jwt(), provider(listOf(dead, old.url("/token"))).token())
    }

    @Test
    fun should_askTheOldAddress_when_theNewOneConnectsAndNeverAnswers() = runTest {
        new.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        old.enqueue(token(jwt()))

        val quick = AppleMusicDeveloperTokenProvider.Timeouts(answerMillis = 300)
        assertEquals(jwt(), provider(timeouts = quick).token())
    }

    @Test
    fun should_askTheOldAddress_when_theNewOnesNameNeverResolves() = runTest {
        val released = CountDownLatch(1)
        val hanging = OkHttpClient.Builder().dns(
            object : Dns {
                override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).also {
                    if (hostname == "localhost") released.await()
                }
            }
        ).build()
        val unresolved = new.url("/token").newBuilder().host("localhost").build()
        val reachable = old.url("/token").newBuilder().host("127.0.0.1").build()
        old.enqueue(token(jwt()))
        val quick = AppleMusicDeveloperTokenProvider.Timeouts(answerMillis = 300)
        try {
            assertEquals(jwt(), provider(listOf(unresolved, reachable), hanging, quick).token())
        } finally {
            released.countDown()
        }
    }

    @Test
    fun should_failAndKeepNothing_when_bothAddressesFail() = runTest {
        new.enqueue(MockResponse().setResponseCode(503))
        old.enqueue(MockResponse().setResponseCode(429))

        val error = runCatching { provider().token() }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals("Developer token service unavailable (429)", error?.message)
        assertNull(store.kept)
    }

    // ── kept on the device ─────────────────────────────────────────────

    @Test
    fun should_askNoAddress_when_theLastStartsTokenIsStillValid() = runTest {
        new.enqueue(token(jwt()))
        provider().token()
        now += 1_800

        assertEquals(jwt(exp = 13_600), provider().token())
        assertEquals(1, new.requestCount)
        assertEquals(0, old.requestCount)
    }

    @Test
    fun should_fetchAndKeepANewOne_when_theKeptTokenIsWithinItsLastMinute() = runTest {
        store.kept = CachedDeveloperToken(jwt(exp = now + 60), fetchedAt = now - 3_540, expiresAt = now + 60)
        new.enqueue(token(jwt()))

        assertEquals(jwt(), provider().token())
        assertEquals(jwt(), store.kept?.token)
        assertEquals(now + 3_600, store.kept?.expiresAt)
    }

    @Test
    fun should_fetchANewOne_when_theKeptTokenHasLessThanPlaybackAsksFor() = runTest {
        store.kept = CachedDeveloperToken(jwt(exp = now + 200), fetchedAt = now - 3_400, expiresAt = now + 200)
        new.enqueue(token(jwt()))

        assertEquals(jwt(), provider().token(minValiditySeconds = 300))
    }

    @Test
    fun should_fetchANewOne_when_theClockWasSetBack() = runTest {
        new.enqueue(token(jwt()))
        provider().token()
        now -= 86_400 // by the clock, the kept token would be good for another day
        new.enqueue(token(jwt(iat = now, exp = now + 3_600)))

        assertEquals(jwt(iat = now, exp = now + 3_600), provider().token())
        assertEquals(2, new.requestCount)
    }

    @Test
    fun should_keepNoLongerThanItsLifetime_when_theClockRunsADayBehind() = runTest {
        val realNow = now + 86_400
        new.enqueue(token(jwt(iat = realNow, exp = realNow + 3_600)))
        provider().token()

        assertEquals(now + 3_600, store.kept?.expiresAt)
        now += 3_600
        new.enqueue(token(jwt(iat = realNow + 3_600, exp = realNow + 7_200)))
        provider().token()
        assertEquals(2, new.requestCount)
    }

    @Test
    fun should_fetchANewOne_when_theClockJumpsAhead() = runTest {
        new.enqueue(token(jwt()))
        provider().token()
        now += 86_400
        new.enqueue(token(jwt(iat = now, exp = now + 3_600)))

        assertEquals(jwt(iat = now, exp = now + 3_600), provider().token())
    }

    @Test
    fun should_forgetTheToken_when_cleared() = runTest {
        new.enqueue(token(jwt()))
        val provider = provider()
        provider.token()

        provider.clear()

        assertNull(store.kept)
        new.enqueue(token(jwt(exp = now + 3_500)))
        assertEquals(jwt(exp = now + 3_500), provider.token())
    }

    @Test
    fun should_readBackWhatItWrote_when_theFileIsReopened() {
        val dir = folder.newFolder("apple_music")
        encrypted(dir).write(CachedDeveloperToken(jwt(), fetchedAt = now, expiresAt = now + 3_600))

        val read = encrypted(dir).read()
        assertEquals(jwt(), read?.token)
        assertEquals(now, read?.fetchedAt)
        assertEquals(now + 3_600, read?.expiresAt)
        // The cipher here flips every byte: the file never holds the token as text.
        assertFalse(dir.listFiles()!!.single().readText(Charsets.ISO_8859_1).contains(jwt()))

        encrypted(dir).clear()
        assertNull(encrypted(dir).read())
    }

    @Test
    fun should_readNothingAndRemoveTheFile_when_itIsDamaged() {
        for (content in listOf(ByteArray(0), ByteArray(5), ByteArray(200) { it.toByte() })) {
            val dir = folder.newFolder()
            encrypted(dir).write(CachedDeveloperToken(jwt(), fetchedAt = now, expiresAt = now + 3_600))
            dir.listFiles()!!.single().writeBytes(content)

            assertNull(encrypted(dir).read())
            assertEquals(0, dir.listFiles()!!.size)
        }
    }

    @Test
    fun should_stillGiveTheToken_when_itCannotBeKept() = runTest {
        val unusable = EncryptedDeveloperTokenStore(
            object : CredentialsCipher {
                override fun encrypt(plaintext: ByteArray) = error("no keystore")
                override fun decrypt(blob: EncryptedBlob) = error("no keystore")
            },
            folder.newFolder(),
        )
        new.enqueue(token(jwt()))

        assertEquals(jwt(), provider(store = unusable).token())
    }

    // ── Apple answers 401 ──────────────────────────────────────────────

    @Test
    fun should_replaceTheKeptTokenAndSendAgain_when_appleRejectsIt() = runTest {
        store.kept = CachedDeveloperToken(jwt(exp = now + 3_000), fetchedAt = now - 600, expiresAt = now + 3_000)
        new.enqueue(token(jwt()))
        apple.enqueue(MockResponse().setResponseCode(401))
        apple.enqueue(MockResponse().setBody("""{"data":[{"id":"cn"}]}"""))

        assertEquals("cn", api(provider()).storefront())

        assertEquals("Bearer ${jwt(exp = now + 3_000)}", apple.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer ${jwt()}", apple.takeRequest().getHeader("Authorization"))
        assertEquals(jwt(), store.kept?.token)
        assertEquals(1, new.requestCount)
    }

    @Test
    fun should_sendTheWriteAgainWithItsBody_when_appleRejectsTheToken() = runTest {
        new.enqueue(token(jwt(exp = now + 3_000)))
        new.enqueue(token(jwt()))
        apple.enqueue(MockResponse().setResponseCode(401))
        apple.enqueue(MockResponse().setResponseCode(204))

        api(provider()).addTracksToLibraryPlaylist("p.abc", listOf(AppleMusicTrackRef("1", "songs")))

        val first = apple.takeRequest()
        val second = apple.takeRequest()
        assertEquals("POST", second.method)
        assertEquals(first.body.readUtf8(), second.body.readUtf8())
    }

    @Test
    fun should_stopAfterOneMoreTry_when_appleRejectsEveryToken() = runTest {
        var exp = now + 3_000
        new.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = token(jwt(exp = ++exp))
        }
        apple.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(401)
        }
        val api = api(provider())

        val error = runCatching { api.storefront() }.exceptionOrNull() as? AppleMusicApiException
        assertEquals(AppleMusicApiFailure.DeveloperTokenRejected, error?.failure)
        assertEquals(2, apple.requestCount)
        assertEquals(2, new.requestCount)

        // The next requests don't ask the service again each time either, until a minute has passed.
        repeat(3) { runCatching { api.storefront() } }
        assertEquals(5, apple.requestCount)
        assertEquals(2, new.requestCount)
        now += 60
        runCatching { api.storefront() }
        assertEquals(3, new.requestCount)
    }

    @Test
    fun should_fetchOneReplacement_when_parallelRequestsAreAllRejected() = runTest {
        val dead = jwt(exp = now + 3_000)
        store.kept = CachedDeveloperToken(dead, fetchedAt = now - 600, expiresAt = now + 3_000)
        new.enqueue(token(jwt()))
        apple.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.getHeader("Authorization") == "Bearer $dead") {
                    MockResponse().setResponseCode(401)
                } else {
                    MockResponse().setBody("""{"data":[{"id":"cn"}]}""")
                }
        }
        val api = api(provider())

        val answers = List(6) { async { api.storefront() } }.awaitAll()

        assertEquals(List(6) { "cn" }, answers)
        assertEquals(1, new.requestCount)
    }

    @Test
    fun should_keepTheToken_when_appleAnswersAnyOtherError() = runTest {
        new.enqueue(token(jwt()))
        val api = api(provider())
        for (status in listOf(403, 429, 500)) {
            apple.enqueue(MockResponse().setResponseCode(status))
            runCatching { api.storefront() }
        }
        assertEquals(3, apple.requestCount)
        assertEquals(1, new.requestCount)
        assertEquals(jwt(), store.kept?.token)
    }

    // ── a user's own service ───────────────────────────────────────────

    @Test
    fun should_askOnlyItsOwnAddressAndSendOnce_when_theServiceIsTheUsers() = runTest {
        val own = AppleMusicDeveloperTokenProvider(new.url("/mine"), nowEpochSeconds = { now })
        new.enqueue(token(jwt()))
        apple.enqueue(MockResponse().setResponseCode(401))

        val error = runCatching { api(own).storefront() }.exceptionOrNull() as? AppleMusicApiException

        assertEquals(AppleMusicApiFailure.DeveloperTokenRejected, error?.failure)
        assertEquals(1, apple.requestCount)
        assertEquals("/mine", new.takeRequest().path)
        assertEquals(jwt(), own.token())
        assertEquals(1, new.requestCount)
        assertEquals(0, old.requestCount)
    }

    @Test
    fun should_shareYoinsTokens_when_anAccountKeptEitherAddress() {
        val tokens = AppleMusicDeveloperTokens(store)
        val firstAddress = "https://yoin-apple-music-token.p2o51willam.workers.dev/token"

        assertEquals(listOf(YoinTokenService.URL, firstAddress), YoinTokenService.addresses.map(HttpUrl::toString))
        assertSame(tokens.yoin, tokens.forEndpoint(YoinTokenService.URL))
        assertSame(tokens.yoin, tokens.forEndpoint(firstAddress))
        assertEquals(YoinTokenService.URL, YoinTokenService.current(firstAddress))

        val mine = "https://tokens.example.com/token"
        assertNotSame(tokens.yoin, tokens.forEndpoint(mine))
        assertEquals(mine, YoinTokenService.current(mine))
        assertEquals("", YoinTokenService.current(""))
    }

    private fun provider(
        endpoints: List<HttpUrl> = listOf(new.url("/token"), old.url("/token")),
        transport: OkHttpClient = OkHttpClient(),
        timeouts: AppleMusicDeveloperTokenProvider.Timeouts = AppleMusicDeveloperTokenProvider.Timeouts(),
        store: AppleMusicDeveloperTokenStore = this.store,
    ) = AppleMusicDeveloperTokenProvider(endpoints, transport, { now }, store, timeouts)

    private fun api(tokens: AppleMusicDeveloperTokenProvider) = AppleMusicApiClient(
        tokens::token,
        { "user" },
        baseUrl = apple.url("/"),
        rejectDeveloperToken = tokens::reject,
    )

    private fun encrypted(dir: java.io.File) = EncryptedDeveloperTokenStore(FlippingCipher, dir)

    private fun token(token: String) = MockResponse().setBody("""{"developerToken":"$token"}""")

    private fun jwt(exp: Long = 13_600, iat: Long = exp - 3_600): String {
        fun encode(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        return "${encode("""{"alg":"ES256"}""")}.${encode("""{"iat":$iat,"exp":$exp}""")}.test-signature"
    }

    private class FakeStore : AppleMusicDeveloperTokenStore {
        @Volatile var kept: CachedDeveloperToken? = null
        override fun read() = kept
        override fun write(token: CachedDeveloperToken) {
            kept = token
        }
        override fun clear() {
            kept = null
        }
    }

    private object FlippingCipher : CredentialsCipher {
        override fun encrypt(plaintext: ByteArray) = EncryptedBlob(ByteArray(12) { 7 }, flip(plaintext))
        override fun decrypt(blob: EncryptedBlob) = flip(blob.ciphertext)
        private fun flip(bytes: ByteArray) = ByteArray(bytes.size) { bytes[it].toInt().inv().toByte() }
    }
}
