package com.gpo.yoin.shared.data.lyrics

import com.gpo.yoin.shared.data.model.LyricCredit
import com.gpo.yoin.shared.data.model.LyricCreditRole
import com.gpo.yoin.shared.data.model.LyricCredits
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics

/**
 * Takes the production credits out of a song's lyrics (owner 2026-11-05: they
 * read badly in the lyrics view and belong in About). One rule for every
 * platform: Android and iOS call this, HarmonyOS's Dart port
 * (harmony/lib/nowplaying/lyrics_logic.dart) replays the same corpus
 * ([LyricCreditsCorpus], golden/lyric-credits.json).
 *
 * NetEase and QQ write the credits into the lyrics themselves, at the start and
 * often again at the end: "作词 : 唐恬", "Bass Guitar：David Stewart",
 * "合成器/吉他/音乐编程Synth &Electric Guitars &All Programming by：冯翰铭",
 * "Mixed by …", copyright notices, and on QQ a first line "Title - Artist".
 *
 * Each line is weighed on its own first ([classify]):
 * - Shape: "label：names", "label - names" (English), "label by names", or a
 *   free-form studio line ("Recorded at …", "ISRC …").
 * - The label is cut into parts, at / & , 、 ・ + and where Chinese, Japanese or
 *   Korean meets Latin ("主唱录音Vocal Recorded by" is 主唱录音 + Vocal Recorded by).
 *   A part is a role when it holds a role word (吉他, 录音, 编程; Japanese and
 *   Korean too), ends in an instrument or 词 / 曲 (二胡, 作曲), ends in 师 after
 *   two characters (调音师), or, in English, its last word is a role (Electric
 *   Guitars, Recording Engineer, All Instruments; a plural counts as its
 *   singular) or it ends in "by" before a colon. The label
 *   is a credit when its role parts outnumber the parts it doesn't know, so an
 *   unlisted instrument among listed ones still counts, and singer markers
 *   ("宿涵：", "胡夏：", "小马/雀阳：") don't. A short CJK word right before an
 *   English role is that role's gloss and counts as one too ("歌手Singer",
 *   "录音棚 Recording Studio"; YOI-145).
 * - Headline parts (作词, 作曲, 编曲, 制作人 and their English, Japanese and
 *   Korean names) become one credit each: "词/曲：李荣浩" credits the lyricist
 *   and the composer. Other roles keep the label as written, its Chinese half
 *   when it also has an English one.
 * - 出品 / 发行 / 版权 / 监制 labels and copyright lines are notices.
 * - A "label：names" line with a label no list knows is a maybe ("口哨 : 程璧"):
 *   a credit only between two credit lines, or at the inner end of a block when
 *   its names are a studio or company (@, 有限公司, Studio, Records…) and, in
 *   synced lyrics, its time sits with the credits (within [CLUSTER_GAP_MS] of
 *   them and nearer to them than to the sung line beyond). Dialogue
 *   ("天笑：好好好") stays a lyric.
 *
 * Then by position:
 * - Only the head and the tail are scanned. Each scan stops at the first sung
 *   line, so a sung line in the middle ("她说：别走") is never touched.
 * - A block counts only when it has a headline role, three or more roles, an
 *   unmistakable copyright notice (版权所有, 未经…许可不得, ℗, ©), or (for the
 *   tail and for credit runs between sung lines) the head block counted. A
 *   head block of "role：names" lines also counts when each one names people
 *   the way credits do ("All Instruments：Jesse Shatkin", "Recording
 *   Engineer：이동근 @ HYBE Studio"; [Kind.Credit.sure]); a CJK name alone
 *   ("吉他：某人") is not enough, it reads as easily as a sung line.
 * - If fewer than two lines would be left, nothing is taken.
 * - Lyrics that are only a no-lyrics placeholder (「纯音乐，请欣赏」, "Instrumental",
 *   nothing but credits; [InstrumentalLyrics], owner 2026-12-01) lose every
 *   line: the song shows its no-lyrics state. Their credits still go to About.
 *
 * First tuned on 132 NetEase and QQ lyrics of 70 songs in seven languages
 * (prototype: https://claude.ai/artifact/1UMCBUVEQbQi7MG2Q3z9qr); the
 * label-part rule, maybes, timing and notice-only blocks came with YOI-42; plural
 * and instrument roles and lone head credits with its ILLIT "little monster"
 * follow-up (2026-12-06).
 * Parsing calls this, and the cache keeps the raw text, so a rule change
 * applies to cached songs too.
 *
 * Shared [Lyrics] is one class for both kinds: synced lyrics lose the credit
 * lines, unsynced ones are rebuilt from the text that is left, one line per
 * text line as [LrcParser] makes them. Android's app module calls [scan].
 */
