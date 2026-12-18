package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.data.StreamPlan
import com.gpo.yoin.shared.data.StreamQuality
import com.gpo.yoin.shared.data.StreamQualityPolicy

/**
 * What the Mac asks a Subsonic server for, for one song (docs/mac-player.md, "Stream quality"): Android's rule
 * (`StreamDelivery.plan`, :shared [StreamQualityPolicy]) plus one the phone doesn't need — AVFoundation plays FLAC,
 * ALAC, AAC, MP3, WAV and AIFF but not Ogg Vorbis / Opus, APE, WMA, WavPack, Musepack or DSD, which ExoPlayer does.
 * A file AVFoundation can't open is always transcoded, to Android's format (mp3) at the chosen cap, or at the
 * highest of Android's caps (320 kbps) when the choice is Original.
 *
 * The URL is built when a song is loaded on the engine, so a new choice applies from the next song that loads (a
 * song already playing keeps its stream, as on Android).
 */
object MacStreams {
    /** The qualities Settings › Streaming quality offers on the Mac (Android's list; Auto has no output to follow here). */
    val choices: List<StreamQuality> = listOf(StreamQuality.Original, StreamQuality.Kbps320, StreamQuality.Kbps192, StreamQuality.Kbps128)

    /** Android's Original stands for the file; a file AVFoundation can't play is sent at this cap instead. */
    val UnplayableCap: StreamQuality = StreamQuality.Kbps320

    /** Suffixes AVFoundation decodes (macOS 14+). Anything else listed by the server is transcoded. */
    private val playable = setOf(
        "mp3", "mp2", "mpga", "aac", "adts", "m4a", "m4b", "m4p", "mp4", "alac", "flac", "fla", "wav", "wave",
        "aif", "aiff", "aifc", "caf", "ac3", "eac3", "ec3", "amr", "3gp", "3g2",
    )

    /** Content types AVFoundation decodes, for a song listed without a suffix. */
    private val playableTypes = setOf(
        "audio/mpeg", "audio/mp3", "audio/aac", "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/flac", "audio/x-flac",
        "audio/wav", "audio/x-wav", "audio/wave", "audio/aiff", "audio/x-aiff", "audio/x-caf", "audio/ac3", "audio/eac3",
    )

    /**
     * Whether AVFoundation plays a file listed as [suffix] / [contentType]. Unknown (neither given) counts as
     * playable: the server sends the file as it is and a real failure skips on ([MacDesktopPlayer]).
     */
    fun avPlayable(suffix: String?, contentType: String? = null): Boolean {
        val s = suffix?.trim()?.lowercase()?.removePrefix(".")?.takeIf(String::isNotEmpty)
        if (s != null) return s in playable
        val t = contentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: return true
        return t in playableTypes
    }

    /**
     * The stream for one song at [quality]: Android's plan ([StreamQualityPolicy.plan]: the file when Original or
     * when the file is already at or under the cap), except that a file AVFoundation can't play is transcoded.
     */
    fun plan(
        quality: StreamQuality,
        suffix: String?,
        sourceKbps: Int?,
        contentType: String? = null,
        playable: (suffix: String?, contentType: String?) -> Boolean = ::avPlayable,
    ): StreamPlan {
        val fixed = if (quality == StreamQuality.Auto) StreamQuality.Original else quality
        val android = StreamQualityPolicy.plan(fixed, sourceKbps)
        if (playable(suffix, contentType)) return android
        val cap = fixed.maxBitRateKbps ?: UnplayableCap.maxBitRateKbps!!
        return StreamPlan(cap, StreamQualityPolicy.TRANSCODE_FORMAT)
    }

    /**
     * [url] (a signed `stream` URL, the file) with [plan]'s transcode parameters (Android `SubsonicStreamUrls.
     * withTranscode`): `maxBitRate` and `format`, and `estimateContentLength=true` when the file's own bit rate is
     * known (Navidrome then sends a length, so AVFoundation can seek). Any transcode parameter already on the URL
     * goes first. The file plan returns [url] as it is.
     */
    fun urlFor(url: String, plan: StreamPlan, sourceKbps: Int?): String {
        if (!plan.transcoded) return url
        val q = url.indexOf('?')
        val base = if (q < 0) url else url.substring(0, q)
        val kept = if (q < 0) emptyList() else url.substring(q + 1).split('&').filter { p ->
            p.isNotEmpty() && p.substringBefore('=') !in TranscodeParameters
        }
        val added = buildList {
            add("maxBitRate=${plan.maxBitRateKbps}")
            plan.format?.let { add("format=$it") }
            if (sourceKbps != null && sourceKbps > 0) add("estimateContentLength=true")
        }
        return base + "?" + (kept + added).joinToString("&")
    }

    /**
     * Whether libVLC (the Windows and Linux player, [VlcDesktopPlayer]) plays a file listed as [suffix] / [contentType]:
     * everything Android's ExoPlayer does and more (Ogg Vorbis, Opus, APE, WMA, WavPack, Musepack), but not DSD, which
     * VLC 3 can't decode. Unknown counts as playable, as for [avPlayable].
     */
    fun vlcPlayable(suffix: String?, contentType: String? = null): Boolean {
        val s = suffix?.trim()?.lowercase()?.removePrefix(".")?.takeIf(String::isNotEmpty)
        if (s != null) return s !in vlcUnplayable
        val t = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return true
        return t != "audio/dsd" && t != "audio/x-dsf" && t != "audio/x-dff"
    }

    private val vlcUnplayable = setOf("dsf", "dff", "dsd")

    /** The URL [track] plays from at [quality] (Subsonic songs; others as they are); [playable]: what the engine decodes. */
    fun streamUrl(
        track: DesktopTrack,
        quality: StreamQuality,
        playable: (suffix: String?, contentType: String?) -> Boolean = ::avPlayable,
    ): String? {
        val url = track.streamUrl ?: return null
        // An Inbox entry's own audio (a share's stream, a file) plays as it is: no Subsonic transcode parameters.
        if (track.source != DesktopSource.SUBSONIC || com.gpo.yoin.desktop.data.InboxAudio.isInbox(track.id)) return url
        return urlFor(url, plan(quality, track.suffix, track.bitRateKbps, track.contentType, playable), track.bitRateKbps)
    }

    private val TranscodeParameters = setOf("maxBitRate", "format", "timeOffset", "estimateContentLength")
}
