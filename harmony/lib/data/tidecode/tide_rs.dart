/// Reed–Solomon RS(15, 8) over GF(32) for the tide code (Android :shared TideRs.kt): 8 data symbols (the 40-bit ID)
/// and 7 parity symbols, one 5-bit symbol per 5 neighbouring dots. Minimum distance 8.
///
/// The decoder uses only part of that distance on purpose: it accepts a word only when 2·errors + erasures ≤ 4 (v2:
/// 3), which leaves the other parity symbols as a check: a word too damaged to correct is refused rather than
/// "corrected" to a different ID. With n = 15 it simply tries every set of ≤ 2 error positions.
library;

import 'dart:typed_data';

final class TideRsDecoded {
  const TideRsDecoded(this.codeword, this.errors, this.erasures);
  final List<int> codeword;
  final int errors;
  final int erasures;
}

abstract final class TideRs {
  static const int n = 15;
  static const int k = 8;
  static const int parity = n - k;

  /// The largest 2·errors + erasures the decoder accepts (of [parity] = 7).
  static const int maxBudget = 4;

  static const int _primitive = 0x25; // x^5 + x^2 + 1

  static final Uint8List _exp = () {
    final exp = Uint8List(62);
    var x = 1;
    for (var i = 0; i < 31; i++) {
      exp[i] = exp[i + 31] = x;
      x <<= 1;
      if (x & 32 != 0) x ^= _primitive;
    }
    return exp;
  }();

  static final Uint8List _log = () {
    final log = Uint8List(32);
    for (var i = 0; i < 31; i++) {
      log[_exp[i]] = i;
    }
    return log;
  }();

  static int mul(int a, int b) => a == 0 || b == 0 ? 0 : _exp[_log[a] + _log[b]];

  static int _inv(int a) => _exp[(31 - _log[a]) % 31];

  /// α^e for e ≥ 0.
  static int alphaPow(int e) => _exp[e % 31];

  /// g(x) = (x − α^0)(x − α^1)…(x − α^6), coefficients low → high, monic.
  static final List<int> _generator = () {
    var g = [1];
    for (var i = 0; i < parity; i++) {
      final next = List.filled(g.length + 1, 0);
      for (var j = 0; j < g.length; j++) {
        next[j + 1] ^= g[j];
        next[j] ^= mul(g[j], alphaPow(i));
      }
      g = next;
    }
    return g;
  }();

  /// Systematic codeword c[0..14] (c[i] = coefficient of x^i): parity in c[0..6], [data] in c[7..14].
  static List<int> encode(List<int> data) {
    if (data.length != k || data.any((v) => v < 0 || v > 31)) throw ArgumentError.value(data, 'data');
    final rem = [...List.filled(parity, 0), ...data];
    for (var deg = n - 1; deg >= parity; deg--) {
      final coef = rem[deg];
      if (coef == 0) continue;
      for (var j = 0; j <= parity; j++) {
        rem[deg - parity + j] ^= mul(coef, _generator[j]);
      }
    }
    return [...rem.take(parity), ...data];
  }

  static List<int> syndromes(List<int> word) => List.generate(parity, (j) {
    var s = 0;
    for (var i = 0; i < n; i++) {
      s ^= mul(word[i], alphaPow(i * j));
    }
    return s;
  });

  /// Corrects [word] given [erasures] (positions whose symbols are unreliable), or null when no codeword lies within
  /// the budget 2·errors + erasures ≤ [budget] (at most [maxBudget]). Erasures beyond the budget are not used.
  static TideRsDecoded? decode(List<int> word, {List<int> erasures = const [], int budget = maxBudget}) {
    if (word.length != n || budget < 0 || budget > maxBudget) throw ArgumentError('not a word, or not a budget');
    final f = erasures.toSet().toList();
    if (f.length > budget) return null;
    final s = syndromes(word);
    if (s.every((v) => v == 0)) return TideRsDecoded(List.of(word), 0, 0);
    final maxErrors = (budget - f.length) ~/ 2;
    final free = [
      for (var i = 0; i < n; i++)
        if (!f.contains(i)) i,
    ];
    final none = _solve(word, s, f, 0);
    if (none != null || maxErrors == 0) return none;
    for (final a in free) {
      final one = _solve(word, s, [...f, a], 1);
      if (one != null) return one;
    }
    if (maxErrors == 1) return null;
    for (var i = 0; i < free.length; i++) {
      for (var j = i + 1; j < free.length; j++) {
        final two = _solve(word, s, [...f, free[i], free[j]], 2);
        if (two != null) return two;
      }
    }
    return null;
  }

  /// Solves Σ_u v_u·α^(pos_u·j) = S_j (j = 0..6) for the unknown values at [positions]; the last [errorCount]
  /// positions are guessed errors and must come out non-zero. Null when the system is inconsistent.
  static TideRsDecoded? _solve(List<int> word, List<int> s, List<int> positions, int errorCount) {
    final m = positions.length;
    if (m == 0) return null;
    final rows = [
      for (var j = 0; j < parity; j++) [for (final p in positions) alphaPow(p * j), s[j]],
    ];
    var rank = 0;
    final pivotCol = List.filled(parity, -1);
    for (var col = 0; col < m; col++) {
      var p = rank;
      while (p < parity && rows[p][col] == 0) {
        p++;
      }
      if (p == parity) continue;
      final tmp = rows[p];
      rows[p] = rows[rank];
      rows[rank] = tmp;
      final scale = _inv(tmp[col]);
      for (var c = 0; c <= m; c++) {
        tmp[c] = mul(tmp[c], scale);
      }
      for (var r = 0; r < parity; r++) {
        final factor = rows[r][col];
        if (r == rank || factor == 0) continue;
        for (var c = 0; c <= m; c++) {
          rows[r][c] ^= mul(factor, tmp[c]);
        }
      }
      pivotCol[rank++] = col;
    }
    for (var r = rank; r < parity; r++) {
      if (rows[r][m] != 0) return null;
    }
    if (rank < m) return null; // cannot happen for distinct positions (Vandermonde), kept as a guard
    final values = List.filled(m, 0);
    for (var r = 0; r < rank; r++) {
      values[pivotCol[r]] = rows[r][m];
    }
    for (var i = m - errorCount; i < m; i++) {
      if (values[i] == 0) return null;
    }
    final fixed = List.of(word);
    for (var i = 0; i < m; i++) {
      fixed[positions[i]] ^= values[i];
    }
    return TideRsDecoded(fixed, errorCount, m - errorCount);
  }
}
