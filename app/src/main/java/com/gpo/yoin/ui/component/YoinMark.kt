package com.gpo.yoin.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import com.gpo.yoin.shared.tidecode.TideMark

/**
 * Per-arm animation state for [YoinMark], expressed in the mark's native
 * 1024×1024 view space. Identity = the arm resting in its icon position.
 *
 * @param scale uniform scale about the shared hub ([PIVOT]).
 * @param rotationDeg rotation in degrees about the hub.
 * @param alpha 0..1 opacity for this arm (fill + line).
 * @param offsetX/offsetY translation in view-space units (used by the gravity
 *   jelly on the welcome page; the splash leaves these at 0).
 */
data class YoinArmTransform(
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val alpha: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

private data class MarkArm(
    val fill: Path,
    val line: Path,
    val lineStroke: Boolean,
    val lineWidth: Float,
)

private const val VIEWBOX = 1024f

/** Shared hub the three arms pivot around (where they meet, slightly above centre). */
private val PIVOT = Offset(512f, 500f)

/**
 * Exact vectors of the real Yoin app mark (the three abstract "arrows"),
 * exported from Figma (Design System / Icon) and matching
 * `res/drawable/ic_yoin_launcher_foreground.xml`. Arm order is fixed and indexes
 * into the [YoinMark] `colors` / `transforms` lists:
 *
 *   0 → "first" arm  (role: tertiary), white centre line is an 8-wide stroke
 *   1 → "violet" arm (role: primary),  white centre line is a filled sliver
 *   2 → "navy" arm   (role: secondary), white centre line is a 5-wide stroke
 *
 * The launch splash draws the same paths (res/drawable/splash_yoin_mark.xml,
 * generated from these) and so does its flight into Home's header
 * ([com.gpo.yoin.ui.launch.SplashMarkFlightView]): change them together.
 */
private val YoinMarkArmDefs: List<Triple<String, String, Float>> = listOf(
    Triple(
        "M172.678 401.921C149.97 396.319 99.5819 390.37 66.6847 432.804C32.9531 476.314 41.3602 538.563 85.4627 571.842C106.711 587.875 134.238 598.446 151.945 604.775C173.271 612.397 197.656 619.65 221.53 626.142C228.147 627.941 256.803 632.768 263.5 634.5C258.128 687.726 249.508 750.719 310.209 800.246C352.996 835.156 416.368 829.236 451.753 787.025C486.19 745.944 506.216 688.882 466.5 653.5C466.5 653.5 448.817 634.685 456.166 622.084C459.88 615.715 482.277 584.668 503.523 555.516C522.775 529.098 509.29 491.515 477.595 483.515L431.67 471.924L172.678 401.921Z",
        "M87 437C131.456 476.373 325.523 529.493 417 551.132C380.523 608.976 329.456 678.162 417 762",
        8f,
    ),
    Triple(
        "M772.889 238.22C815.814 242.707 846.934 281.138 842.398 324.057C837.862 366.977 799.388 398.132 756.464 393.645C727.689 390.638 679.626 406.139 627.397 433.316C603.678 445.659 582.756 458.439 567.736 468.172C560.271 473.008 554.378 477.018 550.455 479.743C548.496 481.103 547.036 482.138 546.125 482.79C545.67 483.115 545.353 483.344 545.18 483.469C545.148 483.492 545.121 483.511 545.099 483.526C510.406 508.975 461.453 501.677 436.034 467.022C435.982 466.953 435.872 466.806 435.701 466.584C435.279 466.033 434.497 465.027 433.37 463.625C431.11 460.817 427.489 456.458 422.606 451.018C412.779 440.07 398.19 425.13 379.663 409.763C341.67 378.251 292.47 349.338 237.539 342.845C194.68 337.779 164.082 298.932 169.197 256.077C174.312 213.222 213.202 182.588 256.062 187.654C352.455 199.048 429.312 247.783 479.545 289.447C491.717 299.544 502.639 309.485 512.232 318.788C525.125 311.108 539.674 302.873 555.354 294.713C609.061 266.767 693.88 229.962 772.889 238.22ZM545.029 483.579C545.031 483.577 545.033 483.576 545.036 483.574C545.042 483.569 545.05 483.563 545.061 483.555C545.066 483.551 545.076 483.545 545.079 483.543L545.078 483.542C545.052 483.561 545.036 483.574 545.029 483.579Z",
        "M511.972 414.52L509.931 415.967L511.37 417.997L513.408 416.564L511.972 414.52ZM209.285 219L208.945 221.477C299.039 233.708 374.271 282.255 427.066 327.894C453.446 350.699 474.179 372.738 488.313 389.073C495.379 397.238 500.793 403.975 504.436 408.665C506.257 411.009 507.636 412.842 508.557 414.085C509.017 414.706 509.363 415.18 509.593 415.497C509.708 415.656 509.794 415.775 509.85 415.854C509.878 415.893 509.899 415.922 509.913 415.941C509.919 415.951 509.924 415.958 509.927 415.962C509.929 415.964 509.93 415.966 509.931 415.967C509.931 415.967 509.931 415.967 511.972 414.52C514.012 413.073 514.011 413.072 514.01 413.07C514.009 413.068 514.007 413.066 514.005 413.063C514.001 413.057 513.995 413.048 513.987 413.037C513.971 413.014 513.947 412.982 513.916 412.939C513.855 412.853 513.764 412.727 513.644 412.561C513.404 412.23 513.048 411.742 512.577 411.106C511.634 409.834 510.233 407.971 508.387 405.595C504.695 400.843 499.226 394.038 492.097 385.799C477.841 369.324 456.939 347.105 430.339 324.11C377.173 278.15 301.062 228.937 209.624 216.523L209.285 219ZM511.972 414.52C513.408 416.564 513.408 416.564 513.409 416.563C513.411 416.563 513.412 416.561 513.415 416.559C513.42 416.556 513.429 416.55 513.44 416.542C513.462 416.526 513.496 416.503 513.542 416.471C513.633 416.407 513.769 416.312 513.951 416.186C514.315 415.934 514.858 415.558 515.573 415.069C517.004 414.089 519.123 412.652 521.867 410.827C527.357 407.178 535.349 401.977 545.345 395.784C565.34 383.397 593.341 367.047 625.364 351.193C689.565 319.408 769.366 289.913 833.233 297.712L833.539 295.231L833.845 292.749C768.383 284.755 687.4 314.904 623.15 346.713C590.948 362.656 562.805 379.089 542.715 391.536C532.668 397.76 524.631 402.99 519.102 406.666C516.337 408.504 514.2 409.954 512.751 410.945C512.027 411.441 511.475 411.822 511.103 412.08C510.917 412.209 510.776 412.307 510.681 412.374C510.634 412.407 510.598 412.432 510.574 412.449C510.562 412.458 510.552 412.464 510.546 412.469C510.543 412.471 510.54 412.473 510.539 412.474C510.537 412.475 510.536 412.476 511.972 414.52Z",
        0f,
    ),
    Triple(
        "M767.435 383.407C788.087 343.579 835.72 324.591 878.753 340.771C925.194 358.234 948.689 410.045 931.23 456.494C914.712 500.436 877.296 527.369 853.146 542.122C825.327 559.116 792.803 573.003 761.852 584.176C739.154 592.37 715.544 599.723 692.517 606.16C694.132 611.89 695.648 617.706 697.044 623.59C708.757 672.964 715.743 742.622 684.615 806.496C662.876 851.103 609.099 869.638 564.499 847.896C519.9 826.154 501.368 772.368 523.106 727.761C527.415 718.919 530.182 698.615 522.225 665.077C514.774 633.667 501.025 604.12 491.764 588.484L475.768 561.478C451.638 520.739 475.49 468.426 522.07 459.928L552.934 454.296C591.446 447.27 650.468 433.336 700.854 415.148C726.258 405.977 746.213 396.875 759.491 388.764C763.261 386.461 765.811 384.655 767.435 383.407Z",
        "M900 381C870.952 458.266 639.23 518.528 527 539.001C562.367 598.701 621.217 742.48 573.684 840",
        5f,
    ),
)

/**
 * Draws the three-arrow Yoin mark, each arm independently transformable.
 *
 * Pure drawing — owns no animation. Callers supply [transforms] (per-arm
 * scale / rotation / alpha / offset) so the same mark serves the splash bloom
 * and the welcome-page gravity jelly. Arm colours come from [colors] (size 3,
 * arm order: tertiary, primary, secondary) so they can be bound to the active
 * Material You [androidx.compose.material3.ColorScheme] and follow the wallpaper.
 *
 * @param groupScaleX/groupScaleY whole-mark squash & stretch about the hub.
 */
@Composable
fun YoinMark(
    transforms: List<YoinArmTransform>,
    colors: List<Color>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    groupScaleX: Float = 1f,
    groupScaleY: Float = 1f,
) {
    val arms = remember { YoinMarkArms }
    Canvas(modifier) {
        val s = size.minDimension / VIEWBOX
        val ox = (size.width - VIEWBOX * s) / 2f
        val oy = (size.height - VIEWBOX * s) / 2f
        withTransform({
            translate(ox, oy)
            scale(s, s, pivot = Offset.Zero)
            scale(groupScaleX, groupScaleY, pivot = PIVOT)
        }) {
            arms.forEachIndexed { i, arm ->
                val t = transforms.getOrElse(i) { YoinArmTransform() }
                val color = colors.getOrElse(i) { Color.White }
                withTransform({
                    translate(t.offsetX, t.offsetY)
                    rotate(t.rotationDeg, pivot = PIVOT)
                    scale(t.scale, t.scale, pivot = PIVOT)
                }) {
                    drawMarkArm(arm, color, lineColor, t.alpha)
                }
            }
        }
    }
}

// Parsed once per process; drawing never mutates the paths.
private val YoinMarkArms: List<MarkArm> by lazy {
    YoinMarkArmDefs.map { (fillD, lineD, width) ->
        MarkArm(
            fill = PathParser().parsePathString(fillD).toPath(),
            line = PathParser().parsePathString(lineD).toPath(),
            lineStroke = width > 0f,
            lineWidth = width,
        )
    }
}

private fun DrawScope.drawMarkArm(arm: MarkArm, color: Color, lineColor: Color, alpha: Float) {
    drawPath(arm.fill, color = color, alpha = alpha)
    if (arm.lineStroke) {
        drawPath(
            arm.line,
            color = lineColor,
            alpha = alpha,
            style = Stroke(width = arm.lineWidth, cap = StrokeCap.Round),
        )
    } else {
        drawPath(arm.line, color = lineColor, alpha = alpha)
    }
}

/**
 * The arms as framework paths (fill, centre line, line width; 0 = the line is filled), in [YoinMark]'s
 * order and 1024 view space: for drawing the mark outside Compose — the launch splash's flight into
 * Home's header ([com.gpo.yoin.ui.launch.SplashMarkFlightView]). Copies, never the ones [YoinMark] draws.
 */
internal val YoinMarkFrameworkArms: List<Triple<android.graphics.Path, android.graphics.Path, Float>> by lazy {
    YoinMarkArms.map { arm ->
        Triple(
            android.graphics.Path(arm.fill.asAndroidPath()),
            android.graphics.Path(arm.line.asAndroidPath()),
            if (arm.lineStroke) arm.lineWidth else 0f,
        )
    }
}

/** The mark's native view-space size (the arm paths live in a 1024×1024 box). */
internal const val YoinMarkViewBox = VIEWBOX

/** Where the three arms meet, in view space — the hub the mark rotates around. */
internal val YoinMarkHub: Offset get() = PIVOT

/**
 * Draws ONE arm of the mark ([arm] in [YoinMark] order: 0 lower-left, 1 upper,
 * 2 lower-right) — fill plus its white centre line — in the mark's native
 * 1024 view space. The caller owns the transform (the detail-page backdrops
 * compose single arms into their own arrangements).
 */
internal fun DrawScope.drawYoinArm(arm: Int, color: Color, lineColor: Color, alpha: Float = 1f) {
    drawMarkArm(YoinMarkArms[arm], color, lineColor, alpha)
}

/**
 * The mark as share images draw it: the themed icon's line drawing (:shared's [TideMark.PATH], the same data as
 * ic_yoin_launcher_monochrome.xml, which the 潮汐码 reader looks for), parsed once, even–odd as the drawable fills.
 */
private val YoinShareMarkPath: Path by lazy {
    PathParser().parsePathString(TideMark.PATH).toPath().apply { fillType = PathFillType.EvenOdd }
}

/**
 * Draws the line-drawing mark in a square box of [side] px at the scope's origin, in [tint]: the themed icon enlarged
 * [TideMark.GLYPH_SCALE]× about the box's centre, so the drawing fills the box's width. The path is drawn at its final
 * transform, so the export rasterises it at its own resolution (painterResource drew it into a bitmap at the slot's
 * size, then scaled that).
 */
fun DrawScope.drawYoinShareMark(side: Float, tint: Color) {
    val k = TideMark.scale(side.toDouble()).toFloat()
    withTransform({
        scale(k, k, pivot = Offset.Zero)
        translate(-TideMark.ORIGIN_X.toFloat(), -TideMark.ORIGIN_Y.toFloat())
    }) { drawPath(YoinShareMarkPath, tint) }
}
