package com.gpo.yoin.shared.ondevice

/**
 * The three daily greeting slots pre-generated in one Gemini Nano call so Home's greeting is instant on cold
 * start with zero model-load wait (owner 2026-11-22).
 */
enum class HomeGreetingSlot { MORNING, AFTERNOON, EVENING }

/** One day's cached greetings for a specific language and account. */
data class DailyHomeGreetings(
    val day: Long,
    val localeTag: String,
    val profileId: String,
    val morning: String?,
    val afternoon: String?,
    val evening: String?,
    val cuesFingerprint: String = "",
    val refreshCount: Int = 0,
) {
    fun textFor(slot: HomeGreetingSlot): String? = when (slot) {
        HomeGreetingSlot.MORNING -> morning
        HomeGreetingSlot.AFTERNOON -> afternoon
        HomeGreetingSlot.EVENING -> evening
    }

    fun hasAny(): Boolean = morning != null || afternoon != null || evening != null
}

/**
 * Prompt builder and strict validator for Home's 3-slot daily greetings (pure Kotlin, fully unit-tested). Moved
 * from Android's `data/highlight/` to :shared on 2026-11-27 (parity p5) unchanged, so iOS asks Apple Intelligence
 * the same words; days and months are ISO numbers here (Monday = 1, January = 1) where Android passed `java.time`
 * enums (the app's `HomeGreetingPrompt.kt` keeps those overloads). Pinned by `golden/ondevice-ai.json`.
 *
 * Tuned on real Galaxy Z Fold 8 hardware (`nano-v4-fast`, 2026-11-22) with team UX review:
 * - **Distinct per-slot cues ([SlotCues])**: morning anchors on the latest play, afternoon on the week's top
 *   artist/album, and evening on a rediscover/older favorite so the three slots never repeat the same record.
 * - **De-prescriptive Yoin voice**: observational music notes instead of wellness-app commands ("放松一下").
 * - **Visual width measurement**: CJK/full-width = 2, ASCII = 1, so mixed ZH + English band names like
 *   `这周常听 Radiohead 的《In Rainbows》` are never falsely dropped.
 * - **One line about the day (YOI-227)**: Friday or the first days of spring reach the model as a hint beside one slot,
 *   worked out by [HomeGreetingCalendar] (New Year and the other holidays have lines of their own, [HomeGreetingOccasion]);
 *   the weekday itself is not in the input, so the other two lines have nothing to say about it, and [HomeGreetingDayCheck] drops what is untrue that day.
 * - **Grounding & 7-day dedup**: blocks few-shot example bleed (unless the listener actually played that artist)
 *   and skips exact phrases shown in the last 7 days.
 */
object HomeGreetingPrompt {

    /** A local play record used to anchor a greeting slot in real listening history. */
    data class RecentPlay(val artist: String, val album: String = "") {
        fun clean(): RecentPlay? {
            val cleanArtist = artist.trim()
            return if (cleanArtist.isEmpty()) null else RecentPlay(cleanArtist, album.trim())
        }
    }

    /**
     * Up to three distinct listening cues — one per time-of-day slot. With [nextDay] they are read the evening before
     * the lines show: the words around them hold the next day too ("played lately", not "just played"), and a line
     * that says "just now" or "last night" is dropped. [day] is what the lines may know about their date
     * ([HomeGreetingCalendar]); it is no part of the [fingerprint], so an update asks for nothing anew.
     */
    data class SlotCues(
        val morning: RecentPlay? = null,
        val afternoon: RecentPlay? = null,
        val evening: RecentPlay? = null,
        val nextDay: Boolean = false,
        val day: HomeGreetingDay? = null,
    ) {
        fun on(day: HomeGreetingDay): SlotCues = copy(day = day)

        fun forNextDay(): SlotCues = copy(nextDay = true)

        fun allPlays(): List<RecentPlay> = listOfNotNull(morning, afternoon, evening)
        fun hasAny(): Boolean = morning != null || afternoon != null || evening != null

        fun fingerprint(): String = listOf(morning, afternoon, evening).joinToString("|") { play ->
            if (play == null) "" else "${play.artist.lowercase()}::${play.album.lowercase()}"
        }
    }

