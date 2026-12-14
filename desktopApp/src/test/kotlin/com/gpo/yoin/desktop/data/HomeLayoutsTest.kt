package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.home.HomeLayout
import com.gpo.yoin.shared.home.HomeLayoutCodec
import com.gpo.yoin.shared.home.HomeSection
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/**
 * Mac 0.8 WP13: Home's layout is Android's (:shared HomeLayout), per account, stored as Android's document — the Mac's
 * edits write what Android's HomeViewModel writes, a phone's document survives a Mac edit with everything the Mac
 * doesn't read, Restore default deletes the row, and the Mac's old one-for-all order moves into each account once.
 */
class HomeLayoutsTest {
    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome", "http://nd", "demo")
    private val am = Account("am", AccountKind.APPLE_MUSIC, "Apple Music")

    private fun store(vararg accounts: Account) = LocalStore(null).also { s ->
        s.update { it.copy(accounts = accounts.toList(), activeAccountId = accounts.firstOrNull()?.id) }
    }

    private fun layoutOf(s: LocalStore, id: String) = HomeLayouts.of(s.data.value, id)

    @Test
    fun should_showTheDefault_when_theAccountHasNoRow() {
        val s = store(nav)
        assertTrue(layoutOf(s, "nav").isDefault)
        assertEquals(HomeLayout.Default.enabledSections, layoutOf(s, "nav").enabledSections)
    }

