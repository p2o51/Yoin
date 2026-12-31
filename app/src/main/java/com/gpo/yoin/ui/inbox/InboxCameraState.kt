package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.Immutable
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode

/** Whether the "+" panel's viewfinder may show: Android's answer to 拍照, or that no camera could be opened. */
enum class InboxCameraAccess {
    Granted,
    Denied,

    /** "Don't ask again": only the app's settings can change it. */
    DeniedForGood,

    /** Allowed, but no camera answered (another app holds it, or a device policy turned it off). */
    Unavailable,
}

/** What the viewfinder holds on to, and what the shutter is while it does. */
@Immutable
sealed interface InboxSight {
    /** Nothing in view: the shutter takes a photo. */
    data object None : InboxSight

    /** [code] read, what it names being looked up. */
    data class Looking(val code: InboxPictureCode) : InboxSight

    /** The album or the link's song: the shutter adds it to the Inbox. */
    data class Found(val code: InboxPictureCode, val hit: InboxHitUi) : InboxSight

    /**
     * [code] read, with nothing to do about it: an album MusicBrainz doesn't know, a tide code whose song Apple Music
     * has in no country (or whose links are off in Settings). The shutter stays a shutter.
     */
    data class Seen(val code: InboxPictureCode) : InboxSight

    /** The look-up didn't go through: the shutter tries again. */
    data class Failed(val code: InboxPictureCode) : InboxSight
}

/**
 * The picture the panel holds: a photo just taken, or the one picked. Nothing of it is kept until 保存 ([saving]);
 * [hits] are the songs and albums found on it so far, [looking] while there may be more, [failed] when its words
 * couldn't be read or the names in them looked for ([unread]: which).
 */
@Immutable
class InboxShot(
    val image: InboxImages.SharedImage,
    /** What draws it: the photo's file, or the picked picture's address. */
    val model: Any?,
    val origin: InboxOrigin,
    val hits: List<InboxHitUi> = emptyList(),
    val looking: Boolean = false,
    val failed: Boolean = false,
    /** The results page is open: the photo as a print, what was found under it. */
    val page: Boolean = false,
    internal val look: InboxImages.Look? = null,
    /** Deletes the photo's file; nothing for a picked picture. */
    internal val discard: () -> Unit = {},
) {
    /** Its words went to the AI service in Settings, which picked the songs' names out of them. */
    val textSent: Boolean get() = look?.textSent == true

    /** Why its words weren't read; null when they were, and the names in them couldn't be looked for. */
    val unread: InboxImages.Unread? get() = look?.unread

    internal fun copy(
        hits: List<InboxHitUi> = this.hits,
        looking: Boolean = this.looking,
        failed: Boolean = this.failed,
        page: Boolean = this.page,
        look: InboxImages.Look? = this.look,
    ) = InboxShot(image, model, origin, hits, looking, failed, page, look, discard)
}
