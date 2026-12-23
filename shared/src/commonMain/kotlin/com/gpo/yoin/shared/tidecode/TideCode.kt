package com.gpo.yoin.shared.tidecode

/*
 * 潮汐码 (tide code), YOI-146: a strip of dots that carries a 40-bit ID (docs/tidecode-prototype.md).
 *
 * Two formats ([TideFormat]); the reader takes both:
 *  - **v2** (what cards print): the Yoin mark ([TideMark]) is the anchor. The 75 slots flow out of the mark's right
 *    fin, there are no rings and no lead dot, and a different whitening mask ([MASK_V2]) so a v1 reading can never
 *    become a v2 ID or the other way round. Its design box is [V2_WIDTH] × [HEIGHT], the mark's box first.
 *  - **v1** (the first prototype, kept readable): the strip after the "Yoin" wordmark, as below.
 *
 * Changed from the design PDF so it reads reliably:
 *  - every slot is binary (dot or no dot); dot SIZE carries nothing, so blur and JPEG can't turn a large dot small;
 *  - 75 slots on a jittered hex lattice in a fan-shaped envelope (the PDF's 46 ternary slots can't hold 40 bits plus
 *    real error correction);
 *  - Reed–Solomon RS(15, 8) over GF(32), one 5-bit symbol per 5 neighbouring slots, decoded with 3 parity symbols
 *    held back as a check, so a damaged code fails instead of reading as another ID;
 *  - v1 is located by the two concentric rings on the right plus a lead dot on the left, never by the wordmark;
 *    v2 by the mark.
 *
 * All coordinates are design units: a v1 code is [WIDTH] × [HEIGHT] (44 = the foot row's 22dp), a v2 code [V2_WIDTH] ×
 * [HEIGHT]. The card scales them. v2's slots are v1's shifted right by [V2_SHIFT], so the slots' own geometry (and
 * the reader's sampling) is the same in both.
 */
object TideCode {
    const val HEIGHT = 44.0
    const val WIDTH = 196.0
    const val ID_BITS = 40
    const val MAX_ID = (1L shl ID_BITS) - 1

    const val DOT_DIAMETER = 6.2

    /** The lead dot: always printed, the third locator point. */
    const val ANCHOR_X = 5.0
    const val ANCHOR_Y = 22.0
    const val ANCHOR_DIAMETER = 8.5

    /** The two locator rings (◎): outer diameter, ring stroke, centre dot. */
    const val RING_UPPER_X = 175.5
    const val RING_UPPER_Y = 12.5
    const val RING_LOWER_X = 186.5
    const val RING_LOWER_Y = 31.5
    const val RING_OUTER_DIAMETER = 17.0
    const val RING_STROKE = 3.0
    const val RING_DOT_DIAMETER = 3.0

    /** The 75 slot centres (x, y), sorted by x; slots 5s..5s+4 hold RS symbol s. */
    internal val SLOTS = doubleArrayOf(
        21.3, 14.2, 21.3, 30.4, 26.1, 22.3, 30.9, 14.3, 30.9, 29.9,
        35.7, 6.2, 35.7, 21.7, 35.7, 37.5, 40.5, 13.6, 40.5, 29.1,
        45.3, 5.5, 45.3, 20.8, 45.3, 37.3, 50.1, 12.5, 50.1, 28.8,
        54.9, 4.4, 54.9, 20.6, 54.9, 38.1, 59.7, 12.4, 59.7, 29.7,
        64.5, 4.1, 64.5, 21.4, 64.5, 39.2, 69.3, 13.1, 69.3, 30.9,
        74.1, 4.8, 74.1, 22.6, 74.1, 39.9, 78.9, 14.3, 78.9, 31.7,
        83.7, 5.9, 83.7, 23.4, 83.7, 39.6, 88.5, 15.2, 88.5, 31.5,
        93.3, 6.9, 93.3, 23.3, 93.3, 38.5, 98.1, 15.2, 98.1, 30.5,
        102.9, 7.0, 102.9, 22.4, 102.9, 37.4, 107.7, 14.3, 107.7, 29.3,
        112.5, 6.3, 112.5, 21.2, 112.5, 36.9, 117.3, 13.2, 117.3, 28.7,
        122.1, 5.1, 122.1, 20.5, 122.1, 37.3, 126.9, 12.4, 126.9, 29.0,
        131.7, 4.2, 131.7, 20.8, 131.7, 38.4, 136.5, 12.5, 136.5, 30.1,
        141.3, 4.2, 141.3, 21.8, 141.3, 39.5, 146.1, 13.4, 146.1, 31.2,
        150.9, 5.1, 150.9, 22.9, 150.9, 39.9, 155.7, 14.6, 155.7, 31.7,
        160.5, 6.3, 160.5, 23.5, 160.5, 39.3, 165.3, 31.2, 170.1, 38.2,
    )

