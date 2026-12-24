package com.gpo.yoin.desktop.notes

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.gpo.yoin.desktop.app.ConfirmSpec
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.itemKey
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.trackKeyOf
import com.gpo.yoin.desktop.image.ArtworkUrls
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.mem_switch_confirm_album
import com.gpo.yoin.desktop.res.mem_switch_title
import com.gpo.yoin.desktop.res.mention_no_album
import com.gpo.yoin.desktop.res.mention_switch_body
import com.gpo.yoin.shared.notes.MentionAccountRef
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteBacklinkKind
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.symbols.YoinSymbols
import java.util.WeakHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

/*
 * The mentions in drawn notes for the account in use (Android NoteMentionController): whether each lands
 * ([landing], read in composition: one found later redraws the note), its cover, and where a click goes ([open]). A
 * mention on the account's own service that names no other account lands at once; any other is looked for in the
 * background over what this Mac knows. One another account owns opens there after asking, every time (YOI-100,
 * owner: "tell me it switches to the other account and stops what's playing, then let me confirm"). Unresolved
 * ones draw as plain words and take no click (owner 2026-11-22).
 */

/** The mentions of the window's notes; null draws every mention as one, not clickable (tests of a lone piece). */
val LocalNoteMentions = staticCompositionLocalOf<NoteMentions?> { null }

private val controllers = WeakHashMap<YoinApp, NoteMentions>()

/** The app's one mention controller (made on first use). */
val YoinApp.noteMentions: NoteMentions get() = synchronized(controllers) { controllers.getOrPut(this) { NoteMentions(this) } }

@Stable
class NoteMentions(private val app: YoinApp) {
    /** The @ picker open in a note field, or null ([MentionPickerHost] draws it). */
    val picker = MentionPickerState()

    private data class Key(val profileId: String?, val epoch: Int, val kind: MentionKind, val provider: String, val id: String, val account: String?)

    private val found = mutableStateMapOf<Key, MentionLanding>()
    private val asked = HashSet<Key>()
    private val bindingIds = mutableStateMapOf<String, String>()
    private val bindingAsked = HashSet<String>()

    @Volatile private var namesCache: Triple<Any?, Any?, MentionNames>? = null
    private var openJob: Job? = null
    private var openedAt = 0L

    // ------------------------------------------------------------------ accounts

    /** [account]'s mention key: its sync binding's id once read, else the Subsonic fingerprint id. */
    fun keyOf(account: Account): String? {
        if (bindingAsked.add(account.id)) {
            app.cloudSync?.let { sync -> app.launch { sync.activeBindingId(account.id)?.let { bindingIds[account.id] = it } } }
        }
        return mentionAccountKey(account, bindingIds[account.id])
    }

    fun refOf(account: Account) = MentionAccountRef(account.id, account.kind.source().provider(), keyOf(account))

    /** The account in use as mentions see it. */
    fun current(): MentionAccountRef? = app.store.data.value.activeAccount?.let(::refOf)

    /** Every account on this Mac (the one in use included). */
    fun accounts(): List<MentionAccountRef> = app.store.data.value.accounts.map(::refOf)

    // ------------------------------------------------------------------ names

    /** What the account in use knows by name: Library's lists and this Mac's plays of it. */
    fun names(): MentionNames {
        val contents = app.libraryFeed.state.value.contents
        val d = app.store.data.value
        namesCache?.let { (c, p, n) -> if (c === contents && p === d.plays) return n }
        val built = buildNames(contents, d.plays, d.activeAccount?.id, d.activeAccount?.kind?.source()) { ref -> app.library.value?.coverUrl(ref, 120) }
        namesCache = Triple(contents, d.plays, built)
        return built
    }

    private fun epoch(): Int = System.identityHashCode(app.libraryFeed.state.value.contents)

    // ------------------------------------------------------------------ landing

