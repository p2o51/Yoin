package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInAccountChoice
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.component.SwipePillStates
import com.gpo.yoin.ui.component.rememberSwipePillStates
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.openin.OpenInCard
import com.gpo.yoin.ui.openin.OpenInCardInbox
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the Inbox as shipped in Library (not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * the real Library page with the Inbox chip on, over fixed rows. On a phone (412dp) light and dark, in Chinese:
 * the list with an entry opened, its end (the footnote), the full Inbox (the oldest dissolving, the red mark), the
 * capacity page, the empty Inbox, the "+" sheet (ways in, the paste field after a clipboard with no link, a pasted
 * link kept, a scanned barcode (and MusicBrainz not reached), 听歌识曲's microphone rationale, listening, identifying, the song found and nothing
 * found) and the Open in Yoin
 * card with 加入收件箱 and after it; on a tablet in portrait (800dp) and landscape (1280dp); and the full pair in
 * English. Files: `<YOIN_RENDER_OUT>/inbox-<frame>-<theme>-<screen>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var screen by mutableStateOf(Screen.List)

    enum class Screen { List, ListEnd, Full, Capacity, Empty, Sheet, SheetTyped, SheetTextReading, SheetTextFound, SheetTextNone, SheetTextFailed, SheetPicture, SheetPasteField, SheetPasted, SheetBarcode, SheetBarcodeFailed, Card, CardAdded, SwipeArchivePull, SwipeArchiveArmed, SwipeAddArmed, Archived, ArchiveNote, CapacityDebug, SheetIdentify, RecognizeRationale, RecognizeListening, RecognizeQuiet, RecognizeGatherEarly, RecognizeGatherLate, RecognizeFound, RecognizeNoMatch }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915, Screen.entries)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915, Screen.entries)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280, TabletScreens)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet", "dark", 800, 1280, TabletScreens)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscapeLight() = render("tablet-land", "light", 1280, 800, listOf(Screen.List, Screen.Full, Screen.SheetIdentify, Screen.Capacity))

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneEnglishDark() = render("phone-en", "dark", 412, 915, listOf(Screen.SheetIdentify, Screen.SheetPasteField, Screen.SheetPasted))

    @Config(qualifiers = "en-rUS-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletEnglishLight() = render("tablet-en", "light", 800, 1280, listOf(Screen.SheetIdentify, Screen.SheetPasteField, Screen.SheetPasted))

    @Config(qualifiers = "en-rUS-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletEnglishDark() = render("tablet-en", "dark", 800, 1280, listOf(Screen.SheetIdentify, Screen.SheetPasteField, Screen.SheetPasted))

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneEnglishLight() = render("phone-en", "light", 412, 915, listOf(Screen.List, Screen.Full, Screen.Capacity, Screen.Sheet, Screen.SheetPasteField, Screen.SheetPasted, Screen.SwipeArchiveArmed, Screen.Archived, Screen.ArchiveNote, Screen.SheetIdentify, Screen.RecognizeRationale, Screen.RecognizeListening, Screen.RecognizeFound, Screen.RecognizeNoMatch))

    private fun render(frame: String, theme: String, width: Int, height: Int, screens: List<Screen>) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        InboxInspection.still = true
        val covers = File(context.cacheDir, "inbox-render-covers").apply { mkdirs() }
        val cover: (String, Int) -> String = { name, seed -> coverFile(covers, name, seed) }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    key(screen) { Content(screen, cover) }
                }
            }
        }
        for (shown in screens) {
            screen = shown
            settle()
            capture(dir, "inbox-$frame-$theme-${shown.name.lowercase()}")
        }
    }

    @Composable
    private fun Content(shown: Screen, cover: (String, Int) -> String) {
        when (shown) {
            Screen.Capacity, Screen.CapacityDebug -> InboxCapacityPage(
                oldest = fullRows(cover).last(),
                limit = 10,
                onBack = {},
                modifier = Modifier.fillMaxSize(),
                debugUnlimited = if (shown == Screen.CapacityDebug) true else null,
            )
            Screen.Card, Screen.CardAdded -> Library(InboxUiState(rows(cover), loaded = true), cover, overlay = {
                Box(Modifier.fillMaxSize().padding(bottom = 96.dp)) {
                    OpenInCard(
                        prompt = prompt(cover("al0", 3)),
                        onAccept = {},
                        onDismiss = {},
                        currentProvider = MediaId.PROVIDER_SPOTIFY,
                        inbox = OpenInCardInbox(
                            added = if (shown == Screen.CardAdded) {
                                com.gpo.yoin.data.inbox.OpenInInbox.Added(1, "Ajala", "Ezra Collective", fakeResult)
                            } else {
                                null
                            },
                            canAdd = { true },
                            onAdd = { _, _ -> },
                            onUndo = {},
                        ),
                    )
                }
            })
            else -> {
                val state = when (shown) {
                    Screen.Empty -> InboxUiState(emptyList(), loaded = true)
                    Screen.Full -> InboxUiState(fullRows(cover), loaded = true)
                    // The unlimited Inbox: no cap, no footnote, its archive folded open at the end.
                    Screen.Archived -> InboxUiState(
                        rows(cover).take(4),
                        limit = null,
                        loaded = true,
                        archived = fullRows(cover).drop(7).map { it.copy(accounts = emptyList()) } +
                            rows(cover).drop(5).map { it.copy(accounts = emptyList()) },
                    )
                    Screen.ArchiveNote -> InboxUiState(rows(cover).drop(1), loaded = true, archiveNote = true)
                    else -> InboxUiState(rows(cover), loaded = true)
                }
                val grid = remember { LazyStaggeredGridState() }
                if (shown == Screen.Full || shown == Screen.ListEnd || shown == Screen.Archived) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { grid.scrollToItem(state.rows.size + 4) }
                }
                val swipes = rememberSwipePillStates()
                val pull = when (shown) {
                    Screen.SwipeArchivePull -> 0.25f
                    Screen.SwipeArchiveArmed -> 0.6f
                    Screen.SwipeAddArmed -> -0.6f
                    else -> null
                }
                if (pull != null) {
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        val swipe = swipes["e3"]
                        androidx.compose.runtime.snapshotFlow { swipe.widthPx > 1f }.first { it }
                        swipe.offset.snapTo(swipe.widthPx * pull)
                    }
                }
                Library(
                    state = state,
                    cover = cover,
                    grid = grid,
                    swipes = swipes,
                    expanded = if (shown == Screen.List) "e2" else null,
                    archiveOpen = shown == Screen.Archived,
                    overlay = when (shown) {
                        Screen.Sheet -> { { Sheet(InboxSheetState(open = true)) } }
                        Screen.SheetPasteField -> { { Sheet(InboxSheetState(open = true, canRecognize = true, pasteField = true, pasteProblem = InboxPasteProblem.ClipboardEmpty)) } }
                        Screen.SheetTyped -> { { Sheet(InboxSheetState(open = true, canRecognize = true), initialText = "米津玄師 さよーならまたいつか") } }
                        Screen.SheetTextReading -> { { Sheet(textSheet(InboxTextState.Reading(TYPED))) } }
                        Screen.SheetTextFound -> { { Sheet(textSheet(InboxTextState.Found(TYPED, textHits(cover)))) } }
                        Screen.SheetTextNone -> { { Sheet(textSheet(InboxTextState.None("周末的歌"))) } }
                        Screen.SheetTextFailed -> { { Sheet(textSheet(InboxTextState.Failed(TYPED))) } }
                        Screen.SheetPicture -> { { Sheet(InboxSheetState(open = true, canRecognize = true, mode = InboxSheetMode.Picture)) } }
                        Screen.SheetPasted -> { { Sheet(pastedSheet(cover)) } }
                        Screen.SheetBarcode -> { { Sheet(barcodeSheet(cover)) } }
                        Screen.SheetBarcodeFailed -> { { Sheet(barcodeSheet(cover).copy(barcode = InboxBarcodeState.Failed("0880882472926"), barcodeOrigin = InboxOrigin.Picked)) } }
                        Screen.SheetIdentify -> { { Sheet(InboxSheetState(open = true, canRecognize = true)) } }
                        Screen.RecognizeRationale -> { { Sheet(recognizeSheet(InboxRecognizeState.Rationale)) } }
                        Screen.RecognizeListening -> { { RecognizeSheet(recognizeSheet(InboxRecognizeState.Listening), level = .45f) } }
                        Screen.RecognizeQuiet -> { { RecognizeSheet(recognizeSheet(InboxRecognizeState.Listening).copy(quietHint = true), level = .01f) } }
                        Screen.RecognizeGatherEarly -> { { RecognizeSheet(recognizeSheet(foundState(cover)), gather = .42f, emerge = .25f, mark = .35f) } }
                        Screen.RecognizeGatherLate -> { { RecognizeSheet(recognizeSheet(foundState(cover)), gather = .74f, emerge = .6f, mark = 0f) } }
                        Screen.RecognizeFound -> { { RecognizeSheet(recognizeSheet(foundState(cover))) } }
                        Screen.RecognizeNoMatch -> { { RecognizeSheet(recognizeSheet(InboxRecognizeState.NoMatch)) } }
                        else -> null
                    },
                )
            }
        }
    }

    @Composable
    private fun Library(
        state: InboxUiState,
        cover: (String, Int) -> String,
        grid: LazyStaggeredGridState = remember { LazyStaggeredGridState() },
        swipes: SwipePillStates = rememberSwipePillStates(),
        expanded: String? = null,
        archiveOpen: Boolean = false,
        overlay: (@Composable () -> Unit)? = null,
    ) {
        Box(Modifier.fillMaxSize()) {
            LibraryContent(
                uiState = LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = emptyList(),
                    albums = listOf(Album(MediaId.spotify("a"), "Blue Rev", "Alvvays", null, CoverRef.Url(cover("al9", 12)), 14, null, 2022, null)),
                    songs = emptyList(),
                    playlists = emptyList(),
                    favorites = null,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
                    availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                ),
                onTabSelected = {},
                onSearchQueryChanged = {},
                onClearSearch = {},
                onNavigateToSettings = {},
                onArtistClick = {},
                onAlbumClick = {},
                onPlaylistClick = {},
                onSongClick = {},
                onRetry = {},
                coverArtUrlBuilder = null,
                inbox = LibraryInboxSlot(
                    chip = LibraryInboxChip(selected = true, full = state.full, onSelectedChange = {}, onFullClick = {}),
                ) { modifier ->
                    InboxPane(
                        state = state,
                        onAddToLibrary = { _, _ -> },
                        onResearch = { _, _ -> },
                        onAddClick = {},
                        onCapacityClick = {},
                        modifier = modifier,
                        now = NOW,
                        gridState = grid,
                        swipeStates = swipes,
                        initiallyExpanded = expanded,
                        initiallyArchiveOpen = archiveOpen,
                    )
                },
            )
            overlay?.invoke()
        }
    }

    /** The ModalBottomSheet's look, drawn in place (a dialog window can't be captured with the page). */
    @Composable
    private fun Sheet(state: InboxSheetState, initialText: String = "") {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth(),
            ) {
                Box(Modifier.padding(top = 36.dp, bottom = 24.dp)) {
                    InboxAddSheetContent(
                        state,
                        onPaste = {},
                        onPasteText = {},
                        onAdd = {},
                        onModeChange = {},
                        autoFocus = false,
                        onTakePhoto = {},
                        onPickImages = {},
                        onPickAudio = {},
                        initialText = initialText,
                    )
                }
            }
        }
    }

    /**
     * The recognizing sheet as it draws in the app (its tint, the field over all of it, the stage), frozen: the final
     * state of [state] (reduced motion's snap), or a moment of the found cover gathering ([gather], [emerge], [mark]).
     */
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Composable
    private fun RecognizeSheet(state: InboxSheetState, level: Float? = null, gather: Float? = null, emerge: Float? = null, mark: Float? = null) {
        val visuals = rememberRecognizeVisuals()
        val hit = (state.recognize as? InboxRecognizeState.Found)?.hit
        DriveRecognizeVisuals(visuals, state.recognize, kotlinx.coroutines.flow.flowOf(level), hit?.coverUrl, reduced = true)
        androidx.compose.runtime.LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(100)
            visuals.time = 1.1f
            visuals.breath.snapTo(if (state.recognize == InboxRecognizeState.Listening) 1f else 0f)
            level?.let { visuals.haloLevel.snapTo(it); visuals.barLevel.snapTo(it) }
            gather?.let { visuals.gather.snapTo(it) }
            emerge?.let { visuals.emerge.snapTo(it) }
            mark?.let { visuals.mark.snapTo(it) }
        }
        val cover = Color(0xFF6E3A3C)
        val found = if (hit != null) 1f else 0f
        val sheetColor = recognizeSheetColor(MaterialTheme.colorScheme.surfaceContainerLow, 1f, cover, found)
        val colors = recognizeColors(sheetColor, cover, found)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = sheetColor,
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth(),
            ) {
                // As in the app: the handle and the navigation bar's strip (24dp here) inside the field.
                InboxAddSheetContent(
                    state,
                    onPaste = {},
                    onPasteText = {},
                    onAdd = {},
                    onModeChange = {},
                    autoFocus = false,
                    visuals = visuals,
                    colors = { colors },
                    contentModifier = Modifier.padding(bottom = 24.dp),
                    dragHandle = {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.BottomSheetDefaults.DragHandle()
                        }
                    },
                )
            }
        }
    }

    private fun settle() {
        repeat(10) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    private fun capture(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val fakeResult by lazy {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            com.gpo.yoin.data.local.YoinDatabase::class.java,
        ).allowMainThreadQueries().build()
        runBlocking {
            com.gpo.yoin.data.inbox.InboxRepository(db).add(
                InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Link),
            )
        }.also { db.close() }
    }

    internal companion object {
        val TabletScreens = listOf(Screen.List, Screen.Full, Screen.Capacity, Screen.Empty, Screen.Sheet, Screen.SheetIdentify, Screen.SheetTyped, Screen.SheetTextFound, Screen.SheetPasteField, Screen.SheetPasted, Screen.Archived, Screen.SwipeArchiveArmed, Screen.RecognizeListening, Screen.RecognizeFound)
        const val NOW = 1_764_806_400_000L
        const val MIN = 60_000L

        fun coverFile(dir: File, name: String, seed: Int): String {
            val file = File(dir, "$name.png")
            if (!file.exists()) {
                val size = 300
                val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val hue = (seed * 47f) % 360f
                val a = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
                val b = android.graphics.Color.HSVToColor(floatArrayOf((hue + 50f) % 360f, 0.7f, 0.45f))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), a, b, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
                val c = android.graphics.Color.HSVToColor(floatArrayOf((hue + 180f) % 360f, 0.35f, 0.95f))
                paint.shader = RadialGradient(size * 0.68f, size * 0.32f, size * 0.26f, c, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return Uri.fromFile(file).toString()
        }

        fun account(id: String, state: InboxAccountState) = when (id) {
            "sp" -> InboxAccountUi("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true, state = state)
            "nav" -> InboxAccountUi("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isActive = false, state = state)
            else -> InboxAccountUi("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC, isActive = false, state = state)
        }

        fun found(title: String, detail: String?, year: Int? = null, tracks: Int? = null, inLibrary: Boolean = false) =
            InboxAccountState.Found(title, detail, year, tracks, inLibrary)

        val none = InboxAccountState.NotFound

        fun row(
            id: String,
            kind: InboxKind,
            title: String,
            artist: String,
            album: String?,
            cover: String,
            origin: InboxOrigin,
            minutesAgo: Long,
            sp: InboxAccountState,
            nav: InboxAccountState,
            am: InboxAccountState,
            service: String? = null,
        ) = InboxRowUi(
            id = id, kind = kind, title = title, artist = artist, album = album, coverUrl = cover, origin = origin,
            originService = service, listedAt = NOW - minutesAgo * MIN,
            accounts = listOf(account("sp", sp), account("nav", nav), account("am", am)),
        )

        fun rows(cover: (String, Int) -> String) = listOf(
            row("e1", InboxKind.Song, "Ajala", "Ezra Collective", "Where I'm Meant to Be", cover("al0", 3), InboxOrigin.Link, 12,
                found("Ajala", "Where I'm Meant to Be"), found("Ajala", "Where I'm Meant to Be"), found("Ajala (Single Edit)", "Ajala - Single"), service = "QQ 音乐"),
            row("e2", InboxKind.Album, "Blue Rev", "Alvvays", null, cover("al9", 12), InboxOrigin.Scanned, 135,
                found("Blue Rev", "Alvvays", 2022, 14), none, InboxAccountState.Searching),
            row("e3", InboxKind.Song, "Image", "Magdalena Bay", "Mercurial World", cover("al8", 11), InboxOrigin.Shared, 60 * 26,
                found("Image", "Mercurial World"), found("Image", "Mercurial World (Deluxe)"), found("Image", "Mercurial World"), service = "Spotify"),
            row("e4", InboxKind.Album, "Cherry Blossom", "Aimer", null, cover("al11", 14), InboxOrigin.Link, 60 * 50,
                found("Cherry Blossom", "Aimer", 2016, 2), none, found("Cherry Blossom", "Aimer", 2016, 2, inLibrary = true), service = "Apple Music"),
            row("e5", InboxKind.Song, "Say It Now", "Hannah Jadagu", "Describe", cover("al4", 7), InboxOrigin.Searched, 60 * 24 * 3,
                found("Say It Now", "Describe"), none, found("Say It Now", "Describe")),
            row("e6", InboxKind.Song, "Fading", "Alice Phoebe Lou", "Glow", cover("al12", 2), InboxOrigin.Link, 60 * 24 * 8,
                none, none, found("Fading", "Glow"), service = "QQ 音乐"),
            row("e7", InboxKind.Song, "Pharmacist", "Alvvays", "Blue Rev", cover("al9", 12), InboxOrigin.Searched, 60 * 24 * 9,
                found("Pharmacist", "Blue Rev"), none, found("Pharmacist", "Blue Rev")),
        )

        fun fullRows(cover: (String, Int) -> String) = rows(cover) + listOf(
            row("e8", InboxKind.Album, "Glow On", "Turnstile", null, cover("al7", 10), InboxOrigin.Scanned, 60 * 24 * 10,
                found("Glow On", "Turnstile", 2021, 15), found("Glow On", "Turnstile", 2021, 15), found("Glow On", "Turnstile", 2021, 15)),
            row("e9", InboxKind.Song, "Kill Bill", "SZA", "SOS", cover("al5", 8), InboxOrigin.Shared, 60 * 24 * 13,
                found("Kill Bill", "SOS"), none, found("Kill Bill", "SOS"), service = "Apple Music"),
            row("e10", InboxKind.Song, "American Teenager", "Ethel Cain", "Preacher's Daughter", cover("al10", 13), InboxOrigin.Searched, 60 * 24 * 20,
                found("American Teenager", "Preacher's Daughter"), found("American Teenager", "Preacher's Daughter"), found("American Teenager", "Preacher's Daughter")),
        )

        fun hit(key: String, kind: InboxKind, title: String, line: String, cover: String, inInbox: Boolean = false) = InboxHitUi(
            key = key, kind = kind, title = title, line = line, coverUrl = cover, inInbox = inInbox,
            draft = InboxDraft(kind, title, line, origin = InboxOrigin.Searched),
        )

        /** A Spotify playlist link pasted and read: one entry, the share sheet's receipt. */
        fun pastedSheet(cover: (String, Int) -> String) = InboxSheetState(
            open = true,
            mode = InboxSheetMode.Link,
            shared = com.gpo.yoin.data.inbox.ShareToInboxState.Kept(
                entryId = "p1",
                link = YoinMusicLink(
                    YoinMusicLinkService.Spotify,
                    YoinMusicLinkKind.Playlist,
                    "37i9dQZF1DXdbXrPNafg9d",
                    storefront = null,
                    url = "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d",
                ),
                kind = InboxKind.Playlist,
                title = "City Pop Essentials",
                artist = "Spotify",
                artworkUrl = cover("al14", 1),
                resolving = false,
            ),
        )

        fun recognizeSheet(recognize: InboxRecognizeState) = InboxSheetState(
            open = true,
            mode = InboxSheetMode.Recognize,
            canRecognize = true,
            recognize = recognize,
        )

        fun foundState(cover: (String, Int) -> String) = InboxRecognizeState.Found(
            hit("r", InboxKind.Song, "Ajala", "Ezra Collective · Where I'm Meant to Be", cover("al0", 3)),
        )

        const val TYPED = "米津玄師 さよーならまたいつか"

        fun textSheet(text: InboxTextState) = InboxSheetState(open = true, canRecognize = true, mode = InboxSheetMode.Text, text = text)

        fun textHits(cover: (String, Int) -> String) = listOf(
            hit("t1", InboxKind.Song, "さよーならまたいつか！", "米津玄師", cover("al1", 21)),
            hit("t2", InboxKind.Song, "さよーならまたいつか！ (Instrumental)", "米津玄師", cover("al1", 21)),
        )

        fun barcodeSheet(cover: (String, Int) -> String) = InboxSheetState(
            open = true,
            mode = InboxSheetMode.Barcode,
            barcode = InboxBarcodeState.Found(
                "0880882472926",
                hit("b", InboxKind.Album, "Blue Rev", "Alvvays · 2022", cover("al9", 12)),
            ),
        )

        fun prompt(cover: String) = OpenInPrompt(
            serial = 1,
            link = YoinMusicLink(YoinMusicLinkService.QQMusic, YoinMusicLinkKind.Track, "x", storefront = null, url = "https://example.invalid/t"),
            target = OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY),
            metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective", artworkUrl = cover),
            accounts = listOf(
                OpenInAccountChoice("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isCurrent = true, directOpen = true),
                OpenInAccountChoice("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isCurrent = false, directOpen = false),
            ),
        )
    }
}
