package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.app.CrashLog
import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Windows' System Media Transport Controls for the libVLC player (YOI-80): the media flyout (volume keys / Win+A),
 * the lock screen and keyboard media keys show Yoin's song — title, artist, album, cover — and its progress, and send
 * Play, Pause, Next, Previous and seeks back ([SystemMediaControls.setListener] → [MacPlayerEvent.Remote], as
 * MPRemoteCommandCenter does on the Mac).
 *
 * From the JVM with no native code of Yoin's: [WinRt] over JNA gets `ISystemMediaTransportControlsInterop` from
 * `RoGetActivationFactory`, asks it for the main window's `SystemMediaTransportControls` (`GetForWindow`, the HWND from
 * AWT), and calls its vtable; the ButtonPressed and PlaybackPositionChangeRequested handlers are small COM objects
 * whose vtables are JNA callbacks ([ComDelegate]). The cover is a `RandomAccessStreamReference.CreateFromUri` of the
 * song's cover URL (Windows fetches it).
 *
 * The timeline (the flyout's progress bar and seeking, ISystemMediaTransportControls2): start 0, end the song's
 * length, the position, seekable from 0 to the end ([timelineAt]); given on every song, play / pause, length change
 * and seek the player reports, and every [TIMELINE_REFRESH_MS] while playing (Windows doesn't follow the position
 * by itself between updates everywhere). A seek in the flyout comes back as [RemoteCommand.SEEK]; the player's seek
 * then updates the timeline as any seek does.
 *
 * Everything runs on one thread (`yoin-smtc`, in WinRT's multithreaded apartment); calls before the window is
 * attached are kept and applied then. Any failure turns the controls off for the run and is logged once — playback
 * never depends on them; a failing timeline turns only the timeline off. Not done: shuffle / repeat buttons.
 */
class WindowsMediaControls internal constructor(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : SystemMediaControls {
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "yoin-smtc").apply { isDaemon = true }
    }

    @Volatile private var listener: ((RemoteCommand, Long) -> Unit)? = null

    // State: on [executor] only.
    private var smtc: ComPtr? = null
    private var updater: ComPtr? = null
    private var music: ComPtr? = null
    private var music2: ComPtr? = null
    private var smtc2: ComPtr? = null
    private var timelineProperties: ComPtr? = null
    private var failed = false
    private var timelineFailed = false
    private var enabled = false
    private var info: NowPlayingInfo? = null
    private var playing = false
    private var shownArtwork: String? = null

    /** The player's last position (at [positionAt], [clock] time) and the song's length, for the timeline. */
    private var positionMs = 0L
    private var positionAt = 0L
    private var durationMs: Long? = null

    /** What the system was last given (tests on Windows read it back through [describe]). */
    @Volatile var attached: Boolean = false
        private set

    /** The timeline last handed to Windows (null before the first, or with the timeline off). */
    @Volatile var shownTimeline: Timeline? = null
        private set

    override fun setListener(listener: ((RemoteCommand, Long) -> Unit)?) {
        this.listener = listener
    }

    override fun setEnabled(enabled: Boolean) = post {
        this.enabled = enabled
        applyEnabled()
    }

    override fun show(info: NowPlayingInfo) = post {
        this.info = info
        playing = info.playing
        positionMs = info.positionMs
        positionAt = clock()
        durationMs = info.durationMs
        applyDisplay()
        applyStatus()
        applyTimeline()
        applyEnabled()
    }

    override fun update(positionMs: Long, durationMs: Long?, playing: Boolean) = post {
        this.positionMs = positionMs
        this.positionAt = clock()
        this.durationMs = durationMs
        if (this.playing != playing) {
            this.playing = playing
            applyStatus()
        }
        // Play / pause, a new length or a seek (the player calls only on those): the bar follows at once.
        applyTimeline()
    }

    override fun clear() = post {
        info = null
        playing = false
        shownArtwork = null
        positionMs = 0
        durationMs = null
        updater?.let { u ->
            u.call(SLOT_UPDATER_CLEAR_ALL)
            u.call(SLOT_UPDATER_UPDATE)
        }
        applyStatus()
        applyTimeline()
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
        owner = this
        val token = Memory(8)
        WinRt.check(s.call(SLOT_ADD_BUTTON_PRESSED, buttonHandler.pointer, token), "add_ButtonPressed")
        val u = s.getObject(SLOT_GET_DISPLAY_UPDATER, "DisplayUpdater")
        WinRt.check(u.call(SLOT_UPDATER_PUT_TYPE, MEDIA_PLAYBACK_TYPE_MUSIC), "DisplayUpdater.Type")
        val m = u.getObject(SLOT_UPDATER_GET_MUSIC_PROPERTIES, "MusicProperties")
        smtc = s
        updater = u
        music = m
        music2 = m.queryInterface(IID_MUSIC_DISPLAY_PROPERTIES2)
        attached = true
        CrashLog.info("smtc", "media controls on")
        openTimeline(s)
        // What arrived before the window did.
        if (info != null) applyDisplay()
        applyStatus()
        applyTimeline()
        applyEnabled()
    }

    /** The timeline's half of SMTC (ISystemMediaTransportControls2); without it the rest still works. */
    private fun openTimeline(s: ComPtr) {
        try {
            val s2 = s.queryInterface(IID_SMTC2) ?: throw WinRtException(WinRt.E_NOINTERFACE, "ISystemMediaTransportControls2")
            val instance = WinRt.activate(CLASS_TIMELINE_PROPERTIES)
            val props = try {
                instance.queryInterface(IID_TIMELINE_PROPERTIES) ?: throw WinRtException(WinRt.E_NOINTERFACE, "ISystemMediaTransportControlsTimelineProperties")
            } finally {
                instance.release()
            }
            val token = Memory(8)
            WinRt.check(s2.call(SLOT_SMTC2_ADD_POSITION_CHANGE_REQUESTED, positionHandler.pointer, token), "add_PlaybackPositionChangeRequested")
            smtc2 = s2
            timelineProperties = props
            executor.scheduleWithFixedDelay(::refreshTimeline, TIMELINE_REFRESH_MS, TIMELINE_REFRESH_MS, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            timelineFailed = true
            CrashLog.warn("smtc", "timeline off: $t")
        }
    }

    /** Every [TIMELINE_REFRESH_MS]: the position moved on while playing. Nothing to do while paused or idle. */
    private fun refreshTimeline() {
        if (failed || timelineFailed || !playing || info == null) return
        try {
            applyTimeline()
        } catch (t: Throwable) {
            // A throw would end the schedule; applyTimeline turns itself off on failure anyway.
            CrashLog.warn("smtc", "timeline refresh failed: $t")
        }
    }

    private fun applyTimeline() {
        if (timelineFailed) return
        val s2 = smtc2 ?: return
        val props = timelineProperties ?: return
        val timeline = if (info == null) Timeline.NONE else timelineAt(positionMs, durationMs, positionAt, playing, clock())
        try {
            WinRt.check(props.call(SLOT_TIMELINE_PUT_START_TIME, ticks(timeline.startMs)), "Timeline.StartTime")
            WinRt.check(props.call(SLOT_TIMELINE_PUT_END_TIME, ticks(timeline.endMs)), "Timeline.EndTime")
            WinRt.check(props.call(SLOT_TIMELINE_PUT_MIN_SEEK_TIME, ticks(timeline.minSeekMs)), "Timeline.MinSeekTime")
            WinRt.check(props.call(SLOT_TIMELINE_PUT_MAX_SEEK_TIME, ticks(timeline.maxSeekMs)), "Timeline.MaxSeekTime")
            WinRt.check(props.call(SLOT_TIMELINE_PUT_POSITION, ticks(timeline.positionMs)), "Timeline.Position")
            WinRt.check(s2.call(SLOT_SMTC2_UPDATE_TIMELINE_PROPERTIES, props.pointer), "UpdateTimelineProperties")
            shownTimeline = timeline
        } catch (t: Throwable) {
            // The bar must not cost the title and the buttons: only the timeline goes.
            timelineFailed = true
            shownTimeline = null
            CrashLog.warn("smtc", "timeline off: $t")
        }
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
            listener?.invoke(command, 0)
        } catch (t: Throwable) {
            CrashLog.warn("smtc", "button $button failed: $t")
        }
    }

    /** A seek from the flyout's bar (the requested position in TimeSpan ticks). */
    internal fun onSeekRequested(ticks: Long) {
        try {
            listener?.invoke(RemoteCommand.SEEK, seekTargetMs(ticks))
        } catch (t: Throwable) {
            CrashLog.warn("smtc", "seek failed: $t")
        }
    }

    /**
     * A `TypedEventHandler<SystemMediaTransportControls, [args]>` as a COM object: a pointer to a vtable of JNA
     * callbacks (QueryInterface, AddRef, Release, Invoke). Static for the run — reference counts are ignored and
     * nothing is freed — so the callbacks can't be collected while Windows holds it. [onInvoke] gets the event args.
     */
    private class ComDelegate(signature: String, private val onInvoke: (args: Pointer) -> Unit) {
        private val delegateIid: UUID = WinRt.parameterizedIid(signature)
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
        private val invoke = object : Invoke {
            override fun invoke(self: Pointer?, sender: Pointer?, args: Pointer?): Int {
                try {
                    if (args != null) onInvoke(args)
                } catch (t: Throwable) {
                    CrashLog.warn("smtc", "event failed: $t")
                }
                return WinRt.S_OK
            }
        }

        private val vtable = Memory(4L * Native.POINTER_SIZE).apply {
            listOf<Callback>(qi, addRef, release, invoke).forEachIndexed { i, cb ->
                setPointer(i.toLong() * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(cb))
            }
        }

        val pointer: Memory = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, vtable) }
    }

    /** Start, end, position and the seekable range of the flyout's bar, in milliseconds. */
    data class Timeline(val startMs: Long, val endMs: Long, val positionMs: Long, val minSeekMs: Long, val maxSeekMs: Long) {
        companion object {
            /** No song, or one of unknown length: no bar. */
            val NONE = Timeline(0, 0, 0, 0, 0)
        }
    }

    companion object {
        /** The app's (one per process: SMTC is per window, and Yoin has one main window). */
        val shared: WindowsMediaControls by lazy { WindowsMediaControls() }

        /** How often the position is handed over again while playing (besides every play / pause / seek / song). */
        const val TIMELINE_REFRESH_MS = 2_000L

        /** Windows.Foundation.TimeSpan counts 100 ns ticks. */
        const val TICKS_PER_MS = 10_000L

        fun ticks(ms: Long): Long = ms * TICKS_PER_MS

        /** The flyout's requested position (ticks) as the player's seek target: whole ms, never negative. */
        fun seekTargetMs(ticks: Long): Long = (ticks / TICKS_PER_MS).coerceAtLeast(0)

        /**
         * The timeline at [nowMs] for a song of [durationMs] that was at [positionMs] at [sampledAtMs]: while playing
         * the position runs on from there, always within 0…length; the whole song is seekable. Unknown length → no bar.
         */
        fun timelineAt(positionMs: Long, durationMs: Long?, sampledAtMs: Long, playing: Boolean, nowMs: Long): Timeline {
            val end = durationMs?.takeIf { it > 0 } ?: return Timeline.NONE
            val elapsed = if (playing) (nowMs - sampledAtMs).coerceAtLeast(0) else 0
            return Timeline(startMs = 0, endMs = end, positionMs = (positionMs + elapsed).coerceIn(0, end), minSeekMs = 0, maxSeekMs = end)
        }

        /** The controls the static handlers report to (the one last opened). */
        @Volatile private var owner: WindowsMediaControls? = null

        private val buttonHandler by lazy {
            ComDelegate(BUTTON_HANDLER_SIGNATURE) { args ->
                val button = IntByReference(-1)
                if (ComPtr(args).call(SLOT_ARGS_GET_BUTTON, button) >= 0) owner?.onButton(button.value)
            }
        }

        private val positionHandler by lazy {
            ComDelegate(POSITION_HANDLER_SIGNATURE) { args ->
                val ticks = LongByReference(-1)
                if (ComPtr(args).call(SLOT_POSITION_ARGS_GET_REQUESTED_POSITION, ticks) >= 0) owner?.onSeekRequested(ticks.value)
            }
        }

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
        private const val CLASS_TIMELINE_PROPERTIES = "Windows.Media.SystemMediaTransportControlsTimelineProperties"

        const val IID_IUNKNOWN = "00000000-0000-0000-c000-000000000046"
        const val IID_IAGILEOBJECT = "94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90"
        const val IID_SMTC_INTEROP = "ddb0472d-c911-4a1f-86d9-dc3d71a95f5a"
        const val IID_SMTC = "99fa3ff4-1742-42a6-902e-087d41f965ec"
        const val IID_SMTC2 = "ea98d2f6-7f3c-4af2-a586-72889808efb1"
        const val IID_TIMELINE_PROPERTIES = "5125316a-c3a2-475b-8507-93534dc88f15"
        const val IID_POSITION_CHANGE_REQUESTED_ARGS = "b4493f88-eb28-4961-9c14-335e44f3e125"
        const val IID_BUTTON_PRESSED_ARGS = "b7f47116-a56f-4dc8-9e11-92031f4a87c2"
        const val IID_MUSIC_DISPLAY_PROPERTIES2 = "00368462-97d3-44b9-b00f-008afcefaf18"
        const val IID_URI_FACTORY = "44a9796f-723e-4fdf-a218-033e75b0c084"
        const val IID_STREAM_REFERENCE_STATICS = "857309dc-3fbf-4e7d-986f-ef3b1a07a964"

        /** TypedEventHandler<SystemMediaTransportControls, SystemMediaTransportControlsButtonPressedEventArgs>. */
        const val BUTTON_HANDLER_SIGNATURE =
            "pinterface({9de1c534-6ae1-11e0-84e1-18a905bcc53f};" +
                "rc(Windows.Media.SystemMediaTransportControls;{$IID_SMTC});" +
                "rc(Windows.Media.SystemMediaTransportControlsButtonPressedEventArgs;{$IID_BUTTON_PRESSED_ARGS}))"

        /** TypedEventHandler<SystemMediaTransportControls, PlaybackPositionChangeRequestedEventArgs>. */
        const val POSITION_HANDLER_SIGNATURE =
            "pinterface({9de1c534-6ae1-11e0-84e1-18a905bcc53f};" +
                "rc(Windows.Media.SystemMediaTransportControls;{$IID_SMTC});" +
                "rc(Windows.Media.PlaybackPositionChangeRequestedEventArgs;{$IID_POSITION_CHANGE_REQUESTED_ARGS}))"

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

        // ISystemMediaTransportControls2 (AutoRepeatMode 6–7, ShuffleEnabled 8–9, PlaybackRate 10–11 before these):
        private const val SLOT_SMTC2_UPDATE_TIMELINE_PROPERTIES = 12
        private const val SLOT_SMTC2_ADD_POSITION_CHANGE_REQUESTED = 13

        // ISystemMediaTransportControlsTimelineProperties (each a get / put pair; the puts):
        private const val SLOT_TIMELINE_PUT_START_TIME = 7
        private const val SLOT_TIMELINE_PUT_END_TIME = 9
        private const val SLOT_TIMELINE_PUT_MIN_SEEK_TIME = 11
        private const val SLOT_TIMELINE_PUT_MAX_SEEK_TIME = 13
        private const val SLOT_TIMELINE_PUT_POSITION = 15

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
        private const val SLOT_POSITION_ARGS_GET_REQUESTED_POSITION = 6
        private const val SLOT_URI_FACTORY_CREATE_URI = 6
        private const val SLOT_STREAM_REFERENCE_CREATE_FROM_URI = 7
    }
}
