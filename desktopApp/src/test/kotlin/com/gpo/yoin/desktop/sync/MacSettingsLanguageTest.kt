package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.adapters.SettingsSyncAdapter
import com.gpo.yoin.shared.sync.SyncSettingKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Translate lyrics into syncs both ways like Android's (`translation_language`: explicit values only, the phone's list). */
class MacSettingsLanguageTest {
    private val store = LocalStore(null, CoroutineScope(Dispatchers.Unconfined))
    private val adapter = MacSettingsSyncAdapter(SettingsSyncAdapter(MacSyncDomain(store)))

    @Test
    fun should_publishTheLanguageChosenHere_andNotTheDefault() = runBlocking {
        assertTrue(adapter.readAll(null).none { it.key == SyncSettingKeys.TRANSLATION_LANGUAGE }, "no choice made: nothing published")
        store.settings { it.copy(translationLanguage = "Japanese") }
        val row = adapter.readAll(null).single { it.key == SyncSettingKeys.TRANSLATION_LANGUAGE }
        assertEquals("Japanese", row.projection["value"]?.jsonPrimitive?.content)
    }

    @Test
    fun should_takeThePhonesLanguage_andRefuseOneYoinDoesntOffer() = runBlocking {
        val applied = adapter.apply(null, SyncSettingKeys.TRANSLATION_LANGUAGE, buildJsonObject { put("value", JsonPrimitive("Korean")) }, 1L, null)
        assertIs<ApplyOutcome.Applied>(applied)
        assertEquals("Korean", store.data.value.settings.translationLanguage)
        val hash = applied.localHash
        val refused = adapter.apply(null, SyncSettingKeys.TRANSLATION_LANGUAGE, buildJsonObject { put("value", JsonPrimitive("Klingon")) }, 2L, hash)
        assertIs<ApplyOutcome.Skipped>(refused)
        assertEquals("Korean", store.data.value.settings.translationLanguage)
    }
}
