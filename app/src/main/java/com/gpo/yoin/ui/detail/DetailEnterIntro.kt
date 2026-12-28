package com.gpo.yoin.ui.detail

import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.ui.component.PagePiece
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.growsFrom
import com.gpo.yoin.ui.experience.CoveredWindowAnimationGate
import com.gpo.yoin.ui.navigation.back.BackMotionTokens
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Forward half of the cross-activity push transition: the incoming detail page slides in opaque
 * from 96dp right on the platform emphasized curve while the shell mirrors a 96dp recede, so open
 * and predictive-back follow the same trajectory with no fade ghosting or blank frame.
 *
 * - Root launches ([barHandoff]) hold the slide for 200ms so the bottom bar's nav→split morph
 *   reads before the translucent Activity covers it.
 * - Until Content/Error is ready (or the 700ms slow-load fallback fires), the page subtree stays
 *   unmounted so the live source page remains visible instead of a blank loading scaffold.
 * - Shell recede is released only after the first mounted opaque buffer commits to the swap chain.
 * - Opened from a piece of the page under it ([PagePiece]), it grows out of that instead: at once, with no hold, and
 *   the shell stays where it is.
 * - Plays once per Activity (`rememberSaveable`); skipped entirely in [DetailHostMode.Pane], where
 *   the detail column and NavDisplay animate pushes themselves.
 */
@Stable
class DetailEnterIntroState internal constructor(
    alreadyPlayed: Boolean,
    /** Composed in the detail column: mounted at once, so its spinner waits (see [DetailLoadingIndicator]). */
    internal val mountedEarly: Boolean = false,
    /** The page's back, and with it the piece it grew out of ([DetailBackCollapseState.piece]). */
    internal val back: DetailBackCollapseState? = null,
) {
    internal val slide = Animatable(if (alreadyPlayed) 0f else 1f)
    var pageVisible by mutableStateOf(alreadyPlayed)
        internal set
    internal var slideReleased by mutableStateOf(alreadyPlayed)
        internal set

    /** The entrance sequence has finished, released or not (timeout, back abort). */
    internal var entranceResolved by mutableStateOf(alreadyPlayed)
        internal set
    internal var pageMounted by mutableStateOf(alreadyPlayed)
        private set

    internal fun notePageMounted() {
        pageMounted = true
    }
}

/**
 * A detail page's loading affordance. Gated pages mount Loading only after the
 * visual-ready window has already passed, so they show it at once; a page
 * opened into a split pane mounts immediately (nothing behind it to show
 * instead), so its spinner waits out that same window — a cached page fades
 * from the bare page surface straight to content, never through a spinner flash.
 */
@Composable
internal fun DetailLoadingIndicator(intro: DetailEnterIntroState, modifier: Modifier = Modifier) {
    var show by remember { mutableStateOf(!intro.mountedEarly) }
    LaunchedEffect(Unit) {
        if (!show) {
            delay(VISUAL_READY_TIMEOUT_MS)
            show = true
        }
    }
    AnimatedVisibility(
        visible = show,
        enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = ExitTransition.None,
        modifier = modifier,
    ) {
        YoinLoadingIndicator()
    }
}

/** Must live inside the conditional page subtree, not beside it. */
@Composable
internal fun DetailEnterPageMountEffect(state: DetailEnterIntroState) {
    SideEffect { state.notePageMounted() }
}

/**
 * Debug-only `detail.visible` (docs/perf/yoinperf-logging.md): call from the
 * page's Content branch. It fires once, when the first frame that composed
 * Content has committed to the display (`commit=false`: the bounded
 * handshake timed out or the view detached, so the time is a lower bound).
 * Where Loading was already on screen the Content crossfade STARTS at this
 * frame, so the mark is when content begins to show, not its full opacity.
 */
@Composable
internal fun DetailPerfVisibleEffect(kind: String, id: String) {
    if (!YoinPerf.enabled) return
    val view = LocalView.current
    val host = LocalDetailHostMode.current
    var marked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (marked) return@LaunchedEffect
        val committed = awaitNextFrameCommit(view)
        marked = true
        YoinPerf.mark(
            "detail.visible",
            "kind" to kind,
            "id" to id,
            "host" to host.name.lowercase(),
            "commit" to committed
        )
    }
}

