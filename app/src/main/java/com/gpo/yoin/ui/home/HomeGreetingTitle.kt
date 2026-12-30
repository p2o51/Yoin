package com.gpo.yoin.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.highlight.HomeGreetingSlot
import com.gpo.yoin.data.highlight.HomeGreetingStore
import com.gpo.yoin.ui.component.YoinArmTransform
import com.gpo.yoin.ui.component.YoinMark
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.smoothstep
import com.gpo.yoin.ui.home.edit.HomeEditHeaderTitle
import com.gpo.yoin.ui.home.edit.homeEditHeaderIcon
import com.gpo.yoin.ui.launch.LaunchSplash
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRoundedDisplay
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/*
 * Home's header title (owner 2026-10-09, prototype artifact GWEBwdavGiwS1ngqmcqTyF;
 * one row since 2026-11-27): "Home" on the left, the small greeting for the
 * time of day on the right of the same row (right-aligned, two lines at most),
 * both in the rounded cut of Google Sans Flex. On a cold start the Yoin mark
 * blooms where the title sits, then spins away; "Home" rises in behind it and
 * the greeting follows a beat later. Returning to Home never replays it.
 */

/** The four greetings, by the hour. */
internal enum class HomeDayPart { Morning, Noon, Afternoon, Evening }

/** 5–11 morning, 11–13 noon, 13–18 afternoon, the rest evening. */
internal fun homeDayPartAt(hour: Int): HomeDayPart = when (hour) {
    in 5 until 11 -> HomeDayPart.Morning
    in 11 until 13 -> HomeDayPart.Noon
    in 13 until 18 -> HomeDayPart.Afternoon
    else -> HomeDayPart.Evening
}

/** The day part of a date: past midnight it is evening still, but another day's line ([HomeGreetingStore.cachedFor]). */
private data class HomeDayMoment(val part: HomeDayPart, val date: LocalDate)

private fun homeDayMomentNow(): HomeDayMoment =
    LocalDateTime.now().let { HomeDayMoment(homeDayPartAt(it.hour), it.toLocalDate()) }

/**
 * The day part now, moving on by itself at the top of each hour — and read again as the app comes back to
 * the foreground: the wait below runs on uptime, which stands still while the device sleeps.
 */