    @Test
    fun should_writeAndroidsDocument_then_deleteTheRowOnRestoreDefault() {
        val s = store(nav)
        val moved = HomeLayouts.edit(layoutOf(s, "nav"), twoColumn = false) { it.moved(HomeSection.Rediscover, 0) }
        assertNotNull(moved)
        s.putHomeLayout("nav", moved, now = 5_000L)
        val row = s.data.value.homeLayouts.getValue("nav")
        assertEquals(5_000L, row.updatedAt)
        val doc = Json.parseToJsonElement(row.sectionsJson).jsonObject
        assertEquals(1, doc["version"]!!.jsonPrimitive.content.toInt())
        assertEquals("rediscover", doc["sections"]!!.jsonArray.first().jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals(HomeLayoutCodec.encode(moved.toDocument()), row.sectionsJson, "Android's encoder, byte for byte")
        assertEquals(HomeSection.Rediscover, layoutOf(s, "nav").enabledSections.first())

        // The same layout again: no write (Android's store skips an equal document).
        s.putHomeLayout("nav", layoutOf(s, "nav"), now = 9_000L)
        assertEquals(5_000L, s.data.value.homeLayouts.getValue("nav").updatedAt)

        // Restore default: the row goes.
        s.putHomeLayout("nav", HomeLayouts.reset(layoutOf(s, "nav"), twoColumn = false), now = 10_000L)
        assertNull(s.data.value.homeLayouts["nav"])
        assertTrue(layoutOf(s, "nav").isDefault)
    }

    @Test
    fun should_keepEachAccountsOwnLayout() {
        val s = store(nav, am)
        s.putHomeLayout("am", HomeLayouts.edit(layoutOf(s, "am"), false) { it.withEnabled(HomeSection.Activities, false) }!!, now = 1L)
        assertTrue(layoutOf(s, "nav").isDefault)
        assertFalse(HomeSection.Activities in layoutOf(s, "am").enabledSections)
    }

    @Test
    fun should_keepWhatTheMacDoesntRead_when_editingThePhonesDocument() {
        // A newer phone's document: a section this build doesn't know, a row preset, a half, the two-column memory and
        // keys of its own on the document and on an entry.
        val phone = """{"version":1,"sections":[""" +
            """{"id":"activities","enabled":true,"config":{"rows":"xl","span":"half"}},""" +
            """{"id":"jump_back_in","enabled":true,"config":{"span":"half"},"pinned":true},""" +
            """{"id":"future_section","enabled":true,"config":{"x":1}},""" +
            """{"id":"rediscover","enabled":false}],""" +
            """"wide":{"pairs":[["activities","jump_back_in"]]},"theme":"warm"}"""
        val s = store(nav)
        s.update { it.copy(homeLayouts = mapOf("nav" to HomeLayoutRecord(phone, 1_000L))) }
        val layout = layoutOf(s, "nav")
        assertFalse(HomeSection.Rediscover in layout.enabledSections)
        assertEquals(listOf(HomeSection.Activities, HomeSection.JumpBackIn), layout.enabledSections.take(2))

        val edited = HomeLayouts.edit(layout, twoColumn = false) { it.withEnabled(HomeSection.Rediscover, true) }!!
        s.putHomeLayout("nav", edited, now = 2_000L)
        val doc = Json.parseToJsonElement(s.data.value.homeLayouts.getValue("nav").sectionsJson).jsonObject
        val entries = doc["sections"]!!.jsonArray.map { it.jsonObject }
        assertEquals("warm", doc["theme"]!!.jsonPrimitive.content, "the document's own keys ride along")
        assertTrue(entries.any { it["id"]!!.jsonPrimitive.content == "future_section" }, "an unknown section is kept")
        assertEquals("xl", entries.first { it["id"]!!.jsonPrimitive.content == "activities" }["config"]!!.jsonObject["rows"]!!.jsonPrimitive.content)
        assertEquals("true", entries.first { it["id"]!!.jsonPrimitive.content == "jump_back_in" }["pinned"]!!.jsonPrimitive.content)
        assertEquals("true", entries.first { it["id"]!!.jsonPrimitive.content == "rediscover" }["enabled"]!!.jsonPrimitive.content)
        assertEquals(listOf("activities", "jump_back_in"), doc["wide"]!!.jsonObject["pairs"]!!.jsonArray.first().jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun should_editTheTwoColumnDefault_when_homeShowsTwoColumns() {
        // Never customized, two columns: the session starts from Android's large-screen default and remembers its pairs.
        val s = store(nav)
        val edited = HomeLayouts.edit(layoutOf(s, "nav"), twoColumn = true) { it.withEnabled(HomeSection.OtherProfiles, false) }!!
        s.putHomeLayout("nav", edited, now = 1L)
        val stored = layoutOf(s, "nav")
        assertEquals(HomeLayout.WideDefault.enabledSections - HomeSection.OtherProfiles, stored.enabledSections)
        assertEquals(HomeSection.JumpBackIn, stored.pairs[HomeSection.Activities])
        // Restore default at that width clears it again.
        s.putHomeLayout("nav", HomeLayouts.reset(stored, twoColumn = true), now = 2L)
        assertNull(s.data.value.homeLayouts["nav"])
    }

    @Test
    fun should_moveTheMacsOldOrderIntoEachAccountOnce_stampedToLoseToThePhone() {
        val old = listOf(
            HomeBlockPref(HomeBlock.PLAYLISTS), HomeBlockPref(HomeBlock.ACTIVITIES), HomeBlockPref(HomeBlock.JUMP_BACK_IN),
            HomeBlockPref(HomeBlock.RECENTLY_ADDED), HomeBlockPref(HomeBlock.MEMORIES, visible = false), HomeBlockPref(HomeBlock.REDISCOVER),
        )
        val legacy = HomeLayouts.legacy(old)!!
        assertFalse(HomeSection.MemoryGrid in legacy.enabledSections)
        // The Mac's blocks in its order, in the slots they hold by default; the others where they were.
        val mine = setOf(HomeSection.YourPlaylists, HomeSection.Activities, HomeSection.JumpBackIn, HomeSection.RecentlyAdded, HomeSection.Rediscover)
        assertEquals(
            listOf(HomeSection.YourPlaylists, HomeSection.Activities, HomeSection.JumpBackIn, HomeSection.RecentlyAdded, HomeSection.Rediscover),
            legacy.enabledSections.filter { it in mine },
        )
        assertEquals(
            HomeLayout.Default.enabledSections.filterNot { it in mine || it == HomeSection.MemoryGrid },
            legacy.enabledSections.filterNot { it in mine },
        )
        assertNull(HomeLayouts.legacy(DefaultHomeBlocks), "an untouched Mac keeps the default")

        val s = LocalStore(null)
        s.settings { it.copy(homeBlocks = old) }
        assertEquals(old, s.data.value.settings.homeBlocks, "kept until there is an account")
        s.update { it.copy(accounts = listOf(nav, am), activeAccountId = "nav") }
        val d = s.data.value
        assertEquals(DefaultHomeBlocks, d.settings.homeBlocks)
        assertEquals(setOf("nav", "am"), d.homeLayouts.keys)
        assertTrue(d.homeLayouts.values.all { it.updatedAt == StoreData.LEGACY_SCORE_TIME })
        assertEquals(legacy.enabledSections, layoutOf(s, "am").enabledSections)
    }
}