object LyricCreditsExtractor {

    /** [lyrics] without its credit lines, carrying them in [Lyrics.credits]. */
    fun extract(lyrics: Lyrics): Lyrics = withoutPlaceholder(lyrics) ?: if (lyrics.synced) {
        val found = scan(lyrics.lines.map { it.text }, lyrics.lines.map { it.timeMs })
        if (found == null) {
            lyrics
        } else {
            lyrics.copy(
                lines = lyrics.lines.filterIndexed { index, _ -> index !in found.removed },
                credits = found.credits,
            )
        }
    } else {
        val all = lyrics.lines.map { it.text }
        val textIndices = all.indices.filter { all[it].isNotBlank() }
        val found = scan(textIndices.map { all[it].trim() })
        if (found == null) {
            lyrics
        } else {
            val removed = found.removed.map { textIndices[it] }.toSet()
            val text = all.filterIndexed { index, _ -> index !in removed }.joinToString("\n").trim()
            lyrics.copy(
                lines = if (text.isEmpty()) emptyList() else text.lines().map { LyricLine(timeMs = 0L, text = it) },
                credits = found.credits,
            )
        }
    }

    /** No lines when [lyrics] are only a no-lyrics placeholder ([InstrumentalLyrics]); null otherwise. */
    private fun withoutPlaceholder(lyrics: Lyrics): Lyrics? {
        val texts = lyrics.lines.map { it.text.trim() }.filter(String::isNotEmpty)
        if (!InstrumentalLyrics.isPlaceholder(texts)) return null
        return lyrics.copy(lines = emptyList(), credits = scan(texts, minLinesLeft = 0)?.credits)
    }

    /** What [scan] took: positions in its texts, and the credits they held (null when only junk). */
    class Found(val removed: Set<Int>, val credits: LyricCredits?)

    /**
     * Positions in [texts] to drop, and the credits they held; null when nothing is taken, or when fewer
     * than [minLinesLeft] lines would be left. [timesMs], one per text, are the synced lines' start times
     * (null for unsynced lyrics).
     */
    fun scan(texts: List<String>, timesMs: List<Long>? = null, minLinesLeft: Int = MIN_LINES_LEFT): Found? {
        if (texts.isEmpty()) return null
        val times = timesMs?.takeIf { it.size == texts.size }
        val kinds = texts.map(::classify).toMutableList()
        // A parenthesised line only continues the credit right above it; anywhere else it is sung.
        kinds.indices.forEach { index ->
            if (kinds[index] is Kind.Continuation) {
                val above = kinds.getOrNull(index - 1)
                if (above !is Kind.Credit && above !is Kind.Continuation) kinds[index] = Kind.Lyric
            }
        }
        // Iterated in file order below (roles in file order, a continuation onto the role above it).
        val removed = mutableSetOf<Int>()

        val head = block(kinds, texts.indices.toList(), head = true, times = times)
        val headOk = head.isNotEmpty() && head.counts(kinds, extra = false, head = true)
        if (headOk) removed += head
        val tail = block(kinds, texts.indices.reversed().toList(), head = false, times = times)
            .filter { it !in removed }
        if (tail.isNotEmpty() && tail.counts(kinds, extra = headOk)) removed += tail
        // Some files put part of the credits after the first sung lines (Vsinger: "作词" first, the rest after
        // an intro). Once the head counted, a run of MIN_ROLES or more credit lines in the middle goes too.
        if (headOk) removed += middleRuns(kinds, removed)

        if (removed.isEmpty() || texts.size - removed.size < minLinesLeft) return null

        val roles = mutableListOf<LyricCredit>()
        val notices = mutableListOf<String>()
        removed.sorted().forEach { index ->
            when (val kind = kinds[index]) {
                is Kind.Credit -> roles += kind.entries.filter { it.names.isNotEmpty() }
                is Kind.Maybe -> roles += LyricCredit(kind.role, kind.names)
                is Kind.Continuation -> roles.lastOrNull()?.let { last ->
                    roles[roles.lastIndex] = last.copy(names = "${last.names} ${kind.text}")
                }
                is Kind.Notice -> notices += kind.text
                Kind.Junk, Kind.TitleLine, Kind.Lyric -> Unit
            }
        }
        val credits = LyricCredits(roles, notices).takeUnless { it.isEmpty() }
        return Found(removed, credits)
    }

