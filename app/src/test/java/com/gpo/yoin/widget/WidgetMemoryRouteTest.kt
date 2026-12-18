package com.gpo.yoin.widget

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.MainActivity
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** YOI-96 (owner's option A): a Memories widget tap opens All Memories on its card, its deck open. */
@RunWith(RobolectricTestRunner::class)
class WidgetMemoryRouteTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val key = ledgerAlbumKey("p1", "spotify", "album-1")

    @Test
    fun should_carryTheAlbumsLedgerKey_when_aMemoryIsTapped() {
        val intent = WidgetIntents.openMemory(context, sessionId = 42L, ledgerKey = key)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(WidgetMemoryRoute(42L, key), WidgetMemoryRoute.of(intent))
    }

    @Test
    fun should_openHomesMemoriesOnly_when_theTapCarriesNoKey() {
        // a widget drawn before keys were sent, and the previews
        val intent = WidgetIntents.openMemory(context, sessionId = 42L)
        assertEquals(WidgetMemoryRoute(42L, null), WidgetMemoryRoute.of(intent))
        val blank = WidgetIntents.openMemory(context, sessionId = 7L, ledgerKey = " ")
        assertEquals(WidgetMemoryRoute(7L, null), WidgetMemoryRoute.of(blank))
    }

    @Test
    fun should_notRoute_when_theIntentIsNotAMemoryTap() {
        assertNull(WidgetMemoryRoute.of(Intent(WidgetIntents.ACTION_OPEN_APP)))
        assertNull(WidgetMemoryRoute.of(Intent(WidgetIntents.ACTION_OPEN_MEMORY)))
    }

    @Test
    fun should_openAllMemoriesFocusedOnTheKey_when_routed() {
        val ledger = MemoryLedgerActivity.intent(context, focus = key)
        assertEquals(MemoryLedgerActivity::class.java.name, ledger.component?.className)
        assertEquals(key, ledger.getStringExtra("focus"))
    }
}
