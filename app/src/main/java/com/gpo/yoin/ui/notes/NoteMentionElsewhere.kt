package com.gpo.yoin.ui.notes

import android.content.Context
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.notes.MentionResolution
import com.gpo.yoin.ui.home.HomeSwitchOutcome
import com.gpo.yoin.ui.home.switchFromHome
import com.gpo.yoin.ui.memories.MemoryOtherProfile
import com.gpo.yoin.ui.memories.MemorySwitchGate
import com.gpo.yoin.ui.settings.profileCardsFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * A mention another account on this device owns (YOI-94: picked from that account's library in the @ picker)
 * opens there, the way another account's memory does: the one-off notice says switching stops what is playing
 * ([MemorySwitchGate], the same flag as Home's other-accounts shelf), the app switches to that account, and the
 * album, song or artist opens once it is the account in use. Nothing is opened read-only in the wrong account.
 */

/** Switches to [elsewhere]'s account (after the notice, the first time), then opens what it names. */
internal fun openMentionElsewhere(
    container: AppContainer,
    scope: CoroutineScope,
    gate: MemorySwitchGate,
    context: Context,
    elsewhere: MentionResolution.Elsewhere,
) {
    scope.launch {
        val card = profileCardsFlow(container).first().firstOrNull { it.id == elsewhere.profileId } ?: return@launch
        val owner = MemoryOtherProfile(id = card.id, name = card.title, shape = card.avatarShape, kind = card.provider)
        gate.request(owner, elsewhere.mention.title, opensAlbum = true) {
            scope.launch {
                if (container.profileManager.switchFromHome(owner.id) != HomeSwitchOutcome.Landed) return@launch
                // The account in use now owns it: it opens as any mention of its own does.
                val here = MentionResolution.Resolved(elsewhere.mention, elsewhere.id, MentionResolution.Via.Id)
                NoteMentionController.destinationOf(here) { container.repository.findTrackAlbum(it) }
                    ?.let { openNoteDestination(context, it) }
            }
        }
    }
}
