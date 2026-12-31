/// A chart's places read as part of its songs' names ("1 Paper Moonrise",
/// "2踊る影法師"; YOI-226). A number alone says nothing ("7 rings"), so it is a
/// place only where a column counts up: three of its rows or more begin with
/// consecutive numbers, from top to bottom. The Dart port of :shared's OcrRanks.kt.
library;

import 'dart:math' as math;

import '../../openin/kotlin_text.dart';
import 'image_text.dart';
import 'song_candidates.dart' show ImageNoise;

/// A chart's rows: which of its [lines] hold their titles, and who sings each when it says so on a line of its own.
final class OcrChart {
  const OcrChart(this.lines, this.rows);

  final List<OcrLine> lines;
  final Map<int, int?> rows;
}

/// A row's number, and where its name begins (null: the number stands alone).
typedef _Place = ({int number, int? nameAt});

abstract final class OcrRanks {
  /// So many rows count up before their numbers are places.
  static const _rows = 3;

  /// So many rows part title and artist with a bar before another's 1 is one, too.
  static const _barred = 2;
  static final _bars = RegExp('[|｜]');

  /// A bar read as a 1: a word begins right behind it, and it goes with nothing before it ("白い昼1Grey Heron").
  static final _barAsOne = ktRegExp(
    r'(?:(?<=\s)|(?<=[\u3041-\u30FF\u3400-\u9FFF\uAC00-\uD7AF]))1(?=[A-Z\u3041-\u30FF\u3400-\u9FFF\uAC00-\uD7AF])',
  );

  /// "1 …", "1…", "01. …", "#1 …", "1位 …"; not "1:02", "1.5万", "1st".
  static final _place = ktRegExp(
    r'(?i)^\s*(?:#|＃|No\.?\s?)?([0-9０-９]{1,3})(?:\s*[.．、)）](?![0-9０-９])|[位위](?=\s|$))?\s*',
  );
  static final _notAName = ktRegExp(r'(?i)^(?:[0-9０-９:：,，%/\-]|\.\d|(?:st|nd|rd|th)\b)');

  /// [lines] without their places; the same lines, in the same order.
  static List<OcrLine> dropped(List<OcrLine> lines) => chart(lines).lines;

  /// [dropped], and the rows the places stood at.
  static OcrChart chart(List<OcrLine> lines) {
    final cut = <int, int>{};
    final rows = <int, int?>{};
    final barred = <int, String>{};
    final taken = <int>{};
    for (var first = 0; first < lines.length; first++) {
      if (taken.contains(first)) continue;
      final start = _placeOf(lines[first].text);
      if (start == null) continue;
      final run = [(first, start)];
      while (true) {
        final (at, place) = run.last;
        final next = _next(lines, first, at, place.number + 1);
        if (next == null) break;
        run.add(next);
      }
      if (run.length < _rows) continue;
      for (final (i, place) in run) {
        taken.add(i);
        if (place.nameAt != null) cut[i] = place.nameAt!;
      }
      for (final (n, (i, place)) in run.indexed) {
        final row = _rowOf(
          lines,
          i,
          place,
          above: n > 0 ? run[n - 1].$1 : null,
          below: n + 1 < run.length ? run[n + 1].$1 : null,
        );
        if (row != null) rows[row.$1] = row.$2;
      }
      final names = [
        for (final (i, place) in run)
          if (place.nameAt != null) (i, lines[i].text.substring(place.nameAt!)),
      ];
      if (names.where((n) => n.$2.contains(_bars)).length >= _barred) {
        for (final (i, text) in names) {
          if (!text.contains(_bars) && _barAsOne.hasMatch(text)) barred[i] = text.replaceFirst(_barAsOne, ' | ');
        }
      }
    }
    if (cut.isEmpty) return OcrChart(lines, rows);
    return OcrChart([
      for (final (i, line) in lines.indexed)
        cut[i] == null ? line : line.withText(barred[i] ?? line.text.substring(cut[i]!)),
    ], rows);
  }

  /// The title's line of the row whose place is on line [at], and its
  /// artist's, if one stands under the title: beside a place that stands
  /// alone, or behind one on the same line.
  static (int, int?)? _rowOf(List<OcrLine> lines, int at, _Place place, {required int? above, required int? below}) {
    final here = lines[at];
    final from = above != null ? (lines[above].centerY + here.centerY) / 2 : here.top - here.height * 1.5;
    final double height;
    if (below != null) {
      height = lines[below].centerY - here.centerY;
    } else if (above != null) {
      height = here.centerY - lines[above].centerY;
    } else {
      return null;
    }
    int? title;
    if (place.nameAt != null) {
      title = at;
    } else {
      for (final (i, l) in lines.indexed) {
        if (i == at || l.centerY < from || l.left < here.right || l.centerY >= here.centerY + height * .6) continue;
        final best = title == null ? null : lines[title];
        if (best == null || l.top < best.top || l.top == best.top && l.left < best.left) title = i;
      }
    }
    if (title == null) return null;
    final big = lines[title];
    int? artist;
    for (final (i, l) in lines.indexed) {
      if (i != title &&
          i != at &&
          l.top >= big.centerY &&
          l.centerY < here.centerY + height * .8 &&
          l.left <= big.left + big.height * 3 &&
          l.right > big.left &&
          l.height <= big.height * 1.05 &&
          !ImageNoise.isNoise(l.text) &&
          (artist == null || l.top < lines[artist].top)) {
        artist = i;
      }
    }
    return (title, artist);
  }

  /// The row under [above] in [first]'s column that is in place [number].
  static (int, _Place)? _next(List<OcrLine> lines, int first, int above, int number) {
    final below = [
      for (var i = above + 1; i < lines.length; i++)
        if (lines[i].top > lines[above].centerY && _inColumn(lines[first], lines[i])) i,
    ];
    for (final i in below) {
      final place = _placeOf(lines[i].text);
      if (place?.number == number) return (i, place!);
    }
    // "37 rings": third, "7 rings". Only where the next place comes after it.
    final digits = '$number';
    final after = below.indexWhere((i) => _placeOf(lines[i].text)?.number == number + 1);
    for (final i in below.take(math.max(after, 0))) {
      final text = ktTrim(lines[i].text);
      if (text.startsWith(digits) && text.length > digits.length && isDigitUnit(text.codeUnitAt(digits.length))) {
        return (i, (number: number, nameAt: lines[i].text.indexOf(digits) + digits.length));
      }
    }
    return null;
  }

  static bool _inColumn(OcrLine a, OcrLine b) => (a.left - b.left).abs() <= math.max(a.height, b.height);

  static _Place? _placeOf(String text) {
    final m = _place.firstMatch(text);
    if (m == null) return null;
    var number = 0;
    for (final c in m[1]!.codeUnits) {
      number = number * 10 + (c >= 0xFF10 ? c - 0xFF10 : c - 0x30);
    }
    if (m.end == text.length) return (number: number, nameAt: null);
    final name = text.substring(m.end);
    // "3 7 rings" is a place and a name; "1:02" and "128 000" are neither.
    final apart = ktIsWhitespace(m[0]!.codeUnitAt(m[0]!.length - 1));
    if (!apart && _notAName.hasMatch(name) || !ktHasLetterOrDigit(name)) return null;
    return (number: number, nameAt: m.end);
  }
}
