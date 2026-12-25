package com.gpo.yoin.desktop.notes

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.data.TrackItem

/** What a note is written on: the song, its service's account at that time, and the second. */
class NotePin(val item: TrackItem, val accountId: String?, val atMs: Long) {
    fun sameSong(other: NotePin): Boolean = item.key == other.item.key && accountId == other.accountId
}

/**
 * The Note panel's one new note (Android `NoteDraftState`), kept by the app so its words survive a song change, a tab
 * change, the panel closing and playback stopping. The first word binds it to the song and second then playing ([pin]);
 * it is filed there whatever plays when it's sent. Without words it follows the playing song.
 */
@Stable
class NoteDraft {
    val field = NoteFieldState("")

    var pin by mutableStateOf<NotePin?>(null)
        private set

    private val started: Boolean get() = this.field.text.isNotEmpty()

    /** The first word: [here], unless ⌘N already gave the second. */
    fun start(here: NotePin) {
        if (pin == null) pin = here
    }

    /** ⌘N: [here]. Words already written on another song stay on that song, at their own second. */
    fun request(here: NotePin) {
        if (!started || pin?.sameSong(here) != false) pin = here
    }

    /** No words and another song playing: a second given on the last song is no use. */
    fun follow(item: TrackItem) {
        if (!started && pin?.item?.key != item.key) pin = null
    }

    fun clear() {
        field.setText("")
        pin = null
    }
}

/** A saved note's words while its card is open or left unsaved; [saved] is the text it was opened with. */
@Stable
class NoteEditDraft(val saved: String) {
    val field = NoteFieldState(saved)

    val changed: Boolean get() = this.field.text != saved

    /** The card takes the focus when it's opened, not when it comes back with its song. */
    var takeFocus = true

    /** These words over [now], the saved text with its to-do on [line] ticked or unticked; the same line here follows. */
    fun ticked(line: Int, now: String): NoteEditDraft {
        val was = saved.lines().getOrNull(line)
        val mine = field.text.lines()
        val at = if (mine.getOrNull(line) == was) line else mine.indexOf(was)
        val words = now.lines().getOrNull(line)?.takeIf { at >= 0 }
        return NoteEditDraft(now).also { next ->
            next.field.setText(if (words == null) field.text else mine.toMutableList().apply { set(at, words) }.joinToString("\n"))
            next.takeFocus = takeFocus
        }
    }
}
