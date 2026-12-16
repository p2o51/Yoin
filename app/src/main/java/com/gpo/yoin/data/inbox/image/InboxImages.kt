package com.gpo.yoin.data.inbox.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.InboxImageRow
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screenshots and photos in the Inbox (YOI-97, the Inbox as a junk drawer). Each one shared in, picked or pasted is
 * copied into the app's own Inbox image folder ([dir]: private, never backed up), made no larger than it needs to be
 * ([MAX_WIDTH], [MAX_PIXELS], [MAX_KEPT_BYTES]; turned the right way up) and kept as an image entry on top of the
 * list at once. Then, in the background and one at a time: its text is read on the device ([reader]), the names in
 * it picked out ([names]: Gemini Nano, else the AI service set up in Settings, else the rules) and looked for in the
 * listener's accounts ([finder]). Both answers are kept in Room, so neither is worked out twice. The picture never
 * leaves the device; its text does only when the AI service in Settings is asked for the names.
 *
 * The copy lives as long as the entry is listed, as a shared audio file's does ([sweep]).
 */
class InboxImages(
    private val dir: File,
    private val repository: InboxRepository,
    private val reader: InboxTextReader,
    private val finder: ImageSongFinder,
    private val names: ImageNameReader = ImageNameReader(device = { null }, cloud = { null }),
    private val clock: () -> Long = System::currentTimeMillis,
    private val sweepDelayMs: Long = GRACE_MS + 1_000L,
) {
    /** A picture handed in: its display [name] and [mimeType] as the app gave them, and how to read it. */
    class SharedImage(
        val name: String?,
        val mimeType: String?,
        val sizeBytes: Long?,
        val open: () -> InputStream?,
    )

    sealed interface Imported {
        data class Kept(val entryId: String, val wasListed: Boolean, val filePath: String, val screenshot: Boolean) : Imported

        /** Not a picture Android can open. */
        data object NotImage : Imported

        /** Larger than [MAX_INPUT_BYTES]. */
        data object TooLarge : Imported

        /** It couldn't be read (the app took its permission back, the disk is full). */
        data object Failed : Imported
    }

    private val work = Channel<Unit>(Channel.CONFLATED)

    /** Copies [image] in and keeps it; [appName] is the app it came from as it names itself. */
    suspend fun import(image: SharedImage, origin: InboxOrigin, appName: String?): Imported = withContext(Dispatchers.IO) {
        val type = image.mimeType?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim()
        if (type != null && !type.startsWith("image/") && type !in GENERIC_TYPES) return@withContext Imported.NotImage
        if ((image.sizeBytes ?: 0L) > MAX_INPUT_BYTES) return@withContext Imported.TooLarge
        dir.mkdirs()
        val stem = UUID.randomUUID().toString()
        val part = File(dir, "$stem.part")
        val hash = try {
            image.open()?.use { input -> copyHashing(input, part, MAX_INPUT_BYTES) }
        } catch (c: CancellationException) {
            part.delete()
            throw c
        } catch (_: Exception) {
            null
        }
        if (hash == null) {
            val tooLarge = part.length() > MAX_INPUT_BYTES
            part.delete()
            return@withContext if (tooLarge) Imported.TooLarge else Imported.Failed
        }
        val kept = try {
            normalize(part, File(dir, stem))
        } catch (c: CancellationException) {
            part.delete()
            throw c
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
        part.delete()
        kept ?: return@withContext Imported.NotImage
        val screenshot = looksLikeScreenshot(image.name, kept.mime, kept.width, kept.height)
        val result = repository.keepImage(
            hash = hash,
            origin = origin,
            appName = appName,
            image = { entryId ->
                InboxImageRow(
                    entryId = entryId,
                    filePath = kept.file.absolutePath,
                    mimeType = kept.mime,
                    width = kept.width,
                    height = kept.height,
                    sizeBytes = kept.file.length(),
                    contentHash = hash,
                    screenshot = screenshot,
                    appName = appName,
                    textState = InboxImageRow.TEXT_PENDING,
                    text = null,
                    linesJson = null,
                    readAt = null,
                    songsState = InboxImageRow.SONGS_PENDING,
                    songsJson = null,
                    checkedAt = null,
                )
            },
            copyExists = { File(it.filePath).exists() },
        )
        val row = repository.image(result.result.entryId)
        if (result.reusedCopy) kept.file.delete()
        poke()
        Imported.Kept(
            entryId = result.result.entryId,
            wasListed = result.result.wasListed,
            filePath = row?.filePath ?: kept.file.absolutePath,
            screenshot = row?.screenshot ?: screenshot,
        )
    }

    /** Wakes the worker: something may be waiting to be read or looked for. */
    fun poke() {
        work.trySend(Unit)
    }

    /**
     * The worker: on each poke (and once now), every listed image not yet read is read, and every one read whose
     * names weren't looked for yet is checked. One at a time, off the main thread. A read that fails (the models
     * still downloading) is kept as failed and tried again on the next poke after [RETRY_MS].
     */
    fun start(scope: CoroutineScope): Job = scope.launch {
        launch { watch(this) }
        // What failed last time (the models were still downloading) is tried again.
        repository.retryFailedImages()
        poke()
        var retries = 0
        for (signal in work) {
            failedThisRound = false
            runCatching { workAll() }.onFailure { if (it is CancellationException) throw it }
            if (failedThisRound && retries < MAX_RETRIES) {
                retries++
                launch {
                    delay(RETRY_MS)
                    repository.retryFailedImages()
                    poke()
                }
            }
        }
    }

    @Volatile
    private var failedThisRound = false

    private suspend fun workAll() {
        for (row in repository.imagesToWork()) {
            if (row.textState == InboxImageRow.TEXT_PENDING) read(row)
            repository.image(row.entryId)?.takeIf {
                it.textState == InboxImageRow.TEXT_READ && it.songsState == InboxImageRow.SONGS_PENDING
            }?.let { check(it) }
        }
    }

    /** Reads [row]'s text now (the worker; the opened image's 重新识别 goes through [reread]). */
    private suspend fun read(row: InboxImageRow) {
        val file = File(row.filePath)
        if (!file.exists()) {
            repository.setImageText(row.entryId, InboxImageRow.TEXT_FAILED, null, null)
            return
        }
        val read = try {
            reader.read(file)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            failedThisRound = true
            null
        }
        when {
            read == null -> repository.setImageText(row.entryId, InboxImageRow.TEXT_FAILED, null, null)
            read.isEmpty -> repository.setImageText(row.entryId, InboxImageRow.TEXT_NONE, null, null)
            else -> repository.setImageText(row.entryId, InboxImageRow.TEXT_READ, read.text, OcrText.encode(read.lines))
        }
    }

    /** Picks the names out of [row]'s text and looks for them; left for later when no account answered. */
    private suspend fun check(row: InboxImageRow) {
        val text = OcrText(OcrText.decode(row.linesJson))
        val read = names.read(text)
        repository.setImageNamesBy(row.entryId, read.by.code)
        val candidates = read.candidates
        if (candidates.isEmpty()) {
            repository.setImageSongs(row.entryId, ImageSong.encode(emptyList()))
            return
        }
        val songs = finder.find(candidates, text.text) ?: return
        // Hand-made changes since (a song saved, torn off or picked) stand.
        val before = ImageSong.decode(repository.image(row.entryId)?.songsJson).associateBy { it.key }
        repository.setImageSongs(row.entryId, ImageSong.encode(songs.map { before[it.key]?.takeIf { b -> b.saved || b.dismissed || b.fixed } ?: it }))
    }

    /** 重新识别: read again from the start (after 清除识别结果, or a read that failed). */
    suspend fun reread(entryId: String) {
        repository.rereadImage(entryId)
        poke()
    }

    /** 清除识别结果: the text read and the songs found go; the picture stays. */
    suspend fun clear(entryId: String) = repository.clearImageReading(entryId)

    /** Looks the names up again (an account added since, a search that failed). */
    suspend fun recheck(entryId: String) {
        val row = repository.image(entryId) ?: return
        if (row.textState != InboxImageRow.TEXT_READ) return
        repository.setImageSongs(entryId, null)
        repository.image(entryId)?.let { check(it) }
    }

    /** Changes one song of [entryId]'s list ([change] on the one with [key]); a new one when [key] isn't there. */
    suspend fun updateSong(entryId: String, key: String, change: (ImageSong?) -> ImageSong?) {
        val row = repository.image(entryId) ?: return
        val songs = ImageSong.decode(row.songsJson)
        val at = songs.indexOfFirst { it.key == key }
        val next = change(songs.getOrNull(at))
        val updated = when {
            at >= 0 && next == null -> songs.filterIndexed { i, _ -> i != at }
            at >= 0 && next != null -> songs.mapIndexed { i, s -> if (i == at) next else s }
            next != null -> songs + next
            else -> songs
        }
        repository.setImageSongs(entryId, ImageSong.encode(updated))
    }

    /** The songs a search for [query] turns up in each account: the 改 picker. */
    suspend fun choices(query: String): List<ImageSongChoice> = finder.choices(query)

    /**
     * Deletes the copies of entries no longer listed once [graceMs] has passed since they left, and anything else
     * in the folder that old no entry holds.
     */
    suspend fun sweep(graceMs: Long = GRACE_MS) = withContext(Dispatchers.IO) {
        val now = clock()
        val keep = HashSet<String>()
        val drop = HashSet<String>()
        repository.imagesWithEntries().forEach { (image, entry) ->
            val listed = entry?.state == InboxEntryRow.STATE_INBOX
            val leftLately = entry != null && now - entry.updatedAt < graceMs
            val name = File(image.filePath).name
            if (listed || leftLately) {
                keep += name
            } else {
                repository.deleteImage(image.entryId)
                drop += name
            }
        }
        dir.listFiles()?.forEach { file ->
            if (file.name in keep) return@forEach
            if (file.name in drop || now - file.lastModified() >= graceMs) file.delete()
        }
    }

    /** Sweeps whenever an image entry leaves the list, once its Undo has had its time; and once now. */
    private suspend fun watch(scope: CoroutineScope) {
        sweep()
        var listed: Set<String>? = null
        repository.images.map { it.keys }.collect { now ->
            val left = listed?.let { (it - now).isNotEmpty() } ?: false
            if (left) {
                scope.launch {
                    delay(sweepDelayMs)
                    sweep()
                }
            }
            // A new image listed: there may be work.
            if (listed != null && (now - listed!!).isNotEmpty()) poke()
            listed = now
        }
    }

    private class Kept(val file: File, val mime: String, val width: Int, val height: Int)

    /**
     * Writes [source] to [target] (+ its extension) as it will be kept: as it came when it is a JPEG, PNG or WebP of
     * a sensible size the right way up; else decoded, turned by its EXIF orientation, scaled to fit [MAX_WIDTH] and
     * [MAX_PIXELS], and written as a JPEG. Null when it isn't a picture Android can open.
     */
    private fun normalize(source: File, target: File): Kept? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        val mime = bounds.outMimeType?.lowercase(Locale.ROOT)
        val orientation = runCatching {
            ExifInterface(source.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val upright = orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED
        val plain = mime in KEPT_AS_IS
        val fits = w <= MAX_WIDTH && w.toLong() * h <= MAX_PIXELS && source.length() <= MAX_KEPT_BYTES
        if (plain && fits && upright) {
            val ext = KEPT_AS_IS.getValue(mime!!)
            val file = File(target.path + ".$ext")
            if (!source.renameTo(file)) source.copyTo(file, overwrite = true)
            return Kept(file, mime, w, h)
        }
        val scale = minOf(1.0, MAX_WIDTH.toDouble() / w, sqrt(MAX_PIXELS.toDouble() / (w.toLong() * h)))
        var sample = 1
        while (w / (sample * 2) >= w * scale && h / (sample * 2) >= h * scale) sample *= 2
        val decoded = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val tw = (w * scale).roundToInt().coerceAtLeast(1)
        val th = (h * scale).roundToInt().coerceAtLeast(1)
        val matrix = Matrix().apply {
            postScale(tw.toFloat() / decoded.width, th.toFloat() / decoded.height)
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
            }
        }
        val out = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (out !== decoded) decoded.recycle()
        val file = File(target.path + ".jpg")
        file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        val kept = Kept(file, "image/jpeg", out.width, out.height)
        out.recycle()
        return kept
    }

    private fun copyHashing(input: InputStream, file: File, max: Long): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        file.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > max) return null
                digest.update(buffer, 0, n)
                output.write(buffer, 0, n)
            }
        }
        if (total == 0L) return null
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** How long a copy outlives its entry leaving the list: the archive's Undo has had its time. */
        const val GRACE_MS: Long = 30_000L

        /** How long after a failed read the worker tries again, and how many times in one run of the app. */
        const val RETRY_MS: Long = 60_000L
        private const val MAX_RETRIES = 5

        /** The largest picture taken in. */
        const val MAX_INPUT_BYTES: Long = 40L * 1024 * 1024

        /** Kept no wider than this: a phone screenshot's width, text still sharp. */
        const val MAX_WIDTH: Int = 1600

        /** Kept no larger than this many pixels (a long scrolling screenshot at 1440 wide fits). */
        const val MAX_PIXELS: Long = 16L * 1024 * 1024

        /** A copy kept as it came is no larger than this. */
        const val MAX_KEPT_BYTES: Long = 12L * 1024 * 1024

        /** Most pictures taken in at a time (a share of many): the free Inbox holds ten things. */
        const val MAX_PER_SHARE: Int = 10

        private const val JPEG_QUALITY = 90

        private val KEPT_AS_IS = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp")

        private val GENERIC_TYPES = setOf("application/octet-stream", "*/*")

        private val SCREENSHOT_NAMES = listOf("screenshot", "screen_shot", "screen shot", "截屏", "截图", "スクリーンショット", "スクショ", "capture")

        /** By its name ("Screenshot_2026…"), else by its kind and shape (a tall PNG). */
        fun looksLikeScreenshot(name: String?, mime: String?, width: Int, height: Int): Boolean {
            val n = name?.lowercase(Locale.ROOT).orEmpty()
            if (SCREENSHOT_NAMES.any { it in n }) return true
            return (mime == "image/png" || mime == "image/webp") && height >= width * 1.6
        }
    }
}
