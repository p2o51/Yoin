package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.shared.data.plex.PlexClient
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * The Plex accounts' [PlexSession]s, one per profile for as long as the app runs. The player and the pictures know a
 * song or cover only by its [PlexUrls] address and find the account here, also in a process that hasn't opened it yet
 * (a widget's cover, a restored queue).
 */
class PlexSessions(
    val http: PlexHttpClients,
    private val scope: CoroutineScope,
    /** A profile's stored credentials; null when it isn't a Plex account or they can't be read. */
    private val credentialsOf: suspend (profileId: String) -> ProfileCredentials.Plex?,
    private val onRenewed: suspend (profileId: String, credentials: ProfileCredentials.Plex) -> Unit,
    private val onSignedOut: suspend (profileId: String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val sessions = HashMap<String, PlexSession>()
    private val connector by lazy { http.clients.connector() }

    /** [profileId]'s session, signed in as [credentials]: the one already there unless the sign-in is another. */
    fun open(profileId: String, credentials: ProfileCredentials.Plex): PlexSession = synchronized(lock) {
        sessions[profileId]?.let { known ->
            if (known.isFor(credentials)) return known
            known.close()
        }
        PlexSession(
            profileId = profileId,
            credentials = credentials,
            clients = http.clients,
            connector = connector,
            scope = scope,
            onRenewed = { onRenewed(profileId, it) },
            onSignedOut = { onSignedOut(profileId) },
            clock = clock,
        ).also { sessions[profileId] = it }
    }

    suspend fun of(profileId: String): PlexSession? {
        synchronized(lock) { sessions[profileId] }?.let { return it }
        val credentials = credentialsOf(profileId) ?: return null
        return synchronized(lock) { sessions[profileId] } ?: open(profileId, credentials)
    }

    /** The account is gone. */
    fun close(profileId: String) {
        synchronized(lock) { sessions.remove(profileId) }?.close()
    }

    fun onNetworkChanged() = synchronized(lock) { sessions.values.toList() }.forEach(PlexSession::reconnect)

    /** Sends a request for a [PlexUrls] picture to its server, and every other request through [others]. */
    fun imageCalls(others: OkHttpClient): Call.Factory {
        val plex = http.images.newBuilder().addInterceptor(PlexCoverInterceptor(this)).build()
        return Call.Factory { request ->
            if (PlexUrls.ownerOf(request.url) != null) plex.newCall(request) else others.newCall(request)
        }
    }
}

/** Swaps a [PlexUrls] picture's address for the real one, with the token in a header, on OkHttp's own thread. */
internal class PlexCoverInterceptor(private val sessions: PlexSessions) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val owner = PlexUrls.ownerOf(request.url) ?: return chain.proceed(request)
        val picture = PlexUrls.pictureOf(request.url)
        return runBlocking {
            try {
                val session = sessions.of(owner.profileId) ?: throw IOException("No Plex account for this picture")
                val used = session.client()
                if (used.server.id != owner.serverId) throw IOException("The picture is on another Plex server")
                val first = try {
                    chain.proceed(picture.on(used, request))
                } catch (e: IOException) {
                    if (chain.call().isCanceled()) throw e
                    session.recover(used, PlexException(PlexErrorKind.NETWORK, "No answer for a picture"))
                    val again = session.client()
                    if (again.connection == used.connection) throw e
                    return@runBlocking chain.proceed(picture.on(again, request))
                }
                if (first.code != HTTP_UNAUTHORIZED) return@runBlocking first
                first.close()
                session.recover(used, PlexException(PlexErrorKind.UNAUTHORIZED, "Refused a picture", first.code))
                chain.proceed(picture.on(session.client(), request))
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                // OkHttp ends the app over any other kind.
                throw IOException(e.message, e)
            }
        }
    }

    private fun PlexUrls.Picture.on(client: PlexClient, request: Request): Request {
        val address = client.artwork(path, sizePx) ?: throw IOException("Not a picture's address")
        return request.newBuilder().url(address.url)
            .apply { address.headers.forEach { (name, value) -> header(name, value) } }
            .build()
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}
