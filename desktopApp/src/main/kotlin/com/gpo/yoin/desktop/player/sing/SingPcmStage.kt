package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.player.PcmFormat
import com.gpo.yoin.desktop.player.PcmStage
import com.gpo.yoin.shared.sing.SingAlignExecutor
import com.gpo.yoin.shared.sing.SingAlignJob
import com.gpo.yoin.shared.sing.SingLiveAligner
import com.gpo.yoin.shared.sing.SingLiveMixCore
import com.gpo.yoin.shared.sing.SingRampCurve
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Sing's live vocal removal on Windows (YOI-139, groundwork): the gapless player's [PcmStage]
 * ([com.gpo.yoin.desktop.player.GaplessVlcBackend], libVLC decoding into Yoin's own output), as the Mac's
 * MTAudioProcessingTap is the AV engine's (SingLiveTap.swift, whose rules this follows). Not given to any player yet:
 * which player Windows Sing runs on is still open.
 *
 * Every chunk the backend writes comes here first, raw (before its volume), with the song's frame it starts at by the
 * backend's count. A song bound to a [SingVocalTrack] ([bind], by the URL libVLC was given) has its vocal taken out
 * where the track has it: out = X − a·(1 − g)·V, frame by frame by [SingLiveMixCore] (the arithmetic Android and the
 * Mac share; sing-mix.json), at 16 bits. The backend's count is only as exact as libVLC's seek and the two decoders'
 * priming, so each new stretch (a new song, a seek) is first placed on the track to the sample by [SingLiveAligner]
 * (a 150 ms capture against the track's mix reference, off the writer thread); until then, and wherever V isn't in,
 * the song plays as it is.
 *
 * Control (any thread): [setArmed], [bind] / [unbind], [setLevel] (a glide; `cutIn` starts the next take-out at the mix
 * and glides down). The writer reads one immutable snapshot per chunk.
 */
class SingPcmStage(
    private val aligner: SingAlignExecutor = backgroundAligner,
    log: (String) -> Unit = {},
) : PcmStage {
    /** A song bound to its vocal: [mrl] as libVLC was given it. [engaged] once V first applies (Ready's hand-over). */
    class Binding(val mrl: String, val track: SingVocalTrack, val id: Long) {
        @Volatile var engaged = false
    }

    private class Control(
        val binding: Binding?,
        val target: Float,
        val rampMs: Int,
        val curve: SingRampCurve,
        val generation: Int,
    )

    @Volatile private var control = Control(null, 1f, SingLiveMixCore.SLIDER_RAMP_MS, SingRampCurve.Linear, 0)
    private val startAtUnity = AtomicBoolean(false)
    private val flushRequested = AtomicBoolean(false)
    private val ids = AtomicLong(1)

    /** Sing on (or gliding off): chunks go through the mix. Off: they pass untouched. */
    @Volatile var armed = false
        private set

    // region control

    fun setArmed(on: Boolean) {
        armed = on
    }

    /** From now on the song played as [mrl] has its vocal taken out where [track] has it. Returns the bind's id. */
    @Synchronized
    fun bind(mrl: String, track: SingVocalTrack): Long {
        val id = ids.getAndIncrement()
        val c = control
        control = Control(Binding(mrl, track, id), c.target, c.rampMs, c.curve, c.generation)
        return id
    }

    @Synchronized
    fun unbind() {
        val c = control
        control = Control(null, c.target, c.rampMs, c.curve, c.generation)
    }

    /** The vocal level: the gain heads for [gain] over [rampMs] along [curve]; [cutIn]: the next take-out starts at the mix. */
    @Synchronized
    fun setLevel(gain: Float, rampMs: Int, curve: SingRampCurve, cutIn: Boolean = false) {
        val c = control
        control = Control(c.binding, gain.coerceIn(0f, 1f), rampMs.coerceAtLeast(0), curve, c.generation + 1)
        if (cutIn) startAtUnity.set(true)
    }

    /** Bit 0: a song is bound; bit 1: its vocal has been taken out. */
    fun status(): Int {
        val b = control.binding ?: return 0
        return 1 or (if (b.engaged) 2 else 0)
    }

    /** The stage's state, for the log. */
    fun describe(): String =
        "sing stage: ${if (armed) "armed" else "off"}, bound ${control.binding?.id ?: "-"}, $sampleRate Hz, " +
            "aligned $aligned (offset $alignOffset), gain ${"%.3f".format(core.gain)}, availability ${"%.3f".format(core.availability)}"

    /** The backend dropped what it had (a seek, a new song): the next chunk starts a new stretch, placed afresh. */
    override fun flushed() {
        flushRequested.set(true)
    }

    // endregion

    // region writer

    private val core = SingLiveMixCore()
    private var sampleRate = 0
    private var seenGeneration = -1
    private var active: Binding? = null
    private var lastMrl: String? = null
    private var expectedNext = -1L
    private var framesSinceEpoch = 0L
    private var epoch = 0
    @Volatile private var aligned = false
    @Volatile private var alignOffset = 0L
    private var retryAfterFrame = 0L
    private var captureFrames = 1
    private var skipFrames = 0L
    private val job = SingAlignJob(MAX_CAPTURE_FRAMES, log)
    private val frame = ShortArray(2)

    /** Frames whose vocal was fully out (availability 1), for checks. */
    @Volatile var framesEngaged = 0L
        private set

    override fun process(mrl: String, format: PcmFormat, songFrame: Long, data: ByteArray) {
        val channels = format.channels
        if (channels !in 1..2) return
        val frames = data.size / format.frameBytes
        if (frames <= 0) return
        if (!armed) {
            if (seenGeneration != -1 || active != null) resetWriter()
            return
        }
        val c = control
        if (format.rate != sampleRate) prepare(format.rate)
        if (seenGeneration == -1) {
            // First samples: the gain as it stands, no glide.
            core.setGain(c.target)
            seenGeneration = c.generation
        }
        if (c.generation != seenGeneration) {
            seenGeneration = c.generation
            core.startRamp(c.target, c.rampMs, c.curve)
        }
        // A jump (a seek, another song): a new stretch, placed and aligned afresh.
        if (flushRequested.getAndSet(false) || mrl != lastMrl || songFrame < 0 || expectedNext < 0 ||
            abs(songFrame - expectedNext) > CONTINUITY_FRAMES
        ) {
            newEpoch()
        }
        lastMrl = mrl
        expectedNext = songFrame + frames

        val desired = c.binding?.takeIf { it.mrl == mrl }
        if (active !== desired && core.availability == 0f) switchTo(desired)
        val binding = active
        if (binding == null || songFrame < 0) {
            core.advanceGain(frames)
            framesSinceEpoch += frames
            return
        }
        val track = binding.track
        val placed = track.sampleRate == sampleRate
        if (placed && !aligned && binding === desired) serviceAlignment(track, songFrame)
        val readable = placed && aligned
        val base = songFrame + alignOffset
        val rampFrames = core.availabilityRampFrames.toLong()
        val coveredEnd = if (readable) track.readyEnd(base, base + frames + rampFrames + 1) else Long.MIN_VALUE
        var capturing = job.state == SingAlignJob.FILLING && job.epoch == epoch
        val trackFrames = track.frames.toLong()
        val pcm = ByteBuffer.wrap(data).order(ByteOrder.nativeOrder()).asShortBuffer()
        val stereo = channels == 2
        var engagedHere = 0L
        for (f in 0 until frames) {
            val li = f * channels
            val left = pcm.get(li) / FULL_SCALE
            val right = if (stereo) pcm.get(li + 1) / FULL_SCALE else left
            if (capturing) {
                job.capture[job.count] = if (stereo) 0.5f * (left + right) else left
                job.count++
                if (job.count >= captureFrames) {
                    job.state = SingAlignJob.READY
                    aligner.submit(job)
                    capturing = false
                }
            }
            val index = base + f
            val want = readable && binding === desired && index >= 0 && coveredEnd - index > rampFrames
            if (want && !binding.engaged) engage(binding, c)
            val inVocal = readable && index < coveredEnd
            val inSong = index in 0 until trackFrames
            val scale = core.step(want, inVocal, inSong)
            if (scale != SingLiveMixCore.PASS) {
                val i = index.toInt()
                val vl = if (stereo) track.vocalLeft(i) else track.vocalMono(i)
                val vr = if (stereo) track.vocalRight(i) else vl
                mixFrame(scale, left, right, vl, vr, stereo, frame)
                pcm.put(li, frame[0])
                if (stereo) pcm.put(li + 1, frame[1])
                if (core.availability >= 1f) engagedHere++
            }
        }
        framesSinceEpoch += frames
        if (engagedHere > 0) framesEngaged += engagedHere
    }

    private fun engage(binding: Binding, c: Control) {
        binding.engaged = true
        if (startAtUnity.getAndSet(false)) {
            core.cutIn(c.target)
            seenGeneration = c.generation
        }
    }

    private fun prepare(rate: Int) {
        sampleRate = rate
        core.configure(rate)
        captureFrames = (CAPTURE_MS * rate / 1000).coerceIn(1, MAX_CAPTURE_FRAMES)
        skipFrames = SKIP_MS.toLong() * rate / 1000
        newEpoch()
    }

    private fun newEpoch() {
        epoch++
        framesSinceEpoch = 0
        aligned = false
        alignOffset = 0
        retryAfterFrame = 0
        core.availability = 0f
        if (job.state == SingAlignJob.FILLING) job.state = SingAlignJob.IDLE
    }

    private fun switchTo(binding: Binding?) {
        active = binding
        aligned = false
        alignOffset = 0
        retryAfterFrame = 0
        if (job.state == SingAlignJob.FILLING) job.state = SingAlignJob.IDLE
    }

    private fun resetWriter() {
        core.reset()
        seenGeneration = -1
        active = null
        lastMrl = null
        expectedNext = -1
        newEpoch()
    }

    private fun serviceAlignment(track: SingVocalTrack, claimed: Long) {
        when (job.state) {
            SingAlignJob.DONE -> {
                val result = job.result
                val current = job.epoch == epoch && job.track === track
                job.state = SingAlignJob.IDLE
                if (current) {
                    when (result) {
                        is SingLiveAligner.Result.Found -> {
                            aligned = true
                            alignOffset = result.offset
                            return
                        }
                        SingLiveAligner.Result.Quiet -> retryAfterFrame = framesSinceEpoch + QUIET_RETRY_MS.toLong() * sampleRate / 1000
                        SingLiveAligner.Result.NoMatch -> retryAfterFrame = framesSinceEpoch + NO_MATCH_RETRY_MS.toLong() * sampleRate / 1000
                    }
                }
                startCapture(track, claimed)
            }
            SingAlignJob.IDLE -> startCapture(track, claimed)
            else -> Unit
        }
    }

    private fun startCapture(track: SingVocalTrack, claimed: Long) {
        if (framesSinceEpoch < skipFrames || framesSinceEpoch < retryAfterFrame) return
        job.track = track
        job.epoch = epoch
        job.claimedStart = claimed
        job.count = 0
        job.state = SingAlignJob.FILLING
    }

    // endregion

    companion object {
        /** Each new stretch is placed by a capture this long… */
        const val CAPTURE_MS = 150

        /** …taken after this much of it has played (past any click of the seek). */
        const val SKIP_MS = 60
        const val NO_MATCH_RETRY_MS = 1_000
        const val QUIET_RETRY_MS = 100
        private const val MAX_CAPTURE_FRAMES = CAPTURE_MS * 192

        /** A chunk this close to where the last one ended continues it. */
        const val CONTINUITY_FRAMES = 2L
        private const val FULL_SCALE = 32768f

        /** One thread for the alignments of every stage (one runs at a time, each a few ms of FFT). */
        private val backgroundAligner: SingAlignExecutor by lazy {
            val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "yoin-sing-align").apply { isDaemon = true } }
            SingAlignExecutor { job -> thread.execute { job.run() } }
        }

        /**
         * One frame's take-out at 16 bits: X − [scale]·V into [out] ([xl], [xr], [vl], [vr] in −1..1), where [scale] is
         * [SingLiveMixCore.step]'s answer; false (and [out] untouched) for [SingLiveMixCore.PASS], a frame that plays
         * as it is. The golden replay (sing-mix.json) checks the stage's arithmetic through this and the core.
         */
        internal fun mixFrame(scale: Float, xl: Float, xr: Float, vl: Float, vr: Float, stereo: Boolean, out: ShortArray): Boolean {
            if (scale == SingLiveMixCore.PASS) return false
            out[0] = SingLiveMixCore.mix16(xl, scale, vl)
            if (stereo) out[1] = SingLiveMixCore.mix16(xr, scale, vr)
            return true
        }
    }
}
