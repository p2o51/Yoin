package com.gpo.yoin.shared.data.lyrics

import com.gpo.yoin.shared.data.lyrics.LyricCreditsExtractor.Kind

/**
 * Lyrics that only say the song has no words (owner 2026-12-01): NetEase's
 * 「作曲 : Ludovico Einaudi」 over 「纯音乐，请欣赏」, QQ's 「此歌曲为没有填词的纯音乐，请您欣赏」,
 * "Instrumental", or nothing but credit lines. Such a song has no lyrics: every
 * platform shows its no-lyrics state rather than the placeholder as a lyric
 * (Focus, the Lyrics page, the one-line lyric under the cover).
 *
 * Conservative: every line has to be a placeholder phrase, a credit or notice
 * line ([LyricCreditsExtractor.classify]), a "Title - Artist" first line or junk.
 * One sung line and the lyrics are left as they are, so credits at the top of
 * real lyrics stay [LyricCreditsExtractor]'s. A phrase is the whole line, give or
 * take spaces, punctuation and brackets: "(Instrumental)" alone is a placeholder,
 * "(Instrumental break)" between sung lines is a lyric.
 *
 * Runs where the credits are taken ([LyricCreditsExtractor.extract]), on the
 * lines before that, so a rule change applies to cached lyrics too. Android's
 * app calls it from its own extractor; HarmonyOS has a Dart port
 * (harmony/lib/data/lyrics/instrumental_lyrics.dart). Golden vectors:
 * shared/src/commonTest/resources/golden/instrumental-lyrics.json.
 */
object InstrumentalLyrics {

    /** Whether [lines] (a song's lyric lines, credits still in) are only a no-lyrics placeholder. */
    fun isPlaceholder(lines: List<String>): Boolean {
        val texts = lines.map(String::trim).filter(String::isNotEmpty)
        if (texts.isEmpty()) return false
        var phrase = false
        var credited = false
        var previous: Kind? = null
        texts.forEachIndexed { index, text ->
            if (isPlaceholderPhrase(text)) {
                phrase = true
                previous = null
                return@forEachIndexed
            }
            val kind = LyricCreditsExtractor.classify(text)
            when (kind) {
                is Kind.Credit -> if (kind.names.isNotEmpty()) credited = true
                is Kind.Notice, Kind.Junk -> Unit
                // A parenthesised line only continues the credit right above it; anywhere else it is sung.
                is Kind.Continuation -> if (previous !is Kind.Credit && previous !is Kind.Continuation) return false
                // QQ starts with "Title - Artist"; anywhere else that shape is sung.
                Kind.TitleLine -> if (index != 0) return false
                // A maybe ("天笑：好好好") is only a credit between credits ([LyricCreditsExtractor]); here it is sung.
                Kind.Lyric, is Kind.Maybe -> return false
            }
            previous = kind
        }
        return phrase || credited
    }

    /** Whether [line] is, as a whole, one of the sources' "no words here" phrases. */
    fun isPlaceholderPhrase(line: String): Boolean {
        val key = normalize(line)
        return key.isNotEmpty() && PHRASES.any { it.matches(key) }
    }

    /** Lower case, Traditional Chinese folded to Simplified, without spaces, punctuation or brackets. */
    internal fun normalize(line: String): String = buildString {
        line.lowercase().forEach { char ->
            if (!char.isWhitespace() && char !in STRIPPED) append(TRADITIONAL[char] ?: char)
        }
    }

    private const val STRIPPED =
        ",，、.。．!！?？~～…·・:：;；'\"“”‘’「」『』()（）[]［］【】{}<>＜＞《》〈〉-－–—_＿*＊♪♫♬☆★/／\\|｜#＃"

    /** Only the characters the phrases below use. */
    private val TRADITIONAL = mapOf(
        '純' to '纯', '樂' to '乐', '請' to '请', '賞' to '赏', '為' to '为', '沒' to '没', '詞' to '词',
        '無' to '无', '暫' to '暂', '這' to '这', '聽' to '听', '時' to '时', '該' to '该',
    )

    private val PHRASES = listOf(
        // 纯音乐 · 纯音乐，请欣赏 · 此歌曲为没有填词的纯音乐，请您欣赏 · 纯音乐，暂无歌词
        Regex(
            "^(?:此歌曲为|此曲为|本歌曲为|本曲为|该歌曲为|这首歌是|这是一首)?(?:没有填词的|无填词的|没有歌词的|无歌词的)?" +
                "纯音乐(?:(?:请|敬请)您?(?:欣赏|收听|聆听)|(?:暂无|无|没有)歌词)?$",
        ),
        // 暂无歌词 · 暂时没有歌词
        Regex("^(?:暂无|暂时没有|没有|无|尚无)歌词$"),
        // Instrumental · This is an instrumental · This track is instrumental · Instrumental only
        Regex("^(?:this(?:song|track|piece)?is(?:an)?)?instrumental(?:only|track|song|piece|version|music)?$"),
        // No lyrics · No lyrics available · Lyrics not available
        Regex("^(?:no|there(?:are|is)no)lyrics(?:available|found)?$|^lyricsnot(?:available|found)$"),
        // インストゥルメンタル · この曲はインストです · 歌詞なし
        Regex("^(?:この(?:曲|楽曲)は)?(?:インストゥルメンタル|インストルメンタル|インスト)(?:曲|楽曲)?(?:です)?$"),
        // (normalize has folded 詞 / 無 to 词 / 无)
        Regex("^歌词(?:なし|无し|はありません|がありません)$"),
        // 연주곡 · 이 곡은 연주곡입니다 · 가사 없음
        Regex("^(?:이곡은)?연주곡(?:입니다)?$"),
        Regex("^가사(?:없음|가없습니다|준비중(?:입니다)?)$"),
    )
}
