package com.gpo.yoin.ui.inbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the pieces of the Inbox's wall lie. */
class InboxWallPlanTest {
    private fun metrics(columns: Int, hero: Boolean = false, rtl: Boolean = false) = InboxWallMetrics(
        width = 32f + columns * 100f + (columns - 1) * 10f,
        edge = 16f, lane = 10f, columns = columns, cell = 100f, words = 40f, rowGap = 20f, dayGap = 30f,
        dayHeading = 44f, top = 28f, hero = hero, rtl = rtl,
    )

    private fun ids(n: Int, from: Int = 0) = List(n) { "e${from + it}" }

    private fun InboxWallPlan.overlaps(): Boolean = slots.any { a ->
        slots.any { b -> a.id < b.id && a.x < b.x + b.k && b.x < a.x + a.k && a.y < b.y + b.k && b.y < a.y + a.k }
    }

    @Test
    fun should_giveTwoColumnsToAPhone_andMoreToAWiderWindow() {
        assertEquals(2, inboxWallColumns(380f, 12f, 700f, 50f, compactHeight = false))
        assertEquals(3, inboxWallColumns(768f, 24f, 1_000f, 50f, compactHeight = false))
        assertEquals(5, inboxWallColumns(1_248f, 24f, 700f, 50f, compactHeight = false))
        assertTrue(inboxWallColumns(1_568f, 24f, 900f, 50f, compactHeight = false) >= 6)
    }

    @Test
    fun should_showAWholeRow_when_theWindowIsShort() {
        val columns = inboxWallColumns(883f, 12f, 330f, 50f, compactHeight = true)
        val side = (883f - (columns - 1) * 12f) / columns
        assertTrue(side + 50f < 330f)
    }

    @Test
    fun should_layEveryPieceOnce_withoutOverlap() {
        for (columns in 2..6) {
            for (hero in listOf(false, true)) {
                val plan = inboxWallPlan(metrics(columns, hero), listOf(2L to ids(7), 1L to ids(4, 7), 0L to ids(1, 11)), today = 2L, InboxShelves())
                assertEquals(12, plan.slots.map { it.id }.toSet().size)
                assertFalse("$columns columns, large first $hero", plan.overlaps())
                assertTrue(plan.slots.all { it.x >= 16f && it.x + it.k <= plan.metrics.width - 15.9f && it.y + it.k <= plan.height })
            }
        }
    }

    @Test
    fun should_makeOnlyTodaysNewestLarge_andOnlyWithMoreThanTwo() {
        val large = inboxWallPlan(metrics(3, hero = true), listOf(2L to ids(4), 1L to ids(4, 4)), today = 2L, InboxShelves())
        assertEquals(listOf("e0"), large.slots.filter { it.hero }.map { it.id })
        assertTrue(inboxWallPlan(metrics(3, hero = true), listOf(2L to ids(2)), today = 2L, InboxShelves()).slots.none { it.hero })
        assertTrue(inboxWallPlan(metrics(3, hero = true), listOf(1L to ids(4)), today = 2L, InboxShelves()).slots.none { it.hero })
    }

    @Test
    fun should_closeUpOnlyTheColumn_when_aPieceLeaves() {
        val shelves = InboxShelves()
        val all = ids(6)
        val before = inboxWallPlan(metrics(2), listOf(0L to all), today = 0L, shelves)
        val after = inboxWallPlan(metrics(2), listOf(0L to all - "e2"), today = 0L, shelves)
        // e0 e1 / e2 e3 / e4 e5: e4 moves up into e2's place, the other column stays.
        assertEquals(before.byId.getValue("e2").y, after.byId.getValue("e4").y)
        for (id in listOf("e0", "e1", "e3", "e5")) assertEquals(id, before.byId.getValue(id).y, after.byId.getValue(id).y)
        assertEquals((all - "e2").associateWith { before.byId.getValue(it).x }, after.byId.mapValues { it.value.x })
    }

    @Test
    fun should_putAPieceBackWhereItWas_when_itReturns() {
        val shelves = InboxShelves()
        val all = ids(6)
        val before = inboxWallPlan(metrics(3), listOf(0L to all), today = 0L, shelves)
        inboxWallPlan(metrics(3), listOf(0L to all - "e4"), today = 0L, shelves)
        assertEquals(before.byId, inboxWallPlan(metrics(3), listOf(0L to all), today = 0L, shelves).byId)
    }

    @Test
    fun should_readInOrder_when_theLargePieceTurnsSmall_andFindThePlacesAgain() {
        val shelves = InboxShelves()
        val days = listOf(0L to ids(4))
        val before = inboxWallPlan(metrics(3, hero = true), days, today = 0L, shelves)
        val small = inboxWallPlan(metrics(3), days, today = 0L, shelves)
        assertEquals(listOf(0 to 0, 1 to 0, 2 to 0, 0 to 1), small.slots.map { it.column to it.row })
        assertEquals(before.byId, inboxWallPlan(metrics(3, hero = true), days, today = 0L, shelves).byId)
    }

    @Test
    fun should_keepTheColumnsWithinOnePieceOfEachOther() {
        val shelves = InboxShelves()
        inboxWallPlan(metrics(2), listOf(0L to ids(8)), today = 0L, shelves)
        // Everything in the second column goes.
        val plan = inboxWallPlan(metrics(2), listOf(0L to listOf("e0", "e2", "e4", "e6")), today = 0L, shelves)
        assertEquals(listOf(2, 2), plan.slots.groupingBy { it.column }.eachCount().toSortedMap().values.toList())
    }

    @Test
    fun should_mirrorThePlaces_when_theLayoutReadsRightToLeft() {
        val days = listOf(0L to ids(5))
        val ltr = inboxWallPlan(metrics(3), days, today = 0L, InboxShelves())
        val rtl = inboxWallPlan(metrics(3, rtl = true), days, today = 0L, InboxShelves())
        for (slot in ltr.slots) assertEquals(ltr.metrics.width - slot.x - slot.k, rtl.byId.getValue(slot.id).x, 0.01f)
    }

    @Test
    fun should_leaveNoHeading_when_aDayIsEmpty() {
        val plan = inboxWallPlan(metrics(2), listOf(1L to emptyList(), 0L to ids(1)), today = 1L, InboxShelves())
        assertEquals(listOf(0L), plan.headings.map { it.day })
        assertEquals(0f, inboxWallPlan(metrics(2), emptyList(), today = 1L, InboxShelves()).height)
    }
}