    /**
     * The credit block from the start of [order]: the run of lines up to the first sung one, cut at the
     * first maybe that neither sits between two credit lines nor, at the run's inner end, holds a studio
     * or company and keeps time with the credits. A "Title - Artist" line may sit in the head run (QQ
     * puts it first, NetEase after its own credits); at the tail it is a sung line.
     */
    private fun block(kinds: List<Kind>, order: List<Int>, head: Boolean, times: List<Long>?): List<Int> {
        val run = mutableListOf<Int>()
        for (index in order) {
            val kind = kinds[index]
            if (kind == Kind.Lyric || (kind == Kind.TitleLine && !head)) break
            run += index
        }
        val beyond = order.getOrNull(run.size)
        val anchors = run.indices.filter { kinds[run[it]].anchors }
        var last: Int? = null
        for ((position, index) in run.withIndex()) {
            val kind = kinds[index]
            if (kind is Kind.Maybe) {
                val between = anchors.any { it < position } && anchors.any { it > position }
                val above = last
                val withCredits = kind.studio && above != null && clustered(times, above, index, beyond)
                if (!between && !withCredits) return run.subList(0, position)
            }
            if (kind != Kind.Junk) last = index
        }
        return run
    }

    /** Whether [index] keeps time with the credit line [last] rather than with the sung line [beyond]. */
    private fun clustered(times: List<Long>?, last: Int, index: Int, beyond: Int?): Boolean {
        if (times == null) return false
        val gap = kotlin.math.abs(times[index] - times[last])
        return gap <= CLUSTER_GAP_MS && (beyond == null || kotlin.math.abs(times[beyond] - times[index]) > gap)
    }

    /** Runs between the head and the tail made only of credit lines, holding [MIN_ROLES] or more roles. */
    private fun middleRuns(kinds: List<Kind>, removed: Set<Int>): List<Int> {
        val taken = mutableListOf<Int>()
        var run = mutableListOf<Int>()
        fun close() {
            val roles = run.count { (kinds[it] as? Kind.Credit)?.names?.isNotEmpty() == true }
            if (roles >= MIN_ROLES) taken += run
            run = mutableListOf()
        }
        kinds.indices.forEach { index ->
            val kind = kinds[index]
            val creditLine = kind is Kind.Credit || kind is Kind.Notice || kind is Kind.Continuation ||
                (kind == Kind.Junk && run.isNotEmpty())
            if (index !in removed && creditLine) run += index else close()
        }
        close()
        return taken
    }

    /**
     * Whether a run is really credits: a headline role, [MIN_ROLES] roles or an unmistakable copyright
     * notice; at the [head], also credit lines that are each [Kind.Credit.sure], with no maybe among them. A
     * tail run after a head run that was counts as it is (it holds no lyric by construction: notices, junk
     * such as a lone "-", credits, maybes held by credits).
     */
    private fun List<Int>.counts(kinds: List<Kind>, extra: Boolean, head: Boolean = false): Boolean {
        val lines = map { kinds[it] }
        val credits = lines.filterIsInstance<Kind.Credit>().filter { it.names.isNotEmpty() }
        val sure = head && credits.isNotEmpty() && lines.none { it is Kind.Maybe } &&
            lines.filterIsInstance<Kind.Credit>().all { it.sure }
        return extra || sure || credits.any { it.headline != null } || credits.size >= MIN_ROLES ||
            lines.any { it is Kind.Notice && it.strong }
    }

    internal sealed interface Kind {
        data object Lyric : Kind
        data object Junk : Kind

        /** "Title - Artist": dropped inside the head run, a lyric anywhere else. */
        data object TitleLine : Kind

        /**
         * A credit line: one entry per role it names ("词/曲：李荣浩" credits the lyricist and the composer).
         * [sure]: a "role：names" line whose names read as credited people (Latin personal names, or someone
         * "@" a studio), enough to make a head block on its own ([counts]).
         */
        data class Credit(val entries: List<LyricCredit>, val sure: Boolean = false) : Kind {
            constructor(role: String, names: String, headline: LyricCreditRole? = null) :
                this(listOf(LyricCredit(role, names, headline)))

            val names: String get() = entries.first().names
            val headline: LyricCreditRole? get() = entries.firstNotNullOfOrNull { it.headline }
        }

        /** [strong]: unmistakable on its own (版权所有, 未经…许可不得, ℗, ©), enough to make a block. */
        data class Notice(val text: String, val strong: Boolean = false) : Kind
        data class Continuation(val text: String) : Kind

