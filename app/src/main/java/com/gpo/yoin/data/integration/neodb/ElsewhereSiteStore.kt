package com.gpo.yoin.data.integration.neodb

import android.content.Context
import androidx.core.content.edit

/**
 * The site the "别人怎么说" page's split button leads with: the last one picked from its menu, RYM before any
 * pick. Kept on this device only (SharedPreferences `yoin_neodb_voices`, key `elsewhere_site`); iOS and HarmonyOS
 * keep theirs the same way.
 */
interface ElsewhereSiteStore {
    fun lead(): ElsewhereSite

    fun setLead(site: ElsewhereSite)

    /** Process-local, for previews and tests. */
    class InMemory(private var site: ElsewhereSite = ElsewhereSite.Default) : ElsewhereSiteStore {
        override fun lead(): ElsewhereSite = site

        override fun setLead(site: ElsewhereSite) {
            this.site = site
        }
    }
}

class SharedPrefsElsewhereSiteStore(context: Context) : ElsewhereSiteStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun lead(): ElsewhereSite = ElsewhereSite.fromKey(prefs.getString(KEY, null))

    override fun setLead(site: ElsewhereSite) {
        prefs.edit { putString(KEY, site.key) }
    }

    private companion object {
        const val PREFS_NAME = "yoin_neodb_voices"
        const val KEY = "elsewhere_site"
    }
}
