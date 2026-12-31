package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.Immutable
import com.gpo.yoin.shared.inbox.InboxWords
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.data.inbox.InboxCapacity
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxItem
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.inbox.InboxPlaylistMatch
import com.gpo.yoin.data.inbox.InboxPlaylistMatchProgress
import com.gpo.yoin.data.inbox.InboxSearchKey
import com.gpo.yoin.data.inbox.InboxUnsavable
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.image.CopiedLine
import com.gpo.yoin.data.inbox.image.CopiedText
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.InboxPictures
import com.gpo.yoin.data.inbox.originalOn
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.shared.openin.YoinMusicLinkParser

/** One account's line under an entry. */
sealed interface InboxAccountState {
    data class Found(
        val title: String,
        val detail: String?,
        val year: Int?,
        val trackCount: Int?,
        val inLibrary: Boolean,
        /** Its id there, without the service's name. */
        val mediaId: String? = null,
    ) : InboxAccountState

    data object NotFound : InboxAccountState

    data object Searching : InboxAccountState
}

/** What an account's emblem shows ([com.gpo.yoin.ui.settings.AccountAvatar]): its shape, its letter or picture. */
@Immutable
data class InboxAccountFace(val shape: Int = 0, val monogram: String = "", val photoUrl: String? = null)

@Immutable
data class InboxAccountUi(
    val profileId: String,
    val name: String,
    /** [com.gpo.yoin.data.model.MediaId.PROVIDER_SPOTIFY] etc. */
    val provider: String,
    val isActive: Boolean,
    val state: InboxAccountState,
    val face: InboxAccountFace = InboxAccountFace(),
)

/** Live auto-match progress shown beside a shared playlist row (M3E wavy ring + "32/64"). */
@Immutable
data class InboxPlaylistProgressUi(
    val done: Int,
    val total: Int,
    val profileName: String,
)

/**
 * The audio an entry carries itself (Inbox phase 2), as its row shows it: a Navidrome share ([from]: its server) or
 * a file ([from]: the app it came from, null when unknown; [format] "FLAC").
 */
@Immutable
data class InboxOriginalUi(
    val type: InboxOriginal.Type,
    val from: String?,
    val format: String?,
    val trackCount: Int,
    val downloadable: Boolean,
    val expired: Boolean,
    val playable: Boolean,
)

/**
 * A screenshot or photo kept in the Inbox, as the scrapbook shows it (YOI-97): the copy ([filePath]), its shape, and
 * what reading it found. [stickers] are the songs found for sure (the wall shows two, then "+n"); [reviewCount] those
 * only likely (待确认, on the opened image only).
 */
@Immutable
data class InboxImageUi(
    val filePath: String,
    val width: Int,
    val height: Int,
    val screenshot: Boolean,
    val appName: String?,
    val reading: InboxImageReading,
    val stickers: List<InboxStickerUi> = emptyList(),
    val reviewCount: Int = 0,
    /** [InboxImageReading.Unreached]: the names picked out, not looked for yet. */
    val names: List<String> = emptyList(),
    /** How many pictures the entry has; this one is the first (YOI-226). */
    val count: Int = 1,
    /** The next ones, seen behind the first ([InboxPrintsBehind] at most). */
    val behind: List<InboxPrintUi> = emptyList(),
) {
    /** Height over width, kept within what a scrapbook piece shows (a long screenshot shows its top). */
    val aspect: Float get() = if (width <= 0 || height <= 0) 1f else (height.toFloat() / width).coerceIn(0.6f, 1.35f)
}

/** A picture as a print shows it: the copy ([filePath]) and its shape. */
@Immutable
data class InboxPrintUi(val filePath: String, val width: Int, val height: Int)

/** How many of an entry's other pictures its print has behind it: enough to say there are several. */
internal const val InboxPrintsBehind = 2

/** How far reading an image has got. */
enum class InboxImageReading {
    /** Its text is being read. */
    Reading,

    /** Its text is read; the names in it are being picked out and looked for. */
    Looking,

