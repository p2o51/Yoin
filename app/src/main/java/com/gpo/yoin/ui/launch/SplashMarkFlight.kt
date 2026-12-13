package com.gpo.yoin.ui.launch

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import java.lang.ref.WeakReference
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.YoinMarkFrameworkArms
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.resolveMotionProfile

/**
 * The launch splash's way out ([LaunchSplash]): its mark flies into Home's header mark while the splash
 * surface fades, or — no mark to land on, reduced motion — the splash just fades.
 */
internal object SplashMarkFlight {
    /** splash_yoin_mark.xml's framing: the mark's 1024 box, scaled this much in the icon's 1024 viewport… */
    const val MarkScale = 0.66f

    /** …about this point of it, which lands on the viewport's centre. */
    const val MarkPivotX = 492f
    const val MarkPivotY = 496f

    private const val FlightMs = 560L
    private const val FadeMs = 220L

    /** The splash icon's drawable is this much bigger than the circle that shows it (288dp / 192dp). */
    const val IconOverCircle = 1.5f

    /** Frames the flown mark stays over Home's after landing, until Home's has surely drawn. */
    private const val OverlayLingerFrames = 3

    /** At most this long for the splash's bloom to finish before the flight takes the mark. */
    private const val MaxBloomWaitMs = 400L

    /** The system didn't hand the splash over this long after the app drew: Home blooms on its own. */
    private const val ExitListenerGraceMs = 1_000L

    // Material 3 "emphasized" (as a cubic): eases off the splash, then a long settle into the header. (The
    // decelerate variant left the splash in a single jump.)
    private val FlightEasing = PathInterpolator(0.2f, 0f, 0f, 1f)

    private var exitSeen = false

    // Weak: an activity recreated under the splash must not stay reachable through it.
    private var standIn: WeakReference<View>? = null

