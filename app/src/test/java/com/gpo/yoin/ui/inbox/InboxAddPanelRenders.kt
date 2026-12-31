@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.addpanel.AddPanelButton
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.newname.NewNameKind
import com.gpo.yoin.ui.newname.NewNamePanel
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the add panel (not a check: skipped unless YOIN_RENDER_OUT names a folder): every state of it still,
 * and every change in it frame by frame.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxAddPanelRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxAddPanelRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File
    private var scene by mutableIntStateOf(0)
    private var sheet by mutableStateOf(InboxSheetState())
    private var new by mutableStateOf<NewNameKind?>(null)
    private var naming by mutableStateOf(false)
    private var typed = ""
    private var sees by mutableStateOf<InboxPictureCode?>(null)
    private var landing by mutableStateOf<InboxLanding?>(null)
    private val level = MutableStateFlow<Float?>(.4f)
    private var panel: AddPanelState? = null

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneLight() = stills("phone-light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = stills("phone-dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-mdpi")
    @Test fun tabletLight() = stills("tablet-light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night-mdpi")
    @Test fun tabletLandscapeDark() = stills("tablet-land-dark", 1280, 800)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight-xhdpi")
    @Test fun phoneLandscape() = stills("phone-land-light", 915, 412)

    @Config(qualifiers = "zh-rCN-w673dp-h841dp-notnight-xhdpi")
    @Test fun foldable() = stills("fold-light", 673, 841, few = true)

    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    @Test fun smallEnglish() = stills("small-en", 360, 640)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun font130() {
        RuntimeEnvironment.setFontScale(1.3f)
        stills("phone-font130", 412, 915)
    }

    @Config(qualifiers = "w412dp-h915dp-notnight-xhdpi")
    @Test fun font200() {
        RuntimeEnvironment.setFontScale(2f)
        stills("phone-font200-en", 412, 915)
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun rtl() = stills("phone-rtl", 412, 915, direction = LayoutDirection.Rtl, few = true)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun stripsLight() = strips("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun stripsDark() = strips("dark", few = true)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun reducedMotion() {
        start(412, 915, reduced = true)
        sheet = InboxSheetState()
        next()
        strip("reduced-open", listOf(0, 16, 48, 100, 300)) { sheet = menu }
        strip("reduced-listen", listOf(0, 16, 48, 200, 600)) { sheet = listening }
        strip("reduced-found", listOf(0, 16, 48, 200, 600)) { sheet = heard }
        strip("reduced-close", listOf(0, 16, 48, 100, 300)) { sheet = sheet.copy(open = false) }
    }

    // ── what there is to see ──

    private val menu = InboxSheetState(open = true, canRecognize = true)
    private val camera get() = menu.copy(mode = InboxSheetMode.Camera)
    private val barcode = InboxPictureCode.Barcode("0880882472926")
    private val blueRev get() = InboxRenders.hit("b", InboxKind.Album, "Blue Rev", "Alvvays · 2022", cover("al9", 12))
    private val known get() = camera.copy(sight = InboxSight.Found(barcode, blueRev))
    private val onPhoto
        get() = listOf(
            InboxRenders.hit("s1", InboxKind.Song, "Pharmacist", "Alvvays · Blue Rev", cover("al9", 12)),
            InboxRenders.hit("s2", InboxKind.Song, "Ajala", "Ezra Collective · Where I'm Meant to Be", cover("al0", 3)),
            InboxRenders.hit("s3", InboxKind.Song, "Say It Now", "Hannah Jadagu · Describe", cover("al4", 7)),
        )
    private val shot by lazy { StillFinder.shot(covers) }
    private fun shot(hits: Int, looking: Boolean = false, page: Boolean = false, failed: Boolean = false) =
        menu.copy(mode = InboxSheetMode.Shot, shot = shot.copy(hits = onPhoto.take(hits), looking = looking, page = page, failed = failed))
    private val listening = menu.copy(mode = InboxSheetMode.Recognize, recognize = InboxRecognizeState.Listening)
    private val heard get() = listening.copy(recognize = InboxRenders.foundState(::cover))
    private val link = YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!
    private fun link(resolving: Boolean) = menu.copy(
        mode = InboxSheetMode.Link,
        shared = ShareToInboxState.Kept(
            entryId = "e3",
            link = link,
            kind = InboxKind.Playlist,
            title = "City Pop Essentials".takeUnless { resolving },
            artist = "Spotify".takeUnless { resolving },
            artworkUrl = if (resolving) null else cover("al14", 1),
            resolving = resolving,
        ),
    )

    private fun words(text: InboxTextState) = menu.copy(mode = InboxSheetMode.Text, text = text)

    private fun stills(frame: String, width: Int, height: Int, direction: LayoutDirection = LayoutDirection.Ltr, few: Boolean = false) {
        start(width, height, direction)
        fun still(name: String, state: InboxSheetState, text: String = "", code: InboxPictureCode? = null) {
            typed = text
            sees = code
            sheet = state
            next()
            // Late enough for everything, early enough for the mascot's first line.
            settle(5)
            save("$name-$frame")
        }
        still("closed", InboxSheetState())
        still("menu", menu)
        still("camera", camera)
        still("camera-known", known, code = barcode)
        still("shot-found", shot(2))
        still("results", shot(3, page = true))
        still("listen", listening)
        still("listen-found", heard)
        name("new-blend-$frame", NewNameKind.Blend, "深夜通勤")
        if (direction == LayoutDirection.Rtl) {
            val steps = listOf(0, 34, 67, 100, 150, 220, 320, 500, 800)
            sheet = menu
            typed = ""
            next()
            settle()
            strip("camera-rtl", steps) { sheet = camera }
            sheet = heard
            next()
            settle()
            strip("heard-add-rtl", steps) {
                val hit = (sheet.recognize as InboxRecognizeState.Found).hit
                sheet = sheet.copy(recognize = InboxRecognizeState.Adding(hit), leaving = true)
                landing = InboxLanding("e2", hit)
            }
            landing = null
            sheet = shot(3, page = true)
            next()
            settle()
            strip("results-close-rtl", steps) { sheet = sheet.copy(open = false) }
        }
        if (few) return
        still("menu-typed", menu, text = "米津玄師 さよーならまたいつか")
        still("menu-paste", menu.copy(pasteField = true, pasteProblem = InboxPasteProblem.NeedsPublicShare))
        still("words-found", words(InboxTextState.Found("米津", InboxRenders.textHits(::cover))), text = "米津玄師 さよーなら")
        still("words-none", words(InboxTextState.None("周末的歌")), text = "周末的歌")
        still("words-failed", words(InboxTextState.Failed("周末的歌")), text = "周末的歌")
        still("link", link(false), text = link.url)
        val tide = InboxPictureCode.Tide(TideCodeContent(TideCodeKind.Song, 1_440_316_771))
        still("camera-tide", camera.copy(sight = InboxSight.Seen(tide)), code = tide)
        still("camera-tide-found", camera.copy(sight = InboxSight.Found(tide, InboxRenders.textHits(::cover).first())), code = tide)
        still("camera-refused", camera.copy(camera = InboxCameraAccess.DeniedForGood))
        still("shot-looking", shot(0, looking = true))
        still("shot-none", shot(0))
        still("shot-failed", shot(0, failed = true))
        still("results-looking", shot(1, looking = true, page = true))
        still("results-none", shot(0, page = true))
        still(
            "barcode-none",
            menu.copy(mode = InboxSheetMode.Barcode, shot = shot, barcode = InboxBarcodeState.None("1"), barcodeOrigin = InboxOrigin.Picked),
        )
        still("listen-quiet", listening.copy(quietHint = true))
        still("listen-matching", listening.copy(recognize = InboxRecognizeState.Matching))
        still("listen-none", listening.copy(recognize = InboxRecognizeState.NoMatch))
        still("listen-rationale", listening.copy(recognize = InboxRecognizeState.Rationale))
        still("listen-denied", listening.copy(recognize = InboxRecognizeState.Denied(permanent = true)))
        name("new-playlist-$frame", NewNameKind.Playlist, "")
    }

    private fun name(file: String, kind: NewNameKind, text: String) {
        typed = text
        naming = true
        new = kind
        next()
        settle()
        save(file)
        naming = false
    }

    private fun strips(theme: String, few: Boolean = false) {
        start(412, 915)
        val steps = listOf(0, 34, 67, 100, 150, 220, 320, 500, 800)
        sheet = InboxSheetState()
        next()
        settle()
        strip("open-$theme", steps) { sheet = menu }
        strip("camera-$theme", steps) { sheet = camera }
        strip("lock-$theme", steps) { sees = barcode }
        strip("look-$theme", steps) { sheet = camera.copy(sight = InboxSight.Looking(barcode)) }
        strip("known-$theme", steps) { sheet = known }
        strip("take-$theme", steps) {
            sheet = sheet.copy(leaving = true)
            landing = InboxLanding("e2", blueRev)
        }
        sees = null
        landing = null
        sheet = camera
        next()
        settle()
        strip("shoot-$theme", steps) { rule.onNodeWithContentDescription("拍照").performClick() }
        strip("shot-looking-$theme", listOf(300, 500, 600, 700, 800, 1000, 1400)) {}
        strip("shot-found-$theme", steps) { sheet = shot(1, looking = true) }
        strip("shot-more-$theme", steps) { sheet = shot(2) }
        strip("results-$theme", steps) { sheet = shot(3, page = true) }
        strip("results-back-$theme", steps) { sheet = shot(3) }
        strip("save-$theme", steps + listOf(1100, 1500)) {
            sheet = sheet.copy(leaving = true)
            landing = InboxLanding("e2", blueRev.copy(key = InboxViewModel.PICTURE_KEY, kind = InboxKind.Image, coverUrl = null))
        }
        landing = null
        sheet = menu
        next()
        settle()
        strip("listen-$theme", steps) { sheet = listening }
        strip("listen-waves-$theme", listOf(200, 400, 600, 800, 1000, 1400, 2000)) { level.value = .9f }
        strip("gather-$theme", listOf(0, 250, 500, 750, 1000, 1250, 1500, 1750, 2000, 2400, 3000)) { sheet = heard }
        strip("heard-add-$theme", steps + listOf(1100, 1500)) {
            val hit = (sheet.recognize as InboxRecognizeState.Found).hit
            sheet = sheet.copy(recognize = InboxRecognizeState.Adding(hit), leaving = true)
            landing = InboxLanding("e2", hit)
        }
        if (few) return
        landing = null
        sheet = listening
        next()
        settle()
        strip("nomatch-$theme", steps) { sheet = listening.copy(recognize = InboxRecognizeState.NoMatch) }
        strip("again-$theme", steps) { sheet = listening }
        strip("listen-close-$theme", steps) { sheet = sheet.copy(open = false) }
        typed = link.url
        sheet = menu
        next()
        settle()
        strip("link-$theme", steps) { sheet = link(true) }
        strip("link-read-$theme", steps) { sheet = link(false) }
        typed = ""
        sheet = menu
        next()
        settle()
        strip("problem-$theme", steps) { sheet = menu.copy(pasteProblem = InboxPasteProblem.ClipboardEmpty) }
        strip("close-$theme", steps) { sheet = sheet.copy(open = false) }
        naming = true
        new = null
        next()
        settle()
        strip("new-$theme", steps) { new = NewNameKind.Playlist }
        strip("new-kind-$theme", steps) { new = NewNameKind.Blend }
        strip("new-close-$theme", steps) { new = null }
    }

    // ── the page around it ──

    private fun start(width: Int, height: Int, direction: LayoutDirection = LayoutDirection.Ltr, reduced: Boolean = false) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "inbox-add-covers").apply { mkdirs() }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    CompositionLocalProvider(
                        LocalLayoutDirection provides direction,
                        LocalMotionProfile provides if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full,
                    ) {
                        AddPanelHost(Modifier.background(MaterialTheme.colorScheme.background)) { key(scene) { Page() } }
                    }
                }
            }
        }
    }

    @Composable
    private fun Page() {
        val target = remember { InboxLandingTarget() }
        Box(Modifier.fillMaxSize()) {
            InboxPane(
                state = InboxUiState(InboxRenders.rows(::cover), loaded = true),
                onAddToLibrary = { _, _ -> },
                onResearch = { _, _ -> },
                onAddClick = {},
                onCapacityClick = {},
                now = InboxRenders.NOW,
                landing = landing,
                landingTarget = target,
                addOpen = sheet.open && !naming,
                addPanel = {
                    panel = it
                    InboxAddPanel(
                        state = it,
                        sheet = sheet,
                        actions = InboxAddActions(
                            close = { sheet = sheet.copy(open = false, leaving = false) },
                            landed = { landing = landing?.copy(landed = true) },
                        ),
                        level = level,
                        landing = landing,
                        landingTarget = target,
                        finder = StillFinder.of(took = { sheet = shot(0, looking = true) }) { sees },
                        initialText = typed,
                    )
                },
            )
            if (naming) {
                Box(Modifier.fillMaxSize().padding(16.dp), Alignment.BottomEnd) {
                    AddPanelButton(open = new != null, label = "新建", onClick = {}) {
                        NewNamePanel(
                            state = it,
                            kind = new,
                            choices = NewNameKind.entries,
                            onKindChange = {},
                            onDismiss = {},
                            onCreate = { _, _ -> },
                            initialName = typed,
                        )
                    }
                }
            }
        }
    }

    // ── taking it ──

    /** Everything made anew, so a still is what it is and not where the last one left off. */
    private fun next() {
        scene++
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun settle(rounds: Int = 8) = repeat(rounds) {
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        // Pictures come off the image loader's own threads.
        Thread.sleep(40)
    }

    private fun grab(): Bitmap {
        rule.waitForIdle()
        return rule.onRoot().captureToImage().asAndroidBitmap()
    }

    private fun save(name: String, bitmap: Bitmap = grab()) {
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** [change], and the page at each of [at] (ms after it), side by side. */
    private fun strip(name: String, at: List<Int>, change: () -> Unit) {
        change()
        rule.waitForIdle()
        var now = 0
        val frames = at.map { ms ->
            // In steps, so that pictures loading meanwhile come in.
            while (now < ms) {
                val step = minOf(ms - now, 100)
                rule.mainClock.advanceTimeBy(step.toLong())
                rule.waitForIdle()
                Thread.sleep(12)
                now += step
            }
            grab().let { Bitmap.createScaledBitmap(it, 300, it.height * 300 / it.width, true) }
        }
        val h = frames.first().height
        val sheet = Bitmap.createBitmap(frames.size * 308, h + 26, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.DKGRAY) }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
        }
        frames.forEachIndexed { i, frame ->
            canvas.drawText("${at[i]} ms", i * 308f + 6f, 20f, ink)
            canvas.drawBitmap(frame, null, Rect(i * 308, 26, i * 308 + 300, 26 + h), null)
        }
        save("strip-$name", sheet)
        settle(4)
    }

    private fun cover(name: String, seed: Int) = InboxRenders.coverFile(covers, name, seed)

    private companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        val OneDecoder = Dispatchers.IO.limitedParallelism(1)
    }
}
