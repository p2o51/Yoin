package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.InboxCodeSong
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.InboxImageSongRecord
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.PictureTideCodes
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.mac.MacPictures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_image_copied
import com.gpo.yoin.desktop.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.inbox.image.AccountAsking
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.ImageSongJudge
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.JudgedSong
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrMerge
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import java.io.IOException
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

/*
 * The words in an Inbox picture and the songs they name (YOI-97 on desktop): Android's InboxImages pipeline with the
 * rules alone. The text is read on this computer (Vision on a Mac; there is no reader on Windows, where the picture's
 * search is the way), the names are picked out by Android's rules (RuleSongExtractor, in :shared) and looked up in the
 * listener's accounts, the one in use first, with Android's verdicts (ImageSongJudge): found, to check, not found.
 * A picture with a tide code (YOI-246) names its song by that instead, on Windows too: its words are not read.
 * No language model reads the names on the desktop (desktop 0.8 has no AI).
 */

/** Reads the words in a kept picture (Android `InboxTextReader`): its lines in reading order; throws when it can't. */
fun interface PictureTextReader {
    fun read(path: Path): List<OcrLine>

    companion object {
        /** Vision on a Mac; null where there's no reader (Windows). */
        fun platform(): PictureTextReader? = MacPictures.instance?.let(::VisionTextReader)
    }
}

/**
 * Vision in one pass that tells the languages apart itself (as the iPhone reads, PR #639): Chinese, Japanese, Korean
 * and English, no language correction. One forced pass per script, merged ([OcrMerge]), let the Korean pass write
 * Chinese lines as Hangul ("在晴天 - 周杰伦" → "1커 - 몸☆1"): Vision's confidences are too coarse to tell them apart.
 */
class VisionTextReader(private val mac: MacPictures) : PictureTextReader {
    override fun read(path: Path): List<OcrLine> {
        val lines = mac.read(path, LANGUAGES) ?: error("the picture couldn't be read")
        return OcrMerge.readingOrder(lines.filter { it.text.isNotBlank() })
    }

    companion object {
        /** Most wanted first; Vision detects which each line is in. */
        val LANGUAGES = listOf("zh-Hans", "zh-Hant", "ja-JP", "ko-KR", "en-US")
    }
}

private val pictureWork = Mutex()
private val judge = ImageSongJudge()

/** Whether this computer reads the words in pictures (a Mac). */
val YoinApp.readsPictures: Boolean get() = pictureText != null

/**
 * Reads the pictures not read yet (a tide code first, else the words) and looks up the names in those read but not looked
 * up (Android `InboxImages.workAll`): one picture at a time, in the background. A look-up no account answered is left for
 * later.
 */
fun YoinApp.inboxReadPictures() {
    if (pictureText == null && tideCodePages == null) return
    launch {
        pictureWork.withLock {
            store.data.value.inbox.filter { it.image != null }.forEach { e ->
                if (e.image?.codeChecked == false && e.image.textState != InboxImageRecord.TEXT_CLEARED) readCode(e.id)
                if (entryOf(e.id)?.image?.textState == null) readPicture(e.id)
                val now = entryOf(e.id)?.image ?: return@forEach
                if ((now.textState == InboxImageRecord.TEXT_READ || now.codeSong != null) && !now.songsChecked) checkPicture(e.id)
            }
        }
    }
}

/** The tide code in a kept picture; null without one, or where codes aren't read. */
internal suspend fun YoinApp.tideCodeIn(image: InboxImageRecord): TideCodeContent? {
    if (tideCodePages == null) return null
    return withContext(Dispatchers.Default) { runCatching { PictureTideCodes.read(Path.of(URI(image.fileUrl))) }.getOrNull() }
}

/**
 * Looks through [entryId] for a tide code. Its song takes the words' place; an album's code, or one no store has, leaves
 * the picture as it is. Offline, the words are read and the code is asked about again next time.
 */
private suspend fun YoinApp.readCode(entryId: String) {
    val pages = tideCodePages ?: return
    val image = entryOf(entryId)?.image ?: return
    val code = tideCodeIn(image)?.takeIf { it.kind == TideCodeKind.Song }
    val page = try {
        code?.let { pages.find(it) }
    } catch (_: IOException) {
        return
    }
    updatePicture(entryId) {
        if (page == null) {
            it.copy(codeChecked = true)
        } else {
            it.copy(
                codeChecked = true, codeSong = InboxCodeSong(page.title, page.artist), textState = InboxImageRecord.TEXT_NONE,
                lines = emptyList(), songsChecked = false,
            )
        }
    }
}

