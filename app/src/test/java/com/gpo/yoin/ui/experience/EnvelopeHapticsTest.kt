package com.gpo.yoin.ui.experience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvelopeHapticsTest {

    // ------------------------------------------------------------ gate

    @Test
    fun should_play_old_composition_when_phone_cannot_play_envelopes() {
        HapticVoice.entries.forEach { voice ->
            assertFalse(
                "$voice on an unsupported phone",
                shouldUseEnvelope(voice, switchOn = true, sdkInt = 36) { false },
            )
        }
    }

    @Test
    fun should_play_old_composition_below_android_16_without_asking_the_vibrator() {
        listOf(26, 31, 33, 35).forEach { sdk ->
            HapticVoice.entries.forEach { voice ->
                var asked = false
                val use = shouldUseEnvelope(voice, switchOn = true, sdkInt = sdk) {
                    asked = true
                    true
                }
                assertFalse("$voice on API $sdk", use)
                assertFalse("$voice on API $sdk asked the vibrator", asked)
            }
        }
    }

    @Test
    fun should_keep_todays_feel_in_the_app_when_switch_is_off() {
        var asked = false
        val use = shouldUseEnvelope(HapticVoice.Auto, switchOn = false, sdkInt = 37) {
            asked = true
            true
        }
        assertFalse(use)
        assertFalse("the switch off never asks the vibrator", asked)
    }

    @Test
    fun should_play_envelope_in_the_app_when_switch_on_and_phone_supports_it() {
        assertTrue(shouldUseEnvelope(HapticVoice.Auto, switchOn = true, sdkInt = 36) { true })
        assertTrue(shouldUseEnvelope(HapticVoice.Auto, switchOn = true, sdkInt = 37) { true })
    }

    @Test
    fun should_let_the_lab_force_old_or_new_regardless_of_switch() {
        listOf(true, false).forEach { switchOn ->
            assertFalse(shouldUseEnvelope(HapticVoice.Classic, switchOn, sdkInt = 36) { true })
            assertTrue(shouldUseEnvelope(HapticVoice.Envelope, switchOn, sdkInt = 36) { true })
        }
    }

    @Test
    fun should_default_switch_off_outside_the_nano_test_build() {
        // Unit tests run the plain debug variant: BuildConfig.ENVELOPE_HAPTICS is false there, as in release.
        assertFalse(EnvelopeHaptics.enabled)
    }

    @Test
    fun should_ask_the_vibrator_once_and_cache_the_answer() {
        val cache = EnvelopeSupportCache()
        var probes = 0
        repeat(5) {
            assertTrue(
                cache.get {
                    probes++
                    true
                },
            )
        }
        assertEquals(1, probes)

        val unsupported = EnvelopeSupportCache()
        var unsupportedProbes = 0
        repeat(3) {
            assertFalse(
                unsupported.get {
                    unsupportedProbes++
                    false
                },
            )
        }
        assertEquals(1, unsupportedProbes)
    }

    @Test
    fun should_report_unsupported_when_no_vibrator_is_given() {
        assertFalse(EnvelopeHaptics.isSupported(null))
        assertFalse(EnvelopeHaptics.use(HapticVoice.Envelope, null))
        assertFalse(EnvelopeHaptics.play(null, EnvelopeHapticTokens.TensorTap))
    }

    // ------------------------------------------------------------ shapes

    @Test
    fun should_meet_basic_envelope_constraints_for_every_shape() {
        val shapes = EnvelopeHapticTokens.all + mapOf(
            "grooveStamp@nod" to EnvelopeHapticTokens.grooveStamp(0.5f),
            "grooveStamp@0.35" to EnvelopeHapticTokens.grooveStamp(0.35f),
            "grooveStamp@1" to EnvelopeHapticTokens.grooveStamp(1f),
        )
        shapes.forEach { (name, shape) ->
            assertTrue("$name has points", shape.points.isNotEmpty())
            // the platform starts every basic envelope at intensity 0 and requires it to end there
            assertEquals("$name ends at intensity 0", 0f, shape.points.last().intensity, 0f)
            assertTrue(
                "$name: ≤ ${EnvelopeHapticTokens.MaxPoints} control points (${shape.points.size})",
                shape.points.size <= EnvelopeHapticTokens.MaxPoints,
            )
            shape.points.forEachIndexed { i, p ->
                assertTrue(
                    "$name[$i]: ≥ ${EnvelopeHapticTokens.MinSegmentMs}ms (${p.durationMs})",
                    p.durationMs >= EnvelopeHapticTokens.MinSegmentMs,
                )
                assertTrue("$name[$i] intensity in 0..1", p.intensity in 0f..1f)
                assertTrue("$name[$i] sharpness in 0..1", p.sharpness in 0f..1f)
                assertTrue(
                    "$name[$i] intensity ≤ ${EnvelopeHapticTokens.MaxIntensity}",
                    p.intensity <= EnvelopeHapticTokens.MaxIntensity,
                )
            }
            assertTrue("$name initial sharpness in 0..1", shape.initialSharpness in 0f..1f)
            // something is actually felt: the first point rises from 0
            assertTrue("$name rises from 0", shape.points.first().intensity > 0f)
            assertTrue(
                "$name lasts ≤ ${EnvelopeHapticTokens.MaxDurationMs}ms (${shape.durationMs})",
                shape.durationMs <= EnvelopeHapticTokens.MaxDurationMs,
            )
        }
    }

    @Test
    fun should_shape_each_moment_as_designed() {
        val pluck = EnvelopeHapticTokens.PluckOpen
        // a pluck: the peak comes in the first step, then intensity and sharpness only fall (the ring darkens)
        assertEquals(pluck.points.maxOf { it.intensity }, pluck.points.first().intensity)
        pluck.points.zipWithNext().forEach { (a, b) ->
            assertTrue("pluck decays", b.intensity <= a.intensity)
            assertTrue("pluck darkens", b.sharpness <= a.sharpness)
        }
        // closing is weaker and rounder than opening
        val close = EnvelopeHapticTokens.pluck(opening = false)
        pluck.points.zip(close.points).forEach { (o, c) ->
            assertTrue(c.intensity <= o.intensity)
            assertTrue(c.sharpness <= o.sharpness)
        }
        // tap: the crispest and shortest
        val tap = EnvelopeHapticTokens.TensorTap
        assertEquals(EnvelopeHapticTokens.all.values.minOf { it.durationMs }, tap.durationMs)
        assertTrue(tap.points.first().sharpness >= 0.9f)
        // land: rounder than the tap, with a tail
        val land = EnvelopeHapticTokens.TensorLand
        assertTrue(land.points.first().sharpness < tap.points.first().sharpness)
        assertTrue(land.durationMs > tap.durationMs)
        // wave: swells up then back down (the peak is in the middle, not at the start)
        val wave = EnvelopeHapticTokens.TensorWave
        val peak = wave.points.indexOfFirst { it.intensity == wave.points.maxOf { p -> p.intensity } }
        assertTrue("wave swells first", peak > 0)
        assertTrue("wave ends after its peak", peak < wave.points.lastIndex)
        // stamp: scaled by the beat, never above the token peak
        val stamp = EnvelopeHapticTokens.grooveStamp(0.5f)
        assertEquals(
            EnvelopeHapticTokens.GrooveStamp.points.first().intensity * 0.5f,
            stamp.points.first().intensity,
            1e-6f,
        )
    }
}