    /** Waiting for the text reader: Play services is still downloading it (a fresh install); read once it is here. */
    Downloading,

    /** Read; songs found, likely, or none. */
    Done,

    /** The names are picked out, but no account could be asked (offline, signed out, none): tried again later. */
    Unreached,

    /** No text in it (a photo): Google Lens is the way in. */
    NoText,

    /** The read failed for now (the models still downloading), or was cleared. */
    NotRead,
    ;

    /** Reading or looking: the page's and the card's spinner. */
    val working: Boolean get() = this == Reading || this == Looking
}

/**
 * How far [row] has got: the one source the Inbox card and the opened picture's page both show (one said 识别文字
 * while the other said 查找歌曲, YOI-97 on the Fold).
 */
internal fun imageReadingOf(row: InboxImageRow): InboxImageReading = when (row.textState) {
    InboxImageRow.TEXT_PENDING -> InboxImageReading.Reading
    InboxImageRow.TEXT_WAITING -> InboxImageReading.Downloading
    InboxImageRow.TEXT_NONE -> InboxImageReading.NoText
    InboxImageRow.TEXT_FAILED, InboxImageRow.TEXT_CLEARED -> InboxImageReading.NotRead
    else -> when (row.songsState) {
        InboxImageRow.SONGS_PENDING -> InboxImageReading.Looking
        InboxImageRow.SONGS_UNREACHED -> InboxImageReading.Unreached
        else -> InboxImageReading.Done
    }
}

/**
 * How far an entry's pictures ([each]) have got together, [songs] being on its list or not: it is busy while there is
 * nothing to show and one is still being read; then what helps on comes first (a reader on its way, accounts to be asked).
 */
internal fun imageReadingOf(each: List<InboxImageReading>, songs: Boolean): InboxImageReading {
    val working = each.filter { it.working }
    if (working.isNotEmpty() && (!songs || working.size == each.size)) return working.first()
    return ReadingOrder.firstOrNull { it in each } ?: InboxImageReading.Done
}

private val ReadingOrder = listOf(
    InboxImageReading.Downloading,
    InboxImageReading.Unreached,
    InboxImageReading.Done,
    InboxImageReading.NotRead,
    InboxImageReading.NoText,
)

/** A song found in a picture, stuck on its corner. */
@Immutable
data class InboxStickerUi(
    val key: String,
    val title: String,
    val artist: String?,
    val coverUrl: String?,
    val saved: Boolean,
)

/** An entry's pictures as the scrapbook shows them; [cover] draws a found song's cover (null when it can't). Null: none left. */
internal fun imageUi(pictures: InboxPictures, cover: (ImageSong) -> String?): InboxImageUi? {
    val row = pictures.shown.firstOrNull() ?: return null
    val songs = pictures.songs.map { it.song }
    val each = pictures.shown.map(::imageReadingOf)
    // The wall waits for all of them: more may be found.
    val reading = each.firstOrNull { it.working } ?: imageReadingOf(each, songs.isNotEmpty())
    return InboxImageUi(
        filePath = row.filePath,
        width = row.width,
        height = row.height,
        screenshot = row.screenshot,
        appName = row.appName,
        reading = reading,
        stickers = songs.filter { it.found }.map {
            InboxStickerUi(
                key = it.key,
                title = it.title ?: it.candidateTitle,
                artist = it.artist,
                coverUrl = cover(it),
                saved = it.saved,
            )
        },
        reviewCount = songs.count { it.state == ImageSong.REVIEW },
        names = if (reading == InboxImageReading.Unreached) songs.map { it.candidateTitle } else emptyList(),
        count = pictures.shown.size,
        behind = pictures.shown.drop(1).take(InboxPrintsBehind).map { InboxPrintUi(it.filePath, it.width, it.height) },
    )
}

/**
 * A photo taken or a picture picked in the "+" sheet's 图像 (YOI-146) whose reading found one song for sure and nothing
 * to check: it is kept as that song — the song leads (on the wall and on its page), the picture a small thumbnail
 * beside it. Anything else (a screenshot shared in, several pictures or songs, none) stays a picture with its page as before.
 */