@Composable
private fun rememberHomeDayMoment(): HomeDayMoment {
    var moment by remember { mutableStateOf(homeDayMomentNow()) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { moment = homeDayMomentNow() }
    LaunchedEffect(Unit) {
        while (true) {
            val now = LocalTime.now()
            val nextHour = now.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            val wait = ChronoUnit.MILLIS.between(now, nextHour).let { if (it <= 0) it + 86_400_000 else it }
            delay(wait + 500)
            moment = homeDayMomentNow()
        }
    }
    return moment
}

/** Plays once per process: a cold start, not a return to Home or a rotation. */
private object HomeIntroLatch {
    @Volatile
    var played: Boolean = false
}

/** True while the cold-start bloom plays: the Memories bubble's mark waits for it. */
internal val HomeIntroRunning = mutableStateOf(false)

/**
 * The intro's values, all 0 → 1. At rest (played, or reduced motion) everything is 1.
 *
 * [fromSplash]: the launch splash is still up and its mark will fly into this one (LaunchSplash). The
 * arms start open, the mark unseen ([markHidden]) until the flown one lands on it; then the intro carries
 * on from the open mark. If the splash goes another way, the intro plays its own bloom after all.
 */
@Stable
internal class HomeIntro(atRest: Boolean, val fromSplash: Boolean = false) {
    val arms = List(3) { Animatable(if (atRest || fromSplash) 1f else 0f) }
    val exit = Animatable(if (atRest) 1f else 0f)
    val fade = Animatable(if (atRest) 1f else 0f)
    val greeting = Animatable(if (atRest) 1f else 0f)
    val title = Animatable(if (atRest) 1f else 0f)
    var markShown by mutableStateOf(!atRest)
    var markHidden by mutableStateOf(fromSplash)
}

// The bloom: each arm springs open a beat after the last, with a little overshoot.
private const val ArmStaggerMs = 70L
private const val ExitAtMs = 950L
private const val TitleAfterExitMs = 100L
private const val GreetingAfterTitleMs = 80L

// After the splash's mark lands here, the open mark holds this long before it spins away (the bloom
// already happened on the splash; the bloom path holds about as long after its arms settle).
private const val LandedHoldMs = 260L

// The splash hands over within this (LaunchSplash.HoldLimitMs plus its flight); past it, bloom anyway.
private const val SplashHandOffTimeoutMs = 4_000L

// Home reports loading as motion pressure (AdaptiveReduced) and clears it a frame
// after the feed arrives, so the header usually composes under it: wait this long
// for it to clear before treating the profile as a real reduce-motion device.
private const val PressureClearTimeoutMs = 400L

@Composable
private fun rememberHomeIntro(): HomeIntro {
    val preview = LocalInspectionMode.current
    val intro = remember {
        val atRest = HomeIntroLatch.played || preview
        HomeIntro(atRest = atRest, fromSplash = !atRest && LaunchSplash.coversHome)
    }
    val profile by rememberUpdatedState(LocalMotionProfile.current)
    val spatial = YoinMotion.defaultSpatialSpec<Float>()
    val effects = YoinMotion.defaultEffectsSpec<Float>()
    LaunchedEffect(intro) {
        if (!intro.markShown) return@LaunchedEffect
        HomeIntroLatch.played = true
        HomeIntroRunning.value = true
        try {
            playHomeIntro(intro, { profile }, spatial, effects)
        } finally {
            HomeIntroRunning.value = false
        }
    }
    return intro
}

private suspend fun playHomeIntro(
    intro: HomeIntro,
    profile: () -> MotionProfile,
    spatial: FiniteAnimationSpec<Float>,
    effects: FiniteAnimationSpec<Float>,
) {
    run {
        if (intro.fromSplash) {
            val phase = withTimeoutOrNull(SplashHandOffTimeoutMs) {
                snapshotFlow { LaunchSplash.phase }.first { it != LaunchSplash.Phase.Waiting }
            }
            if (phase == LaunchSplash.Phase.Landed) {
                // The splash's bloom was this mark's: hold the open mark, then on to the title.
                intro.markHidden = false
                delay(LandedHoldMs)
                playHomeIntroExit(intro, spatial, effects)
                return
            }
            // No flight: the mark blooms here as ever, from closed.
            intro.arms.forEach { it.snapTo(0f) }
            intro.markHidden = false
        }
        val full = withTimeoutOrNull(PressureClearTimeoutMs) {
            snapshotFlow { profile() }.first { it == MotionProfile.Full }
        }
        if (full == null) {
            // Reduce motion (low RAM, power saver): the title and the greeting are simply there.
            (intro.arms + listOf(intro.exit, intro.fade, intro.greeting, intro.title)).forEach { it.snapTo(1f) }
            intro.markShown = false
            return
        }
        coroutineScope {
            intro.arms.forEachIndexed { i, arm ->
                launch {
                    delay(i * ArmStaggerMs)
                    arm.animateTo(1f, YoinMotion.homeIntroBloomSpring())
                }
            }
            delay(ExitAtMs)
            playHomeIntroExit(intro, spatial, effects)
        }
    }
}

/** The mark spins away and fades; "Home" rises in behind it, the greeting a beat later. */
private suspend fun playHomeIntroExit(
    intro: HomeIntro,
    spatial: FiniteAnimationSpec<Float>,
    effects: FiniteAnimationSpec<Float>,
) {
    coroutineScope {
        launch { intro.exit.animateTo(1f, spatial) }
        launch { intro.fade.animateTo(1f, effects) }
        delay(TitleAfterExitMs)
        launch { intro.title.animateTo(1f, spatial) }
        delay(GreetingAfterTitleMs)
        intro.greeting.animateTo(1f, spatial)
    }
    intro.markShown = false
}

/** A greeting that stands in for the time-of-day / on-device one: previews and review renders only. */
internal val LocalHomeGreetingOverride = staticCompositionLocalOf<String?> { null }

/** Maps Home's four day parts onto the three pre-generated on-device greeting slots. */
internal fun HomeDayPart.toGreetingSlot(): HomeGreetingSlot = when (this) {
    HomeDayPart.Morning -> HomeGreetingSlot.MORNING
    HomeDayPart.Noon, HomeDayPart.Afternoon -> HomeGreetingSlot.AFTERNOON
    HomeDayPart.Evening -> HomeGreetingSlot.EVENING
}

/** The header's greeting and the cold-start intro both halves of the row play. */
@Stable
internal class HomeGreeting internal constructor(
    internal val intro: HomeIntro,
    val text: String,
    // The time of day it greets: the greeting comes back when this moves on (HomeGreetingAwayLatch).
    val dayPart: HomeDayPart = HomeDayPart.Morning,
)

/**
 * The greeting for now: an on-device one cached for this time of day and
 * account when the owner turned them on, else the plain time-of-day line.
 * Holds the cold-start intro the title and the greeting share.
 */
@Composable
internal fun rememberHomeGreeting(): HomeGreeting {
    val intro = rememberHomeIntro()
    val moment = rememberHomeDayMoment()
    val dayPart = moment.part
    val staticGreeting = when (dayPart) {
        HomeDayPart.Morning -> stringResource(R.string.home_greeting_morning)
        HomeDayPart.Noon -> stringResource(R.string.home_greeting_noon)
        HomeDayPart.Afternoon -> stringResource(R.string.home_greeting_afternoon)
        HomeDayPart.Evening -> stringResource(R.string.home_greeting_evening)
    }
    val preview = LocalInspectionMode.current
    val context = LocalContext.current
    val container = remember(context, preview) {
        if (preview) null else (context.applicationContext as? YoinApplication)?.container
    }
    val greetingsEnabled = container?.lyricHighlightProcessor?.greetingsEnabled?.collectAsState()?.value == true
    val cachedGreetings = container?.homeGreetingStore?.greetings?.collectAsState()?.value
    val activeProfileId = container?.profileManager?.activeProfileId?.collectAsState()?.value
    val override = LocalHomeGreetingOverride.current
    val text = if (override != null) {
        override
    } else if (greetingsEnabled && cachedGreetings != null) {
        container.homeGreetingStore.cachedFor(
            slot = dayPart.toGreetingSlot(),
            profileId = activeProfileId,
            isNoon = dayPart == HomeDayPart.Noon,
        ) ?: staticGreeting
    } else {
        staticGreeting
    }
    return remember(intro, text, dayPart) { HomeGreeting(intro, text, dayPart) }
}

/**
 * The row's left end: "Home" ("Edit Home" over it through edit mode's P, via
 * [HomeEditHeaderTitle]), where the Yoin mark blooms on a cold start.
 */
@Composable
internal fun HomeGreetingTitle(
    greeting: HomeGreeting,
    editProgress: () -> Float,
    onEnterEdit: () -> Unit,
    modifier: Modifier = Modifier,
    // Landscape handset: one step smaller again.
    compact: Boolean = false,
) {
    val intro = greeting.intro
    val typography = MaterialTheme.typography
    val titleStyle = (if (compact) typography.headlineSmall else typography.headlineMedium).rounded(display = true)
    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        HomeEditHeaderTitle(
            progress = editProgress,
            style = titleStyle,
            onEnterEdit = onEnterEdit,
            modifier = Modifier.graphicsLayer {
                val p = intro.title.value
                alpha = p
                translationY = (1f - p) * 16.dp.toPx()
            },
        )
        if (intro.markShown) {
            val scheme = MaterialTheme.colorScheme
            YoinMark(
                transforms = intro.arms.map { arm ->
                    val p = arm.value
                    YoinArmTransform(scale = p.coerceAtLeast(0f), rotationDeg = (1f - p) * -80f)
                },
                // Arm roles as in the launcher mark: tertiary, primary, secondary.
                colors = listOf(scheme.tertiary, scheme.primary, scheme.secondary),
                lineColor = Color.White,
                modifier = Modifier
                    .offset(x = (-2).dp)
                    // Keep the header at its resting height. The larger mark draws
                    // equally above and below it, including its flight target.
                    .height(48.dp)
                    .requiredSize(HomeIntroMarkSize)
                    .then(
                        if (intro.markHidden) {
                            // Where the launch splash's mark lands, and in which colours (LaunchSplash).
                            Modifier.onGloballyPositioned { coords ->
                                LaunchSplash.reportMark(
                                    LaunchSplash.MarkTarget(
                                        box = Rect(coords.positionInWindow(), coords.size.toSize()),
                                        armColors = listOf(scheme.tertiary, scheme.primary, scheme.secondary)
                                            .map { it.toArgb() },
                                        lineColor = Color.White.toArgb(),
                                    ),
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .graphicsLayer {
                        val e = intro.exit.value
                        translationX = -6.dp.toPx() * e
                        rotationZ = 70f * e
                        scaleX = 1f - 0.6f * e
                        scaleY = 1f - 0.6f * e
                        // Unseen until the splash's mark lands on it: read here, the landing redraws
                        // this on the very next frame.
                        val waiting = intro.markHidden && LaunchSplash.phase != LaunchSplash.Phase.Landed
                        alpha = if (waiting) 0f else 1f - intro.fade.value
                    },
            )
        }
    }
}

/**
 * The row's right side: the greeting, right-aligned against the account
 * button, on two lines at most (then an ellipsis). It fades out with the
 * header icons in edit mode ("Edit Home" overhangs into its place) and gives
 * way to whatever stands in the same span ([away], 0–1: Spotify's pill; the
 * Memories bubble in the tips' demo).
 *
 * With a [slide] (Home's header, the Memories bubble on), it is said once: when
 * the bubble's mark comes out it slides off to the right through its own right
 * edge (clipped there, never under the account button) and fades, and stays
 * away ([HomeGreetingAwayLatch]). Reduced motion: no slide, it just fades.
 */
@Composable
internal fun HomeGreetingLine(
    greeting: HomeGreeting,
    editProgress: () -> Float,
    modifier: Modifier = Modifier,
    away: () -> Float = { 0f },
    slide: HomeGreetingSlide? = null,
) {
    val intro = greeting.intro
    // Slid away, it is gone for TalkBack too.
    val slidAway by remember(slide) { derivedStateOf { slide != null && slide.progress.value >= 1f } }
    Text(
        text = greeting.text,
        // Balanced lines when it wraps: two even halves, not a long line over a word.
        style = MaterialTheme.typography.titleMedium.rounded().copy(lineBreak = LineBreak.Heading),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
        maxLines = HomeGreetingMaxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .homeEditHeaderIcon(editProgress)
            .then(if (slide != null) Modifier.clipRightEdge() else Modifier)
            .then(if (slidAway) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                val p = intro.greeting.value
                val gone = slide?.gone() ?: 0f
                alpha = p * (1f - away().coerceIn(0f, 1f)) * (1f - gone)
                translationY = (1f - p) * 12.dp.toPx()
                if (slide != null) translationX = slide.offsetPx(this, size.width)
            },
    )
}

/**
 * Home's greeting sliding away for good (owner 2026-11-30: 「首页问候语出现一次之后大概3s之后（吉祥物出来唤起胶囊）
 * 就可以往右移动隐藏」), 0 = in place, 1 = gone. It goes as the Memories bubble's mark comes out, right
 * through its own right edge (its full width; clipped there) and fading on the way. [titleStepPx] is how far
 * that mark has pushed the title right just now: the greeting keeps at least that far right, less the title's
 * breathing room ([HomeHeaderTitleBreathing]), so the title never catches it up, whatever the width — the
 * mark's expressive spring pushes faster than the greeting's own slide starts.
 */
@Stable
internal class HomeGreetingSlide(
    internal val progress: Animatable<Float, AnimationVector1D>,
    private val titleStepPx: Density.() -> Float,
) {
    /** Reduced motion: no slide, a fade. */
    internal var reduced by mutableStateOf(false)

    /** How far it has faded (0–1): from [HomeGreetingSlideFadeFrom] of the slide, gone by [HomeGreetingSlideFadeBy]. */
    internal fun gone(): Float {
        val s = progress.value.coerceIn(0f, 1f)
        return if (reduced) s else smoothstep(HomeGreetingSlideFadeFrom, HomeGreetingSlideFadeBy, s)
    }

    /**
     * Its shift right, px, for a greeting [widthPx] wide: the slide (its full width, out through the
     * right edge), and never less than the title's push past the breathing room.
     */
    internal fun offsetPx(density: Density, widthPx: Float): Float {
        if (reduced) return 0f
        return with(density) {
            maxOf(
                progress.value * (widthPx + HomeGreetingClipOverhang.toPx()),
                titleStepPx() - HomeHeaderTitleBreathing.toPx(),
            )
        }
    }
}

/**
 * Whether Home's greeting has slid away, process-wide: [awayFor] the day part it went in. It shows again
 * only when the day part moves on (a new greeting) or the app is opened afresh — a new process, which
 * starts this at null (owner 2026-12-01: 「换时段或者重新打开 App 时」). A trip to Library or Now Playing,
 * a rotation, or the app in the background for however long keep it away, unless the day part changed
 * meanwhile ([rememberHomeDayPart] reads the clock again as the app comes back).
 */
internal object HomeGreetingAwayLatch {
    var awayFor by mutableStateOf<HomeDayPart?>(null)
}

/** Sliding out through its right edge, it starts to fade this far in and is gone by [HomeGreetingSlideFadeBy]. */
private const val HomeGreetingSlideFadeFrom = 0.4f
private const val HomeGreetingSlideFadeBy = 1f

/**
 * The edge it slides out through sits this far past its box: the rounded cut's last glyph overhangs its
 * advance a little, and at rest nothing may be clipped. Inside the 8dp gap before the account button.
 */
private val HomeGreetingClipOverhang = 4.dp

/** Clips what is drawn at the right edge only: the slide goes out through it; the intro's rise isn't cut. */
private fun Modifier.clipRightEdge(): Modifier = drawWithContent {
    val right = size.width + HomeGreetingClipOverhang.toPx()
    clipRect(left = -size.width, top = -size.height, right = right, bottom = size.height * 2f) {
        this@drawWithContent.drawContent()
    }
}

/** The greeting wraps to this many lines at most beside "Home". */
internal const val HomeGreetingMaxLines = 2

private val HomeIntroMarkSize = 56.dp

/** The rounded Medium cut; [display] for the 24sp+ title (the display optical size). */
private fun TextStyle.rounded(display: Boolean = false) = copy(
    fontFamily = if (display) GoogleSansFlexRoundedDisplay else GoogleSansFlexRounded,
    fontWeight = FontWeight.Medium,
)

@Preview(showBackground = true, widthDp = 412)
@Composable
private fun HomeGreetingTitlePreview() {
    YoinTheme {
        val greeting = rememberHomeGreeting()
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeGreetingTitle(greeting = greeting, editProgress = { 0f }, onEnterEdit = {})
            HomeGreetingLine(greeting = greeting, editProgress = { 0f }, modifier = Modifier.weight(1f))
        }
    }
}
