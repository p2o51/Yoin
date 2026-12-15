package com.gpo.yoin.ui.experience

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.BuildConfig

/*
 * Android 16 envelope haptics (YOI-88). Android 16 (API 36) can play a basic envelope: a vibration drawn as
 * control points of perceived intensity and sharpness (crisp ↔ round), each reached over a set time. Yoin's
 * signature moments (the pluck, the Tensor die, the Groove badge's stamp) have envelope versions here.
 *
 * Envelopes have NO platform fallback: a phone that can't play them plays nothing. So every envelope is gated on
 * API 36 + Vibrator.areEnvelopeEffectsSupported() (asked once per process), and anything else keeps today's
 * VibrationEffect.Composition. One switch, [EnvelopeHaptics.enabled], decides whether the app uses them at all:
 * on in the Yoin Nano test copy (BuildConfig.ENVELOPE_HAPTICS), off everywhere else, so the everyday app feels
 * exactly as before until the owner approves.
 *
 * Only BasicEnvelopeBuilder is used: it is device-independent. WaveformEnvelopeBuilder (absolute Hz and g) has
 * no fallback even inside the newer VibrationEffect.Builder, and the 26Q4 VibrationEffect.Builder itself isn't in
 * compileSdk 37.1 yet.
 */

/**
 * One control point of a basic envelope: from the previous point, ramp to [intensity] (perceived strength 0–1)
 * and [sharpness] (0 round and soft, 1 crisp) over [durationMs].
 */
@Immutable
data class EnvelopePoint(val intensity: Float, val sharpness: Float, val durationMs: Long)

/**
 * A basic envelope. The platform starts it at intensity 0 with [initialSharpness]; the last point must come back
 * to intensity 0 (BasicEnvelopeBuilder throws otherwise).
 */
@Immutable
data class EnvelopeShape(val initialSharpness: Float, val points: List<EnvelopePoint>) {
    val durationMs: Long get() = points.sumOf { it.durationMs }

    /** The same curve, weaker by [intensity] and rounder by [sharpness] (both factors, clamped to 0–1). */
    fun scaled(intensity: Float = 1f, sharpness: Float = 1f): EnvelopeShape = EnvelopeShape(
        initialSharpness = (initialSharpness * sharpness).coerceIn(0f, 1f),
        points = points.map {
            it.copy(
                intensity = (it.intensity * intensity).coerceIn(0f, 1f),
                sharpness = (it.sharpness * sharpness).coerceIn(0f, 1f),
            )
        },
    )
}

/**
 * Every envelope Yoin plays, in one place. Kept subtle: nothing longer than [MaxDurationMs], nothing above
 * [MaxIntensity], and each one ends by fading out rather than stopping dead.
 */
object EnvelopeHapticTokens {
    /** Shortest step between two control points every envelope-capable phone must play (platform guarantee). */
    const val MinSegmentMs: Long = 20L

    /** Control points every envelope-capable phone must accept (platform guarantee: at least 16). */
    const val MaxPoints: Int = 16

    /** No envelope here lasts longer: Yoin's haptics are touches, never a buzz. */
    const val MaxDurationMs: Long = 320L

    /** No envelope here goes stronger. */
    const val MaxIntensity: Float = 0.85f

    /**
     * The pluck (lyric translation opening): one bright attack in the shortest step, then the string rings and
     * dies away over ~¼ s while its edge goes round, like a plucked string losing its overtones. 240ms.
     */
    val PluckOpen = EnvelopeShape(
        initialSharpness = 0.85f,
        points = listOf(
            EnvelopePoint(intensity = 0.46f, sharpness = 0.80f, durationMs = 20), // the pluck: straight to the peak
            EnvelopePoint(intensity = 0.20f, sharpness = 0.55f, durationMs = 40), // lets go: half the energy, softer
            EnvelopePoint(intensity = 0.08f, sharpness = 0.35f, durationMs = 80), // the ring
            EnvelopePoint(intensity = 0f, sharpness = 0.20f, durationMs = 100), // dies away, darkening
        ),
    )

