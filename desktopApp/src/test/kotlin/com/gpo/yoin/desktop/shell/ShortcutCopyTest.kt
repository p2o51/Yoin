package com.gpo.yoin.desktop.shell

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Shortcuts sheet's row for a click on a song: only the album page's list opens the scrapbook, so it says so. */
class ShortcutCopyTest {
    private fun text(folder: String, name: String): String {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/composeResources/$folder/strings.xml"))
        val all = doc.getElementsByTagName("string")
        return (0 until all.length).map { all.item(it) as org.w3c.dom.Element }.single { it.getAttribute("name") == name }.textContent
    }

    @Test
    fun theClickRowNamesTheAlbumPage() {
        assertTrue("album page" in text("values", "mouse_click"))
        assertTrue("专辑页" in text("values-zh", "mouse_click"))
    }
}
