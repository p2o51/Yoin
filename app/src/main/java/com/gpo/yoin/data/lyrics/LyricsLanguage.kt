package com.gpo.yoin.data.lyrics

/** The lines already read as [targetLanguage] (told for Chinese only), so there is nothing to translate. */
internal fun List<String>.appearToAlreadyBeTargetLanguage(targetLanguage: String): Boolean =
    targetLanguage.isChineseTargetLanguage() && appearsMostlyChinese()

private fun List<String>.appearsMostlyChinese(): Boolean {
    var han = 0
    var kana = 0
    var hangul = 0
    var latin = 0
    for (line in this) {
        for (char in line) {
            when {
                char.isHanIdeograph() -> han += 1
                char.isJapaneseKana() -> kana += 1
                char.isHangul() -> hangul += 1
                char.isLatinLetter() -> latin += 1
            }
        }
    }
    val meaningful = han + kana + hangul + latin
    if (han < 8 || meaningful < 12) return false
    if (kana > 0 || hangul > 0) return false
    val hanRatio = han.toFloat() / meaningful.toFloat()
    return hanRatio >= 0.72f || (han >= 20 && hanRatio >= 0.60f)
}

/**
 * Classifies Han ideographs by fixed Unicode code-point ranges rather than `Character.UnicodeBlock`
 * Extension E-H constants (which require API 34/36 and throw `NoSuchFieldError` below those APIs).
 */
private fun Char.isHanIdeograph(): Boolean = when (code) {
    in 0x4E00..0x9FFF,
    in 0x3400..0x4DBF,
    in 0x20000..0x2A6DF,
    in 0x2A700..0x2B73F,
    in 0x2B740..0x2B81F,
    in 0x2B820..0x2CEAF,
    in 0x2CEB0..0x2EBEF,
    in 0x30000..0x3134F,
    in 0x31350..0x323AF,
    in 0xF900..0xFAFF,
    in 0x2F800..0x2FA1F,
    -> true

    else -> false
}

private fun Char.isJapaneseKana(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS
}

private fun Char.isHangul(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
        block == Character.UnicodeBlock.HANGUL_JAMO ||
        block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO ||
        block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_A ||
        block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_B
}

private fun Char.isLatinLetter(): Boolean =
    (this in 'A'..'Z') || (this in 'a'..'z')
