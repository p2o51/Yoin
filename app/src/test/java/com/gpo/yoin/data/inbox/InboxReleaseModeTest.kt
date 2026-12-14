package com.gpo.yoin.data.inbox

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.YoinDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 0.6.4's release switch: the free rolling Inbox (Cap10) or no cap at all (Unlimited), and no purchase either way. */
@RunWith(RobolectricTestRunner::class)
class InboxReleaseModeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: YoinDatabase

    @Before
    fun setUp() {
        context.getSharedPreferences("yoin_inbox", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
    }

    @After
    fun tearDown() = database.close()

    private fun song(i: Int) = InboxDraft(InboxKind.Song, "Song $i", "Artist", origin = InboxOrigin.Searched)

    @Test
    fun should_shipCap10_withoutPurchase_byDefault() {
        assertEquals(InboxReleaseMode.Cap10, InboxRelease.MODE)
        assertFalse(InboxRelease.SHOWS_PURCHASE)
    }

    @Test
    fun should_keepTheRollingCapOfTen_when_cap10() = runTest {
        val store = InboxEntitlementStore(context, debug = false, mode = InboxReleaseMode.Cap10)
        assertFalse(store.isUnlimited())
        val repository = InboxRepository(database, store)
        assertEquals(InboxCapacity.FREE_LIMIT, repository.limit())
        var last: InboxAddResult? = null
        (1..11).forEach { last = repository.add(song(it)) }
        assertEquals(1, last!!.evictedIds.size)
        assertEquals(10, repository.items.first().size)
    }

    @Test
    fun should_haveNoCap_noEviction_andKeepArchives_when_unlimited() = runTest {
        val store = InboxEntitlementStore(context, debug = false, mode = InboxReleaseMode.Unlimited)
        assertTrue(store.isUnlimited())
        val repository = InboxRepository(database, store)
        assertNull(repository.limit())
        assertNull(repository.limits.first())
        (1..15).forEach { assertTrue(repository.add(song(it)).evictedIds.isEmpty()) }
        assertEquals(15, repository.items.first().size)
        val archived = repository.archive(repository.items.first().first().entry.id)!!
        assertTrue(archived.kept)
        assertEquals(1, repository.archived.first().size)
    }

    @Test
    fun should_letTheDebugSwitchFlipEitherMode_onlyInADebugBuild() {
        val cap10 = InboxEntitlementStore(context, debug = true, mode = InboxReleaseMode.Cap10)
        cap10.setDebugUnlimited(true)
        assertTrue(cap10.isUnlimited())
        // Kept across a restart of the debug build.
        assertTrue(InboxEntitlementStore(context, debug = true, mode = InboxReleaseMode.Cap10).isUnlimited())
        // And the other way, over Unlimited.
        val unlimited = InboxEntitlementStore(context, debug = true, mode = InboxReleaseMode.Unlimited)
        unlimited.setDebugUnlimited(false)
        assertFalse(unlimited.isUnlimited())

        // A release build ignores whatever the switch left behind.
        assertFalse(InboxEntitlementStore(context, debug = false, mode = InboxReleaseMode.Cap10).isUnlimited())
        assertTrue(InboxEntitlementStore(context, debug = false, mode = InboxReleaseMode.Unlimited).isUnlimited())
        val release = InboxEntitlementStore(context, debug = false, mode = InboxReleaseMode.Cap10)
        release.setDebugUnlimited(true)
        assertFalse(release.isUnlimited())
    }
}
