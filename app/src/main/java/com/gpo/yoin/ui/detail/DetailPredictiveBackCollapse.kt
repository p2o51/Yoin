package com.gpo.yoin.ui.detail

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.ui.component.PagePiece
import com.gpo.yoin.ui.component.PagePieces
import com.gpo.yoin.ui.component.rememberWindowPiece
import com.gpo.yoin.ui.experience.CoveredWindowAnimationGate
import com.gpo.yoin.ui.experience.DetailBackPhase
import com.gpo.yoin.ui.experience.voteHighFrameRate
import com.gpo.yoin.ui.navigation.back.BackMotionTokens
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * In-window predictive back for the detail pages, a faithful port of AOSP's
 * `CrossActivityBackAnimation` pre-commit math applied to the page CONTENT
 * only — the bottom bar is a sibling and never transforms; instead it scrubs
 * its own detail⇄nav morph off [DetailBackCollapseState.progress].
 *
 * Ported behaviour (frameworks/base WM Shell, DefaultCrossActivityBackAnimation):
 *  - gesture progress through the BACK_GESTURE interpolator, tracked 1:1
 *    with the finger (springs run only on the cancel settle)
 *  - uniform rect-lerped scale toward MAX_SCALE (0.9)
 *  - LEFT-edge swipes anchor the shrunken content's right edge 8dp from the
 *    screen edge; RIGHT-edge swipes stay centered (AOSP asymmetry)
 *  - vertical follow: deceleration-interpolated touch-Y delta, capped at half
 *    a screen of travel, scaled to the slack before the 8dp display margin
 *
 * Post-commit is ours, not AOSP's fade (owner 2026-12-22): the page leaves
 * the way it came, by the right edge and opaque, so its cover is never seen
 * through another one. It goes from the pose the finger left it in, at that
 * scale; a button back slides it out whole. The activity finishes only after
 * both the slide and the bar's spatial spring have settled, preserving the
 * final hand-off pose.
 *
 * A page that grew out of a piece of the page under it ([PagePiece]) goes back into it after the commit instead of
 * sliding out, as long as the piece is still there.
 *
 * The whole gesture is CONSUMED, so the system's window-level animation —
 * which would scale the bar too — never engages. Activities stay Activities.
 *
 * Except in the shell's detail column ([DetailHostMode.Pane]): there is no
 * window of its own to collapse — the pane's NavDisplay pops stacked entries
 * with its own predictive pop, and the shell closes the column — so the
 * handler is disabled and the state stays idle.
 */
@Stable
class DetailBackCollapseState internal constructor(
    /** The piece of the page under it this one grew out of: it goes back there. */
    internal val piece: PagePiece? = null,
) {
    /**
     * Gesture progress (0..1), tracked 1:1 with the finger DURING the
     * gesture (platform behaviour — no smoothing between finger and pixels);
     * springs run only on release (cancel settle).
     */
    internal val chased = Animatable(0f)

    /** Current scrub progress for consumers (bar morph). */
    val progress: Float
        get() = chased.value

    /** Raw finger Y delta from gesture start, px. Applied un-sprung, like AOSP. */
    internal var touchYDelta by mutableFloatStateOf(0f)

    internal var swipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    /** Post-commit slide (0..1): from the pose at the commit to just past the right edge. */
    internal val exit = Animatable(0f)

    /**
     * How far the page is collapsed: the gesture's progress, then the progress it was let go at; on its way back
     * into its [piece] it comes out of that pose. After the commit [chased] runs on to 1 for the bar alone.
     */
    internal val pageProgress: Float
        get() = when {
            !committed -> chased.value
            goesHome -> progressAtCommit * (1f - exit.value).coerceAtLeast(0f)
            else -> progressAtCommit
        }

    private var progressAtCommit = 0f

    internal fun commit(home: Boolean = false) {
        progressAtCommit = chased.value
        goesHome = home
        committed = true
        gestureActive = false
    }

    /**
     * True from the first gesture sample until its cancel spring has settled.
     * Enter choreography observes this local owner state instead of the global
     * cross-window bridge, whose Idle value can be restored by another window.
     */
    internal var gestureActive by mutableStateOf(false)

    /** Terminal for this Activity instance: once a back commits it never resets. */
    internal var committed by mutableStateOf(false)
        private set

    /** Committed, on the way back into [piece]. */
    internal var goesHome by mutableStateOf(false)
        private set

    internal var buttonBack: () -> Unit = {}

    /**
     * The page's OWN back affordance (the header arrow): runs the same commit
     * choreography as a system back, without going through the window's back
     * dispatcher — where an open Now Playing side panel ranks first and would
     * take the tap. System back keeps that ranking.
     */
    fun requestBack() = buttonBack()
}