private fun YoinApp.entryOf(id: String): InboxEntryRecord? = store.data.value.inbox.firstOrNull { it.id == id }

private fun YoinApp.updatePicture(entryId: String, change: (InboxImageRecord) -> InboxImageRecord) {
    store.update { d -> d.copy(inbox = d.inbox.map { e -> if (e.id != entryId || e.image == null) e else e.copy(image = change(e.image)) }) }
}

/** Reads [entryId]'s words now (Android `InboxImages.read`). */
private suspend fun YoinApp.readPicture(entryId: String) {
    val reader = pictureText ?: return
    val image = entryOf(entryId)?.image ?: return
    inboxReadingIds += entryId
    try {
        val read = withContext(Dispatchers.IO) { runCatching { reader.read(Path.of(URI(image.fileUrl))) } }
        val lines = read.getOrNull()?.filter { it.text.isNotBlank() }
        val state = when {
            lines == null -> InboxImageRecord.TEXT_FAILED
            lines.isEmpty() -> InboxImageRecord.TEXT_NONE
            else -> InboxImageRecord.TEXT_READ
        }
        read.exceptionOrNull()?.let { CrashLog.warn("inbox", "picture not read: ${it.javaClass.simpleName}") }
        updatePicture(entryId) { it.copy(textState = state, lines = lines.orEmpty(), songsChecked = false) }
    } finally {
        inboxReadingIds -= entryId
    }
}

/** The accounts as the pictures ask them. */
private val pictureAsking = AccountAsking(restOf = ::restMsOf)

/** What was settled of a picture's names, by its entry, while some are still to be asked about. */
private val pictureRounds = ConcurrentHashMap<String, Map<SongCandidate, InboxImageSongRecord?>>()

/** How long Apple Music is left alone after a 429 it was already asked again after ([AppleMusicLibrary]), as on Android. */
private const val APPLE_MUSIC_REST_MS = 15 * 60_000L

/** How long a service asked to be left alone when [error] is its rate limit; null for any other failure. */
internal fun restMsOf(error: Throwable): Long? {
    val causes = generateSequence(error) { it.cause }
    return causes.filterIsInstance<SpotifyRateLimitException>().firstOrNull()?.retryAfterMs
        ?: APPLE_MUSIC_REST_MS.takeIf { causes.any { it is LibraryException && it.status == 429 } }
}

/**
 * What a look-up came to: the names answered, each with its song (null: a weak name no search backed), and in how long
 * to go on with the others when an account asked to be left alone.
 */
internal class NamesLooked(val settled: Map<SongCandidate, InboxImageSongRecord?>, val restMs: Long?)

internal suspend fun lookUpNames(
    candidates: List<SongCandidate>,
    readText: String,
    accounts: List<Account>,
    asking: AccountAsking,
    withLibrary: suspend (accountId: String, search: suspend (MusicLibrary) -> JudgedSong<TrackItem>?) -> JudgedSong<TrackItem>?,
): NamesLooked {
    val settled = HashMap<SongCandidate, InboxImageSongRecord?>()
    val rests = ArrayList<Long>()
    fun answered(candidate: SongCandidate, best: Pair<Account, JudgedSong<TrackItem>>?, restMs: Long?) = synchronized(settled) {
        val judged = best?.second
        val hit = judged?.hit
        if (judged == null || hit == null && restMs != null) {
            restMs?.let(rests::add)
            return@synchronized
        }
        settled[candidate] = when {
            // A name only a weak rule picked out (a lone word, a line's place) stays only if the search backs it.
            !judge.keeps(candidate, judged.verdict.takeIf { hit != null }) -> null
            hit == null -> InboxImageSongRecord(
                state = ImageVerdict.NotFound.code, candidateTitle = candidate.title, candidateArtist = candidate.artist,
                lines = candidate.lines,
            )
            else -> InboxImageSongRecord(
                accountId = best.first.id, source = hit.track.source, mediaId = hit.track.id, title = hit.track.title,
                artist = hit.track.artist, album = hit.track.album, coverRef = hit.coverRef,
                durationSec = hit.track.durationMs?.div(1000)?.toInt(), saved = hit.starred, state = judged.verdict.code,
                candidateTitle = judged.title, candidateArtist = judged.artist, lines = candidate.lines,
            )
        }
    }
    judge.find(candidates, accounts, asking = asking, idOf = { it.id }, readText = readText, onAnswer = ::answered) { account, candidate ->
        withLibrary(account.id) { lib ->
            judge.judge(
                candidate = candidate,
                readText = readText,
                search = { query -> lib.search(query).songs },
                titleOf = { it.track.title },
                artistOf = { it.track.artist },
            )
        }
    }
    return NamesLooked(settled, rests.minOrNull())
}

