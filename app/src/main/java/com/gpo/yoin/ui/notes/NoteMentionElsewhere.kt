package com.gpo.yoin.ui.notes

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.notes.BacklinkSource
import com.gpo.yoin.data.notes.MentionResolution
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.home.AccountSwitchNoticeSheet
import com.gpo.yoin.ui.home.HomeSwitchOutcome
import com.gpo.yoin.ui.home.switchFromHome
import com.gpo.yoin.ui.memories.MemoryOtherProfile
import com.gpo.yoin.ui.memories.MemorySwitchGate
import com.gpo.yoin.ui.settings.profileCardsFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * A mention another account on this device owns (YOI-94: picked from that account's library in the @ picker), or a
 * 被提及 clipping written in another account (YOI-100), opens there: Yoin asks first, every time (owner, YOI-100:
 * "tell me it switches to the other account and stops what's playing, then let me confirm"), switches to that
 * account, and opens the album, song or artist once it is the account in use. Nothing is opened read-only in the
 * wrong account. Unlike Home's other-accounts shelf, this notice is not one-off: a tap on a word in a note doesn't
 * look like a switch, so it never switches without asking.
 */

/** The gate mentions switch through: asks every time, whatever Home's one-off notice remembers. */
internal fun mentionSwitchGate(): MemorySwitchGate = MemorySwitchGate(seen = { false }, markSeen = {})

@Composable
internal fun rememberMentionSwitchGate(): MemorySwitchGate = remember { mentionSwitchGate() }

/** The notice for [gate]'s pending switch (a mention or clipping in another account); nothing while none waits. */
@Composable
internal fun MentionSwitchNotice(gate: MemorySwitchGate) {
    SheetPresence(gate.pending) { switch ->
        AccountSwitchNoticeSheet(
            title = stringResource(R.string.home_other_profiles_switch_title, switch.owner.name),
            body = stringResource(R.string.notes_mention_switch_body, switch.subject, switch.owner.name),
            confirm = stringResource(R.string.mem_switch_confirm_album),
            onConfirm = gate::confirm,
            onDismiss = gate::dismiss,
        )
    }
}

/** Switches to [elsewhere]'s account (after asking), then opens what it names. */
internal fun openMentionElsewhere(
    container: AppContainer,
    scope: CoroutineScope,
    gate: MemorySwitchGate,
    context: Context,
    elsewhere: MentionResolution.Elsewhere,
) = switchThenOpen(container, scope, gate, context, elsewhere.profileId, elsewhere.mention.title) {
    // The account in use now owns it: it opens as any mention of its own does.
    val here = MentionResolution.Resolved(elsewhere.mention, elsewhere.id, MentionResolution.Via.Id)
    NoteMentionController.destinationOf(here) { container.repository.findTrackAlbum(it) }
}

/** Switches to the account [source] was written in (after asking), then opens where it was written. */
internal fun openBacklinkElsewhere(
    container: AppContainer,
    scope: CoroutineScope,
    gate: MemorySwitchGate,
    context: Context,
    source: BacklinkSource,
) {
    val owner = source.profileId ?: return
    switchThenOpen(container, scope, gate, context, owner, source.subject()) {
        NoteMentionController.destinationOf(source) { container.repository.findTrackAlbum(it) }
    }
}

/** Another account's cover key as a URL on that account (a Subsonic cover id on its own server). */
internal suspend fun otherAccountCoverUrl(container: AppContainer, profileId: String, coverKey: String): String? {
    val ref = CoverRef.fromStorageKey(coverKey) ?: return null
    if (ref is CoverRef.Url) return ref.url
    return container.profileManager.withSourceFor(profileId) { it.resolveCoverUrl(ref, BacklinkCoverPx) }
}

private const val BacklinkCoverPx = 120

private fun BacklinkSource.subject(): String = when (this) {
    is BacklinkSource.SongNote -> trackTitle
    is BacklinkSource.AlbumNote -> albumName
    is BacklinkSource.Review -> albumName.orEmpty()
}

private fun switchThenOpen(
    container: AppContainer,
    scope: CoroutineScope,
    gate: MemorySwitchGate,
    context: Context,
    profileId: String,
    subject: String,
    destination: suspend () -> NoteDestination?,
) {
    scope.launch {
        val card = profileCardsFlow(container).first().firstOrNull { it.id == profileId } ?: return@launch
        val owner = MemoryOtherProfile(id = card.id, name = card.title, shape = card.avatarShape, kind = card.provider)
        gate.request(owner, subject, opensAlbum = true) {
            scope.launch {
                if (container.profileManager.switchFromHome(owner.id) != HomeSwitchOutcome.Landed) return@launch
                destination()?.let { openNoteDestination(context, it) }
            }
        }
    }
}
