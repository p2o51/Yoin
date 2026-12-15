package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackdropPaletteDiskStoreTest {
    private val dir: File = Files.createTempDirectory("palettes").toFile()
    private val file = File(dir, "backdrop_palettes.txt")

    @After
    fun tearDown() {
        ExpressiveBackdropPaletteCache.clearForTest()
        dir.deleteRecursively()
    }

    @Test
    fun colours_read_in_one_session_are_there_in_the_next() {
        val first = BackdropPaletteDiskStore(file).also { it.startLoading() }
        first.put("cover-a", 0xFF112233.toInt(), 0xFF445566.toInt())
        first.flushForTest()

        val next = BackdropPaletteDiskStore(file).also { it.startLoading() }
        assertEquals(0xFF112233.toInt() to 0xFF445566.toInt(), next.get("cover-a"))
        assertNull(next.get("cover-b"))
    }

    @Test
    fun the_file_keeps_no_cover_url() {
        val store = BackdropPaletteDiskStore(file).also { it.startLoading() }
        store.put("https://music.example/rest/getCoverArt?id=al-1&t=secret-token", 1, 2)
        store.flushForTest()

        val text = file.readText()
        assertFalse(text.contains("secret-token"))
        assertFalse(text.contains("music.example"))
    }

    @Test
    fun a_cold_cache_answers_from_disk_with_resolved_colours() {
        val earlier = BackdropPaletteDiskStore(file).also { it.startLoading() }
        earlier.put("cover-a", Color.Red.toArgb(), Color.Blue.toArgb())
        earlier.flushForTest()

        ExpressiveBackdropPaletteCache.clearForTest()
        ExpressiveBackdropPaletteCache.installDiskStore(BackdropPaletteDiskStore(file))
        val colours = ExpressiveBackdropPaletteCache.get("cover-a")
        assertEquals(Color.Red, colours?.baseColor)
        assertEquals(Color.Blue, colours?.accentColor)
        assertTrue(colours?.isResolvedFromPalette == true)
    }

    @Test
    fun a_damaged_file_is_ignored() {
        file.writeText("not a palette file\n")
        val store = BackdropPaletteDiskStore(file).also { it.startLoading() }
        assertNull(store.get("cover-a"))
    }
}