    /**
     * Where [mention] lands, read in composition (never writes state there): at once for the account's own; else the
     * answer found in the background, null until then (drawn as plain words meanwhile).
     */
    fun landing(mention: NoteMention): MentionLanding? {
        val current = current()
        if (MentionResolver.isOwnAtOnce(mention, current)) return MentionResolver.resolve(mention, current, names(), emptyList())
        val key = Key(current?.profileId, epoch(), mention.kind, mention.provider, mention.id, mention.account)
        found[key]?.let { return it }
        if (asked.add(key)) {
            app.launch {
                val answer = withContext(Dispatchers.Default) { MentionResolver.resolve(mention, current, names(), accounts()) }
                found[key] = answer
            }
        }
        return null
    }

    /** Whether [mention] draws as a mention (lands somewhere) rather than plain words. */
    fun isResolved(mention: NoteMention): Boolean = landing(mention).let { it != null && it !is MentionLanding.Unresolved }

    /** A landed mention's cover (an artist's picture), when this Mac has one. */
    fun artworkUrl(landing: MentionLanding?): String? = when (landing) {
        is MentionLanding.Here -> landing.coverUrl
        else -> null
    }

    /** The account a mention lands in, when it isn't the one in use. */
    fun ownerOf(landing: MentionLanding?): Account? =
        (landing as? MentionLanding.Elsewhere)?.let { e -> app.store.data.value.accounts.firstOrNull { it.id == e.profileId } }

    // ------------------------------------------------------------------ opening

    /**
     * Opens what [mention] names: an album's scrapbook, a song's album scrapbook at that song, an artist's page. One
     * another account owns asks first, then switches. One click at a time (a second while one is looked up, or right
     * after, does nothing).
     */
    fun open(mention: NoteMention) = once {
        val current = current()
        val landing = withContext(Dispatchers.Default) { MentionResolver.resolve(mention, current, names(), accounts()) }
        when (landing) {
            is MentionLanding.Here -> openHere(landing.mention.kind, landing.source, landing.macId, landing.albumMacId, mention.title)
            is MentionLanding.Elsewhere -> switchThenOpen(landing.profileId, mention.title) {
                openHere(mention.kind, landing.source, landing.macId, null, mention.title)
            }
            is MentionLanding.Unresolved -> Unit
        }
    }

    /** Opens where a 被提及 clipping was written (a song note: its album's scrapbook at the song); another account's after asking. */
    fun openBacklink(link: DeskBacklink) = once {
        val place = link.writing.payload
        val kind = if (link.writing.kind == NoteBacklinkKind.SongNote) MentionKind.Track else MentionKind.Album
        val owner = place.accountId?.takeIf { link.writing.elsewhere }
        if (owner == null) {
            openHere(kind, place.source, place.macId, place.albumMacId, place.title)
        } else {
            switchThenOpen(owner, place.title) { openHere(kind, place.source, place.macId, place.albumMacId, place.title) }
        }
    }

    private fun once(block: suspend () -> Unit) {
        if (openJob?.isActive == true) return
        if (System.currentTimeMillis() - openedAt < OPEN_COOLDOWN_MS) return
        openJob = app.launch {
            block()
            openedAt = System.currentTimeMillis()
        }
    }

    private suspend fun openHere(kind: MentionKind, source: DesktopSource, macId: String, albumMacId: String?, title: String) {
        when (kind) {
            MentionKind.Album -> {
                app.libraryFeed.state.value.contents?.albums?.firstOrNull { it.id == macId && it.source == source }?.let(app.details::rememberItem)
                app.nav.go(Route.Album(macId, source, scrapbook = true))
            }
            MentionKind.Track -> {
                val album = albumMacId ?: trackAlbum(source, macId, title)
                if (album != null) {
                    app.nav.go(Route.Album(album, source, focusTrackId = macId, scrapbook = true))
                } else {
                    app.showSnack(getString(Res.string.mention_no_album, title))
                }
            }
            MentionKind.Artist -> app.nav.go(Route.Artist(macId, source))
        }
    }