@Composable
fun rememberDetailEnterIntro(
    barHandoff: Boolean,
    visualReady: Boolean,
    back: DetailBackCollapseState,
): DetailEnterIntroState {
    // Previews render the settled end state directly (no enter animation).
    val inspectionMode = LocalInspectionMode.current
    val inlineHosted = LocalDetailHostMode.current != DetailHostMode.Window
    var played by rememberSaveable { mutableStateOf(inspectionMode || inlineHosted) }
    val state = remember { DetailEnterIntroState(played, mountedEarly = (inlineHosted || back.piece != null) && !inspectionMode, back) }
    val piece = back.piece
    val context = LocalContext.current
    val store = remember(context) {
        (context.applicationContext as YoinApplication).container.experienceSessionStore
    }
    val view = LocalView.current
    val currentVisualReady = rememberUpdatedState(visualReady)
    val outOfPiece = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    LaunchedEffect(Unit) {
        if (!played) {
            val started = coordinateDetailEnter(
                barHandoff = barHandoff && piece == null,
                nowMillis = SystemClock::uptimeMillis,
                awaitInitialCommit = { awaitNextFrameCommit(view) },
                awaitVisualReadyOrTimeout = {
                    withTimeoutOrNull(if (piece == null) VISUAL_READY_TIMEOUT_MS else PIECE_READY_TIMEOUT_MS) {
                        snapshotFlow { currentVisualReady.value }.first { it }
                    } != null
                },
                delayMillis = { delay(it) },
                awaitBackIdleOrAbort = {
                    snapshotFlow {
                        when {
                            back.committed -> EnterBackGate.Abort
                            back.gestureActive -> EnterBackGate.Wait
                            else -> EnterBackGate.Proceed
                        }
                    }.first { it != EnterBackGate.Wait } == EnterBackGate.Proceed
                },
                revealPage = { state.pageVisible = true },
                hidePage = { state.pageVisible = false },
                // SideEffect is emitted from inside the conditional subtree,
                // so this proves that the exact branch was applied before a
                // frame-commit callback can be registered.
                awaitPageMount = {
                    withTimeoutOrNull(PAGE_MOUNT_TIMEOUT_MS) {
                        snapshotFlow { state.pageMounted }.first { it }
                    } != null
                },
                awaitVisibleCommit = { awaitNextFrameCommit(view) },
                settlePageWithoutTick = {
                    // A missing callback must never release the shell. Leave a
                    // usable, fully positioned page as the conservative
                    // fallback; if a buffer later lands it covers the source
                    // opaquely instead of exposing a 96dp gap.
                    state.slide.snapTo(0f)
                    piece?.lifted = true
                },
                noteSlideStarted = {
                    if (piece != null) {
                        // The page's first frame lies on it, pixel for pixel: its place under it is empty from here.
                        piece.lifted = true
                    } else if (barHandoff) {
                        store.noteDetailEnterSlideStarted()
                    } else {
                        CoveredWindowAnimationGate.holdForEnterSlide()
                    }
                },
            )
            if (started) state.slideReleased = true
            state.entranceResolved = true
        }
    }
    // A back gesture can interrupt an unfinished entrance. Freeze its current
    // pose while back owns the surface; cancellation resumes the same entrance
    // path instead of letting entry and back move the page in opposite directions.
    LaunchedEffect(state.slideReleased, back.gestureActive, back.committed) {
        if (state.slideReleased && !back.gestureActive && !back.committed && !played) {
            state.slide.animateTo(
                targetValue = 0f,
                // Out of its piece on the spring it goes back into it on.
                animationSpec = if (piece != null) {
                    outOfPiece
                } else {
                    // motion-allow: AOSP cross-activity timing
                    tween(durationMillis = ENTER_DURATION_MS, easing = BackMotionTokens.EmphasizedEasing)
                },
            )
            played = true
        }
    }
    return state
}

/**
 * Orders the cross-window hand-off without depending on Compose/View classes,
 * which keeps the safety invariant directly unit-testable.
 */
