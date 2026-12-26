package com.gpo.yoin.data.remote.applemusic

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Yoin's own MusicKit developer-token service, offered to anyone without an
 * Apple Developer Program membership. Public on purpose (owner 2026-10-09):
 * it hands out short-lived developer tokens, nothing account-specific.
 */
object YoinTokenService {
    const val URL = "https://token.gojyuplus.com/token"

    /** The same service's first address. Mainland China blocks `*.workers.dev`, so it is only the fallback (YOI-165). */
    private const val WORKERS_URL = "https://yoin-apple-music-token.p2o51willam.workers.dev/token"

    /** In the order they are asked. */
    val addresses: List<HttpUrl> = listOf(URL.toHttpUrl(), WORKERS_URL.toHttpUrl())

    /** Whether an account's [endpoint] is this service: accounts connected before YOI-165 kept the old address. */
    fun serves(endpoint: String): Boolean = endpoint.trim().toHttpUrlOrNull() in addresses

    /** [endpoint], with this service under its present address. */
    fun current(endpoint: String): String = if (serves(endpoint)) URL else endpoint
}
