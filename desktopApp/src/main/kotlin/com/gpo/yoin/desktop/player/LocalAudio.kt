package com.gpo.yoin.desktop.player

/**
 * Songs kept on this computer (downloads, the audio cache: `offline/DesktopDownloads.kt`), which the player opens
 * instead of the network (Android `OfflineFirstDataSource`). Both engines take the file URI: AVFoundation on the Mac,
 * libVLC on Windows.
 */
fun interface LocalAudio {
    /**
     * A `file:` URI [track] plays from instead of [streamUrl] (its stream at the quality chosen now), or null to stream.
     * [playable]: what the engine decodes as it is, by suffix and type — a kept file it can't open is never offered.
     */
    fun localUri(track: DesktopTrack, streamUrl: String, playable: (suffix: String?, contentType: String?) -> Boolean): String?
}
