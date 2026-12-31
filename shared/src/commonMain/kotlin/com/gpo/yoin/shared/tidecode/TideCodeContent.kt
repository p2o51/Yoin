package com.gpo.yoin.shared.tidecode

/** What a tide code can open. [tag]: its five bits, printed on cards already shared and so never changed or used again. */
enum class TideCodeKind(val tag: Int) {
    Song(1),
    Album(2),
}

/**
 * What a tide code says (YOI-246, docs/tidecode-prototype.md "What the ID means"): a song or an album, by its public
 * [number] in Apple Music's catalogue. No server is asked what a code stands for.
 *
 * The 40 bits, highest first: 5 for the kind ([TideCodeKind.tag]), 35 for the number. The kinds 0 and 3–31 are
 * reserved, and no item has the number 0: a code that says either is none Yoin knows, which also turns away 15 of
 * 16 misreads.
 */
data class TideCodeContent(val kind: TideCodeKind, val number: Long) {
    init {
        require(number in 1..MAX_NUMBER)
    }

    /** What [TideCode.encode] prints. */
    val id: Long get() = (kind.tag.toLong() shl NUMBER_BITS) or number

    companion object {
        /** Numbers take 33 bits today (6817316271). */
        const val NUMBER_BITS = 35
        const val MAX_NUMBER = (1L shl NUMBER_BITS) - 1

        /** What the code [id] says; null for none this Yoin knows. */
        fun read(id: Long): TideCodeContent? {
            if (id !in 0..TideCode.MAX_ID) return null
            val tag = (id ushr NUMBER_BITS).toInt()
            val kind = TideCodeKind.entries.firstOrNull { it.tag == tag } ?: return null
            val number = id and MAX_NUMBER
            return if (number == 0L) null else TideCodeContent(kind, number)
        }

        /** [number] as Apple Music writes it; null when it is no catalogue number (a library ID, a playlist). */
        fun of(kind: TideCodeKind, number: String): TideCodeContent? {
            if (number.isEmpty() || number.any { it !in '0'..'9' }) return null
            return number.toLongOrNull()?.takeIf { it in 1..MAX_NUMBER }?.let { TideCodeContent(kind, it) }
        }
    }
}