internal fun isSongFirst(origin: InboxOrigin, reading: InboxImageReading, found: Int, review: Int): Boolean =
    (origin == InboxOrigin.Camera || origin == InboxOrigin.Picked) && reading == InboxImageReading.Done && found == 1 && review == 0

/** The one song a song-first picture is kept as ([isSongFirst]); null for any other row. */
internal val InboxRowUi.songFirst: InboxStickerUi?
    get() = image?.takeIf { it.count == 1 && isSongFirst(origin, it.reading, it.stickers.size, it.reviewCount) }?.stickers?.firstOrNull()

/** Whether a row's entry is what plays now: its cover shows the playing or paused mark. */
enum class InboxPlayState { Idle, Playing, Paused }

/**
 * What plays now, as the Inbox needs it: the entry a temporary track plays from ([entryId]), else the track's own
 * id ([provider] and [rawId], a matched own-account version).
 */
@Immutable
data class InboxNowPlaying(
    val entryId: String?,
    val provider: String?,
    val rawId: String?,
    val isPlaying: Boolean,
)

/** What a pull to the start does with a playlist, in the account in use. */
enum class InboxPlaylistAdd {
    /** The account is on its link's own service: the playlist itself is saved there, its songs known or not. */
    Original,

    /** Every song was found: it goes into the Library as it is. */
    Whole,

    /** Some weren't, or not yet: its songs open. */
    Review,
}

@Immutable
data class InboxRowUi(
    val id: String,
    val kind: InboxKind,
    val title: String,
    val artist: String,
    val album: String?,
    val coverUrl: String?,
    val origin: InboxOrigin,
    val originService: String?,
    val listedAt: Long,
    /** The account in use first. Empty for an entry not looked for per account (a playlist, a link not read yet). */
    val accounts: List<InboxAccountUi>,
    /** The link it was shared from, when it was (opens it in Yoin). */
    val linkUrl: String? = null,
    /** Kept from a link not read yet: the row says "<service> link · Will match later". */
    val pending: Boolean = false,
    /**
     * An artist put in from Yoin's menus whose service has no public link (a Navidrome artist): its id there
     * ([com.gpo.yoin.data.model.MediaId] as a string), opened as Yoin's own artist page in the account it was
     * added from (its one match, [InboxViewModel.open]).
     */
    val artistId: String? = null,
    /** Live auto-match progress when this row is a shared playlist currently matching. */
    val playlistProgress: InboxPlaylistProgressUi? = null,
    /** Audio of its own (a Navidrome share, a file shared in): it plays before it is kept anywhere. */
    val original: InboxOriginalUi? = null,
    /** It is what plays now. */
    val playState: InboxPlayState = InboxPlayState.Idle,
    /** A screenshot or photo (YOI-97): the picture and the songs found in it. */
    val image: InboxImageUi? = null,
    /** The page a tap opens; null where it has none it can open now: it opens as a card on the wall. */
    val page: InboxPage? = null,
    /** A playlist the account in use can save, or be given a copy of as Yoin keeps its songs; else null. */
    val playlistAdd: InboxPlaylistAdd? = null,
) {
    /** A tap on its cover plays it: its own audio, else the version the account in use has. */
    val canPlay: Boolean
        get() = original?.playable == true || (canAddHere && (kind == InboxKind.Song || kind == InboxKind.Album)) ||
            playState != InboxPlayState.Idle

    /** One of the accounts found it: there is a library to keep it in (收到我的资料库 lists it). */
    val hasDestination: Boolean
        get() = accounts.any { it.state is InboxAccountState.Found }

    /** The account in use has it: the row's 加入资料库 (button and pull) is on. */
    val canAddHere: Boolean
        get() = playlistAdd == InboxPlaylistAdd.Original || playlistAdd == InboxPlaylistAdd.Whole ||
            accounts.firstOrNull { it.isActive }?.state is InboxAccountState.Found

    /** Its songs are looked at before any is kept: a playlist with some still open, and every picture (YOI-226). */
    val checksSongs: Boolean
        get() = image != null || playlistAdd == InboxPlaylistAdd.Review

    /** A pull to the start does something: 加入资料库, or 核对歌曲 on the entry's own page. */
    val addable: Boolean
        get() = checksSongs || canAddHere

    /** Opened from its link, at the row's end: no account to add it in (a playlist, an artist, a link not read). */
    val opensFromLink: Boolean
        get() = linkUrl != null && accounts.isEmpty()

    /** Opened at the row's end: from its link, or as Yoin's own artist page ([artistId]). */
    val opensInYoin: Boolean
        get() = opensFromLink || (artistId != null && accounts.isEmpty())
}

