package com.gpo.yoin.desktop.mac

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * JNA view of libYoinMacPlayer.dylib (mac/YoinMacPlayer, Swift `@_cdecl`). The Swift sources document
 * each call; Exports.swift has the player, Common.swift the event format.
 */
@Suppress("FunctionName")
interface YoinMacLib : Library {
    // Events (Common.swift): kind 1 state, 2 ended, 3 error, 4 remote, 5 cut; payload tab-separated.
    fun interface EventCallback : Callback {
        fun invoke(kind: Int, payload: String?)
    }

    fun yoin_player_set_event_callback(cb: EventCallback?)
    fun yoin_player_set_queue(engine: Int, generation: Long, items: String, start: Int, positionMs: Long, autoplay: Int): Int
    fun yoin_player_play(engine: Int)
    fun yoin_player_pause(engine: Int)
    fun yoin_player_stop(engine: Int)
    fun yoin_player_skip_to(engine: Int, index: Int)
    fun yoin_player_seek(engine: Int, positionMs: Long)
    fun yoin_player_set_volume(engine: Int, volume: Float)
    fun yoin_player_end_after_current(engine: Int)
    fun yoin_player_insert(engine: Int, index: Int, items: String)
    fun yoin_player_remove(engine: Int, index: Int, count: Int)
    fun yoin_player_move(engine: Int, from: Int, to: Int)
    fun yoin_player_replace_after(engine: Int, index: Int, items: String)
    fun yoin_player_set_repeat_one(engine: Int, on: Int)
    /** "songId\tlinear" lines (ReplayGain.swift). */
    fun yoin_player_set_gains(entries: String)

    fun yoin_nowplaying_set(title: String, artist: String, album: String?, artworkUrl: String?, durationMs: Long, positionMs: Long, playing: Int)
    fun yoin_nowplaying_update(positionMs: Long, durationMs: Long, playing: Int)
    fun yoin_nowplaying_clear()
    fun yoin_nowplaying_describe(timeout: Int): Pointer?
    fun yoin_remote_set_enabled(enabled: Int)

    // Accessibility.swift: System Settings › Accessibility › Display › Reduce motion (1 on, 0 off).
    fun yoin_reduce_motion(): Int

    // BackgroundApp.swift: another app (the Spotify app) started and kept in the background (spotify/SpotifyBackground.kt).
    fun yoin_app_installed(bundleId: String): Int
    fun yoin_app_launch_hidden(bundleId: String, timeoutMs: Int): Int
    fun yoin_app_state(bundleId: String): Int
    fun yoin_app_hide(bundleId: String): Int
    fun yoin_seconds_since_input(): Double

    // Sing (Sing/ in the Swift package, player/sing/ here): Lyra-Sing-Lite on Core ML, the song's decoder, and the live tap
    // that takes the vocal out of what the AV engine plays.
    fun yoin_sing_model_open(packagePath: String, compiledDir: String, computeUnits: Int): Long
    fun yoin_sing_model_run(handle: Long, input: FloatArray, output: FloatArray): Int
    fun yoin_sing_model_close(handle: Long)
    fun yoin_sing_decoder_open(url: String, startMs: Long): Long
    fun yoin_sing_decoder_rate(handle: Long): Int
    fun yoin_sing_decoder_estimated_frames(handle: Long): Long
    fun yoin_sing_decoder_read(handle: Long, left: FloatArray, right: FloatArray, max: Int, startOut: LongArray): Int
    fun yoin_sing_decoder_close(handle: Long)
    fun yoin_sing_bind(url: String, path: String, sampleRate: Int, frames: Long): Long
    fun yoin_sing_mark_ready(id: Long, from: Long, to: Long)
    fun yoin_sing_unbind()
    fun yoin_sing_set_armed(on: Int)
    fun yoin_sing_set_level(gain: Float, rampMs: Int, curve: Int, cutIn: Int)
    fun yoin_sing_status(): Int
    fun yoin_sing_describe(timeout: Int): Pointer?

    fun yoin_am_developer_token(timeout: Int): Pointer?
    fun yoin_am_user_token(timeout: Int): Pointer?
    fun yoin_free(p: Pointer?)

    // The Inbox's pictures (TextReading.swift): text read with Vision, word breaks, HEIC → JPEG. Blocking.
    fun yoin_text_read(path: String, languages: String): Pointer?
    fun yoin_text_words(text: String, language: String): Pointer?
    fun yoin_image_to_jpeg(path: String, outPath: String, maxPixel: Int): Int

    // The spike's MusicKit calls (MusicKitSpike.swift): blocking, status codes + last message.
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

/** Reads a string the library allocated, then frees it. */
internal fun YoinMacLib.takeString(p: Pointer?): String? {
    p ?: return null
    return try { p.getString(0, "UTF-8") } finally { yoin_free(p) }
}

/**
 * Loads libYoinMacPlayer.dylib once: -Dyoin.macPlayerLib=<path> (or the spike's -Dyoin.musickitBridge),
 * else the packaged app's resources (compose.application.resources.dir; `gradle run` sets it too).
 * `yoin.musickitToken=worker` makes MusicKit use Yoin's Worker-minted developer token instead of the
 * one derived from the App ID (dev builds that are not signed as com.gpo.yoin.mac). Tokens are never logged.
 */
object YoinMac {
    /** -Dkey, else the env var (yoin.musickitToken → YOIN_MUSICKITTOKEN), so a packaged app can be switched with `open --env`. */
    fun setting(key: String): String? = System.getProperty(key)
        ?: System.getenv(key.replace(".", "_").uppercase())

    private const val WORKER_URL = "https://yoin-apple-music-token.p2o51willam.workers.dev/token"

    val libFile: File? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac")) return@lazy null
        val explicit = listOf("yoin.macPlayerLib", "yoin.musickitBridge").firstNotNullOfOrNull { System.getProperty(it) }?.let(::File)
        val bundled = System.getProperty("compose.application.resources.dir")?.let { File(it, "libYoinMacPlayer.dylib") }
        listOfNotNull(explicit, bundled).firstOrNull { it.isFile }
    }

    /** null when the library is missing (not a Mac, or not built); callers fall back or report it. */
    val lib: YoinMacLib? by lazy {
        val f = libFile ?: return@lazy null
        runCatching { Native.load(f.absolutePath, YoinMacLib::class.java) }
            .onFailure { System.err.println("[YoinMac] could not load ${f.name}: ${it.message}") }
            .getOrNull()
            ?.also { l ->
                if (setting("yoin.musickitToken") == "worker") {
                    runCatching { fetchWorkerToken() }
                        .onSuccess { l.yoin_mk_set_developer_token(it) }
                        .onFailure { System.err.println("[YoinMac] Worker token fetch failed: ${it.message}") }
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
}