    /** Closing plucks a touch weaker and rounder than opening (as the composition did, 0.8×). */
    const val PluckCloseIntensity: Float = 0.8f
    const val PluckCloseSharpness: Float = 0.85f

    fun pluck(opening: Boolean): EnvelopeShape =
        if (opening) PluckOpen else PluckOpen.scaled(PluckCloseIntensity, PluckCloseSharpness)

    /** Tapping the Tensor die: the crispest, shortest thing an envelope can be. Two minimum steps, 40ms. */
    val TensorTap = EnvelopeShape(
        initialSharpness = 1f,
        points = listOf(
            EnvelopePoint(intensity = 0.70f, sharpness = 1f, durationMs = 20), // snap up
            EnvelopePoint(intensity = 0f, sharpness = 0.90f, durationMs = 20), // snap off
        ),
    )

    /** The die lands: a soft, round thud, then a short settling tail. 120ms. */
    val TensorLand = EnvelopeShape(
        initialSharpness = 0.45f,
        points = listOf(
            EnvelopePoint(intensity = 0.62f, sharpness = 0.30f, durationMs = 20), // the weight arrives
            EnvelopePoint(intensity = 0.22f, sharpness = 0.18f, durationMs = 40), // gives a little
            EnvelopePoint(intensity = 0f, sharpness = 0.10f, durationMs = 60), // settles
        ),
    )

    /** The dot-matrix ripple after the die settles: one gentle swell up and back down, low and round. 300ms. */
    val TensorWave = EnvelopeShape(
        initialSharpness = 0.20f,
        points = listOf(
            EnvelopePoint(intensity = 0.12f, sharpness = 0.22f, durationMs = 60), // the ripple starts
            EnvelopePoint(intensity = 0.30f, sharpness = 0.32f, durationMs = 90), // crest
            EnvelopePoint(intensity = 0.12f, sharpness = 0.22f, durationMs = 90), // passes
            EnvelopePoint(intensity = 0f, sharpness = 0.15f, durationMs = 60), // gone
        ),
    )

    /**
     * The Groove badge's label stamping down (the beat the View fallback plays as CONFIRM): a firm, round hit
     * with weight behind it and a quick fade, scaled by the beat's own strength (a diary nod is half). 100ms, so
     * it is over well before the next beat (≥ 130ms later in every tier).
     */
    val GrooveStamp = EnvelopeShape(
        initialSharpness = 0.70f,
        points = listOf(
            EnvelopePoint(intensity = 0.85f, sharpness = 0.45f, durationMs = 20), // the stamp hits
            EnvelopePoint(intensity = 0.38f, sharpness = 0.25f, durationMs = 30), // its weight
            EnvelopePoint(intensity = 0f, sharpness = 0.12f, durationMs = 50), // lifts off
        ),
    )

    fun grooveStamp(scale: Float): EnvelopeShape = GrooveStamp.scaled(intensity = scale)

    /** Every shape above, named, for tests and the Haptics lab. */
    val all: Map<String, EnvelopeShape>
        get() = mapOf(
            "pluckOpen" to PluckOpen,
            "pluckClose" to pluck(opening = false),
            "tensorTap" to TensorTap,
            "tensorLand" to TensorLand,
            "tensorWave" to TensorWave,
            "grooveStamp" to GrooveStamp,
        )
}

/** Which feel a haptic moment plays. */
enum class HapticVoice {
    /** What the app plays: the envelope when [EnvelopeHaptics.enabled] and the phone can, else today's. */
    Auto,

    /** Today's composition, always (Haptics lab "Old"). */
    Classic,

    /** The envelope whenever the phone can, ignoring the switch (Haptics lab "New"); else today's. */
    Envelope,
}

/** First Android with basic envelopes (Android 16, Build.VERSION_CODES.BAKLAVA). */
internal const val EnvelopeMinSdk = 36

/**
 * The gate. [supported] is only asked when everything else already says yes (it is a binder call), and an
 * unsupported phone or an older Android always gets today's composition.
 */
internal fun shouldUseEnvelope(
    voice: HapticVoice,
    switchOn: Boolean,
    sdkInt: Int,
    supported: () -> Boolean,
): Boolean = when (voice) {
    HapticVoice.Classic -> false
    HapticVoice.Auto -> switchOn && sdkInt >= EnvelopeMinSdk && supported()
    HapticVoice.Envelope -> sdkInt >= EnvelopeMinSdk && supported()
}

