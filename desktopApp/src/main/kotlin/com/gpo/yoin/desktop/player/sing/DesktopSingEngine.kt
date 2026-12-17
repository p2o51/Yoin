package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.shared.sing.SingCache
import com.gpo.yoin.shared.sing.SingPlayheads
import com.gpo.yoin.shared.sing.SingProgressivePcm
import com.gpo.yoin.shared.sing.SingReadiness
import com.gpo.yoin.shared.sing.SingVocalTrack
import com.gpo.yoin.shared.sing.dsp.IntervalSet
import com.gpo.yoin.shared.sing.dsp.LiveVocalSeparator
import com.gpo.yoin.shared.sing.dsp.SeparationModel
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A song Sing is asked for: what the AV engine plays it as ([item]) and where the listener is. */
data class SingRequest(
    /** The song's identity for the cache (no credential): the stream's key, or the file's. */
    val key: String,
    /** The URL the AV engine was given for the song (a stream or a `file:` URI): the tap is bound to it. */
    val item: String,
    /** The file type, as the server or the file name says (picks how the song is decoded). */
    val suffix: String?,
    val positionMs: Long = 0,
    val playing: Boolean = true,
)

/** Where the engine is with the current song. */
sealed interface SingStatus {
    /** [progress] in 0..1 when known. */
    data class Preparing(val progress: Float? = null) : SingStatus

    /** The vocal covers the next few seconds from the playhead (and keeps coming). */
    data object Ready : SingStatus

    data class Failed(val reason: SingFailure, val detail: String? = null) : SingStatus
}

enum class SingFailure { ModelUnavailable, NoSource, Decode, Inference }

/** Where a song's bytes come from: a local file the decoder can open (fetched into [work] when it's only a stream). */
fun interface SingSongFiles {
    suspend fun localFile(request: SingRequest, work: SingWorkFiles): File
}

/**
 * Sing's engine on the Mac (Android's OnDeviceSingStreamProvider, live mode): Lyra-Sing-Lite separates the song's
 * vocal on this Mac, chunk by chunk, ahead of the playhead, into a [SingVocalTrack] the Swift tap reads as the song
 * plays ([SingNative.bind]); the tap takes the vocal out of the original as soon as V covers it.
 *
 * A request gets the song's file ([files]: the download, the audio cache, or the stream fetched; AVAssetReader reads
 * local files only), decodes it ([SingFileDecoder]) and runs the chunks the listener needs first — from where they are,
 * far enough ahead of a moving playhead that the first [SingReadiness.READY_AHEAD_MS] are in when it gets there
 * ([SingReadiness.planLead], on the ms/chunk measured) — then on to the end, then the start, following seeks
 * ([onPlayhead]). [status] is Ready once V covers [SingReadiness.READY_AHEAD_MS] from the playhead. Every block
 * written is passed to the tap ([SingNative.markReady]).
 *
 * A song started is separated whole and kept in [cache] (`.vtrack`, LRU); asked again, it costs nothing. One left
 * unfinished (Sing off, another song) keeps its partial track (`.vpart`) and is carried on next time. One song at a
 * time: a request for another cancels the one in progress.
 */
