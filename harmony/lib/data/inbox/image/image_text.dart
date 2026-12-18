/// The text read off an Inbox picture on the device (YOI-97; a port of
/// `:shared` com.gpo.yoin.shared.inbox.image.ImageText.kt and TextPlatform.kt,
/// which Harmony can't link): lines, each with where it sits in the picture
/// (pixels of the kept copy) and how tall its letters are. The layout is what
/// tells a player's or share card's title (large) from its artist (a little
/// smaller, just below), and lets the opened picture mark where a song was read.
library;

import 'dart:convert';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';

/// The Unicode scripts the rules and the word tiles tell apart.
enum TextScript { han, hangul, latin, other }

final _han = RegExp(r'\p{Script=Han}', unicode: true);
final _hangul = RegExp(r'\p{Script=Hangul}', unicode: true);
final _latin = RegExp(r'\p{Script=Latin}', unicode: true);
final _letter = RegExp(r'\p{L}', unicode: true);
final _digit = RegExp(r'\p{Nd}', unicode: true);

/// [codePoint]'s script by Unicode's table (Java's `Character.UnicodeScript` on Android).
TextScript scriptOf(int codePoint) {
  final c = String.fromCharCode(codePoint);
  if (_han.hasMatch(c)) return TextScript.han;
  if (_hangul.hasMatch(c)) return TextScript.hangul;
  if (_latin.hasMatch(c)) return TextScript.latin;
  return TextScript.other;
}

/// Kotlin's `Char.isLetter()` on one UTF-16 unit (a lone surrogate is none).
bool isLetterUnit(int unit) => unit < 0xD800 || unit > 0xDFFF ? _letter.hasMatch(String.fromCharCode(unit)) : false;

/// Kotlin's `Char.isDigit()` on one UTF-16 unit.
bool isDigitUnit(int unit) => unit < 0xD800 || unit > 0xDFFF ? _digit.hasMatch(String.fromCharCode(unit)) : false;

bool isLetterOrDigitUnit(int unit) => isLetterUnit(unit) || isDigitUnit(unit);

bool isLetterOrDigitCodePoint(int codePoint) {
  final c = String.fromCharCode(codePoint);
  return _letter.hasMatch(c) || _digit.hasMatch(c);
}

bool isDigitCodePoint(int codePoint) => _digit.hasMatch(String.fromCharCode(codePoint));

/// Whether any UTF-16 unit of [text] is a letter (Kotlin's `text.any { it.isLetter() }`).
bool anyLetter(String text) => text.codeUnits.any(isLetterUnit);

/// One line of text in the picture: [left]..[right] × [top]..[bottom] in the
/// kept copy's pixels. [confidence] is the recognizer's own (0..1), used only
/// while merging readings and never stored.
@immutable
final class OcrLine {
  const OcrLine(this.text, this.left, this.top, this.right, this.bottom, {this.confidence = 1});

  final String text;
  final int left;
  final int top;
  final int right;
  final int bottom;
  final double confidence;

  int get height => math.max(bottom - top, 1);
  int get width => math.max(right - left, 1);
  double get centerY => (top + bottom) / 2;
  double get centerX => (left + right) / 2;

  /// How much of the smaller of the two boxes the other covers (0 apart, 1 one inside the other).
  double overlap(OcrLine other) {
    final w = math.min(right, other.right) - math.max(left, other.left);
    final h = math.min(bottom, other.bottom) - math.max(top, other.top);
    if (w <= 0 || h <= 0) return 0;
    final smaller = math.max(math.min(width * height, other.width * other.height), 1);
    return (w * h) / smaller;
  }

  Map<String, Object?> toJson() => {'text': text, 'left': left, 'top': top, 'right': right, 'bottom': bottom};

  static OcrLine? fromJson(Object? json) {
    if (json is! Map) return null;
    final text = json['text'];
    int? n(String k) => json[k] is num ? (json[k] as num).toInt() : null;
    final left = n('left'), top = n('top'), right = n('right'), bottom = n('bottom');
    if (text is! String || left == null || top == null || right == null || bottom == null) return null;
    return OcrLine(text, left, top, right, bottom);
  }

  /// The platform's reading of one line: {text, left, top, right, bottom, confidence?}.
  static OcrLine? fromPlatform(Object? map) {
    final line = fromJson(map);
    if (line == null || map is! Map) return line;
    final c = map['confidence'];
    return c is num ? OcrLine(line.text, line.left, line.top, line.right, line.bottom, confidence: c.toDouble()) : line;
  }

  // The stored shape (kotlinx's data class equality): the confidence is not part of it.
  @override
  bool operator ==(Object other) =>
      other is OcrLine &&
      other.text == text &&
      other.left == left &&
      other.top == top &&
      other.right == right &&
      other.bottom == bottom;

  @override
  int get hashCode => Object.hash(text, left, top, right, bottom);

  @override
  String toString() => 'OcrLine($text, $left, $top, $right, $bottom)';
}

/// What was read off one picture: its lines in reading order.
@immutable
final class OcrText {
  const OcrText(this.lines);

  final List<OcrLine> lines;

