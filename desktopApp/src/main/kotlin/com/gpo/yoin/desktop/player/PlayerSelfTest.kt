package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.mac.YoinMac
import com.gpo.yoin.desktop.musickit.AppleMusicBridge
import com.gpo.yoin.desktop.musickit.AppleMusicTokens
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking

/**
 * Hidden end-to-end check of [MacDesktopPlayer] inside the running app, at 10 % volume:
 *
 *     open -n --env YOIN_PLAYERSELFTEST=1 \
 *          --env YOIN_PLAYERSELFTESTURLS=http://127.0.0.1:8765/a.flac,http://127.0.0.1:8765/b.mp3 \
 *          --stderr /tmp/yoin.err Yoin.app
 *
 * Plays the Apple Music catalog song (yoin.testSongId, default 1679278167) for ~5 s, seeks to its
 * last seconds so MusicKit runs off the end, which hands over to AVQueuePlayer for the URLs (as
 * Subsonic tracks; the FLAC → MP3 move is AVQueuePlayer's own), goes previous/next across the two
 * engines, lets the queue finish, then quits. The URLs' server must answer Range requests
 * (AVFoundation needs them; Navidrome does, `python -m http.server` does not).
 * Logs state and the system's Now Playing entry each second. Tokens are checked by length only.
 */
object PlayerSelfTest {
    private fun log(s: String) = System.err.println("[playerSelfTest] $s")

    fun start() = Thread({ runCatching { run() }.onFailure { log("FAILED: $it") }; exitProcess(0) }, "player-self-test").start()

    private fun run() {
        log(AppleMusicBridge.describe())
        log("authorization: " + runBlocking { AppleMusicTokens.requestAuthorization(timeoutSeconds = 45) })
        val developerToken = runBlocking { AppleMusicTokens.developerToken() }
        val userToken = runBlocking { AppleMusicTokens.userToken() }
        log("developer token: ${developerToken?.let { "${it.split('.').size}-part JWT, ${it.length} chars" } ?: "none (${AppleMusicTokens.lastMessage()})"}")
        log("user token: ${userToken?.let { "${it.length} chars" } ?: "none (${AppleMusicTokens.lastMessage()})"}")

        val songId = AppleMusicBridge.testSongId
        val song = developerToken?.let { catalogSong(it, userToken, songId) }
            ?: DesktopTrack(songId, DesktopSource.APPLE_MUSIC, "Apple Music $songId", "?")
        log("REST catalog: ${song.title} — ${song.artist} (${song.durationMs} ms, artwork ${song.coverUrl != null})")
        val urls = YoinMac.setting("yoin.playerSelfTestUrls")?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        val queue = listOf(song) + urls.mapIndexed { i, url ->
            DesktopTrack("selftest-$i", DesktopSource.SUBSONIC, url.substringAfterLast('/'), "Yoin self test", "Test tones", streamUrl = url)
        }

        val native = JnaMacPlayerNative.loadOrNull() ?: error("libYoinMacPlayer.dylib not loaded")
        val player = MacDesktopPlayer(native)
        player.setVolume(0.1f)
        fun report(label: String) {
            val s = player.state.value
            log("$label: #${s.index} ${s.current?.title} [${s.current?.source}] playing=${s.isPlaying} " +
                "pos=${s.positionMs} dur=${s.durationMs} error=${s.error}")
            log("  now playing: ${native.describeNowPlaying()}")
        }
        fun watch(label: String, seconds: Int) = repeat(seconds) { Thread.sleep(1000); report("$label +${it + 1}s") }

        player.play(queue, 0)
        watch("apple music", 6)
        player.pause(); report("paused"); Thread.sleep(1500)
        player.resume(); watch("resumed", 2)
        val dur = player.state.value.durationMs
        if (dur != null && urls.isNotEmpty()) {
            player.seekTo(dur - 4_000)
            watch("near end → engine switch", 6)
            player.previous(); watch("previous → MusicKit", 3)
            player.next(); watch("next → AVQueuePlayer", 2)
        } else {
            player.next()
        }
        if (urls.isNotEmpty()) {
            watch("streams", 6)
            player.seekTo(1_000); report("seek 1s")
            // Let AVQueuePlayer move to the next URL and run off the end of the queue.
            var waited = 0
            while (waited < 40 && player.state.value.let { it.isPlaying || it.index < queue.size - 1 }) {
                Thread.sleep(1000); waited++; report("streams +${waited}s")
            }
            report("finished")
        }
        player.release()
        log("released")
        Thread.sleep(500)
    }

    /** The song's metadata via the Apple Music REST API: proves both tokens work. */
    private fun catalogSong(developerToken: String, userToken: String?, id: String): DesktopTrack? = runCatching {
        val http = HttpClient.newHttpClient()
        fun get(url: String): String {
            val b = HttpRequest.newBuilder(URI(url)).header("Authorization", "Bearer $developerToken")
            userToken?.let { b.header("Music-User-Token", it) }
            val res = http.send(b.GET().build(), HttpResponse.BodyHandlers.ofString())
            check(res.statusCode() == 200) { "HTTP ${res.statusCode()} for ${url.substringBefore('?')}" }
            return res.body()
        }
        val storefront = userToken?.let {
            runCatching { Regex("\"id\"\\s*:\\s*\"([a-z]{2})\"").find(get("https://api.music.apple.com/v1/me/storefront"))?.groupValues?.get(1) }
                .onFailure { e -> log("storefront: $e") }.getOrNull()
        } ?: "jp"
        log("storefront: $storefront")
        val body = get("https://api.music.apple.com/v1/catalog/$storefront/songs/$id")
        fun field(name: String) = Regex("\"$name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1)
        DesktopTrack(
            id = id,
            source = DesktopSource.APPLE_MUSIC,
            title = field("name") ?: id,
            artist = field("artistName") ?: "",
            album = field("albumName"),
            coverUrl = Regex("\"artwork\"\\s*:\\s*\\{[^}]*\"url\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1),
            durationMs = Regex("\"durationInMillis\"\\s*:\\s*(\\d+)").find(body)?.groupValues?.get(1)?.toLong(),
        )
    }.onFailure { log("REST catalog request failed: $it") }.getOrNull()
}
