@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.debug.inbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.ui.openin.OpenInCardBody
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.launch

/** The prototype's screens (the activity's `--es screen` and the render harness's states). */
internal enum class InboxProtoScreen {
    Empty,
    List,

    /** At the cap: the oldest row dissolving, the red mark by the tab (opened scrolled to the bottom). */
    Full,

    /** The reminder + payment page the red mark opens, over a full Inbox. */
    FullPage,
    Sheet,
    Search,
    Barcode,
    Listening,
    Recognized,
    Cards,
    Clipboard,
    Echoes,
}

/** Everything the prototype holds: the fake store, which row is open, the sheet's state. */
@Stable
internal class InboxPrototypeState(
    initial: List<InboxEntry>,
    val cover: (String, Int) -> String?,
    expanded: String? = null,
    sheet: InboxAddMode? = null,
    fullPage: Boolean = false,
    val startAtOldest: Boolean = false,
) {
    val store = FakeInboxStore(initial)
    var expandedId by mutableStateOf(expanded)
    var sheet by mutableStateOf(sheet)

    /** The "Your Inbox is full" page, opened from the red mark. */
    var fullPage by mutableStateOf(fullPage)
    var clipboardAdded by mutableStateOf(false)
    val recognizer: SongRecognizer = FakeSongRecognizer(cover("al13", 5))

    val recognized: RecognitionResult.Match
        get() = RecognitionResult.Match("Supernova", "ADÉLA", "Supernova", cover("al13", 5), isrc = null)

    val searchHits: List<InboxSearchHit>
        get() = listOf(
            InboxSearchHit("Blue Rev", "Alvvays · 2022", cover("al9", 12), album = true, inInbox = true),
            InboxSearchHit("Belinda Says", "Alvvays · Blue Rev", cover("al9", 12), album = false),
            InboxSearchHit("Blue Rev (Live)", "Alvvays · Live at KEXP", cover("al14", 1), album = false),
            InboxSearchHit("Antisocialites", "Alvvays · 2017", cover("al15", 9), album = true),
        )

    val barcodeHit: InboxSearchHit
        get() = InboxSearchHit("Blue Rev", "Alvvays · 2022 · 14 songs", cover("al9", 12), album = true)

    fun addRecognized() {
        store.add(
            InboxEntry(
                id = "new-${System.nanoTime()}", kind = InboxKind.Song, title = "Supernova", artist = "ADÉLA",
                album = "Supernova", coverUrl = cover("al13", 5), source = InboxSource.Recognized, addedMinutesAgo = 0,
                matches = InboxAccounts.All.mapIndexed { i, (id, name, provider) ->
                    InboxMatch(id, name, provider, if (i == 1) InboxMatch.State.NotFound else InboxMatch.State.Found("Supernova", "Supernova"))
                },
            ),
        )
        sheet = null
    }
}

