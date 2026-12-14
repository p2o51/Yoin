package com.gpo.yoin.shared.data.lyrics

import java.text.Normalizer

internal actual fun normalizeNfkc(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)

internal actual fun normalizeNfd(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)

/**
 * Desktop JVM has no android.icu Transliterator. The JDK has no
 * Traditional→Simplified transform either, so this spike passes text through
 * unchanged; a real desktop app would add com.ibm.icu:icu4j (~14 MB) and use
 * Transliterator.getInstance("Traditional-Simplified") like androidMain does.
 */
internal actual fun traditionalToSimplified(text: String): String = text
