package com.gpo.yoin.shared.wear

import com.gpo.yoin.shared.data.subsonic.Md5
import com.gpo.yoin.shared.data.subsonic.SubsonicAuth
import com.gpo.yoin.shared.scrobble.PlaybackReportState
import com.gpo.yoin.shared.scrobble.ScrobbleEvent
import com.gpo.yoin.shared.scrobble.ScrobbleRule
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import com.gpo.yoin.shared.scrobble.ScrobbleTracker
import kotlin.random.Random

/*
 * P2 (docs/wear.md): Yoin on the watch streams a Subsonic / Navidrome account itself. The pure rules both ends
 * share — the sign-in grant, when the watch forgets it, where a play starts, and how a watch play is counted —
 * live here so the phone, the watch and the tests read one copy.
 */

/** The watch's sign-in to a Subsonic account: made on the phone, kept (encrypted) on the watch. */
object WearLoginRules {

    /**
     * A grant for the watch: a salt fresh for this grant and `t = md5(password + salt)` (the Subsonic token
     * scheme). Only the token and salt cross to the watch; the password stays on the phone.
     */
    fun grant(
        profileId: String,
        serverUrl: String,
        username: String,
        password: String,
        nowMs: Long,
        random: Random = Random.Default,
    ): WearSubsonicLogin {
        val salt = SubsonicAuth.newSalt(random)
        return WearSubsonicLogin(
            profileId = profileId,
            serverUrl = normalizeServerUrl(serverUrl),
            username = username,
            token = token(password, salt),
            salt = salt,
            stamp = stamp(serverUrl, username),
            grantedAtMs = nowMs,
        )
    }

    /** `md5(password + salt)`, lower-case hex (Subsonic API "token authentication"). */
    fun token(password: String, salt: String): String = SubsonicAuth.token(password, salt)

    /**
     * Which sign-in a grant belongs to, published with the phone's account list ([WearProfile.loginStamp]):
     * the server and the username, hashed short. Deliberately nothing derived from the password — a changed
     * password shows up on the watch as the server refusing the old token, and the watch asks again.
     */
    fun stamp(serverUrl: String, username: String): String =
        Md5.hex("yoin-wear-login\n" + normalizeServerUrl(serverUrl) + "\n" + username).take(STAMP_CHARS)

    fun normalizeServerUrl(url: String): String = url.trim().trimEnd('/')

    /**
     * Whether the watch may keep [login] given the phone's account list: the account is still there, still
     * streamable on the watch, and signed in to the same server as the same user. An empty list means the
     * phone hasn't published one yet (fresh install): keep, don't wipe on missing data.
     */
    fun keep(login: WearSubsonicLogin, profiles: List<WearProfile>, listKnown: Boolean): Boolean {
        if (!listKnown) return true
        val profile = profiles.firstOrNull { it.id == login.profileId } ?: return false
        if (!profile.watchPlayable) return false
        val stamp = profile.loginStamp ?: return true
        return stamp == login.stamp
    }

    const val STAMP_CHARS = 16
}

/** Where a start plays: Yoin on the phone (P1) or the watch itself (P2). */
enum class WearPlace { PHONE, WATCH }

/** Whether the watch can stream the active account right now, and if not, why (the UI says which). */
enum class WatchReadiness {
    /** Signed in and online: a start plays on the watch. */
    READY,

    /** Not signed in yet, but the phone is reachable: a start asks it for the grant first. */
    NEEDS_GRANT,

    /** Not signed in and the phone is away: connect the phone once. */
    NEEDS_PHONE,

    /** No network on the watch (no Wi‑Fi, LTE or the phone's connection). */
    OFFLINE,

    /** The account isn't streamable on the watch (Spotify, Apple Music) — play on the phone only. */
    UNSUPPORTED,
}

object WearPlayRules {

    fun readiness(active: WearProfile?, signedIn: Boolean, phoneConnected: Boolean, online: Boolean): WatchReadiness =
        when {
            active == null || !active.watchPlayable -> WatchReadiness.UNSUPPORTED
            !signedIn && !phoneConnected -> WatchReadiness.NEEDS_PHONE
            !online -> WatchReadiness.OFFLINE
            !signedIn -> WatchReadiness.NEEDS_GRANT
            else -> WatchReadiness.READY
        }