/** What a piece of the wall opens as a page. */
sealed interface InboxPage {
    /** The picture itself: the songs found in it, its words, Lens. */
    data object Picture : InboxPage

    /** The songs Yoin keeps beside the entry: a list from text, a playlist read from its link, a share of several. */
    data object Songs : InboxPage

    /** Yoin's own page of an album, a playlist or an artist, in the account in use ([id]: a MediaId as a string). */
    data class Detail(val kind: InboxKind, val id: String) : InboxPage
}

/**
 * The page [item] opens at a tap ([InboxViewModel.open]'s way), when that can be told now and nothing else happens on
 * the way: no search, no other account taken into use, nothing outside Yoin. A song has none.
 */
private fun pageOf(item: InboxItem, active: Profile?, original: InboxOriginal?, picture: Boolean, addsWhole: Boolean): InboxPage? {
    val entry = item.entry
    if (picture) return InboxPage.Picture
    if (original != null) return InboxPage.Songs.takeIf { original.tracks.size > 1 }
    if (entry.pending || entry.kind == InboxKind.Song || entry.kind == InboxKind.Image) return null
    // A share that hasn't answered yet has no songs to list.
    if (entry.fromNavidromeShare) return null
    if (entry.keepsSongs) {
        // A Spotify or Apple Music playlist with nothing to look over: the account on its service has its own page.
        val own = if (addsWhole && entry.songsKept) active?.let { linkedIn(entry, it) } else null
        return if (own != null) InboxPage.Detail(entry.kind, own) else InboxPage.Songs
    }
    val id = active?.let { foundIn(item, it) ?: linkedIn(entry, it) } ?: ownArtistId(entry)
        // Found in another account only: that id opens nothing here.
        ?.takeIf { item.matches.values.none { it.state is InboxMatch.State.Found } }
        ?: return null
    return InboxPage.Detail(entry.kind, id)
}

private fun foundIn(item: InboxItem, account: Profile): String? = item.matches[account.id]?.let { match ->
    (match.state as? InboxMatch.State.Found)?.let { MediaId(match.provider, it.mediaId).toString() }
}

/** What [entry]'s link names, where it is a link of [account]'s own service. */
private fun linkedIn(entry: InboxEntry, account: Profile): String? = entry.linkUrl?.let(YoinMusicLinkParser::parse)
    ?.takeIf { OpenInRouting.routeToProfile(it, account) is OpenInTarget.Hit }
    ?.let(OpenInRouting::hitAction)?.id?.toString()

/** [entry]'s own artist page in Yoin: an artist from Yoin's menus with no link to open it by. */
internal fun ownArtistId(entry: InboxEntry): String? {
    if (entry.kind != InboxKind.Artist || entry.linkUrl != null) return null
    val provider = entry.originProvider ?: return null
    val id = entry.originId?.takeIf(String::isNotBlank) ?: return null
    return MediaId(provider, id).toString()
}

