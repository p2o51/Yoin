package com.gpo.yoin.ui.inbox.image

import androidx.compose.runtime.Immutable
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.inbox.InboxImageReading

/**
 * What a name read off the picture came to (research: every one shows, none dropped quietly); [Unlooked]: not looked
 * for yet (no account could be asked).
 */
enum class ImageSongState { Found, Review, NotFound, Unlooked }

/**
 * One name read off the picture and the song it is ([title] … [coverUrl] when one was found). [readTitle] and
 * [readArtist] the words read, in the picture's [lines]; [saved] put in the library from here.
 */
@Immutable
data class ImageSongUi(
    val key: String,
    val state: ImageSongState,
    val readTitle: String,
    val readArtist: String?,
    val title: String,
    val artist: String?,
    val coverUrl: String?,
    val accountName: String?,
    val saved: Boolean,
    val lines: List<Int>,
) {
    /** There is a song to play and to keep. */
    val playable: Boolean get() = state == ImageSongState.Found || state == ImageSongState.Review
}

/** Why the names couldn't be looked for: no account here, the one in use needs signing in again, or none answered. */
enum class ImageLookupTrouble { NoAccount, Reconnect, Unreachable }

/** A song the words turned up, in one of the accounts. */
@Immutable
data class ImageHitUi(
    val key: String,
    val title: String,
    val artist: String?,
    val coverUrl: String?,
    val accountName: String?,
)

/**
 * Words being picked off the picture: its [tiles], those [picked], and the words they make ([query], which can be typed
 * too), with what they turned up. [target]: the name the right song is looked for; null for a new one.
 */
@Immutable
data class ImageWordsUi(
    val target: String? = null,
    /** [picked] are the name's own, none of them picked by hand yet: a word elsewhere takes their place. */
    val given: Boolean = false,
    val tiles: List<WordTile> = emptyList(),
    val picked: Set<Int> = emptySet(),
    val query: String = "",
    val running: Boolean = false,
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

/** What the rows and the bar are for now. */
enum class ImageMode { Songs, Words, Playlists }

@Immutable
data class InboxImageScreenState(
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
    /** The song of these that is in the player, playing or paused ([playing]). */
    val nowKey: String? = null,
    val playing: Boolean = false,
    val words: ImageWordsUi? = null,
    val playlists: ImageListsUi? = null,
    /** They have just gone into a playlist: the bar's key says so for a moment. */
    val listed: Boolean = false,
    /** The song last picked by hand: its row comes from where it was picked. */
    val landed: String? = null,
    /** Who picked the names out of the text; null until it has been done. */
    val namesBy: NamesBy? = null,
    /** [InboxImageReading.Unreached]: why, for the way on. */
    val lookupTrouble: ImageLookupTrouble? = null,
    /** The account in use takes songs into its playlists. */
    val canAddAll: Boolean = true,
) {
    val mode: ImageMode
        get() = when {
            words != null -> ImageMode.Words
            playlists != null -> ImageMode.Playlists
            else -> ImageMode.Songs
        }

    /** The text went to the AI service set up in Settings: the menu says so (reading on the device goes unsaid). */
    val textSent: Boolean get() = namesBy == NamesBy.Cloud

    /** Being read, or its names looked for: nothing to press yet. */
    val busy: Boolean get() = reading.working

    /** The songs as they are listed: those found for sure, those to check, the names nothing was found for. */
    val rows: List<ImageSongUi> get() = songs.sortedBy { listOrder(it.state) }

    val found: List<ImageSongUi> get() = songs.filter { it.state == ImageSongState.Found }

    /** Every song found for sure is in the library. */
    val allSaved: Boolean get() = found.isNotEmpty() && found.all { it.saved }
}

private fun listOrder(state: ImageSongState): Int = when (state) {
    ImageSongState.Found -> 0
    ImageSongState.Review -> 1
    ImageSongState.NotFound, ImageSongState.Unlooked -> 2
}

/** The bar's keys. The first is what is wanted most here, and the widest. */
internal enum class ImageKey { Play, SaveAll, ToPlaylist, PickWords, Lens, TypeWords, Reread, LookAgain, Reconnect, AddAccount, Downloading, Archive }

/**
 * What the bar offers. Songs found: listen, keep, into a playlist. None: what may find one, the likeliest first. Names
 * no account could be asked about: the way to ask. Nothing while the picture is read (a loader is there instead), but a
 * reader that still has to download takes minutes: what doesn't need it stays.
 */
internal fun imageKeys(state: InboxImageScreenState): List<ImageKey> = when {
    !state.loaded || state.gone || state.busy -> emptyList()
    state.songs.any { it.playable } -> buildList {
        add(ImageKey.Play)
        if (state.found.isNotEmpty()) {
            add(ImageKey.SaveAll)
            if (state.canAddAll) add(ImageKey.ToPlaylist)
        }
        if (state.lookupTrouble != null) add(wayOn(state.lookupTrouble))
        add(ImageKey.Archive)
    }
    state.reading == InboxImageReading.Downloading -> listOf(ImageKey.Downloading, ImageKey.Lens, ImageKey.Archive)
    state.lookupTrouble != null -> listOf(wayOn(state.lookupTrouble), ImageKey.Lens, ImageKey.Archive)
    state.reading == InboxImageReading.NotRead -> listOf(ImageKey.Reread, ImageKey.Lens, ImageKey.Archive)
    state.lines.isNotEmpty() -> listOf(ImageKey.PickWords, ImageKey.Lens, ImageKey.Archive)
    else -> listOf(ImageKey.Lens, ImageKey.TypeWords, ImageKey.Archive)
}

private fun wayOn(trouble: ImageLookupTrouble): ImageKey = when (trouble) {
    ImageLookupTrouble.NoAccount -> ImageKey.AddAccount
    ImageLookupTrouble.Reconnect -> ImageKey.Reconnect
    ImageLookupTrouble.Unreachable -> ImageKey.LookAgain
}
