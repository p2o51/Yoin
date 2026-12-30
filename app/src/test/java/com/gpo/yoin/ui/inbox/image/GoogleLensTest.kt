package com.gpo.yoin.ui.inbox.image

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlinx.coroutines.test.runTest

/** 用 Google Lens 看 (YOI-97): Lens's own app first, then the Google app's Lens, else the share sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GoogleLensTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uri: Uri = Uri.parse("content://com.gpo.yoin.fileprovider/shared/lens.jpg")

    private fun taker(pkg: String, activity: String): ResolveInfo = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = pkg
            name = activity
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        }
    }

    private fun installTakers(vararg takers: ResolveInfo) {
        val send = PictureOut.sendIntent(uri, "image/jpeg")
        takers.forEach { shadowOf(context.packageManager).addResolveInfoForIntent(send, it) }
    }

    @Test
    fun should_sendTheImageReadably_when_building() {
        val send = PictureOut.sendIntent(uri, "image/png")
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
    }

    @Test
    fun should_pickLensApp_when_bothLensAndGoogleAppTakeImages() {
        installTakers(
            taker("com.example.gallery", "com.example.gallery.Share"),
            taker(GoogleLens.GOOGLE_APP_PACKAGE, "com.google.android.apps.search.lens.LensShareEntryPointActivity"),
            taker(GoogleLens.LENS_PACKAGE, "com.google.ar.lens.ShareActivity"),
        )
        val picked = GoogleLens.resolve(context.packageManager, PictureOut.sendIntent(uri, "image/jpeg"))
        assertEquals(ComponentName(GoogleLens.LENS_PACKAGE, "com.google.ar.lens.ShareActivity"), picked)
    }

    @Test
    fun should_pickGoogleAppsLensActivity_when_lensAppMissing() {
        installTakers(
            taker(GoogleLens.GOOGLE_APP_PACKAGE, "com.google.android.googlequicksearchbox.SearchActivity"),
            taker(GoogleLens.GOOGLE_APP_PACKAGE, "com.google.android.apps.search.lens.LensShareEntryPointActivity"),
        )
        val picked = GoogleLens.resolve(context.packageManager, PictureOut.sendIntent(uri, "image/jpeg"))
        assertEquals(
            ComponentName(GoogleLens.GOOGLE_APP_PACKAGE, "com.google.android.apps.search.lens.LensShareEntryPointActivity"),
            picked,
        )
    }

    @Test
    fun should_fallBackToShareSheet_when_neitherIsInstalled() {
        installTakers(taker("com.example.gallery", "com.example.gallery.Share"))
        assertNull(GoogleLens.resolve(context.packageManager, PictureOut.sendIntent(uri, "image/jpeg")))
    }

    // One test for both of intentFor's ways: FileProvider keeps its roots for the process, and each Robolectric
    // test has its own cache folder.
    @Test
    fun should_copyAndSendToLensElseShareSheet_when_handingThePictureOver() = runTest {
        val picture = File(context.filesDir, "shot.png").apply {
            outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        val sheet = GoogleLens.intentFor(context, "entry", picture, "Look up this picture")
        assertNotNull(sheet)
        assertEquals(Intent.ACTION_CHOOSER, sheet!!.action)
        @Suppress("DEPRECATION")
        val inner = sheet.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(Intent.ACTION_SEND, inner?.action)
        assertEquals("image/png", inner?.type)
        assertEquals(1, File(context.cacheDir, "shared/pictures/entry").list()?.size)

        val shared = inner!!.clipData!!.getItemAt(0).uri
        shadowOf(context.packageManager).addResolveInfoForIntent(
            PictureOut.sendIntent(shared, "image/png"),
            taker(GoogleLens.LENS_PACKAGE, "com.google.ar.lens.ShareActivity"),
        )
        val lens = GoogleLens.intentFor(context, "entry", picture, "Look up this picture")
        assertEquals(ComponentName(GoogleLens.LENS_PACKAGE, "com.google.ar.lens.ShareActivity"), lens?.component)
        assertEquals(Intent.ACTION_SEND, lens?.action)
        assertNotEquals("a copy of its own each time", shared, lens!!.clipData!!.getItemAt(0).uri)
    }
}
