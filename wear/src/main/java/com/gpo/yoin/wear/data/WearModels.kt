package com.gpo.yoin.wear.data

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.gpo.yoin.shared.wear.WatchReadiness
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearTrackList

/** Whether the phone (and Yoin on it) can be reached right now. */
enum class PhoneStatus {
    /** Not known yet (the first look at the nodes is out). */
    CHECKING,

    /** A phone with Yoin is connected: commands go through. */
    CONNECTED,

    /** No phone reachable (Bluetooth / cloud off): the last published copy shows, writes wait. */
    DISCONNECTED,

    /** A phone is connected but doesn't have Yoin (or a Yoin without the watch bridge). */
    NO_PHONE_APP,
}

@Immutable
data class NowPlayingCard(val state: WearNowPlaying, val cover: ImageBitmap?)

/** An album or playlist to start on the phone: Continue playing and the Library page's recents. */
@Immutable
data class ContinueCard(val item: WearContinue, val cover: ImageBitmap?)

@Immutable
data class MemoryCard(val memory: WearMemory, val cover: ImageBitmap?)

/** A short message over the screen (a command the phone refused, or couldn't receive). */
enum class WearNotice {
    PHONE_UNREACHABLE,
    OPEN_PHONE,
    NOTHING_PLAYING,
    NO_ACCOUNT,
    SWITCH_FAILED,
    NOTE_SAVED,
    FAILED,

    /** P2: the watch has no network to stream on. */
    WATCH_OFFLINE,

    /** P2: the watch isn't signed in yet and the phone is away (connect it once). */
    WATCH_NEEDS_PHONE,

    /** P2: the server refused the watch's sign-in and the phone couldn't renew it. */
    WATCH_SIGNED_OUT,

    /** P2: that album or playlist isn't on the server (or is empty). */
    WATCH_NOT_FOUND,

    /** P2: this song can't move to the watch (not a Subsonic song, or no album to load). */
    WATCH_CANT_MOVE,
}

/** P2: what's wrong with the watch's own playback, shown on the player while it lasts. */
enum class WatchProblem { OFFLINE, SIGNED_OUT, NOT_FOUND, FAILED }

/** P2: the watch's own player, when it holds a session. */
@Immutable
data class WatchUi(
    /** Waiting for headphones (no suitable output, the speaker not chosen): the prompt offers the switcher. */
    val waitingForHeadset: Boolean = false,
    /** The connected headphones' name; null when none (or unnamed). */
    val headsetName: String? = null,
    val headsetConnected: Boolean = false,
    val problem: WatchProblem? = null,
)

/** Everything the watch's screens read. */
@Immutable
data class WearUiState(
    val status: PhoneStatus = PhoneStatus.CHECKING,
    /** Null when Yoin on the phone has nothing loaded (then Home is Continue playing). */
    val nowPlaying: NowPlayingCard? = null,
    /** Recently played albums and playlists, newest first; the first is Continue playing. */
    val library: List<ContinueCard> = emptyList(),
    val memories: List<MemoryCard> = emptyList(),
    /** The phone's accounts (the Library page's switcher). */
    val profiles: List<WearProfile> = emptyList(),
    /** An account switch asked of the phone and not answered yet. */
    val switchingTo: String? = null,
    /** A start (Continue playing, a memory's Play) is on its way to the phone. */
    val starting: Boolean = false,
    val notice: WearNotice? = null,
    /** P2: whether the watch can stream the active account itself, and if not why. */
    val readiness: WatchReadiness = WatchReadiness.UNSUPPORTED,
    /** P2: whose song the player and song pages show — the watch's own while it holds a session. */
    val playingOn: WearPlace = WearPlace.PHONE,
    /** P2: where a start from the player's Continue, the Library or Memories plays (phone by default). */
    val nextPlace: WearPlace = WearPlace.PHONE,
    /** P2: the watch's own player; null while it holds nothing. */
    val watch: WatchUi? = null,
    /** P2: the watch's headphones, also while it plays nothing (the play-location screen names them). */
    val headsetName: String? = null,
    val headsetConnected: Boolean = false,
) {
    /** P2: the play-location choice is offered (the active account can stream on the watch). */
    val canChoosePlace: Boolean get() = readiness != WatchReadiness.UNSUPPORTED || playingOn == WearPlace.WATCH

    val connected: Boolean get() = status == PhoneStatus.CONNECTED

    /** What Continue playing resumes when the phone has nothing loaded. */
    val continueCard: ContinueCard? get() = library.firstOrNull()

    val activeProfile: WearProfile? get() = profiles.firstOrNull { it.active }
}

/** Why the track list has no songs to show (docs/wear.md, "Album and playlist songs"). */
enum class BrowseProblem {
    /** The list comes from the phone and it isn't reachable: it loads by itself once the phone is back. */
    PHONE_UNREACHABLE,

    /** The phone has another account in use than the watch's copy is about. */
    NO_ACCOUNT,

    /** P2, playing on the watch: no network to ask the server. */
    WATCH_OFFLINE,

    /** P2, playing on the watch: not signed in, and the phone isn't there to sign it in. */
    WATCH_NEEDS_PHONE,

    /** P2: the server refused the watch's sign-in. */
    WATCH_SIGNED_OUT,

    /** Not there anymore, or no songs in it. */
    EMPTY,

    /** Anything else: worth a retry. */
    FAILED,
}

/**
 * The album or playlist open on the watch's track list: [item] and its [cover] from the Library page (the
 * header shows them at once), then its songs once read — from the phone, or (P2, playing on the watch) from
 * the server. [loading] while a read is out (also over a stale [list] being refreshed).
 */
@Immutable
data class BrowseState(
    val item: WearContinue,
    val cover: ImageBitmap?,
    val list: WearTrackList? = null,
    val loading: Boolean = false,
    val problem: BrowseProblem? = null,
)
