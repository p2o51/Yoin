package com.gpo.yoin.ui.inbox.image

import androidx.compose.runtime.Immutable
import com.gpo.yoin.data.inbox.image.ImagePlace
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxPlaylistAccountTab

/**
 * What a song of the picture came to in the account looked at: every one shows, none is dropped quietly. [Looking]: that
 * account is being asked now; [Unlooked]: it couldn't be asked.
 */
enum class ImageSongState { Found, Review, NotFound, Looking, Unlooked }

/**
 * One song of the picture: a name the app read, or words the listener chose ([words], as they are written there), and
 * the song it is in the account looked at ([title] … [coverUrl], when there is one). Its words stand in the picture's
 * [lines]; [spans] where exactly, when the listener chose them; [also]: its other places on the picture. [saved]: in that account's library from here.
 */
@Immutable
internal data class ImageSongUi(
    val key: String,
    val state: ImageSongState,
    val readTitle: String,
    val readArtist: String?,
    val title: String,
    val artist: String?,
    val coverUrl: String?,
    val saved: Boolean,
    val lines: List<Int>,
    val words: String = listOfNotNull(readTitle, readArtist).joinToString(" "),
    val spans: List<LineSpan> = emptyList(),
    val also: List<ImagePlace> = emptyList(),
) {
    val found: Boolean get() = state == ImageSongState.Found

    /** Not a song for sure: it hangs as a print under the list. */
    val hangs: Boolean get() = state == ImageSongState.Review || state == ImageSongState.NotFound
}

/** Why songs couldn't be looked for: no account here, the one in use needs signing in again, no network, or no answer. */
enum class ImageLookupTrouble { NoAccount, Reconnect, Offline, Unreachable }

/** A song it may be, in the account looked at. [current]: it is the one now. [heard]: it is being listened to. */
@Immutable
data class ImageHitUi(
    val key: String,
    val title: String,
    val line: String,
    val coverUrl: String?,
    val length: String? = null,
    val current: Boolean = false,
    val heard: Boolean = false,
)

/**
 * The picture's words being chosen: its [tiles] ([letters]: one a character), those [picked], and what they make
 * ([query], which can be typed too). [target]: the song they are put right for, with what the account turns up ([hits]);
 * null while songs are added.
 */
@Immutable
data class ImageWordsUi(
    val target: String? = null,
    /** [picked] are the song's own, none of them picked by hand yet: a word elsewhere takes their place. */
    val given: Boolean = false,
    val tiles: List<WordTile> = emptyList(),
    val letters: Boolean = false,
    val picked: Set<Int> = emptySet(),
    val query: String = "",
    val running: Boolean = false,
    /** The account couldn't be asked. */
    val unreached: Boolean = false,
    val hits: List<ImageHitUi> = emptyList(),
)

/** A playlist the songs can go into; [on]: they are in it (or were just put there). */
@Immutable
data class ImageListUi(val key: String, val name: String, val coverUrl: String?, val on: Boolean = false)

/** The account's playlists, in the songs' place. [note]: songs that account hasn't. */
@Immutable
data class ImageListsUi(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val lists: List<ImageListUi> = emptyList(),
    val canCreate: Boolean = true,
    val note: UiText? = null,
)

/** An account to listen in, and how many of the picture's songs it has. [asking]: it is still being asked. */
@Immutable
internal data class ImageSourceUi(val account: InboxPlaylistAccountTab, val songs: Int, val asking: Boolean = false)

/** Something that happened to the song [key], once ([n] tells one from the next). */
@Immutable
data class ImageBeat(val key: String, val n: Int)

/** What the page is for now: its songs, choosing words for more, putting one right, or the playlists. */
enum class ImageMode { Songs, Words, Fix, Playlists }

