package com.gpo.yoin.data.inbox.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.shared.inbox.image.placeOf
import com.gpo.yoin.util.runSuspendCatching
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** How long a copy outlives its entry leaving the list: never less than the Undo on offer, however long that is. */
    private val graceMs: () -> Long = { GRACE_MS },
    /** Whether Yoin is on screen: a picture left for Gemini Nano while it wasn't is read when it is again. */
    private val onScreen: Flow<Boolean> = flowOf(true),
    /**
     * When a look-up no account answered is worth trying again: the network back, the account in use changed or
     * reconnected, an account added.
     */
    private val lookupsAgain: Flow<Any?> = emptyFlow(),
    /** How long the names of one picture are looked for before the look-up counts as not reached. */
    private val lookupTimeoutMs: Long = LOOKUP_TIMEOUT_MS,
    /** Where the camera's photos wait to be saved ([PHOTO_DIR]); null: nowhere. */
    private val photos: File? = null,
    /** Where the copies handed to other apps lie ([SHARED_DIR]); null: nowhere. */
    private val shared: File? = null,
    /** How long after a failed round the worker tries again, one after another ([RETRY_DELAYS]). */
    private val retryDelays: List<Long> = RETRY_DELAYS,
) {
    /** A picture handed in: its display [name] and [mimeType] as the app gave them, and how to read it. */
    class SharedImage(
        val name: String?,
        val mimeType: String?,
        val sizeBytes: Long?,
        /** Where it is, to draw it before it is kept; null when only [open] can tell. */
        val uri: android.net.Uri? = null,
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

    /**
     * What a photo not kept yet says ([look]), or words typed or pasted do ([songsInText]): the text read and the songs
     * it names ([songs]; null when they couldn't be looked for: no text recognizer yet, no account answered). [unread]:
     * why the text wasn't read, or not all of it. Handed to [import], it isn't worked out twice.
     */
    class Look internal constructor(
        internal val text: OcrText?,
        internal val names: ImageNameReader.Read?,
        val songs: List<ImageSong>?,
        val unread: Unread? = null,
        /** Some names couldn't be looked for: they aren't among the [songs]. */
        internal val more: Boolean = false,
    ) {
        /** Nothing found here isn't "none": the text wasn't (all) read, or its names couldn't (all) be looked for. */
        val unreached: Boolean get() = songs == null || unread != null || more

        /** The names were picked out by the AI service in Settings: the text went there. */
        val textSent: Boolean get() = names?.by == NamesBy.Cloud
    }

    /** Why a photo's text wasn't read: a recognizer still on its way to the device, or it couldn't be. */
    enum class Unread { Downloading, Failed }

    private val work = Channel<Unit>(Channel.CONFLATED)

    /**
     * Reads [image] without keeping it (the "+" panel's photo, its songs shown under it before 保存): its text on the
     * device, the names in it and those looked for in every account, exactly as a kept picture's are.
     */
    suspend fun look(image: SharedImage): Look = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val stem = "look-" + UUID.randomUUID()
        val part = File(dir, "$stem.part")
        var file: File? = null
        try {
            val copied = image.open()?.use { input -> copyHashing(input, part, MAX_INPUT_BYTES) } != null
            file = if (copied) normalize(part, File(dir, stem))?.file else null
            val read = file?.let { reader.read(it) } ?: return@withContext Look(null, null, null, Unread.Failed)
            // Some recognizers still on their way: what is here is shown, and the kept picture is read again in full.
            val text = read.text.takeUnless { read.partial }
            val unread = Unread.Downloading.takeIf { read.partial }
            if (read.partial) fetchModels()
            if (read.text.isEmpty) return@withContext Look(text, null, if (read.partial) null else emptyList(), unread)
            val names = names.read(read.text) ?: return@withContext Look(text, null, null, unread)
            if (names.candidates.isEmpty()) return@withContext Look(text, names, emptyList(), unread)
            val looked = finder.find(names.candidates, read.text.text, lookupTimeoutMs)
            Look(text, names, looked.songs, unread, more = looked.left.isNotEmpty())
        } catch (c: CancellationException) {
            throw c
        } catch (_: TextModelsMissing) {
            fetchModels()
            Look(null, null, null, Unread.Downloading)
        } catch (_: OutOfMemoryError) {
            Look(null, null, null, Unread.Failed)
        } catch (_: Exception) {
            Look(null, null, null, Unread.Failed)
        } finally {
            part.delete()
            file?.delete()
        }
    }

    /** Asks for the recognizers not here yet, as a kept picture that waits for them does; not waited for. */
    private fun fetchModels() {
        workScope?.launch { runSuspendCatching { reader.fetch() } }
    }

    /**
     * Copies [image] in and keeps it; [appName] is the app it came from as it names itself. [look]: what was already
     * read off it ([look]), kept with it.
     */
    suspend fun import(image: SharedImage, origin: InboxOrigin, appName: String?, look: Look? = null): Imported = withContext(Dispatchers.IO) {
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
                ).with(look)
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

    /** A new row with what [look] already read; the worker picks up from there (a row without it, from the start). */
    private fun InboxImageRow.with(look: Look?): InboxImageRow {
        val text = look?.text ?: return this
        val now = clock()
        if (text.isEmpty) return copy(textState = InboxImageRow.TEXT_NONE, readAt = now)
        return copy(
            textState = InboxImageRow.TEXT_READ,
            text = text.text,
            linesJson = OcrText.encode(text.lines),
            readAt = now,
            namesBy = look.names?.by?.code,
            namesJson = look.names?.let { ImageName.encode(it.candidates) },
            songsState = if (look.songs != null && !look.more) InboxImageRow.SONGS_CHECKED else InboxImageRow.SONGS_PENDING,
            songsJson = look.songs?.let(ImageSong::encode),
            checkedAt = look.songs?.let { now },
        )
    }

    /** Wakes the worker: something may be waiting to be read or looked for. */
    fun poke() {
        work.trySend(Unit)
    }

    /**
     * The worker: on each poke (and once now), every listed image not yet read is read, and every one read whose
     * names weren't looked for yet is checked. One at a time, off the main thread. A read that finds no text
     * recognizer on the device yet waits ([InboxImageRow.TEXT_WAITING]) while [models] asks Play services for them
     * and reads it the moment one is here; one read while some were still missing is read again once all are. A read
     * that fails otherwise is kept as failed and tried again after [retryDelays], and when its page is opened. The
     * delays start over after a round where nothing failed, and when the network or the accounts change.
     */
    fun start(scope: CoroutineScope): Job = scope.launch {
        workScope = this
        launch { watch(this) }
        // Back on screen: what was left for Gemini Nano while Yoin wasn't (Nano answers only the app in front).
        launch { onScreen.distinctUntilChanged().collect { if (it) poke() } }
        // The network back, an account reconnected or added: the names no account could be asked about, again.
        launch {
            lookupsAgain.collect {
                retries = 0
                // What other accounts said may not hold for the ones there are now.
                rounds.clear()
                if (repository.retryUnreachedImages()) poke()
                launch { lookUp(_unanswered.value.toList()) }
            }
        }
        // What failed or waited last time is tried again.
        repository.retryFailedImages()
        repository.retryUnreachedImages()
        poke()
        for (signal in work) {
            failedThisRound = false
            runCatching { workAll() }.onFailure { if (it is CancellationException) throw it }
            if (!failedThisRound) {
                retries = 0
            } else if (retries < retryDelays.size) {
                val wait = retryDelays[retries++]
                launch {
                    delay(wait)
                    repository.retryFailedImages()
                    repository.retryUnreachedImages()
                    poke()
                }
            }
        }
    }

    @Volatile
    private var failedThisRound = false

    /** Timed retries since the last round where nothing failed (or the network or accounts last changed). */
    @Volatile
    private var retries = 0

    @Volatile
    private var workScope: CoroutineScope? = null

    /** Entries read while some recognizers were still downloading: read again once all are here. */
    private val partial: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet())

    private var watches = 0

    private val models = TextModelWatch(reader, onMore = { _, all -> modelsArrived(all) })

    /** Waits for the recognizers still missing (one watch at a time, [MAX_WATCHES] in one run of the app). */
    private fun watchModels(ready: Set<OcrScript>) {
        val scope = workScope ?: return
        synchronized(models) {
            if (models.watching || watches >= MAX_WATCHES) return
            watches++
            models.start(scope, ready)
        }
    }

    /** More recognizers are here: what waited is read now; once all are, what was read without some is read again. */
    private suspend fun modelsArrived(all: Boolean) {
        repository.retryWaitingImages()
        if (all) {
            val again = synchronized(partial) { partial.toList().also { partial.clear() } }
            for (entryId in again) {
                val row = repository.image(entryId) ?: continue
                // Not when the listener has worked on its songs since (saved, torn off or picked one).
                val touched = ImageSong.decode(row.songsJson).any { it.touched || it.dismissed }
                if (row.textState == InboxImageRow.TEXT_READ && !touched) restart(entryId, keep = ImageSong::byHand, repository::rereadImage)
            }
        }
        poke()
    }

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
        // The listener's own songs stay on the list, in the lines as they are read now.
        suspend fun keep(state: String, text: OcrText? = null) = writes.withLock {
            val own = ImageSong.decode(repository.image(row.entryId)?.songsJson).map { if (it.added) it.readAgain(text?.lines.orEmpty()) else it.copy(also = emptyList()) }
            repository.setImageText(row.entryId, state, text?.text, text?.let { OcrText.encode(it.lines) }, own.takeIf { it.isNotEmpty() }?.let(ImageSong::encode))
        }
        if (!file.exists()) {
            keep(InboxImageRow.TEXT_FAILED)
            return
        }
        val outcome = try {
            Result.success(reader.read(file))
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Result.failure(e)
        }
        val read = outcome.getOrNull()
        when (val state = textStateOf(outcome)) {
            InboxImageRow.TEXT_READ -> {
                keep(state, read!!.text)
                if (read.partial) {
                    partial += row.entryId
                    watchModels(OcrScript.entries.toSet() - read.missing)
                }
            }
            InboxImageRow.TEXT_WAITING -> {
                keep(state)
                watchModels(OcrScript.entries.toSet() - (read?.missing ?: OcrScript.entries.toSet()))
            }
            InboxImageRow.TEXT_FAILED -> {
                failedThisRound = true
                keep(state)
            }
            else -> keep(state)
        }
    }

    /**
     * Picks the names out of [row]'s text and looks for them. Left as it is (still to check) while Gemini Nano waits
     * for Yoin to be on screen again. The names are picked out once a picture and kept ([InboxImageRow.namesJson]): a
     * look-up no account answered (offline, signed out, none at all, nothing in [lookupTimeoutMs], or it wants to be left
     * alone) keeps them as [ImageSong.UNLOOKED] ([InboxImageRow.SONGS_UNREACHED], shown) and is tried again with them,
     * never asking the model again, nor the accounts for a name that was answered ([rounds]).
     */
    private suspend fun check(row: InboxImageRow) {
        val text = OcrText(OcrText.decode(row.linesJson))
        val candidates = ImageName.decode(row.namesJson) ?: run {
            val read = names.read(text) ?: return
            repository.setImageNames(row.entryId, read.by.code, ImageName.encode(read.candidates))
            read.candidates
        }
        val earlier = rounds[row.entryId].orEmpty()
        val looked = finder.find(candidates.filterNot { it in earlier }, text.text, lookupTimeoutMs)
        val settled = earlier + looked.settled
        if (looked.left.isNotEmpty()) {
            rounds[row.entryId] = settled
            // Getting on: the waits start over.
            if (looked.settled.isNotEmpty()) retries = 0
            if (looked.failed) failedThisRound = true
            looked.restMs?.let(::goOnIn)
        } else {
            rounds.remove(row.entryId)
        }
        writes.withLock {
            val before = ImageSong.decode(repository.image(row.entryId)?.songsJson)
            val songs = candidates.mapNotNull { name ->
                if (name in settled) return@mapNotNull settled[name]
                // Not reached: what was found before is no less true.
                before.firstOrNull { it.names(name.key, name.title, name.artist) || !it.added && it.alsoNamed(name.title, name.artist) }
                    ?.takeIf { it.answers.isNotEmpty() } ?: looked.left[name]?.takeUnless { name.weak }
            }.distinctBy { it.key }.oneRowEach().withHandMade(before)
            if (looked.left.isEmpty()) repository.setImageSongs(row.entryId, ImageSong.encode(songs)) else repository.setImageUnreached(row.entryId, ImageSong.encode(songs))
        }
    }

    /** What earlier look-ups of a picture's names settled, by its entry, while some are still to be asked about. */
    private val rounds = ConcurrentHashMap<String, Map<SongCandidate, ImageSong?>>()

    /** The names left because an account wants to be left alone are looked for once it has been. */
    private fun goOnIn(restMs: Long) {
        workScope?.launch {
            delay(restMs)
            repository.retryUnreachedImages()
            poke()
        }
    }

    /**
     * Hand-made changes since (a song saved, torn off or picked) stand, and so does a song the listener put there; one
     * read now that is that very song is another place it stands at, not a second row.
     */
    private fun List<ImageSong>.withHandMade(before: List<ImageSong>): List<ImageSong> {
        val made = before.filter { !it.byHand && (it.touched || it.dismissed) }
        val merged = map { read ->
            val was = before.firstOrNull { !it.byHand && it.names(read.key, read.candidateTitle, read.candidateArtist) }
            // Words of the picture that turned out to be this song are marked still.
            val song = read.copy(also = (read.also + was?.also.orEmpty().filter { it.spans.isNotEmpty() }).distinct())
            val own = was?.takeIf { it in made } ?: return@map song
            // Its other accounts' answers are as new as the look-up; but not once the listener made it another song.
            val told = song.answers.takeIf { own.isStill(song) }.orEmpty().filterKeys { it !in own.answers }
            own.withAnswers(told).copy(key = song.key, lines = song.lines, also = song.also)
        }
        // One put right by hand whose name isn't read this time, too.
        val lost = made.filter { own -> own.touched && !own.dismissed && none { own.names(it.key, it.candidateTitle, it.candidateArtist) } }
        return (before.filter { it.added } + merged + lost + before.filter { it.byHand && !it.added }).takenIn()
    }

    /** Whether this is the name [key] ([title] by [artist]) stands for, though another song may have its title now. */
    private fun ImageSong.names(key: String, title: String, artist: String?): Boolean =
        this.key == key || !byHand && ImageNoise.fold(candidateTitle) == ImageNoise.fold(title) &&
            candidateArtist != null && artist != null && ImageNoise.fold(candidateArtist) == ImageNoise.fold(artist)

    /** 重新识别: read again from the start (after 清除识别结果, or a read that failed). */
    suspend fun reread(entryId: String) {
        restart(entryId, keep = { !it.dismissed && (it.byHand || it.touched) }, repository::rereadImage)
        poke()
    }

    /** The reading goes ([how]), but for the songs to [keep]. */
    private suspend fun restart(entryId: String, keep: (ImageSong) -> Boolean, how: suspend (String, String?) -> Unit) = writes.withLock {
        val kept = ImageSong.decode(repository.image(entryId)?.songsJson).filter(keep)
        rounds.remove(entryId)
        how(entryId, kept.takeIf { it.isNotEmpty() }?.let(ImageSong::encode))
    }

    /**
     * Its page opened: a read that failed or waited for the recognizers is tried again now, and so is a look-up no
     * account answered.
     */
    suspend fun opened(entryId: String) {
        val read = repository.retryImage(entryId)
        val looked = repository.retryUnreachedImage(entryId)
        if (read || looked) poke()
    }

    /** 清除识别结果: the text read and the songs found go; the picture stays, and so do the songs the listener put there. */
    suspend fun clear(entryId: String) = restart(entryId, keep = { !it.dismissed && it.byHand }, repository::clearImageReading)

    /**
     * Looks the names up again (an account added since, a search that failed), with the names already picked out:
     * the model isn't asked again. What was found and done by hand stays until the new answer.
     */
    suspend fun recheck(entryId: String) {
        if (repository.lookAgainImage(entryId)) poke()
    }

    /** Every change of a list goes one after the other: look-ups answer whenever they do. */
    private val writes = Mutex()

    private suspend fun edit(entryId: String, change: (List<ImageSong>) -> List<ImageSong>) = writes.withLock {
        val row = repository.image(entryId) ?: return@withLock
        val songs = ImageSong.decode(row.songsJson)
        val next = change(songs)
        if (next != songs) repository.setImageSongsOnly(entryId, ImageSong.encode(next))
    }

    /** 从图片中移除: the song [key] torn off, as it was before; null when it isn't there. */
    suspend fun remove(entryId: String, key: String): ImageSong? {
        var was: ImageSong? = null
        updateSong(entryId, key) { song -> song.also { was = it }.copy(dismissed = true) }
        return was
    }

    /**
     * [remove] undone. The picture may have been read again since, or its reading cleared, and what was torn off isn't
     * kept then: a song the listener had a hand in comes back all the same, in the lines as they are now.
     */
    suspend fun putBack(entryId: String, song: ImageSong) = writes.withLock {
        val row = repository.image(entryId) ?: return@withLock
        val songs = ImageSong.decode(row.songsJson)
        val next = when {
            songs.any { it.key == song.key } -> songs.map { if (it.key == song.key) it.copy(dismissed = false) else it }
            song.added -> listOf(song.readAgain(OcrText.decode(row.linesJson))) + songs
            song.byHand || song.touched -> songs + song.copy(also = emptyList())
            else -> songs
        }.takenIn()
        if (next != songs) repository.setImageSongsOnly(entryId, ImageSong.encode(next))
    }

    /** Changes the song [key] of [entryId]'s list; nothing when it isn't there (any more). */
    suspend fun updateSong(entryId: String, key: String, change: (ImageSong) -> ImageSong) =
        edit(entryId) { songs -> songs.map { if (it.key == key) change(it) else it } }

    // ---- A song put on the list by the listener, and what one account has (YOI-226) ----

    /** One song asked of one account. */
    data class LookUp(val entryId: String, val key: String, val profileId: String)

    /** The song [key]; [isNew]: it wasn't on the list before. */
    data class Added(val key: String, val isNew: Boolean)

    private val _looking = MutableStateFlow<Set<LookUp>>(emptySet())

    /** Asked now. */
    val looking: StateFlow<Set<LookUp>> = _looking.asStateFlow()

    /** Asked, and the account couldn't be: they are asked again once the network or the accounts change. */
    private val _unanswered = MutableStateFlow<Set<LookUp>>(emptySet())
    val unanswered: StateFlow<Set<LookUp>> = _unanswered.asStateFlow()

    private val _same = MutableSharedFlow<LookUp>(extraBufferCapacity = 8)

    /** A song put on the list turned out to be one that is there already: that one ([LookUp.key]), the only one left. */
    val same: SharedFlow<LookUp> = _same.asSharedFlow()

    /** Puts [song] ([ImageSong.added]) on top of [entryId]'s list, unless its words name a song that is there. */
    suspend fun add(entryId: String, song: ImageSong): Added {
        var added = Added(song.key, isNew = true)
        edit(entryId) { songs ->
            val there = songs.firstOrNull { !it.dismissed && it.reads(song.query) }
            if (there != null) {
                added = Added(there.key, isNew = false)
                songs
            } else {
                // The same words thrown out before: wanted after all.
                listOf(song) + songs.filterNot { it.key == song.key }
            }
        }
        return added
    }

    /**
     * What [profileId]'s account has for the song [key], asked now and kept. [justAdded]: the listener put it on the list
     * this moment, and if it turns out to be one that is there already, there is one row ([same]). At any other time no
     * answer takes a row away: another account may know two songs of the list as one.
     */
    suspend fun lookUp(entryId: String, key: String, profileId: String, justAdded: Boolean = false) =
        lookUp(listOf(LookUp(entryId, key, profileId)), justAdded)

    /** Each of [asks] that isn't being asked already, in their order. */
    private suspend fun lookUp(asks: List<LookUp>, justAdded: Boolean = false) {
        val own = asks.filter { ask -> ask !in _looking.getAndUpdate { it + ask } }
        try {
            _unanswered.update { it - own.toSet() }
            val rows = own.map { it.entryId }.distinct().associateWith { repository.image(it) }
            coroutineScope {
                own.forEach { ask ->
                    // Each is in the account's queue before the next one starts.
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            lookUp(ask, rows[ask.entryId], justAdded)
                        } finally {
                            _looking.update { it - ask }
                        }
                    }
                }
            }
        } finally {
            _looking.update { it - own.toSet() }
        }
    }

    private suspend fun lookUp(ask: LookUp, read: InboxImageRow?, justAdded: Boolean) {
        var row = read
        var told = false
        while (!told) {
            val song = ImageSong.decode(row?.songsJson).firstOrNull { it.key == ask.key } ?: return
            val answer = finder.answerIn(ask.profileId, song, row?.text.orEmpty())
            if (answer == null) {
                _unanswered.update { it + ask }
                goOnWith(ask.profileId)
                return
            }
            edit(ask.entryId) { songs ->
                val now = songs.firstOrNull { it.key == ask.key }
                // Put right meanwhile: that was the answer for the name it had. This account's own pick stands.
                told = now == null || now.answers[ask.profileId]?.fixed == true || now.asked == song.asked
                if (told) songs.answered(ask, answer, justAdded) else songs
            }
            if (!told) row = repository.image(ask.entryId)
        }
    }

    private val goingOn: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** What [profileId]'s account wasn't asked because it wants to be left alone, once it has been. */
    private suspend fun goOnWith(profileId: String) {
        val rest = finder.restMs(profileId)
        val scope = workScope ?: return
        if (rest <= 0 || !goingOn.add(profileId)) return
        scope.launch {
            delay(rest)
            goingOn -= profileId
            lookUp(_unanswered.value.filter { it.profileId == profileId })
        }
    }

    private fun List<ImageSong>.answered(ask: LookUp, answer: ImageMatch, justAdded: Boolean): List<ImageSong> {
        val song = firstOrNull { it.key == ask.key } ?: return this
        val twin = if (!justAdded || !song.added || song.answers.isNotEmpty() || !answer.found) null else firstOrNull {
            it.key != ask.key && !it.dismissed && it.answers[ask.profileId]?.let { a -> a.found && a.mediaId == answer.mediaId } == true
        }
        if (twin != null) {
            _same.tryEmit(ask.copy(key = twin.key))
            return filterNot { it.key == ask.key }.map { if (it.key == twin.key) it.alsoAt(song) else it }
        }
        // The listener picked it meanwhile: that stands.
        return map { if (it.key == ask.key && it.answers[ask.profileId]?.fixed != true) it.withAnswer(ask.profileId, answer) else it }
    }

    /** Every song of [entryId] that [profileId]'s account hasn't answered for, asked now, from the top of the picture. */
    suspend fun lookIn(entryId: String, profileId: String) {
        val row = repository.image(entryId) ?: return
        // The names read are the worker's while it is still to look for them.
        val settled = row.songsState == InboxImageRow.SONGS_CHECKED
        val read = row.text.orEmpty().lines()
        val songs = ImageSong.decode(row.songsJson).filter { !it.dismissed && it.answers[profileId] == null && (settled || it.byHand) }
        lookUp(songs.sortedBy { placeOf(it.candidateTitle, it.lines, read) }.map { LookUp(entryId, it.key, profileId) })
    }

    /** The songs a search for [query] turns up in [profileId]'s account: what 换一首 chooses from; null: not reached. */
    suspend fun choices(profileId: String, query: String, count: Int = CHOICES): List<ImageSongChoice>? = finder.choices(profileId, query, count)

    /**
     * The songs typed or pasted [text] names (YOI-146: the "+" sheet's field, words that were no link and no song
     * list): the picture's own path with the text standing in for what was read — the names picked out by [names]
     * (Gemini Nano, else the AI service in Settings, else the rules), then looked for in every account by [finder].
     * No songs ([Look.songs] null) when the look-up didn't go through: Gemini Nano will answer only with Yoin on screen, or no account
     * answered in time. No account at all to look in is nothing found (empty), not a look-up to try again.
     */
    suspend fun songsInText(text: String): Look {
        val lines = text.lines().map(String::trim).filter(String::isNotEmpty)
        if (lines.isEmpty()) return Look(null, null, emptyList())
        // Laid out as a plain page: one line under the other, all the same size (so no line reads as a title).
        val read = OcrText(lines.mapIndexed { i, line -> OcrLine(line, 0, i * TEXT_LINE_PX, TEXT_PAGE_PX, i * TEXT_LINE_PX + TEXT_GLYPH_PX) })
        val names = names.read(read) ?: return Look(read, null, null)
        if (names.candidates.isEmpty()) return Look(read, names, emptyList())
        if (!finder.hasAccounts()) return Look(read, names, emptyList())
        val looked = finder.find(names.candidates, read.text, lookupTimeoutMs)
        return Look(read, names, looked.songs, more = looked.left.isNotEmpty())
    }

    /**
     * The songs found on [entryId]'s picture (not torn off), as they are in [profileId]'s account, in the picture's
     * order (全部收进歌单, YOI-97): ([ids], how many weren't there ([missing])).
     */
    suspend fun foundIn(entryId: String, profileId: String): FoundIn {
        val row = repository.image(entryId) ?: return FoundIn(emptyList(), 0)
        val found = ImageSong.decode(row.songsJson).filter { song -> !song.dismissed && song.answers.values.any { it.found } }
        val ids = coroutineScope {
            found.map { async(start = CoroutineStart.UNDISPATCHED) { finder.idIn(profileId, it, row.text.orEmpty()) } }.awaitAll()
        }
        return FoundIn(ids.filterNotNull().distinct(), ids.count { it == null })
    }

    /** What [foundIn] found: the songs' ids in one account, and how many it hasn't. */
    data class FoundIn(val ids: List<com.gpo.yoin.data.model.MediaId>, val missing: Int)

    /**
     * Deletes the copies of entries no longer listed once [graceMs] has passed since they left, and anything else
     * in the folder that old no entry holds. And the copies other apps were handed ([shared]): a day after, or once their
     * entry is gone and [SHARED_MS] have passed — one may still be on its way out.
     */
    suspend fun sweep(graceMs: Long = this.graceMs()) = withContext(Dispatchers.IO) {
        val now = clock()
        val keep = HashSet<String>()
        val drop = HashSet<String>()
        val listed = HashSet<String>()
        repository.imagesWithEntries().forEach { (image, entry) ->
            val here = entry?.state == InboxEntryRow.STATE_INBOX
            if (here) listed += image.entryId
            val leftLately = entry != null && now - entry.updatedAt < graceMs
            val name = File(image.filePath).name
            if (here || leftLately) {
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
        shared?.listFiles()?.forEach { entry ->
            val keptFor = if (entry.name in listed) SHARED_LISTED_MS else SHARED_MS
            entry.listFiles()?.forEach { if (now - it.lastModified() >= keptFor) it.deleteRecursively() }
            // Gone only when empty.
            entry.delete()
        }
        // As they were called before each had a folder of its own.
        shared?.parentFile?.listFiles { file -> file.nameWithoutExtension == "lens" }?.forEach { if (now - it.lastModified() >= SHARED_MS) it.delete() }
    }

    /** Sweeps whenever an image entry leaves the list, once its Undo has had its time; and once now. */
    private suspend fun watch(scope: CoroutineScope) {
        // A photo not saved when the app went: its page is gone, and it was never kept.
        withContext(Dispatchers.IO) { photos?.listFiles()?.forEach { it.delete() } }
        sweep()
        var listed: Set<String>? = null
        repository.images.map { it.keys }.collect { now ->
            val left = listed?.let { (it - now).isNotEmpty() } ?: false
            if (left) {
                scope.launch {
                    delay(graceMs() + SWEEP_MARGIN_MS)
                    sweep()
                    delay(SHARED_MS)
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

        /** The camera's photos, in the cache, until each is saved or thrown away. */
        const val PHOTO_DIR = "inbox-camera"

        /** The copies handed to other apps, in the cache: a folder an entry, in it one for each time. */
        const val SHARED_DIR = "shared/pictures"
        const val SHARED_MS: Long = 10 * 60_000L
        private const val SHARED_LISTED_MS: Long = 24 * 60 * 60_000L

        /** A beat past the grace before a watched sweep, so the entry that left is surely past it. */
        private const val SWEEP_MARGIN_MS = 1_000L

        /** How long one picture's names are looked for before the look-up counts as not reached. */
        const val LOOKUP_TIMEOUT_MS: Long = 90_000L

        /**
         * How long after a failed read or look-up the worker tries again: once after each, until a round goes through
         * or the network or the accounts change.
         */
        val RETRY_DELAYS: List<Long> = listOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L)

        /** How many songs 换一首 offers. */
        const val CHOICES = 8

        /** Most watches for the recognizers in one run of the app (one that came and went keeps it from looping). */
        private const val MAX_WATCHES = 8

        /**
         * What a read comes to: read (some recognizers may be missing), nothing there, waiting for the recognizers
         * (none here yet; or only some, and they found nothing: the missing ones may), or failed.
         */
        internal fun textStateOf(outcome: Result<InboxTextRead>): String {
            val read = outcome.getOrElse { e ->
                return if (e is TextModelsMissing) InboxImageRow.TEXT_WAITING else InboxImageRow.TEXT_FAILED
            }
            return when {
                !read.text.isEmpty -> InboxImageRow.TEXT_READ
                read.partial -> InboxImageRow.TEXT_WAITING
                else -> InboxImageRow.TEXT_NONE
            }
        }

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

        /** Typed text laid out as a page for [songsInText]: a line every [TEXT_LINE_PX], letters [TEXT_GLYPH_PX] tall. */
        private const val TEXT_LINE_PX = 40
        private const val TEXT_GLYPH_PX = 32
        private const val TEXT_PAGE_PX = 1000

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
