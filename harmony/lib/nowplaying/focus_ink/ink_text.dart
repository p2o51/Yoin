import 'dart:math' as math;

import 'package:flutter/painting.dart';

import 'ink_params.dart';

/// Lyric type and line layout: lines wrap at the CURRENT line's size and weight, so a line keeps the
/// same rows when it shrinks back to the rest size.

/// The current line's type size (sp); the rest keep 7:8 of it. Beside a cover the lyrics have only
/// the window's height: in a short window ([twoColumnHeightDp], NaN = one column) the type follows
/// it, and is back to its usual size by [focusShortWindowDp].
double focusActiveSize(double columnWidthDp, {bool portraitPhone = false, double twoColumnHeightDp = double.nan}) {
  final double usual;
  if (portraitPhone) {
    usual = 20.8;
  } else if (columnWidthDp < focusPhoneColumnDp) {
    usual = FocusInkParams.fsActive * focusPhoneTypeScale;
  } else {
    usual = FocusInkParams.fsActive;
  }
  if (twoColumnHeightDp.isNaN || twoColumnHeightDp >= focusShortWindowDp) return usual;
  final short = math.max(twoColumnHeightDp * _shortTypeShare, _shortTypeMin);
  final up = usual - (focusShortWindowDp - twoColumnHeightDp) * _shortTypeRise;
  return math.min(math.max(short, up), usual);
}

/// The song title's size over the lyrics of a short window, where it is set at [usualDp]: a touch
/// under [lyricDp], the line being sung, so the lyrics lead.
double focusShortTitleSize(double usualDp, double lyricDp, double windowHeightDp) {
  if (lyricDp.isNaN || windowHeightDp >= focusShortWindowDp) return usualDp;
  final up = usualDp - (focusShortWindowDp - windowHeightDp) * _shortTypeRise;
  return math.min(math.max(lyricDp * _shortTitleShare, up), usualDp);
}

/// The title's scale over a short window's lyrics, [share] of the way there. [usualDp] is its size
/// with the font scale applied.
double focusShortTitleScale(double usualDp, double lyricDp, double windowHeightDp, double share) =>
    1 + (focusShortTitleSize(usualDp, lyricDp, windowHeightDp) / usualDp - 1) * share.clamp(0.0, 1.0);

/// The height one line is really set at (dp), on whole device pixels: a line keeps the ratio of its
/// line height to its size ([heightRatio], Flutter's `TextStyle.height`) at any font scale.
double focusSetLineDp(double scaledFontSizeDp, double heightRatio, double density) =>
    (scaledFontSizeDp * density * heightRatio).ceilToDouble() / density;

const double _shortTitleShare = 0.95;

/// Below this height a two-column window's lyrics are set smaller.
const double focusShortWindowDp = 480;
const double _shortTypeShare = 0.05;
const double _shortTypeMin = 17;
const double _shortTypeRise = 0.09;

/// Narrower lyric columns than this are a phone's.
const double focusPhoneColumnDp = 420;

/// A phone column's type scale.
const double focusPhoneTypeScale = 0.875;

/// Width of a text in dp at the current line's size and weight.
typedef FocusTextMeasure = double Function(String text);

/// One lyric block's size at the CURRENT line's type size.
class FocusLineMetric {
  const FocusLineMetric(this.heightDp, this.widthDp);

  final double heightDp;
  final double widthDp;

  @override
  bool operator ==(Object other) => other is FocusLineMetric && heightDp == other.heightDp && widthDp == other.widthDp;

  @override
  int get hashCode => Object.hash(heightDp, widthDp);

  @override
  String toString() => 'FocusLineMetric($heightDp, $widthDp)';
}

/// One lyric line laid out: its rows and its block size at the current size.
class FocusLineLayout {
  const FocusLineLayout(this.rows, this.metric);

  final List<String> rows;
  final FocusLineMetric metric;
}

/// The atlas draws each letter on its own origin: no ligatures or contextual forms, except in the
/// scripts whose letters join ([focusJoinsLetters]).
const List<FontFeature> _separateLetters = [
  FontFeature.disable('liga'),
  FontFeature.disable('clig'),
  FontFeature.disable('dlig'),
  FontFeature.disable('calt'),
];

/// The font features for drawing or measuring [text].
List<FontFeature>? focusAtlasFeatures(String text) => focusJoinsLetters(text) ? null : _separateLetters;

/// Scripts whose shaping joins letters (Arabic, Hebrew, Indic, Thai): drawn whole, not per grapheme.
bool focusJoinsLetters(String text) => text.codeUnits.any(
  (u) =>
      (u >= 0x0590 && u <= 0x0EFF) ||
      (u >= 0x1000 && u <= 0x109F) ||
      (u >= 0xFB1D && u <= 0xFDFF) ||
      (u >= 0xFE70 && u <= 0xFEFF),
);