        /**
         * "label：names" with a label no list knows: a credit only inside a block ([block]). [studio]:
         * the names are a studio or company.
         */
        data class Maybe(val role: String, val names: String, val studio: Boolean) : Kind

        /** Lines a maybe between them makes a credit. */
        val anchors: Boolean
            get() = this is Credit || this is Notice || this is Continuation || this == TitleLine
    }

    internal fun classify(raw: String): Kind {
        val kind = classifyLine(raw.trim())
        // "孤勇者 (《英雄联盟：双城之战》…) - 陈奕迅": a title line can hold a colon.
        return if ((kind == Kind.Lyric || kind is Kind.Maybe) && raw.length <= MAX_TITLE_LINE &&
            TITLE_LINE.matches(raw.trim())
        ) {
            Kind.TitleLine
        } else {
            kind
        }
    }

    private fun classifyLine(text: String): Kind {
        if (text.isEmpty() || JUNK.matches(text)) return Kind.Junk
        if (CODE.containsMatchIn(text)) return Kind.Credit(role = "", names = text)
        if (CONTINUATION.matches(text) && (text.length > 20 || '/' in text)) return Kind.Continuation(text)

        val match = CREDIT.matchEntire(text)
        if (match != null) {
            val written = match.groupValues[1].trim()
            val names = match.groupValues[2].trim()
            if (names.isNotEmpty() && SENTENCE_END.containsMatchIn(names)) return Kind.Lyric
            credit(written, names, colon = true)?.let { kind ->
                val sure = !everydayLabel(written) && creditedPeople(names)
                return if (sure && kind is Kind.Credit) kind.copy(sure = true) else kind
            }
            if (NOTICE_MARK.containsMatchIn(text)) return notice(text)
            return maybe(written, names) ?: Kind.Lyric
        }
        DASH_CREDIT.matchEntire(text)?.let { dash ->
            val key = dash.groupValues[1].trim()
            if (!HAS_CJK.containsMatchIn(key)) {
                (credit(key, dash.groupValues[2].trim(), colon = false) as? Kind.Credit)?.let { return it }
            }
        }
        BY_CREDIT.matchEntire(text)?.let { by ->
            (credit(by.groupValues[1].trim(), by.groupValues[2].trim(), colon = false) as? Kind.Credit)
                ?.let { return it }
        }
        if (PROSE.containsMatchIn(text)) return Kind.Credit(role = "", names = text)
        if (NOTICE.containsMatchIn(text)) return notice(text)
        return Kind.Lyric
    }

    private fun notice(text: String) = Kind.Notice(text, strong = STRONG_NOTICE.containsMatchIn(text))

    /**
     * "[written] : [names]" as a credit or a notice; null when the label isn't a role. Bilingual labels
     * ("作词 Lyricist", "主唱录音Vocal Recorded by", Vsinger's albums): the Chinese half names the role, and
     * is what About shows; the English half can vouch for it too.
     */
    private fun credit(written: String, names: String, colon: Boolean): Kind? {
        val bilingual = BILINGUAL_KEY.matchEntire(written)
        val key = bilingual?.groupValues?.get(1)?.trim() ?: written
        val english = bilingual?.groupValues?.get(2)?.trim()

        val keyParts = parts(key)
        val headlines = headlinesOf(keyParts).ifEmpty {
            english?.let { headlinesOf(parts(it)).map { (_, role) -> key to role } }.orEmpty()
        }
        if (headlines.isNotEmpty()) {
            // "作曲/吉他：某人": the composer, and 吉他 as another credit.
            val named = headlines.map { it.first }.toSet()
            val rest = keyParts.filter { it !in named && isRole(it, colon) }
            val others = if (rest.isEmpty()) emptyList() else listOf(LyricCredit(rest.joinToString("/"), names))
            return Kind.Credit(headlines.map { (part, role) -> LyricCredit(part, names, role) } + others)
        }
        if (NOTICE_ROLE.containsMatchIn(key)) return notice("$written：$names")
        return if (isRole(written, colon)) Kind.Credit(key, names) else null
    }