/** The prototype wired up: the page over the fake store, the "+" sheet, a clipboard card when asked. */
@Composable
internal fun InboxPrototype(
    state: InboxPrototypeState,
    swipeStates: (String) -> InboxSwipeState = rememberInboxSwipeStates(),
    wide: Boolean = LocalConfiguration.current.screenWidthDp >= 600,
    clipboardCard: Boolean = false,
) {
    val entries by state.store.entries.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.sheet) {
        if (state.sheet == InboxAddMode.Listening && !LocalInspection.still) {
            val heard = state.recognizer.recognize()
            if (heard is RecognitionResult.Match && state.sheet == InboxAddMode.Listening) state.sheet = InboxAddMode.Recognized
        }
    }
    InboxPage(
        entries = entries,
        expandedId = state.expandedId,
        swipeState = swipeStates,
        onToggle = { entry -> state.expandedId = if (state.expandedId == entry.id) null else entry.id },
        onAddToLibrary = { entry -> state.store.addToLibrary(entry.id) },
        onResearch = { entry, match -> scope.launch { state.store.research(entry.id, match.accountId) } },
        onAddClick = { state.sheet = InboxAddMode.Pick },
        wide = wide,
        onFullClick = { state.fullPage = true },
        startAtOldest = state.startAtOldest,
        overlay = {
            state.sheet?.let { mode ->
                InboxAddSheet(
                    mode = mode,
                    onModeChange = { state.sheet = it },
                    query = "blue rev",
                    searchHits = state.searchHits,
                    barcodeHit = state.barcodeHit,
                    recognized = state.recognized,
                    onAdd = { state.addRecognized() },
                    onDismiss = { state.sheet = null },
                )
            }
            if (clipboardCard) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 420.dp).fillMaxWidth(),
                ) {
                    if (state.clipboardAdded) {
                        InboxAddedCard("Ajala", "Ezra Collective")
                    } else {
                        OpenInCardBody(
                            prompt = clipboardPrompt(state.cover("al0", 3)),
                            currentProvider = com.gpo.yoin.data.model.MediaId.PROVIDER_SPOTIFY,
                            menuOpen = false, onMenuOpenChange = {}, onAccept = {}, onAcceptProfile = {}, onDismiss = {},
                            secondaryAction = { InboxCardAction { state.clipboardAdded = true } },
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = state.fullPage,
                enter = YoinMotion.slideInHorizontally(role = YoinMotionRole.Standard) { it / 4 } +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.slideOutHorizontally(role = YoinMotionRole.Standard) { it / 4 } +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                modifier = Modifier.matchParentSize(),
            ) {
                InboxFullPage(
                    oldest = entries.lastOrNull(),
                    cap = InboxRollingCap ?: entries.size,
                    onBack = { state.fullPage = false },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
    )
}

/** Set by the render harness: no listening timer, so a frame of "Listening…" stays put. */
internal object LocalInspection {
    @Volatile var still: Boolean = false
}

private fun clipboardPrompt(cover: String?) = com.gpo.yoin.data.openin.OpenInPrompt(
    serial = 1,
    link = com.gpo.yoin.shared.openin.YoinMusicLink(
        com.gpo.yoin.shared.openin.YoinMusicLinkService.Spotify,
        com.gpo.yoin.shared.openin.YoinMusicLinkKind.Track,
        "x", storefront = null, url = "https://example.invalid/t",
    ),
    target = com.gpo.yoin.data.openin.OpenInTarget.Hit("sp", "Spotify", com.gpo.yoin.data.model.MediaId.PROVIDER_SPOTIFY),
    metadata = com.gpo.yoin.data.openin.MusicLinkMetadata(
        com.gpo.yoin.shared.openin.YoinMusicLinkKind.Track, "Ajala", "Ezra Collective", artworkUrl = cover,
    ),
)

/** Made-up covers (a two-hue gradient with a soft disc), written once to the cache and loaded as files. */
internal object InboxCovers {
    fun url(context: Context, name: String, seed: Int): String {
        val dir = File(context.cacheDir, "inbox-proto-covers").apply { mkdirs() }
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
}

/** The state a screen starts in. */
internal fun inboxPrototypeState(screen: InboxProtoScreen, cover: (String, Int) -> String?, full: Boolean = false): InboxPrototypeState {
    val atCap = full || screen == InboxProtoScreen.Full || screen == InboxProtoScreen.FullPage
    val entries = when {
        screen == InboxProtoScreen.Empty -> emptyList()
        atCap -> InboxSamples.entries(cover) + InboxSamples.more(cover)
        else -> InboxSamples.entries(cover)
    }
    val sheet = when (screen) {
        InboxProtoScreen.Sheet -> InboxAddMode.Pick
        InboxProtoScreen.Search -> InboxAddMode.Search
        InboxProtoScreen.Barcode -> InboxAddMode.Barcode
        InboxProtoScreen.Listening -> InboxAddMode.Listening
        InboxProtoScreen.Recognized -> InboxAddMode.Recognized
        else -> null
    }
    return InboxPrototypeState(
        entries,
        cover,
        expanded = if (screen == InboxProtoScreen.List) "e2" else null,
        sheet = sheet,
        fullPage = screen == InboxProtoScreen.FullPage,
        startAtOldest = screen == InboxProtoScreen.Full,
    )
}

/**
 * Debug-only entry to the Inbox prototype (claude/inbox-explore; not shipped, not wired to Library):
 * `adb shell am start -n com.gpo.yoin/com.gpo.yoin.debug.inbox.InboxPrototypeActivity --es screen list`
 * (`empty | list | full | fullpage | sheet | search | barcode | listening | recognized | cards | clipboard | echoes`;
 * `full` is the Inbox at its cap — the oldest row dissolving, the red mark by the tab, which opens `fullpage`;
 * `--ez full true` fills any other screen's Inbox to the cap).
 */
class InboxPrototypeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableYoinEdgeToEdge()
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen")
            ?.let { name -> InboxProtoScreen.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
            ?: InboxProtoScreen.List
        val full = intent.getBooleanExtra("full", false)
        val cover: (String, Int) -> String? = { name, seed -> InboxCovers.url(applicationContext, name, seed) }
        setContent {
            YoinTheme {
                InboxProtoContent(screen, remember { inboxPrototypeState(screen, cover, full) })
            }
        }
    }
}

/** One screen of the prototype, as the activity and the render harness both show it. */
@Composable
internal fun InboxProtoContent(
    screen: InboxProtoScreen,
    state: InboxPrototypeState,
    swipeStates: (String) -> InboxSwipeState = rememberInboxSwipeStates(),
) {
    when (screen) {
        InboxProtoScreen.Cards -> InboxLinkCardsBoard(state.cover("al0", 3), Modifier.fillMaxSize())
        InboxProtoScreen.Echoes -> InboxEchoesMock(state.cover("al0", 3), years = 2, modifier = Modifier.fillMaxSize())
        else -> InboxPrototype(state, swipeStates, clipboardCard = screen == InboxProtoScreen.Clipboard)
    }
}
