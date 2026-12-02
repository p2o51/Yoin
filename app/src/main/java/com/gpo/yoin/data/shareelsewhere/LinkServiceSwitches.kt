package com.gpo.yoin.data.shareelsewhere

import android.content.Context
import com.gpo.yoin.shared.openin.YoinMusicLinkService

/**
 * Which services the panel searches: the ones on in Settings › Smart assist › Music links (owner 2026-12-02: all on
 * by default). A service that is off is neither shown nor asked.
 */
fun interface LinkServiceSwitches {
    fun enabled(): Set<YoinMusicLinkService>

    companion object {
        val AllOn = LinkServiceSwitches { YoinMusicLinkService.entries.toSet() }
    }
}

/**
 * The Music links switches as the Smart assist page keeps them (`OpenInSettingsStore` on claude/smart-assist): the
 * services turned off, by [YoinMusicLinkService] name, in the `yoin_open_in` preferences. Until that page ships the
 * set is empty, so every service is on. Once it lands this can read `OpenInSettingsStore.disabledServices` instead.
 */
class PrefsLinkServiceSwitches(context: Context) : LinkServiceSwitches {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun enabled(): Set<YoinMusicLinkService> {
        val off = prefs.getStringSet(KEY_DISABLED_SERVICES, null).orEmpty()
        return YoinMusicLinkService.entries.filterTo(LinkedHashSet()) { it.name !in off }
    }

    private companion object {
        const val PREFS_NAME = "yoin_open_in"
        const val KEY_DISABLED_SERVICES = "disabled_link_services"
    }
}