/// [FocusTextMeasure] with Flutter's own shaping. [style] is the current line's, its size already
/// with the font scale; the widths are kept, since a wrap asks for the same pieces again.
class FocusTextPainterMeasure {
  FocusTextPainterMeasure(this.style, {this.direction = TextDirection.ltr});

  final TextStyle style;
  final TextDirection direction;
  final Map<String, double> _widths = {};

  double call(String text) => _widths.putIfAbsent(text, () {
    final painter = TextPainter(
      text: TextSpan(
        text: text,
        style: style.copyWith(fontFeatures: focusAtlasFeatures(text)),
      ),
      textDirection: direction,
      maxLines: 1,
    )..layout();
    final width = painter.width;
    painter.dispose();
    return width;
  });
}

/// Whether [artist] needs a second line in [width] and fits on two; false on one line, or too long
/// for two.
bool focusArtistSecondLine(
  String artist,
  TextStyle style,
  double width, {
  TextDirection direction = TextDirection.ltr,
}) {
  final painter = TextPainter(
    text: TextSpan(text: artist, style: style),
    textDirection: direction,
  )..layout(maxWidth: math.max(width, 1));
  final lines = painter.computeLineMetrics().length;
  painter.dispose();
  return lines == 2;
}

/// The wider of the title and the artist, each on one line; both and the [gap] where they stand
/// [beside] each other.
double focusTitleInk(
  double titleWidth,
  double artistWidth, {
  double titleScale = 1,
  bool beside = false,
  double gap = 0,
}) {
  final title = titleWidth * titleScale;
  return beside ? title + artistWidth + gap : math.max(title, artistWidth);
}

/// Greedy wrap: words where the text has spaces, else characters. A single word wider than the
/// column is broken into characters too; between CJK characters a row neither starts with closing
/// punctuation nor ends on an opening mark, and a Latin word among them stays whole; and a short last
/// row is evened out with the rows before it.
List<String> focusWrap(String text, double maxWidthDp, FocusTextMeasure measure) {
  final hasSpace = text.contains(_space);
  List<String> pieces(String word) => [
    for (final u in _cjkUnits(word))
      if (measure(u) > maxWidthDp) ..._codePoints(u) else u,
  ];
  final tokens = hasSpace ? _splitKeepingSpaces(text) : pieces(text);
  final rows = <String>[];
  var cur = '';
  void push(String t) {
    final tr = cur + t;
    if (measure(tr.trim()) > maxWidthDp && cur.trim().isNotEmpty) {
      rows.add(cur.trim());
      cur = t.trimLeft();
    } else {
      cur = tr;
    }
  }

  for (final w in tokens) {
    if (hasSpace && w.trim().isNotEmpty && measure(w) > maxWidthDp) {
      pieces(w).forEach(push);
    } else {
      push(w);
    }
  }
  rows.add(cur.trim());
  // A short word (or a character or two) stranded on the last row: break the lines again, evenly, over
  // the same number of rows.
  if (rows.length >= 2 && !rows.last.contains(_space) && measure(rows.last) < maxWidthDp * .35) {
    // only the rows broken at a space or between CJK characters: a break inside a word stays
    final end = text.trimRight();
    var from = rows.length - 1;
    var tail = rows.last;
    while (from > 0) {
      final before = rows[from - 1];
      if (end.endsWith('$before $tail')) {
        tail = '$before $tail';
      } else if (end.endsWith(before + tail) &&
          before.isNotEmpty &&
          tail.isNotEmpty &&
          (_isCjk(before.codeUnitAt(before.length - 1)) || _isCjk(tail.codeUnitAt(0)))) {
        tail = before + tail;
      } else {
        break;
      }
      from--;
    }
    if (from < rows.length - 1) {
      final even = _evenRows(tail, rows.length - from, maxWidthDp, measure);
      for (var i = 0; i < even.length; i++) {
        rows[from + i] = even[i];
      }
    }
  }
  return rows;
}

final RegExp _space = RegExp(r'\s');

/// Han, kana and their full-width punctuation: a row may break beside one. (Hangul breaks at its
/// spaces.) By UTF-16 unit, as the Kotlin reads its script.
bool _isCjk(int c) {
  bool within(int a, int b) => c >= a && c <= b;
  return within(0x4E00, 0x9FFF) ||
      within(0x3000, 0x303F) ||
      within(0x3041, 0x3096) ||
      within(0x309D, 0x309F) ||
      within(0x30A1, 0x30FA) ||
      within(0x30FC, 0x30FF) ||
      within(0xFF00, 0xFFEF) ||
      within(0xD800, 0xDFFF) ||
      within(0x3400, 0x4DBF) ||
      within(0x31F0, 0x31FF) ||
      within(0x32D0, 0x32FE) ||
      within(0x3300, 0x3357) ||
      within(0x2E80, 0x2FD5) ||
      within(0xF900, 0xFAD9);
}

