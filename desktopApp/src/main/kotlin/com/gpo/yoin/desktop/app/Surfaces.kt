package com.gpo.yoin.desktop.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.gpo.yoin.desktop.data.TrackItem

/*
 * The desktop popup system's state (spec: the mac-popups prototype of 2026-12-05). One transient surface at a time —
 * a menu (with its one submenu) or a popover —, a confirm dialog, the large dialogs / ? sheet ([Overlay]), toasts and
 * the first-run tip. The shell draws them all in one layer over the window ([com.gpo.yoin.desktop.shell.PopupLayer]).
 */

/** Anchors the shell registers (Modifier.popAnchor): bar keys, the avatar, the album list. */
object Anchors {
    const val HEART = "bar.heart"
    const val QUEUE = "bar.queue"
    const val DEVICES = "bar.devices"
    const val AVATAR = "top.avatar"
    const val ALBUM_ROWS = "album.rows"
    const val ALBUM_COVER = "album.cover"

    /** A playlist page's title (Rename's popover hangs under it) and the page's ⋯ key. */
    const val PAGE_TITLE = "page.title"
    const val PAGE_MORE = "page.more"

    /** The album page's score (Rate and comment hangs under it) and the scrapbook's review piece. */
    const val ALBUM_SCORE = "album.score"
    const val ALBUM_REVIEW = "album.review"
    const val ALBUM_SCRAP_REVIEW = "album.scrap.review"

    /** Library's sort key (its menu hangs under it) and the filter row (the one-time tip rings it). */
    const val LIBRARY_SORT = "library.sort"
    const val LIBRARY_CHIPS = "library.chips"

    /** Settings' Backup and migration rows (their one-time tip rings them). */
    const val SETTINGS_BACKUP = "settings.backup"

    /** An opened Inbox picture's ⋯ key (its menu hangs under it). */
    const val INBOX_PICTURE_MORE = "inbox.picture.more"

    /** An opened Inbox picture's Add all to a playlist key (the Add to playlist popover hangs under it). */
    const val INBOX_PICTURE_ADD_ALL = "inbox.picture.addAll"

    /** Where a context menu was opened (a popover started from it hangs there). */
    const val MENU_POINT = "menu.point"

    /** The lyric tools' Find lyrics key: in the right panel, and in Focus (Find / Edit lyrics and the card hang there). */
    const val LYRICS_TOOLS_PANEL = "lyrics.tools.panel"
    const val LYRICS_TOOLS_FOCUS = "lyrics.tools.focus"
}

/**
 * A popover: picking among things while the context stays visible, anchored to the control that opened it (which
 * stays lit while it is open). [anchor] is an [Anchors] id.
 */
sealed interface Popover {
    val anchor: String

    /** Add to playlist (heart hold, ⇧⌘D): search, New playlist, Saved in / Recently updated, multi-toggle, Done. */
    data class AddToPlaylist(
        val target: PlaylistTarget,
        override val anchor: String = Anchors.HEART,
        /** Dev screenshots: a query typed and playlists toggled once the list is in. */
        val presetQuery: String = "",
        val presetToggles: List<String> = emptyList(),
    ) : Popover

    /** The queue, a tall popover on the bar's Queue key. */
    data class Queue(override val anchor: String = Anchors.QUEUE) : Popover

    /** Play on: this Mac with its volume, Spotify Connect, the AirPlay hand-off. */
    data class Devices(override val anchor: String = Anchors.DEVICES) : Popover

    /** Rename playlist (Android's RenamePlaylistDialog): a name field, Cancel / Rename. */
    data class RenamePlaylist(val playlist: com.gpo.yoin.desktop.data.LibraryItem, override val anchor: String = Anchors.PAGE_TITLE) : Popover

    /**
     * Rate and comment (Android's album rate sheet): your score on the lying rating bar and your review. [average] /
     * [ratedCount] / [trackCount] are the album's song scores, for the emblem while the album has no score of its own.
     */
    /**
     * Find lyrics (Android's lyrics search sheet): a query (the song's title and artist to start), each provider's results,
     * click one to apply it to [item] — kept for that song. Paste lyrics… opens [EditLyrics].
     */
    data class FindLyrics(val item: TrackItem, override val anchor: String = Anchors.LYRICS_TOOLS_PANEL) : Popover

    /** Edit lyrics (Android's LRC editor): [item]'s lyrics as text, pasted or fixed by hand, applied and kept for it. */
    data class EditLyrics(val item: TrackItem, override val anchor: String = Anchors.LYRICS_TOOLS_PANEL) : Popover