@Immutable
data class InboxUiState(
    val rows: List<InboxRowUi> = emptyList(),
    /** The cap in force; null for the unlimited Inbox (no footnote, never full). */
    val limit: Int? = InboxCapacity.FREE_LIMIT,
    val loaded: Boolean = false,
    /** The unlimited Inbox's 已归档, newest archived first (no account lines); empty on the free Inbox. */
    val archived: List<InboxRowUi> = emptyList(),
    /** The free Inbox's one-time note after a first archive: archived items aren't kept. */
    val archiveNote: Boolean = false,
) {
    /** Nothing listed and nothing archived: the empty doodle. */
    val isEmpty: Boolean get() = rows.isEmpty() && archived.isEmpty()

    /** What the rows count for ([InboxCapacity.weightOf]). */
    val load: Int get() = rows.sumOf { InboxCapacity.weightOf(it.kind) }

    /** At the cap: the next add rolls the oldest off. */
    val full: Boolean get() = limit != null && load >= limit
}

/**
 * Where the "+" sheet is: its ways in ([Pick]), a photographed barcode's album, 听歌识曲, a pasted link kept in the
 * Inbox ([Link]: the share sheet's receipt, YOI-63), a song list to confirm, the songs typed words name ([Text],
 * YOI-146), a picked picture being read for a code ([Picture], YOI-146), the viewfinder ([Camera]), a photo just taken
 * and the songs on it ([Shot]), or an audio file being copied in ([File]).
 */
enum class InboxSheetMode { Pick, Camera, Shot, Barcode, Recognize, Link, TextList, Text, Picture, File }

/**
 * What words typed or pasted into the sheet's field came to when they were no link and no song list (YOI-146): the
 * songs they name (Gemini Nano, else the AI service in Settings, else the rules; each looked for in every account),
 * or none (then Library's search for them is offered).
 */
sealed interface InboxTextState {
    data object Idle : InboxTextState

    data class Reading(val text: String) : InboxTextState

    data class Found(val text: String, val hits: List<InboxHitUi>) : InboxTextState

    data class None(val text: String) : InboxTextState

    /** The look-up didn't go through (no account answered, or not in time): 重试 asks again. */
    data class Failed(val text: String) : InboxTextState
}

/**
 * A text split into songs, on the page where that can be put right (#yoin:#120, Inbox phase 1; YOI-226): [text] with its
 * lines as they are read now, and [name], the heading it had (null: the page offers 文本歌单 · date). [id]: it is on an opened
 * picture's list already ([com.gpo.yoin.data.local.InboxCopiedRow]), which has no name; else it is kept as one playlist.
 */
@Immutable
data class InboxTextListDraft(val name: String?, val text: CopiedText, val id: String? = null) {
    val songs: List<CopiedLine> get() = text.lines.filter { it.isSong }
    val picked: Int get() = text.picked
}

/** Why the paste field opened, or what was wrong with what was pasted into it. */
enum class InboxPasteProblem {
    /** 粘贴 tapped with nothing on the clipboard (no text, no picture). */
    ClipboardEmpty,

    /** What was handed in has no music link Yoin reads (or its service is turned off), and isn't words to read. */
    NoLink,

    /** A share on the listener's own server: in their library already (Inbox phase 2). */
    OwnServer,

    /** A link into a Navidrome web app: it needs a login, a public share link plays. */
    NeedsPublicShare,

    /** A Navidrome share that is gone. */
    ShareExpired,

    /** The audio file picked couldn't be read, or isn't one Yoin plays. */
    File,
}

/** 听歌识曲 in the "+" sheet: asking for the microphone, listening, and what it found. */
sealed interface InboxRecognizeState {
    data object Idle : InboxRecognizeState

    /** Before Android asks: why Yoin wants the microphone, and that Apple matches the audio. */
    data object Rationale : InboxRecognizeState

    /** No microphone. [permanent]: Android won't ask again, so the way is the app's settings. */
    data class Denied(val permanent: Boolean) : InboxRecognizeState

    data object Listening : InboxRecognizeState

    /** The microphone is closed: matching, then finding it in the account in use. */
    data object Matching : InboxRecognizeState

    /** Found, resolved to the account in use, not added: 重试 or 加入收件箱. */
    data class Found(val hit: InboxHitUi) : InboxRecognizeState

