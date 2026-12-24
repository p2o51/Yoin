package com.gpo.yoin.ui.tips

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.AskAttachButtonTag
import com.gpo.yoin.ui.nowplaying.AskAttachState
import com.gpo.yoin.ui.nowplaying.AskAttachment
import com.gpo.yoin.ui.nowplaying.AskBarState
import com.gpo.yoin.ui.nowplaying.AskBarTag
import com.gpo.yoin.ui.nowplaying.LocalAskAttachDemo
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.askAttachOptionTag
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Ask with the lyrics or your notes (YOI-94): on Now Playing's About page a tap opens the Ask card over the
 * keyboard; @ opens its menu, and a tap on the lyrics, then on the notes, puts each on the question as a chip. A swipe
 * back puts the keyboard away and the card closes. The real screen, card and menu; nothing is ever asked.
 */
@Composable
internal fun AskAttachDemo(playing: Boolean) {
    var ask by remember { mutableStateOf<AskBarState>(AskBarState.Idle) }
    val position by rememberDemoPlayhead(playing)
    var typing by remember { mutableStateOf(false) }
    val keyboardHeight = remember { mutableIntStateOf(0) }
    val keyboardUp = animateFloatAsState(
        targetValue = if (typing) 1f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "demoKeyboard",
    )
    val attach = remember { AskAttachState(DemoKeyboardInsets(keyboardHeight, keyboardUp)) { Modifier.demoTarget(it) } }
    val about = remember { AboutUiState.Ready(demoSongAbout()) }
    val notes = remember { demoSongNotes() }
    val openAsk: () -> Unit = {
        ask = AskBarState.Focused
        typing = true
    }

    suspend fun DemoFinger.attachFromMenu(item: AskAttachment) {
        moveTo(AskAttachButtonTag)
        delay(200)
        tap { attach.menuOpen = true }
        delay(450)
        moveTo(askAttachOptionTag(item), fx = 0.4f)
        delay(200)
        tap {
            attach.attached += item
            attach.menuOpen = false
        }
        delay(500)
    }

    DemoPhone(playing = playing, script = {
        ask = AskBarState.Idle
        typing = false
        attach.menuOpen = false
        attach.attached = emptySet()
        delay(400)
        moveTo(AskBarTag, fx = 0.35f)
        delay(250)
        tap(openAsk)
        delay(500)
        attachFromMenu(AskAttachment.Lyrics)
        attachFromMenu(AskAttachment.Notes)
        lift()
        delay(1_300)
        // Back, from the edge: the keyboard goes down, and only then the card closes, as in the app.
        moveTo(BackFromX, BackY)
        press.animateTo(1f, tween(80))
        x.animateTo(BackToX, tween(240))
        typing = false
        press.animateTo(0f, tween(140))
        lift()
        snapshotFlow { keyboardUp.value }.first { it < 0.01f }
        ask = AskBarState.Idle
        delay(700)
    }) {
        DemoMenuHost {
            CompositionLocalProvider(LocalAskAttachDemo provides attach) {
                DemoNowPlayingScreen(
                    playing = playing,
                    positionMs = { position },
                    stageMode = NowPlayingStageMode.Expanded,
                    detailPage = NowPlayingDetailPage.About,
                    notes = notes,
                    about = about,
                    ask = ask,
                    onAskFocus = openAsk,
                    onAskCollapse = {
                        ask = AskBarState.Idle
                        typing = false
                    },
                )
            }
            Box(modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.BottomCenter)) {
                DemoKeyboard(
                    clip = "",
                    clipShown = false,
                    onClip = {},
                    onSearch = {},
                    action = YoinSymbols.Send,
                    modifier = Modifier
                        .onSizeChanged { keyboardHeight.intValue = it.height }
                        .graphicsLayer { translationY = size.height * (1f - keyboardUp.value) },
                )
            }
        }
    }
}

/** The back swipe, from the screen's end edge in (fractions of it), over the card's empty middle. */
private const val BackFromX = 0.98f
private const val BackToX = 0.74f
private const val BackY = 0.42f

/** The drawn keyboard as the window's keyboard inset: [height] px of it, [up] of the way in. */
private class DemoKeyboardInsets(private val height: State<Int>, private val up: State<Float>) : WindowInsets {
    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getTop(density: Density) = 0
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getBottom(density: Density) = (height.value * up.value).toInt().coerceAtLeast(0)
}

/** What About has on the demo song. */
private fun demoSongAbout(): List<SongAboutEntry> = listOf(
    SongAboutEntry.CANON_CREATION_TIME to "2024",
    SongAboutEntry.CANON_CREATION_LOCATION to "Lisbon", // i18n-allow: demo about words
    SongAboutEntry.CANON_LYRICIST to DemoAlbums[0].artist,
    SongAboutEntry.CANON_REVIEW to
        "A slow walk home along the harbour: a warm guitar, brushed drums, and a chorus that lets the evening stay.", // i18n-allow: demo about words
).mapIndexed { index, (key, answer) ->
    SongAboutEntry(
        titleKey = SongAboutEntry.normalize(DemoTrackTitles[0]),
        artistKey = SongAboutEntry.normalize(DemoAlbums[0].artist),
        albumKey = SongAboutEntry.normalize(DemoAlbums[0].name),
        titleDisplay = DemoTrackTitles[0],
        artistDisplay = DemoAlbums[0].artist,
        albumDisplay = DemoAlbums[0].name,
        kind = SongAboutEntry.KIND_CANONICAL,
        entryKey = key,
        promptText = null,
        titleText = null,
        answerText = answer,
        createdAt = index.toLong(),
        updatedAt = index.toLong(),
    )
}
