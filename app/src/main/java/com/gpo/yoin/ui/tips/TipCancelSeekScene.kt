package com.gpo.yoin.ui.tips

import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.CancelMarkLift
import com.gpo.yoin.ui.component.CancelMarkReach
import com.gpo.yoin.ui.component.CancelMarkWidth
import com.gpo.yoin.ui.nowplaying.LocalNowPlayingTransportSignal
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingTransportSignal
import com.gpo.yoin.ui.nowplaying.ScrubMark
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Drag the progress bar: the lyrics and the time go with the finger, and the return mark rides above it. Slide up
 * onto the mark, let go there, and the song is where it was. The bar, the mark and the lyrics are Now Playing's
 * own (NowPlayingScreen); the script only says where the finger is, as the bar's own drag would.
 */
@Composable
internal fun CancelSeekDemo(playing: Boolean) {
    val position by rememberDemoPlayhead(playing)
    val signal = remember { NowPlayingTransportSignal() }
    val frame = remember { DemoFrame() }
    DemoPhone(playing = playing, tall = true, ownRoot = true, script = {
        try {
            delay(400)
            val bar = frame.rectOf(this, "wave")
            val from = position.toFloat() / DemoDurationMs
            moveTo("wave", fx = from, fy = 0.95f)
            delay(250)
            press.animateTo(1f, tween(80))
            // The finger, as the bar reads it: along it, and up off it.
            val follow: () -> Unit = {
                val at = Offset(x.value * frame.size.width, y.value * frame.size.height)
                val half = with(frame.density) { CancelMarkWidth.toPx() / 2f }
                val lift = with(frame.density) { CancelMarkLift.toPx() }
                val hot = at.y - bar.top <= -(lift - with(frame.density) { CancelMarkReach.toPx() })
                signal.actedScrub = if (hot) null else ((at.x - bar.left) / bar.width).coerceIn(0f, 1f)
                signal.scrubMark = ScrubMark(Offset(at.x.coerceIn(bar.left + half, bar.right - half), bar.top - lift), hot)
            }
            follow()
            val toX = at("wave", fx = ScrubTo).x
            val underBar = (bar.top + with(frame.density) { FingerUnderBar.toPx() }) / frame.size.height
            coroutineScope {
                launch { y.animateTo(underBar, tween(300)) }
                x.animateTo(toX, tween(2_000)) { follow() }
            }
            delay(500)
            // Onto its lower half: its arrow stays in sight above the finger.
            val markY = (bar.top - with(frame.density) { (CancelMarkLift - FingerUnderMark).toPx() }) / frame.size.height
            y.animateTo(markY, tween(600)) { follow() }
            // On it: the bar and the lyrics are back at the song's own place already.
            delay(900)
            coroutineScope {
                launch { press.animateTo(0f, tween(140)) }
                signal.scrubMark = null
            }
            lift()
            delay(900)
        } finally {
            signal.actedScrub = null
            signal.scrubMark = null
        }
    }) {
        DemoFrameReader(frame)
        CompositionLocalProvider(LocalNowPlayingTransportSignal provides signal) {
            DemoNowPlayingScreen(
                playing = playing,
                positionMs = { position },
                stageMode = NowPlayingStageMode.Compact,
                detailPage = NowPlayingDetailPage.Lyrics,
            )
        }
    }
}

/** How far along the bar the finger drags the song before it changes its mind. */
private const val ScrubTo = 0.44f

/** How far under the bar's top the finger eases as it drags: the time bubble over the wave stays in sight. */
private val FingerUnderBar = 48.dp

/** How far under the mark's centre the finger rests on it. */
private val FingerUnderMark = 18.dp
