/// Where the words are on the picture (YOI-226; Android
/// ui/inbox/image/InboxImageWords.kt). The recognizer's boxes are kept by the
/// line; a word's place in its line is worked out from how wide its letters are.
library;

import 'dart:math' as math;
import 'dart:ui' show Offset, Rect;

import 'package:flutter/foundation.dart';

import '../../data/inbox/image/image_song.dart';
import '../../data/inbox/image/image_text.dart';
import '../../data/inbox/image/word_tiles.dart';
import '../../data/openin/kotlin_text.dart';

/// Part of [line] ([start] until [end] in it).
typedef LineSpan = ({int line, int start, int end});

/// [rect] turned [tilt] degrees clockwise about its middle: the picture was taken at an angle.
typedef TiltedBox = ({Rect rect, double tilt});

/// A word that can be picked: tile [index], in the picture's own px, [corner] its corners' radius, [tilt] as in [TiltedBox].
@immutable
final class WordSpot {
  const WordSpot(this.index, this.text, this.box, this.corner, [this.tilt = 0]);

  final int index;
  final String text;
  final Rect box;
  final double corner;
  final double tilt;

  TiltedBox get tilted => (rect: box, tilt: tilt);
}

double _radians(double degrees) => degrees * math.pi / 180;

/// How wide the UTF-16 unit [c] is against a full-width one.
double _widthOf(int c) {
  if (ktIsWhitespace(c)) return c == 0x3000 ? 1 : .3;
  final s = String.fromCharCode(c);
  if ("iljtfrI.,:;'|!()[]".contains(s)) return .34;
  if ('mwMW@%'.contains(s)) return .84;
  if (c >= 0xDC00 && c <= 0xDFFF) return 0;
  if (c < 0x2E80) return s != s.toLowerCase() ? .66 : .54;
  if (c >= 0xFF61 && c <= 0xFFDC) return .5;
  return 1;
}

double _widthUntil(String text, int end) {
  var sum = 0.0;
  for (var i = 0; i < end; i++) {
    sum += _widthOf(text.codeUnitAt(i));
  }
  return sum;
}

/// Whether [line] runs down the picture.
bool _runsDown(OcrLine line) =>
    line.text.trim().length > 1 &&
    line.height > line.width * 1.8 &&
    line.text.codeUnits.any((c) => isLetterUnit(c) && _widthOf(c) == 1);

/// How far [line] leans, in degrees; 0 when it hardly does, and when it is not a line across the picture.
double tiltOf(OcrLine line) => line.angle.abs() >= 1 && line.angle.abs() <= 30 && !_runsDown(line) ? line.angle : 0;

/// How high the letters of [line] are: its box stands upright around it, and is higher when it leans.
double _lettersOf(OcrLine line) {
  final tilt = tiltOf(line);
  if (_runsDown(line)) return line.width.toDouble();
  if (tilt == 0) return line.height.toDouble();
  final sin = math.sin(_radians(tilt.abs()));
  final cos = math.cos(_radians(tilt));
  return ((line.height * cos - line.width * sin) / (cos * cos - sin * sin)).clamp(
    line.height * .2,
    line.height.toDouble(),
  );
}

Rect _boxOfLine(OcrLine line) =>
    Rect.fromLTRB(line.left.toDouble(), line.top.toDouble(), line.right.toDouble(), line.bottom.toDouble());

/// The box from [start] to [end] of [line] (the picture's px), to be turned by [tiltOf] it.
Rect boxOf(OcrLine line, int start, int end) {
  final text = line.text;
  final all = _widthUntil(text, text.length);
  if (all <= 0) return _boxOfLine(line);
  final from = _widthUntil(text, start.clamp(0, text.length)) / all;
  final to = _widthUntil(text, end.clamp(0, text.length)) / all;
  final tilt = tiltOf(line);
  if (tilt != 0) {
    final sin = math.sin(_radians(tilt));
    final cos = math.cos(_radians(tilt));
    final high = _lettersOf(line);
    final long = (line.width - high * sin.abs()) / cos;
    final along = ((from + to) / 2 - .5) * long;
    return Rect.fromCenter(
      center: Offset((line.left + line.right) / 2 + along * cos, (line.top + line.bottom) / 2 + along * sin),
      width: (to - from) * long,
      height: high,
    );
  }
  final box = _boxOfLine(line);
  return _runsDown(line)
      ? Rect.fromLTRB(box.left, box.top + line.height * from, box.right, box.top + line.height * to)
      : Rect.fromLTRB(box.left + line.width * from, box.top, box.left + line.width * to, box.bottom);
}

/// Where each line begins in the text (the lines, one after the other).
List<int> _starts(List<OcrLine> lines) {
  final at = <int>[];
  var sum = 0;
  for (final line in lines) {
    at.add(sum);
    sum += line.text.length + 1;
  }
  return at;
}

