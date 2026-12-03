package com.gpo.yoin.desktop.musickit

import com.gpo.yoin.desktop.mac.YoinMac
import com.gpo.yoin.desktop.mac.YoinMacLib

/**
 * The spike's blocking MusicKit calls (debug panel in the shell, headless self test). The player proper
 * is [com.gpo.yoin.desktop.player.MacDesktopPlayer]; tokens are [AppleMusicTokens].
 */
object AppleMusicBridge {
    /** A catalog song id; -Dyoin.testSongId overrides. */
    val testSongId: String = setting("yoin.testSongId") ?: "1679278167" // YOASOBI "Idol" (jp, us storefronts)

    fun setting(key: String): String? = YoinMac.setting(key)

    private fun call(block: YoinMacLib.() -> Int): String {
        val l = YoinMac.lib ?: return "bridge not loaded (no libYoinMacPlayer.dylib)"
        val code = l.block()
        return "[$code] ${l.yoin_mk_last_message().orEmpty()}"
    }

    fun describe(): String = if (YoinMac.libFile == null) {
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