    /** Hooks [splash]'s exit for a fresh launch of [activity]. */
    fun install(activity: Activity, splash: SplashScreen) {
        exitSeen = false
        removeStandIn()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Above the content, below the system's copy of the splash (added later).
            val decor = activity.window.decorView as? ViewGroup
            val view = SplashStandInView(activity)
            val fill = ViewGroup.LayoutParams.MATCH_PARENT
            decor?.addView(view, ViewGroup.LayoutParams(fill, fill))
            standIn = WeakReference(view)
        }
        splash.setOnExitAnimationListener { provider -> exit(activity, provider) }
    }

    private fun removeStandIn(fadeMs: Long = 0L) {
        val view = standIn?.get()
        standIn = null
        if (view == null) return
        val detach = { (view.parent as? ViewGroup)?.removeView(view) }
        if (fadeMs <= 0L || !ValueAnimator.areAnimatorsEnabled()) {
            detach()
        } else {
            view.animate().alpha(0f).setDuration(fadeMs).withEndAction { detach() }.start()
        }
    }

    /**
     * The splash's keep-condition just let go: if the system never hands the splash over (some launches
     * skip the exit listener and take the splash away themselves), Home's mark must not wait for a flight
     * that won't come.
     */
    fun onReleased(anchor: View) {
        debugLog("released")
        anchor.postDelayed(
            {
                if (!exitSeen) {
                    // The system took its splash away itself: the stand-in goes as a splash would.
                    removeStandIn(FadeMs)
                    LaunchSplash.skip()
                }
            },
            ExitListenerGraceMs,
        )
    }

    private fun exit(activity: Activity, provider: SplashScreenViewProvider) {
        exitSeen = true
        debugLog("exit")
        // The system's copy is up over it now.
        provider.view.postOnAnimation { removeStandIn() }
        // The splash is ours now and stays over the app, which draws beneath it, until Home has its feed.
        awaitHome(provider.view) { leave(activity, provider) }
    }

    /**
     * Runs [then] once Home's feed has been drawn under the splash — or once it's clear Home isn't what
     * shows (the landing, another screen), or after [LaunchSplash.HoldLimitMs] since the launch.
     */
    private fun awaitHome(view: View, then: () -> Unit) {
        var frames = 0
        var readyFrames = 0
        val check = object : Runnable {
            override fun run() {
                frames += 1
                if (LaunchSplash.homeReady) readyFrames += 1
                val done = !LaunchSplash.coversHome ||
                    // A frame for the feed to be laid out and drawn after it was composed.
                    readyFrames >= 2 ||
                    (!LaunchSplash.homeShown && frames > 2) ||
                    LaunchSplash.sinceLaunchMs() >= LaunchSplash.HoldLimitMs
                if (done) {
                    debugLog("home ready=${LaunchSplash.homeReady} frames=$frames")
                    then()
                } else {
                    view.postOnAnimation(this)
                }
            }
        }
        check.run()
    }

    private fun leave(activity: Activity, provider: SplashScreenViewProvider) {
        val target = LaunchSplash.markTarget.takeIf { LaunchSplash.coversHome }
        val icon = runCatching { provider.iconView }.getOrNull()
        val decor = activity.window.decorView as? ViewGroup
        val start = icon?.let(::markBoxOf)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            debugLog("exit=cut")
            LaunchSplash.skip()
            provider.remove()
            return
        }
        if (target == null || icon == null || start == null || decor == null || reducedMotion(activity) ||
            !target.box.isOnScreen(decor)
        ) {
            debugLog("exit=fade target=${target != null} icon=${start != null}")
            // Home's mark blooms on its own under the fading splash.
            LaunchSplash.skip()
            fade(provider)
            return
        }
        val bloomLeft = provider.iconAnimationStartMillis + provider.iconAnimationDurationMillis -
            System.currentTimeMillis()
        val wait = bloomLeft.coerceIn(0L, MaxBloomWaitMs)
        debugLog("exit=fly wait=$wait from=$start to=${target.box}")
        provider.view.postDelayed({ fly(decor, provider, icon, start, target) }, wait)
    }

    private fun fly(
        decor: ViewGroup,
        provider: SplashScreenViewProvider,
        icon: View,
        start: RectF,
        target: LaunchSplash.MarkTarget,
    ) {
        val overlay = SplashMarkFlightView(decor.context, start, target)
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        decor.addView(overlay, ViewGroup.LayoutParams(fill, fill))
        // The overlay draws the splash's mark pixel for pixel over it; the splash's own goes a frame later,
        // so no frame is without one.
        overlay.postOnAnimation { icon.visibility = View.INVISIBLE }
        val splashView = provider.view
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FlightMs
            // Eased per property below.
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedFraction
                // Home's mark as it is now (a palette landing mid-flight recolours it).
                LaunchSplash.markTarget?.let(overlay::retarget)
                overlay.travel = FlightEasing.getInterpolation(t)
                overlay.recolor = smooth(0.15f, 0.85f, t)
                // The splash surface gives way to Home over the first 40% of the flight (~220 ms).
                splashView.alpha = 1f - smooth(0f, 0.4f, t)
                overlay.invalidate()
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        // Home's mark shows on the next frame, under the overlay's identical one; the
                        // overlay leaves a couple of frames later (two identical marks show as one).
                        LaunchSplash.land()
                        afterFrames(overlay, OverlayLingerFrames) {
                            decor.removeView(overlay)
                            provider.remove()
                        }
                    }
                },
            )
            start()
        }
    }

    private fun afterFrames(view: View, frames: Int, block: () -> Unit) {
        if (frames <= 0) block() else view.postOnAnimation { afterFrames(view, frames - 1, block) }
    }

    private fun fade(provider: SplashScreenViewProvider) {
        val splashView = provider.view
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = FadeMs
            interpolator = FlightEasing
            addUpdateListener { splashView.alpha = it.animatedValue as Float }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = provider.remove()
                },
            )
            start()
        }
    }

    /** The mark's 1024 box inside the splash's icon view, in window px. */
    private fun markBoxOf(icon: View): RectF? {
        if (icon.width <= 0 || icon.height <= 0) return null
        val loc = IntArray(2)
        icon.getLocationInWindow(loc)
        val drawn = (icon as? ImageView)?.drawable
        if (drawn != null && drawn.bounds.width() > 0) {
            // An image view (the compat splash before API 31): exactly where it draws the icon.
            val bounds = RectF(drawn.bounds)
            icon.imageMatrix.mapRect(bounds)
            bounds.offset(loc[0] + icon.paddingLeft.toFloat(), loc[1] + icon.paddingTop.toFloat())
            return RectF().also { markBoxIn(bounds.left, bounds.top, minOf(bounds.width(), bounds.height()), it) }
        }
        // The system's own (API 31+, a surface): the view is the icon's visible circle, and the icon is drawn
        // half as big again around it, as an adaptive icon's safe zone (288dp around a 192dp circle).
        val w = icon.width * icon.scaleX
        val h = icon.height * icon.scaleY
        val side = minOf(w, h) * IconOverCircle
        return RectF().also { markBoxIn(loc[0] + (w - side) / 2f, loc[1] + (h - side) / 2f, side, it) }
    }

    /** Sets [out] to the mark's 1024 box for a splash icon [side] px square at ([left], [top]). */
    fun markBoxIn(left: Float, top: Float, side: Float, out: RectF) {
        val unit = side / VIEWPORT
        val markLeft = left + (VIEWPORT / 2f - MarkPivotX * MarkScale) * unit
        val markTop = top + (VIEWPORT / 2f - MarkPivotY * MarkScale) * unit
        val markSide = VIEWPORT * MarkScale * unit
        out.set(markLeft, markTop, markLeft + markSide, markTop + markSide)
    }

    private fun androidx.compose.ui.geometry.Rect.isOnScreen(decor: View): Boolean =
        width > 0f && height > 0f && left >= -width && top >= -height &&
            right <= decor.width + width && bottom <= decor.height + height

    /** Low RAM, power saving or "remove animations": the splash fades instead of flying (MotionProfile). */
    private fun reducedMotion(context: Context): Boolean = resolveMotionProfile(
        lowRamDevice = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true,
        powerSaveEnabled = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true,
        hasHighPressure = false,
        animatorDurationScale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ),
    ) != MotionProfile.Full

    private fun smooth(from: Float, to: Float, t: Float): Float {
        val x = ((t - from) / (to - from)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun debugLog(message: String) = LaunchSplash.debugLog(message)
}

/**
 * The mark in flight: Home's header mark ([com.gpo.yoin.ui.component.YoinMark]'s paths, arms at rest)
 * drawn into a box that travels from the splash icon's [start] to [target]'s, its arms turning from the
 * launcher's brand colours to the ones Home's wear.
 */
@SuppressLint("ViewConstructor")
internal class SplashMarkFlightView(
    context: Context,
    private val start: RectF,
    target: LaunchSplash.MarkTarget,
) : View(context) {
    private val end = RectF()
    private var toColors: List<Int> = emptyList()
    private var toLine = Color.WHITE

    /** 0 at the splash icon, 1 on Home's mark. */
    var travel = 0f

    /** 0 brand colours, 1 Home's. */
    var recolor = 0f

    /** Lands on [target]'s box, in its colours. */
    fun retarget(target: LaunchSplash.MarkTarget) {
        end.set(target.box.left, target.box.top, target.box.right, target.box.bottom)
        toColors = target.armColors
        toLine = target.lineColor
    }

    private val box = RectF()
    private val painter = FlatMarkPainter()

    init {
        retarget(target)
        // Never takes a touch meant for the splash or Home beneath it.
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        box.set(
            lerp(start.left, end.left, travel),
            lerp(start.top, end.top, travel),
            lerp(start.right, end.right, travel),
            lerp(start.bottom, end.bottom, travel),
        )
        painter.draw(canvas, box, ColorUtils.blendARGB(Color.WHITE, toLine, recolor)) { i ->
            ColorUtils.blendARGB(BrandColors[i], toColors.getOrElse(i) { BrandColors[i] }, recolor)
        }
    }

    private companion object {
        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    }
}

/**
 * The splash's mark as the system draws it, standing in under the system splash from the first frame
 * (API 31+): when the system hands its splash over to the app, it sometimes takes its own window away a
 * frame before the app's copy has drawn, and for that frame the app's window showed — Home's header on a
 * bare page, a flash. With this beneath, that frame looks like the splash it sits between. Gone once the
 * copy is up ([SplashMarkFlight]).
 */
internal class SplashStandInView(context: Context) : View(context) {
    private val background = context.getColor(R.color.yoin_splash_background)

    // The splash's own static artwork (the bloom's last frame), as the system draws it: no Compose on the
    // first frame's path.
    private val mark = context.getDrawable(R.drawable.splash_yoin_mark)
    private val iconSide = SplashCircleDp * SplashMarkFlight.IconOverCircle * resources.displayMetrics.density

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(background)
        // The system centres the icon in the window: a 288dp drawable around a 192dp circle (no icon background).
        val left = ((width - iconSide) / 2f).toInt()
        val top = ((height - iconSide) / 2f).toInt()
        mark?.setBounds(left, top, left + iconSide.toInt(), top + iconSide.toInt())
        mark?.draw(canvas)
    }

    private companion object {
        const val SplashCircleDp = 192f
    }
}