/// [tiles] on the picture, each with a little air, never into the next one's.
List<WordSpot> wordSpots(List<OcrLine> lines, List<WordTile> tiles) {
  final starts = _starts(lines);
  final boxes = [
    for (final t in tiles)
      t.line >= 0 && t.line < lines.length
          ? boxOf(lines[t.line], t.start - starts[t.line], t.end - starts[t.line])
          : null,
  ];
  final spots = <WordSpot>[];
  for (final (i, tile) in tiles.indexed) {
    final box = boxes[i];
    if (box == null) continue;
    final line = lines[tile.line];
    final down = _runsDown(line);
    final letter = _lettersOf(line);
    double gap(int other) {
      final next = other >= 0 && other < tiles.length && tiles[other].line == tile.line ? boxes[other] : null;
      if (next == null) return letter * .16;
      final apart = down
          ? math.max(next.top - box.bottom, box.top - next.bottom)
          : math.max(next.left - box.right, box.left - next.right);
      // Side by side they part by a hair, so each reads as one.
      return apart < letter * .06 ? -letter * .03 : math.min(apart / 2 - letter * .03, letter * .16);
    }

    final before = gap(i - 1);
    final after = gap(i + 1);
    final across = letter * .08;
    final spot = down
        ? Rect.fromLTRB(box.left - across, box.top - before, box.right + across, box.bottom + after)
        : Rect.fromLTRB(box.left - before, box.top - across, box.right + after, box.bottom + across);
    spots.add(WordSpot(tile.index, tile.text, spot, letter * .28, tiltOf(line)));
  }
  return spots;
}

/// The word under [at] (the picture's px), or the nearest within [reach].
WordSpot? wordAt(List<WordSpot> spots, Offset at, double reach) {
  WordSpot? nearest;
  var least = reach;
  for (final spot in spots) {
    final away = distanceTo(spot.tilted, at);
    if (nearest == null ? away <= least : away < least) {
      nearest = spot;
      least = away;
    }
  }
  return nearest;
}

/// How far [at] is from [box]; 0 inside it.
double distanceTo(TiltedBox box, Offset at) {
  final turned = -_radians(box.tilt);
  final from = at - box.rect.center;
  final dx = math.max((from.dx * math.cos(turned) - from.dy * math.sin(turned)).abs() - box.rect.width / 2, 0.0);
  final dy = math.max((from.dx * math.sin(turned) + from.dy * math.cos(turned)).abs() - box.rect.height / 2, 0.0);
  return Offset(dx, dy).distance;
}

String _plain(String text) => String.fromCharCodes(text.codeUnits.where(isLetterOrDigitUnit)).toLowerCase();

/// Where [name] is in [text] (from, until), marks, spaces and case aside.
(int, int)? _find(String text, String name) {
  final units = text.codeUnits;
  final at = [
    for (var i = 0; i < units.length; i++)
      if (isLetterOrDigitUnit(units[i])) i,
  ];
  // A letter at a time: lower case may be longer than what it is of ("İ").
  final read = at.map((i) {
    final low = String.fromCharCode(units[i]).toLowerCase();
    return low.length == 1 ? low : low.substring(0, 1);
  }).join();
  final want = _plain(name);
  if (want.isEmpty) return null;
  final i = read.indexOf(want);
  if (i < 0) return null;
  // What a title ends on is part of it ("…！").
  var last = at[i + want.length - 1];
  while (last + 1 < text.length && '!！?？…~～'.contains(text[last + 1])) {
    last++;
  }
  return (at[i], last + 1);
}

/// Between a title and its artist there is no more than this ("title - artist", "title" by artist).
const _betweenNames = 6;

/// Where a song's name is written: [title] (with [artist], when it stands
/// beside it) in the lines it was read from ([at]). A word between the two is
/// neither's: they are two places then. A title broken over lines has them
/// all; one the lines don't spell out as it was read, its whole lines. Named
/// at two places, it is marked at both.
List<LineSpan> nameSpans(List<OcrLine> lines, List<int> at, String title, String? artist) {
  final written = _writtenSpans(lines, at, title, artist);
  if (written.isNotEmpty) return written;
  return [
    for (final i in {...at})
      if (i >= 0 && i < lines.length) (line: i, start: 0, end: lines[i].text.length),
  ];
}

