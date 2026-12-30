package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** OpenAI as the docs describe it, on this Mac, with made-up accounts. Checks PKCE and rotates refresh tokens. */
class FakeOpenAi : AutoCloseable {
    val server = MockWebServer()
    val base get() = server.url("").toString().trimEnd('/')
    val requests: MutableList<Pair<String, Map<String, String>>> = Collections.synchronizedList(mutableListOf())
    val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())

    // What the browser's part answered last.
    var challenge = ""
    var nonce = ""
    var redirectUri = ""

    // Knobs.
    var scope = SiwcConfig.SCOPES
    var subject = "SUBJECT_SECRET_1"
    var idTokenClaims: (MutableMap<String, String>) -> Unit = {}
    var signWith: KeyPair = keys
    var expiresIn = 3600
    var earliestRefreshAt: String? = null
    var refreshFailure: MockResponse? = null
    var revokeStatuses = ArrayDeque<Int>()
    var api: (RecordedRequest) -> MockResponse = { sse(delta("你好"), COMPLETED) }

    private val serial = AtomicInteger()
    @Volatile var validRefresh = ""
    @Volatile var validAccess = ""

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        // By address: the app must never depend on the name localhost.
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        val body = request.body.readUtf8()
        bodies += body
        val form = if (request.getHeader("Content-Type")?.startsWith("application/x-www-form") == true) {
            query(body)
        } else {
            emptyMap()
        }
        requests += path to form
        return when (path) {
            "/.well-known/openid-configuration" -> json("""{"issuer":"$base","revocation_endpoint":"$base/revoke"}""")

            "/jwks" -> json(jwks(keys))

            "/token" -> if (form["grant_type"] == "refresh_token") refresh(form) else exchange(form)

            "/revoke" -> MockResponse().setResponseCode(revokeStatuses.removeFirstOrNull() ?: 200)

            else -> if (request.getHeader("Authorization") != "Bearer $validAccess") {
                json("""{"error":{"code":"token_rejected","message":"SECRET_MESSAGE"}}""", 401)
            } else {
                api(request)
            }
        }
    }

    private fun exchange(form: Map<String, String>): MockResponse {
        val verifier = form["code_verifier"].orEmpty()
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        val fine = b64(digest) == challenge && form["redirect_uri"] == redirectUri && form["code"] == CODE &&
            form["client_id"] == CLIENT && form["resource"] == "https://api.openai.com/v1"
        return if (fine) tokens(idToken()) else json("""{"error":"invalid_grant"}""", 400)
    }

    private fun refresh(form: Map<String, String>): MockResponse {
        refreshFailure?.let { return it }
        if (form["refresh_token"] != validRefresh) return json("""{"error":{"code":"refresh_token_reused"}}""", 400)
        return tokens(null).setBodyDelay(100, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun tokens(idToken: String?): MockResponse {
        val n = serial.incrementAndGet()
        validAccess = "ACCESS_SECRET_$n"
        validRefresh = "REFRESH_SECRET_$n"
        val extra = listOfNotNull(
            idToken?.let { ""","id_token":"$it"""" },
            earliestRefreshAt?.let { ""","earliest_refresh_at":$it""" }
        ).joinToString("")
        return json(
            """{"access_token":"$validAccess","refresh_token":"$validRefresh","token_type":"Bearer",""" +
                """"expires_in":$expiresIn,"scope":"$scope"$extra}"""
        )
    }

    private fun idToken(): String {
        val seconds = System.currentTimeMillis() / 1000
        val claims = mutableMapOf(
            "iss" to "\"$base\"", "aud" to "[\"$CLIENT\"]", "sub" to "\"$subject\"", "nonce" to "\"$nonce\"",
            "email" to "\"$EMAIL\"", "exp" to "${seconds + 600}", "iat" to "$seconds"
        ).also(idTokenClaims)
        val head = b64("""{"alg":"RS256","kid":"k1"}""".toByteArray())
        val payload = b64(claims.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }.toByteArray())
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(signWith.private)
            update("$head.$payload".toByteArray())
            sign()
        }
        return "$head.$payload.${b64(signature)}"
    }

    /** The person's part in the browser. [change] edits the callback's parameters. */
    fun browser(change: (MutableMap<String, String>) -> Unit = {}): suspend (String) -> Unit = { url ->
        val callback = authorize(url)
        change(callback)
        // From another thread, like a browser: the server isn't waited for here.
        thread { get(callback(callback)) }
    }

    fun authorize(url: String): MutableMap<String, String> {
        val parameters = url.toHttpUrl()
        challenge = parameters.queryParameter("code_challenge")!!
        nonce = parameters.queryParameter("nonce")!!
        redirectUri = parameters.queryParameter("redirect_uri")!!
        return mutableMapOf(
            "code" to CODE,
            "scope" to scope,
            "state" to parameters.queryParameter("state")!!,
            "client_id" to CLIENT
        )
    }

    fun callback(parameters: Map<String, String>): String = redirectUri + "?" +
        parameters.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

    override fun close() = server.shutdown()

    companion object {
        const val CLIENT = "oaiapp_CLIENT_SECRET"
        const val CODE = "CODE_SECRET+/="
        const val EMAIL = "alex@example.com"
        const val COMPLETED = """{"type":"response.completed","response":{"status":"completed"}}"""

        val keys: KeyPair = KeyPairGenerator.getInstance("RSA").run { initialize(2048); generateKeyPair() }

        fun delta(text: String) = """{"type":"response.output_text.delta","delta":"$text"}"""

        fun sse(vararg events: String): MockResponse = MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setHeader("x-request-id", "req_test")
            .setBody(events.joinToString("") { "event: x\ndata: $it\n\n" })

        fun json(body: String, status: Int = 200): MockResponse = MockResponse()
            .setResponseCode(status)
            .setHeader("Content-Type", "application/json")
            .setHeader("x-request-id", "req_test")
            .setBody(body)

        fun cut(response: MockResponse): MockResponse =
            response.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)

        fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        fun query(text: String): Map<String, String> = text.split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

        fun get(url: String): Pair<Int, String> {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = 2000
            connection.readTimeout = 5000
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to (stream?.readBytes()?.decodeToString().orEmpty())
        }

        /**
         * The listener is gone. Not at once: a socket closed while a thread sits in its `accept` keeps the port until
         * that thread has left.
         */
        suspend fun awaitPortFree(port: Int) = withTimeout(10_000) {
            val local = InetAddress.getByName("127.0.0.1")
            while (runCatching { ServerSocket(port, 1, local).close() }.isFailure) delay(10)
        }

        fun freePort(): Int = ServerSocket(0).use { it.localPort }

        private fun jwks(pair: KeyPair): String {
            val key = pair.public as RSAPublicKey
            fun number(n: java.math.BigInteger) = b64(n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())
            return """{"keys":[{"kty":"RSA","kid":"k1","alg":"RS256","n":"${number(key.modulus)}",""" +
                """"e":"${number(key.publicExponent)}"}]}"""
        }
    }
}