/**
 * Serialises a cancelled gesture's host-scope settle with the next back
 * operation. Animatable cancels an in-flight mutation when another starts; if
 * an old cancel settle is allowed to touch the same Animatable after a button
 * commit begins, it can cancel that commit and swallow the first back press.
 */
internal class DetailBackOperationGuard {
    private var generation = 0L
    private var cancelSettleJob: Job? = null
    private var committed = false
    private var finishDispatched = false

    suspend fun beginOperation(): Long {
        // Invalidate the old owner's completion before cancelling it. Even a
        // non-cooperative settle can no longer publish Idle for this operation.
        val owner = ++generation
        cancelSettleJob?.cancelAndJoin()
        cancelSettleJob = null
        return owner
    }

    fun launchCancelSettle(
        scope: CoroutineScope,
        owner: Long,
        settle: suspend () -> Unit,
        onSettled: () -> Unit,
    ) {
        cancelSettleJob = scope.launch {
            settle()
            currentCoroutineContext().ensureActive()
            if (generation == owner && !committed) onSettled()
        }
    }

    fun markCommitted() {
        committed = true
    }

    fun launchCommit(
        scope: CoroutineScope,
        settle: suspend () -> Unit,
        onFinish: () -> Unit,
    ): Job = scope.launch {
        try {
            settle()
        } finally {
            dispatchFinishOnce(onFinish)
        }
    }

    fun dispatchFinishOnce(onFinish: () -> Unit) {
        if (finishDispatched) return
        finishDispatched = true
        onFinish()
    }

    fun recoverCancellation(
        onCommittedCancellation: () -> Unit,
        onGestureCancellation: () -> Unit,
    ) {
        if (committed) onCommittedCancellation() else onGestureCancellation()
    }
}

