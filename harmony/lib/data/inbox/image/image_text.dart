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

import '../../openin/kotlin_text.dart' show ktIsWhitespace;
import 'ocr_ranks.dart';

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
  const OcrLine(this.text, this.left, this.top, this.right, this.bottom, {this.confidence = 1, this.angle = 0});

  final String text;
  final int left;
  final int top;
  final int right;
  final int bottom;
  final double confidence;

  /// How far the line leans, in degrees clockwise: the picture was taken at an angle.
  final double angle;

  OcrLine withText(String text) =>
      OcrLine(text, left, top, right, bottom, confidence: confidence, angle: angle);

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

  Map<String, Object?> toJson() => {
    'text': text,
    'left': left,
    'top': top,
    'right': right,
    'bottom': bottom,
    if (angle != 0) 'angle': angle,
  };

  static OcrLine? fromJson(Object? json) {
    if (json is! Map) return null;
    final text = json['text'];
    int? n(String k) => json[k] is num ? (json[k] as num).toInt() : null;
    final left = n('left'), top = n('top'), right = n('right'), bottom = n('bottom');
    if (text is! String || left == null || top == null || right == null || bottom == null) return null;
    final angle = json['angle'];
    return OcrLine(text, left, top, right, bottom, angle: angle is num ? angle.toDouble() : 0);
  }

  /// The platform's reading of one line: {text, left, top, right, bottom, confidence?, angle?}.
  static OcrLine? fromPlatform(Object? map) {
    final line = fromJson(map);
    if (line == null || map is! Map) return line;
    final c = map['confidence'];
    return c is num
        ? OcrLine(
            line.text,
            line.left,
            line.top,
            line.right,
            line.bottom,
            confidence: c.toDouble(),
            angle: line.angle,
          )
        : line;
  }

  // The stored shape (kotlinx's data class equality): the confidence is not part of it.
  @override
  bool operator ==(Object other) =>
      other is OcrLine &&
      other.text == text &&
      other.left == left &&
      other.top == top &&
      other.right == right &&
      other.bottom == bottom &&
      other.angle == angle;

  @override
  int get hashCode => Object.hash(text, left, top, right, bottom, angle);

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

  /// Each line with its misread dashes put right ([OcrDashes]); the same lines, in the same places.
  OcrText dashesNormalized() {
    var changed = false;
    final fixed = [
      for (final line in lines)
        if (OcrDashes.normalize(line.text) case final text when text != line.text)
          line.withText(text)
        else
          line,
    ];
    for (var i = 0; i < lines.length; i++) {
      changed |= !identical(fixed[i], lines[i]);
    }
    return changed ? OcrText(fixed) : this;
  }

  /// As names are looked for in it: misread dashes put right, a chart's
  /// places left out ([OcrRanks]). The same lines, in the same places. Once
  /// per reading: what is left of "3 3 Doors Up" is a name.
  OcrText forNames() {
    final text = dashesNormalized();
    final names = OcrRanks.dropped(text.lines);
    return identical(names, text.lines) ? text : OcrText(names);
  }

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

/// The dash between a title and its artist as the recognizers misread it:
/// "海阔天空 一 Beyond" (一, the Chinese "one"), "東京 ー 米津玄師" (ー, the
/// katakana long mark), "JayーZ". Put right before the names are picked out, by
/// the rules and by a model alike:
///
/// - spaced on both sides, between two words: " - ";
/// - any but 一 spaced on one side: " - " ("晴天 ー周杰伦");
/// - any but 一 between two scripts: " - " ("Lemonー米津玄師");
/// - between Latin letters with no spaces: a hyphen ("JayーZ" → "Jay-Z");
/// - a long mark after Han, unspaced: a hyphen ("夜曲黄昏ー周杰伦").
///
/// Words stay whole: ー after kana is the long vowel (ラーメン); 一 not spaced
/// on both sides is "one" (一首, 第一). The Dart port of :shared's OcrDashes.
abstract final class OcrDashes {
  /// 一 (U+4E00), ー (U+30FC), － (U+FF0D), — (U+2014), – (U+2013), ― (U+2015).
  static const _dashes = '\u4E00\u30FC\uFF0D\u2014\u2013\u2015';
  static final _any = RegExp('[$_dashes]');

  static String normalize(String text) {
    if (!text.contains(_any)) return text;
    var out = '';
    var i = 0;
    while (i < text.length) {
      final c = text[i];
      if (!_dashes.contains(c)) {
        out += c;
        i++;
        continue;
      }
      var l = i - 1;
      while (l >= 0 && ktIsWhitespace(text.codeUnitAt(l))) {
        l--;
      }
      var r = i + 1;
      while (r < text.length && ktIsWhitespace(text.codeUnitAt(r))) {
        r++;
      }
      // A dash at either end of the line separates nothing.
      final parts = l >= 0 && r < text.length && !_dashes.contains(text[l]) && !_dashes.contains(text[r]);
      final separator = parts ? _separator(c, text.codeUnitAt(l), text.codeUnitAt(r), l < i - 1, r > i + 1) : null;
      if (separator == null) {
        out += c;
        i++;
        continue;
      }
      // The spaces around the dash go with it.
      while (out.isNotEmpty && ktIsWhitespace(out.codeUnitAt(out.length - 1))) {
        out = out.substring(0, out.length - 1);
      }
      out += separator;
      i = r;
    }
    return out;
  }

  static String? _separator(String c, int l, int r, bool spacedLeft, bool spacedRight) {
    final left = _scriptOf(l);
    final right = _scriptOf(r);
    if (spacedLeft && spacedRight) return ' - ';
    // Unspaced or spaced on one side, 一 is "one" ("一首", "推荐 一首歌", "Beyond一首歌").
    if (c == '\u4E00') return null;
    if (spacedLeft || spacedRight) return ' - ';
    if (c == '\u30FC' && _isKana(l)) return null;
    if (left != right && left != _Script.other && right != _Script.other) return ' - ';
    if (left == _Script.latin && right == _Script.latin) return '-';
    return c == '\u30FC' && left == _Script.hanKana ? '-' : null;
  }

  static bool _isKana(int c) =>
      (c >= 0x3041 && c <= 0x309F) || (c >= 0x30A1 && c <= 0x30FF) || (c >= 0xFF66 && c <= 0xFF9F);

  static _Script _scriptOf(int c) {
    if ((c >= 0x61 && c <= 0x7A) ||
        (c >= 0x41 && c <= 0x5A) ||
        (c >= 0x30 && c <= 0x39) ||
        (c >= 0xC0 && c <= 0x24F)) {
      return _Script.latin;
    }
    if (_isKana(c) ||
        (c >= 0x4E00 && c <= 0x9FFF) ||
        (c >= 0x3400 && c <= 0x4DBF) ||
        (c >= 0xF900 && c <= 0xFAFF)) {
      return _Script.hanKana;
    }
    if ((c >= 0xAC00 && c <= 0xD7AF) || (c >= 0x1100 && c <= 0x11FF) || (c >= 0x3130 && c <= 0x318F)) {
      return _Script.hangul;
    }
    return _Script.other;
  }
}

/// Han and kana count as one script here, as Japanese writes them together.
enum _Script { latin, hanKana, hangul, other }