    /** A credit-shaped line whose label no list knows ([Kind.Maybe]); null when it isn't credit-shaped. */
    private fun maybe(written: String, names: String): Kind.Maybe? {
        if (names.isEmpty() || names.length > MAX_MAYBE_NAMES || MAYBE_NAMES_END.containsMatchIn(names)) return null
        if (written.length > MAX_MAYBE_LABEL || MAYBE_LABEL_BAN.containsMatchIn(written)) return null
        if (HAS_CJK.findAll(written).count() > MAX_MAYBE_CJK) return null
        if (LATIN_WORD.findAll(written).count() > MAX_MAYBE_WORDS) return null
        val key = BILINGUAL_KEY.matchEntire(written)?.groupValues?.get(1)?.trim() ?: written
        return Kind.Maybe(key, names, studio = STUDIO.containsMatchIn(names))
    }

    /**
     * Whether [names] read as the people a credit names, not as words sung after a colon: each name (split
     * like a label) is a Latin personal name of two to four capitalised words ("Jesse Shatkin", "Felix
     * Byrne", "Ludwig van Beethoven"), none of them a common lyric word ("Come On", "Oh Baby"); or the
     * names put someone "@" a studio ("이동근 @ HYBE Studio"). A trailing "(…)" aside is ignored.
     */
    private fun creditedPeople(names: String): Boolean {
        val at = names.indexOf('@')
        if (at > 0 && STUDIO.containsMatchIn(names.substring(at + 1))) return true
        val people = parts(names.replace(ASIDE, "").trim())
        return people.isNotEmpty() && people.size <= MAX_SURE_NAMES && people.all { name ->
            val words = name.split(SPACES)
            words.size in 2..4 && words.count { PERSON_WORD.matches(it) } >= 2 &&
                words.all { PERSON_WORD.matches(it) || it in NAME_PARTICLES } &&
                words.none { it.lowercase().trimEnd('.') in NOT_NAME_WORDS }
        }
    }

    /**
     * Whether [written] is a one-word English label that is also an everyday word ("Cover", "Mixes", "Keys",
     * "Solo"): one such line alone could be sung ("Cover: Every Breath"), so it never makes a block alone.
     */
    private fun everydayLabel(written: String): Boolean {
        if (HAS_CJK.containsMatchIn(written)) return false
        val content = written.lowercase().split(NON_WORD).filter { it.isNotEmpty() && it !in FILLERS }
        return content.size == 1 && forms(content.single()).any { it in EVERYDAY_ROLE }
    }

    /** An English role word, plurals included ("Instruments", "Pianos", "Harmonies"). */
    private fun isLatinRole(word: String): Boolean = forms(word).any { it in LATIN_ROLE }

    /** [word] and, for a plural, its singulars ("instruments" → "instrument", "harmonies" → "harmony"). */
    private fun forms(word: String): List<String> {
        if (word.length <= 3 || !word.endsWith('s')) return listOf(word)
        return listOfNotNull(
            word,
            word.dropLast(1),
            word.dropLast(2).takeIf { word.endsWith("es") },
            (word.dropLast(3) + "y").takeIf { word.endsWith("ies") },
        )
    }

    /** [label] split at / & , 、 ・ + | and " and ". */
    private fun parts(label: String): List<String> = label.split(SEPARATOR).map(String::trim).filter(String::isNotEmpty)

    /** The headline roles [parts] name, each with the part that names it, one per role. */
    private fun headlinesOf(parts: List<String>): List<Pair<String, LyricCreditRole>> =
        parts.flatMap { part ->
            if (BOTH_WRITERS.matches(part)) {
                listOf(part to LyricCreditRole.Lyricist, part to LyricCreditRole.Composer)
            } else {
                listOfNotNull(HEADLINES.firstOrNull { (_, pattern) -> pattern.matches(part) }?.let { part to it.first })
            }
        }.distinctBy { it.second }

    private enum class Verdict { Role, Filler, Unknown }

    /** Whether the label's role parts outnumber the parts no list knows, or it is a [glossed] role. */
    private fun isRole(written: String, colon: Boolean): Boolean {
        val verdicts = parts(written).flatMap { part -> SCRIPT_RUN.findAll(part).map { it.value.trim() } }
            .filter(String::isNotEmpty)
            .map { verdict(it, colon) }
        val roles = verdicts.count { it == Verdict.Role }
        return (roles > 0 && roles > verdicts.count { it == Verdict.Unknown }) || glossed(written, colon)
    }

    /**
     * Whether [written] is one short CJK word glossed by an English role right after it ("歌手Singer",
     * "录音棚 Recording Studio"): the English names the role in both languages, so the word no list knows counts
     * as that role too (YOI-145, 那艺娜「三万孤单」, whose head block opens with "歌手Singer : 那艺娜").
     */
    private fun glossed(written: String, colon: Boolean): Boolean {
        val bilingual = BILINGUAL_KEY.matchEntire(written) ?: return false
        return GLOSSED_WORD.matches(bilingual.groupValues[1].trim()) && isRole(bilingual.groupValues[2].trim(), colon)
    }