@Immutable
internal data class InboxImageScreenState(
    val loaded: Boolean = false,
    /** The entry left the Inbox (archived elsewhere, rolled off): the page says so. */
    val gone: Boolean = false,
    val filePath: String? = null,
    val mimeType: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val screenshot: Boolean = false,
    val appName: String? = null,
    val reading: InboxImageReading = InboxImageReading.Reading,
    val text: String? = null,
    val lines: List<OcrLine> = emptyList(),
    val songs: List<ImageSongUi> = emptyList(),
    /** The accounts, and the one the songs are looked at in. */
    val sources: List<ImageSourceUi> = emptyList(),
    val source: String? = null,
    /** The song of these that is in the player, playing or paused ([playing]). */
    val nowKey: String? = null,
    val playing: Boolean = false,
    /** What the player has was started here: 聆听 pauses it and goes on. */
    val fromHere: Boolean = false,
    val words: ImageWordsUi? = null,
    val playlists: ImageListsUi? = null,
    /** They have just gone into a playlist: the bar's key says so for a moment. */
    val listed: Boolean = false,
    /** Words copied in Google Lens, waiting to be put on the list. */
    val clip: String? = null,
    /** The song last put right: its row comes from where it was picked. */
    val landed: String? = null,
    /** The words last sent to the list with ↓: they fall into it. */
    val dropped: ImageBeat? = null,
    /** They were on it already: that one stirs. */
    val nudged: ImageBeat? = null,
    /** Who picked the names out of the text; null until it has been done. */
    val namesBy: NamesBy? = null,
    /** Songs that couldn't be looked for: why, for the way on. */
    val lookupTrouble: ImageLookupTrouble? = null,
    /** The account looked at takes songs into its playlists. */
    val canAddAll: Boolean = true,
) {
    val mode: ImageMode
        get() = when {
            words != null -> if (words.target == null) ImageMode.Words else ImageMode.Fix
            playlists != null -> ImageMode.Playlists
            else -> ImageMode.Songs
        }

    /** The text went to the AI service set up in Settings: the menu says so (reading on the device goes unsaid). */
    val textSent: Boolean get() = namesBy == NamesBy.Cloud

    /** Being read, or its names looked for: nothing to press yet. */
    val busy: Boolean get() = reading.working

    /** The list: what is there for sure, and what is still to be known. */
    val list: List<ImageSongUi> get() = songs.filterNot { it.hangs }

    /** The prints under it: not sure, or not there. */
    val hanging: List<ImageSongUi> get() = songs.filter { it.hangs }

    val found: List<ImageSongUi> get() = songs.filter { it.found }

    /** Every song found for sure is in the library. */
    val allSaved: Boolean get() = found.isNotEmpty() && found.all { it.saved }

    val account: InboxPlaylistAccountTab? get() = sources.firstOrNull { it.account.profileId == source }?.account
}

/** The bar's keys. The first is what is wanted most here, and the widest. */
internal enum class ImageKey { Play, Source, SaveAll, ToPlaylist, Downloading, Done }

/**
 * What the bar offers: listen, in which account, keep, into a playlist. While words are chosen, 完成 alone; while one song
 * is put right, nothing. With no song found there is nothing to listen to, only another account to look in.
 */
internal fun imageKeys(state: InboxImageScreenState): List<ImageKey> = when {
    !state.loaded || state.gone -> emptyList()
    state.mode == ImageMode.Words -> listOf(ImageKey.Done)
    state.mode != ImageMode.Songs || state.busy -> emptyList()
    state.reading == InboxImageReading.Downloading && state.songs.isEmpty() -> listOf(ImageKey.Downloading)
    else -> buildList {
        val listens = state.found.isNotEmpty()
        if (listens) add(ImageKey.Play)
        if (state.sources.size > 1 && state.songs.isNotEmpty()) add(ImageKey.Source)
        if (listens) {
            add(ImageKey.SaveAll)
            if (state.canAddAll) add(ImageKey.ToPlaylist)
        }
    }
}

/** The keys under the picture. */
internal enum class ImageTool { Words, Lens }

/**
 * Which of the two is filled: only while there is nothing to listen to, and one filled key is enough. Words, where there
 * are any; else Lens is the likelier way.
 */
internal fun leadingTool(state: InboxImageScreenState): ImageTool? = when {
    state.mode != ImageMode.Songs || state.found.isNotEmpty() -> null
    state.lines.isEmpty() -> ImageTool.Lens
    else -> ImageTool.Words
}
