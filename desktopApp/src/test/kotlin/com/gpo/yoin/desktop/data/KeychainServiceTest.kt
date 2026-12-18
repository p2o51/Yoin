package com.gpo.yoin.desktop.data

import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A test copy run beside the installed app (-Dyoin.desktop.dataDir) keeps its sign-ins under a Keychain service of its
 * own, so signing in or out there never touches the installed app's (Google's fixed `google-drive-sync` included).
 */
class KeychainServiceTest {
    private val usual = Paths.get("/Users/someone/Library/Application Support/Yoin Desktop")

    @Test
    fun should_keepTheAppsOwnService_when_theDataFolderIsTheUsualOne() {
        assertEquals(KeychainSecretStore.SERVICE, KeychainSecretStore.serviceFor(usual, usual))
        assertEquals(KeychainSecretStore.SERVICE, KeychainSecretStore.serviceFor(usual.resolve("sub/.."), usual))
    }

    @Test
    fun should_useAServiceOfItsOwn_when_anotherDataFolderIsSet() {
        val copy = Paths.get("/tmp/yoin-pr627/data")
        val service = KeychainSecretStore.serviceFor(copy, usual)
        assertNotEquals(KeychainSecretStore.SERVICE, service)
        assertTrue(service.startsWith(KeychainSecretStore.SERVICE + ".dev-"), service)
        // The same folder finds its own sign-ins again next run; another folder has another service.
        assertEquals(service, KeychainSecretStore.serviceFor(Paths.get("/tmp/yoin-pr627/./data"), usual))
        assertNotEquals(service, KeychainSecretStore.serviceFor(Paths.get("/tmp/yoin-other/data"), usual))
    }
}