    const val SLOT_COUNT = 75

    /**
     * v2: the mark's box, first in the code, centred on its height. 1.2 × [HEIGHT] (51, 2026-12-22: the mark slightly
     * larger), so the drawing, 0.79 of its box tall, is as tall as the dots beside it (y 1.3–42.8 against 1–43); only
     * the box's paper reaches past the code's top and bottom.
     */
    const val MARK_SIZE = 52.8

    /** v2: the mark's box's top: [MARK_SIZE] centred on [HEIGHT]. */
    const val MARK_TOP = (HEIGHT - MARK_SIZE) / 2

    /** v2: a slot's x is v1's plus this (the mark's box, then ~2dp to the first dots). */
    const val V2_SHIFT = 38.2

    /** v2: the code's width, the mark's box to the last slot's edge. */
    const val V2_WIDTH = 211.7

    /** v1: XORed over the slot bits so any ID prints about half its slots (2–3 per symbol for the all-zero ID). */
    private const val MASK = "010100101110110001110010111000110001000101100110101110010011110010001110011"

    /**
     * v2's mask. Picked so the difference of the two masks, as RS symbols, is 6 symbols from every codeword: a v1 code
     * read as v2 (or v2 as v1) is a codeword plus that difference, 6 symbol errors from any ID, past what the
     * decoder accepts (2·errors + erasures ≤ 4). scripts/tidecode/pick_mask_v2.py found it (a seeded random search).
     */
    private const val MASK_V2 = "111110100100010001010001100110110110010010111000010011000011111100011010111"

    private fun mask(format: TideFormat) = if (format == TideFormat.V2) MASK_V2 else MASK

    /** The code's width in design units. */
    fun width(format: TideFormat): Double = if (format == TideFormat.V2) V2_WIDTH else WIDTH

    internal fun slotX(i: Int): Double = SLOTS[2 * i]
    internal fun slotY(i: Int): Double = SLOTS[2 * i + 1]

    /**
     * What to print for [id], geometry only, in design units: v2's dots after the mark's box ([TideCodeLayout.mark]:
     * the card draws [TideMark] there), or v1's lead dot, dots and rings.
     */
    fun encode(id: Long, format: TideFormat = TideFormat.V2): TideCodeLayout {
        val bits = slotBits(id, format)
        val dots = ArrayList<TideDot>()
        if (format == TideFormat.V2) {
            for (i in 0 until SLOT_COUNT) if (bits[i]) dots += TideDot(slotX(i) + V2_SHIFT, slotY(i), DOT_DIAMETER)
            return TideCodeLayout(V2_WIDTH, HEIGHT, dots, emptyList(), TideMarkBox(0.0, MARK_TOP, MARK_SIZE))
        }
        dots += TideDot(ANCHOR_X, ANCHOR_Y, ANCHOR_DIAMETER)
        for (i in 0 until SLOT_COUNT) if (bits[i]) dots += TideDot(slotX(i), slotY(i), DOT_DIAMETER)
        val rings = listOf(
            TideRing(RING_UPPER_X, RING_UPPER_Y, RING_OUTER_DIAMETER, RING_STROKE, RING_DOT_DIAMETER),
            TideRing(RING_LOWER_X, RING_LOWER_Y, RING_OUTER_DIAMETER, RING_STROKE, RING_DOT_DIAMETER),
        )
        return TideCodeLayout(WIDTH, HEIGHT, dots, rings)
    }

