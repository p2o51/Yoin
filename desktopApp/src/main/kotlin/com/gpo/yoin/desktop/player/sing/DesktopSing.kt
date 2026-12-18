package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.app.CrashLog
import com.gpo.yoin.desktop.offline.DesktopDownloads
import com.gpo.yoin.desktop.offline.JdkAudioFetcher
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.shared.sing.SingCache
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.io.File
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Sing on the desktop, put together: on a Mac whose player is the Swift one ([MacDesktopPlayer], with the library's Sing
 * calls), else nothing — Windows has no Sing yet (Phase 2), and the UI hides it when [create] gives null.
 *
 * Everything is kept in the cache folder ([cacheRoot]: ~/Library/Caches/Yoin Desktop, or `<dataDir>/cache` for a test
 * copy): `sing-model` (the Core ML model, unpacked and compiled once), `sing-vocal` (the separated vocals, LRU, 1 GB),
 * `sing-work` (one song's scratch, emptied on launch).
 */
object DesktopSing {
    fun create(
        mac: MacDesktopPlayer?,
        playback: StateFlow<DesktopPlaybackState>,
        downloads: DesktopDownloads,
        cacheRoot: Path,
        scope: CoroutineScope,
        /** A DLNA speaker plays now: Sing is unavailable (the speaker fetches the original). */
        onSpeaker: () -> Boolean = { false },
    ): DesktopSingController? {
        if (!DesktopOs.isMac || mac == null) return null
        val native = JnaSingNative.loadOrNull() ?: return null
        val root = cacheRoot.toFile()
        val model = MacSeparationModel(native, MacSeparationModel.bundledZip(), File(root, DesktopSingEngine.MODEL_DIR))
        val cache = SingCache(File(root, DesktopSingEngine.CACHE_DIR), suffix = SingVocalTrack.SUFFIX)
        val work = File(root, DesktopSingEngine.WORK_DIR)
        scope.launch(Dispatchers.IO) {
            SingWorkFiles.clear(work)
            cache.clearParts()
            cache.trim()
        }
        val engine = DesktopSingEngine(
            native = native,
            model = model::ensure,
            modelId = model.modelId,
            cache = cache,
            workDir = work,
            files = FetchingSingSongFiles(JdkAudioFetcher()) { url -> downloads.cachedFile(url) },
            scope = scope,
            log = { CrashLog.info("sing", it) },
        )
        return DesktopSingController(scope, engine, native, playback, { mac.currentAvItem()?.let { it.track to it.item } }, onSpeaker = onSpeaker)
    }
}