/// [nameSpans], only where the lines do spell it out.
List<LineSpan> _writtenSpans(List<OcrLine> lines, List<int> at, String title, String? artist) {
  final own = [
    for (final i in {...at})
      if (i >= 0 && i < lines.length) i,
  ];
  final broken = _brokenSpans(lines, [...own]..sort(), title);
  final whole = _plain(title);

  List<LineSpan> spansIn(int i) {
    final text = lines[i].text;
    final name = _find(text, title);
    if (name == null) {
      final part = _plain(text);
      return own.isNotEmpty && part.length > 1 && whole.contains(part)
          ? [(line: i, start: 0, end: text.length)]
          : const [];
    }
    final by = artist == null ? null : _find(text, artist);
    final (int, int)? between = switch (by) {
      null => null,
      (final from, _) when from >= name.$2 => (name.$2, from),
      (_, final to) when name.$1 >= to => (to, name.$1),
      _ => null,
    };
    final List<(int, int)> spans;
    if (by == null || between == null || between.$2 - between.$1 > _betweenNames) {
      spans = [name];
    } else if (!text.substring(between.$1, between.$2).codeUnits.any(isLetterOrDigitUnit)) {
      spans = [(math.min(name.$1, by.$1), math.max(name.$2, by.$2))];
    } else {
      spans = name.$1 <= by.$1 ? [name, by] : [by, name];
    }
    return [for (final (from, to) in spans) (line: i, start: from, end: to)];
  }

  final left = own.where((i) => broken.every((b) => b.line != i)).toList();
  final where = left.isNotEmpty
      ? left
      : own.isEmpty
      ? [for (var i = 0; i < lines.length; i++) i]
      : const <int>[];
  final written = where.map(spansIn).where((s) => s.isNotEmpty).toList();
  // Named once: a word that is also said elsewhere in the text is not the song's name there.
  if (own.isEmpty) return written.firstOrNull ?? const [];
  return stableSortedBy([...broken, for (final s in written) ...s], (s) => s.line);
}

/// [title] begun in one of the lines [own] and gone on with in the next ("…《また明日の駅" / "で》…").
List<LineSpan> _brokenSpans(List<OcrLine> lines, List<int> own, String title) {
  final spans = <LineSpan>[];
  for (var i = 0; i + 1 < own.length; i++) {
    final a = own[i], b = own[i + 1];
    if (b != a + 1 || _find(lines[a].text, title) != null || _find(lines[b].text, title) != null) continue;
    final first = lines[a].text;
    final name = _find('$first\n${lines[b].text}', title);
    if (name == null) continue;
    spans
      ..add((line: a, start: name.$1, end: first.length))
      ..add((line: b, start: 0, end: name.$2 - first.length - 1));
  }
  return spans;
}

/// Where a song's words stand on a picture that has it at [places]: as the
/// listener chose them, or as its name was read; at each of them, once.
List<LineSpan> spansOf(List<OcrLine> lines, List<ImagePlace> places) {
  final spans = <LineSpan>[];
  for (final (i, place) in places.indexed) {
    // Words typed, not on the picture anywhere: nothing to mark.
    var there = _chosenSpans(lines, place);
    if (there.isEmpty && !(i > 0 && place.lines.isEmpty)) {
      there = nameSpans(lines, place.lines, place.title, place.artist);
    }
    spans.addAll([
      for (final now in there)
        if (spans.every((s) => s.line != now.line || s.start >= now.end || s.end <= now.start)) now,
    ]);
  }
  return spans;
}

/// [spansOf] only where the picture spells the name out: what may stand for it as words.
List<LineSpan> ownSpans(List<OcrLine> lines, List<ImagePlace> places) {
  final place = places.firstOrNull;
  if (place == null) return const [];
  final chosen = _chosenSpans(lines, place);
  return chosen.isNotEmpty ? chosen : _writtenSpans(lines, place.lines, place.title, place.artist);
}

List<LineSpan> _chosenSpans(List<OcrLine> lines, ImagePlace place) => [
  for (final s in place.spans)
    if (s.line >= 0 && s.line < lines.length && s.end <= lines[s.line].text.length)
      (line: s.line, start: s.start, end: s.end),
];

/// The words [spans] are made of.
Set<int> tilesIn(List<OcrLine> lines, List<WordTile> tiles, List<LineSpan> spans) {
  final starts = _starts(lines);
  return {
    for (final tile in tiles)
      if (spans.any(
        (s) => s.line == tile.line && tile.start - starts[tile.line] < s.end && tile.end - starts[tile.line] > s.start,
      ))
        tile.index,
  };
}

/// The marker's stroke over [span]: past the letters on every side.
Rect markBox(OcrLine line, LineSpan span) {
  final box = boxOf(line, span.start, span.end);
  final letter = _lettersOf(line);
  final along = letter * .24, across = letter * .16;
  return _runsDown(line)
      ? Rect.fromLTRB(box.left - across, box.top - along, box.right + across, box.bottom + along)
      : Rect.fromLTRB(box.left - along, box.top - across, box.right + along, box.bottom + across);
}
