package com.gpo.yoin.shared.wear

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The Wearable Data Layer contract between Yoin on the phone (`app/…/wear/`) and Yoin on Wear OS (`:wear`),
 * see docs/wear.md. Both ends are the same package and signing key, so these paths are private to Yoin.
 *
 * - The phone **publishes** state as data items (they persist on the watch, so the watch shows the last copy
 *   while the phone is away): [NOW_PLAYING], [LIBRARY], [MEMORIES], [PROFILES]. Each holds one JSON string
 *   under [KEY_JSON] and its covers as assets ([KEY_COVER], [coverKey]).
 * - The watch **asks** with a message request on [COMMAND] ([WearCommand] in, [WearCommandResult] back):
 *   transport and volume, which only make sense now — a missed one fails at once instead of firing later.
 * - The watch **writes** ratings, hearts, notes and the plays it streamed itself as data items under
 *   [INBOX_PREFIX] ([WearWrite]): they must not get lost while the phone is away. The phone applies each once
 *   and deletes it (the delete is the receipt).
 * - P2: the watch **asks for a sign-in** to a Subsonic account with a message request on [LOGIN]
 *   ([WearLoginRequest] in, [WearLoginGrant] back): a token + salt pair made for the watch, never the password.
 *   A message, not a data item, so the grant is never stored outside the watch app's own encrypted store.
 * - The watch **asks for an album's or playlist's songs** with a message request on [TRACKS] ([WearTracksRequest]
 *   in, [WearTracksAnswer] back) to list them on its own screen (2026-12-01, the Library's next level): the
 *   phone reads them the way its own album / playlist page does, for every service, with its ratings.
 */
object WearPaths {
    const val NOW_PLAYING = "/yoin/now-playing"
    const val LIBRARY = "/yoin/library"
    const val MEMORIES = "/yoin/memories"
    const val PROFILES = "/yoin/profiles"
    const val COMMAND = "/yoin/command"
    const val LOGIN = "/yoin/login"
    const val TRACKS = "/yoin/tracks"
    const val INBOX_PREFIX = "/yoin/inbox/"

    /** CapabilityClient names, declared in each app's res/values/wear.xml. */
    const val CAPABILITY_PHONE = "yoin_phone_app"
    const val CAPABILITY_WEAR = "yoin_wear_app"

    const val KEY_JSON = "json"
    const val KEY_COVER = "cover"

    /** The cover of a list's [index]th item ([LIBRARY], [MEMORIES]). */
    fun coverKey(index: Int): String = "cover_$index"

    fun inboxPath(writeId: String): String = INBOX_PREFIX + writeId
}

/** One JSON for both ends: unknown keys are skipped so an older watch reads a newer phone and back. */
val WearJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

/** Where Yoin on the phone sends the sound, as the watch names it (an icon and, where known, a name). */
@Serializable
enum class WearOutputKind { PHONE, HEADPHONES, SPEAKER, CAST, REMOTE_DEVICE }

/**
 * What Yoin on the phone plays, published on every change that matters to the watch — a track, play / pause,
 * a seek, the rating, the heart, the output — never per position tick: the watch runs the clock itself from
 * [positionMs] at [snapshotAtMs] ([WearClock]).
 */
@Serializable
data class WearNowPlaying(
    /** `provider:rawId` of the playing (or connecting) track; null when Yoin has nothing loaded. */
    val trackId: String? = null,
    /** The profile the track belongs to: a write from the watch is only applied under it. */
    val profileId: String? = null,
    val title: String = "",
    val artist: String? = null,
    val album: String? = null,
    /** What the play / pause key shows: the player means to play (holds through a seek's buffering). */
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** Phone wall clock when [positionMs] was read. */
    val snapshotAtMs: Long = 0L,
    /** 0.0–10.0; null = not rated (0.0 is a score). */
    val rating: Float? = null,
    val canRate: Boolean = false,
    val favorite: Boolean = false,
    val canFavorite: Boolean = false,
    /** The cover's seed colour (the phone's Now Playing extraction), for the watch's colour scheme. */
    val seedArgb: Int? = null,
    val outputKind: WearOutputKind = WearOutputKind.PHONE,
    /** The headphones', speaker's or Cast device's name; null for the phone itself. */
    val outputName: String? = null,
    /** The phone's media volume when this was published (a volume request answers with the live one). */
    val volume: Int = 0,
    val maxVolume: Int = 0,
    /** Yoin is still connecting to the service (Spotify, MusicKit): show the track, not "playing". */
    val connecting: Boolean = false,
    /** Changes whenever the cover asset does, so the watch decodes it only then. */
    val coverKey: String? = null,
    /** `provider:rawId` of the track's album: P2 moves the song to the watch by loading that album there. */
    val albumId: String? = null,
    /** The song's notes, newest first (at most [WearNote.MAX_SENT]); [noteCount] counts them all. */
    val notes: List<WearNote> = emptyList(),
    val noteCount: Int = 0,
)

/** A note on the playing song, as plain text (the phone's light Markdown and mentions flattened). */
@Serializable
data class WearNote(
    val text: String,
    /** Where in the song it was written; null for notes not anchored to a moment. */
    val positionMs: Long? = null,
    val createdAtMs: Long = 0L,
) {
    companion object {
        const val MAX_SENT = 3
        const val MAX_CHARS = 280
    }
}

/**
 * An album or playlist the watch can start on the phone: Continue playing (the newest one played in Yoin, the
 * Play widget's first) and the Library page's recents.
 */
@Serializable
data class WearContinue(
    /** [WearEntity.ALBUM] or [WearEntity.PLAYLIST]; an artist has no queue to resume. */
    val entity: WearEntity,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val seedArgb: Int? = null,
)

@Serializable
enum class WearEntity { ALBUM, PLAYLIST }

/** The Library page's recently played albums and playlists, newest first; the first is Continue playing. */
@Serializable
data class WearLibrary(val recents: List<WearContinue> = emptyList(), val publishedAtMs: Long = 0L)

/** The phone's Yoin accounts, as its account switcher lists them. */
@Serializable
data class WearProfiles(val items: List<WearProfile> = emptyList())

@Serializable
data class WearProfile(
    val id: String,
    /** The name the phone's account card leads with (a Subsonic username, else the account's name). */
    val title: String,
    /** Where it lives (a Subsonic server's host), when the service has a "where". */
    val subtitle: String? = null,
    /** `subsonic` / `spotify` / `applemusic` ([com.gpo.yoin] MediaId providers). */
    val provider: String,
    val active: Boolean = false,
    /** False when the phone can't switch to it as it stands (e.g. Spotify without a Client ID). */
    val available: Boolean = true,
    /**
     * P2: the watch can stream this account itself (Subsonic / Navidrome with credentials on the phone). Apple
     * Music and Spotify stay "play on the phone" only.
     */
    val watchPlayable: Boolean = false,
    /**
     * P2: which sign-in the watch's grant must match ([WearLoginRules.stamp] of the server and username). A
     * changed stamp or a profile gone from the list makes the watch forget its grant (revocation).
     */
    val loginStamp: String? = null,
)

/** Album memories as the Memory widget lists them, most recently heard first. */
@Serializable
data class WearMemories(val items: List<WearMemory> = emptyList(), val publishedAtMs: Long = 0L)

@Serializable
data class WearMemory(
    val sessionId: Long,
    val albumId: String,
    val albumName: String,
    val artistName: String? = null,
    /** The generated (or the user's own) title, when there is one; else the album name leads. */
    val title: String? = null,
    /** Album rating, else the track average; null = unrated. */
    val score: Float? = null,
    /** Last real play in Yoin; null = never played here. */
    val lastHeardAtMs: Long? = null,
    val seedArgb: Int? = null,
)

/** A request from the watch on [WearPaths.COMMAND]. */
@Serializable
sealed interface WearCommand {
    /** Play or pause — the state the watch wants, not a toggle, so a repeat can't undo itself. */
    @Serializable
    @SerialName("play")
    data class SetPlaying(val playing: Boolean) : WearCommand

    @Serializable
    @SerialName("next")
    data object Next : WearCommand

    @Serializable
    @SerialName("previous")
    data object Previous : WearCommand

    /** Crown steps since the last request, in the phone's volume steps (negative = down). */
    @Serializable
    @SerialName("volume")
    data class AdjustVolume(val steps: Int) : WearCommand

    /**
     * Start an album or playlist from its first song (Continue playing, a memory's Play) — or from [startTrackId]
     * (a song picked on the watch's track list; P2: what the watch plays moving to the phone, at [positionMs]).
     * [shuffle]: the track list's Shuffle — the phone shuffles the songs like its own page's Shuffle button.
     */
    @Serializable
    @SerialName("start")
    data class Start(
        val entity: WearEntity,
        val id: String,
        val title: String = "",
        val subtitle: String? = null,
        val startTrackId: String? = null,
        val positionMs: Long = 0L,
        val shuffle: Boolean = false,
    ) : WearCommand

    /**
     * P2: the phone's rating, heart and notes for a song the watch streams itself (the watch's Now Playing comes
     * from its own player then, not from the phone's item). Answered in [WearCommandResult.track]. [starred] is
     * what the server told the watch, the heart's baseline until the phone knows better.
     */
    @Serializable
    @SerialName("describe")
    data class DescribeTrack(val trackId: String, val starred: Boolean = false) : WearCommand

    /**
     * Switch Yoin on the phone to another account — the phone's own account-card path, which stops what plays
     * (the watch confirms first).
     */
    @Serializable
    @SerialName("profile")
    data class SwitchProfile(val profileId: String) : WearCommand

    /** Publish everything again (the watch app opened; its copy may be old). */
    @Serializable
    @SerialName("refresh")
    data object Refresh : WearCommand
}

@Serializable
data class WearCommandResult(
    val ok: Boolean,
    val error: WearError? = null,
    /** The phone's media volume after the command (every command answers with it). */
    val volume: Int? = null,
    val maxVolume: Int? = null,
    /** [WearCommand.DescribeTrack]'s answer. */
    val track: WearTrackInfo? = null,
    /**
     * The phone's wall clock as it answered (0 from phones before it was sent): with the request's round trip it
     * tells the watch how far the two clocks disagree, so it can run [WearNowPlaying.snapshotAtMs] on its own.
     */
    val phoneTimeMs: Long = 0L,
)

/** What the phone has on a song the watch plays itself: the phone stays the record of ratings and notes. */
@Serializable
data class WearTrackInfo(
    val trackId: String,
    /** 0.0–10.0; null = not rated. */
    val rating: Float? = null,
    val favorite: Boolean = false,
    val canFavorite: Boolean = false,
    val notes: List<WearNote> = emptyList(),
    val noteCount: Int = 0,
)

@Serializable
enum class WearError {
    /** Nothing is loaded on the phone to play, pause or skip. */
    NOTHING_PLAYING,

    /** Yoin on the phone couldn't start it from the background: open Yoin on the phone. */
    OPEN_PHONE,

    /** The phone has no account signed in, or a different one than the watch's copy is about. */
    NO_ACCOUNT,

    /** The phone couldn't switch to that account (it didn't answer, or another switch was under way). */
    SWITCH_FAILED,

    /** The watch sent something this phone build doesn't understand. */
    UNSUPPORTED,
}

/** A rating, heart or note written on the watch, kept as a data item under [WearPaths.INBOX_PREFIX] until applied. */
@Serializable
data class WearWrite(
    /** Unique per write: the data item's path and the phone's de-duplication key. */
    val id: String,
    val profileId: String,
    val trackId: String,
    val change: WearChange,
    /** Watch wall clock when the user made the change. */
    val atMs: Long,
)

@Serializable
sealed interface WearChange {
    /** 0.0–10.0, or null to clear the rating (back to "not rated"). */
    @Serializable
    @SerialName("rating")
    data class Rating(val value: Float?) : WearChange

    /** The heart's new state, not a toggle (a write applied twice stays right). */
    @Serializable
    @SerialName("favorite")
    data class Favorite(val on: Boolean) : WearChange

    /**
     * A note dictated on the watch, anchored where the song was when the user started speaking (like the
     * phone's note draft). [title] / [artist] file it when the song is no longer the one playing.
     */
    @Serializable
    @SerialName("note")
    data class Note(val text: String, val positionMs: Long? = null, val title: String = "", val artist: String = "") :
        WearChange

    /**
     * P2: a song the watch streamed itself, one per play ([WearPlayLog]): the phone files it in its play history
     * dated [startedAtMs] and, when [counted], queues the scrobble — the phone is the only one that tells the
     * server, so a play counts once. [albumId] / [coverArtId] are raw Subsonic ids (history rows keep raw ids).
     */
    @Serializable
    @SerialName("played")
    data class Played(
        val startedAtMs: Long,
        val durationMs: Long = 0L,
        val counted: Boolean = false,
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val albumId: String? = null,
        val coverArtId: String? = null,
        /** The album or playlist it was started from, for the phone's Activities / recents (the watch's Library). */
        val context: WearContinue? = null,
    ) : WearChange
}

/** P2: the watch asks the phone to sign it in to [profileId] (a Subsonic account) on [WearPaths.LOGIN]. */
@Serializable
data class WearLoginRequest(val profileId: String)

@Serializable
data class WearLoginGrant(val ok: Boolean, val login: WearSubsonicLogin? = null, val error: WearLoginError? = null)

@Serializable
enum class WearLoginError {
    /** The account isn't one the watch can stream (Spotify, Apple Music). */
    NOT_SUBSONIC,

    /** No such account on the phone (removed meanwhile). */
    NO_SUCH_PROFILE,

    /** The account's password isn't readable on the phone (restored from a backup): sign in again there. */
    NO_CREDENTIALS,

    /** This phone build doesn't understand the request. */
    UNSUPPORTED,
}

/**
 * A Subsonic sign-in made for the watch: `t = md5(password + salt)` with a salt fresh for this grant
 * ([WearLoginRules.grant]). The password never leaves the phone. [toString] leaves the token and salt out so a
 * log line can't leak them; the watch stores the whole thing encrypted (Android Keystore).
 */
@Serializable
data class WearSubsonicLogin(
    val profileId: String,
    val serverUrl: String,
    val username: String,
    val token: String,
    val salt: String,
    /** [WearLoginRules.stamp] when granted: the watch keeps the grant while the phone's profile shows the same. */
    val stamp: String,
    val grantedAtMs: Long = 0L,
) {
    override fun toString(): String =
        "WearSubsonicLogin(profileId=$profileId, serverUrl=$serverUrl, username=$username, stamp=$stamp)"
}

/**
 * The watch asks for the songs of an album or playlist ([WearPaths.TRACKS]) of [profileId] — the account the
 * phone has in use; another account's ids mean nothing there ([WearTracksError.NO_ACCOUNT]).
 */
@Serializable
data class WearTracksRequest(val profileId: String, val entity: WearEntity, val id: String)

@Serializable
data class WearTracksAnswer(val ok: Boolean, val list: WearTrackList? = null, val error: WearTracksError? = null)

@Serializable
enum class WearTracksError {
    /** The phone has no account in use, or another one than the watch asked about. */
    NO_ACCOUNT,

    /** No such album or playlist on the service (removed), or it has no songs. */
    NOT_FOUND,

    /** The phone couldn't read it now (its network, the service): worth another try. */
    FAILED,

    /** This phone build doesn't understand the request. */
    UNSUPPORTED,
}

/**
 * An album's or playlist's songs as the watch lists them, in the service's order. Trimmed to fit one message
 * ([WearTrackListRules.fit]); [total] counts every song, so the watch can say how many more are on the phone.
 */
@Serializable
data class WearTrackList(
    val entity: WearEntity,
    /** `provider:rawId`, as [WearContinue.id]. */
    val id: String,
    val title: String = "",
    /** The album's artist or the playlist's owner. */
    val subtitle: String? = null,
    val tracks: List<WearTrackRow> = emptyList(),
    val total: Int = 0,
)

/** One song of a [WearTrackList]. */
@Serializable
data class WearTrackRow(
    /** `provider:rawId` — what [WearCommand.Start.startTrackId] names. */
    val id: String,
    val title: String,
    val artist: String? = null,
    /** 0 = unknown. */
    val durationMs: Long = 0L,
    /** The album's track number; null when the service doesn't say (the watch numbers it by place). */
    val number: Int? = null,
    val disc: Int? = null,
    /** The service marks it explicit: the "E" after its title. */
    val explicit: Boolean = false,
    /** The phone's rating, 0.0–10.0; null = not rated (0.0 is a score). */
    val rating: Float? = null,
)
