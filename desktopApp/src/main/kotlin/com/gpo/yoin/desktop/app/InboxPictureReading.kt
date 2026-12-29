package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.InboxImageSongRecord
import com.gpo.yoin.desktop.mac.MacPictures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_image_copied
import com.gpo.yoin.shared.inbox.image.ImageSongJudge
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrMerge
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.shared.inbox.image.WordTiles
import java.net.URI
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

/*
 * The words in an Inbox picture and the songs they name (YOI-97 on desktop): Android's InboxImages pipeline with the
 * rules alone. The text is read on this computer (Vision on a Mac; there is no reader on Windows, where the picture's
 * search is the way), the names are picked out by Android's rules (RuleSongExtractor, in :shared) and looked up in the
 * listener's accounts, the one in use first, with Android's verdicts (ImageSongJudge): found, to check, not found.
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
 * Reads the pictures not read yet and looks up the names in those read but not looked up (Android `InboxImages.workAll`):
 * one picture at a time, in the background. A look-up no account answered is left for later.
 */
fun YoinApp.inboxReadPictures() {
    if (pictureText == null) return
    launch {
        pictureWork.withLock {
            store.data.value.inbox.filter { it.image != null }.forEach { e ->
                if (e.image?.textState == null) readPicture(e.id)
                val now = entryOf(e.id)?.image ?: return@forEach
                if (now.textState == InboxImageRecord.TEXT_READ && !now.songsChecked) checkPicture(e.id)
            }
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

/** Picks the names out of [entryId]'s words and looks for them (Android `InboxImages.check`, the rules alone). */
private suspend fun YoinApp.checkPicture(entryId: String) {
    val image = entryOf(entryId)?.image ?: return
    val text = OcrText(image.lines).dashesNormalized()
    val candidates = RuleSongExtractor.extract(OcrText(image.lines))
    if (candidates.isEmpty()) {
        updatePicture(entryId) { it.copy(songsChecked = true) }
        return
    }
    val active = store.data.value.activeAccount?.id
    val accounts = store.data.value.accounts.sortedBy { if (it.id == active) 0 else 1 }
    inboxLookingIds += entryId
    try {
        val found = judge.find(candidates, accounts) { account, candidate ->
            withAccountLibrary(account.id) { lib ->
                judge.judge(
                    candidate = candidate,
                    readText = text.text,
                    search = { query -> lib.search(query).songs },
                    titleOf = { it.track.title },
                    artistOf = { it.track.artist },
                )
            }
        } ?: return // no account answered: left for later
        val songs = candidates.zip(found).mapNotNull { (candidate, best) ->
            val judged = best?.second
            val hit = judged?.hit
            // A name only a weak rule picked out (a lone word, a line's place) stays only if the search backs it.
            if (!judge.keeps(candidate, judged?.verdict.takeIf { hit != null })) return@mapNotNull null
            if (best == null || judged == null || hit == null) {
                InboxImageSongRecord(
                    state = ImageVerdict.NotFound.code, candidateTitle = candidate.title, candidateArtist = candidate.artist,
                    lines = candidate.lines,
                )
            } else {
                InboxImageSongRecord(
                    accountId = best.first.id, source = hit.track.source, mediaId = hit.track.id, title = hit.track.title,
                    artist = hit.track.artist, album = hit.track.album, coverRef = hit.coverRef,
                    durationSec = hit.track.durationMs?.div(1000)?.toInt(), saved = hit.starred, state = judged.verdict.code,
                    candidateTitle = judged.title, candidateArtist = judged.artist, lines = candidate.lines,
                )
            }
        }
        updatePicture(entryId) { now ->
            // Hand-made changes since (a song saved, torn off or stuck on by hand) stand.
            val before = now.songs.associateBy { it.key }
            val kept = songs.map { s -> before[s.key]?.takeIf { it.saved || it.dismissed || it.fixed } ?: s }
            val keys = kept.map { it.key }.toSet()
            now.copy(songs = kept + now.songs.filter { it.fixed && it.key !in keys }, songsChecked = true)
        }
    } finally {
        inboxLookingIds -= entryId
    }
}

/** 重新识别: read again from the start (after Clear, or a read that failed); the songs found go too, as on the phone. */
fun YoinApp.inboxRereadPicture(entryId: String) {
    updatePicture(entryId) { it.copy(textState = null, lines = emptyList(), songs = emptyList(), songsChecked = false) }
    inboxReadPictures()
}

/** 清除识别结果: the words read and the songs found go; the picture stays, not read again until asked. */
fun YoinApp.inboxClearPicture(entryId: String) {
    updatePicture(entryId) {
        it.copy(textState = InboxImageRecord.TEXT_CLEARED, lines = emptyList(), songs = emptyList(), songsChecked = false)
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
