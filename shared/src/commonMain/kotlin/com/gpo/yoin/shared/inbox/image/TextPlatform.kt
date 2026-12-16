package com.gpo.yoin.shared.inbox.image

/** The Unicode scripts the rules and the word tiles tell apart. */
enum class TextScript { Han, Hangul, Latin, Other }

/** [codePoint]'s script by the platform's own Unicode table (Java's `Character.UnicodeScript` on Android and the JVM). */
internal expect fun scriptOf(codePoint: Int): TextScript

internal expect fun isLetterOrDigitCodePoint(codePoint: Int): Boolean

internal expect fun isDigitCodePoint(codePoint: Int): Boolean

/**
 * The platform's word breaker: ICU's on Android (as 选词 always used), the JDK's on the JVM (the Mac app passes
 * macOS's own, ICU underneath, instead), Foundation's on iOS.
 */
expect val platformWordBreaker: WordBreaker
