package com.gpo.yoin.data.integration.neodb

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The split button's lead site, kept on the device: RYM at first, then the last one picked, across restarts. */
@RunWith(RobolectricTestRunner::class)
class ElsewhereSiteStoreTest {

    private fun store() = SharedPrefsElsewhereSiteStore(ApplicationProvider.getApplicationContext())

    @Test
    fun should_leadWithRym_when_nothingWasPicked() {
        assertEquals(ElsewhereSite.Rym, store().lead())
    }

    @Test
    fun should_keepThePick_when_theAppStartsAgain() {
        store().setLead(ElsewhereSite.Discogs)

        // A new store reads what the last one wrote, as after a restart.
        assertEquals(ElsewhereSite.Discogs, store().lead())
    }
}