    /** A lyrics card of the picked lines (Android's share sheet, lyrics tab): a preview, Copy image and Save image…. */
    data class LyricsCard(val card: LyricsCardContent, override val anchor: String = Anchors.LYRICS_TOOLS_PANEL) : Popover

    data class RateAlbum(
        val album: com.gpo.yoin.desktop.data.LibraryItem,
        val average: Float? = null,
        val ratedCount: Int = 0,
        val trackCount: Int = 0,
        override val anchor: String = Anchors.ALBUM_SCORE,
        /** Dev screenshots: the review field focused at once. */
        val focusReview: Boolean = false,
    ) : Popover

    /** Share (Android's share sheet): Copy link, song.link, and the song's or album's images (shell/SharePopover.kt). */
    data class Share(val subject: com.gpo.yoin.desktop.share.ShareSubject, override val anchor: String = Anchors.MENU_POINT) : Popover
}

/**
 * What the playlist popover adds: one song ([single]: its playlists are checked, Liked Songs shows) or the songs of
 * an album / playlist, loaded when the popover opens ([load]).
 */
data class PlaylistTarget(
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
    val single: TrackItem?,
    /** A short line under the header, said by whoever opened it (an Inbox picture's Add all: songs left out). */
    val note: String? = null,
    val load: suspend () -> List<TrackItem>,
) {
    companion object {
        fun of(item: TrackItem) = PlaylistTarget(
            item.track.title,
            listOfNotNull(item.track.title, item.track.artist.ifBlank { null }).joinToString(" · "),
            item.track.coverUrl, item,
        ) { listOf(item) }
    }
}

/**
 * A desktop confirm dialog (centred, 400 wide, scrim that doesn't dismiss): before an action that is destructive and
 * can't be undone with a toast, or spans many items or devices. Focus starts on Cancel.
 */
data class ConfirmSpec(
    val title: String,
    val body: String,
    val confirm: String,
    val cancel: String,
    val icon: ImageVector? = null,
    /** The thing it acts on: cover, title, a line of facts. */
    val objectTitle: String? = null,
    val objectSubtitle: String? = null,
    val objectCover: String? = null,
    val onConfirm: () -> Unit,
)

/**
 * A toast (feedback after an action, bottom-left over the rail): [action] (Undo) keeps it 6 s, a plain one 4 s; the
 * timer pauses while hovered. [id] tells two equal messages apart.
 */
data class Snack(
    val text: String,
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
    val coverUrl: String? = null,
    val id: Long = System.nanoTime(),
    /** How long it shows; null = the usual 4 s (6 s with an action). */
    val holdMs: Long? = null,
    /** A score badge in the cover's place (D8: a rating's toast is the badge and the song's title). */
    val badge: ScoreBadge? = null,
) {
    val showMs: Long get() = holdMs ?: if (action != null) 6_000L else 4_000L
}

/** A toast's score badge: the score cookie with [score]; null draws the empty (unrated) mould. */
data class ScoreBadge(val score: Float?)

/** A first-run rich tip, anchored to what it explains (a ring on it). */
data class RichTipSpec(
    val anchor: String,
    val eyebrow: String,
    val title: String,
    val rows: List<Pair<String, String>>,
    val footer: String,
    val gotIt: String,
    /** The ring's height when the anchor is only the first row (the tip rings the first rows). */
    val ringRows: Int = 3,
    val onDismiss: () -> Unit = {},
)

/** A key the open surface may take (from AWT's dispatch, before Compose; [com.gpo.yoin.desktop.shell.handleShortcut]). */
enum class PopKey { UP, DOWN, LEFT, RIGHT, HOME, END, ENTER, CMD_ENTER, SPACE, ESCAPE, TAB, SHIFT_TAB, CHAR }

data class KeyPress(val key: PopKey, val char: Char? = null)

/** The topmost open surface's keyboard (menus, popovers, dialogs): true when it took the key. */
fun interface KeyLayer {
    fun onKey(k: KeyPress): Boolean
}

/**
 * What a lyrics card shows, frozen when it opens (Android `LyricsShareSnapshot`): the picked lines with their translations
 * (when they showed), where the pick skips part of the song, and the song.
 */
data class LyricsCardContent(
    val lines: List<String>,
    val translations: List<String?>,
    val passageStarts: Set<Int>,
    val title: String,
    val artist: String,
    val coverUrl: String?,
)