    /**
     * Where the next start plays. The user's pick for this visit wins ([chosen]); otherwise the watch while it
     * holds a session of its own (paused counts), else the phone. Not persisted across visits: the owner left
     * "Continue playing defaults to the watch" unticked, so a fresh open always starts on the phone and the
     * watch is one tap away. Never the watch when it can't stream the account.
     */
    fun place(chosen: WearPlace?, watchSession: Boolean, readiness: WatchReadiness): WearPlace {
        val canWatch = readiness != WatchReadiness.UNSUPPORTED
        val wanted = chosen ?: if (watchSession) WearPlace.WATCH else WearPlace.PHONE
        return if (wanted == WearPlace.WATCH && !canWatch) WearPlace.PHONE else wanted
    }

    /** The queue position to start at: [startTrackId]'s, else the first song. */
    fun startIndex(trackIds: List<String>, startTrackId: String?): Int =
        startTrackId?.let { id -> trackIds.indexOf(id).takeIf { it >= 0 } } ?: 0

    /**
     * The `maxBitRate` the watch asks the server to transcode to (kbps): small enough for the phone's Bluetooth
     * proxy and LTE, fine on earbuds. Null asks for the original (P3 downloads choose their own).
     */
    const val STREAM_MAX_BITRATE_KBPS = 128
}

/**
 * The watch's own plays, counted with the phone's rule ([ScrobbleRule], [ScrobbleTracker]): one [Record] per
 * play — `counted` once it was listened to long enough, else (when it ends early) a history-only record — so
 * the phone files each watch play exactly once ([WearChange.Played]). A song moved in from the phone at a
 * position ([continued]) or moved out to the phone ([handOff]) leaves the history row to the phone's side and
 * only reports a play that counts here.
 */
class WearPlayLog(
    rule: ScrobbleRule = ScrobbleRule(),
    private val monotonicMs: () -> Long,
    private val wallMs: () -> Long,
) {
    data class Record(val profileId: String, val songId: String, val startedAtMs: Long, val counted: Boolean)

    private class Play(val profileId: String, val songId: String, val startedAtMs: Long) {
        var counted = false
        var historyElsewhere = false
    }

    private val tracker = ScrobbleTracker(rule, monotonicMs, wallMs)
    private var current: Play? = null
    private var continuedKey: String? = null

    /** The next play of [playKey] continues one the phone started (history already there). */
    fun continued(playKey: String) {
        continuedKey = playKey
    }

    /** The current song moves to the phone: its history row is the phone's to write. */
    fun handOff() {
        current?.historyElsewhere = true
    }

    /** [snapshot] is the watch player now; null when it plays nothing. */
    fun update(snapshot: ScrobbleSnapshot?): List<Record> {
        val records = mutableListOf<Record>()
        tracker.update(snapshot).forEach { event ->
            when (event) {
                is ScrobbleEvent.Started -> {
                    current = Play(event.profileId, event.songId, wallMs()).also {
                        if (snapshot?.playKey == continuedKey) {
                            it.historyElsewhere = true
                            continuedKey = null
                        }
                    }
                }
                is ScrobbleEvent.Submit -> current?.takeIf { it.songId == event.songId && !it.counted }?.let { play ->
                    play.counted = true
                    records += Record(play.profileId, play.songId, play.startedAtMs, counted = true)
                }
                is ScrobbleEvent.StateChanged -> if (event.state == PlaybackReportState.STOPPED) {
                    current?.takeIf { it.songId == event.songId }?.let { play ->
                        if (!play.counted && !play.historyElsewhere) {
                            records += Record(play.profileId, play.songId, play.startedAtMs, counted = false)
                        }
                        current = null
                    }
                }
            }
        }
        return records
    }

    /** Listening left before the current song counts (call [update] again then); null when not pending. */
    fun msUntilCount(): Long? = tracker.msUntilSubmit()
}
