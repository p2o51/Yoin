package com.gpo.yoin.ui.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.nio.file.Files
import java.nio.file.Paths
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Library's pins (YOI-162) on the device: per profile, in the order pinned, across restarts and into the backup. */
@RunWith(RobolectricTestRunner::class)
class LibraryPinStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var now = 1_000L

    @Before
    fun clearFile() {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun store() = SharedPrefsLibraryPinStore(context, clock = { now })

    @Test
    fun should_keepEachProfilesPinsInTheOrderPinned_when_reopened() {
        store().apply {
            setPinned("a", "playlist:spotify:p", true)
            setPinned("a", "album:apple-music:library:l.1", true)
            setPinned("b", "album:spotify:x", true)
            setPinned("a", "artist:subsonic:x/y", true)
        }

        val reopened = store()
        assertEquals(
            listOf("playlist:spotify:p", "album:apple-music:library:l.1", "artist:subsonic:x/y"),
            reopened.pins("a").keys,
        )
        assertEquals(listOf("album:spotify:x"), reopened.pins("b").keys)
        assertEquals(emptyList<String>(), reopened.pins(null).keys)
    }

    @Test
    fun should_goLast_when_pinnedAgainOrAfterTheClockWentBack() {
        store().apply {
            setPinned("a", "album:1", true)
            setPinned("a", "album:2", true)
            // Already pinned: it keeps its place.
            setPinned("a", "album:1", true)
            assertEquals(listOf("album:1", "album:2"), pins("a").keys)

            setPinned("a", "album:1", false)
            assertEquals(listOf("album:2"), pins("a").keys)

            now = 5L
            setPinned("a", "album:1", true)
        }
        assertEquals(listOf("album:2", "album:1"), store().pins("a").keys)
    }

    @Test
    fun should_showABlendsPinInEveryProfile_when_pinned() {
        val blend = LibraryPinKey.blend("mix")
        store().apply {
            setPinned("a", "album:1", true)
            setPinned("a", blend, true)
            setPinned("b", "album:2", true)
        }
        val reopened = store()
        assertEquals(listOf("album:1", blend), reopened.pins("a").keys)
        assertEquals(listOf(blend, "album:2"), reopened.pins("b").keys)
        assertEquals(listOf(blend), reopened.pins(null).keys)

        reopened.setPinned("b", blend, false)
        assertEquals(listOf("album:1"), store().pins("a").keys)
    }

    @Test
    fun should_forgetOnlyThatProfile_when_cleared() {
        store().apply {
            setPinned("a", "album:1", true)
            setPinned("a", LibraryPinKey.blend("mix"), true)
            setPinned("ab", "album:1", true)
            clear("a")
        }
        val reopened = store()
        assertEquals(listOf(LibraryPinKey.blend("mix")), reopened.pins("a").keys)
        assertEquals(setOf("album:1", LibraryPinKey.blend("mix")), reopened.pins("ab").keys.toSet())
    }

    @Test
    fun should_tellItsReaders_when_aPinChanges() = runTest {
        val store = store()
        val pins = store.observe("a")
        assertEquals(LibraryPins.None, pins.first())
        store.setPinned("a", "album:1", true)
        assertEquals(LibraryPins(listOf("album:1")), pins.first())
    }

    @Test
    fun should_pinNothingOfNoAccounts_when_noProfileIsInUse() {
        store().setPinned(null, "album:1", true)
        assertEquals(emptyMap<String, Any?>(), context.getSharedPreferences(FILE, Context.MODE_PRIVATE).all)
    }

    @Test
    fun should_goIntoTheBackupAndTheTransfer_when_theRulesAreRead() {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        val root = if (Files.exists(userDir.resolve("app/src/main"))) userDir else userDir.parent
        val rules = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(root.resolve("app/src/main/res/xml/data_extraction_rules.xml").toFile())
        listOf("cloud-backup", "device-transfer").forEach { section ->
            val includes = (rules.getElementsByTagName(section).item(0) as org.w3c.dom.Element).getElementsByTagName("include")
            val paths = (0 until includes.length).map { (includes.item(it) as org.w3c.dom.Element).getAttribute("path") }
            assertEquals(section, 1, paths.count { it == "$FILE.xml" })
        }
    }

    /** YOI-195: the system falls back to the old rules; without them MusicKit's token and the downloads were backed up. */
    @Test
    fun should_backUpTheSameFiles_when_theSystemFallsBackToTheOldRules() {
        assertEquals(includes("data_extraction_rules.xml", "cloud-backup"), includes("backup_rules.xml", "full-backup-content"))
    }

    private fun includes(file: String, section: String): Set<Pair<String, String>> {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        val root = if (Files.exists(userDir.resolve("app/src/main"))) userDir else userDir.parent
        val rules = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(root.resolve("app/src/main/res/xml/$file").toFile())
        val includes = (rules.getElementsByTagName(section).item(0) as org.w3c.dom.Element).getElementsByTagName("include")
        return (0 until includes.length).map { includes.item(it) as org.w3c.dom.Element }
            .map { it.getAttribute("domain") to it.getAttribute("path") }.toSet()
    }

    private companion object {
        const val FILE = "yoin_library_pins"
    }
}