/** Stands in for the Keystore: visibly not plain text, and it notices a changed byte. */
class XorBox : SecretBox {
    override fun seal(plain: ByteArray) = byteArrayOf(7) + plain.map { (it.toInt() xor 0x5a).toByte() }
    override fun open(sealed: ByteArray): ByteArray {
        check(sealed[0] == 7.toByte())
        return sealed.drop(1).map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
    }
}

/** A session with its files, against a [FakeOpenAi]. [reopened] is the app after its process died. */
class Fixture(val fake: FakeOpenAi, val directory: File = Files.createTempDirectory("siwc").toFile()) {
    var clock = 0L
    val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
    var config = SiwcConfig(
        appName = "Yoin",
        issuer = fake.base,
        authorizeUrl = "${fake.base}/authorize",
        tokenUrl = "${fake.base}/token",
        discoveryUrl = "${fake.base}/.well-known/openid-configuration",
        revokeUrl = "${fake.base}/revoke-fallback",
        jwksUrl = "${fake.base}/jwks",
        apiBase = "${fake.base}/v1",
        loopbackPort = FakeOpenAi.freePort(),
        signInTimeoutMs = 10_000,
        revokeBackoffMs = listOf(10, 10)
    )
    val file = File(directory, "account.bin")
    val session by lazy { newSession { log += it } }
    val responses by lazy { ResponsesApi(config, siwcHttpClient(), session) }

    fun newSession(log: (String) -> Unit) = SiwcSession(
        config,
        siwcHttpClient(),
        AccountStore(file, XorBox()),
        HostId(File(directory, "host_id")),
        { System.currentTimeMillis() + clock },
        log
    )

    fun reopened() = Fixture(fake, directory).also { it.config = config; it.clock = clock }

    suspend fun signIn(anotherAccount: Boolean = false, change: (MutableMap<String, String>) -> Unit = {}) =
        session.signIn(anotherAccount = anotherAccount, openBrowser = fake.browser(change), page = { "ok" })

    /** What a refused token does: the one refresh. */
    suspend fun refresh() = session.accessToken(rejected = session.account.value!!.tokens!!.access)

    suspend fun ask(prompt: String = "q") = responses.ask(ChatGptRequest("m", prompt))
}
