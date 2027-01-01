package com.gpo.yoin.ui.memories

import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.memories.copy.MemoryProseLanguage
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Coordinates the Memories deck lifecycle: candidate pool aggregation across active and secondary
 * profiles, deck sampling and focus routing, generation-guarded resolve caching, and fresh
 * user-title overlay on every emitted deck.
 */
class MemoriesDeckCoordinator(
    private val repository: YoinRepository,
    private val sessionStore: ExperienceSessionStore,
    randomSeed: Long = System.currentTimeMillis(),
    narrationSource: MemoryNarrationSource? = null,
    /** User-authored titles overlaid fresh per deal without polluting the resolve cache. */
    private val titleStore: AlbumMemoryTitleStore? = null,
    /** Clock used for relative date copy ("two days ago", listening span). */
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Fallback prose language when the user has written no notes; must match AlbumMemoryTitleResolver. */
    private val appLanguage: () -> MemoryProseLanguage = { MemoryProseLanguage.EN },
) {
    /** Optional Gemini narration provider attached by MemoriesViewModel.Factory; null uses local templates. */
    @Volatile
    internal var narrationSource: MemoryNarrationSource? = narrationSource

    /** Optional secondary-profile directory attached by MemoriesViewModel.Factory. */
    @Volatile
    internal var otherProfiles: OtherMemoryProfiles? = null

    private val random = Random(randomSeed)
    private val resolvedMemoryCache = mutableMapOf<Long, MemoryEntry?>()

    // Bumped by invalidate(); resolves only write back into the generation they started in.
    private var cacheGeneration = 0L
    private var candidateAlbums: List<AlbumMemoryCandidate>? = null

    // False when the pool may be incomplete (e.g. cold start before active source is ready).
    private var candidatesFinal = false
    private var otherSources: Map<String, MemoryProfileSource> = emptyMap()

    private val entryResolver = MemoryEntryResolver(
        repository = repository,
        clock = clock,
        zone = zone,
        appLanguage = appLanguage,
        narrationSourceProvider = { this.narrationSource },
    )

    suspend fun ensureDeck(): List<MemoryEntry> {
        val candidates = ensureCandidates()
        if (candidates.isEmpty()) {
            sessionStore.clearMemories()
            return emptyList()
        }

        val session = sessionStore.state.value.memories
        val desiredCandidateIds = if (session.currentDeckActivityIds.isNotEmpty()) {
            session.currentDeckActivityIds
        } else {
            sampleDeckCandidates(
                candidates = candidates,
                excludedCandidateIds = emptySet(),
            ).map(AlbumMemoryCandidate::sessionId)
        }

        val memories = resolveDeck(desiredCandidateIds)
        if (memories.isEmpty()) {
            sessionStore.clearMemories()
            return emptyList()
        }

        val actualActivityIds = memories.map(MemoryEntry::sourceActivityId)
        val boundedPage = session.currentPage.coerceIn(0, memories.lastIndex)
        if (session.currentDeckActivityIds != actualActivityIds || session.deckId == 0L) {
            sessionStore.replaceMemoriesDeck(
                activityIds = actualActivityIds,
                currentPage = boundedPage,
            )
        }
        return memories
    }

    /**
     * Builds a freshly resolved deck anchored on [focusSessionId] (invalidating caches first so
     * live edits reflected on Home appear immediately). Degrades to index 0 if the focused album
     * is absent from the resolved deck.
     */
    suspend fun ensureDeckFocused(focusSessionId: Long): List<MemoryEntry> {
        invalidate()
        val candidates = ensureCandidates()
        if (candidates.isEmpty()) {
            sessionStore.clearMemories()
            return emptyList()
        }

        val desiredCandidateIds = (
            listOf(focusSessionId) +
                sampleDeckCandidates(
                    candidates = candidates,
                    excludedCandidateIds = setOf(focusSessionId),
                ).map(AlbumMemoryCandidate::sessionId)
            ).distinct().take(MEMORY_DECK_SIZE)

        val memories = resolveDeck(desiredCandidateIds)
        if (memories.isEmpty()) {
            sessionStore.clearMemories()
            return emptyList()
        }

        val focusPage = memories
            .indexOfFirst { memory -> memory.sourceActivityId == focusSessionId }
            .coerceAtLeast(0)
        // Always replace so deckId increments and the keyed pager jumps to focusPage.
        sessionStore.replaceMemoriesDeck(
            activityIds = memories.map(MemoryEntry::sourceActivityId),
            currentPage = focusPage,
        )
        return memories
    }

    suspend fun advanceDeck(direction: MemoryDeckDirection): List<MemoryEntry> {
        val candidates = ensureCandidates()
        if (candidates.isEmpty()) {
            sessionStore.clearMemories()
            return emptyList()
        }

        val nextMemories = resolveDeck(
            sampleDeckCandidates(
                candidates = candidates,
                excludedCandidateIds = sessionStore.state.value.memories.currentDeckActivityIds.toSet(),
            ).map(AlbumMemoryCandidate::sessionId),
        )
        if (nextMemories.isEmpty()) {
            return emptyList()
        }

        sessionStore.replaceMemoriesDeck(
            activityIds = nextMemories.map(MemoryEntry::sourceActivityId),
            currentPage = when (direction) {
                MemoryDeckDirection.Backward -> nextMemories.lastIndex
                MemoryDeckDirection.Forward -> 0
            },
        )
        return nextMemories
    }

    /**
     * Re-resolves [currentDeck] in place after a rating, note, or review edit without touching
     * [sessionStore] (keeping pager position stable). Cards that drop out of the pool or fail
     * to resolve keep their previous entry.
     */
    suspend fun refreshDeck(currentDeck: List<MemoryEntry>): List<MemoryEntry> {
        if (currentDeck.isEmpty()) return currentDeck
        invalidate()
        val pool = ensureCandidates().associateBy(AlbumMemoryCandidate::sessionId)
        return coroutineScope {
            currentDeck
                .map { previous ->
                    async {
                        val candidate = pool[previous.sourceActivityId] ?: return@async withStoredTitle(previous)
                        val resolved = try {
                            resolveMemoryCached(candidate) ?: previous
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (_: Exception) {
                            previous
                        }
                        withStoredTitle(resolved)
                    }
                }
                .awaitAll()
        }
    }

    /**
     * [deck] as the account now in use reads it, right after a switch away from [leftProfileId]: the same cards,
     * each saying whose it is from here. Nothing is re-read ([refreshDeck] does that next). Null when a card's
     * account can't be named any more (removed, signed out), so the deck can't be kept.
     */
    internal suspend fun restampDeck(
        deck: List<MemoryEntry>,
        leftProfileId: String?,
        activeProfileId: String?,
    ): List<MemoryEntry>? {
        val others = listOtherSources().associate { source -> source.profile.id to source.profile }
        return deck.map { memory ->
            val owner = memory.otherProfile?.id ?: leftProfileId
            if (owner == activeProfileId) {
                memory.copy(otherProfile = null)
            } else {
                memory.copy(otherProfile = others[owner] ?: return null)
            }
        }
    }

    fun invalidate() {
        candidateAlbums = null
        candidatesFinal = false
        resolvedMemoryCache.clear()
        cacheGeneration++
    }

    // Never caches an empty pool so cold starts before activeSource settles can rebuild on retry.
    private suspend fun ensureCandidates(): List<AlbumMemoryCandidate> {
        val existing = candidateAlbums
        if (existing != null && candidatesFinal) return existing
        val own = repository.getAlbumMemoryCandidates(limit = 48)
        val others = otherProfileCandidates()
        val loaded = withoutTransferCopies(own + others)
        if (loaded.isNotEmpty()) candidateAlbums = loaded
        candidatesFinal = own.isNotEmpty() || (others.isNotEmpty() && repository.awaitActiveSource(0L) != null)
        return loaded
    }

    private suspend fun withoutTransferCopies(all: List<AlbumMemoryCandidate>): List<AlbumMemoryCandidate> = try {
        repository.withoutTransferCopies(all)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        all
    }

    private suspend fun listOtherSources(): List<MemoryProfileSource> = try {
        otherProfiles?.list().orEmpty()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun otherProfileCandidates(): List<AlbumMemoryCandidate> {
        val sources = listOtherSources()
        otherSources = sources.associateBy { source -> source.profile.id }
        return coroutineScope {
            sources
                .map { source ->
                    async {
                        try {
                            repository.getOtherProfileAlbumMemoryCandidates(
                                profileId = source.profile.id,
                                provider = source.provider,
                                resolveCoverUrl = { ref, size -> source.resolveCoverUrl(ref, size) },
                            )
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                }
                .awaitAll()
                .flatten()
        }
    }

    private suspend fun resolveDeck(activityIds: List<Long>): List<MemoryEntry> = coroutineScope {
        activityIds
            .mapNotNull(::findCandidateById)
            .map { candidate ->
                async { resolveMemoryCached(candidate)?.let { memory -> withStoredTitle(memory) } }
            }
            .awaitAll()
            .filterNotNull()
    }

    private suspend fun withStoredTitle(memory: MemoryEntry): MemoryEntry {
        val store = titleStore ?: return memory
        if (memory.entityType != MemoryEntityType.ALBUM) return memory
        val albumId = MediaId(memory.entityProvider, memory.entityId)
        val userTitle = try {
            val owner = memory.otherProfile
            if (owner != null) store.getTitleFor(owner.id, albumId) else store.getTitle(albumId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return memory
        }
        return memory.withUserMemoryTitle(userTitle)
    }

    private fun findCandidateById(candidateId: Long): AlbumMemoryCandidate? =
        candidateAlbums?.firstOrNull { it.sessionId == candidateId }

    private fun sampleDeckCandidates(
        candidates: List<AlbumMemoryCandidate>,
        excludedCandidateIds: Set<Long>,
    ): List<AlbumMemoryCandidate> {
        val prioritized = candidates
            .filterNot { candidate -> candidate.sessionId in excludedCandidateIds }
            .shuffled(random)
        val fallback = candidates
            .filter { candidate -> candidate.sessionId in excludedCandidateIds }
            .shuffled(random)
        return (prioritized + fallback).take(MEMORY_DECK_SIZE)
    }

    private suspend fun resolveMemoryCached(candidate: AlbumMemoryCandidate): MemoryEntry? {
        resolvedMemoryCache[candidate.sessionId]?.let { return it }
        val generation = cacheGeneration
        val memory = entryResolver.resolveAlbumMemory(candidate, otherSources)
        // Guard against caching degraded results from a cancelled or invalidated generation.
        currentCoroutineContext().ensureActive()
        if (generation == cacheGeneration) resolvedMemoryCache[candidate.sessionId] = memory
        return memory
    }
}

internal const val MEMORY_DECK_SIZE = 6