    /** 加入收件箱 pressed: the sheet sinks while [hit] flies into the list. */
    data class Adding(val hit: InboxHitUi) : InboxRecognizeState

    data object NoMatch : InboxRecognizeState

    data class Failed(val reason: RecognitionError) : InboxRecognizeState
}

/** A barcode or recognition result in the sheet. */
@Immutable
data class InboxHitUi(
    val key: String,
    val kind: InboxKind,
    val title: String,
    val line: String,
    val coverUrl: String?,
    val inInbox: Boolean,
    val draft: InboxDraft,
    /** A QR code's music link: added as the link pasted is ([ShareToInbox]), not by [draft]. */
    val link: String? = null,
)

sealed interface InboxBarcodeState {
    data object Idle : InboxBarcodeState

    data class Looking(val code: String) : InboxBarcodeState

    data class Found(val code: String, val hit: InboxHitUi) : InboxBarcodeState

    data class None(val code: String) : InboxBarcodeState

    /** MusicBrainz couldn't be reached (or answered with an error): 重试 asks again. */
    data class Failed(val code: String) : InboxBarcodeState
}

@Immutable
data class InboxSheetState(
    val open: Boolean = false,
    val mode: InboxSheetMode = InboxSheetMode.Pick,
    /**
     * The field asks for the keyboard (the widget's 链接和文本 found nothing on the clipboard); [pasteProblem] says
     * what was wrong with the last paste, null once typing.
     */
    val pasteField: Boolean = false,
    val pasteProblem: InboxPasteProblem? = null,
    /** The pasted link, kept: what [InboxSheetMode.Link] shows (as sharing a link in does). */
    val shared: ShareToInboxState? = null,
    val barcode: InboxBarcodeState = InboxBarcodeState.Idle,
    /** Where [barcode]'s picture came from: 选图片's pick ([InboxOrigin.Picked]) offers 选图片 again, a photo 重新拍照. */
    val barcodeOrigin: InboxOrigin? = null,
    /** 识别歌曲 is offered: a recognizer is built in and a developer token is in hand. */
    val canRecognize: Boolean = false,
    val recognize: InboxRecognizeState = InboxRecognizeState.Idle,
    /** Listening and the level has stayed near silence a while: 听不太清，靠近声音来源试试. */
    val quietHint: Boolean = false,
    /** What [InboxSheetMode.TextList] confirms: pasted text that reads as a song list. */
    val textList: InboxTextListDraft? = null,
    /** What [InboxSheetMode.Text] shows: the songs typed words name. */
    val text: InboxTextState = InboxTextState.Idle,
    /** Those words went to the AI service in Settings, which picked the songs' names out of them. */
    val textSent: Boolean = false,
    /** The sheet is done (a picture kept, a file in): it sinks, then closes. */
    val leaving: Boolean = false,
    /** 拍照: whether the viewfinder may show, what it holds on to, and the photo (or the picked picture) in hand. */
    val camera: InboxCameraAccess = InboxCameraAccess.Granted,
    val sight: InboxSight = InboxSight.None,
    val shot: InboxShot? = null,
)

/** Where 识别 on an entry's own audio file is (YOI-146). */
enum class InboxFileRecognition {
    Working,

    /** Found: the entry took the song's name and is being looked for again. */
    Matched,

    NoMatch,

    /** The matching service couldn't be reached. */
    Offline,

    /** The file couldn't be read, or the recognizer couldn't start. */
    Failed,
}

/** The moments 听歌识曲 marks with a haptic. */
enum class InboxRecognizeEvent {
    /** The microphone opened: a light tick. */
    ListeningStarted,

    /** A song found: a clear confirm, played as its cover completes. */
    Found,

    /** Nothing matched: a soft pluck, nothing like an error. */
    NoMatch,

    /** 加入收件箱: the song landed in its row, a tick. */
    Landed,
}

/** A recognized song flying into the list: [entryId]'s row hides its cover until [landed], then shows its words. */
@Immutable
data class InboxLanding(val entryId: String, val hit: InboxHitUi, val landed: Boolean = false)