    /** Output budget: three natural short phrases in structured/JSON format (~75–120 tokens). */
    const val MAX_OUTPUT_TOKENS = 128

    /** Sampling for the greeting call (Android HomeGreetingStore, tuned on the Fold 8). */
    const val TEMPERATURE = 0.55f
    const val TOP_K = 24

    /** Visual-width bounds for ZH (CJK/full-width = 2, ASCII = 1) so English band names fit cleanly. */
    const val MIN_ZH_WIDTH = 4
    const val MAX_ZH_WIDTH = 38

    /** Character and word bounds for EN greetings. */
    const val MIN_EN_CHARS = 3
    const val MAX_EN_CHARS = 44
    const val MAX_EN_WORDS = 8

    /** Normalizes any BCP-47 tag into the prompt language bucket ("zh" or "en"). */
    fun normalizeLocale(languageTag: String): String =
        if (languageTag.lowercase().startsWith("zh")) "zh" else "en"

    /** Computes approximate half-width visual units (CJK / full-width = 2, ASCII / half-width = 1). */
    fun visualWidth(text: String): Int {
        var width = 0
        for (ch in text) {
            width += if (ch.code >= 0x1100) 2 else 1
        }
        return width
    }

    /**
     * System instruction paired with [userPrompt] for ML Kit GenAI Structured Output (`HomeGreetingSchema`).
     * Uses distinct per-slot listening cues when [hasAnyCue] is true, and everyday music examples when
     * the listener has no local listening history yet. [nextDay] as in [SlotCues].
     */
    fun systemInstruction(hasAnyCue: Boolean, localeTag: String, nextDay: Boolean = false): String {
        val lang = normalizeLocale(localeTag)
        val labels = labels(lang, nextDay)
        return if (lang == "zh") {
            if (hasAnyCue) {
                """
                你是音乐播放器 Yoin 的首页短问候作者，为早(morning)、午(afternoon)、晚(evening)各写一句简短中文（无表情、无感叹号）。
                风格：平实克制，像朋友随口提起你听过的唱片；不要劝人放松或说教（不要写「听点舒缓的」「放松一下」「放慢节奏」），午间那句不要写「下午」。
                规则：
                1. 若输入给了某时段的听歌线索，就自然围绕它写，句式尽量变化，不要生硬照搬标签词；没给线索的时段就写一句日常听歌短句。
                2. 只有标了「今天」的那句可以提今天，用平常话，不写贺词套话；其他句不提星期、节日、季节。
                3. 英文艺人名和专辑名必须保留原文，不要翻译成中文；绝对不要编造输入里没出现过的艺人或专辑。
                示例：
                输入：十一月
                ${labels.morning}Perfume《LEVEL3》
                ${labels.afternoon}坂本龙一《Async》
                ${labels.evening}Bill Evans《Waltz for Debby》
                输出：{"morning":"${if (nextDay) "早上接着听《LEVEL3》" else "昨晚的《LEVEL3》还没听完"}","afternoon":"${if (nextDay) "最近" else "这周"}一直在听坂本龙一","evening":"好久没放 Bill Evans 了"}
                输入：十月
                ${labels.morning}陈绮贞《华丽的冒险》（今天：周一，一周刚开始）
                输出：{"morning":"周一，从《华丽的冒险》开始","afternoon":"午间适合放一整张专辑","evening":"睡前留一首歌收尾"}
                输入：十月
                ${labels.morning}方大同《橙月》
                晚·今天：重阳节
                输出：{"morning":"《橙月》再放一遍","afternoon":"挑张专辑从头听","evening":"重阳节的晚上，放张老唱片"}
                """.trimIndent()
            } else {
                """
                你是音乐播放器 Yoin 的首页短问候作者，为今天早(morning)、午(afternoon)、晚(evening)各写一句简短中文（无表情、无感叹号）。
                风格：平实、克制、只围绕日常随手点开听歌的瞬间；不要劝人放松或说教，午间那句不要写「下午」。
                只有标了「今天」的那句可以提今天，用平常话，不写贺词套话；其他句不提星期、节日、季节。
                参考示例：
                输入：十一月
                输出：{"morning":"先泡杯热的，再听歌","afternoon":"午间挑张专辑听","evening":"天黑了，放张喜欢的唱片"}
                输入：四月
                午·今天：周三，一周过半
                输出：{"morning":"出门前先放一首","afternoon":"一周过半，换张唱片","evening":"把音量开大一点"}
                输入：十月
                晚·今天：重阳节
                输出：{"morning":"不着急，慢慢听","afternoon":"午后晒着太阳听整砖","evening":"重阳节的晚上，放张老唱片"}
                """.trimIndent()
            }
        } else {
            if (hasAnyCue) {
                """
                Write three short, grounded Home header greetings (morning, afternoon, evening; under 42 chars, no emojis, no exclamation marks) for music player Yoin.
                Tone: plain, observational, like a friend noticing what's on the turntable. Never tell the listener to relax or unwind, and avoid forced puns.
                Rules:
                1. Use each slot's cue when given; for any slot without a cue, write a plain everyday music line.
                2. Only the slot marked "today" may mention the day, in everyday words, never like a greeting card; the others name no weekday, holiday or season.
                3. Keep artist and album names exact; never invent names not in the input.
                Examples:
                Input: November
                ${labels.morning}Perfume - LEVEL3
                ${labels.afternoon}Ryuichi Sakamoto - Async
                ${labels.evening}Bill Evans - Waltz for Debby
                Output: {"morning":"${if (nextDay) "Back to" else "Still spinning"} LEVEL3","afternoon":"Ryuichi Sakamoto ${if (nextDay) "a lot lately" else "all week"}","evening":"Been a while since Bill Evans"}
                Input: October
                ${labels.morning}The Beatles - Abbey Road (today: Monday, the week starts)
                Output: {"morning":"Monday starts with Abbey Road","afternoon":"Time for a full album","evening":"One last track tonight"}
                Input: December
                ${labels.morning}Norah Jones - Come Away with Me
                Evening (today): Boxing Day
                Output: {"morning":"Norah Jones over breakfast","afternoon":"Pick an album, play it through","evening":"Boxing Day, one more record"}
                """.trimIndent()
            } else {
                """
                Write three short Home header greetings (morning, afternoon, evening; 2-6 words, under 40 chars) for the music player Yoin.
                Style: plain, grounded, everyday moments of pressing play. No emojis, no exclamation marks, never tell the listener to relax.
                Only the slot marked "today" may mention the day, in everyday words, never like a greeting card; the others name no weekday, holiday or season.
                Examples:
                Input: November
                Output: {"morning":"Coffee first, then press play","afternoon":"Pick an album now","evening":"Dark out, music on"}
                Input: April
                Afternoon (today): Wednesday, half way through the week
                Output: {"morning":"One song before heading out","afternoon":"Half way there, new record","evening":"Turn it up a little"}
                Input: December
                Evening (today): Boxing Day
                Output: {"morning":"No rush, press play","afternoon":"A full album after lunch","evening":"Boxing Day, one more record"}
                """.trimIndent()
            }
        }
    }

