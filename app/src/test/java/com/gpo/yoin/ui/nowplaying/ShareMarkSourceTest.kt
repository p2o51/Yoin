package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.shared.tidecode.TideMark
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The share images' mark (and the 潮汐码's anchor, which the reader looks for) is the themed icon's line drawing
 * (51, 2026-12-21): :shared's [TideMark] carries ic_yoin_launcher_monochrome.xml's path, group shift and fill rule
 * unchanged, so the two can't drift apart.
 */
class ShareMarkSourceTest {
    @Test
    fun should_drawTheThemedIconsLineDrawing_when_drawingTheShareMark() {
        val xml = Files.readString(projectRoot().resolve("app/src/main/res/drawable/ic_yoin_launcher_monochrome.xml"))
        assertEquals(1, Regex("""android:pathData=""").findAll(xml).count())
        assertEquals(TideMark.PATH, xml.attribute("pathData"))
        assertEquals(TideMark.SHIFT_Y, xml.attribute("translateY").toDouble(), 0.0)
        assertEquals("evenOdd", xml.attribute("fillType"))
        assertEquals(TideMark.VIEWPORT, xml.attribute("viewportWidth").toDouble(), 0.0)
        assertEquals(TideMark.VIEWPORT, xml.attribute("viewportHeight").toDouble(), 0.0)
    }

    private fun String.attribute(name: String): String =
        Regex("""android:$name="([^"]+)"""").find(this)!!.groupValues[1]

    private fun projectRoot(): Path {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return if (Files.exists(userDir.resolve("app/src/main/java"))) userDir else userDir.parent
    }
}
