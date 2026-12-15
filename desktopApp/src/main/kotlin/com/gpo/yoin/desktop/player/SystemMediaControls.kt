package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.DesktopOs

/**
 * The system's Now Playing entry and media keys, for the libVLC player ([VlcPlayerNative]): what the Mac's
 * NowPlaying.swift (MPNowPlayingInfoCenter / MPRemoteCommandCenter) does inside libYoinMacPlayer. On Windows it is
 * [WindowsMediaControls] (System Media Transport Controls: the media flyout, the lock screen, keyboard media keys);
 * elsewhere [NoSystemMediaControls]. Commands come back through the listener as [RemoteCommand]s, which the player
 * turns into [MacPlayerEvent.Remote] as the Mac's do.
 */
interface SystemMediaControls {
    /**
     * Play / Pause / Next / Previous from the system, and seeks ([RemoteCommand.SEEK] with the position in ms; 0 for
     * the others). Any thread.
     */
    fun setListener(listener: ((command: RemoteCommand, positionMs: Long) -> Unit)?)

    /** The player is up (true) or released (false): the system shows Yoin's entry only while enabled and playing something. */
    fun setEnabled(enabled: Boolean)

    /** A new song: title, artist, album and cover, and whether it plays. */
    fun show(info: NowPlayingInfo)

    /** The same song changed: played / paused, got its length, or jumped (a seek); with where it is now. */
    fun update(positionMs: Long, durationMs: Long?, playing: Boolean)

    /** Nothing plays any more: the entry goes. */
    fun clear()

    companion object {
        /** This OS's: SMTC on Windows (once the main window is attached), nothing elsewhere. */
        val forThisOs: SystemMediaControls by lazy { if (DesktopOs.isWindows) WindowsMediaControls.shared else NoSystemMediaControls }

        /**
         * SMTC belongs to a window: Main.kt hands over the main window when it exists. A no-op off Windows (and if the
         * Windows controls never loaded).
         */
        fun attachWindow(window: java.awt.Window) {
            if (DesktopOs.isWindows) runCatching { WindowsMediaControls.shared.attach(window) }
        }
    }
}

/** No system controls (the Mac's are in the Swift player; Linux has none yet). */
object NoSystemMediaControls : SystemMediaControls {
    override fun setListener(listener: ((command: RemoteCommand, positionMs: Long) -> Unit)?) {}
    override fun setEnabled(enabled: Boolean) {}
    override fun show(info: NowPlayingInfo) {}
    override fun update(positionMs: Long, durationMs: Long?, playing: Boolean) {}
    override fun clear() {}
}
