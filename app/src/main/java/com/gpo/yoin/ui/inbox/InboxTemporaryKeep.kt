package com.gpo.yoin.ui.inbox

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.ui.nowplaying.TemporaryKeep
import com.gpo.yoin.ui.nowplaying.TemporaryKeepDestination
import com.gpo.yoin.ui.nowplaying.TemporaryKeepUi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Now Playing's 收进资料库 for an Inbox entry's own audio (Inbox phase 2): the accounts its entry was found in, the one
 * in use first, kept with the Inbox's own 加入资料库 ([InboxCoordinator.addToLibrary]).
 */
class InboxTemporaryKeep internal constructor(
    private val coordinator: InboxCoordinator,
    private val profiles: Flow<List<Profile>>,
    private val activeProfileId: StateFlow<String?>,
) : TemporaryKeep {
    constructor(container: AppContainer) : this(
        coordinator = container.inboxCoordinator,
        profiles = container.profileManager.profiles,
        activeProfileId = container.profileManager.activeProfileId,
    )

    override fun destinations(entryId: String): Flow<TemporaryKeepUi> =
        combine(coordinator.items, profiles, activeProfileId, coordinator.searching) { items, accounts, active, searching ->
            val item = items.firstOrNull { it.entry.id == entryId }
            val ordered = accounts.sortedByDescending { it.id == active }
            val destinations = if (item == null) {
                emptyList()
            } else {
                ordered.mapNotNull { profile ->
                    val match = item.matches[profile.id] ?: return@mapNotNull null
                    val found = match.state as? InboxMatch.State.Found ?: return@mapNotNull null
                    TemporaryKeepDestination(
                        profileId = profile.id,
                        name = profile.displayName.ifBlank { profile.provider },
                        provider = profile.provider,
                        title = listOfNotNull(found.title, found.detail).filter(String::isNotBlank).joinToString("  "),
                        inLibrary = found.inLibrary,
                    )
                }
            }
            val stillLooking = item != null && item.entry.matchable &&
                (accounts.any { it.id !in item.matches } || searching.any { it.entryId == entryId })
            TemporaryKeepUi(entryId, destinations, searching = stillLooking)
        }.distinctUntilChanged()

    override suspend fun keep(entryId: String, profileId: String): Result<Unit> =
        coordinator.addToLibrary(entryId, profileId)
}
