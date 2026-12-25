package com.gpo.yoin.ui.landing

import com.gpo.yoin.R
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.settings.service.SubsonicStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The connect button works without a break from the tap to the saved account. */
class SubsonicBusyLabelTest {

    @Test
    fun the_button_stays_busy_between_reaching_the_server_and_saving_it() {
        assertEquals(R.string.settings_setup_reaching, subsonicBusyLabel(SubsonicStatus.Testing, connecting = true))
        assertEquals(R.string.settings_setup_reaching, subsonicBusyLabel(SubsonicStatus.Reachable(), connecting = true))
        assertEquals(R.string.settings_setup_connecting, subsonicBusyLabel(SubsonicStatus.Saving, connecting = true))
    }

    @Test
    fun it_waits_for_a_tap_otherwise() {
        assertNull(subsonicBusyLabel(SubsonicStatus.Idle, connecting = false))
        assertNull(subsonicBusyLabel(SubsonicStatus.Reachable(), connecting = false))
        assertNull(subsonicBusyLabel(SubsonicStatus.Failed(UiText.Raw("no")), connecting = false))
    }
}