    /** What stands before each slot's cue, in the examples and in the input. */
    private class CueLabels(val morning: String, val afternoon: String, val evening: String)

    private fun labels(lang: String, nextDay: Boolean): CueLabels = when {
        lang == "zh" && nextDay -> CueLabels("早·最近听过：", "午·最近常听：", "晚·好久没放：")
        lang == "zh" -> CueLabels("早·刚听过：", "午·这周常听：", "晚·好久没放：")
        nextDay -> CueLabels("Morning (played lately): ", "Afternoon (played often): ", "Evening (a favorite from before): ")
        else -> CueLabels("Morning (just played): ", "Afternoon (played often): ", "Evening (a favorite from before): ")
    }

    /**
     * Compact user input paired with [systemInstruction]: the month of [SlotCues.day], then each slot's cue, any slot
     * that has none left out. The one slot that talks about the day has its hint beside the cue.
     */
    fun userPrompt(cues: SlotCues, localeTag: String, avoidRecent: Collection<String> = emptyList()): String {
        val lang = normalizeLocale(localeTag)
        val zh = lang == "zh"
        val labels = labels(lang, cues.nextDay)
        val avoid = avoidRecent.map(String::trim).filter(String::isNotEmpty).distinct().take(3)
        val hint = cues.day?.hint(lang)

        fun line(slot: HomeGreetingSlot, cue: RecentPlay?, label: String, name: String): String? {
            val play = cue?.clean()?.let { if (zh) formatZhPlay(it) else formatEnPlay(it) }
            val today = hint.takeIf { cues.day?.slot == slot }
            return when {
                today == null -> play?.let { label + it }
                play == null -> if (zh) "$name·今天：$today" else "$name (today): $today"
                else -> label + play + if (zh) "（今天：$today）" else " (today: $today)"
            }
        }

        return listOfNotNull(
            cues.day?.let { (if (zh) ZH_MONTHS else EN_MONTHS)[it.month - 1] },
            line(HomeGreetingSlot.MORNING, cues.morning, labels.morning, if (zh) "早" else "Morning"),
            line(HomeGreetingSlot.AFTERNOON, cues.afternoon, labels.afternoon, if (zh) "午" else "Afternoon"),
            line(HomeGreetingSlot.EVENING, cues.evening, labels.evening, if (zh) "晚" else "Evening"),
            avoid.takeIf { it.isNotEmpty() }
                ?.joinToString(" / ", if (zh) "最近用过（换种说法）：" else "Used recently (vary phrasing): "),
        ).joinToString("\n")
    }