/**
 * The list as the page shows it: each entry with one line per account (the one in use first), an account it
 * hasn't been looked for in yet — or is being looked for in now — reading as searching.
 */
/** An archived entry as a row of 已归档 (no account lines). */
internal fun archivedRow(entry: InboxEntry, coverUrl: String?, image: InboxImageUi? = null): InboxRowUi = InboxRowUi(
    id = entry.id,
    kind = entry.kind,
    title = entry.title,
    artist = entry.artist,
    album = entry.album,
    coverUrl = coverUrl,
    origin = entry.origin,
    originService = entry.originService,
    listedAt = entry.listedAt,
    accounts = emptyList(),
    linkUrl = entry.linkUrl,
    pending = entry.pending,
    artistId = ownArtistId(entry),
    image = image,
)

internal fun inboxRows(
    items: List<InboxItem>,
    profiles: List<Profile>,
    activeProfileId: String?,
    searching: Set<InboxSearchKey>,
    activePlaylistMatch: InboxPlaylistMatchProgress? = null,
    originals: Map<String, InboxOriginal> = emptyMap(),
    nowPlaying: InboxNowPlaying? = null,
    images: Map<String, InboxImageUi> = emptyMap(),
    faces: Map<String, InboxAccountFace> = emptyMap(),
    playlistMatches: Map<String, Map<String, InboxPlaylistMatch>> = emptyMap(),
    unsavable: Set<InboxUnsavable> = emptySet(),
    coverUrl: (InboxEntry) -> String?,
): List<InboxRowUi> {
    val ordered = profiles.sortedByDescending { it.id == activeProfileId }
    val active = profiles.firstOrNull { it.id == activeProfileId }
    return items.map { item ->
        val live = activePlaylistMatch?.takeIf { it.entryId == item.entry.id }
        val progressUi = live?.let { InboxPlaylistProgressUi(it.done, it.total, it.profileName) }
        InboxRowUi(
            id = item.entry.id,
            kind = item.entry.kind,
            title = item.entry.title,
            artist = item.entry.artist,
            album = item.entry.album,
            coverUrl = coverUrl(item.entry),
            origin = item.entry.origin,
            originService = item.entry.originService,
            listedAt = item.entry.listedAt,
            linkUrl = item.entry.linkUrl,
            pending = item.entry.pending,
            artistId = ownArtistId(item.entry),
            playlistProgress = progressUi,
            original = originals[item.entry.id]?.let(::originalUi),
            playState = playStateOf(item, activeProfileId, nowPlaying),
            image = images[item.entry.id],
            page = pageOf(
                item = item,
                active = active,
                original = originals[item.entry.id],
                picture = item.entry.id in images,
                addsWhole = active?.let { playlistMatches[item.entry.id]?.get(it.id) }?.addsWhole == true,
            ),
            playlistAdd = active?.let { account ->
                val savable = InboxUnsavable(item.entry.id, account.id) !in unsavable
                playlistAddOf(item.entry, account, playlistMatches[item.entry.id]?.get(account.id), savable)
            },
            // A playlist, an artist or a link not read yet isn't looked for per account: no lines.
            accounts = if (!item.entry.matchable) emptyList() else ordered.map { profile ->
                val match = item.matches[profile.id]
                val state = when {
                    InboxSearchKey(item.entry.id, profile.id) in searching || match == null -> InboxAccountState.Searching
                    else -> when (val s = match.state) {
                        is InboxMatch.State.Found -> InboxAccountState.Found(s.title, s.detail, s.year, s.trackCount, s.inLibrary, s.mediaId)
                        InboxMatch.State.NotFound -> InboxAccountState.NotFound
                    }
                }
                InboxAccountUi(
                    profileId = profile.id,
                    name = profile.displayName,
                    provider = profile.provider,
                    isActive = profile.id == activeProfileId,
                    state = state,
                    face = faces[profile.id] ?: InboxAccountFace(),
                )
            },
        )
    }
}

