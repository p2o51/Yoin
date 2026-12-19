package com.gpo.yoin.ui.navigation.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import com.gpo.yoin.MainActivity
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState

/**
 * A window over the shell (a detail page, Settings, All Memories) that still
 * answers the player's keys ([PlaybackKeyShortcuts]: Space, Ctrl+→, Ctrl+←)
 * and Search's (Ctrl+F, Ctrl+K: the shell comes forward with its Search open,
 * YOI-146), as the shell does and with the same guard: never while a text
 * field takes the keyboard ([ShellKeyDispatcher]). Every other key is the window's.
 */
abstract class PlaybackKeysActivity : ComponentActivity() {
    private val playbackKeys = ShellKeyDispatcher(
        activity = this,
        handles = { it in OverShellShortcuts },
        keepsIdleKeys = false,
    )

    private val playbackManager: PlaybackManager
        get() = (application as YoinApplication).container.playbackManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        playbackKeys.attach()
    }

    // Activity.dispatchKeyEvent is public; lint reads androidx.core's
    // ComponentActivity override, marked library-internal, as the one called.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        playbackKeys.dispatch(event, overShellKeySink()) { super.dispatchKeyEvent(it) }

    /** The player's keys, and Search: the shell's own, opened once the shell is in front (its open-in requests). */
    private fun overShellKeySink(): ShellShortcutSink {
        val playback = playbackKeySink(playbackManager)
        return ShellShortcutSink { shortcut ->
            if (shortcut == ShellShortcut.Search) {
                (application as YoinApplication).container.openInCoordinator.openSearch()
                MainActivity.bringToFrontForOpenIn(this)
                true
            } else {
                playback.perform(shortcut)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        playbackKeys.onWindowFocusChanged(hasFocus)
    }

    /** The system's shortcut list (Meta + /): the keys this window answers. */
    override fun onProvideKeyboardShortcuts(
        data: MutableList<KeyboardShortcutGroup>,
        menu: Menu?,
        deviceId: Int,
    ) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += playbackShortcutGroup(this, playbackManager.playbackState.value)
    }
}

/** The player's keys outside the shell: what the shell's own Space, Ctrl+→ and Ctrl+← do, with a song. */
fun playbackKeySink(playbackManager: PlaybackManager): ShellShortcutSink = ShellShortcutSink { shortcut ->
    val state = playbackManager.playbackState.value
    if (state.currentTrack == null) return@ShellShortcutSink false
    when (shortcut) {
        ShellShortcut.PlayPause -> if (state.playWhenReady) playbackManager.pause() else playbackManager.resume()
        ShellShortcut.Next -> playbackManager.skipNext()
        ShellShortcut.Previous -> playbackManager.skipPrevious()
        else -> return@ShellShortcutSink false
    }
    true
}

private fun playbackShortcutGroup(context: Context, playback: PlaybackState): KeyboardShortcutGroup {
    fun item(shortcut: ShellShortcut, label: Int) =
        KeyboardShortcutInfo(context.getString(label), shortcut.chord.keyCode, shortcut.chord.metaState)
    return KeyboardShortcutGroup(
        context.getString(R.string.shortcut_group_controls),
        listOf(
            item(ShellShortcut.PlayPause, if (playback.isPlaying) R.string.shortcut_pause else R.string.shortcut_play),
            item(ShellShortcut.Next, R.string.shortcut_next),
            item(ShellShortcut.Previous, R.string.shortcut_previous),
            item(ShellShortcut.Search, R.string.shortcut_search),
        ),
    )
}
