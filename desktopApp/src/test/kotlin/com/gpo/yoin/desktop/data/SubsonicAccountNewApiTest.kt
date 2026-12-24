package com.gpo.yoin.desktop.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which account a sign-in is ([subsonicAccount]): the same user on the same server, never another one's. */
class SubsonicAccountNewApiTest {
    private fun account(id: String, url: String, user: String = "demo", createdAt: Long? = null, kind: AccountKind = AccountKind.SUBSONIC) =
        Account(id, kind, id, url, user, createdAt = createdAt)

    private fun data(vararg accounts: Account, active: String? = null) = StoreData(accounts = accounts.toList(), activeAccountId = active)

    @Test
    fun theSameServerWrittenAnotherWayIsTheSameAccount() {
        val d = data(account("a", "https://Music.Example.com/navi"))
        listOf("https://music.example.com/navi", "https://MUSIC.example.com/navi/", "https://music.example.com:443/navi", "http://music.example.com/navi")
            .forEach { assertEquals("a", d.subsonicAccount(it, "demo")?.id, it) }
    }

    @Test
    fun anotherUserServerPortOrPathIsNot() {
        val d = data(account("a", "https://music.example.com/navi"), account("s", "https://music.example.com/navi", user = "x", kind = AccountKind.SPOTIFY))
        assertNull(d.subsonicAccount("https://music.example.com/navi", "guest"))
        assertNull(d.subsonicAccount("https://music.example.com/navi", "Demo"), "some servers tell the case of a name")
        assertNull(d.subsonicAccount("https://music.example.com/navi", "x"), "another service's account")
        assertNull(d.subsonicAccount("https://other.example.com/navi", "demo"))
        assertNull(d.subsonicAccount("https://music.example.com:4533/navi", "demo"))
        assertNull(d.subsonicAccount("https://music.example.com", "demo"))
        assertNull(d.subsonicAccount("", "demo"))
    }

    @Test
    fun ofSeveralTheOneInUseThenTheOldest() {
        val url = "https://music.example.com"
        val three = arrayOf(account("b", url, createdAt = 20), account("a", url, createdAt = 10), account("other", url, user = "guest", createdAt = 1))
        assertEquals("b", data(*three, active = "b").subsonicAccount(url, "demo")?.id)
        assertEquals("a", data(*three, active = "other").subsonicAccount(url, "demo")?.id)
    }
}
