package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * The Inbox picture's rules as the desktop runs them (YOI-97): Android's names, verdicts and word tiles, moved to
 * :shared. Android's own tests (app RuleSongExtractorTest, OcrMergeTest, WordTilesTest) keep checking its side.
 */
class ImageSongJudgeTest {
    private val judge = ImageSongJudge()

    private data class Song(val title: String, val artist: String)

    private fun lines(vararg text: String) = OcrText(text.mapIndexed { i, t -> OcrLine(t, 0, i * 40, 300, i * 40 + 30) })

    @Test
    fun should_readTheSameNames_as_Android() {
        val read = RuleSongExtractor.extract(lines("下班路上随机到米津玄師的《さよーならまたいつか！》", "赞 2.1万"))
        assertEquals("さよーならまたいつか！", read.first().title)
        assertEquals("米津玄師", read.first().artist)
        assertEquals(CandidateRule.Possessive, read.first().rule)
        assertTrue(ImageNoise.isNoise("赞 2.1万"))
        assertTrue(ImageNoise.isSingleSyllable("糸"))
    }

    @Test
    fun should_judgeFoundReviewNotFound_when_titleAndArtistAgreeOrNot() {
        assertEquals(ImageVerdict.Found, judge.verdict("Lemon", "米津玄師", "", "Lemon", "米津玄師"))
        assertEquals(ImageVerdict.Found, judge.verdict("Lemon", null, "米津玄師\n《Lemon》", "Lemon", "米津玄師"))
        assertEquals(ImageVerdict.Review, judge.verdict("Lemon", null, "今天听了《Lemon》", "Lemon", "米津玄師"))
        assertEquals(ImageVerdict.NotFound, judge.verdict("晴天", "周杰伦", "", "Lemon", "米津玄師"))
    }