@Composable
fun rememberDetailBackCollapse(
    onBack: () -> Unit,
    bridgeToShell: Boolean = false,
): DetailBackCollapseState {
    val context = LocalContext.current
    // The shell's detail column (Pane) and Nav3 full-screen stack (Nav3) own their
    // own predictive back through NavDisplay; pages composed there must not register
    // a competing consuming handler.
    val windowHosted = LocalDetailHostMode.current == DetailHostMode.Window
    val piece = if (windowHosted) rememberWindowPiece() else null
    val state = remember { DetailBackCollapseState(piece) }
    val operationGuard = remember { DetailBackOperationGuard() }
    val scope = rememberCoroutineScope()
    val currentOnBack by rememberUpdatedState(onBack)
    val settleSpec = YoinMotion.predictiveBackSettleSpring<Float>()
    val commitSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val exitSpec = YoinMotion.pageSlideOutSpring()
    val store = remember(context) {
        (context.applicationContext as YoinApplication).container.experienceSessionStore
    }

    // The window this page's back reveals (stamped at launch), whose frozen
    // animations must restart before any of it is seen.
    val beneathWindow = remember(context) {
        context.findActivityOrNull()?.intent?.detailBeneathWindowKey() ?: CoveredWindowAnimationGate.AnyWindow
    }

    // Keep the detail window translucent for its whole lifetime. Converting it
    // to opaque lets WM stop and discard the shell surface underneath. On the
    // first predictive-back frame, setTranslucent(true) cannot recreate and
    // present that surface before the 1:1 card transform exposes it, leaving a
    // black ring for several frames. A normal app has no atomic cross-window
    // transaction that can wake the shell and move this content together, so
    // keeping the already-rendered shell surface alive is the only path that
    // preserves both the destination preview and direct finger tracking.

    // Button, gesture and header-arrow commits share the same settle. The
    // detail stays translucent, so its actual source window is already live.
    suspend fun commit() {
        operationGuard.markCommitted()
        state.commit(home = piece?.there == true)
        store.windowBeneathRevealed.value = beneathWindow
        if (bridgeToShell) {
            store.detailBackPhase.value = DetailBackPhase.Committed
            store.setDetailChromeActive(false)
        }
        // Finish both the page's slide and the bar's spatial motion before
        // handing the window back: a 140 ms timer used to dispose the bar
        // mid-spring.
        operationGuard.launchCommit(
            scope = scope,
            settle = {
                coroutineScope {
                    launch { state.chased.animateTo(1f, commitSpec) }
                    // Page gone: only the bar is left, over its identical
                    // (shadowless) twin beneath, so the system dissolve
                    // after finish() has nothing visible to animate.
                    launch { state.exit.animateTo(1f, if (state.goesHome) commitSpec else exitSpec) }
                }
                if (piece != null) {
                    // Over its place, pixel for pixel: the piece itself is back before the page goes.
                    piece.lifted = false
                    if (state.goesHome) repeat(PieceBackFrames) { withFrameNanos { } }
                }
            },
            onFinish = { currentOnBack() },
        ).join()
    }
    SideEffect {
        state.buttonBack = {
            if (windowHosted && !state.committed) {
                scope.launch {
                    // Joins a running cancel settle first, like a button back.
                    operationGuard.beginOperation()
                    state.exit.snapTo(0f)
                    commit()
                }
            }
        }
    }

    if (piece != null) {
        DisposableEffect(piece) {
            onDispose { if (context.findActivityOrNull()?.isChangingConfigurations != true) PagePieces.done(piece) }
        }
    }

    // The detail is gone (finished, or recreated): it reveals nothing any more. Only its own reveal is cleared —
    // the page beneath may already be revealing the next window down.
    DisposableEffect(store, beneathWindow) {
        onDispose { store.windowBeneathRevealed.compareAndSet(beneathWindow, null) }
    }

    PredictiveBackHandler(enabled = windowHosted) { events ->
        if (state.committed) {
            events.collect { }
            return@PredictiveBackHandler
        }
        var initialTouchY = Float.NaN
        var sawGesture = false
        var operationOwner: Long? = null
        try {
            // A quick button-back can arrive while the previous gesture's
            // cancel spring is still running. Join that settle before touching
            // either Animatable, then synchronously take the slide back to rest.
            operationOwner = operationGuard.beginOperation()
            state.exit.snapTo(0f)
            events.collect { event ->
                if (!sawGesture) {
                    sawGesture = true
                    state.gestureActive = true
                    store.windowBeneathRevealed.value = beneathWindow
                    if (bridgeToShell) store.detailBackPhase.value = DetailBackPhase.Gesture
                }
                if (initialTouchY.isNaN()) initialTouchY = event.touchY
                state.swipeEdge = event.swipeEdge
                state.touchYDelta = event.touchY - initialTouchY
                // Direct 1:1 tracking, like the platform: the eased progress
                // IS the pose. No smoothing between finger and pixels.
                state.chased.snapTo(
                    YoinMotion.backGestureEasing.transform(event.progress),
                )
                if (bridgeToShell) {
                    store.detailBackProgress.floatValue = state.chased.value
                    store.detailBackTouchYDelta.floatValue = state.touchYDelta
                }
            }
            commit()
        } catch (e: CancellationException) {
            operationGuard.recoverCancellation(
                onCommittedCancellation = {
                    // A second back may cancel this handler's wait, but must
                    // not cut the visible settle short. The host-owned commit
                    // job finishes exactly once, including on host disposal.
                },
                onGestureCancellation = {
                    val owner = operationOwner
                    if (owner != null && state.gestureActive) {
                        // The handler coroutine is already dying; settle on the
                        // host scope. This job never touches [exit] (pre-commit
                        // exit is already zero), so it cannot cancel a later
                        // button commit. Generation guards its final Idle write.
                        operationGuard.launchCancelSettle(
                            scope = scope,
                            owner = owner,
                            settle = {
                                state.chased.animateTo(0f, settleSpec) {
                                    if (bridgeToShell) store.detailBackProgress.floatValue = value
                                }
                            },
                            onSettled = {
                                store.windowBeneathRevealed.compareAndSet(beneathWindow, null)
                                state.touchYDelta = 0f
                                if (bridgeToShell) store.detailBackTouchYDelta.floatValue = 0f
                                state.gestureActive = false
                                if (bridgeToShell && store.detailBackPhase.value == DetailBackPhase.Gesture) {
                                    store.detailBackPhase.value = DetailBackPhase.Idle
                                }
                            },
                        )
                    }
                }
            )
            throw e
        }
    }
    return state
}

