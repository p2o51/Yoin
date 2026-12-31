/// 选词 (大爆炸, Big Bang, after Smartisan's; YOI-97): the text read off a
/// picture as word tiles. A port of `:shared`
/// com.gpo.yoin.shared.inbox.image.WordTiles.kt. Android cuts words with ICU's
/// dictionary breaker; Dart has none, so HarmonyOS asks NLP Kit's word
/// segmentation for Chinese lines ([PiecesBreaker], through the Inbox host)
/// and cuts everything else by script runs ([ScriptRunBreaker]), which is
/// also the fallback when NLP Kit can't answer.
library;

import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import 'image_text.dart';
import 'song_candidates.dart';

/// One tile: a word of the text read off a picture, [start]..[end] in it. [line] is the line it is on.
@immutable
final class WordTile {
  const WordTile(this.index, this.text, this.start, this.end, this.line);

  final int index;
  final String text;
  final int start;
  final int end;
  final int line;

  @override
  bool operator ==(Object other) =>
      other is WordTile &&
      other.index == index &&
      other.text == text &&
      other.start == start &&
      other.end == end &&
      other.line == line;

  @override
  int get hashCode => Object.hash(index, text, start, end, line);

  @override
  String toString() => 'WordTile($index, $text)';
}

/// Where a word breaker cuts [line], written in [language] (a BCP 47 tag from
/// [WordTiles.languageOf]; "" for none): each word's start..end, spaces and
/// marks included as pieces of their own.
abstract interface class WordBreaker {
  List<(int, int)> pieces(String line, String language);
}

/// Splits read text into word tiles with a word breaker, line by line in that
/// line's language. Spaces and marks are left out, and so is noise no one
/// searches for ([ImageNoise]). [characters] is 逐字: one tile per Chinese or
/// Japanese character (a Latin word stays whole), for when the breaker cut a name wrong.
abstract final class WordTiles {
  static List<WordTile> words(String text, {bool characters = false, WordBreaker breaker = const ScriptRunBreaker()}) {
    final tiles = <WordTile>[];
    var lineStart = 0;
    final lines = text.split('\n');
    for (var lineIndex = 0; lineIndex < lines.length; lineIndex++) {
      final line = lines[lineIndex];
      final pieces = characters ? _characterPieces(line) : breaker.pieces(line, languageOf(line));
      for (final (s, e) in pieces) {
        final word = line.substring(s, e);
        if (_keep(word, characters)) tiles.add(WordTile(tiles.length, word, lineStart + s, lineStart + e, lineIndex));
      }
      lineStart += line.length + 1;
    }
    return tiles;
  }

  /// 逐字: each Chinese or Japanese character alone; a run of Latin letters or digits as one.
  static List<(int, int)> _characterPieces(String line) {
    final pieces = <(int, int)>[];
    var i = 0;
    while (i < line.length) {
      final c = _codePointAt(line, i);
      final n = _charCount(c);
      if (_isLatinOrDigit(c)) {
        var j = i + n;
        while (j < line.length && _isLatinOrDigit(_codePointAt(line, j))) {
          j += _charCount(_codePointAt(line, j));
        }
        pieces.add((i, j));
        i = j;
      } else {
        pieces.add((i, i + n));
        i += n;
      }
    }
    return pieces;
  }

  static bool _isLatinOrDigit(int c) =>
      (isLetterOrDigitCodePoint(c) && scriptOf(c) == TextScript.latin) || isDigitCodePoint(c);

  static bool _keep(String word, bool characters) {
    final t = word.trim();
    if (t.isEmpty || !t.codeUnits.any(isLetterOrDigitUnit)) return false;
    // A lone character is a word in Chinese and Japanese ("的" aside, it may be a name's part): kept; noise isn't.
    if (t.length == 1) {
      final c = t.codeUnitAt(0);
      return characters || (isLetterUnit(c) && !_isLatinLetter(c));
    }
    return !ImageNoise.isNoise(t);
  }

  static bool _isLatinLetter(int c) => (c >= 0x61 && c <= 0x7A) || (c >= 0x41 && c <= 0x5A);

  /// Japanese ("ja") when the line has kana, Chinese ("zh-CN") when it has
  /// Chinese characters, else none ("": the root, where spaces split it).
  static String languageOf(String line) {
    if (OcrMerge.hasKana(line)) return japanese;
    if (line.codeUnits.any((c) => scriptOf(c) == TextScript.han)) return chinese;
    return root;
  }

  static const japanese = 'ja';
  static const chinese = 'zh-CN';
  static const root = '';

