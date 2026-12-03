package com.gpo.yoin.desktop.musickit

import com.sun.jna.Library
import com.sun.jna.Native
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * JNA binding to mac/MusicKitBridge (libYoinMusicKitBridge.dylib, Swift @_cdecl over MusicKit).
 *
 * Found at -Dyoin.musickitBridge=<path>, else in the packaged app's resources
 * (compose.application.resources.dir). -Dyoin.musickitToken=worker makes the bridge use Yoin's
 * Worker-minted developer token instead of the one MusicKit derives from the App ID. The token is
 * never logged.
 */
object AppleMusicBridge {
    /** A catalog song id; -Dyoin.testSongId overrides. */
    val testSongId: String = setting("yoin.testSongId") ?: "1679278167" // YOASOBI "Idol" (jp, us storefronts)

    @Suppress("FunctionName")
    private interface Lib : Library {
        fun yoin_mk_last_message(): String?
        fun yoin_mk_bundle_info(): Int
        fun yoin_mk_authorization_status(): Int
        fun yoin_mk_request_authorization(timeout: Int): Int
        fun yoin_mk_set_developer_token(token: String?): Int
        fun yoin_mk_probe_developer_token(timeout: Int): Int
        fun yoin_mk_play_song(songId: String, timeout: Int): Int
        fun yoin_mk_playback_status(timeout: Int): Int
        fun yoin_mk_pause(timeout: Int): Int
    }

    /** -Dkey, else the env var (yoin.musickitToken → YOIN_MUSICKITTOKEN) (so a packaged app can be switched with `open --env`). */
    fun setting(key: String): String? = System.getProperty(key)
        ?: System.getenv(key.replace(".", "_").uppercase())

    private const val WORKER_URL = "https://yoin-apple-music-token.p2o51willam.workers.dev/token"

    private val libFile: File? by lazy {
        val explicit = System.getProperty("yoin.musickitBridge")?.let(::File)
        val bundled = System.getProperty("compose.application.resources.dir")
            ?.let { File(it, "libYoinMusicKitBridge.dylib") }
        listOfNotNull(explicit, bundled).firstOrNull { it.isFile }
    }

    private val lib: Lib? by lazy {
        val f = libFile ?: return@lazy null
        Native.load(f.absolutePath, Lib::class.java).also { l ->
            if (setting("yoin.musickitToken") == "worker") {
                runCatching { fetchWorkerToken() }
                    .onSuccess { l.yoin_mk_set_developer_token(it) }
                    .onFailure { System.err.println("[AppleMusicBridge] Worker token fetch failed: ${it.message}") }
            }
        }
    }

    private fun fetchWorkerToken(): String {
        val res = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI(WORKER_URL)).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        check(res.statusCode() == 200) { "HTTP ${res.statusCode()}" }
        return Regex("\"developerToken\"\\s*:\\s*\"([^\"]+)\"").find(res.body())?.groupValues?.get(1)
            ?: error("no token field")
    }

    private fun call(block: Lib.() -> Int): String {
        val l = lib ?: return "bridge not loaded (no libYoinMusicKitBridge.dylib)"
        val code = l.block()
        return "[$code] ${l.yoin_mk_last_message().orEmpty()}"
    }

    fun describe(): String = if (libFile == null) {
        "bridge not found"
    } else {
        call { yoin_mk_bundle_info() } + " · " + call { yoin_mk_authorization_status() }
    }

    fun authorize(): String = call { yoin_mk_request_authorization(60) } + " · " + call { yoin_mk_probe_developer_token(20) }

    fun playSong(id: String): String = call { yoin_mk_play_song(id, 30) }

    fun pause(): String = call { yoin_mk_pause(5) }

    /** Headless sequence for -Dyoin.musickitSelfTest=<songId>: logs each step to stderr. */
    fun selfTest(songId: String) {
        listOf(
            { call { yoin_mk_bundle_info() } },
            { call { yoin_mk_authorization_status() } },
            { call { yoin_mk_request_authorization(60) } },
            { call { yoin_mk_probe_developer_token(20) } },
            { call { yoin_mk_play_song(songId, 30) } },
            { Thread.sleep(4000); call { yoin_mk_playback_status(5) } },
            { call { yoin_mk_pause(5) } },
        ).forEach { System.err.println("[selfTest] " + it()) }
    }
}