class DesktopSingEngine(
    private val native: SingNative,
    /** The model, loaded on first use (Core ML: [MacSeparationModel.ensure]). Throws [IOException] when it can't be. */
    private val model: () -> SeparationModel,
    /** The model's id: part of every cache key. */
    private val modelId: String,
    val cache: SingCache,
    private val workDir: File,
    private val files: SingSongFiles,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = { System.err.println("[Sing] $it") },
    /** Where the chunks run (one thread: the model and the separator aren't shared). */
    private val compute: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    private val _status = MutableStateFlow<Pair<String, SingStatus>?>(null)

    /** The current request's key and its status; null when there is none. */
    val status: StateFlow<Pair<String, SingStatus>?> = _status.asStateFlow()

    private val playheads = SingPlayheads()
    private val oneSongAtATime = Mutex()

    @Volatile private var request: SingRequest? = null
    @Volatile private var job: Job? = null

    /** The bind the tap reads now (the request's track), for [SingNative.markReady]. */
    @Volatile private var bindId = 0L

    /** Milliseconds per chunk as measured (a moving average); null before the first. */
    @Volatile var chunkMs: Double? = null
        private set

    /** The last track handed out, so the same song asked again maps nothing new. */
    @Volatile private var lastTrack: Pair<String, SingVocalTrack>? = null

    /** A seek-decode didn't line up once: this run decodes from the start from then on. */
    @Volatile private var seekUnreliable = false

    /** For logs and the end-to-end check: when the current request started, became Ready, finished (ms, −1 not yet). */
    @Volatile var timings: Timings = Timings()
        private set

    data class Timings(val readyMs: Long = -1, val doneMs: Long = -1, val chunks: Int = 0, val seconds: Double = 0.0)

    /**
     * Sing [request]'s song: joins the work when it's the song already in hand (the position goes to [onPlayhead]),
     * else cancels the other song's and starts.
     */
    fun start(request: SingRequest) {
        val current = this.request
        if (current?.key == request.key && current.item == request.item && job?.isActive == true) {
            onPlayhead(request.positionMs, request.playing)
            return
        }
        job?.cancel()
        this.request = request
        playheads.begin(request.key, request.positionMs, request.playing)
        _status.value = request.key to SingStatus.Preparing()
        timings = Timings()
        val started = System.nanoTime()
        job = scope.launch {
            try {
                val result = oneSongAtATime.withLock { prepare(request, started) }
                publish(request, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("failed: ${e.javaClass.simpleName}: ${e.message}")
                publish(request, SingStatus.Failed(SingFailure.Inference, e.message))
            }
        }
    }

    /** Where the listener is in the current song (reported every half second and on seeks while Sing is on). */
    fun onPlayhead(positionMs: Long, playing: Boolean) {
        val r = request ?: return
        playheads.report(r.key, positionMs, playing)
    }

    /** Sing off (or a song that can't be sung): the work stops; what's separated stays in the cache. */
    fun cancel() {
        job?.cancel()
        job = null
        request?.let { playheads.forget(it.key) }
        request = null
        _status.value = null
    }

    private fun publish(request: SingRequest, status: SingStatus) {
        if (this.request?.key == request.key && this.request?.item == request.item) _status.value = request.key to status
    }

    private fun cacheKey(request: SingRequest) = SingCache.keyFor(request.key, modelId)

    /** A seekable decode met segments that didn't line up: decode again from the start. */
    private class RetrySequential(cause: Throwable) : Exception(cause)

    /** The decoder gave up (not a misplaced segment): the song can't be read. */
    private class DecodeFailed(cause: Throwable) : Exception(cause)

    private suspend fun prepare(request: SingRequest, started: Long): SingStatus {
        cachedTrack(request)?.let { track ->
            bind(request, track)
            log("cache hit")
            timings = Timings(readyMs = msSince(started), doneMs = msSince(started), seconds = track.frames.toDouble() / track.sampleRate)
            return SingStatus.Ready
        }
        val model = withContext(compute) {
            try {
                model()
            } catch (e: Exception) {
                log("model unavailable: ${e.message}")
                null
            }
        } ?: return SingStatus.Failed(SingFailure.ModelUnavailable)
        log("model ready ${msSince(started)} ms after the request")
        var sequential = seekUnreliable
        while (true) {
            try {
                return attempt(request, model, started, sequential)
            } catch (e: RetrySequential) {
                if (sequential) return SingStatus.Failed(SingFailure.Decode, e.cause?.message)
                log("decoding from the listener's place didn't line up (${e.cause?.message}): from the start")
                seekUnreliable = true
                sequential = true
                dropPartial(cacheKey(request))
            }
        }
    }

    private suspend fun attempt(request: SingRequest, model: SeparationModel, started: Long, sequential: Boolean): SingStatus =
        SingWorkFiles(workDir).use { work ->
            coroutineScope {
                val key = cacheKey(request)
                // A song Sing worked on before: carry on from what it kept.
                var track: SingVocalTrack? = resumeTrack(key)
                var ready = false
                track?.let { kept ->
                    log("carrying on a kept track: ${"%.0f".format(kept.coverage * 100)} % in")
                    bind(request, kept)
                    if (SingReadiness.isReadyAt(kept, playheadMs(request).positionMs)) {
                        ready = true
                        timings = timings.copy(readyMs = msSince(started))
                        publish(request, SingStatus.Ready)
                    }
                }
                if (!ready) publish(request, SingStatus.Preparing(0.02f))

                val file = try {
                    files.localFile(request, work)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("the song couldn't be fetched: ${e.javaClass.simpleName}")
                    return@coroutineScope if (ready) SingStatus.Ready else SingStatus.Failed(SingFailure.NoSource, e.message)
                }
                log("song file in hand ${msSince(started)} ms after the request (${file.length() / 1024} KB)")
                val seekable = !sequential && SingFileDecoder.seekable(file.extension)
                val decoder = SingFileDecoder(native, file.toURI().toASCIIString(), seekable, work)
                decoder.wantMs = (playheadMs(request).positionMs - FIRST_DECODE_BEFORE_MS).coerceAtLeast(0L)
                val decodeFailure = AtomicReference<Throwable?>(null)
                val decodeJob = launch(Dispatchers.IO) {
                    try {
                        decoder.run { !isActive }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        decodeFailure.set(e)
                    }
                }
                try {
                    val pcm = try {
                        decoder.format.await()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SingProgressivePcm.Misplaced) {
                        throw RetrySequential(e)
                    } catch (e: Exception) {
                        return@coroutineScope decodeFailed(ready, e)
                    }
                    if (track != null && (track.sampleRate != pcm.sampleRate || track.frames > pcm.capacity)) {
                        log("kept track doesn't fit the song as it decodes: starting over")
                        track = null
                        dropPartial(key)
                    }
                    val frames = track?.frames ?: pcm.estimatedFrames?.coerceAtMost(pcm.capacity) ?: run {
                        while (pcm.exactFrames < 0) {
                            decodeFailure.get()?.let { throw if (it is SingProgressivePcm.Misplaced) it else DecodeFailed(it) }
                            delay(DECODE_POLL_MS)
                        }
                        pcm.exactFrames
                    }
                    if (frames > SingVocalTrack.MAX_FRAMES) return@coroutineScope SingStatus.Failed(SingFailure.Decode, "song too long")
                    val working = track ?: SingVocalTrack.create(cache.partialFile(key), pcm.sampleRate, frames).also { bind(request, it) }
                    track = working
                    working.file?.let(cache::pin)
                    lastTrack = key to working
                    val done = withContext(compute) {
                        separate(request, model, pcm, decoder, decodeFailure, key, working, work, started, ready)
                    }
                    track = done
                    done.finish()
                    val part = checkNotNull(done.file)
                    runCatching { done.file = cache.commit(key, part) }.onFailure { log("the finished track couldn't be kept: ${it.message}") }
                    lastTrack = key to done
                    timings = timings.copy(doneMs = msSince(started))
                    log(
                        "separated ${"%.1f".format(done.frames.toDouble() / done.sampleRate)} s in ${msSince(started)} ms " +
                            "(${decoder.segments} decode segment(s), ${"%.0f".format(chunkMs ?: 0.0)} ms/chunk)",
                    )
                    SingStatus.Ready
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RetrySequential) {
                    throw e
                } catch (e: SingProgressivePcm.Misplaced) {
                    throw RetrySequential(e)
                } catch (e: DecodeFailed) {
                    decodeFailed(ready || isReadyNow(request), e.cause ?: e)
                } catch (e: Exception) {
                    log("separation failed: ${e.javaClass.simpleName}: ${e.message}")
                    SingStatus.Failed(SingFailure.Inference, e.message)
                } finally {
                    decodeJob.cancel()
                    track?.file?.let { cache.unpin(it) }
                    cache.trim()
                }
            }
        }

    private fun isReadyNow(request: SingRequest): Boolean = _status.value?.let { it.first == request.key && it.second == SingStatus.Ready } == true

    /** The song couldn't be read: already Ready, Sing stays on with what's there (the tap lets the vocal through where V is missing). */
    private fun decodeFailed(ready: Boolean, e: Throwable): SingStatus {
        log(if (ready) "decode failed; staying on with the vocal so far" else "decode failed: ${e.javaClass.simpleName}: ${e.message}")
        return if (ready) SingStatus.Ready else SingStatus.Failed(SingFailure.Decode, e.message)
    }

    /** Binds [track] to the request's item for the tap, and passes on every block already in. */
    private fun bind(request: SingRequest, track: SingVocalTrack) {
        val file = track.file ?: return
        if (this.request?.key != request.key) return
        bindId = native.bind(request.item, file, track.sampleRate, track.frames)
        markAll(track)
    }

    private fun markAll(track: SingVocalTrack) {
        val id = bindId
        if (id <= 0) return
        for ((from, to) in track.readyRanges()) native.markReady(id, from, to)
    }

    /** [key]'s unfinished track: the one in memory or the kept file (checked block by block); null when there's none. */
    private fun resumeTrack(key: String): SingVocalTrack? {
        lastTrack?.let { (k, track) -> if (k == key && !track.isComplete && track.file?.isFile == true) return track }
        val file = cache.getPartial(key) ?: return null
        return SingVocalTrack.open(file, partial = true) ?: run {
            cache.discard(file)
            null
        }
    }

    private fun dropPartial(key: String) {
        lastTrack?.let { (k, track) -> if (k == key && !track.isComplete) lastTrack = null }
        // The old track may still be mapped (by the tap, or until the GC): on Windows its file can't be deleted then,
        // and a new track must be able to take the name at once. The cache moves it aside first.
        if (!cache.dropPartial(key)) log("the old partial track couldn't be dropped")
    }

    /** The finished track for [request] in the cache, mapped (null on a miss or a broken file). */
    private fun cachedTrack(request: SingRequest): SingVocalTrack? {
        val key = cacheKey(request)
        lastTrack?.let { (k, track) -> if (k == key && track.isComplete) return track }
        val file = cache.get(key) ?: return null
        val track = SingVocalTrack.open(file)
        if (track == null) {
            cache.remove(key)
            return null
        }
        lastTrack = key to track
        return track
    }

    /** A committed plan: separate from [positionMs] until the playhead overtakes it or jumps. */
    private class Target(val positionMs: Long, val seekGeneration: Int)

    private fun separatorFor(pcm: SingProgressivePcm, track: SingVocalTrack, work: SingWorkFiles): LiveVocalSeparator =
        LiveVocalSeparator(pcm.left, pcm.right, track.frames, track.sampleRate, work::floats).also { separator ->
            for ((from, to) in track.readyRanges()) separator.markFinal(from, to)
        }

    /**
     * Runs every chunk the song still needs, the listener's first, as their input decodes, writing V (and the mix
     * reference the tap aligns by) into the track as it's final; Ready once V covers [SingReadiness.READY_AHEAD_MS]
     * from the playhead. Returns the finished track (remade at the song's true length if the file's was off).
     */
    private suspend fun separate(
        request: SingRequest,
        model: SeparationModel,
        pcm: SingProgressivePcm,
        decoder: SingFileDecoder,
        decodeFailure: AtomicReference<Throwable?>,
        key: String,
        initial: SingVocalTrack,
        work: SingWorkFiles,
        startedNanos: Long,
        readyAlready: Boolean,
    ): SingVocalTrack {
        var track = initial
        val rate = track.sampleRate
        var separator = separatorFor(pcm, track, work)
        var sink = LiveVocalSeparator.VocalSink { from, to, left, right, offset -> track.writeVocal(from, to, left, right, offset) }
        separator.start(sink)
        var references = IntervalSet()
        var ready = readyAlready
        var run = 0
        var expected = DEFAULT_READY_CHUNKS
        var target: Target? = null
        var waitingFor = -1
        while (true) {
            currentCoroutineContext().ensureActive()
            decodeFailure.get()?.let { throw if (it is SingProgressivePcm.Misplaced) it else DecodeFailed(it) }
            val playhead = playheadMs(request)
            val playFrame = playhead.positionMs * rate / 1000

            // Decoding found the song's true length, and the track was sized by the file's estimate.
            val exact = pcm.exactFrames
            if (exact >= 0 && exact != track.frames) {
                if (exact > SingVocalTrack.MAX_FRAMES) throw DecodeFailed(IOException("song too long"))
                track = remake(request, key, track, exact)
                separator = separatorFor(pcm, track, work)
                sink = LiveVocalSeparator.VocalSink { from, to, left, right, offset -> track.writeVocal(from, to, left, right, offset) }
                separator.start(sink)
                references = IntervalSet()
                target = null
            }
            if (writeReferences(pcm, track, references, playFrame)) markAll(track)
            if (separator.isFinished) break

            val seekGeneration = playheads.seekGeneration(request.key)
            val following = !playhead.playing || track.isCovered(playFrame, playFrame + 1)
            val fromMs = if (following) {
                target = null
                playhead.positionMs
            } else {
                val committed = target
                if (committed != null && committed.seekGeneration == seekGeneration &&
                    playhead.positionMs < committed.positionMs + OVERTAKEN_SLACK_MS
                ) {
                    committed.positionMs
                } else {
                    val perChunk = chunkMs ?: DEFAULT_CHUNK_MS
                    val ahead = if (ready) perChunk.toLong() + SingReadiness.PLAN_MARGIN_MS else SingReadiness.READY_AHEAD_MS.toLong()
                    val lead = SingReadiness.planLead(perChunk, ahead) { startMs, chunks ->
                        coverEndMs(separator, track, playhead.positionMs, startMs, chunks)
                    }
                    if (!ready) expected = run + lead.chunks
                    Target(playhead.positionMs + lead.leadMs, seekGeneration).also { target = it }.positionMs
                }
            }
            val chunk = if (following) {
                SingReadiness.chunkFromPlayhead(separator, track, fromMs)
            } else {
                SingReadiness.chunkForTarget(separator, track, fromMs)
            }
            if (chunk < 0) break

            // Its input decoded? Before the song's length is known, nothing near the estimated end runs.
            val (inputFrom, inputTo) = separator.inputRange(chunk)
            val tailBlocked = pcm.exactFrames < 0 && inputTo > track.frames - SingProgressivePcm.tailGuardFrames(track.frames, rate)
            if (tailBlocked || !pcm.isDecoded(inputFrom, inputTo)) {
                if (!tailBlocked) decoder.wantFrame = inputFrom.toLong()
                if (waitingFor != chunk) waitingFor = chunk
                delay(DECODE_POLL_MS)
                continue
            }
            waitingFor = -1
            val t0 = System.nanoTime()
            separator.runChunk(chunk, model, sink)
            val ms = (System.nanoTime() - t0) / 1e6
            chunkMs = chunkMs?.let { it * (1 - LIVE_ALPHA) + ms * LIVE_ALPHA } ?: ms
            if (run == 0) log("first chunk done ${msSince(startedNanos)} ms after the request (${"%.0f".format(ms)} ms)")
            run++
            markAll(track)
            timings = timings.copy(chunks = run, seconds = track.frames.toDouble() / rate)
            if (!ready) {
                val now = playheadMs(request).positionMs
                if (SingReadiness.isReadyAt(track, now)) {
                    ready = true
                    timings = timings.copy(readyMs = msSince(startedNanos))
                    log("ready ${msSince(startedNanos)} ms after the request, $run chunks (playhead ${"%.1f".format(now / 1000.0)} s)")
                    publish(request, SingStatus.Ready)
                } else {
                    publish(request, SingStatus.Preparing((0.1f + 0.85f * (run.toFloat() / maxOf(expected, run + 1))).coerceAtMost(0.95f)))
                }
            }
        }
        // The mix reference for the whole song before it's kept (the decode is all in by now).
        while (!references.covers(0, track.frames)) {
            currentCoroutineContext().ensureActive()
            decodeFailure.get()?.let { throw if (it is SingProgressivePcm.Misplaced) it else DecodeFailed(it) }
            if (!writeReferences(pcm, track, references, 0, budget = Int.MAX_VALUE)) delay(DECODE_POLL_MS)
        }
        markAll(track)
        check(separator.isFinished && track.isComplete) { "vocal track incomplete" }
        return track
    }

    /**
     * Writes the mix reference where the song is decoded and [done] doesn't have it yet, around [priorityFrame] first
     * (the tap's aligner looks there), at most [budget] frames a call. True when it wrote anything.
     */
    private fun writeReferences(
        pcm: SingProgressivePcm,
        track: SingVocalTrack,
        done: IntervalSet,
        priorityFrame: Long,
        budget: Int = REFERENCE_BUDGET_SECONDS * track.sampleRate,
    ): Boolean {
        val todo = ArrayList<Pair<Int, Int>>()
        for ((from, to) in pcm.decodedRanges()) {
            val a = from.coerceIn(0, track.frames)
            val b = to.coerceIn(0, track.frames)
            if (a < b) todo += done.gaps(a, b)
        }
        if (todo.isEmpty()) return false
        val p = priorityFrame.coerceIn(0L, track.frames.toLong()).toInt() - track.sampleRate
        todo.sortBy { (from, to) -> if (to <= p) Int.MAX_VALUE - (p - to) else maxOf(0, from - p) }
        var left = budget
        for ((from, to) in todo) {
            if (left <= 0) break
            val start = if (to > p && from < p) maxOf(from, p) else from
            val end = minOf(to, start + left)
            track.writeReference(start, end, pcm.left, pcm.right)
            done.add(start, end)
            left -= end - start
        }
        return true
    }

    /** [old] remade at the song's true length (the file's estimate was off), its whole blocks carried over, and bound anew. */
    private fun remake(request: SingRequest, key: String, old: SingVocalTrack, frames: Int): SingVocalTrack {
        log("the song is $frames frames, not ${old.frames}: remaking the track")
        val file = cache.partialFile(key)
        val fresh = File(file.path + SingCache.REMAKE_SUFFIX)
        cache.pin(fresh)
        val track = SingVocalTrack.create(fresh, old.sampleRate, frames)
        track.copyReadyFrom(old)
        old.file?.let(cache::unpin)
        // The old track still holds [file] mapped: free the name first (Windows renames onto no existing file, and
        // can't delete a mapped one), then move the remade one in.
        cache.discard(file)
        check(fresh.renameTo(file)) { "could not move the remade track in" }
        cache.unpin(fresh)
        track.file = file
        cache.pin(file)
        lastTrack = key to track
        bind(request, track)
        return track
    }

    /** For [SingReadiness.planLead]: where V would be covered (ms from the playhead) once [chunks] chunks have run for a start [startMs] ahead. */
    private fun coverEndMs(separator: LiveVocalSeparator, track: SingVocalTrack, playheadMs: Long, startMs: Long, chunks: Int): Long {
        val rate = track.sampleRate
        val end = separator.finalEndAfter(SingReadiness.planFrame((playheadMs + startMs) * rate / 1000), chunks)
        if (end >= track.frames) return Long.MAX_VALUE / 4
        val blocks = end / SingVocalTrack.BLOCK_FRAMES * SingVocalTrack.BLOCK_FRAMES
        return blocks * 1000 / rate - playheadMs
    }

    private fun playheadMs(request: SingRequest): SingPlayheads.Playhead = playheads.at(request.key, request.positionMs, request.playing)

    private fun msSince(nanos: Long) = (System.nanoTime() - nanos) / 1_000_000

    companion object {
        const val WORK_DIR = "sing-work"
        const val CACHE_DIR = "sing-vocal"
        const val MODEL_DIR = "sing-model"

        /** Until a chunk has been timed (Core ML on Apple silicon runs one in a fraction of this). */
        private const val DEFAULT_CHUNK_MS = 400.0

        /** The Preparing progress's guess at the chunks to Ready, before a lead is planned (paused). */
        private const val DEFAULT_READY_CHUNKS = 4

        /** A plan is overtaken once the playhead passes its start by this much with V still not there. */
        private const val OVERTAKEN_SLACK_MS = 1_000L

        /** Decoding starts this far before the listener's place (a chunk's window and the resampler's reach). */
        private const val FIRST_DECODE_BEFORE_MS = 6_000L

        /** How often the separation looks again for the input a chunk waits on. */
        private const val DECODE_POLL_MS = 10L

        /** Mix reference written per chunk, at most (seconds of audio). */
        private const val REFERENCE_BUDGET_SECONDS = 20

        /** Weight of the newest chunk in the live ms/chunk average. */
        private const val LIVE_ALPHA = 0.3
    }
}
