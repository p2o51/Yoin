package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.dlna.DlnaDevice
import kotlin.test.fail
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/** A Navidrome song whose stream URL carries the (made-up) token pair, as SubsonicLibrary builds it. */
internal fun subsonicTrack(i: Int, durationMs: Long = 180_000) = DesktopTrack(
    id = "s$i",
    source = DesktopSource.SUBSONIC,
    title = "Song $i",
    artist = "Artist & Friends",
    album = "Album <$i>",
    coverUrl = "http://192.0.2.10:4533/rest/getCoverArt?id=al-1&u=demo&t=tok&s=salt",
    durationMs = durationMs,
    streamUrl = "http://192.0.2.10:4533/rest/stream?id=s$i&u=demo&t=tok&s=salt",
    suffix = "flac",
    contentType = "audio/flac",
)

internal fun appleTrack(i: Int) = DesktopTrack("am-$i", DesktopSource.APPLE_MUSIC, "Apple $i", "Artist", durationMs = 200_000)

/** The renderer as discovery would describe it. */
internal fun FakeDlnaRenderer.device(): DlnaDevice = runBlocking { JdkDlnaClient().describe(location).single() }

/** Waits (real time) until [ok], failing with [what] after [timeoutMs]. */
internal suspend fun eventually(what: String, timeoutMs: Long = 5_000, ok: () -> Boolean) {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    while (System.nanoTime() < end) {
        if (ok()) return
        delay(20)
    }
    if (!ok()) fail("timed out: $what")
}
