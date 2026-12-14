package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.app.CrashLog
import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Windows' System Media Transport Controls for the libVLC player (YOI-80): the media flyout (volume keys / Win+A),
 * the lock screen and keyboard media keys show Yoin's song — title, artist, album, cover — and send Play, Pause,
 * Next and Previous back ([SystemMediaControls.setListener] → [MacPlayerEvent.Remote], as MPRemoteCommandCenter does
 * on the Mac).
 *
 * From the JVM with no native code of Yoin's: [WinRt] over JNA gets `ISystemMediaTransportControlsInterop` from
 * `RoGetActivationFactory`, asks it for the main window's `SystemMediaTransportControls` (`GetForWindow`, the HWND from
 * AWT), and calls its vtable; the ButtonPressed handler is a small COM object whose vtable is JNA callbacks. The cover
 * is a `RandomAccessStreamReference.CreateFromUri` of the song's cover URL (Windows fetches it).
 *
 * Everything runs on one thread (`yoin-smtc`, in WinRT's multithreaded apartment); calls before the window is
 * attached are kept and applied then. Any failure turns the controls off for the run and is logged once — playback
 * never depends on them. Not done: the timeline (position / seek bar in the flyout) and shuffle / repeat buttons.
 */
class WindowsMediaControls internal constructor() : SystemMediaControls {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "yoin-smtc").apply { isDaemon = true }
    }

    @Volatile private var listener: ((RemoteCommand) -> Unit)? = null

    // State: on [executor] only.
    private var smtc: ComPtr? = null
    private var updater: ComPtr? = null
    private var music: ComPtr? = null
    private var music2: ComPtr? = null
    private var failed = false
    private var enabled = false
    private var info: NowPlayingInfo? = null
    private var playing = false
    private var shownArtwork: String? = null

    /** What the system was last given (tests on Windows read it back through [describe]). */
    @Volatile var attached: Boolean = false
        private set

    override fun setListener(listener: ((RemoteCommand) -> Unit)?) {
        this.listener = listener
    }

    override fun setEnabled(enabled: Boolean) = post {
        this.enabled = enabled
        applyEnabled()
    }

    override fun show(info: NowPlayingInfo) = post {
        this.info = info
        playing = info.playing
        applyDisplay()
        applyStatus()
        applyEnabled()
    }

    override fun update(positionMs: Long, durationMs: Long?, playing: Boolean) = post {
        if (this.playing == playing) return@post
        this.playing = playing
        applyStatus()
    }

    override fun clear() = post {
        info = null
        playing = false
        shownArtwork = null
        updater?.let { u ->
            u.call(SLOT_UPDATER_CLEAR_ALL)
            u.call(SLOT_UPDATER_UPDATE)
        }
        applyStatus()
        applyEnabled()
    }

    /** Takes [window]'s HWND for the controls, now or once the window is shown. */
    fun attach(window: java.awt.Window) {
        if (window.isDisplayable) {
            attachNow(window)
            return
        }
        window.addWindowListener(
            object : java.awt.event.WindowAdapter() {
                override fun windowOpened(e: java.awt.event.WindowEvent) {
                    window.removeWindowListener(this)
                    attachNow(window)
                }
            },
        )
    }

    private fun attachNow(window: java.awt.Window) {
        val hwnd = runCatching { Native.getWindowPointer(window) }.getOrNull()
        if (hwnd == null) {
            CrashLog.warn("smtc", "no window handle: media controls off")
            return
        }
        post { if (smtc == null) open(hwnd) }
    }

    /** Debug and tests: what SMTC holds now (enabled, status, title, artist), read back from it. Blocks. */
    fun describe(timeoutMs: Long = 5_000): String? = runCatching {
        executor.submit<String?> {
            val s = smtc ?: return@submit null
            val enabled = IntByReference()
            s.call(SLOT_GET_IS_ENABLED, enabled)
            val status = IntByReference()
            s.call(SLOT_GET_PLAYBACK_STATUS, status)
            "enabled=${enabled.value and 0xFF != 0} status=${status.value} title=${music?.let { readString(it, SLOT_MUSIC_GET_TITLE) }} " +
                "artist=${music?.let { readString(it, SLOT_MUSIC_GET_ARTIST) }}"
        }.get(timeoutMs, TimeUnit.MILLISECONDS)
    }.getOrNull()

    /** Waits until what was posted before has run (tests). */
    internal fun flush(timeoutMs: Long = 5_000) {
        runCatching { executor.submit {}.get(timeoutMs, TimeUnit.MILLISECONDS) }
    }

    private fun post(block: () -> Unit) {
        executor.execute {
            if (failed) return@execute
            try {
                block()
            } catch (t: Throwable) {
                failed = true
                CrashLog.warn("smtc", "media controls off: $t")
            }
        }
    }

    // ------------------------------------------------------------------ WinRT

    private fun open(hwnd: Pointer) {
        val init = WinRt.combase.RoInitialize(WinRt.RO_INIT_MULTITHREADED)
        // S_FALSE (already) is fine; RPC_E_CHANGED_MODE means the thread is an STA, which works too.
        if (init < 0 && init != RPC_E_CHANGED_MODE) WinRt.check(init, "RoInitialize")
        val interop = WinRt.factory(CLASS_SMTC, IID_SMTC_INTEROP)
        val out = com.sun.jna.ptr.PointerByReference()
        try {
            WinRt.check(interop.call(SLOT_INTEROP_GET_FOR_WINDOW, hwnd, WinRt.guid(IID_SMTC), out), "GetForWindow")
        } finally {
            interop.release()
        }
        val s = ComPtr(out.value)
        WinRt.check(s.call(SLOT_PUT_IS_PLAY_ENABLED, TRUE), "IsPlayEnabled")
        WinRt.check(s.call(SLOT_PUT_IS_PAUSE_ENABLED, TRUE), "IsPauseEnabled")
        WinRt.check(s.call(SLOT_PUT_IS_NEXT_ENABLED, TRUE), "IsNextEnabled")
        WinRt.check(s.call(SLOT_PUT_IS_PREVIOUS_ENABLED, TRUE), "IsPreviousEnabled")
        ButtonHandler.owner = this
        val token = Memory(8)
        WinRt.check(s.call(SLOT_ADD_BUTTON_PRESSED, ButtonHandler.pointer, token), "add_ButtonPressed")
        val u = s.getObject(SLOT_GET_DISPLAY_UPDATER, "DisplayUpdater")
        WinRt.check(u.call(SLOT_UPDATER_PUT_TYPE, MEDIA_PLAYBACK_TYPE_MUSIC), "DisplayUpdater.Type")
        val m = u.getObject(SLOT_UPDATER_GET_MUSIC_PROPERTIES, "MusicProperties")
        smtc = s
        updater = u
        music = m
        music2 = m.queryInterface(IID_MUSIC_DISPLAY_PROPERTIES2)
        attached = true
        CrashLog.info("smtc", "media controls on")
        // What arrived before the window did.
        if (info != null) applyDisplay()
        applyStatus()
        applyEnabled()
    }

    private fun applyEnabled() {
        val s = smtc ?: return
        WinRt.check(s.call(SLOT_PUT_IS_ENABLED, if (enabled && info != null) TRUE else FALSE), "IsEnabled")
    }

    private fun applyStatus() {
        val s = smtc ?: return
        val status = when {
            info == null -> STATUS_CLOSED
            playing -> STATUS_PLAYING
            else -> STATUS_PAUSED
        }
        WinRt.check(s.call(SLOT_PUT_PLAYBACK_STATUS, status), "PlaybackStatus")
    }

    private fun applyDisplay() {
        val u = updater ?: return
        val m = music ?: return
        val i = info ?: return
        WinRt.check(u.call(SLOT_UPDATER_PUT_TYPE, MEDIA_PLAYBACK_TYPE_MUSIC), "DisplayUpdater.Type")
        putString(m, SLOT_MUSIC_PUT_TITLE, i.title)
        putString(m, SLOT_MUSIC_PUT_ARTIST, i.artist)
        putString(m, SLOT_MUSIC_PUT_ALBUM_ARTIST, i.artist)
        music2?.let { putString(it, SLOT_MUSIC2_PUT_ALBUM_TITLE, i.album.orEmpty()) }
        val art = artworkUri(i.artworkUrl)
        if (art != shownArtwork) {
            // A cover Windows can't open must not cost the title: logged, and the song shows without it.
            runCatching { setThumbnail(u, art) }.onFailure { CrashLog.warn("smtc", "cover not shown: $it") }
            shownArtwork = art
        }
        WinRt.check(u.call(SLOT_UPDATER_UPDATE), "DisplayUpdater.Update")
    }

    private fun setThumbnail(u: ComPtr, uri: String?) {
        if (uri == null) {
            u.call(SLOT_UPDATER_PUT_THUMBNAIL, null as Pointer?)
            return
        }
        val uriFactory = WinRt.factory(CLASS_URI, IID_URI_FACTORY)
        val streams = WinRt.factory(CLASS_STREAM_REFERENCE, IID_STREAM_REFERENCE_STATICS)
        try {
            val winUri = WinRt.withString(uri) { h ->
                val out = com.sun.jna.ptr.PointerByReference()
                WinRt.check(uriFactory.call(SLOT_URI_FACTORY_CREATE_URI, h, out), "Uri")
                ComPtr(out.value)
            }
            try {
                val ref = com.sun.jna.ptr.PointerByReference()
                WinRt.check(streams.call(SLOT_STREAM_REFERENCE_CREATE_FROM_URI, winUri.pointer, ref), "RandomAccessStreamReference.CreateFromUri")
                val streamRef = ComPtr(ref.value)
                try {
                    WinRt.check(u.call(SLOT_UPDATER_PUT_THUMBNAIL, streamRef.pointer), "DisplayUpdater.Thumbnail")
                } finally {
                    streamRef.release()
                }
            } finally {
                winUri.release()
            }
        } finally {
            uriFactory.release()
            streams.release()
        }
    }

    private fun putString(target: ComPtr, slot: Int, value: String) {
        WinRt.withString(value) { h -> WinRt.check(target.call(slot, h), "put string ($slot)") }
    }

    private fun readString(target: ComPtr, slot: Int): String? {
        val out = com.sun.jna.ptr.PointerByReference()
        if (target.call(slot, out) < 0) return null
        val h = out.value ?: return ""
        return try {
            val len = IntByReference()
            val buf = WinRt.combaseBuffer(h, len)
            buf?.getCharArray(0, len.value)?.concatToString()
        } finally {
            WinRt.deleteString(h)
        }
    }

    internal fun onButton(button: Int) {
        val command = commandFor(button) ?: return
        try {
            listener?.invoke(command)
        } catch (t: Throwable) {
            CrashLog.warn("smtc", "button $button failed: $t")
        }
    }

    /**
     * The ButtonPressed handler (`TypedEventHandler<SystemMediaTransportControls, …ButtonPressedEventArgs>`) as a COM
     * object: a pointer to a vtable of JNA callbacks (QueryInterface, AddRef, Release, Invoke). Static for the run —
     * reference counts are ignored and nothing is freed — so the callbacks can't be collected while Windows holds it.
     */
    private object ButtonHandler {
        @Volatile var owner: WindowsMediaControls? = null

        private val delegateIid: UUID = WinRt.parameterizedIid(BUTTON_HANDLER_SIGNATURE)
        private val iUnknown = UUID.fromString(IID_IUNKNOWN)
        private val iAgile = UUID.fromString(IID_IAGILEOBJECT)

        @Suppress("unused")
        interface QueryInterface : Callback {
            fun invoke(self: Pointer?, riid: Pointer?, out: Pointer?): Int
        }

        @Suppress("unused")
        interface RefCount : Callback {
            fun invoke(self: Pointer?): Int
        }

        @Suppress("unused")
        interface Invoke : Callback {
            fun invoke(self: Pointer?, sender: Pointer?, args: Pointer?): Int
        }

        private val qi = object : QueryInterface {
            override fun invoke(self: Pointer?, riid: Pointer?, out: Pointer?): Int {
                if (out == null) return E_POINTER
                return if (WinRt.isGuid(riid, delegateIid) || WinRt.isGuid(riid, iUnknown) || WinRt.isGuid(riid, iAgile)) {
                    out.setPointer(0, self)
                    WinRt.S_OK
                } else {
                    out.setPointer(0, null)
                    WinRt.E_NOINTERFACE
                }
            }
        }
        private val addRef = object : RefCount {
            override fun invoke(self: Pointer?): Int = 2
        }
        private val release = object : RefCount {
            override fun invoke(self: Pointer?): Int = 1
        }
        private val onInvoke = object : Invoke {
            override fun invoke(self: Pointer?, sender: Pointer?, args: Pointer?): Int {
                try {
                    if (args != null) {
                        val button = IntByReference(-1)
                        if (ComPtr(args).call(SLOT_ARGS_GET_BUTTON, button) >= 0) owner?.onButton(button.value)
                    }
                } catch (t: Throwable) {
                    CrashLog.warn("smtc", "button event failed: $t")
                }
                return WinRt.S_OK
            }
        }

        private val vtable = Memory(4L * Native.POINTER_SIZE).apply {
            listOf<Callback>(qi, addRef, release, onInvoke).forEachIndexed { i, cb ->
                setPointer(i.toLong() * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(cb))
            }
        }

        val pointer: Memory = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, vtable) }
    }

    companion object {
        /** The app's (one per process: SMTC is per window, and Yoin has one main window). */
        val shared: WindowsMediaControls by lazy { WindowsMediaControls() }

        /** SystemMediaTransportControlsButton → the player's command; Stop pauses (Yoin has no stop), the rest are ignored. */
        fun commandFor(button: Int): RemoteCommand? = when (button) {
            BUTTON_PLAY -> RemoteCommand.PLAY
            BUTTON_PAUSE, BUTTON_STOP -> RemoteCommand.PAUSE
            BUTTON_NEXT -> RemoteCommand.NEXT
            BUTTON_PREVIOUS -> RemoteCommand.PREVIOUS
            else -> null
        }

        /** The cover as Windows will fetch it: Apple Music's {w}x{h} template filled in, a file path as a file: URI. */
        fun artworkUri(raw: String?): String? {
            val url = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val filled = url.replace("{w}", "600").replace("{h}", "600")
            return when {
                filled.startsWith("http://", ignoreCase = true) || filled.startsWith("https://", ignoreCase = true) -> filled
                filled.startsWith("file:", ignoreCase = true) -> filled
                else -> runCatching { java.io.File(filled).takeIf { it.isAbsolute }?.toURI()?.toString() }.getOrNull()
            }
        }

        // windows.media.idl: SystemMediaTransportControlsButton, MediaPlaybackStatus, MediaPlaybackType.
        const val BUTTON_PLAY = 0
        const val BUTTON_PAUSE = 1
        const val BUTTON_STOP = 2
        const val BUTTON_NEXT = 6
        const val BUTTON_PREVIOUS = 7
        const val STATUS_CLOSED = 0
        const val STATUS_PLAYING = 3
        const val STATUS_PAUSED = 4
        private const val MEDIA_PLAYBACK_TYPE_MUSIC = 1

        private const val TRUE: Byte = 1
        private const val FALSE: Byte = 0
        private const val RPC_E_CHANGED_MODE = 0x80010106.toInt()
        private const val E_POINTER = 0x80004003.toInt()

        private const val CLASS_SMTC = "Windows.Media.SystemMediaTransportControls"
        private const val CLASS_URI = "Windows.Foundation.Uri"
        private const val CLASS_STREAM_REFERENCE = "Windows.Storage.Streams.RandomAccessStreamReference"

        const val IID_IUNKNOWN = "00000000-0000-0000-c000-000000000046"
        const val IID_IAGILEOBJECT = "94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90"
        const val IID_SMTC_INTEROP = "ddb0472d-c911-4a1f-86d9-dc3d71a95f5a"
        const val IID_SMTC = "99fa3ff4-1742-42a6-902e-087d41f965ec"
        const val IID_BUTTON_PRESSED_ARGS = "b7f47116-a56f-4dc8-9e11-92031f4a87c2"
        const val IID_MUSIC_DISPLAY_PROPERTIES2 = "00368462-97d3-44b9-b00f-008afcefaf18"
        const val IID_URI_FACTORY = "44a9796f-723e-4fdf-a218-033e75b0c084"
        const val IID_STREAM_REFERENCE_STATICS = "857309dc-3fbf-4e7d-986f-ef3b1a07a964"

        /** TypedEventHandler<SystemMediaTransportControls, SystemMediaTransportControlsButtonPressedEventArgs>. */
        const val BUTTON_HANDLER_SIGNATURE =
            "pinterface({9de1c534-6ae1-11e0-84e1-18a905bcc53f};" +
                "rc(Windows.Media.SystemMediaTransportControls;{$IID_SMTC});" +
                "rc(Windows.Media.SystemMediaTransportControlsButtonPressedEventArgs;{$IID_BUTTON_PRESSED_ARGS}))"

        // Vtable slots (IInspectable's first method is 6). ISystemMediaTransportControlsInterop:
        private const val SLOT_INTEROP_GET_FOR_WINDOW = 6

        // ISystemMediaTransportControls:
        private const val SLOT_GET_PLAYBACK_STATUS = 6
        private const val SLOT_PUT_PLAYBACK_STATUS = 7
        private const val SLOT_GET_DISPLAY_UPDATER = 8
        private const val SLOT_GET_IS_ENABLED = 10
        private const val SLOT_PUT_IS_ENABLED = 11
        private const val SLOT_PUT_IS_PLAY_ENABLED = 13
        private const val SLOT_PUT_IS_PAUSE_ENABLED = 17
        private const val SLOT_PUT_IS_PREVIOUS_ENABLED = 25
        private const val SLOT_PUT_IS_NEXT_ENABLED = 27
        private const val SLOT_ADD_BUTTON_PRESSED = 32

        // ISystemMediaTransportControlsDisplayUpdater:
        private const val SLOT_UPDATER_PUT_TYPE = 7
        private const val SLOT_UPDATER_PUT_THUMBNAIL = 11
        private const val SLOT_UPDATER_GET_MUSIC_PROPERTIES = 12
        private const val SLOT_UPDATER_CLEAR_ALL = 16
        private const val SLOT_UPDATER_UPDATE = 17

        // IMusicDisplayProperties, IMusicDisplayProperties2:
        private const val SLOT_MUSIC_GET_TITLE = 6
        private const val SLOT_MUSIC_PUT_TITLE = 7
        private const val SLOT_MUSIC_PUT_ALBUM_ARTIST = 9
        private const val SLOT_MUSIC_GET_ARTIST = 10
        private const val SLOT_MUSIC_PUT_ARTIST = 11
        private const val SLOT_MUSIC2_PUT_ALBUM_TITLE = 7

        // ISystemMediaTransportControlsButtonPressedEventArgs, IUriRuntimeClassFactory, IRandomAccessStreamReferenceStatics:
        private const val SLOT_ARGS_GET_BUTTON = 6
        private const val SLOT_URI_FACTORY_CREATE_URI = 6
        private const val SLOT_STREAM_REFERENCE_CREATE_FROM_URI = 7
    }
}
