package com.gpo.yoin.shared.data.plex

/** What went wrong, as one flat enum Swift can `switch` on (`PlexErrorKind.unauthorized`, …). */
enum class PlexErrorKind {
    /** HTTP 401: the token is no longer good. For a server's token, read the servers again; for the account's, sign in again. */
    UNAUTHORIZED,

    /** HTTP 403: signed in, but not allowed. */
    FORBIDDEN,

    /** HTTP 404: no such item. A `ratingKey` goes this way when its file is deleted and added again. */
    NOT_FOUND,

    /** HTTP 503 while the server starts up or migrates its database: try again later. */
    MAINTENANCE,

    /** HTTP 429. */
    RATE_LIMITED,

    /** Any other status that isn't 2xx. */
    HTTP,

    /** No answer in time. */
    TIMEOUT,

    /** Couldn't reach the address (DNS, refused, TLS…). */
    NETWORK,

    /** The answer wasn't one of Plex's. */
    PARSE,

    /** Refused before sending: a token never goes over plain http outside the LAN ([PlexAddressRules]). */
    INSECURE_ADDRESS,

    /** The server lists no https address, and no plain one we may use answered: usual just after a server is claimed. */
    NO_SECURE_CONNECTION,

    /** The server has addresses we may use, and none of them answered. */
    UNREACHABLE,

    /** The sign-in PIN ran out before the user finished. */
    SIGN_IN_EXPIRED,

    /** The server won't play this item, neither as it is nor converted. */
    PLAYBACK_REFUSED,

    /** The id belongs to another Plex server, or isn't a Plex id. */
    WRONG_SERVER,
}

/**
 * Every failure of the Plex clients surfaces as this one type.
 *
 * It has no `cause` on purpose: engine and parser messages quote headers, addresses and answers, and those hold
 * tokens. [message] goes through [PlexSecrets.redact].
 */
class PlexException(
    val kind: PlexErrorKind,
    message: String,
    /** Set when an HTTP answer arrived. */
    val httpStatus: Int? = null,
) : Exception(PlexSecrets.redact(message)) {

    /** Only a 401 says a token is bad; any other failure says nothing about it (developer.plex.tv). */
    val isAuthFailure: Boolean get() = kind == PlexErrorKind.UNAUTHORIZED

    /** The item is why: gone, another server's or not allowed. The same request for another item may go well. */
    val isAboutTheItem: Boolean
        get() = kind == PlexErrorKind.NOT_FOUND || kind == PlexErrorKind.WRONG_SERVER || kind == PlexErrorKind.FORBIDDEN

    /** Worth asking again unchanged. */
    val isTransient: Boolean
        get() = when (kind) {
            PlexErrorKind.MAINTENANCE, PlexErrorKind.RATE_LIMITED, PlexErrorKind.TIMEOUT, PlexErrorKind.NETWORK -> true
            PlexErrorKind.HTTP -> (httpStatus ?: 0) >= 500
            else -> false
        }
}