/** Picks the names out of [entryId]'s words and looks for them (Android `InboxImages.check`, the rules alone). */
private suspend fun YoinApp.checkPicture(entryId: String) {
    val image = entryOf(entryId)?.image ?: return
    val coded = image.codeSong
    val text = coded?.let { listOfNotNull(it.title, it.artist).joinToString("\n") } ?: OcrText(image.lines).dashesNormalized().text
    val candidates = coded?.let { listOf(SongCandidate(it.title, it.artist, CandidateRule.Labeled)) }
        ?: RuleSongExtractor.extract(OcrText(image.lines))
    if (candidates.isEmpty()) {
        updatePicture(entryId) { it.copy(songsChecked = true) }
        return
    }
    val active = store.data.value.activeAccount?.id
    val accounts = store.data.value.accounts.sortedBy { if (it.id == active) 0 else 1 }
    inboxLookingIds += entryId
    try {
        val earlier = pictureRounds[entryId].orEmpty()
        val looked = lookUpNames(candidates.filterNot { it in earlier }, text, accounts, pictureAsking) { id, search -> withAccountLibrary(id, search) }
        val settled = earlier + looked.settled
        // Not answered (or an account wants to be left alone): not "not found", but looked for again, those alone.
        val done = candidates.all { it in settled }
        if (done) pictureRounds.remove(entryId) else pictureRounds[entryId] = settled
        looked.restMs?.let { rest ->
            launch {
                delay(rest)
                inboxReadPictures()
            }
        }
        if (settled.isEmpty()) return
        val songs = candidates.mapNotNull { settled[it] }
        updatePicture(entryId) { now ->
            // Hand-made changes since (a song saved, torn off or stuck on by hand) stand.
            val before = now.songs.associateBy { it.key }
            val kept = songs.map { s -> before[s.key]?.takeIf { it.saved || it.dismissed || it.fixed } ?: s }
            val keys = kept.map { it.key }.toSet()
            // Those of the words stay beside a code's song once put in a library, too.
            val byHand = now.songs.filter { (it.fixed || coded != null && it.saved) && it.key !in keys }
            now.copy(songs = kept + byHand, songsChecked = done)
        }
    } finally {
        inboxLookingIds -= entryId
    }
}

/** 重新识别: read again from the start (after Clear, or a read that failed), a code first; the songs found go too, as on the phone. */
fun YoinApp.inboxRereadPicture(entryId: String) {
    pictureRounds -= entryId
    updatePicture(entryId) {
        it.copy(textState = null, lines = emptyList(), songs = emptyList(), songsChecked = false, codeChecked = false, codeSong = null)
    }
    inboxReadPictures()
}

/** 清除识别结果: the words read and the songs found go; the picture stays, not read again until asked. */
fun YoinApp.inboxClearPicture(entryId: String) {
    pictureRounds -= entryId
    updatePicture(entryId) {
        it.copy(
            textState = InboxImageRecord.TEXT_CLEARED, lines = emptyList(), songs = emptyList(), songsChecked = false,
            codeChecked = true, codeSong = null,
        )
    }
}

/** 再找一次: the names looked up again (an account added since); what was done by hand stands. */
fun YoinApp.inboxLookAgain(entryId: String) {
    updatePicture(entryId) { it.copy(songsChecked = false) }
    inboxReadPictures()
}

/** 复制文字: the words read, on the clipboard. */
fun YoinApp.inboxCopyPictureText(entry: InboxEntryRecord) {
    val text = entry.image?.text?.takeIf(String::isNotBlank) ?: return
    copyToClipboard(text)
    launch { showSnack(getString(Res.string.inbox_image_copied)) }
}

/** 确认: a song to check is the one (Android's 「就是这首」 on a review). */
fun YoinApp.inboxImageConfirm(entryId: String, key: String) {
    updatePicture(entryId) { img ->
        img.copy(songs = img.songs.map { if (it.key == key) it.copy(state = ImageVerdict.Found.code, fixed = true, dismissed = false) else it })
    }
}

/** 选词: the words read as tiles ([characters]: 逐字), cut by this computer's word breaker. */
fun YoinApp.inboxWordTiles(entry: InboxEntryRecord, characters: Boolean): List<WordTile> =
    WordTiles.words(entry.image?.text.orEmpty(), characters, wordBreaker)