    /** One part of a label, in one script (a mixed part is judged by its halves in [isRole]). */
    private fun verdict(chunk: String, colon: Boolean): Verdict {
        if (HAS_CJK.containsMatchIn(chunk)) {
            val cjk = HAS_CJK.findAll(chunk).joinToString("") { it.value }
            if (cjk.length > MAX_CJK_ROLE) return Verdict.Unknown
            val role = CJK_ROLE.containsMatchIn(cjk) || CJK_ROLE_END.containsMatchIn(cjk) || cjk in CJK_ROLE_WHOLE
            return if (role) Verdict.Role else Verdict.Unknown
        }
        val words = chunk.lowercase().split(NON_WORD).filter(String::isNotEmpty)
        val content = words.filter { it !in FILLERS }
        return when {
            content.isEmpty() -> Verdict.Filler
            words.size > MAX_LATIN_WORDS -> Verdict.Unknown
            isLatinRole(content.last()) -> Verdict.Role
            // "Rap by：…", "Lettering by：…": a colon after "by" names whoever did it.
            colon && words.last() == "by" && words.size <= MAX_BY_WORDS -> Verdict.Role
            else -> Verdict.Unknown
        }
    }

    private const val MIN_LINES_LEFT = 2
    private const val MIN_ROLES = 3
    private const val MAX_CJK_ROLE = 12
    private const val MAX_LATIN_WORDS = 7
    private const val MAX_BY_WORDS = 4
    private const val MAX_TITLE_LINE = 160
    private const val MAX_MAYBE_LABEL = 24
    private const val MAX_MAYBE_CJK = 8
    private const val MAX_MAYBE_WORDS = 4
    private const val MAX_MAYBE_NAMES = 60
    private const val MAX_SURE_NAMES = 4
    private const val MAX_GLOSSED_CJK = 6

    /** Credit lines sit this close together (NetEase: 0.25–1 s apart); sung lines are further apart. */
    private const val CLUSTER_GAP_MS = 1_500L