private fun playlistAddOf(entry: InboxEntry, account: Profile, match: InboxPlaylistMatch?, savable: Boolean): InboxPlaylistAdd? = when {
    savable && entry.originalOn(account) != null -> InboxPlaylistAdd.Original
    !entry.keepsSongs || !account.takesPlaylists -> null
    match?.addsWhole == true -> InboxPlaylistAdd.Whole
    else -> InboxPlaylistAdd.Review
}

/** A playlist with its songs can be made on this account. */
internal val Profile.takesPlaylists: Boolean
    get() = Capability.PLAYLIST_IMPORT in ServiceFeatureCatalog.forProvider(provider).capabilities

internal fun originalUi(original: InboxOriginal): InboxOriginalUi = InboxOriginalUi(
    type = original.type,
    from = when (original.type) {
        InboxOriginal.Type.NavidromeShare -> original.host
        InboxOriginal.Type.File -> original.appName
    },
    format = original.format?.uppercase(java.util.Locale.ROOT),
    trackCount = original.tracks.size,
    downloadable = original.downloadable,
    expired = original.expired,
    playable = original.playable,
)

/** Whether [item] is what plays now: its own audio, or the version its active account found. */
private fun playStateOf(item: InboxItem, activeProfileId: String?, nowPlaying: InboxNowPlaying?): InboxPlayState {
    nowPlaying ?: return InboxPlayState.Idle
    val here = if (nowPlaying.entryId != null) {
        nowPlaying.entryId == item.entry.id
    } else {
        val match = item.matches[activeProfileId]
        val found = match?.state as? InboxMatch.State.Found
        item.entry.kind == InboxKind.Song && found != null && match.provider == nowPlaying.provider &&
            found.mediaId == nowPlaying.rawId
    }
    return when {
        !here -> InboxPlayState.Idle
        nowPlaying.isPlaying -> InboxPlayState.Playing
        else -> InboxPlayState.Paused
    }
}

/**
 * What Library search found in the Inbox (YOI-97: the Inbox has no search of its own; its entries are searched with
 * everything else): for [query], the entries that hold it ([rows], listed first, then archived ones, [archivedIds]),
 * and for a picture found by its words the line they were on ([snippets], the words lit).
 */
@Immutable
data class InboxFoundUi(
    val query: String,
    val rows: List<InboxRowUi> = emptyList(),
    val archivedIds: Set<String> = emptySet(),
    val snippets: Map<String, SearchFragment> = emptyMap(),
) {
    val isEmpty: Boolean get() = rows.isEmpty()
}

/**
 * What [query] finds among [rows] and [archived]: an entry whose title, artist, album, source or picture's app (and
 * the songs found on it) hold every word of it, or a picture whose words do ([textHits]: the full-text index's answer,
 * entry → the words read). Null for a blank query: no search.
 */
internal fun inboxSearch(
    query: String,
    rows: List<InboxRowUi>,
    archived: List<InboxRowUi>,
    textHits: Map<String, String?>,
): InboxFoundUi? {
    if (query.isBlank()) return null
    val found = ArrayList<InboxRowUi>()
    val archivedIds = HashSet<String>()
    val snippets = HashMap<String, SearchFragment>()
    val listedIds = rows.mapTo(HashSet()) { it.id }
    (rows + archived).forEach { row ->
        val image = row.image
        val fields = buildList {
            add(row.title)
            add(row.artist)
            add(row.album)
            add(row.originService)
            image?.appName?.let(::add)
            image?.stickers?.forEach { add(it.title); add(it.artist) }
        }
        val byText = row.id in textHits
        if (!byText && !InboxWords.matchesAny(query, *fields.toTypedArray())) return@forEach
        if (found.any { it.id == row.id }) return@forEach
        found += row
        if (row.id !in listedIds) archivedIds += row.id
        if (byText) InboxWords.snippet(query, textHits[row.id])?.let { snippets[row.id] = it }
    }
    return InboxFoundUi(query.trim(), found, archivedIds, snippets)
}