/// No row starts with these: closing marks, and in Japanese the small kana and the long-vowel mark.
const String _noRowStart = '、。，．！？；：）」』】》〉〕］｝”’…‥・ー々ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ,.!?;:)]}%~～';

/// No row ends on these.
const String _noRowEnd = '（「『【《〈〔［｛“‘([{';

/// A row may end here as a phrase does.
const String _phraseEnd = '、。，．！？；：）」』】》…,.!?;:';

/// [word] at the places a row may break in it: beside CJK characters, their punctuation kept to them.
List<String> _cjkUnits(String word) {
  if (!word.codeUnits.any(_isCjk)) return word.isEmpty ? const [] : [word];
  final out = <String>[];
  for (final c in _codePoints(word)) {
    final last = out.isEmpty ? null : out.last;
    final joins =
        last != null &&
        (_noRowStart.contains(c[0]) ||
            _noRowEnd.contains(last[last.length - 1]) ||
            (!_isCjk(c.codeUnitAt(0)) && !_isCjk(last.codeUnitAt(last.length - 1))));
    if (joins) {
      out[out.length - 1] = last + c;
    } else {
      out.add(c);
    }
  }
  return out;
}

/// How much a break inside a CJK phrase costs, as a share of the column.
const double _innerBreak = 0.2;

/// [text] over exactly [count] rows, none wider than [maxWidthDp], as even as they go (the least sum
/// of squared widths). Empty where it can't be done.
List<String> _evenRows(String text, int count, double maxWidthDp, FocusTextMeasure measure) {
  // each unit with the offset it starts at; a row is the text between two of them, trimmed
  final starts = <int>[];
  var at = 0;
  for (final word in _splitKeepingSpaces(text)) {
    if (word.trim().isNotEmpty) {
      var o = at;
      for (final u in _cjkUnits(word)) {
        starts.add(o);
        o += u.length;
      }
    }
    at += word.length;
  }
  final n = starts.length;
  if (n == 0) return const [];
  String row(int i, int j) => text.substring(starts[i], j < n ? starts[j] : text.length).trim();
  final inner = math.pow(_innerBreak * maxWidthDp, 2).toDouble();
  double cost(int i, int j) {
    final w = measure(row(i, j));
    if (w > maxWidthDp) return double.infinity;
    final before = j < n ? text[starts[j] - 1] : ' ';
    return w * w + (before.trim().isEmpty || _phraseEnd.contains(before) ? 0 : inner);
  }

  final costs = [
    for (var i = 0; i < n; i++) [for (var j = 0; j <= n; j++) j <= i ? double.infinity : cost(i, j)],
  ];
  // best[r][j]: the first j units over r rows; cut[r][j]: where the last of them starts
  final best = [for (var r = 0; r <= count; r++) List.filled(n + 1, double.infinity)];
  final cut = [for (var r = 0; r <= count; r++) List.filled(n + 1, 0)];
  best[0][0] = 0;
  for (var r = 1; r <= count; r++) {
    for (var j = r; j <= n; j++) {
      for (var i = r - 1; i < j; i++) {
        final c = best[r - 1][i] + costs[i][j];
        if (c < best[r][j]) {
          best[r][j] = c;
          cut[r][j] = i;
        }
      }
    }
  }
  if (best[count][n].isInfinite) return const [];
  final out = <String>[];
  var j = n;
  for (var r = count; r >= 1; r--) {
    final i = cut[r][j];
    out.add(row(i, j));
    j = i;
  }
  return out.reversed.toList();
}

List<String> _codePoints(String s) => [for (final r in s.runes) String.fromCharCode(r)];

/// Words and the runs of space between them, in order.
List<String> _splitKeepingSpaces(String s) => [for (final m in RegExp(r'\s+|\S+').allMatches(s)) m[0]!];

/// Lays out every line: rows at [maxWidthDp], block height rows x [activeSizeDp] x line height.
List<FocusLineLayout> focusLayoutLines(
  List<String> texts,
  double maxWidthDp,
  double activeSizeDp,
  FocusTextMeasure measure,
) {
  final lh = activeSizeDp * FocusInkParams.lineHeight;
  FocusLineLayout layout(String text) {
    final rows = focusWrap(text, maxWidthDp, measure);
    return FocusLineLayout(rows, FocusLineMetric(rows.length * lh, rows.map(measure).reduce(math.max)));
  }

  return [for (final t in texts) layout(t)];
}
