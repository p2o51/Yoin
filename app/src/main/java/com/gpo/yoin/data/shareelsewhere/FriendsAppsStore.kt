package com.gpo.yoin.data.shareelsewhere

import android.content.Context
import androidx.core.content.edit
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The music apps the listener's friends use (Settings › Smart assist › Magic links & sharing, the landing's
 * "What do your friends listen on?", owner 2026-12-02 for 0.6.4). Share elsewhere puts these first, in the order
 * they were picked. Kept on this device only.
 *
 * [promptSeen]: the question was put to the listener — in the landing, or once as a new-feature page after the
 * update — whether they answered or skipped; it is never asked again on its own.
 */
interface FriendsAppsStore {
    val friendsApps: StateFlow<List<YoinMusicLinkService>>
    val promptSeen: Boolean

    fun setFriendsApps(apps: List<YoinMusicLinkService>)

    fun markPromptSeen()
}

/** The friends' apps first (in the listener's order), then every other service in [rest]'s order. */
fun orderByFriends(rest: List<YoinMusicLinkService>, friends: List<YoinMusicLinkService>): List<YoinMusicLinkService> =
    friends.filter { it in rest } + rest.filterNot { it in friends }

/**
 * Whether the new-feature page asks now: an install that has been through the landing (or skipped it as an
 * existing user), with no friends' apps chosen and the question never put, and no landing on screen.
 */
fun shouldAskFriendsApps(landingDone: Boolean, landingShowing: Boolean, store: FriendsAppsStore): Boolean =
    landingDone && !landingShowing && !store.promptSeen && store.friendsApps.value.isEmpty()

class SharedPrefsFriendsAppsStore(context: Context) : FriendsAppsStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val apps = MutableStateFlow(read())

    override val friendsApps: StateFlow<List<YoinMusicLinkService>> = apps.asStateFlow()
    override val promptSeen: Boolean get() = prefs.getBoolean(KEY_PROMPT_SEEN, false)

    override fun setFriendsApps(apps: List<YoinMusicLinkService>) {
        val list = apps.distinct()
        prefs.edit { putString(KEY_FRIENDS_APPS, list.joinToString(",") { it.name }) }
        this.apps.value = list
    }

    override fun markPromptSeen() {
        if (!promptSeen) prefs.edit { putBoolean(KEY_PROMPT_SEEN, true) }
    }

    private fun read(): List<YoinMusicLinkService> =
        prefs.getString(KEY_FRIENDS_APPS, null).orEmpty().split(',')
            .mapNotNull { name -> YoinMusicLinkService.entries.firstOrNull { it.name == name } }

    private companion object {
        // Beside the Magic links switches (OpenInSettingsStore).
        const val PREFS_NAME = "yoin_open_in"
        const val KEY_FRIENDS_APPS = "friends_music_apps"
        const val KEY_PROMPT_SEEN = "friends_apps_prompt_seen"
    }
}

class InMemoryFriendsAppsStore(
    apps: List<YoinMusicLinkService> = emptyList(),
    private var seen: Boolean = false,
) : FriendsAppsStore {
    private val state = MutableStateFlow(apps)
    override val friendsApps: StateFlow<List<YoinMusicLinkService>> = state.asStateFlow()
    override val promptSeen: Boolean get() = seen

    override fun setFriendsApps(apps: List<YoinMusicLinkService>) {
        state.value = apps.distinct()
    }

    override fun markPromptSeen() {
        seen = true
    }
}
