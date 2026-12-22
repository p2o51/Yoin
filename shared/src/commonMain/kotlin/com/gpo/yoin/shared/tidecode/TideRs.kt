package com.gpo.yoin.shared.tidecode

/*
 * Reed–Solomon RS(15, 8) over GF(32) for the 潮汐码 (YOI-146 prototype): 8 data symbols (the 40-bit ID) and 7 parity
 * symbols, one 5-bit symbol per 5 neighbouring dots. Minimum distance 8.
 *
 * The decoder deliberately uses only part of that distance: it accepts a word only when 2·errors + erasures ≤ 4,
 * which leaves 3 parity symbols as a check (that is the CRC's job: a word too damaged to correct is rejected rather
 * than "corrected" to a different ID). With n = 15 the decoder simply tries every set of ≤ 2 error positions and
 * solves the syndrome equations for the unknown values; no Berlekamp–Massey needed.
 */
internal object TideRs {
    const val N = 15
    const val K = 8
    const val PARITY = N - K

    /** The largest 2·errors + erasures the decoder accepts (of PARITY = 7). */
    const val BUDGET = 4

    private const val PRIMITIVE = 0x25 // x^5 + x^2 + 1
    private val exp = IntArray(62)
    private val log = IntArray(32)

    init {
        var x = 1
        for (i in 0 until 31) {
            exp[i] = x
            exp[i + 31] = x
            log[x] = i
            x = x shl 1
            if (x and 32 != 0) x = x xor PRIMITIVE
        }
    }

    fun mul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

    private fun inv(a: Int): Int = exp[(31 - log[a]) % 31]

    /** α^e for e ≥ 0. */
    fun alphaPow(e: Int): Int = exp[e % 31]

    /** g(x) = (x − α^0)(x − α^1)…(x − α^6), coefficients low → high, monic. */
    private val generator: IntArray = run {
        var g = intArrayOf(1)
        for (i in 0 until PARITY) {
            val root = alphaPow(i)
            val next = IntArray(g.size + 1)
            for (j in g.indices) {
                next[j + 1] = next[j + 1] xor g[j]
                next[j] = next[j] xor mul(g[j], root)
            }
            g = next
        }
        g
    }

    /** Systematic codeword c[0..14] (c[i] = coefficient of x^i): parity in c[0..6], [data] in c[7..14]. */
    fun encode(data: IntArray): IntArray {
        require(data.size == K && data.all { it in 0..31 })
        val c = IntArray(N)
        for (k in 0 until K) c[PARITY + k] = data[k]
        val rem = c.copyOf()
        for (deg in N - 1 downTo PARITY) {
            val coef = rem[deg]
            if (coef == 0) continue
            for (j in 0..PARITY) rem[deg - PARITY + j] = rem[deg - PARITY + j] xor mul(coef, generator[j])
        }
        for (i in 0 until PARITY) c[i] = rem[i]
        return c
    }

    fun syndromes(word: IntArray): IntArray = IntArray(PARITY) { j ->
        var s = 0
        for (i in 0 until N) if (word[i] != 0) s = s xor mul(word[i], alphaPow(i * j))
        s
    }

    class Decoded(val codeword: IntArray, val errors: Int, val erasures: Int)

    /**
     * Corrects [word] given [erasures] (positions whose symbols are unreliable), or null when no codeword lies within
     * the budget 2·errors + erasures ≤ [budget] (at most [BUDGET]). Erasures beyond the budget are not used.
     */
    fun decode(word: IntArray, erasures: IntArray = IntArray(0), budget: Int = BUDGET): Decoded? {
        require(word.size == N && budget in 0..BUDGET)
        val f = erasures.distinct()
        if (f.size > budget) return null
        val s = syndromes(word)
        if (s.all { it == 0 }) return Decoded(word.copyOf(), 0, 0)
        val maxErrors = (budget - f.size) / 2
        val free = (0 until N).filter { it !in f }
        for (e in 0..maxErrors) {
            val found = forEachSubset(free, e) { errs -> solve(word, s, f + errs, errs.size) }
            if (found != null) return found
        }
        return null
    }

    private inline fun forEachSubset(items: List<Int>, size: Int, block: (List<Int>) -> Decoded?): Decoded? {
        when (size) {
            0 -> return block(emptyList())
            1 -> for (a in items) block(listOf(a))?.let { return it }
            2 -> for (i in items.indices) for (j in i + 1 until items.size) block(listOf(items[i], items[j]))?.let { return it }
            else -> error("subset size $size")
        }
        return null
    }

    /**
     * Solves Σ_u v_u·α^(pos_u·j) = S_j (j = 0..6) for the unknown values at [positions]; the last [errorCount]
     * positions are guessed errors and must come out non-zero. Null when the system is inconsistent.
     */
    private fun solve(word: IntArray, s: IntArray, positions: List<Int>, errorCount: Int): Decoded? {
        val m = positions.size
        if (m == 0) return null
        val rows = Array(PARITY) { j -> IntArray(m + 1) { c -> if (c < m) alphaPow(positions[c] * j) else s[j] } }
        var rank = 0
        val pivotCol = IntArray(PARITY) { -1 }
        for (col in 0 until m) {
            val p = (rank until PARITY).firstOrNull { rows[it][col] != 0 } ?: continue
            val tmp = rows[p]
            rows[p] = rows[rank]
            rows[rank] = tmp
            val scale = inv(rows[rank][col])
            for (c in 0..m) rows[rank][c] = mul(rows[rank][c], scale)
            for (r in 0 until PARITY) {
                if (r == rank || rows[r][col] == 0) continue
                val factor = rows[r][col]
                for (c in 0..m) rows[r][c] = rows[r][c] xor mul(factor, rows[rank][c])
            }
            pivotCol[rank] = col
            rank++
        }
        for (r in rank until PARITY) if (rows[r][m] != 0) return null
        if (rank < m) return null // cannot happen for distinct positions (Vandermonde), kept as a guard
        val values = IntArray(m)
        for (r in 0 until rank) values[pivotCol[r]] = rows[r][m]
        for (i in m - errorCount until m) if (values[i] == 0) return null
        val fixed = word.copyOf()
        for (i in 0 until m) fixed[positions[i]] = fixed[positions[i]] xor values[i]
        val erasuresUsed = m - errorCount
        return Decoded(fixed, errorCount, erasuresUsed)
    }
}