    /** Which of the 75 slots print a dot for [id]. */
    fun slotBits(id: Long, format: TideFormat = TideFormat.V2): BooleanArray {
        require(id in 0..MAX_ID) { "a tide code ID is $ID_BITS bits" }
        val data = IntArray(TideRs.K) { k -> ((id ushr (35 - 5 * k)) and 31L).toInt() }
        return symbolsToBits(TideRs.encode(data), format)
    }

    internal fun symbolsToBits(codeword: IntArray, format: TideFormat): BooleanArray {
        val m = mask(format)
        return BooleanArray(SLOT_COUNT) { i ->
            val bit = (codeword[i / 5] shr (4 - i % 5)) and 1
            (bit == 1) != (m[i] == '1')
        }
    }

    internal fun bitsToSymbols(bits: BooleanArray, format: TideFormat): IntArray {
        val m = mask(format)
        return IntArray(TideRs.N) { s ->
            var v = 0
            for (b in 0 until 5) {
                val i = 5 * s + b
                val raw = bits[i] != (m[i] == '1')
                v = (v shl 1) or (if (raw) 1 else 0)
            }
            v
        }
    }

    internal fun idOf(codeword: IntArray): Long {
        var id = 0L
        for (k in 0 until TideRs.K) id = (id shl 5) or codeword[TideRs.PARITY + k].toLong()
        return id
    }

    /**
     * Reads a code, v2 or v1, from a greyscale image (any polarity, any position, the code tilted up to ±45°); null
     * when none reads cleanly. For a still image: it looks everywhere, for codes from 14 px tall. A camera scanner
     * should use [TideScanner], which also wants two frames to agree.
     */
    fun decode(image: TideGray): TideCodeReading? = TideReader(image).read()
}

/** The code's format: what the reader found, and what [TideCode.encode] draws. */
enum class TideFormat {
    /** The first prototype: rings and a lead dot, after the "Yoin" wordmark. Only read, no longer printed. */
    V1,

    /** The Yoin mark is the anchor: what cards print. */
    V2,
}

/** Where the mark goes in a v2 code: its box's top-left and side, design units. Cards draw [TideMark.PATH] in it. */
data class TideMarkBox(val x: Double, val y: Double, val size: Double)

/** A filled dot, design units. */
data class TideDot(val x: Double, val y: Double, val diameter: Double)

/** A locator ring: an outer ring of [stroke] width with a centre dot. */
data class TideRing(val x: Double, val y: Double, val outerDiameter: Double, val stroke: Double, val dotDiameter: Double)

data class TideCodeLayout(
    val width: Double,
    val height: Double,
    val dots: List<TideDot>,
    val rings: List<TideRing>,
    val mark: TideMarkBox? = null,
)

/**
 * A code that read cleanly: the [id], whether the ink was lighter than the card ([lightInk]), how many symbols RS
 * corrected / filled in, where the code's corners are in the image (x, y pairs: top-left, top-right,
 * bottom-right, bottom-left of its design box) and its [format].
 */
data class TideCodeReading(
    val id: Long,
    val lightInk: Boolean,
    val correctedSymbols: Int,
    val erasedSymbols: Int,
    val corners: List<Double>,
    val format: TideFormat = TideFormat.V1,
)

/** An 8-bit greyscale image, row-major; [luma] holds unsigned bytes (0 = black). */
class TideGray(val width: Int, val height: Int, val luma: ByteArray) {
    init {
        require(width > 0 && height > 0 && luma.size == width * height)
    }

    fun at(x: Int, y: Int): Int = luma[y * width + x].toInt() and 0xFF
}
