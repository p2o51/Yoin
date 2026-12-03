package com.gpo.yoin.debug.inbox

import com.gpo.yoin.data.model.MediaId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/*
 * Inbox, EXPLORATION ONLY (branch claude/inbox-explore): a to-listen holding box inside Library. Everything
 * here is in memory and made up — no Room table, no sync, no network. See the notes that came with the
 * prototype for the open questions (songs vs albums, how a cap counts, tablet "+", sync).
 */

/**
 * The rolling cap: past it the oldest entry rolls off. A constant so it can go (null = no cap, no counter);
 * the plan's free-tier paywall is deliberately not modelled.
 */
internal val InboxRollingCap: Int? = 10

/** Where an entry came in from: its tiny mark on the row. */
internal enum class InboxSource { Recognized, Scanned, Searched, Shared, Link, Tile }

internal enum class InboxKind { Song, Album }

/** One account's answer to "is it here?" — the per-account rows under an entry. */
internal data class InboxMatch(
    val accountId: String,
    val accountName: String,
    /** [MediaId.PROVIDER_SPOTIFY] etc. */
    val provider: String,
    val state: State,
) {
    sealed interface State {
        /** [title] as that account has it; [detail] the album or version that told it apart. */
        data class Found(val title: String, val detail: String, val inLibrary: Boolean = false) : State
        data object NotFound : State
        data object Searching : State
    }
}

internal data class InboxEntry(
    val id: String,
    val kind: InboxKind,
    val title: String,
    val artist: String,
    /** The album a song is on; null for an album. */
    val album: String?,
    val coverUrl: String?,
    val source: InboxSource,
    /** The service a shared or copied link came from ("Spotify", "QQ 音乐"). */
    val sourceService: String? = null,
    /** Fixed ages keep renders stable; a real store keeps an epoch millis and the device's zone. */
    val addedMinutesAgo: Int,
    val matches: List<InboxMatch>,
)

