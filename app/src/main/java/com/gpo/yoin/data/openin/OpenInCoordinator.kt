package com.gpo.yoin.data.openin

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One account choice offered in the OpenIn prompt's Play split-button menu. */
data class OpenInAccountChoice(
    val profileId: String,
    val displayName: String,
    val provider: String,
    val isCurrent: Boolean,
    val directOpen: Boolean,
)

/**
 * The clipboard prompt's card (docs/open-in-yoin.md). [link] is the link as offered, then as followed once a
 * short link's target is known ([resolved]). [metadata] arrives a beat later, or never: the card shows its
 * plain line until then. A [OpenInTarget.Hit] is drawn rich (cover, title, artist); a [OpenInTarget.Found]
 * link is text only ("title · artist"). [way] is where its button takes it ([OpenInRouting.way]): what the button
 * says ([action]) and what a tap does both come from it. [accounts] lists the active account first, followed by other
 * accounts; for a playlist or an artist only those on its own service, so there may be none.
 */
data class OpenInPrompt(
    val serial: Long,
    val link: YoinMusicLink,
    val target: OpenInTarget,
    val way: OpenInWay,
    val metadata: MusicLinkMetadata? = null,
    val resolved: Boolean = !link.needsRedirectResolution,
    val accounts: List<OpenInAccountChoice> = emptyList(),
    val fromShare: Boolean = false,
    /** What was typed into Library search that is this link: the card answers it there, and nowhere else. */
    val pastedQuery: String? = null,
) {
    /** Listen for a song, Open for anything else (and for a short link whose target isn't known yet). */
    val listens: Boolean get() = link.kind == YoinMusicLinkKind.Track

    /** What the button does, and so what it says. */
    val action: OpenInAction
        get() = when (way) {
            is OpenInWay.Hit, OpenInWay.SharedPlaylist -> OpenInAction.Open
            is OpenInWay.External -> OpenInAction.Outside
            OpenInWay.Routed -> if (target is OpenInTarget.Hit) OpenInAction.Open else OpenInAction.Search
        }
}

/** What the shell does next, from a share or a tapped prompt. */
sealed interface OpenInRequest {
    /** Open (or play) [link] on [target]'s account, switching to it first if another is in use. */
    data class OpenHit(val link: YoinMusicLink, val target: OpenInTarget.Hit) : OpenInRequest

    /**
     * Switch to [target]'s account (if another is in use) and open Yoin's Search under its catalog scope
     * (Spotify / Apple Music, or server search for Subsonic) pre-filled with [query].
     * [metadata] is passed so Search can rank results and pin the best match as Top Result.
     */
    data class SearchTarget(
        val target: OpenInTarget.Found,
        val query: String,
        val metadata: MusicLinkMetadata? = null,
        val unresolvedLink: YoinMusicLink? = null,
    ) : OpenInRequest

    /** Shared text that holds no music link: Search with it. */
    data class SearchLibrary(val query: String) : OpenInRequest

    /**
     * The card's NetEase / QQ Music playlist (or NetEase radio program) no account opens ([OpenInWay.SharedPlaylist]):
     * kept in the Inbox, then its page of songs there (Copy to an account).
     */
    data class OpenSharedPlaylist(val link: YoinMusicLink) : OpenInRequest

    /** The card's playlist or artist nothing in Yoin opens ([OpenInWay.External]): [url] in its app or the browser. */
    data class OpenExternal(val url: String) : OpenInRequest
}

/**
 * "Open in Yoin" (share target) and the clipboard prompt, behind one router (docs/open-in-yoin.md): by default
 * a link targets the account in use ([OpenInTarget.Hit] on matching service, else [OpenInTarget.Found] there),
 * and the prompt's Play menu lets the user switch to any other profile.
 *
 * Holds no clipboard text: [offerClipboard] gets the parsed link only, and nothing here is written anywhere.
 */
