package com.gpo.yoin.ui.memories.emblem

import com.gpo.yoin.ui.experience.EnvelopeHapticTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-88: the Groove badge's stamp as an envelope, cut out of an otherwise unchanged beat plan. */
class GrooveEnvelopeTest {

    private val sizes = listOf(48.0, 72.0, 96.0, 124.0)
    private val modes = GrooveBeatMode.entries

    private fun plans(): List<Pair<String, List<GrooveBeat>>> = buildList {
        GrooveSamples.TierScores.forEach { score ->
            listOf(GrooveKind.Album, GrooveKind.Average).forEach { kind ->
                sizes.forEach { size ->
                    modes.forEach { mode ->
                        listOf(false, true).forEach { reduced ->
                            val beats = awardBeats(GrooveSamples.tier(score, kind), mode, size, reduced)
                            add("$score $kind @$size $mode reduced=$reduced" to beats)
                        }
                    }
                }
            }
        }
        listOf(GrooveSamples.M1, GrooveSamples.M3, GrooveSamples.M4).forEach { m ->
            add("${m.score} ${m.kind}" to awardBeats(m, GrooveBeatMode.First))
        }
    }

    @Test
    fun should_stamp_only_the_label_landing_in_tiers_three_and_four() {
        val ten = awardBeats(GrooveSamples.tier(10.0, GrooveKind.Album), GrooveBeatMode.First)
        assertEquals(GroovePrimitive.THUD, ten[stampBeatIndex(ten)].primitive)
        val eight = awardBeats(GrooveSamples.tier(8.6, GrooveKind.Album), GrooveBeatMode.First)
        assertEquals(GroovePrimitive.CLICK, eight[stampBeatIndex(eight)].primitive)
        assertEquals(1f, eight[stampBeatIndex(eight)].scale)
        // tiers 1–2 have no stamp: they stay one composition
        listOf(5.4, 7.2).forEach { score ->
            val beats = awardBeats(GrooveSamples.tier(score, GrooveKind.Album), GrooveBeatMode.First)
            assertEquals(-1, stampBeatIndex(beats))
            assertEquals(listOf(GrooveEnvelopeSegment.Composed(beats.first().atMs, beats)), grooveEnvelopeSegments(beats))
        }
        // the diary's single ticks never become a stamp
        val tick = listOf(GrooveBeat(0, GroovePrimitive.TICK, 0.5f, GrooveFallback.Tick, "diary tick"))
        assertEquals(-1, stampBeatIndex(tick))
        // a nod of a 10.0 badge is the stamp at half strength
        val nod = awardBeats(GrooveSamples.tier(10.0, GrooveKind.Album), GrooveBeatMode.Nod)
        val stamp = grooveEnvelopeSegments(nod).single() as GrooveEnvelopeSegment.Stamp
        assertEquals(0.5f, stamp.beat.scale)
    }

    @Test
    fun should_keep_every_beat_and_its_time_when_cutting_around_the_stamp() {
        plans().forEach { (label, beats) ->
            val segments = grooveEnvelopeSegments(beats)
            val replayed = segments.flatMap {
                when (it) {
                    is GrooveEnvelopeSegment.Composed -> it.beats
                    is GrooveEnvelopeSegment.Stamp -> listOf(it.beat)
                }
            }
            assertEquals("$label keeps the rhythm", beats, replayed)
            assertTrue("$label: at most one stamp", segments.count { it is GrooveEnvelopeSegment.Stamp } <= 1)
            segments.forEach { s ->
                val first = when (s) {
                    is GrooveEnvelopeSegment.Composed -> s.beats.first().atMs
                    is GrooveEnvelopeSegment.Stamp -> s.beat.atMs
                }
                assertEquals("$label: a segment starts on its first beat", first, s.atMs)
            }
            assertEquals("$label: segments in time order", segments.sortedBy { it.atMs }, segments)
        }
    }

    @Test
    fun should_finish_the_stamp_before_the_next_beat() {
        plans().forEach { (label, beats) ->
            val i = stampBeatIndex(beats)
            if (i < 0 || i == beats.lastIndex) return@forEach
            val stamp = EnvelopeHapticTokens.grooveStamp(beats[i].scale)
            val gap = beats[i + 1].atMs - beats[i].atMs
            assertTrue(
                "$label: stamp ${stamp.durationMs}ms must end before the next beat ${gap}ms later",
                stamp.durationMs < gap,
            )
        }
    }
}