    /** Builds the combined plain-text fallback prompt (used when structured output is unavailable). */
    fun buildPrompt(cues: SlotCues, localeTag: String, avoidRecent: Collection<String> = emptyList()): String {
        val lang = normalizeLocale(localeTag)
        val formatRule = if (lang == "zh") {
            "只输出 JSON：{\"morning\":\"...\",\"afternoon\":\"...\",\"evening\":\"...\"}，不要其他文字。"
        } else {
            "Answer with JSON only: {\"morning\":\"...\",\"afternoon\":\"...\",\"evening\":\"...\"}. No other text."
        }
        val inputLabel = if (lang == "zh") "输入：" else "Input: "
        return systemInstruction(cues.hasAny(), lang, cues.nextDay) + "\n" + formatRule + "\n\n" +
            inputLabel + userPrompt(cues, lang, avoidRecent) + "\n"
    }

    private fun formatZhPlay(play: RecentPlay): String =
        if (play.album.isNotEmpty()) "${play.artist}《${play.album}》" else play.artist

    private fun formatEnPlay(play: RecentPlay): String =
        if (play.album.isNotEmpty()) "${play.artist} - ${play.album}" else play.artist

    private val WHITESPACE = Regex("\\s+")

    private val MORNING_RE = Regex("\"?morning\"?\\s*[:=]\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val AFTERNOON_RE = Regex("\"?afternoon\"?\\s*[:=]\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val EVENING_RE = Regex("\"?evening\"?\\s*[:=]\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    private val FORBIDDEN_PREFIXES = listOf(
        "morning:", "afternoon:", "evening:", "早上:", "午后:", "下午:", "晚上:", "夜晚:",
        "早上：", "午后：", "下午：", "晚上：", "夜晚：", "here ", "sure", "好的", "以下是",
    )

    private val FORBIDDEN_PHRASES = listOf(
        "听点舒缓", "放松一下", "准备放松", "放慢节奏", "无特定", "暂无",
        "is missing", "week top",
    )

    /** True the evening a line is written, wrong the day it shows ([SlotCues.nextDay]). */
    private val WRONG_NEXT_DAY = listOf(
        "刚听", "刚放", "刚播", "刚刚", "刚才", "昨",
        "just played", "just heard", "just finished", "just now", "last night", "yesterday",
    )

    /** Few-shot example names that must never leak into real output unless actually in the listener's cues. */
    private val EXAMPLE_ENTITIES = listOf(
        "perfume", "level3", "坂本龙一", "ryuichi sakamoto", "async",
        "bill evans", "waltz for debby", "陈绮贞", "华丽的冒险",
        "the beatles", "abbey road", "方大同", "橙月",
        "norah jones", "come away with me", "miles davis", "kind of blue",
    )