  /// The code point at [i] in [text] (a surrogate pair read as one).
  static int _codePointAt(String text, int i) {
    final high = text.codeUnitAt(i);
    if (high >= 0xD800 && high <= 0xDBFF && i + 1 < text.length) {
      final low = text.codeUnitAt(i + 1);
      if (low >= 0xDC00 && low <= 0xDFFF) return ((high - 0xD800) << 10) + (low - 0xDC00) + 0x10000;
    }
    return high;
  }

  static int _charCount(int codePoint) => codePoint >= 0x10000 ? 2 : 1;

  /// The picked tiles as one search: in reading order; tiles next to each
  /// other in the text joined as they were written (no space between Chinese
  /// or Japanese words, a space where the text had one), others with a space.
  /// A drag across neighbours ([range]) is how over-split kana come back together.
  static String join(String text, List<WordTile> tiles, Set<int> picked) {
    final chosen = stableSortedBy<WordTile>([for (final t in tiles) if (picked.contains(t.index)) t], (t) => t.start);
    final out = StringBuffer();
    for (var i = 0; i < chosen.length; i++) {
      final tile = chosen[i];
      if (i > 0) {
        final prev = chosen[i - 1];
        final neighbours = tile.index == prev.index + 1;
        final gap = text.substring(prev.end, tile.start);
        final asciiBoth =
            _isAsciiWord(prev.text.codeUnitAt(prev.text.length - 1)) && _isAsciiWord(tile.text.codeUnitAt(0));
        if (neighbours && gap.isEmpty) {
          // Joined as written.
        } else if (neighbours && gap.trim().isEmpty && gap.contains('\n') && !asciiBoth) {
          // A title broken over two lines comes back whole.
        } else {
          out.write(' ');
        }
      }
      out.write(tile.text);
    }
    return out.toString().trim();
  }

  static const _openMarks = '《「『“〈【（(';
  static const _closeMarks = '》」』”〉】）)';

  /// Whether the words [above], picked in one line, go on with those picked in
  /// the next, [below]: nothing but the line's end stands between them, and it
  /// is running text: a bracket still open, or a line that is full while not
  /// both are picked whole. A title over its artist isn't: those are two names.
  static bool goesOn(List<OcrLine> lines, String text, List<WordTile> tiles, Set<int> above, Set<int> below) {
    WordTile? last;
    WordTile? first;
    for (final t in tiles) {
      if (above.contains(t.index) && (last == null || t.start > last.start)) last = t;
      if (below.contains(t.index) && (first == null || t.start < first.start)) first = t;
    }
    if (last == null || first == null || last.line >= lines.length || first.line >= lines.length) return false;
    final a = lines[last.line];
    final b = lines[first.line];
    if (first.index != last.index + 1 || first.line != last.line + 1) return false;
    if (_isAsciiWord(last.text.codeUnitAt(last.text.length - 1)) && _isAsciiWord(first.text.codeUnitAt(0))) return false;
    if (text.substring(last.end, first.start).trim().isNotEmpty) return false;
    if ((a.height - b.height).abs() > math.min(a.height, b.height) ~/ 4) return false;
    int lastOf(String marks) {
      for (var i = a.text.length - 1; i >= 0; i--) {
        if (marks.contains(a.text[i])) return i;
      }
      return -1;
    }

    final open = lastOf(_openMarks);
    if (open >= 0 && lastOf(_closeMarks) < open) return true;
    final (over, under) = (last.line, first.line);
    final whole = tiles.every(
      (t) => !(t.line == over && !above.contains(t.index) || t.line == under && !below.contains(t.index)),
    );
    return !whole && a.right >= lines.map((l) => l.right).reduce(math.max) - 2 * a.height;
  }

  static bool _isAsciiWord(int c) => _isLatinLetter(c) || (c >= 0x30 && c <= 0x39);

  /// The tiles from [from] to [to] (either order): a drag across them.
  static Set<int> range(int from, int to) {
    final lo = from < to ? from : to;
    final hi = from < to ? to : from;
    return {for (var i = lo; i <= hi; i++) i};
  }
}

/// Cuts a line by script runs, for when no dictionary breaker is at hand:
/// spaces and marks alone; a run of Latin letters and digits (a number's
/// point or comma inside it, an apostrophe inside a word) as one; katakana as
/// one run, hiragana as one; Hangul by its spaces. A run of Chinese
/// characters is split around the little words that join a sentence (的, 了,
/// 就 …); kana after Chinese characters stays with them (駆ける) unless it is
/// one particle (の, に …). Coarser than ICU's dictionary, but every tile is a
/// piece of the line, and 逐字 and sliding across tiles mend the rest.
final class ScriptRunBreaker implements WordBreaker {
  const ScriptRunBreaker();