    /** A song's album: what this Mac knows, else the account's search for the title (the row with the same id). */
    private suspend fun trackAlbum(source: DesktopSource, macId: String, title: String): String? {
        names().byId(MentionKind.Track, macId)?.albumMacId?.let { return it }
        val lib = app.library.value?.takeIf { it.source == source } ?: return null
        return runCatching { lib.search(title).songs.firstOrNull { it.track.id == macId }?.albumId }.getOrNull()
    }

    private suspend fun switchThenOpen(profileId: String, subject: String, open: suspend () -> Unit) {
        val account = app.store.data.value.accounts.firstOrNull { it.id == profileId } ?: return
        app.dialog = ConfirmSpec(
            title = getString(Res.string.mem_switch_title, account.label),
            body = getString(Res.string.mention_switch_body, subject, account.label),
            confirm = getString(Res.string.mem_switch_confirm_album),
            cancel = getString(Res.string.dialog_cancel),
            icon = YoinSymbols.At,
            objectTitle = subject,
        ) {
            app.switchAccount(account.id)
            app.launch { open() }
        }
    }

    companion object {
        /** How long after opening a page another click is taken as the same one. */
        const val OPEN_COOLDOWN_MS = 600L
    }
}

/**
 * The names [accountId] knows: Library's songs, albums (recent ones too) and artists ([contents]), and this Mac's plays
 * of that account (their songs and albums; [coverUrl] builds a play's cover). A play's song lends its album to the same
 * song from Library when Library didn't say.
 */
fun buildNames(
    contents: LibraryContents?,
    plays: List<PlayRecord>,
    accountId: String?,
    source: DesktopSource?,
    coverUrl: (String?) -> String?,
): MentionNames {
    val mine = plays.filter { p -> (p.accountId == null || p.accountId == accountId) && (source == null || p.track.source == source) }
    val playedAlbum = HashMap<String, String>()
    mine.forEach { p -> p.track.albumId?.let { playedAlbum.putIfAbsent(trackKeyOf(p.track.source, p.track.id), it) } }
    val songs = LinkedHashMap<String, MentionName>()
    contents?.songs?.forEach { t ->
        val key = t.key
        songs.putIfAbsent(key, MentionName(t.track.id, t.track.title, t.track.artist, t.track.album, t.albumId ?: playedAlbum[key], t.track.coverUrl))
    }
    mine.forEach { p ->
        val t = p.track
        songs.putIfAbsent(trackKeyOf(t.source, t.id), MentionName(t.id, t.title, t.artist, t.album, t.albumId, coverUrl(t.coverRef) ?: ArtworkUrls.asUrl(t.coverRef, 120)))
    }
    val albums = LinkedHashMap<String, MentionName>()
    contents?.let { c ->
        (c.albums + c.recent.filter { it.kind == ItemKind.ALBUM }).forEach { a ->
            albums.putIfAbsent(a.key, MentionName(a.id, a.title, a.subtitle, coverUrl = a.coverUrl))
        }
    }
    mine.forEach { p ->
        val t = p.track
        val id = t.albumId ?: return@forEach
        val name = t.album ?: return@forEach
        albums.putIfAbsent(itemKey(t.source, ItemKind.ALBUM, id), MentionName(id, name, t.artist, coverUrl = coverUrl(t.coverRef) ?: ArtworkUrls.asUrl(t.coverRef, 120)))
    }
    val artists = contents?.artists.orEmpty().map { a -> MentionName(a.id, a.title, null, coverUrl = a.coverUrl) }
    return MentionNames(songs.values.toList(), albums.values.toList(), artists)
}

/** Ticks or unticks the to-do on [line] of [ref]'s note ([text], as drawn) and saves it (stamped, so it syncs). */
fun YoinApp.toggleTodo(ref: com.gpo.yoin.desktop.app.NoteRef, text: String, line: Int) {
    val toggled = com.gpo.yoin.shared.notes.NoteMarkup.toggleChecklist(text, line)
    if (toggled == text) return
    rebaseEdit(ref, text, line, toggled)
    editNote(ref, toggled)
}
