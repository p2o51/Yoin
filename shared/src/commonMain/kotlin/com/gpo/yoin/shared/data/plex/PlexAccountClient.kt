package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.HttpClientEngine
import io.ktor.http.HttpMethod
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlin.coroutines.cancellation.CancellationException

/**
 * Plex's account side, plex.tv: signing in and finding the user's servers.
 *
 *     val pin = account.createPin()
 *     open(account.authUrl(pin, null))          // the user signs in on Plex's page
 *     val token = account.awaitToken(pin)       // cancel the coroutine to give up
 *     val server = account.servers(token).first()
 *     val connection = PlexConnector(identity).connect(server)
 *     val client = PlexClient(server, connection, identity)
 *
 * Every suspend call throws [PlexException] or [CancellationException] and nothing else.
 */
class PlexAccountClient internal constructor(
    private val identity: PlexIdentity,
    engine: HttpClientEngine?,
) {
    constructor(identity: PlexIdentity) : this(identity, null)

    private val http = PlexHttp(identity, engine)

    /** Starts a sign-in. The "strong" PIN is long and lasts (30 minutes): the user never types it. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun createPin(): PlexPin {
        val reply = http.send(HttpMethod.Post, "$PLEX_TV/pins?strong=true", token = null)
        val pin = reply.read(PinDto.serializer())
        return PlexPin(
            id = pin.id ?: throw reply.notPlex(),
            code = pin.code?.takeIf { it.isNotEmpty() } ?: throw reply.notPlex(),
            expiresInSec = pin.expiresIn?.takeIf { it > 0 } ?: DEFAULT_PIN_LIFE_SEC,
        )
    }

    /**
     * Plex's sign-in page for [pin], to open in a browser. [forwardUrl]: the web address Plex sends the user to
     * afterwards. An app's own scheme there makes Plex open its home page instead of the sign-in.
     */
    fun authUrl(pin: PlexPin, forwardUrl: String?): String = "https://app.plex.tv/auth#?" + plexQuery(
        buildList {
            add("clientID" to identity.clientIdentifier)
            add("code" to pin.code)
            add("context[device][product]" to PlexIdentity.PRODUCT)
            forwardUrl?.let { add("forwardUrl" to it) }
        },
    )

    /** The account's token once the user has signed in, null until then. An expired PIN throws [PlexErrorKind.SIGN_IN_EXPIRED]. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun checkPin(pin: PlexPin): PlexToken? {
        val reply = try {
            http.send(HttpMethod.Get, "$PLEX_TV/pins/${pin.id}", token = null)
        } catch (e: PlexException) {
            throw if (e.kind == PlexErrorKind.NOT_FOUND) expired() else e
        }
        return reply.read(PinDto.serializer()).authToken?.takeIf { it.isNotEmpty() }?.let(::PlexToken)
    }

    /**
     * [checkPin] once a second, as Plex asks, until the user has signed in or the PIN expires
     * ([PlexErrorKind.SIGN_IN_EXPIRED]). A lost connection doesn't end it: the user is in the browser meanwhile, and
     * the phone may switch networks. Cancel the coroutine to stop.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun awaitToken(pin: PlexPin): PlexToken = withTimeoutOrNull(pin.expiresInSec * 1000L) {
        var token: PlexToken? = null
        while (token == null) {
            var wait = POLL_MS
            try {
                token = checkPin(pin)
            } catch (e: PlexException) {
                if (!e.isTransient) throw e
                if (e.kind == PlexErrorKind.RATE_LIMITED) wait = RATE_LIMITED_POLL_MS
            }
            if (token == null) delay(wait)
        }
        token
    } ?: throw expired()

    /**
     * Whose [token] this is. Also the check that a stored token still works: only
     * [PlexException.isAuthFailure] says it doesn't.
     */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun user(token: PlexToken): PlexUser {
        val reply = http.send(HttpMethod.Get, "$PLEX_TV/user", token)
        val user = reply.read(UserDto.serializer())
        return PlexUser(
            uuid = user.uuid?.takeIf { it.isNotEmpty() } ?: throw reply.notPlex(),
            username = user.username,
            title = user.title,
            thumb = user.thumb,
            hasPass = user.subscription?.active,
        )
    }

    /** The media servers the account can use, its own and those shared with it, each with its own token. */
    @Throws(PlexException::class, CancellationException::class)
    suspend fun servers(token: PlexToken): List<PlexServer> =
        http.send(HttpMethod.Get, "$PLEX_TV/resources?includeHttps=1&includeRelay=1", token)
            .read(ListSerializer(ResourceDto.serializer()))
            .mapNotNull { it.toServer() }

    /** Releases the HTTP engine. Calls after this fail. */
    fun close() = http.close()

    private fun expired() = PlexException(PlexErrorKind.SIGN_IN_EXPIRED, "The Plex sign-in expired")

    private companion object {
        const val PLEX_TV = "https://plex.tv/api/v2"
        const val POLL_MS = 1_000L
        const val RATE_LIMITED_POLL_MS = 5_000L
        const val DEFAULT_PIN_LIFE_SEC = 1_800
    }
}

/** Null for a player or another app, and for a server without what it takes to talk to it. */
private fun ResourceDto.toServer(): PlexServer? {
    if (provides.orEmpty().split(',').none { it.trim() == "server" }) return null
    val id = clientIdentifier?.takeIf { it.isNotEmpty() } ?: return null
    val token = accessToken?.takeIf { it.isNotEmpty() } ?: return null
    return PlexServer(
        id = id,
        name = name.orEmpty(),
        owned = owned == true,
        version = productVersion,
        accessToken = PlexToken(token),
        connections = connections.mapNotNull { connection ->
            val uri = connection.uri?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val kind = when {
                connection.relay == true -> PlexConnectionKind.RELAY
                connection.local == true -> PlexConnectionKind.LOCAL
                else -> PlexConnectionKind.REMOTE
            }
            PlexConnection(uri, kind)
        },
    )
}
