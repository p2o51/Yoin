package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.offline.AudioFetcher
import com.gpo.yoin.desktop.offline.StreamKeys
import com.gpo.yoin.desktop.offline.keptSuffix
import com.gpo.yoin.desktop.player.DesktopTrack
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What Sing keys a song by, and how its file is typed — from the item the AV engine plays. Never a credential. */
object SingSongKeys {
    /**
     * The stream's key (server, user, song, transcode: [StreamKeys.stream]) for a Subsonic stream, the file and its
     * size for a file (a download, the audio cache, an Inbox file), else the URL without its query.
     */
    fun keyFor(item: String, track: DesktopTrack): String {
        if (item.startsWith("file:", ignoreCase = true)) {
            val f = runCatching { File(URI(item)) }.getOrNull()
            return "file|${f?.path ?: item}|${f?.length() ?: 0}"
        }
        return StreamKeys.stream(item)?.let { "stream|$it" } ?: "url|${item.substringBefore('?')}|${track.id}"
    }

    /** The file's type: a file's own extension, else the transcode's format or the server's suffix. */
    fun suffixOf(item: String, track: DesktopTrack): String? {
        if (item.startsWith("file:", ignoreCase = true)) {
            return runCatching { File(URI(item)).extension }.getOrNull()?.ifEmpty { null }
        }
        return keptSuffix(StreamKeys.parts(item)?.format, track.suffix, track.contentType)
    }
}

/**
 * The song's file for Sing's decoder (AVAssetReader reads local files only): the `file:` item itself (a download, the
 * audio cache, an Inbox file), else the stream's copy in the audio cache ([cached]) when it's there by now, else the
 * stream fetched whole into the work folder. Ready time then includes the fetch (a LAN Navidrome: a second or two).
 */
class FetchingSingSongFiles(
    private val fetcher: AudioFetcher,
    /** The audio cache's copy of a stream URL (`DesktopDownloads.cachedFile`), when it has one. */
    private val cached: (String) -> Path? = { null },
) : SingSongFiles {
    override suspend fun localFile(request: SingRequest, work: SingWorkFiles): File = withContext(Dispatchers.IO) {
        val item = request.item
        if (item.startsWith("file:", ignoreCase = true)) {
            return@withContext File(URI(item)).takeIf { it.isFile } ?: throw IOException("the song's file is gone")
        }
        cached(item)?.toFile()?.takeIf { it.isFile }?.let { return@withContext it }
        val part = work.file("part")
        val type = fetcher.fetch(item, part.toPath()) { _, _ -> }
        val suffix = keptSuffix(StreamKeys.parts(item)?.format, request.suffix, type) ?: throw IOException("unknown audio type")
        val file = work.file(suffix)
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        file
    }
}
