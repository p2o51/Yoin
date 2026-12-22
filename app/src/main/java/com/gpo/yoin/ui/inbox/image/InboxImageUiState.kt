package com.gpo.yoin.ui.inbox.image

import androidx.compose.runtime.Immutable
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.ui.inbox.InboxImageReading

/**
 * What a name read off the picture came to (research: every one shows, none dropped quietly); [Unlooked]: not looked
 * for yet (no account could be asked).
 */
enum class ImageSongState { Found, Review, NotFound, Unlooked }

/**
 * One name read off the picture and the song it is ([title] … [coverUrl] when one was found). [candidate] the
 * words read; [lines] the picture's lines it came from (the highlight on a tap); [saved] put in the library from
 * here; [fixed] picked by hand (改).
 */
@Immutable
data class ImageSongUi(
    val key: String,
    val state: ImageSongState,
    val candidate: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val coverUrl: String?,
    val accountName: String?,
    val saved: Boolean,
    val fixed: Boolean,
    val lines: List<Int>,
) {
    val canSave: Boolean get() = state == ImageSongState.Found || state == ImageSongState.Review
}

/** Why the names couldn't be looked for: no account here, the one in use needs signing in again, or none answered. */
enum class ImageLookupTrouble { NoAccount, Reconnect, Unreachable }

/** A song 改's search turned up: in [profileId]'s account. */
@Immutable
data class ImageHitUi(
    val key: String,
    val profileId: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val coverUrl: String?,
    val accountName: String?,
    /** "Live", "Cover", "Remix": the version, when its title says. */
    val tags: List<ImageVersionTag>,
)

enum class ImageVersionTag { Live, Cover, Remix }

/** 改's search and what it found: [query] as typed; [searched] once it has run; [noAccount] nothing to search in. */
@Immutable
data class ImageSearchUi(
    val query: String = "",
    val running: Boolean = false,
    val searched: Boolean = false,
    val hits: List<ImageHitUi> = emptyList(),
    val noAccount: Boolean = false,
)

/** 选词搜索 (大爆炸): the words as tiles, those picked, and the words they join to (editable). */
@Immutable
data class BigBangUi(
    val characters: Boolean,
    val tiles: List<WordTile>,
    val picked: Set<Int>,
    val query: String,
)

/** 改: the right song for [key], picked from a search for [query]. */
@Immutable
data class ImageFixUi(
    val key: String,
    val search: ImageSearchUi,
)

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
    /** Read, nothing found or failed, cleared: the specific reason under the songs. */
    val cleared: Boolean = false,
    val failed: Boolean = false,
    val text: String? = null,
    val lines: List<OcrLine> = emptyList(),
    val songs: List<ImageSongUi> = emptyList(),
    /** The song tapped: its lines glow on the picture for a moment. */
    val highlight: String? = null,
    /** The light field's words (searched in Library search, YOI-97). */
    val query: String = "",
    val bigBang: BigBangUi? = null,
    val fix: ImageFixUi? = null,
    /** Back from Google Lens with words on the clipboard: 搜索刚复制的「…」. */
    val clipboardPrompt: String? = null,
    /** Who picked the names out of the text; null until it has been done. */
    val namesBy: NamesBy? = null,
    /** [InboxImageReading.Unreached]: why, for the way on under the names (Look again, Reconnect). */
    val lookupTrouble: ImageLookupTrouble? = null,
    /** 全部收进歌单 is getting the songs ready (looking for them in the account in use). */
    val addingAll: Boolean = false,
    /** Playlists can be picked here (the page has the Add to playlist sheet). */
    val canAddAll: Boolean = true,
    /**
     * A photo or pick kept as its one song (YOI-146, [com.gpo.yoin.ui.inbox.isSongFirst]): the song leads the page, the
     * picture a thumbnail beside it (a tap shows it whole).
     */
    val songFirst: Boolean = false,
) {
    /** The text went to the AI service set up in Settings: the page says so (reading on the device goes unsaid). */
    val textSent: Boolean get() = namesBy == NamesBy.Cloud

    /** A language model read the names: the songs lead and picking words is the way on; else picking words leads. */
    val modelRead: Boolean get() = namesBy == NamesBy.Device || namesBy == NamesBy.Cloud

    val found: List<ImageSongUi> get() = songs.filter { it.state == ImageSongState.Found }
    val review: List<ImageSongUi> get() = songs.filter { it.state == ImageSongState.Review }
    val notFound: List<ImageSongUi> get() = songs.filter { it.state == ImageSongState.NotFound }
    val unlooked: List<ImageSongUi> get() = songs.filter { it.state == ImageSongState.Unlooked }

    /** The lines under songs found: faintly underlined on the picture. */
    val matchedLines: Set<Int> get() = found.flatMapTo(HashSet()) { it.lines }
}