  static const _hanJoiners = {
    '的', '了', '就', '在', '是', '和', '与', '也', '都', '把', '被', '给', '着', '过', '吗', '呢', '吧', '啊', '到', '听', //
  };
  static const _particles = {'の', 'に', 'を', 'は', 'が', 'で', 'と', 'も', 'へ', 'や'};

  @override
  List<(int, int)> pieces(String line, String language) {
    final runs = <(int, int, _Kind)>[];
    var i = 0;
    while (i < line.length) {
      final c = WordTiles._codePointAt(line, i);
      final kind = _kindOf(c);
      var j = i + WordTiles._charCount(c);
      if (kind != _Kind.mark && kind != _Kind.space) {
        while (j < line.length) {
          final d = WordTiles._codePointAt(line, j);
          final next = _kindOf(d);
          if (next == kind) {
            j += WordTiles._charCount(d);
            continue;
          }
          // "2.1", "1,024", "don't": a point, comma or apostrophe between two of the run's own.
          if (kind == _Kind.word && j + 1 < line.length && '.,\''.contains(line[j])) {
            final after = WordTiles._codePointAt(line, j + 1);
            if (_kindOf(after) == _Kind.word) {
              j += 1 + WordTiles._charCount(after);
              continue;
            }
          }
          break;
        }
      }
      runs.add((i, j, kind));
      i = j;
    }
    final pieces = <(int, int)>[];
    for (var r = 0; r < runs.length; r++) {
      final (s, e, kind) = runs[r];
      if (kind == _Kind.han) {
        var start = s;
        for (var k = s; k < e; k++) {
          if (_hanJoiners.contains(line[k]) && k > start) {
            pieces.add((start, k));
            start = k;
          }
          if (_hanJoiners.contains(line[k])) {
            pieces.add((k, k + 1));
            start = k + 1;
          }
        }
        if (start < e) {
          // Okurigana: kana right after Chinese characters is part of the word (駆ける), unless it is a particle.
          final next = r + 1 < runs.length ? runs[r + 1] : null;
          if (next != null && next.$3 == _Kind.hiragana && !_particles.contains(line.substring(next.$1, next.$2))) {
            pieces.add((start, next.$2));
            r++;
            continue;
          }
          pieces.add((start, e));
        }
        continue;
      }
      pieces.add((s, e));
    }
    return pieces;
  }

  static _Kind _kindOf(int c) {
    if (c == 0x20 || c == 0x3000 || c == 0x09 || c == 0xA0) return _Kind.space;
    if (c >= 0x3040 && c <= 0x309F) return _Kind.hiragana;
    if ((c >= 0x30A0 && c <= 0x30FF && c != 0x30FB) || (c >= 0x31F0 && c <= 0x31FF)) return _Kind.katakana;
    if (!isLetterOrDigitCodePoint(c)) return _Kind.mark;
    return switch (scriptOf(c)) {
      TextScript.han => _Kind.han,
      TextScript.hangul => _Kind.hangul,
      _ => _Kind.word,
    };
  }
}

enum _Kind { space, mark, word, han, hiragana, katakana, hangul }

/// A breaker from words a segmenter gave for each line (NLP Kit on HarmonyOS):
/// each word found in order in its line, what lies between them a piece of
/// its own; a line it has no words for goes to [fallback].
final class PiecesBreaker implements WordBreaker {
  const PiecesBreaker(this._words, {this.fallback = const ScriptRunBreaker()});

  final Map<String, List<String>> _words;
  final WordBreaker fallback;

  @override
  List<(int, int)> pieces(String line, String language) {
    final words = _words[line];
    if (words == null || words.isEmpty) return fallback.pieces(line, language);
    final pieces = <(int, int)>[];
    var at = 0;
    for (final w in words) {
      if (w.isEmpty) continue;
      final found = line.indexOf(w, at);
      if (found < 0) return fallback.pieces(line, language);
      if (found > at) pieces.addAll(fallback.pieces(line.substring(at, found), language).map((p) => (p.$1 + at, p.$2 + at)));
      pieces.add((found, found + w.length));
      at = found + w.length;
    }
    if (at < line.length) {
      pieces.addAll(fallback.pieces(line.substring(at), language).map((p) => (p.$1 + at, p.$2 + at)));
    }
    return pieces;
  }
}