    /** Parses raw text JSON output and strictly validates the three daily greetings via [validateSlots]. */
    fun parse(
        answer: String?,
        day: Long,
        localeTag: String,
        profileId: String,
        cues: SlotCues = SlotCues(),
        avoidRecent: Collection<String> = emptyList(),
    ): DailyHomeGreetings? {
        if (answer.isNullOrBlank()) return null
        val (morning, afternoon, evening) = slotsIn(answer)
        return validateSlots(
            morning = morning,
            afternoon = afternoon,
            evening = evening,
            day = day,
            localeTag = localeTag,
            profileId = profileId,
            cues = cues,
            avoidRecent = avoidRecent,
        )
    }

    /** The three raw lines (morning, afternoon, evening) in a plain-text answer; null where it has none. */
    fun slotsIn(answer: String): List<String?> {
        val body = answer.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .replace('“', '"')
            .replace('”', '"')
            .trim()
        return listOf(MORNING_RE, AFTERNOON_RE, EVENING_RE).map { it.find(body)?.groupValues?.get(1) }
    }

    /**
     * How many of the raw lines [slots] pass the checks of [validateSlots], kept or not (an answer with one good
     * line can still be thrown away): for the diagnostics log.
     */
    fun passed(
        slots: List<String?>,
        localeTag: String,
        cues: SlotCues = SlotCues(),
        avoidRecent: Collection<String> = emptyList(),
    ): Int = checkSlots(slots, normalizeLocale(localeTag), cues, avoidRecent).first.count { it != null }

    /**
     * Validates and trims three candidate slots (shared by structured output [HomeGreetingSchema] and raw-text
     * [parse]). Drops slots that fail length, script, tone, example-bleed, or 7-day repeat checks. Returns null
     * only when fewer than two slots are fit to show, not counting repeats against the answer: a good line is kept
     * when the others only repeat this week's (YOI-156), and nothing is left when all three do. With [SlotCues.day]
     * each line must also be true of its day ([HomeGreetingDayCheck]); the day said in a second line falls like a
     * repeat.
     */
    fun validateSlots(
        morning: String?,
        afternoon: String?,
        evening: String?,
        day: Long,
        localeTag: String,
        profileId: String,
        cues: SlotCues = SlotCues(),
        avoidRecent: Collection<String> = emptyList(),
    ): DailyHomeGreetings? {
        val lang = normalizeLocale(localeTag)
        val (clean, repeats) = checkSlots(listOf(morning, afternoon, evening), lang, cues, avoidRecent)
        val validCount = clean.count { it != null }
        if (validCount == 0 || validCount + repeats < 2) return null
        return DailyHomeGreetings(
            day = day,
            localeTag = lang,
            profileId = profileId,
            morning = clean[0],
            afternoon = clean[1],
            evening = clean[2],
            cuesFingerprint = cues.fingerprint(),
        )
    }

    /** Each of [slots] as it may be shown, or null; and how many were dropped though true: this week's repeats, and words about the day in a line not theirs. */
    private fun checkSlots(
        slots: List<String?>,
        lang: String,
        cues: SlotCues,
        avoidRecent: Collection<String>,
    ): Pair<List<String?>, Int> {
        val allowedNames = cues.allPlays()
            .flatMap { listOf(it.artist.lowercase(), it.album.lowercase()) }
            .filter(String::isNotEmpty)
            .toSet()
        val recentNorm = avoidRecent.mapTo(HashSet(), ::normalizePhrase)

        var repeats = 0

        fun check(raw: String?, slot: HomeGreetingSlot): String? {
            val clean = sanitize(raw, lang)?.let { calmed(it, lang) } ?: return null
            if (leakedExampleEntity(clean, allowedNames)) return null
            if (cues.nextDay && wrongNextDay(clean, allowedNames)) return null
            when (cues.day?.let { HomeGreetingDayCheck.verdict(clean, slot, it, allowedNames) }) {
                HomeGreetingDayCheck.Verdict.WRONG -> return null
                HomeGreetingDayCheck.Verdict.EXTRA -> {
                    repeats++
                    return null
                }
                HomeGreetingDayCheck.Verdict.FINE, null -> Unit
            }
            val norm = normalizePhrase(clean)
            if (norm.isNotEmpty() && norm in recentNorm) {
                repeats++
                return null
            }
            return clean
        }

        val clean = slots.zip(HomeGreetingSlot.entries, ::check)
        return clean to repeats
    }