    private val CREDIT = Regex("""^([^:：]{1,60}?)\s*[:：]\s*(.*)$""")
    private val DASH_CREDIT = Regex("""^([^-–]{1,40}?)\s+[-–]\s+(.+)$""")
    private val BY_CREDIT = Regex("""^([A-Za-z][A-Za-z .&'/,-]{0,48}?\bby)\s+(\S.*)$""", RegexOption.IGNORE_CASE)
    private val TITLE_LINE = Regex("""^.+\s[-–]\s.+$""")
    private val CONTINUATION = Regex("""^[(（].*[)）]$""")
    private val JUNK = Regex("""^[\s\-–—_~·•*.。,，♪]+$""")
    private val CODE = Regex("""^(isrc|upc|ean)\b""", RegexOption.IGNORE_CASE)
    private val PROSE = Regex(
        "^(" +
            "recorded|mixed|mastered|published|produced|engineered|written|performed|edited|" +
            "courtesy|licensed|distributed|administered|arranged|programmed" +
            """)\b.*\b(at|by|of)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NOTICE = Regex(
        "(版权|版權|著作权|著作權|未经|未經|许可|許可|℗|©|copyright|all rights reserved)",
        RegexOption.IGNORE_CASE,
    )

    /** Marks a colon line is a notice by, whatever its label. */
    private val NOTICE_MARK = Regex("(℗|©|copyright|all rights reserved)", RegexOption.IGNORE_CASE)

    /** A notice no sung line says: enough, alone, to make a block. */
    private val STRONG_NOTICE = Regex(
        "(版权所有|版權所有|著作权人|著作權人|℗|©|all rights reserved|" +
            "未经.{0,10}许可.{0,4}(不得|请勿|禁止|严禁|不可)|未經.{0,10}許可.{0,4}(不得|請勿|禁止|嚴禁|不可))",
        RegexOption.IGNORE_CASE,
    )
    private val NOTICE_ROLE = Regex("""(版权|版權|出品|发行|發行|监制|監製|著作)""")
    private val SENTENCE_END = Regex("""[。！？]$""")
    private val HAS_CJK = Regex("""[぀-ヿ㐀-鿿가-힯]""")
    private val LATIN_WORD = Regex("""[A-Za-z]+""")
    private val SCRIPT_RUN = Regex("""[぀-ヿ㐀-鿿가-힯]+|[^぀-ヿ㐀-鿿가-힯]+""")
    private val BILINGUAL_KEY = Regex("""^(.*[぀-ヿ㐀-鿿가-힯])\s*([A-Za-z][A-Za-z0-9 &.'/()-]*)$""")
    private val NON_WORD = Regex("""[^a-z&]+""")

    /** The CJK half of a [glossed] label: one word, no separator, no Latin. */
    private val GLOSSED_WORD = Regex("""^[぀-ヿ㐀-鿿가-힯]{1,$MAX_GLOSSED_CJK}$""")

    /** "A&R" and "R&B" stay whole; "Synth &Electric", "Mixing & Mastering" split. */
    private val SEPARATOR = Regex(
        """[/／,，、・·+＋|｜]|(?<![A-Za-z])[&＆]|[&＆](?![A-Za-z])|(?<=[A-Za-z]{2})[&＆](?=[A-Za-z]{2})|\s(?:and|x)\s""",
        RegexOption.IGNORE_CASE,
    )

    /** One word of a Latin personal name: "Jesse", "O'Brien", "J.", "Jean-Luc", "McCartney", "Sjöberg". */
    private val PERSON_WORD = Regex("""\p{Lu}[\p{L}'’.\-]*""")
    private val SPACES = Regex("""\s+""")
    private val ASIDE = Regex("""\s*[(（][^()（）]*[)）]$""")

    /** Lower-case words a personal name may hold. */
    private val NAME_PARTICLES = setOf("de", "van", "von", "der", "den", "da", "di", "du", "del", "la", "le", "bin")

    /** Capitalised words a sung line opens with and a name doesn't hold ("Come On", "Oh Baby", "Let It Go"). */
    private val NOT_NAME_WORDS = (
        "i i'm im you me my your we us our he she it it's its they them the a an to on in up out go come let " +
            "oh ah yeah baby love no yes now down back so get all and of is are be do don't can can't what when " +
            "where who why how this that here there with for from just like one more never ever stop not"
        ).split(' ').toSet()

    private val MAYBE_NAMES_END = Regex("""[。！？!?…~～]$""")
    private val MAYBE_LABEL_BAN = Regex("""[0-9０-９「」『』“”"《》()（）\[\]【】!?！？。，,]""")

    /** Names that are a studio, label or company. */
    private val STUDIO = Regex(
        "(@|有限公司|有限責任公司|公司|工作室|录音室|錄音室|唱片|传媒|傳媒|文化|娱乐|娛樂|厂牌|廠牌|" +
            """studio|\brecords?\b|\brecordings\b|\bmusic\b|\bentertainment\b|\bltd\b|\blimited\b|\binc\b|""" +
            """\bllc\b|\bco\.)""",
        RegexOption.IGNORE_CASE,
    )

    private val BOTH_WRITERS = Regex("""^(词曲|詞曲|作词作曲|作詞作曲|作词曲|作詞曲)$""")

    private val HEADLINES = listOf(
        LyricCreditRole.Lyricist to Regex(
            """^(作词|作詞|词|詞|填词|填詞|lyricist|lyricists|lyrics|lyrics by|lyric by|written by|words|words by|작사)$""",
            RegexOption.IGNORE_CASE,
        ),
        LyricCreditRole.Composer to Regex(
            """^(作曲|曲|composer|composers|composed by|composition|music|music by|작곡)$""",
            RegexOption.IGNORE_CASE,
        ),
        LyricCreditRole.Arranger to Regex(
            """^(编曲|編曲|arranger|arrangers|arranged by|arrangement|편곡)$""",
            RegexOption.IGNORE_CASE,
        ),
        LyricCreditRole.Producer to Regex(
            """^(制作人|製作人|监制|監製|producer|producers|produced by|prod\.? by|prod\.|프로듀서|プロデューサー)$""",
            RegexOption.IGNORE_CASE,
        ),
    )

    /** Role words anywhere in a part. */
    private val CJK_ROLE = Regex(
        "(作词|作詞|作曲|编曲|編曲|制作|製作|琵琶|吉他|贝斯|貝斯|唢呐|嗩吶|键盘|鍵盤|弦乐|弦樂|和声|和聲|和音|合声|合唱|" +
            "人声|人聲|配唱|伴唱|采样|採樣|录音|錄音|混音|缩混|混缩|母带|母帶|工程|助理|编写|編寫|编程|編程|演奏|" +
            "乐队|樂隊|乐手|樂手|乐团|樂團|总监|總監|监制|監製|统筹|統籌|企划|企劃|策划|策劃|协力|協力|出品|发行|發行|" +
            "版权|版權|宣传|宣傳|推广|推廣|宣发|营销|營銷|视觉|視覺|封面|摄影|攝影|设计|設計|後期|后期|贡献者|" +
            "调声|調聲|調声|调教|調教|调校|翻译|翻譯|经纪|經紀|编辑|編輯|剪辑|剪輯|美术|美術|动画|動畫|插画|插畫|绘画|" +
            "合成器|合成|音效|音频|音頻|声乐|聲樂|指导|指導|顾问|顧問|鸣谢|鳴謝|致谢|致謝|感谢|感謝|配器|管乐|管樂|" +
            "铜管|銅管|打击乐|打擊樂|指挥|指揮|首席|原唱|演唱|翻唱|作者|厂牌|廠牌|监修|監修|导演|導演|制片|製片|造型|" +
            "笛子|鼓手|乐器|樂器|" +
            "ギター|ベース|ドラム|ピアノ|コーラス|レコーディング|ミックス|マスタリング|プログラミング|シンセ|" +
            "ストリングス|エンジニア|ディレクター|イラスト|アレンジ|楽器|" +
            "믹싱|마스터링|녹음|기타|베이스|드럼|피아노|코러스|디렉팅|프로그래밍|엔지니어|디렉터|세션|악기|연주)",
    )

    /** Instruments and 词 / 曲 end a part ("二胡", "作曲"); "胡夏" is a singer. 师 after two characters: 调音师. */
    private val CJK_ROLE_END = Regex("""((词|詞|曲|琴|筝|箏|阮|笙|埙|塤|鼓|箫|簫|笛|胡|绘|繪|絵|谱|譜)|^.{2,}[师師])$""")

    /** Parts that are a role only as a whole (Japanese "歌：初音ミク"). */
    private val CJK_ROLE_WHOLE = setOf("歌", "唄")

    private val FILLERS = setOf("by", "all", "and", "of", "the", "at", "for", "with", "from", "&")

    /** Role words that are everyday words too: a one-word label of one is no lone credit ([everydayLabel]). */
    private val EVERYDAY_ROLE: Set<String> = (
        "art beat background backing bell cover credits digital edit electric executive feat featuring keys " +
            "label lead loop master mix original pad photo sample section solo studio sub thanks video voice"
        ).split(' ').toSet()

    /** English role words; a part is a role when its last word is one ("Electric Guitars", "Mixing Engineer"). */
    private val LATIN_ROLE: Set<String> = (
        "guitar guitars bass drums drum percussion keyboard keyboards keys synth synths synthesizer " +
            "synthesizers synthesiser piano organ strings string violin viola cello horn horns trumpet sax " +
            "saxophone flute choir harmony hormony vocal vocals voice background programming programing programmer " +
            "engineer engineers engineering mixer mix mixing mixed master mastering mastered recording recorded " +
            "recordings studio studios personnel producer producers production produced prod arrange arranger " +
            "arranged arrangement composer composed lyrics lyricist written directed director direction assistant " +
            "coordinator coordination a&r timpani gong sample samples sampling additional executive op sp publisher " +
            "publishers publishing label loop loops pads pad programmed lead backing electric acoustic talkbox " +
            "tenor alto baritone editing editor edited edit edits digital assisted engineered original writer " +
            "writers sub musicians credits arragement arrangements orchestra orchestration conductor conducted " +
            "brass trombone woodwinds clarinet harp banjo mandolin ukulele turntables scratches beats beat tuning " +
            "tuner translator translation manager management supervisor illustration illustrator artwork art " +
            "animation animator video pv guzheng pipa erhu dizi xiao guqin suona solo section rhodes mellotron " +
            "moog sequencing photography photographer photo design designer stylist styling choreographer " +
            "choreography thanks contributor contributors featuring feat performed performer performers " +
            "distribution marketing promotion publicity cover lettering typography vocalist guitarist bassist " +
            "drummer percussionist pianist violinist cellist keyboardist music instrument instruments " +
            "instrumentation bassoon oboe tuba marimba vibraphone xylophone glockenspiel celesta harpsichord " +
            "accordion harmonica sitar theremin kalimba tambourine shaker congas bongos cajon claps handclaps " +
            "fiddle dobro steel bells chimes ensemble quartet singer"
        ).split(' ').toSet()
}
