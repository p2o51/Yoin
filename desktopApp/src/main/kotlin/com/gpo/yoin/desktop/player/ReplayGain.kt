package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.data.model.SongAudio
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

/*
 * Volume leveling (Mac 0.8 WP15): which of a song's ReplayGain values the Mac's AV player applies, ported from Android
 * (app/.../player/ReplayGain.kt: ReplayGainMode, ReplayGainSettings, appliedReplayGain; data/model/ReplayGain.kt:
 * ReplayGain.of) with iOS's limit (iosApp/Yoin/Playback/ReplayGain.swift): AVAudioMix can only turn a song down, so a
 * gain above 0 dB plays at full scale. The gain is computed here and handed to the Swift player per song id
 * ([MacPlayerNative.setGains]); the Swift side (mac/YoinMacPlayer ReplayGain.swift) only applies it.
 * Subsonic / Navidrome only (OpenSubsonic `replayGain`): Spotify and Apple Music level their own songs.
 */

/** Settings › Volume leveling (Android `ReplayGainMode`; the stored [key] is Android's). */
enum class ReplayGainMode(val key: String) {
    OFF("off"),
    TRACK("track"),

    /** The album gain, or the track gain where the song has none (an album mixed from different sources). */
    ALBUM("album"),
    ;

    companion object {
        /** By album (owner 2026-11-04, Android and iOS's default): keeps each album's own dynamics. */
        val DEFAULT = ALBUM

        fun fromKey(key: String?): ReplayGainMode? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A song's ReplayGain as the server reports it (Android `data/model/ReplayGain`): gains in dB, peaks linear (1.0 =
 * full scale). Built through [of], which reads "not tagged" as absent.
 */
data class TrackReplayGain(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
) {
    companion object {
        /**
         * Android `ReplayGain.of`: a server that always sends the object writes 0 for a missing gain and 0 for its peak
         * (a real peak of 0 is silence), so a 0 dB gain with no peak above 0 is no tag. Null when nothing is left.
         */
        fun of(trackGainDb: Float?, albumGainDb: Float?, trackPeak: Float?, albumPeak: Float?): TrackReplayGain? {
            val tp = trackPeak?.takeIf { it > 0f && it.isFinite() }
            val ap = albumPeak?.takeIf { it > 0f && it.isFinite() }
            val g = TrackReplayGain(
                trackGainDb = trackGainDb?.takeIf { it.isFinite() && (it != 0f || tp != null) },
                albumGainDb = albumGainDb?.takeIf { it.isFinite() && (it != 0f || ap != null) },
                trackPeak = tp,
                albumPeak = ap,
            )
            return g.takeIf { it != TrackReplayGain() }
        }

        /** From the shared OpenSubsonic audio facts (a song's `replayGain`). */
        fun of(audio: SongAudio?): TrackReplayGain? = audio?.let {
            of(it.trackGainDb?.toFloat(), it.albumGainDb?.toFloat(), it.trackPeak?.toFloat(), it.albumPeak?.toFloat())
        }
    }
}

/** Which value a gain came from (Android `ReplayGainSource`). */
enum class ReplayGainSource { NONE, TRACK, ALBUM, ALBUM_FROM_TRACK }

/** The gain for one song: [linear] multiplies every sample (Android's; [macVolume] is what the Mac can play). */
data class AppliedReplayGain(val db: Float, val linear: Float, val source: ReplayGainSource, val peakLimited: Boolean) {
    /** What the AV player sets: AVAudioMix can't boost, so a gain above 0 dB plays at full scale (iOS's limit). */
    val macVolume: Float get() = min(1f, linear)

    companion object {
        val Unity = AppliedReplayGain(0f, 1f, ReplayGainSource.NONE, false)
    }
}

object ReplayGainRules {
    /** Added to every tagged song (Android `DefaultPreampDb`): about −14 LUFS, where streaming services sit. */
    const val PREAMP_DB = 4f

    /**
     * Android `appliedReplayGain`: the chosen value plus the pre-amp, lowered where the song's peak would pass full
     * scale. Unity when leveling is off or the song has no tag for it (an untagged song is never guessed at, and gets no
     * pre-amp either).
     */
    fun applied(gain: TrackReplayGain?, mode: ReplayGainMode, preampDb: Float = PREAMP_DB): AppliedReplayGain {
        if (gain == null) return AppliedReplayGain.Unity
        val (db, source) = when (mode) {
            ReplayGainMode.OFF -> return AppliedReplayGain.Unity
            ReplayGainMode.TRACK -> gain.trackGainDb?.let { it to ReplayGainSource.TRACK }
            ReplayGainMode.ALBUM -> gain.albumGainDb?.let { it to ReplayGainSource.ALBUM }
                ?: gain.trackGainDb?.let { it to ReplayGainSource.ALBUM_FROM_TRACK }
        } ?: return AppliedReplayGain.Unity
        // This song's own peak is what clips; the album's (≥ it) only where the track's is missing.
        val peak = gain.trackPeak ?: gain.albumPeak
        val wanted = dbToLinear(db + preampDb)
        val ceiling = peak?.takeIf { it > 0f }?.let { 1f / it }
        val linear = if (ceiling != null) min(wanted, ceiling) else wanted
        val limited = ceiling != null && wanted > ceiling
        return AppliedReplayGain(
            db = if (limited) linearToDb(linear) else db + preampDb,
            linear = linear,
            source = source,
            peakLimited = limited,
        )
    }

    /**
     * The table the Swift player gets: song id → the volume its item plays at, for the AV engine's songs in [queue]
     * that are leveled at all (unity songs are left out: no mix).
     */
    fun table(queue: List<DesktopTrack>, mode: ReplayGainMode): Map<String, Float> = buildMap {
        if (mode == ReplayGainMode.OFF) return@buildMap
        queue.forEach { t ->
            if (t.source != DesktopSource.SUBSONIC) return@forEach
            val v = applied(t.replayGain, mode).macVolume
            if (v < 0.999f) put(t.id, v)
        }
    }

    fun dbToLinear(db: Float): Float = 10f.pow(db / 20f)

    fun linearToDb(linear: Float): Float = 20f * log10(linear)
}
