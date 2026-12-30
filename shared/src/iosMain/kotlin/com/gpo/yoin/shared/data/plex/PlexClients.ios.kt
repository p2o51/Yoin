package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.NSURLSessionTask
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust

/**
 * How the app's requests get to an address, where the system's own way isn't enough: a `*.plex.direct` name that DNS
 * doesn't answer ([PlexAddressRules.plexDirectIpv4]). The app has the same object for its own requests (covers, songs).
 */
interface PlexReach {
    /** Called with every request before it leaves, on any thread. */
    fun prepare(request: NSMutableURLRequest)

    /** The server showed its certificate for [task]. Called on any thread. */
    fun check(task: NSURLSessionTask, challenge: NSURLAuthenticationChallenge): PlexTrust
}

enum class PlexTrust {
    /** Left to the system's check of the certificate. */
    SYSTEM,
    ACCEPT,
    REFUSE,
}

/**
 * The Plex clients on one engine that asks [reach] about each request. Meant to live as long as the app; closing a
 * client made here leaves the others working.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class PlexClients(private val identity: PlexIdentity, reach: PlexReach) {
    private val engine = Darwin.create {
        // Nothing on disk: the system's cache would keep each request with its token, and a sign-in's answer.
        configureSession {
            setURLCache(null)
            setHTTPCookieStorage(null)
        }
        configureRequest { reach.prepare(this) }
        handleChallenge { _, task, challenge, answer ->
            val trust = challenge.protectionSpace.serverTrust
            when (if (trust == null) PlexTrust.SYSTEM else reach.check(task, challenge)) {
                PlexTrust.SYSTEM -> answer(NSURLSessionAuthChallengePerformDefaultHandling, null)
                PlexTrust.ACCEPT ->
                    answer(NSURLSessionAuthChallengeUseCredential, NSURLCredential.credentialForTrust(trust))
                PlexTrust.REFUSE -> answer(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
            }
        }
    }

    fun account(): PlexAccountClient = PlexAccountClient(identity, engine)

    fun connector(): PlexConnector = PlexConnector(identity, engine)

    fun client(server: PlexServer, connection: PlexConnection): PlexClient =
        PlexClient(server, connection, identity, engine)
}