internal suspend fun coordinateDetailEnter(
    barHandoff: Boolean,
    nowMillis: () -> Long,
    awaitInitialCommit: suspend () -> Boolean,
    awaitVisualReadyOrTimeout: suspend () -> Boolean,
    delayMillis: suspend (Long) -> Unit,
    awaitBackIdleOrAbort: suspend () -> Boolean,
    revealPage: () -> Unit,
    hidePage: () -> Unit,
    awaitPageMount: suspend () -> Boolean,
    awaitVisibleCommit: suspend () -> Boolean,
    settlePageWithoutTick: suspend () -> Unit,
    noteSlideStarted: () -> Unit,
): Boolean {
    // This commit keeps the detail surface alive while only its pixel-aligned
    // bar is mounted. Failure is bounded and non-fatal: the visible page
    // commit below is the authoritative release boundary.
    awaitInitialCommit()
    val holdDeadline = nowMillis() + if (barHandoff) BAR_HANDOFF_HOLD_MS else 0L
    awaitVisualReadyOrTimeout()
    if (!awaitBackIdleOrAbort()) return false
    val remainingHold = (holdDeadline - nowMillis()).coerceAtLeast(0L)
    if (remainingHold > 0L) delayMillis(remainingHold)
    if (!awaitBackIdleOrAbort()) return false
    revealPage()
    if (!awaitPageMount()) {
        settlePageWithoutTick()
        return false
    }
    if (!awaitBackIdleOrAbort()) {
        hidePage()
        return false
    }
    if (!awaitVisibleCommit()) {
        settlePageWithoutTick()
        return false
    }
    // Covers a gesture/commit that began while the render callback was
    // outstanding. This is the final suspension point before the tick, so
    // the main thread cannot interleave another back event afterward.
    if (!awaitBackIdleOrAbort()) {
        hidePage()
        return false
    }
    noteSlideStarted()
    return true
}

/** The next frame [view]'s window commits (bounded); false when that couldn't be told. Home's `home.visible` uses it too. */
internal suspend fun awaitNextFrameCommit(view: View): Boolean =
    withTimeoutOrNull(FRAME_COMMIT_TIMEOUT_MS) {
        if (!view.isAttachedToWindow) return@withTimeoutOrNull false
        if (Build.VERSION.SDK_INT < 29 || !view.isHardwareAccelerated) {
            // API 29 introduced frame-commit callbacks. A pre-29/software
            // window has no stronger public primitive; a posted draw is the
            // bounded best effort and still never releases on detach.
            suspendCancellableCoroutine { continuation ->
                view.postOnAnimation {
                    if (continuation.isActive) {
                        continuation.resume(view.isAttachedToWindow)
                    }
                }
            }
        } else {
            suspendCancellableCoroutine { continuation ->
                val observer = view.viewTreeObserver
                if (!observer.isAlive) {
                    continuation.resume(false)
                    return@suspendCancellableCoroutine
                }
                val callback = Runnable {
                    if (continuation.isActive) continuation.resume(true)
                }
                continuation.invokeOnCancellation {
                    if (observer.isAlive) {
                        runCatching { observer.unregisterFrameCommitCallback(callback) }
                    }
                }
                try {
                    observer.registerFrameCommitCallback(callback)
                    // If composition landed just after the current traversal
                    // was queued, request one more frame explicitly.
                    view.postInvalidateOnAnimation()
                } catch (_: IllegalStateException) {
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        }
    } ?: false

private enum class EnterBackGate { Wait, Proceed, Abort }

/** The slide, or growing out of its piece and back — apply to the page CONTENT container (never the bottom bar). */
@Composable
fun Modifier.detailEnterIntroTransform(state: DetailEnterIntroState): Modifier {
    val back = state.back
    val piece = back?.piece
    if (piece != null) {
        // Called back before it was all out, it goes back the way it was coming.
        return growsFrom(piece, home = { back.goesHome && state.slide.value == 0f }) {
            val ahead = state.slide.value
            if (back.goesHome) ahead + (1f - ahead) * back.exit.value else ahead
        }
    }
    return graphicsLayer {
        val s = state.slide.value
        if (s <= 0f) return@graphicsLayer
        translationX = ENTER_START_OFFSET_DP * density * s
    }
}

/** Mirror of the back gesture's entering start offset (AOSP 96dp). */
private const val ENTER_START_OFFSET_DP = 96f

/** AOSP cross-activity open duration. Back completion uses shared springs. */
private const val ENTER_DURATION_MS = 450

/** The bar-morph hold — the tap feedback beat before the slide covers it. */
private const val BAR_HANDOFF_HOLD_MS = 200L

/** Delay progress UI so ordinary launches reveal real detail content first. */
internal const val VISUAL_READY_TIMEOUT_MS = 700L

/** The same for a page growing out of its piece, whose picture covers it meanwhile: a tap answers sooner. */
private const val PIECE_READY_TIMEOUT_MS = 150L

/** Every render handshake is bounded so a detached/paused view cannot hang. */
private const val FRAME_COMMIT_TIMEOUT_MS = 1_500L

/** SideEffect should land in one apply pass; keep a conservative busy-device bound. */
private const val PAGE_MOUNT_TIMEOUT_MS = 1_500L
