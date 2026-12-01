package com.gpo.yoin.wear

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLoginError
import com.gpo.yoin.shared.wear.WearLoginGrant
import com.gpo.yoin.shared.wear.WearLoginRules
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class WearLoginGrantsTest {

    private val subsonic = ProfileCredentials.Subsonic("https://music.example.net/", "gpo", "hunter2")

    @Test
    fun should_grantATokenNotThePassword_when_theAccountIsSubsonic() = runTest {
        val grant = WearLoginGrants.grant("p1", nowMs = 5L) { subsonic }
        assertNotNull(grant.login)
        val login = grant.login!!
        assertEquals(true, grant.ok)
        assertEquals("https://music.example.net", login.serverUrl)
        assertEquals("gpo", login.username)
        assertEquals(WearLoginRules.token("hunter2", login.salt), login.token)
        assertEquals(WearLoginRules.stamp("https://music.example.net", "gpo"), login.stamp)
        val wire = WearJson.encodeToString(WearLoginGrant.serializer(), grant)
        assertFalse(wire.contains("hunter2"))
    }

    @Test
    fun should_refuse_when_theAccountIsntStreamableOnTheWatch() = runTest {
        val spotify = ProfileCredentials.Spotify("a", "r", 0L, emptyList())
        assertEquals(WearLoginError.NOT_SUBSONIC, WearLoginGrants.grant("p2", 0L) { spotify }.error)
        assertEquals(WearLoginError.NO_CREDENTIALS, WearLoginGrants.grant("p3", 0L) { null }.error)
        assertEquals(
            WearLoginError.NO_CREDENTIALS,
            WearLoginGrants.grant("p4", 0L) { subsonic.copy(password = "") }.error,
        )
    }
}