class OpenInCoordinator(
    private val scope: CoroutineScope,
    private val lookup: MusicLinkLookup,
    private val profiles: suspend () -> List<Profile>,
    private val activeProfileId: () -> String?,
    /** Settings › Smart assist › Magic links: whether links from a service are read at all (all on by default). */
    private val serviceEnabled: (YoinMusicLinkService) -> Boolean = { true },
) {
    private val _prompt = MutableStateFlow<OpenInPrompt?>(null)
    val prompt: StateFlow<OpenInPrompt?> = _prompt.asStateFlow()

    // Buffered: a share that arrives before the shell is up (a cold start, the landing) waits for it.
    private val requestChannel = Channel<OpenInRequest>(Channel.BUFFERED)
    val requests: Flow<OpenInRequest> = requestChannel.receiveAsFlow()

    private var serial = 0L
    private var promptJob: Job? = null
    private var activeFill: FillSession? = null

    private class FillSession(
        val serial: Long,
        val resolve: CompletableDeferred<YoinMusicLink?> = CompletableDeferred(),
        val metadata: CompletableDeferred<MusicLinkMetadata?> = CompletableDeferred(),
    )

    /**
     * Show the prompt for [link] (read off the clipboard). False when there is no account to open or search
     * it in (before the first one is added), or when its service is turned off: nothing is shown, and the
     * caller doesn't count it as offered.
     */
    suspend fun offerClipboard(link: YoinMusicLink): Boolean =
        // A service turned off in Settings › Smart assist › Magic links: its links are left alone.
        serviceEnabled(link.service) && showPrompt(link, fromShare = false)

    /**
     * The same prompt for [link] typed or pasted into Library search as [query], on the account searched
     * ([profileId]; null: the one in use). False as in [offerClipboard]: search looks for it itself then.
     */
    suspend fun offerPasted(link: YoinMusicLink, query: String, profileId: String?): Boolean =
        serviceEnabled(link.service) && showPrompt(link, fromShare = false, profileId, pastedQuery = query)

    private suspend fun showPrompt(
        link: YoinMusicLink,
        fromShare: Boolean,
        profileId: String? = null,
        pastedQuery: String? = null,
    ): Boolean {
        val accounts = profiles()
        val target = OpenInRouting.route(link, accounts, profileId ?: activeProfileId()) ?: return false
        val prompt = OpenInPrompt(
            serial = ++serial,
            link = link,
            target = target,
            way = wayOf(link, accounts, target.profileId),
            accounts = buildAccountChoices(link, accounts, target.profileId),
            fromShare = fromShare,
            pastedQuery = pastedQuery,
        )
        _prompt.value = prompt
        promptJob?.cancel()
        val session = FillSession(prompt.serial)
        activeFill = session
        promptJob = scope.launch { fill(prompt, accounts, session) }
        return true
    }

    /** The card's way to its link's target and title: the short link followed, then its metadata read. */
    private suspend fun fill(prompt: OpenInPrompt, initialProfiles: List<Profile>, session: FillSession) {
        try {
            val resolved = lookup.resolve(prompt.link)
            session.resolve.complete(resolved)
            val effectiveLink = resolved ?: prompt.link
            val activeProfiles = try {
                profiles()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                initialProfiles
            }
            updatePrompt(prompt.serial) { current ->
                val updatedTarget = OpenInRouting.route(effectiveLink, activeProfiles, current.target.profileId)
                    ?: current.target
                current.copy(
                    link = effectiveLink,
                    resolved = true,
                    target = updatedTarget,
                    way = wayOf(effectiveLink, activeProfiles, updatedTarget.profileId),
                    accounts = buildAccountChoices(effectiveLink, activeProfiles, updatedTarget.profileId),
                )
            }
            val metadata = resolved?.let { lookup.metadata(it) }
            session.metadata.complete(metadata)
            metadata ?: return
            updatePrompt(prompt.serial) { it.copy(metadata = metadata) }
        } finally {
            session.resolve.complete(null)
            session.metadata.complete(null)
        }
    }

    private fun wayOf(link: YoinMusicLink, profiles: List<Profile>, currentProfileId: String?): OpenInWay =
        OpenInRouting.way(link, profiles, currentProfileId, SharedPlaylistReader.readsSongs(link))

    private fun buildAccountChoices(
        link: YoinMusicLink,
        profiles: List<Profile>,
        currentProfileId: String,
    ): List<OpenInAccountChoice> {
        val ordered = buildList {
            profiles.firstOrNull { it.id == currentProfileId }?.let(::add)
            profiles.filterNot { it.id == currentProfileId }.forEach(::add)
        }
        return ordered.filter { OpenInRouting.takes(link, it) }.map { profile ->
            val routed = OpenInRouting.routeToProfile(link, profile)
            OpenInAccountChoice(
                profileId = profile.id,
                displayName = profile.displayName,
                provider = profile.provider,
                isCurrent = profile.id == currentProfileId,
                directOpen = routed is OpenInTarget.Hit,
            )
        }
    }

    private fun updatePrompt(serial: Long, change: (OpenInPrompt) -> OpenInPrompt) {
        _prompt.update { current -> if (current?.serial == serial) change(current) else current }
    }

    /** The prompt's primary action button: execute on the prompt's default account. The card goes either way. */
    fun accept() {
        val prompt = _prompt.value ?: return
        executePrompt(prompt, expectedProfileId = null)
    }

    /** Execute the prompt against one explicit [profileId] (from the split button menu). */
    fun acceptProfile(profileId: String) {
        val prompt = _prompt.value ?: return
        executePrompt(prompt, expectedProfileId = profileId)
    }

    private fun executePrompt(prompt: OpenInPrompt, expectedProfileId: String?, fromCard: Boolean = true) {
        val fillSession = if (fromCard) activeFill?.takeIf { it.serial == prompt.serial } else null
        val pending = if (fromCard) promptJob else null
        if (fromCard) {
            _prompt.value = null
            activeFill = null
            promptJob = null
        }
        scope.launch {
            val link = if (prompt.resolved) {
                prompt.link
            } else if (fillSession != null) {
                withTimeoutOrNull(TAP_RESOLVE_WAIT_MS) { fillSession.resolve.await() }
            } else {
                withTimeoutOrNull(TAP_RESOLVE_WAIT_MS) { lookup.resolve(prompt.link) }
            }
            if (link == null) {
                pending?.cancel()
                val available = profiles()
                val fallback = if (expectedProfileId != null) {
                    available.firstOrNull { it.id == expectedProfileId }?.let { OpenInRouting.routeToProfile(prompt.link, it) }
                } else {
                    OpenInRouting.route(prompt.link, available, prompt.target.profileId)
                        ?: OpenInRouting.route(prompt.link, available, activeProfileId())
                }
                if (fallback is OpenInTarget.Found) {
                    requestChannel.send(OpenInRequest.SearchTarget(fallback, "", metadata = null, unresolvedLink = prompt.link))
                } else if (fallback == null && prompt.target is OpenInTarget.Found && available.any { it.id == prompt.target.profileId }) {
                    requestChannel.send(
                        OpenInRequest.SearchTarget(prompt.target, "", metadata = null, unresolvedLink = prompt.link),
                    )
                }
                return@launch
            }
            val available = profiles()
            val picked = available.firstOrNull { it.id == expectedProfileId }
            // Open (no account picked, or one picked while a short link hadn't yet turned out a playlist it can't
            // open): a playlist or artist on its own service's account, else its songs' page or its link outside
            // Yoin; never searched by its name. The way the card said, unless its account is gone or the link was
            // only followed now. A song or album: below.
            if (expectedProfileId == null || (picked != null && !OpenInRouting.takes(link, picked))) {
                val said = prompt.way.takeIf { prompt.resolved }
                    ?.takeUnless { way -> way is OpenInWay.Hit && available.none { it.id == way.target.profileId } }
                when (val way = said ?: wayOf(link, available, activeProfileId())) {
                    OpenInWay.Routed -> Unit
                    is OpenInWay.Hit -> {
                        pending?.cancel()
                        requestChannel.send(OpenInRequest.OpenHit(link, way.target))
                        return@launch
                    }
                    OpenInWay.SharedPlaylist -> {
                        pending?.cancel()
                        requestChannel.send(OpenInRequest.OpenSharedPlaylist(link))
                        return@launch
                    }
                    is OpenInWay.External -> {
                        pending?.cancel()
                        requestChannel.send(OpenInRequest.OpenExternal(way.url))
                        return@launch
                    }
                }
            }
            val target = if (expectedProfileId != null) {
                val chosen = picked ?: run {
                    pending?.cancel()
                    return@launch
                }
                OpenInRouting.routeToProfile(link, chosen)
            } else {
                OpenInRouting.route(link, available, prompt.target.profileId)
                    ?: OpenInRouting.route(link, available, activeProfileId())
                    ?: run {
                        pending?.cancel()
                        return@launch
                    }
            }
            when (target) {
                is OpenInTarget.Hit -> {
                    pending?.cancel()
                    requestChannel.send(OpenInRequest.OpenHit(link, target))
                }
                is OpenInTarget.Found -> {
                    val metadata = prompt.metadata
                        ?: if (fillSession != null) {
                            withTimeoutOrNull(TAP_METADATA_WAIT_MS) { fillSession.metadata.await() }
                        } else {
                            withTimeoutOrNull(TAP_METADATA_WAIT_MS) { lookup.metadata(link) }
                        }
                    pending?.cancel()
                    val query = OpenInMatcher.searchKeyword(metadata)
                        ?: OpenInMatcher.offlineKeywordFromLink(link)
                        ?: ""
                    requestChannel.send(
                        OpenInRequest.SearchTarget(
                            target = target,
                            query = query,
                            metadata = metadata,
                            unresolvedLink = link.takeIf { query.isEmpty() },
                        ),
                    )
                }
            }
        }
    }

    fun dismiss() {
        activeFill = null
        promptJob?.cancel()
        promptJob = null
        _prompt.value = null
    }

    /**
     * Opens [link] at once, with no card (a card on screen stays): on the account in use when it is on the
     * link's service, else searched there, as the card's Open in Yoin would. [metadata], when already read, spares
     * the wait for it. A link kept in the Inbox goes through [openKept] instead.
     */
    fun open(link: YoinMusicLink, metadata: MusicLinkMetadata? = null) {
        scope.launch {
            val accounts = profiles()
            val target = OpenInRouting.route(link, accounts, activeProfileId()) ?: return@launch
            val prompt = OpenInPrompt(
                serial = ++serial,
                link = link,
                target = target,
                way = wayOf(link, accounts, target.profileId),
                metadata = metadata,
                fromShare = true,
            )
            executePrompt(prompt, expectedProfileId = null, fromCard = false)
        }
    }

    /**
     * Open in Yoin for a link kept in the Inbox, with no card: the share sheet's and the "+" sheet's receipts, an
     * Inbox row ([OpenInRouting.way]). A short link is followed first. What opens in Yoin is asked of the
     * shell here (a playlist or artist on its own service's account; a song or album as [open] takes it); a
     * [OpenInWay.SharedPlaylist] or [OpenInWay.External] is returned for the caller to open: they need an
     * Activity. [metadata], when already read, spares the wait for it.
     */
    suspend fun openKept(link: YoinMusicLink, metadata: MusicLinkMetadata? = null): OpenInWay {
        val followed = if (link.needsRedirectResolution) {
            withTimeoutOrNull(TAP_RESOLVE_WAIT_MS) { lookup.resolve(link) } ?: link
        } else {
            link
        }
        val way = wayOf(followed, profiles(), activeProfileId())
        when (way) {
            is OpenInWay.Hit -> requestChannel.send(OpenInRequest.OpenHit(followed, way.target))
            OpenInWay.Routed -> open(followed, metadata)
            OpenInWay.SharedPlaylist, is OpenInWay.External -> Unit
        }
        return way
    }

    /** [openKept] for a link kept as its URL (an Inbox entry); null for a URL Yoin doesn't read. */
    suspend fun openKeptUrl(url: String): OpenInWay? {
        val link = YoinMusicLinkParser.parse(url) ?: YoinMusicLinkParser.findFirst(url) ?: return null
        return openKept(link)
    }

    /**
     * Shared text opened at once (the share sheet's 在 Yoin 中打开 / 在 Yoin 中搜索): its music link through
     * [open], any other text (or a link that leads nowhere, or one from a service turned off) into Library search.
     */
    /**
     * Search itself, empty, as the shell's Ctrl+F / Ctrl+K opens it (YOI-146): what those keys do in a window over
     * the shell (a detail page, Settings, All Memories), which brings the shell forward for it.
     */
    fun openSearch() {
        scope.launch { requestChannel.send(OpenInRequest.SearchLibrary("")) }
    }

    /** Yoin's own Library search for [query] (换一首, 在 Yoin 里搜 on an Inbox picture, YOI-97). */
    fun searchLibrary(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        scope.launch { requestChannel.send(OpenInRequest.SearchLibrary(trimmed)) }
    }

    fun openShared(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            val found = YoinMusicLinkParser.findFirst(trimmed)?.takeIf { serviceEnabled(it.service) }
            if (found != null) {
                val resolved = if (found.needsRedirectResolution) lookup.resolve(found) else found
                if (resolved != null) {
                    open(resolved)
                    return@launch
                }
            }
            searchRequest(trimmed, YoinMusicLinkParser.findFirst(trimmed))?.let { requestChannel.send(it) }
        }
    }

    /**
     * Text shared to "Open in Yoin". When it holds a music link, shows the same prompt card with account
     * switcher so the user can open/search in any configured account; other text (or a dead short link with
     * surrounding text) goes into Library search.
     */
    fun offerShared(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            val found = YoinMusicLinkParser.findFirst(trimmed)
            // A service turned off: its link is left alone, as a link that led nowhere (the rest is searched).
            if (found != null && !serviceEnabled(found.service)) {
                searchRequest(trimmed, found)?.let { requestChannel.send(it) }
                return@launch
            }
            if (found != null) {
                val resolved = if (found.needsRedirectResolution) lookup.resolve(found) else found
                if (resolved != null) {
                    showPrompt(resolved, fromShare = true)
                    return@launch
                }
            }
            searchRequest(trimmed, found)?.let { requestChannel.send(it) }
        }
    }

    /** Library search with [text], minus a link that led nowhere; nothing when only that link was shared. */
    private fun searchRequest(text: String, deadLink: YoinMusicLink?): OpenInRequest? {
        val query = (deadLink?.let { text.replace(it.url, " ") } ?: text)
            .replace(WHITESPACE, " ")
            .trim()
            .take(MAX_QUERY_LENGTH)
        return query.takeIf(String::isNotEmpty)?.let(OpenInRequest::SearchLibrary)
    }

    private companion object {
        const val MAX_QUERY_LENGTH = 200
        const val TAP_RESOLVE_WAIT_MS = 2_500L
        const val TAP_METADATA_WAIT_MS = 1_500L
        val WHITESPACE = Regex("\\s+")
    }
}
