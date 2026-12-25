package com.gpo.yoin.data.inbox

import android.media.MediaMetadataRetriever
import android.net.Uri
import com.gpo.yoin.data.local.InboxEntryRow
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a shared file's tags say; each null when the file doesn't say. */
data class InboxAudioTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationSec: Int? = null,
    val picture: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean = other is InboxAudioTags && title == other.title && artist == other.artist &&
        album == other.album && durationSec == other.durationSec && picture.contentEquals(other.picture)

    override fun hashCode(): Int = listOf(title, artist, album, durationSec, picture?.contentHashCode()).hashCode()
}

/** Reads a file's tags; never throws (a file it can't read has none). */
fun interface InboxAudioTagReader {
    fun read(file: File): InboxAudioTags

    companion object {
        /** The platform's reader (ID3, MP4, Vorbis comments, FLAC). */
        val Platform = InboxAudioTagReader { file ->
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    fun key(k: Int) = retriever.extractMetadata(k)?.trim()?.takeIf(String::isNotEmpty)
                    InboxAudioTags(
                        title = key(MediaMetadataRetriever.METADATA_KEY_TITLE),
                        artist = key(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                            ?: key(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                        album = key(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                        durationSec = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                            ?.let { ((it + 500) / 1000).toInt() }?.takeIf { it > 0 },
                        picture = retriever.embeddedPicture,
                    )
                } finally {
                    retriever.release()
                }
            }.getOrDefault(InboxAudioTags())
        }
    }
}

/**
 * Audio files shared into the Inbox from another app (WeChat, Files; Inbox phase 2): each is copied into the app's
 * own Inbox folder ([dir]: private, never backed up), its tags read (title, artist, album, cover; else its name),
 * and kept as a song entry that plays from the copy at once ([InboxOriginal.Type.File]), then looked for in each
 * account like any other.
 *
 * The copy lives only as long as the entry is listed (owner's decision): archived (once the archive's Undo has had
 * its time, [GRACE_MS]), added to a library, rolled off, or deleted, it goes ([sweep]).
 */
class InboxAudioFiles(
    private val dir: File,
    private val repository: InboxRepository,
    private val matchMissing: (entryId: String) -> Unit = {},
    private val tags: InboxAudioTagReader = InboxAudioTagReader.Platform,
    private val clock: () -> Long = System::currentTimeMillis,
    /** How long a copy outlives its entry leaving the list: never less than the Undo on offer, however long that is. */
    private val graceMs: () -> Long = { GRACE_MS },
    /** The entries whose add can still be called back, or is under way: theirs stay whatever the clock says. */
    private val held: InboxHeldStore = InboxHeldStore.None,
    /** How long after an entry left the watched sweep comes; null: a beat past [graceMs] (tests shorten it). */
    private val sweepDelayMs: Long? = null,
) {
    /** A shared file: its display [name] and [mimeType] as the sharing app gave them, and how to read it. */
    class SharedAudio(
        val name: String?,
        val mimeType: String?,
        val sizeBytes: Long?,
        val open: () -> InputStream?,
    )

    sealed interface Imported {
        data class Kept(val entryId: String, val wasListed: Boolean, val title: String, val artist: String, val coverUrl: String?, val format: String) : Imported

        /** Not an audio file Yoin plays (by its name and type). */
        data object NotAudio : Imported

        /** Larger than [MAX_BYTES]. */
        data object TooLarge : Imported

        /** It couldn't be read (the app took its permission back, the disk is full). */
        data object Failed : Imported
    }

    /** Copies [audio] in and keeps it; [appName] is the app it came from as it names itself ("微信"). */
    suspend fun import(audio: SharedAudio, appName: String?): Imported = withContext(Dispatchers.IO) {
        // What the name and type say; a type that is plainly something else (a PDF) is refused before any copy.
        val claimed = formatOf(audio.name, audio.mimeType)
        if (claimed == null && !mayBeAudio(audio.mimeType)) return@withContext Imported.NotAudio
        if ((audio.sizeBytes ?: 0L) > MAX_BYTES) return@withContext Imported.TooLarge
        dir.mkdirs()
        val stem = UUID.randomUUID().toString()
        val part = File(dir, "$stem.part")
        val copied = try {
            audio.open()?.use { input -> copyAtMost(input, part, MAX_BYTES) } ?: false
        } catch (c: CancellationException) {
            part.delete()
            throw c
        } catch (_: Exception) {
            false
        }
        if (!copied) {
            val tooLarge = part.length() > MAX_BYTES
            part.delete()
            return@withContext if (tooLarge) Imported.TooLarge else Imported.Failed
        }
        // The bytes have the last word (YOI-97): Android's own type table calls an .m4a "audio/mpeg", so an .m4a
        // shared under a name with no extension was kept as an MP3, and AAC's other types weren't taken at all.
        val format = sniff(part) ?: claimed ?: run {
            part.delete()
            return@withContext Imported.NotAudio
        }
        val file = File(dir, "$stem.$format")
        if (!part.renameTo(file)) {
            part.delete()
            return@withContext Imported.Failed
        }
        val read = tags.read(file)
        val cover = read.picture?.takeIf { it.isNotEmpty() }?.let { bytes ->
            runCatching { File(dir, "$stem.cover").apply { writeBytes(bytes) } }.getOrNull()
        }?.let { Uri.fromFile(it).toString() }
        val title = read.title ?: nameOf(audio.name) ?: format.uppercase(Locale.ROOT)
        val artist = read.artist.orEmpty()
        val draft = InboxDraft(
            kind = InboxKind.Song,
            title = title,
            artist = artist,
            album = read.album,
            artworkUrl = cover,
            durationSec = read.durationSec,
            origin = InboxOrigin.File,
            originService = appName,
        )
        val result = repository.keepWithOriginal(draft, { entryId, now ->
            InboxOriginal(
                entryId = entryId,
                type = InboxOriginal.Type.File,
                pageUrl = null,
                tracks = listOf(InboxOriginalTrack(title, artist, read.album, read.durationSec, source = file.name)),
                coverUrl = cover,
                downloadable = false,
                format = format,
                appName = appName,
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                expired = false,
                readAt = now,
            )
        })
        matchMissing(result.entryId)
        val entry = repository.entry(result.entryId)
        Imported.Kept(
            entryId = result.entryId,
            wasListed = result.wasListed,
            title = entry?.title ?: title,
            artist = entry?.artist ?: artist,
            coverUrl = entry?.artworkUrl ?: cover,
            format = format,
        )
    }

    /**
     * Deletes the copies of entries no longer listed (archived, added to a library, rolled off, gone) once
     * [graceMs] has passed since they left, and anything else in the folder that long that no entry holds. An
     * entry that leaves for good loses its audio with it.
     */
    suspend fun sweep(graceMs: Long = this.graceMs()) = withContext(Dispatchers.IO) {
        val now = clock()
        val keep = HashSet<String>()
        val drop = HashSet<String>()
        // Before the entries: one is held before it leaves the list, and let go only once it is back or added for good.
        val held = held.ids()
        repository.originalsWithEntries()
            .filter { (original, _) -> original.type == InboxOriginal.Type.File }
            .forEach { (original, entry) ->
                val listed = entry?.state == InboxEntryRow.STATE_INBOX
                val leftLately = entry != null && now - entry.updatedAt < graceMs
                val names = listOfNotNull(
                    original.filePath?.let { File(it).name },
                    original.coverUrl?.let { Uri.parse(it).lastPathSegment },
                )
                if (listed || leftLately || original.entryId in held) {
                    keep += names
                } else {
                    repository.deleteOriginal(original.entryId)
                    drop += names
                }
            }
        // What a gone entry held goes now; anything else no entry holds once it is that old (an import cut short).
        dir.listFiles()?.forEach { file ->
            if (file.name in keep) return@forEach
            if (file.name in drop || now - file.lastModified() >= graceMs) file.delete()
        }
    }

    /**
     * Sweeps whenever an entry with a copy leaves the list, whichever way it went (archived, added to a library,
     * rolled off by a new share, deleted), once its Undo has had its time; and once now, for what left while Yoin
     * wasn't running. App-scoped: shares that evict older ones while the Inbox is never opened are cleaned up too.
     */
    fun watch(scope: CoroutineScope): Job = scope.launch {
        sweep()
        var listed: Set<String>? = null
        repository.originals.map { it.keys }.collect { now ->
            // The first look also sweeps once the grace has passed: an entry that left just before the watch began
            // (or before its first look arrived) is otherwise never seen leaving.
            val left = listed?.let { (it - now).isNotEmpty() } ?: true
            if (left) {
                launch {
                    delay(sweepDelayMs ?: (graceMs() + SWEEP_MARGIN_MS))
                    sweep()
                }
            }
            listed = now
        }
    }

    private fun copyAtMost(input: InputStream, file: File, max: Long): Boolean {
        var total = 0L
        file.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > max) return false
                output.write(buffer, 0, n)
            }
        }
        return total > 0
    }

    companion object {
        /** How long a copy outlives its entry leaving the list: the archive's Undo (a long snackbar) has had its time. */
        const val GRACE_MS: Long = 30_000L

        /** A beat past the grace before a watched sweep, so the entry that left is surely past its grace. */
        const val SWEEP_MARGIN_MS: Long = 1_000L

        /** The largest file kept (a long lossless live set fits). */
        const val MAX_BYTES: Long = 600L * 1024 * 1024

        /** The formats Yoin keeps, by extension. */
        val FORMATS: Set<String> = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac")

        private val MIME_FORMATS = mapOf(
            "audio/mpeg" to "mp3",
            "audio/mp3" to "mp3",
            "audio/x-mp3" to "mp3",
            "audio/mpeg3" to "mp3",
            "audio/x-mpeg" to "mp3",
            "audio/mp4" to "m4a",
            "audio/x-m4a" to "m4a",
            "audio/m4a" to "m4a",
            "audio/mp4a-latm" to "m4a",
            "audio/x-m4b" to "m4a",
            "audio/aac" to "aac",
            "audio/x-aac" to "aac",
            "audio/aacp" to "aac",
            "audio/aac-adts" to "aac",
            "audio/x-hx-aac-adts" to "aac",
            "audio/vnd.dlna.adts" to "aac",
            "audio/flac" to "flac",
            "audio/x-flac" to "flac",
            "audio/ogg" to "ogg",
            "application/ogg" to "ogg",
            "audio/opus" to "opus",
            "audio/wav" to "wav",
            "audio/x-wav" to "wav",
            "audio/wave" to "wav",
        )

        /** Other names the kept formats go by ("02.m4b" is an .m4a). */
        private val EXTENSION_FORMATS = mapOf("m4b" to "m4a", "mp4a" to "m4a", "oga" to "ogg", "wave" to "wav")

        /** The file's format by its name, else its type; null when neither says it is audio Yoin keeps. */
        fun formatOf(name: String?, mimeType: String?): String? {
            val ext = name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
                ?.let { if (it in FORMATS) it else EXTENSION_FORMATS[it] }
            return ext ?: mimeType?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim()?.let(MIME_FORMATS::get)
        }

        /**
         * A type that may still be audio its name and type don't say: none, any audio type, or a generic one (a file
         * manager's "application/octet-stream", a share typed as anything, an audio-only "video/mp4"). Its bytes decide.
         */
        fun mayBeAudio(mimeType: String?): Boolean {
            val type = mimeType?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim()?.takeIf(String::isNotEmpty) ?: return true
            return type.startsWith("audio/") || type in GENERIC_TYPES
        }

        private val GENERIC_TYPES = setOf("application/octet-stream", "*/*", "application/ogg", "application/x-flac", "video/mp4")

        /** [file]'s format by its first bytes ([sniff]); null when they say nothing Yoin keeps (or it can't be read). */
        fun sniff(file: File): String? = runCatching {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(HEAD_BYTES)
                val n = raf.read(head).coerceAtLeast(0)
                val id3 = id3Size(head, n)
                if (id3 == null) return@use sniff(head, n)
                // An ID3 tag (a cover can make it large) comes before MP3 frames, and now and then before FLAC or AAC.
                raf.seek(id3)
                val after = ByteArray(HEAD_BYTES)
                val m = raf.read(after).coerceAtLeast(0)
                sniff(after, m) ?: "mp3"
            }
        }.getOrNull()

        /** The container [head] (its first [length] bytes) begins: an MP4 (an .m4a), FLAC, Ogg, WAV, ADTS AAC, MP3. */
        fun sniff(head: ByteArray, length: Int = head.size): String? {
            fun at(offset: Int, text: String) = length >= offset + text.length &&
                text.indices.all { head[offset + it] == text[it].code.toByte() }
            fun u(i: Int) = head[i].toInt() and 0xFF
            return when {
                at(4, "ftyp") -> "m4a"
                at(0, "fLaC") -> "flac"
                at(0, "OggS") -> if (at(28, "OpusHead")) "opus" else "ogg"
                at(0, "RIFF") && at(8, "WAVE") -> "wav"
                id3Size(head, length) != null -> "mp3"
                length >= 2 && u(0) == 0xFF && (u(1) and 0xF0) == 0xF0 && (u(1) and 0x06) == 0 -> "aac"
                length >= 2 && u(0) == 0xFF && (u(1) and 0xE0) == 0xE0 && (u(1) and 0x06) != 0 -> "mp3"
                else -> null
            }
        }

        /** Where the audio begins after an ID3v2 tag at the start of [head]; null when there is none. */
        private fun id3Size(head: ByteArray, length: Int): Long? {
            if (length < 10 || head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return null
            val size = (6..9).fold(0L) { acc, i -> (acc shl 7) or (head[i].toLong() and 0x7F) }
            val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
            return 10 + size + footer
        }

        private const val HEAD_BYTES = 64

        /** A file's name without its extension, as a title ("02 晴天.flac" → "02 晴天"). */
        fun nameOf(name: String?): String? = name?.substringAfterLast('/')?.let { n ->
            if ('.' in n) n.substringBeforeLast('.') else n
        }?.replace('_', ' ')?.trim()?.takeIf(String::isNotEmpty)
    }
}
