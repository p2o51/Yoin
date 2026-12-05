package com.gpo.yoin.golden

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.roborazziSystemPropertyOutputDirectory
import com.github.takahirom.roborazzi.roborazziSystemPropertyTaskType
import java.io.File

/**
 * JUnit category of the Android render goldens (docs/TESTING.md, "Android Render Goldens"). `:app:recordGoldens`
 * and `:app:verifyGoldens` run exactly the tests in it; every other test run leaves them out (app/build.gradle.kts),
 * unless YOIN_RENDER_OUT asks for the review renders.
 */
interface GoldenTest

/**
 * The goldens: Robolectric captures compared with the PNGs in `app/src/test/goldens/<group>/<name>.png`.
 *
 * Roborazzi's default comparison: a pixel fails when its colour moves by more than 0.7 % (anti-aliasing noise
 * stays under that), and one failing pixel fails the golden. On a failure the expected / actual / diff images are
 * in `app/build/outputs/roborazzi`.
 */
object Goldens {
    /** Roborazzi records, compares or verifies in this run (the golden tasks, or -Proborazzi.test.*). */
    val active: Boolean get() = roborazziSystemPropertyTaskType().isEnabled()

    private val options = RoborazziOptions()

    /**
     * "Now" for a golden whose screen shows a date: 2026-06-01 12:00 UTC, far enough back that relative labels
     * ("today", "3 days ago") have long turned into the fixed date. Golden runs use the UTC time zone.
     */
    const val FixedNow = 1_780_315_200_000L

    /**
     * Where a review render writes its PNGs: YOIN_RENDER_OUT, or (only while the goldens run) a scratch folder under
     * build/, so a render that also feeds a golden runs unchanged. Null: neither, and the render skips.
     */
    fun renderOut(owner: String): File? =
        System.getenv("YOIN_RENDER_OUT")?.let(::File) ?: if (active) File("build/golden-scratch/$owner") else null

    /**
     * Writes a review render's PNG to [file] and checks it as the golden [golden] (`<group>/<name>`, no extension).
     * Null [golden]: a review frame only. Only the tests in [GoldenTest] run in a golden run, so a render's other
     * tests never reach this then.
     */
    fun saveRender(bitmap: Bitmap, file: File, golden: String?) {
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (golden != null) check(bitmap, golden)
    }

    /** Records or verifies [bitmap] as the golden `<group>/<name>.png` (nothing outside a golden run). */
    fun check(bitmap: Bitmap, name: String) {
        if (!active) return
        bitmap.captureRoboImage(File(roborazziSystemPropertyOutputDirectory(), "$name.png"), options)
    }
}

/** The whole composition as a bitmap, the way the review renders take it. */
fun ComposeContentTestRule.rootBitmap(): Bitmap = onRoot().captureToImage().asAndroidBitmap()