    /** True when [text] mentions a few-shot example artist/album that was NOT in the user's own cues. */
    fun leakedExampleEntity(text: String, allowedNamesLower: Set<String>): Boolean {
        val lower = text.lowercase()
        return EXAMPLE_ENTITIES.any { entity ->
            entity in lower && allowedNamesLower.none { allowed -> entity in allowed || allowed in entity }
        }
    }

    /** True when [text] leans on tonight; a cue's own name ("Yesterday") may say what it likes. */
    private fun wrongNextDay(text: String, allowedNamesLower: Set<String>): Boolean {
        val lower = text.lowercase()
        return WRONG_NEXT_DAY.any { phrase -> phrase in lower && allowedNamesLower.none { phrase in it } }
    }

    /** True when a middle-slot greeting says "下午"/"afternoon" and should not be shown at Noon (11:00–13:00). */
    fun conflictsWithNoon(text: String): Boolean {
        val lower = text.lowercase()
        return "下午" in text || "afternoon" in lower
    }

    /** Validates and trims one candidate greeting, or returns null when it violates width/script/tone rules. */
    fun sanitize(raw: String?, localeTag: String): String? {
        if (raw.isNullOrBlank()) return null
        val lang = normalizeLocale(localeTag)
        if ('\n' in raw || '\r' in raw) return null
        val cleaned = raw.trim()
            .trim('"', '\'', '「', '」', '『', '』')
            .trimEnd('.', '。', '!', '！')
            .replace(WHITESPACE, " ")
            .trim()
        if (cleaned.isEmpty()) return null
        if (containsEmojiOrSymbolNoise(cleaned)) return null
        if ('{' in cleaned || '}' in cleaned || '[' in cleaned || ']' in cleaned) return null
        val lower = cleaned.lowercase()
        if (FORBIDDEN_PREFIXES.any { lower.startsWith(it) }) return null
        if (FORBIDDEN_PHRASES.any { it in lower }) return null
        if (cleaned.contains("...") || cleaned.contains("…")) return null

        return if (lang == "zh") {
            val width = visualWidth(cleaned)
            if (width !in MIN_ZH_WIDTH..MAX_ZH_WIDTH) return null
            val cjkCount = cleaned.count(::isCjk)
            if (cjkCount < 2) return null
            cleaned
        } else {
            if (cleaned.length !in MIN_EN_CHARS..MAX_EN_CHARS) return null
            if (cleaned.any(::isCjk)) return null
            if (cleaned.none { it in 'a'..'z' || it in 'A'..'Z' }) return null
            val words = cleaned.split(' ').filter(String::isNotEmpty)
            if (words.size !in 1..MAX_EN_WORDS) return null
            cleaned
        }
    }

    /**
     * "新年快乐！先听《Discovery》" said without the exclamation mark ([sanitize] takes one off the end only). One inside
     * a name ("Wham! 的《Fantastic》") stays: a half-width one goes only right before Chinese, or in English before a
     * space and a capital.
     */
    private fun calmed(text: String, lang: String): String =
        if (lang == "zh") text.replace(ZH_EXCLAIMED, "，") else text.replace(EN_EXCLAIMED, ". ")

    private val ZH_EXCLAIMED = Regex("！+|!+(?=[\u4E00-\u9FFF《])")
    private val EN_EXCLAIMED = Regex("!+ (?=[A-Z])")

    fun normalizePhrase(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    private fun isCjk(ch: Char): Boolean = ch in '\u4E00'..'\u9FFF'

    private fun containsEmojiOrSymbolNoise(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val low = if (i + 1 < text.length) text[i + 1] else null
            val cp = if (ch.isHighSurrogate() && low != null && low.isLowSurrogate()) {
                0x10000 + ((ch.code - 0xD800) shl 10) + (low.code - 0xDC00)
            } else {
                ch.code
            }
            // A lone surrogate (the JVM's Character.SURROGATE) is noise too.
            if (cp in 0xD800..0xDFFF || isOtherSymbolCodePoint(cp)) return true
            if (cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF) return true
            i += if (cp >= 0x10000) 2 else 1
        }
        return false
    }

    private val ZH_MONTHS = listOf("一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月")
    private val EN_MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )
}
