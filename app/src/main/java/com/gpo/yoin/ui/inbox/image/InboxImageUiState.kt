package com.gpo.yoin.ui.inbox.image

import androidx.compose.runtime.Immutable
import com.gpo.yoin.data.inbox.image.ImagePlace
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxPlaylistAccountTab
import com.gpo.yoin.ui.inbox.InboxTextListDraft

/**
 * What a song of the picture came to in the account looked at: every one shows, none is dropped quietly. [Looking]: that
 * account is being asked now; [Unlooked]: it couldn't be asked.
 */
enum class ImageSongState { Found, Review, NotFound, Looking, Unlooked }

/**
 * One song of the picture: a name the app read, or words the listener chose ([words], as they are written there), and
 * the song it is in the account looked at ([title] … [coverUrl], when there is one). [places]: where its words stand, on
 * each picture that names it (by the picture's id). [saved]: in that account's library from here.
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
    val places: Map<String, List<ImagePlace>> = emptyMap(),
    val words: String = listOfNotNull(readTitle, readArtist).joinToString(" "),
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

/** The words of a picture that can be picked ([tiles]), and those that are ([picked]). */
@Immutable
data class ImagePicks(val tiles: List<WordTile> = emptyList(), val picked: Set<Int> = emptySet())

/**
 * Words being chosen: those of the picture in view, [tiles] ([letters]: one a character) and [picked], and of the ones
 * [beside] it; and what all that are picked make ([query], which can be typed too): a title may stand on one picture and
 * its artist on the next. [target]: the song they are put right for, with what the account turns up ([hits]); null while
 * songs are added.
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
    val beside: Map<String, ImagePicks> = emptyMap(),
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

/**
 * Something that happened to the song [key] ([words]: what it was asked for by), once ([n] tells one from the next); to
 * all of [keys] at the same time, when a text brought them.
 */
@Immutable
data class ImageBeat(val key: String, val n: Int, val words: String = "", val keys: List<String> = listOf(key))

/** What stands beside the songs: a text they came in, or a link to something that is no song. [Other]: a page Yoin doesn't know. */
enum class ImageCopiedKind { Text, Album, Artist, Playlist, Other }

/**
 * Something copied in another app that is no song (YOI-226), by its row's [id]. A text has its number of [songs]; a link its
 * [name] (the host until it is read), [artist] and cover. [saveIn]: the account an album can go into the library of.
 */
@Immutable
internal data class ImageCopiedUi(
    val id: String,
    val kind: ImageCopiedKind,
    val name: String = "",
    val artist: String? = null,
    val coverUrl: String? = null,
    val songs: Int = 0,
    val url: String? = null,
    val saveIn: String? = null,
)

/** What the page is for now: its songs, choosing words for more, putting one right, or the playlists. */
enum class ImageMode { Songs, Words, Fix, Playlists }

/** One of the page's pictures, and what was read off it. */
@Immutable
internal data class ImagePictureUi(
    val id: String,
    val filePath: String,
    val width: Int,
    val height: Int,
    val mimeType: String? = null,
    val screenshot: Boolean = false,
    val appName: String? = null,
    val reading: InboxImageReading = InboxImageReading.Done,
    val text: String? = null,
    val lines: List<OcrLine> = emptyList(),
    /** Who picked the names out of the text; null until it has been done. */
    val namesBy: NamesBy? = null,
) {
    /** Its height over its width. */
    val ratio: Float get() = if (width > 0 && height > 0) height.toFloat() / width else 1f

    /** Nothing on it to pick. */
    val wordless: Boolean get() = lines.isEmpty() && !reading.working
}

@Immutable
internal data class InboxImageScreenState(
    val loaded: Boolean = false,
    /** The entry left the Inbox (archived elsewhere, rolled off): the page says so. */
    val gone: Boolean = false,
    /** Side by side in their order (YOI-226), and the one in view. */
    val pictures: List<ImagePictureUi> = emptyList(),
    val at: Int = 0,
    /** How far they have got together ([com.gpo.yoin.ui.inbox.imageReadingOf]). */
    val reading: InboxImageReading = InboxImageReading.Reading,
    /** The songs of all of them, each once. */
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
    /** The texts and links that came back from another app, the newest first: they stand between the keys and the songs. */
    val copied: List<ImageCopiedUi> = emptyList(),
    /** One of the texts, opened to be split another way. */
    val split: InboxTextListDraft? = null,
    /** The song last put right: its row comes from where it was picked. */
    val landed: String? = null,
    /** What was last sent to the list, with ↓ or from another app: it falls into it. */
    val dropped: ImageBeat? = null,
    /** They were on it already: that one stirs. */
    val nudged: ImageBeat? = null,
    /** The songs put on it since words are chosen, still there: 完成 counts them. */
    val added: Set<String> = emptySet(),
    /** Songs that couldn't be looked for: why, for the way on. */
    val lookupTrouble: ImageLookupTrouble? = null,
    /** The account looked at takes songs into its playlists. */
    val canAddAll: Boolean = true,
) {
    /** The picture in view. */
    val picture: ImagePictureUi? get() = pictures.getOrNull(at)
    val lines: List<OcrLine> get() = picture?.lines.orEmpty()
    val text: String? get() = picture?.text

    val mode: ImageMode
        get() = when {
            words != null -> if (words.target == null) ImageMode.Words else ImageMode.Fix
            playlists != null -> ImageMode.Playlists
            else -> ImageMode.Songs
        }

    /** The text went to the AI service set up in Settings: the menu says so (reading on the device goes unsaid). */
    val textSent: Boolean get() = pictures.any { it.namesBy == NamesBy.Cloud }

    /** Being read, or its names looked for: nothing to press yet. */
    val busy: Boolean get() = reading.working

    /** One of the pictures is still being read, and there are songs of the others to go on with. */
    val more: Boolean get() = !busy && pictures.any { it.reading.working }

    /** The words read of one of them are gone, or never came. */
    val unread: Boolean get() = !busy && pictures.any { it.reading == InboxImageReading.NotRead }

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
    state.picture?.wordless == true -> ImageTool.Lens
    else -> ImageTool.Words
}
