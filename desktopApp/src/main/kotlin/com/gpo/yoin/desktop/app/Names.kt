package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.TranslationLanguages
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.lang_english
import com.gpo.yoin.desktop.res.lang_french
import com.gpo.yoin.desktop.res.lang_german
import com.gpo.yoin.desktop.res.lang_japanese
import com.gpo.yoin.desktop.res.lang_korean
import com.gpo.yoin.desktop.res.lang_spanish
import com.gpo.yoin.desktop.res.lang_zh_hans
import com.gpo.yoin.desktop.res.lang_zh_hant
import com.gpo.yoin.desktop.res.provider_huawei
import com.gpo.yoin.desktop.res.provider_lrclib
import com.gpo.yoin.desktop.res.provider_manual
import com.gpo.yoin.desktop.res.provider_netease
import com.gpo.yoin.desktop.res.provider_qq
import com.gpo.yoin.desktop.res.provider_server
import org.jetbrains.compose.resources.StringResource
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** A lyrics provider's name as copy shows it (Android's np_msg_*_qq / _netease / _huawei / _lrclib). */
fun providerName(provider: String): StringResource = when (provider) {
    "qq" -> Res.string.provider_qq
    "netease" -> Res.string.provider_netease
    "huawei" -> Res.string.provider_huawei
    "lrclib" -> Res.string.provider_lrclib
    com.gpo.yoin.desktop.data.LyricsPick.MANUAL -> Res.string.provider_manual
    else -> Res.string.provider_server
}

/** A translation language ([TranslationLanguages.ALL]) as copy shows it (Android's assist_language_*). */
fun languageName(language: String): StringResource = when (TranslationLanguages.normalize(language)) {
    TranslationLanguages.SIMPLIFIED_CHINESE -> Res.string.lang_zh_hans
    TranslationLanguages.TRADITIONAL_CHINESE -> Res.string.lang_zh_hant
    "Japanese" -> Res.string.lang_japanese
    "Korean" -> Res.string.lang_korean
    "Spanish" -> Res.string.lang_spanish
    "French" -> Res.string.lang_french
    "German" -> Res.string.lang_german
    else -> Res.string.lang_english
}

/** The system clipboard (Copy link, Copy title); a headless run has none. */
fun copyToClipboard(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

/** The clipboard's text, or null when it holds none (the Inbox's Paste). */
fun readClipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
}.getOrNull()