    @Test
    fun should_tryTheOtherOrder_when_aDashLineIsSwappable() = runTest {
        val song = Song("Night Ferry", "Kiri Ono")
        val searched = mutableListOf<String>()
        val judged = judge.judge(
            candidate = SongCandidate("Kiri Ono", "Night Ferry", CandidateRule.Dash, swappable = true),
            readText = "Kiri Ono - Night Ferry",
            search = { q -> searched += q; if (q == "Night Ferry Kiri Ono") listOf(song) else emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(ImageVerdict.Found, judged.verdict)
        assertEquals("Night Ferry", judged.title)
        assertEquals(listOf("Kiri Ono Night Ferry", "Kiri Ono", "Night Ferry Kiri Ono"), searched)
    }

    @Test
    fun should_keepTheBestAnswer_acrossAccounts() = runTest {
        val candidate = SongCandidate("Lemon", null, CandidateRule.Bracketed)
        val answers = mapOf(
            "a" to JudgedSong(ImageVerdict.NotFound, null, "Lemon", null),
            "b" to JudgedSong(ImageVerdict.Review, Song("Lemon", "Someone"), "Lemon", null),
            "c" to JudgedSong(ImageVerdict.Found, Song("Lemon", "米津玄師"), "Lemon", null),
        )
        val best = judge.find(listOf(candidate), listOf("a", "x", "b", "c")) { account, _ ->
            if (account == "x") error("offline") else answers.getValue(account)
        }
        assertEquals("c", best!!.single()!!.first)
        // No account answered: left for later.
        assertNull(judge.find(listOf(candidate), listOf("x")) { _, _ -> null as JudgedSong<Song>? })
    }

    @Test
    fun should_tileWords_with_aGivenBreaker() {
        val icu = WordBreaker { line, language ->
            val breaker = com.ibm.icu.text.BreakIterator.getWordInstance(com.ibm.icu.util.ULocale.forLanguageTag(language))
            breaker.setText(line)
            val pieces = ArrayList<Pair<Int, Int>>()
            var start = breaker.first()
            var end = breaker.next()
            while (end != com.ibm.icu.text.BreakIterator.DONE) {
                pieces += start to end
                start = end
                end = breaker.next()
            }
            pieces
        }
        val text = "今晚就循环周杰伦的晴天\n赞 2.1万"
        val tiles = WordTiles.words(text, breaker = icu)
        assertEquals("今晚就循环周杰伦的晴天", tiles.filter { it.line == 0 }.joinToString("") { it.text })
        assertTrue(tiles.size >= 4, tiles.toString())
        assertEquals(WordTiles.CHINESE, WordTiles.languageOf("晴天"))
        val oneByOne = WordTiles.words("YOASOBIの夜", characters = true)
        assertEquals(listOf("YOASOBI", "の", "夜"), oneByOne.map { it.text })
        assertEquals("周杰伦晴天", WordTiles.join("周杰伦晴天", WordTiles.words("周杰伦晴天", characters = true), (0..4).toSet()))
    }

    @Test
    fun should_stopWaitingOnAnAccount_thatDoesNotAnswer() = runTest {
        // The Fold: an account that couldn't be reached kept 查找歌曲 going forever.
        val names = listOf("Lemon", "晴天", "海阔天空", "花火", "糸").map { SongCandidate(it, null, CandidateRule.Bracketed) }
        val asked = mutableMapOf<String, Int>()
        val found = judge.find(names, listOf("hung", "nav"), timeoutMs = 1_000) { account, candidate ->
            asked[account] = (asked[account] ?: 0) + 1
            if (account == "hung") kotlinx.coroutines.awaitCancellation()
            JudgedSong(ImageVerdict.Found, Song(candidate.title, "x"), candidate.title, null)
        }!!
        assertEquals(List(5) { "nav" }, found.map { it?.first })
        assertEquals(AccountAsking.AT_ONCE, asked["hung"], "the hung account is given up on after the first names asked of it")
        assertEquals(1_000, testScheduler.currentTime, "and waited for once")
    }

    // ---- Up to thirty names (YOI-226): a few at once, from the top, and an account that wants a rest gets it ----

    private class TooMany(val ms: Long) : Exception()

    private fun kotlinx.coroutines.test.TestScope.asking() = AccountAsking(restOf = { (it as? TooMany)?.ms }, now = { testScheduler.currentTime })

    private val thirty = (1..30).map { SongCandidate("Sketch $it", "Kohaku", CandidateRule.Dash, listOf(it)) }

    private fun found(candidate: SongCandidate) = JudgedSong(ImageVerdict.Found, Song(candidate.title, "Kohaku"), candidate.title, "Kohaku")

    @Test
    fun should_askForAFewAtATime_fromTheTop() = runTest {
        val begun = mutableListOf<Int>()
        var now = 0
        var most = 0
        val songs = judge.find(thirty.shuffled(kotlin.random.Random(7)), listOf("nav"), asking = asking()) { _, candidate ->
            begun += candidate.lines.single()
            now++
            most = maxOf(most, now)
            kotlinx.coroutines.delay(100L + candidate.lines.single() % 4 * 30)
            now--
            found(candidate)
        }!!
        assertEquals((1..30).toList(), begun)
        assertEquals(AccountAsking.AT_ONCE, most)
        assertTrue(songs.all { it != null })
    }

    @Test
    fun should_waitAndGoOn_when_anAccountSaysThereWereTooMany() = runTest {
        var asked = 0
        val begun = mutableListOf<Int>()
        var restsUntil = 0L
        val songs = judge.find(thirty, listOf("spotify"), asking = asking()) { _, candidate ->
            kotlinx.coroutines.delay(50)
            if (testScheduler.currentTime < restsUntil) throw TooMany(restsUntil - testScheduler.currentTime)
            if (++asked == 10) {
                restsUntil = testScheduler.currentTime + 12_000
                throw TooMany(12_000)
            }
            begun += candidate.lines.single()
            found(candidate)
        }!!
        assertEquals(30, songs.count { it?.second?.verdict == ImageVerdict.Found }, "none ends as not found")
        assertEquals((1..30).toList(), begun)
        assertTrue(testScheduler.currentTime in 12_000L..14_000L, "it was left alone as long as it asked")
    }

    @Test
    fun should_leaveWhatIsLeftForLater_when_theRestIsLong() = runTest {
        val asking = asking()
        val told = mutableMapOf<Int, Long?>()
        var asked = 0
        val songs = judge.find<String, Song>(thirty, listOf("apple"), asking = asking, onAnswer = { name, _, rest -> told[name.lines.single()] = rest }) { _, candidate ->
            asked++
            if (candidate.lines.single() > 5) throw TooMany(900_000)
            found(candidate)
        }!!
        assertEquals((1..5).toList(), songs.withIndex().filter { it.value != null }.map { it.index + 1 })
        assertEquals((6..30).toList(), told.filterValues { it != null }.keys.sorted())
        assertEquals(900_000L, told.getValue(30))
        assertTrue(asked <= 5 + AccountAsking.AT_ONCE, "it isn't asked again meanwhile: $asked")
        assertEquals(900_000L, asking.restMs("apple"))
        assertEquals(0L, asking.restMs("nav"))
    }

    @Test
    fun should_sayAnAccountStillRests_when_theOtherHasntTheSong() = runTest {
        val told = mutableListOf<Pair<ImageVerdict?, Long?>>()
        judge.find<String, Song>(thirty.take(1), listOf("nav", "spotify"), asking = asking(), onAnswer = { _, best, rest -> told += best?.second?.verdict to rest }) { account, candidate ->
            if (account == "spotify") throw TooMany(600_000)
            JudgedSong(ImageVerdict.NotFound, null, candidate.title, candidate.artist)
        }
        assertEquals(listOf<Pair<ImageVerdict?, Long?>>(ImageVerdict.NotFound to 600_000L), told)
    }

    @Test
    fun should_leaveTheLookUpForLater_when_noAccountAnswersInTime() = runTest {
        val names = listOf(SongCandidate("Lemon", null, CandidateRule.Bracketed))
        assertNull(judge.find<String, Song>(names, listOf("hung"), timeoutMs = 1_000) { _, _ -> kotlinx.coroutines.awaitCancellation() })
        assertNull(judge.find<String, Song>(names, listOf("signed out"), timeoutMs = 1_000) { _, _ -> null })
        assertNull(judge.find<String, Song>(names, emptyList(), timeoutMs = 1_000) { _, _ -> null })
    }

    // ---- Two singers, one title (the Fold: a playlist's rows resolved to the 周杰伦 named further down) ----

    private val playlist = "我的歌单\n长街之后\n王菲\n在风筝\n陈奕迅\n晴天\n周杰伦\n花火\n米津玄師\nFirst Love\n宇多田ヒカル"

    @Test
    fun should_findTheRowsOwnArtist_notOneTheListNamesElsewhere() = runTest {
        assertEquals(ImageVerdict.Review, judge.verdict("长街之后", "王菲", playlist, "长街之后", "周杰伦"))
        assertEquals(ImageVerdict.Found, judge.verdict("长街之后", "王菲", playlist, "长街之后", "王菲"))
        for ((name, theirs, others) in listOf(
            Triple(Song("长街之后", "王菲"), "王菲", "周杰伦"),
            Triple(Song("在风筝", "陈奕迅"), "陈奕迅", "周杰伦"),
            Triple(Song("花火", "米津玄師"), "米津玄師", "宇多田ヒカル"),
        )) {
            val judged = judge.judge(
                candidate = SongCandidate(name.title, name.artist, CandidateRule.Model),
                readText = playlist,
                search = { listOf(Song(name.title, others), Song(name.title, theirs)) },
                titleOf = Song::title,
                artistOf = Song::artist,
            )
            assertEquals(ImageVerdict.Found, judged.verdict, name.toString())
            assertEquals(theirs, judged.hit!!.artist, name.toString())
        }
    }

    @Test
    fun should_stillFindByAnArtistThePictureNames_when_theNameSaysNoOne() {
        assertEquals(ImageVerdict.Found, judge.verdict("花火", null, playlist, "花火", "宇多田ヒカル"))
    }

    @Test
    fun should_checkForAnotherSinger_when_theNamesOwnIsNotThere() = runTest {
        val judged = judge.judge(
            candidate = SongCandidate("花火", "米津玄師", CandidateRule.Model),
            readText = playlist,
            search = { listOf(Song("花火", "宇多田ヒカル")) },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(ImageVerdict.Review, judged.verdict)
    }

    // ---- A title-only search (the Fold: 微光 by 周杰伦 tenth in a search for 微光) ----

    @Test
    fun should_lookDeeperIntoATitleOnlySearch_forTheSongItself() = runTest {
        val searched = mutableListOf<String>()
        val others = (1..9).map { Song("微光", "Singer $it") }
        val judged = judge.judge(
            candidate = SongCandidate("微光", "周杰伦", CandidateRule.Model),
            readText = "微光\n周杰伦",
            search = { q ->
                searched += q
                if (q == "微光") others + Song("微光", "周杰伦") + (10..40).map { Song("微光", "Singer $it") } else emptyList()
            },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(ImageVerdict.Found, judged.verdict)
        assertEquals("周杰伦", judged.hit!!.artist)
        assertEquals(listOf("微光 周杰伦", "微光"), searched)
    }

    @Test
    fun should_searchTheTitleAlone_when_titleAndArtistTurnUpOnlyOtherSongs() = runTest {
        val searched = mutableListOf<String>()
        val judged = judge.judge(
            candidate = SongCandidate("微光", "周杰伦", CandidateRule.Model),
            readText = "微光\n周杰伦",
            search = { q ->
                searched += q
                if (q == "微光") listOf(Song("微光", "周杰伦")) else listOf(Song("晴天", "周杰伦"))
            },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(ImageVerdict.Found, judged.verdict)
        assertEquals(listOf("微光 周杰伦", "微光"), searched)
    }

    @Test
    fun should_searchOnce_when_titleAndArtistFindTheSong() = runTest {
        val searched = mutableListOf<String>()
        judge.judge(
            candidate = SongCandidate("微光", "周杰伦", CandidateRule.Model),
            readText = "",
            search = { q -> searched += q; listOf(Song("微光", "周杰伦")) },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(listOf("微光 周杰伦"), searched)
    }

    // ---- The Pixel 11 Pro retest (2026-12-21): near misses are to check, never found ----

    @Test
    fun should_checkATitleMissingItsSubtitle_insteadOfNotFound() {
        assertEquals(ImageVerdict.Review, judge.verdict("Cherish", "ILLIT", "", "Cherish (My Love)", "ILLIT"))
        assertEquals(ImageVerdict.Review, judge.verdict("Cherish (My Love)", "ILLIT", "", "Cherish", "ILLIT"))
        assertEquals(ImageVerdict.Review, judge.verdict("Cherish (My", "ILLIT", "", "Cherish (My Love)", "ILLIT"))
        assertEquals(ImageVerdict.Review, judge.verdict("夜曲", "周杰伦", "", "夜曲 - Live", "周杰伦"))
        assertEquals(ImageVerdict.NotFound, judge.verdict("Cherish", "ILLIT", "", "Perish (Remix)", "ILLIT"))
    }

    @Test
    fun should_checkATitleWithMisreadCharacters_neverFindIt() {
        assertEquals(ImageVerdict.Review, judge.verdict("藩多粒", "JUSF周存", "", "潘多拉", "JUSF周存"))
        assertEquals(ImageVerdict.Review, judge.verdict("藩多粒パンドーラー", "JUSF周存", "", "潘多拉パンドーラー", "JUSF周存"))
        assertEquals(ImageVerdict.Review, judge.verdict("末来", "硬糖少女303", "", "未来", "硬糖少女303"))
        // One character is anything's near miss: never to check by a misread alone.
        assertEquals(ImageVerdict.NotFound, judge.verdict("末", null, "", "未", "硬糖少女303"))
        assertEquals(ImageVerdict.NotFound, judge.verdict("晴天", "周杰伦", "", "Lemon", "米津玄師"))
    }

    @Test
    fun should_searchTheArtistAlone_when_aMisreadTitleFindsNothing() = runTest {
        val searched = mutableListOf<String>()
        val songSearches = mutableListOf<Pair<String, Int>>()
        // The artist's songs run past a service's default page (Navidrome's 20): the song is 22nd.
        val songs = (1..21).map { Song("Song $it", "硬糖少女303") } + Song("别怕，未来会来", "硬糖少女303")
        val judged = judge.judge(
            candidate = SongCandidate("别怕，末来会来", "硬糖少女303", CandidateRule.Model),
            readText = "别怕，末来会来\n硬糖少女303",
            search = { q -> searched += q; emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
            searchSongs = { q, count -> songSearches += q to count; songs.take(count) },
        )
        assertEquals(ImageVerdict.Review, judged.verdict)
        assertEquals("别怕，未来会来", judged.hit!!.title)
        assertEquals(listOf("别怕，末来会来 硬糖少女303", "别怕，末来会来"), searched)
        assertEquals(listOf("硬糖少女303" to ImageSongJudge.TITLE_SEARCH_DEPTH), songSearches)
    }

    @Test
    fun should_notSearchTheArtistAlone_when_theTitleIsAlreadyToCheck() = runTest {
        val searched = mutableListOf<String>()
        judge.judge(
            candidate = SongCandidate("水时计", "冈乐正续", CandidateRule.Model),
            readText = "水时计\n冈乐正续",
            search = { q -> searched += q; if (q == "水时计") listOf(Song("水时计", "乐正绫")) else emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(listOf("水时计 冈乐正续", "水时计"), searched)
    }

    @Test
    fun should_lookDeep_when_aNameHasNoArtist() = runTest {
        val judged = judge.judge(
            candidate = SongCandidate("微光", null, CandidateRule.Bracketed),
            readText = "周杰伦\n《微光》",
            search = { (1..12).map { Song("微光", "Singer $it") } + Song("微光", "周杰伦") },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(ImageVerdict.Found, judged.verdict)
        assertEquals("周杰伦", judged.hit!!.artist)
    }

    // ---- The device recheck: an artist's songs past any page; the title searched as it likely was ----

    private val others = (1..25).map { Song("Song $it", "JUSF周存") }

    @Test
    fun should_searchTheMendedTitle_when_theArtistsSongsDoNotHoldIt() = runTest {
        val searched = mutableListOf<String>()
        val songSearches = mutableListOf<String>()
        val judged = judge.judge(
            candidate = SongCandidate("藩多粒パンドーラー", "JUSF周存", CandidateRule.Model),
            readText = "藩多粒パンドーラー\nJUSF周存",
            search = { q -> searched += q; if (q == "潘多拉パンドーラー JUSF周存") listOf(Song("潘多拉パンドーラー", "JUSF周存")) else emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
            searchSongs = { q, _ -> songSearches += q; others },
        )
        assertEquals(ImageVerdict.Review, judged.verdict)
        assertEquals("潘多拉パンドーラー", judged.hit!!.title)
        assertEquals(listOf("藩多粒パンドーラー JUSF周存", "藩多粒パンドーラー", "潘多拉パンドーラー JUSF周存"), searched)
        assertEquals(listOf("JUSF周存"), songSearches, "the artist-alone search runs as before")
    }

    @Test
    fun should_searchTheMendedTitle_forAMisreadCharacter_too() = runTest {
        val searched = mutableListOf<String>()
        val judged = judge.judge(
            candidate = SongCandidate("别怕，末来会来", "硬糖少女303", CandidateRule.Model),
            readText = "别怕，末来会来\n硬糖少女303",
            search = { q -> searched += q; if (q == "别怕，未来会来 硬糖少女303") listOf(Song("别怕，未来会来", "硬糖少女303")) else emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
            searchSongs = { _, _ -> (1..25).map { Song("Song $it", "硬糖少女303") } },
        )
        assertEquals(ImageVerdict.Review, judged.verdict)
        assertEquals("别怕，未来会来 硬糖少女303", searched.last())
    }

    @Test
    fun should_neverFindASongForSure_byTheMendedTitleAlone() = runTest {
        // One character in twelve: as near as a found song's title, but only the guess turned it up.
        val judged = judge.judge(
            candidate = SongCandidate("我们的末来会更好的明天吧", "硬糖少女303", CandidateRule.Model),
            readText = "",
            search = { q -> if (q == "我们的未来会更好的明天吧 硬糖少女303") listOf(Song("我们的未来会更好的明天吧", "硬糖少女303")) else emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
        )
        assertEquals(ImageVerdict.Review, judged.verdict)
    }

    @Test
    fun should_notSearchAMendedTitle_when_nothingInItIsMisread() = runTest {
        val searched = mutableListOf<String>()
        judge.judge(
            candidate = SongCandidate("Hello", "Adele", CandidateRule.Model),
            readText = "",
            search = { q -> searched += q; emptyList() },
            titleOf = Song::title,
            artistOf = Song::artist,
            searchSongs = { _, _ -> emptyList() },
        )
        assertEquals(listOf("Hello Adele", "Hello"), searched)
    }
}