/**
 * ARR high-refresh vote for the detail window while any of its cross-window
 * motion is live: the back-collapse scrub, the post-commit slide out, or the
 * enter slide-in. Post-release settles have no touch boost, so without the
 * vote they pace at ARR-Normal (60Hz) on a 120Hz panel.
 */
@Composable
fun rememberDetailMotionFrameRateModifier(
    back: DetailBackCollapseState,
    intro: DetailEnterIntroState,
): Modifier {
    val active by remember(back, intro) {
        derivedStateOf {
            back.chased.value > 0.001f ||
                back.exit.value > 0.001f ||
                (intro.pageVisible && intro.slide.value > 0.001f)
        }
    }
    return Modifier.voteHighFrameRate(active)
}

/**
 * The AOSP-mapped content transform. Apply to the page content container —
 * and ONLY the content; the bottom bar must stay outside. All values are read
 * in the layer block, so gesture frames never recompose the page.
 */
fun Modifier.detailBackCollapseTransform(state: DetailBackCollapseState): Modifier =
    graphicsLayer {
        val p = state.pageProgress
        val exit = state.exit.value
        if (p <= 0f && (exit <= 0f || state.goesHome)) {
            return@graphicsLayer
        }

        val scale = 1f - (1f - BackMotionTokens.PopPageScaleTarget) * p
        scaleX = scale
        scaleY = scale

        val marginPx = DisplayBoundsMarginDp * density
        // Horizontal: LEFT-edge swipes anchor the scaled content's right edge
        // 8dp from the screen edge; RIGHT-edge swipes stay centered.
        val dxTarget = if (state.swipeEdge == BackEventCompat.EDGE_LEFT) {
            size.width * (1f - BackMotionTokens.PopPageScaleTarget) / 2f - marginPx
        } else {
            0f
        }
        val released = dxTarget * p
        // Scaled about its centre, the page is clear of the window once its
        // left edge, not its centre, has passed the right one.
        val gone = size.width * (1f + scale) / 2f
        translationX = if (state.goesHome) released else released + (gone - released) * exit

        // Vertical follow (AOSP getYOffset): decelerated ratio of the raw
        // finger travel, capped at half a screen, scaled to the slack the
        // shrunken content has before hitting the 8dp margin.
        val rawDy = state.touchYDelta
        if (rawDy != 0f) {
            val halfH = size.height / 2f
            val ratio = min(halfH, abs(rawDy)) / halfH
            val decelerated = 1f - (1f - ratio) * (1f - ratio)
            val maxShift = max(0f, (size.height - size.height * scale) / 2f - marginPx)
            translationY = maxShift * decelerated * (if (rawDy < 0f) -1f else 1f)
        }

        shape = RoundedCornerShape(BackMotionTokens.PopPageCornerRadius * p)
        // Leaving, too: whatever the page keeps off its left edge (an album's other tab) would ride in as the
        // page rides out.
        clip = p > 0f || exit > 0f
    }

/** AOSP `displayBoundsMargin` (8dp) — content never passes this margin. */
private const val DisplayBoundsMarginDp = 8f

/** The piece under it is drawn again within these. */
private const val PieceBackFrames = 2