  /// The lines as plain text, one per line.
  String get text => lines.map((l) => l.text).join('\n');

  bool get isEmpty => lines.every((l) => l.text.trim().isEmpty);

  static String encode(List<OcrLine> lines) => jsonEncode([for (final l in lines) l.toJson()]);

  static List<OcrLine> decode(String? raw) {
    if (raw == null) return const [];
    try {
      final list = jsonDecode(raw);
      if (list is! List) return const [];
      final lines = <OcrLine>[];
      for (final item in list) {
        final line = OcrLine.fromJson(item);
        if (line == null) return const [];
        lines.add(line);
      }
      return lines;
    } catch (_) {
      return const [];
    }
  }
}

/// [list] sorted by [key], equal keys kept in their order (Kotlin's sortedBy is stable; Dart's sort isn't).
List<T> stableSortedBy<T>(List<T> list, num Function(T) key, {bool descending = false}) {
  final indexed = [for (var i = 0; i < list.length; i++) (i, list[i])];
  indexed.sort((a, b) {
    final c = key(a.$2).compareTo(key(b.$2));
    if (c != 0) return descending ? -c : c;
    return a.$1.compareTo(b.$1);
  });
  return [for (final (_, v) in indexed) v];
}

/// Readings of one picture by several recognizers, made one (Android's ML Kit
/// runs a Chinese, a Japanese and a Korean one; HarmonyOS's Core Vision Kit
/// reads every script in one pass, so it hands over one list and only
/// [readingOrder] is used there). Where they read the same place, the one with
/// kana wins when either has kana; then a Korean reading with Hangul over one
/// without, when the Korean model is at least as sure of it (surer, over one
/// with kana); else the Chinese one. Lines only one model saw are kept.
abstract final class OcrMerge {
  /// Two boxes this much on top of each other are one line read twice.
  static const _samePlace = 0.5;

  static List<OcrLine> merge(List<OcrLine> chinese, List<OcrLine> japanese, [List<OcrLine> korean = const []]) {
    final withJapanese = _overlay(chinese, japanese, (zh, ja) {
      if (hasKana(ja.text) && !hasKana(zh.text)) return ja;
      if (hasKana(zh.text)) return zh;
      // Neither has kana: the Chinese model's, unless it read less of the line.
      if (zh.text.trim().isEmpty) return ja;
      return zh;
    });
    final withKorean = _overlay(withJapanese, korean, (base, ko) {
      // Only the Korean model writes Hangul, but it writes any line as Hangul: its reading wins where it is at
      // least as sure as the other (surer than a reading with kana, which is Japanese more often than not).
      final surer = hasKana(base.text) ? ko.confidence > base.confidence : ko.confidence >= base.confidence;
      if (hasHangul(ko.text) && !hasHangul(base.text) && surer) return ko;
      if (base.text.trim().isEmpty) return ko;
      return base;
    });
    return readingOrder(withKorean.where((l) => l.text.trim().isNotEmpty).toList());
  }

  /// [base]'s lines, each one [other] also read in the same place settled by [pick]; then [other]'s own.
  static List<OcrLine> _overlay(List<OcrLine> base, List<OcrLine> other, OcrLine Function(OcrLine, OcrLine) pick) {
    final taken = List<bool>.filled(other.length, false);
    final merged = <OcrLine>[];
    for (final line in base) {
      int? twin;
      var best = -1.0;
      for (var i = 0; i < other.length; i++) {
        if (taken[i]) continue;
        final o = other[i].overlap(line);
        // maxByOrNull keeps the first of equals.
        if (o >= _samePlace && o > best) {
          best = o;
          twin = i;
        }
      }
      if (twin == null) {
        merged.add(line);
        continue;
      }
      taken[twin] = true;
      merged.add(pick(line, other[twin]));
    }
    for (var i = 0; i < other.length; i++) {
      if (!taken[i]) merged.add(other[i]);
    }
    return merged;
  }

  /// Top to bottom; lines whose middles share a row, left to right.
  static List<OcrLine> readingOrder(List<OcrLine> lines) {
    final byTop = stableSortedBy<OcrLine>(lines, (l) => l.centerY);
    final rows = <List<OcrLine>>[];
    for (final line in byTop) {
      final row = rows.isEmpty ? null : rows.last;
      if (row != null) {
        final rowMid = row.fold<double>(0, (s, l) => s + l.centerY) / row.length;
        final rowHeight = row.map((l) => l.height).reduce(math.max);
        if ((line.centerY - rowMid).abs() < math.min(line.height, rowHeight) / 2.0) {
          row.add(line);
          continue;
        }
      }
      rows.add([line]);
    }
    return [for (final row in rows) ...stableSortedBy<OcrLine>(row, (l) => l.left)];
  }

  static bool hasKana(String text) =>
      text.codeUnits.any((c) => c >= 0x3040 && c <= 0x30FF && c != 0x30FB && c != 0x30FC);

  static bool hasHangul(String text) => text.codeUnits.any(
    (c) => (c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x1100 && c <= 0x11FF) || (c >= 0x3131 && c <= 0x318E),
  );
}