private const val VIEWPORT = 1024f

/** splash_yoin_mark.xml's arm colours: pink, violet, navy. */
private val BrandColors = intArrayOf(0xFFFF59CD.toInt(), 0xFF9113FF.toInt(), 0xFF192396.toInt())

/** Draws the flat mark (arms at rest) into a box that stands for its 1024 view space. */
private class FlatMarkPainter {
    private class Arm(val fill: Path, val line: Path, val lineWidth: Float)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun draw(canvas: Canvas, box: RectF, lineColor: Int, armColor: (Int) -> Int) {
        val unit = box.width() / VIEWPORT
        val save = canvas.save()
        canvas.translate(box.left, box.top)
        canvas.scale(unit, unit)
        Arms.forEachIndexed { i, arm ->
            fill.color = armColor(i)
            canvas.drawPath(arm.fill, fill)
            if (arm.lineWidth > 0f) {
                stroke.color = lineColor
                stroke.strokeWidth = arm.lineWidth
                canvas.drawPath(arm.line, stroke)
            } else {
                fill.color = lineColor
                canvas.drawPath(arm.line, fill)
            }
        }
        canvas.restoreToCount(save)
    }

    private companion object {
        val Arms: List<Arm> by lazy {
            YoinMarkFrameworkArms.map { (fill, line, width) -> Arm(fill, line, width) }
        }
    }
}
