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

/**
 * What the clipboard holds that the Inbox's Paste can keep besides text (YOI-97): files copied in Finder / Explorer, or a
 * picture copied from an app (its PNG bytes). Null when it holds neither.
 */
sealed interface ClipboardThing {
    data class Files(val paths: List<java.nio.file.Path>) : ClipboardThing
    data class Picture(val png: ByteArray) : ClipboardThing
}

/** The clipboard's files or picture (the Inbox's Paste), or null. */
fun readSystemClipboardThing(): ClipboardThing? =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.getContents(null)?.let(::transferThingOf) }.getOrNull()

/** The files or picture a paste or a drop carries (Finder's files before an app's picture), or null. */
fun transferThingOf(t: java.awt.datatransfer.Transferable): ClipboardThing? = runCatching {
    val files = java.awt.datatransfer.DataFlavor.javaFileListFlavor
    val image = java.awt.datatransfer.DataFlavor.imageFlavor
    when {
        t.isDataFlavorSupported(files) ->
            (t.getTransferData(files) as? List<*>)?.filterIsInstance<java.io.File>()?.map { it.toPath() }
                ?.takeIf { it.isNotEmpty() }?.let(ClipboardThing::Files)
        t.isDataFlavorSupported(image) ->
            (t.getTransferData(image) as? java.awt.Image)?.let { pngOf(it) }?.let(ClipboardThing::Picture)
        else -> null
    }
}.getOrNull()

/** The text a drop carries (a link dragged from the browser), or null. */
fun transferTextOf(t: java.awt.datatransfer.Transferable): String? = runCatching {
    t.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
}.getOrNull()

/** An AWT picture as PNG bytes (a pasted or dropped picture). */
fun pngOf(image: java.awt.Image): ByteArray? = runCatching {
    val w = image.getWidth(null)
    val h = image.getHeight(null)
    if (w <= 0 || h <= 0) return null
    val buffered = image as? java.awt.image.BufferedImage ?: java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB).also {
        val g = it.createGraphics()
        g.drawImage(image, 0, 0, null)
        g.dispose()
    }
    java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(buffered, "png", it) }.toByteArray()
}.getOrNull()