/** Remembers the answer of the first probe that ran to completion (the vibrator never changes in a process). */
internal class EnvelopeSupportCache {
    @Volatile
    private var answer: Boolean? = null

    fun get(probe: () -> Boolean): Boolean = answer ?: probe().also { answer = it }
}

/** What the Haptics lab shows about this phone. */
@Immutable
data class EnvelopeSupportReport(
    val sdkInt: Int,
    val hasVibrator: Boolean,
    val envelopesSupported: Boolean,
    /** VibratorEnvelopeEffectInfo, when the phone has it (API 36+ and envelopes supported). */
    val maxPoints: Int? = null,
    val minPointMs: Long? = null,
    val maxPointMs: Long? = null,
    val maxDurationMs: Long? = null,
)

object EnvelopeHaptics {
    /**
     * The single switch. Nano test builds start ON (BuildConfig.ENVELOPE_HAPTICS); every other build starts OFF and
     * plays exactly what it did before. The Haptics lab can flip it until the app restarts.
     */
    var enabled: Boolean by mutableStateOf(BuildConfig.ENVELOPE_HAPTICS)

    private val support = EnvelopeSupportCache()

    /** API 36+ and this phone's vibrator plays envelopes. Asked once, then cached. */
    fun isSupported(vibrator: Vibrator?): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || vibrator == null) return false
        return support.get { probe(vibrator) }
    }

    /** Whether a moment with [voice] plays its envelope on [vibrator] right now. */
    fun use(voice: HapticVoice, vibrator: Vibrator?): Boolean =
        shouldUseEnvelope(voice, enabled, Build.VERSION.SDK_INT) { isSupported(vibrator) }

    /**
     * Plays [shape] as touch feedback (USAGE_TOUCH: the system's touch-feedback switch mutes it). False when it
     * could not, so the caller plays today's composition instead.
     */
    fun play(vibrator: Vibrator?, shape: EnvelopeShape): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || vibrator == null) return false
        return play36(vibrator, shape)
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun play36(vibrator: Vibrator, shape: EnvelopeShape): Boolean = try {
        if (!vibrator.hasVibrator() || !isSupported(vibrator)) {
            false
        } else {
            vibrator.vibrate(
                shape.toEffect(),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH),
            )
            true
        }
    } catch (_: RuntimeException) {
        false // a malformed shape or no VIBRATE permission: today's composition still plays
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun probe(vibrator: Vibrator): Boolean = try {
        vibrator.hasVibrator() && vibrator.areEnvelopeEffectsSupported()
    } catch (_: RuntimeException) {
        false
    }

    /** This phone, for the Haptics lab. */
    fun report(context: Context): EnvelopeSupportReport {
        val vibrator = defaultVibrator(context)
        val sdk = Build.VERSION.SDK_INT
        val hasVibrator = vibrator?.hasVibrator() == true
        val supported = isSupported(vibrator)
        val plain = EnvelopeSupportReport(sdk, hasVibrator, supported)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || !supported || vibrator == null) return plain
        return withInfo(plain, vibrator)
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun withInfo(report: EnvelopeSupportReport, vibrator: Vibrator): EnvelopeSupportReport = try {
        val info = vibrator.envelopeEffectInfo
        report.copy(
            maxPoints = info.maxSize,
            minPointMs = info.minControlPointDurationMillis,
            maxPointMs = info.maxControlPointDurationMillis,
            maxDurationMs = info.maxDurationMillis,
        )
    } catch (_: RuntimeException) {
        report
    }

    internal fun defaultVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            null
        }
}

/** The platform effect for this shape (BasicEnvelopeBuilder: starts at intensity 0, must end at 0). */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun EnvelopeShape.toEffect(): VibrationEffect {
    val builder = VibrationEffect.BasicEnvelopeBuilder().setInitialSharpness(initialSharpness)
    points.forEach { builder.addControlPoint(it.intensity, it.sharpness, it.durationMs) }
    return builder.build()
}