/** The accounts the prototype pretends to have, the one in use first. */
internal object InboxAccounts {
    val Spotify = Triple("sp", "Spotify", MediaId.PROVIDER_SPOTIFY)
    val Navidrome = Triple("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC)
    val AppleMusic = Triple("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC)
    val All = listOf(Spotify, Navidrome, AppleMusic)
}

private fun found(account: Triple<String, String, String>, title: String, detail: String, inLibrary: Boolean = false) =
    InboxMatch(account.first, account.second, account.third, InboxMatch.State.Found(title, detail, inLibrary))

private fun missing(account: Triple<String, String, String>) =
    InboxMatch(account.first, account.second, account.third, InboxMatch.State.NotFound)

/**
 * The in-memory store: newest first, the rolling cap applied on add. [addToLibrary] stands for "saved on the
 * account in use" and takes the entry out; [research] fakes a search that finds it on the second try.
 */
internal class FakeInboxStore(initial: List<InboxEntry>, private val cap: Int? = InboxRollingCap) {
    private val _entries = MutableStateFlow(initial)
    val entries: StateFlow<List<InboxEntry>> = _entries.asStateFlow()

    /** Adds [entry] on top; returns the entry that rolled off the bottom, if the cap pushed one out. */
    fun add(entry: InboxEntry): InboxEntry? {
        var rolled: InboxEntry? = null
        _entries.update { list ->
            val next = listOf(entry) + list.filterNot { it.id == entry.id }
            if (cap != null && next.size > cap) {
                rolled = next.last()
                next.dropLast(1)
            } else {
                next
            }
        }
        return rolled
    }

    fun remove(id: String) = _entries.update { list -> list.filterNot { it.id == id } }

    fun addToLibrary(id: String) = remove(id)

    suspend fun research(id: String, accountId: String) {
        setMatch(id, accountId) { it.copy(state = InboxMatch.State.Searching) }
        delay(FakeSearchMs)
        setMatch(id, accountId) { match ->
            val entry = _entries.value.firstOrNull { it.id == id }
            match.copy(state = InboxMatch.State.Found(entry?.title.orEmpty(), entry?.album ?: entry?.artist.orEmpty()))
        }
    }

    private fun setMatch(id: String, accountId: String, change: (InboxMatch) -> InboxMatch) = _entries.update { list ->
        list.map { entry ->
            if (entry.id != id) {
                entry
            } else {
                entry.copy(matches = entry.matches.map { if (it.accountId == accountId) change(it) else it })
            }
        }
    }

    private companion object {
        const val FakeSearchMs = 900L
    }
}

/**
 * Song recognition behind one seam, so ShazamKit (via a small backend that signs the developer token),
 * AudD or ACRCloud can stand in later. The prototype's [FakeSongRecognizer] always "hears" the same song.
 */
internal interface SongRecognizer {
    suspend fun recognize(): RecognitionResult
}

internal sealed interface RecognitionResult {
    data class Match(val title: String, val artist: String, val album: String?, val coverUrl: String?, val isrc: String?) :
        RecognitionResult
    data object NoMatch : RecognitionResult
    data class Failed(val reason: String) : RecognitionResult
}

internal class FakeSongRecognizer(
    private val coverUrl: String?,
    private val listenMs: Long = 2_400L,
) : SongRecognizer {
    override suspend fun recognize(): RecognitionResult {
        delay(listenMs)
        return RecognitionResult.Match(
            title = "Supernova",
            artist = "ADÉLA",
            album = "Supernova",
            coverUrl = coverUrl,
            isrc = null,
        )
    }
}

/** The prototype's made-up Inbox. [cover] gives each a generated cover by seed. */
internal object InboxSamples {
    fun entries(cover: (String, Int) -> String?): List<InboxEntry> = listOf(
        InboxEntry(
            id = "e1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective", album = "Where I'm Meant to Be",
            coverUrl = cover("al0", 3), source = InboxSource.Recognized, addedMinutesAgo = 12,
            matches = listOf(
                found(InboxAccounts.Spotify, "Ajala", "Where I'm Meant to Be"),
                found(InboxAccounts.Navidrome, "Ajala", "Where I'm Meant to Be · FLAC"),
                found(InboxAccounts.AppleMusic, "Ajala (Single Edit)", "Ajala - Single"),
            ),
        ),
        InboxEntry(
            id = "e2", kind = InboxKind.Album, title = "Blue Rev", artist = "Alvvays", album = null,
            coverUrl = cover("al9", 12), source = InboxSource.Scanned, addedMinutesAgo = 135,
            matches = listOf(
                found(InboxAccounts.Spotify, "Blue Rev", "2022 · 14 songs"),
                missing(InboxAccounts.Navidrome),
                found(InboxAccounts.AppleMusic, "Blue Rev", "2022 · 14 songs"),
            ),
        ),
        InboxEntry(
            id = "e3", kind = InboxKind.Song, title = "Image", artist = "Magdalena Bay", album = "Mercurial World",
            coverUrl = cover("al8", 11), source = InboxSource.Shared, sourceService = "Spotify", addedMinutesAgo = 60 * 26,
            matches = listOf(
                found(InboxAccounts.Spotify, "Image", "Mercurial World"),
                found(InboxAccounts.Navidrome, "Image", "Mercurial World (Deluxe)"),
                found(InboxAccounts.AppleMusic, "Image", "Mercurial World"),
            ),
        ),
        InboxEntry(
            id = "e4", kind = InboxKind.Album, title = "Cherry Blossom", artist = "Aimer", album = null,
            coverUrl = cover("al11", 14), source = InboxSource.Link, sourceService = "Apple Music", addedMinutesAgo = 60 * 50,
            matches = listOf(
                found(InboxAccounts.Spotify, "Cherry Blossom", "2016 · 2 songs"),
                missing(InboxAccounts.Navidrome),
                found(InboxAccounts.AppleMusic, "Cherry Blossom", "2016 · 2 songs", inLibrary = true),
            ),
        ),
        InboxEntry(
            id = "e5", kind = InboxKind.Song, title = "Say It Now", artist = "Hannah Jadagu", album = "Describe",
            coverUrl = cover("al4", 7), source = InboxSource.Searched, addedMinutesAgo = 60 * 24 * 3,
            matches = listOf(
                found(InboxAccounts.Spotify, "Say It Now", "Describe"),
                missing(InboxAccounts.Navidrome),
                found(InboxAccounts.AppleMusic, "Say It Now", "Describe"),
            ),
        ),
        InboxEntry(
            id = "e6", kind = InboxKind.Song, title = "Pharmacist", artist = "Alvvays", album = "Blue Rev",
            coverUrl = cover("al9", 12), source = InboxSource.Tile, addedMinutesAgo = 60 * 24 * 5,
            matches = listOf(
                found(InboxAccounts.Spotify, "Pharmacist", "Blue Rev"),
                missing(InboxAccounts.Navidrome),
                found(InboxAccounts.AppleMusic, "Pharmacist", "Blue Rev"),
            ),
        ),
        InboxEntry(
            id = "e7", kind = InboxKind.Song, title = "Fading", artist = "Alice Phoebe Lou", album = "Glow",
            coverUrl = cover("al12", 2), source = InboxSource.Link, sourceService = "QQ 音乐", addedMinutesAgo = 60 * 24 * 8,
            matches = listOf(
                missing(InboxAccounts.Spotify),
                missing(InboxAccounts.Navidrome),
                InboxMatch("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC, InboxMatch.State.Searching),
            ),
        ),
    )

    /** Three more, for a full Inbox (10 / 10: the last one rolls off next). */
    fun more(cover: (String, Int) -> String?): List<InboxEntry> = listOf(
        InboxEntry(
            id = "e8", kind = InboxKind.Album, title = "Glow On", artist = "Turnstile", album = null,
            coverUrl = cover("al7", 10), source = InboxSource.Scanned, addedMinutesAgo = 60 * 24 * 10,
            matches = listOf(
                found(InboxAccounts.Spotify, "Glow On", "2021 · 15 songs"),
                found(InboxAccounts.Navidrome, "Glow On", "2021 · 15 songs · FLAC"),
                found(InboxAccounts.AppleMusic, "Glow On", "2021 · 15 songs"),
            ),
        ),
        InboxEntry(
            id = "e9", kind = InboxKind.Song, title = "Kill Bill", artist = "SZA", album = "SOS",
            coverUrl = cover("al5", 8), source = InboxSource.Recognized, addedMinutesAgo = 60 * 24 * 13,
            matches = listOf(
                found(InboxAccounts.Spotify, "Kill Bill", "SOS"),
                missing(InboxAccounts.Navidrome),
                found(InboxAccounts.AppleMusic, "Kill Bill", "SOS"),
            ),
        ),
        InboxEntry(
            id = "e10", kind = InboxKind.Song, title = "American Teenager", artist = "Ethel Cain", album = "Preacher's Daughter",
            coverUrl = cover("al10", 13), source = InboxSource.Searched, addedMinutesAgo = 60 * 24 * 20,
            matches = listOf(
                found(InboxAccounts.Spotify, "American Teenager", "Preacher's Daughter"),
                found(InboxAccounts.Navidrome, "American Teenager", "Preacher's Daughter"),
                found(InboxAccounts.AppleMusic, "American Teenager", "Preacher's Daughter"),
            ),
        ),
    )
}
