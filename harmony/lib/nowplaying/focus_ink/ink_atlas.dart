// The lyrics' glyphs as the line pass reads them (Android FocusInkAtlas.kt), rebuilt off the hot path when the lines
// on screen move past what it holds: every few lines, never every frame.
//
// Two opaque textures with three masks each: R the glyphs, G blurred by 1.6 dp, B by 5 dp, so one read gives all
// three. One has every line on screen in the rest style, the other the current line's neighbours in the current
// style. A slot is the line's block padded by InkParams.pad on every side, at the display's px per dp (1:1 at rest).
//
// The two renders of a line are cross-faded while it becomes the current one, so they are drawn to match: the same
// rows and baselines, and each grapheme in the middle of a cell as wide as its two styles' mean. The change of weight
// happens in place. (Android lines up the graphemes' left edges instead; Skia puts half a letter's spacing on each
// side of it, which centres it. They differ by under half a dp.)
import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';

import '../../theme/theme.dart';
import 'ink_images.dart';
import 'ink_uniforms.dart';

/// One lyric line for the atlas: its rows as wrapped at the current line's size, and the block's height (dp).
class InkAtlasLine {
  const InkAtlasLine(this.rows, this.height);
  final List<String> rows;
  final double height;
}

/// The lyrics' two styles at one size: the wrap must measure with [current], which the atlas draws.
class InkLyricType {
  const InkLyricType(this.size, {this.fallback = const []});

  /// The current line's type size (dp, the font scale in it). The others are .875 of it.
  final double size;

  /// Families to try after the app's own, on a host that finds none for a script by itself.
  final List<String> fallback;

  TextStyle _with(TextStyle style) =>
      fallback.isEmpty ? style : style.copyWith(fontFamilyFallback: [...?style.fontFamilyFallback, ...fallback]);

  /// Rounded SemiBold, and Normal at the smaller size's optical cut.
  TextStyle get current => _with(gsf(size, weight: 600, round: 100));
  TextStyle get rest => _with(gsf(size * InkParams.restScale));

  @override
  bool operator ==(Object other) => other is InkLyricType && size == other.size && listEquals(fallback, other.fallback);

  @override
  int get hashCode => Object.hash(size, Object.hashAll(fallback));
}

/// A line's places in the two textures (px). [bold] is null where only the rest style is held.
typedef InkAtlasSlot = ({Rect regular, Rect? bold});

/// First and last line of a stretch, both in it.
typedef InkLineRange = ({int first, int last});

class InkAtlas {
  InkAtlas._(this._regular, this._bold, this._regularSlots, this._boldSlots);

  final InkImage _regular;
  final InkImage? _bold;
  final Map<int, Rect> _regularSlots;
  final Map<int, Rect> _boldSlots;

  ui.Image get regular => _regular.image;
  ui.Image? get bold => _bold?.image;

  InkAtlasSlot? slot(int index) {
    final regular = _regularSlots[index];
    return regular == null ? null : (regular: regular, bold: _boldSlots[index]);
  }

  /// Whether every line of both ranges is here (a column too tall for one texture stops early).
  bool holds(InkLineRange regular, InkLineRange bold) {
    bool all(Map<int, Rect> slots, InkLineRange r) {
      for (var i = r.first; i <= r.last; i++) {
        if (!slots.containsKey(i)) return false;
      }
      return true;
    }

    return all(_regularSlots, regular) && all(_boldSlots, bold);
  }

  void dispose() {
    _regular.dispose();
    _bold?.dispose();
  }
}

/// Scripts whose shaping joins or stacks letters (Hebrew, Arabic, Indic, Thai ...): drawn whole, never by grapheme.
bool inkJoinsLetters(String row) => row.codeUnits.any(
      (u) =>
          (u >= 0x0590 && u <= 0x08FF) ||
          (u >= 0x0900 && u <= 0x0DFF) ||
          (u >= 0x0E00 && u <= 0x0EFF) ||
          (u >= 0x1000 && u <= 0x109F) ||
          (u >= 0xFB1D && u <= 0xFDFF) ||
          (u >= 0xFE70 && u <= 0xFEFF),
    );

final RegExp _strong = RegExp(r'\p{L}', unicode: true);
final RegExp _rightToLeft = RegExp(r'[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]');

/// The way a row reads: its first letter's, as Android's text drawing decides it.
TextDirection inkRowDirection(String row) {
  final first = _strong.firstMatch(row)?.group(0);
  return first != null && _rightToLeft.hasMatch(first) ? TextDirection.rtl : TextDirection.ltr;
}

/// No ligatures or contextual forms where letters are placed one by one: a ligature would move one of them.
const List<FontFeature> _separate = [
  FontFeature.disable('liga'),
  FontFeature.disable('clig'),
  FontFeature.disable('dlig'),
  FontFeature.disable('calt'),
];

/// Builds the atlases of one song's lines at one type size, column width and display. Lines already drawn are kept,
/// so moving the window on costs only the new ones. Not for the frame: [build] works in short slices.
class InkAtlasBuilder {
  InkAtlasBuilder({
    required this.lines,
    required this.type,
    required this.width,
    required this.devicePixelRatio,
    required this.lightType,
  });

  final List<InkAtlasLine> lines;
  final InkLyricType type;

  /// The lyric column's width (dp).
  final double width;
  final double devicePixelRatio;

  /// The type is light on a dark paper. It only matters to emoji, whose shading must run the ink's way.
  final bool lightType;

  /// No texture is asked for past this height (px).
  static const int maxHeight = 8000;

  /// How long one slice of a build may hold the frame (us).
  static const int _slice = 3000;

  final Map<(int, bool), ui.Picture> _drawn = {};
  late final double _toMiddle = _middleOf(type.current);
  int _build = 0;
  bool _disposed = false;

  /// An atlas with [regular] at the rest style and [bold] at the current one, or null when a later call or [dispose]
  /// overtook this one. The caller owns it.
  Future<InkAtlas?> build({required InkLineRange regular, required InkLineRange bold}) async {
    final mine = ++_build;
    final spent = Stopwatch()..start();
    for (final (range, isBold) in [(regular, false), (bold, true)]) {
      for (var i = range.first; i <= range.last; i++) {
        _drawn[(i, isBold)] ??= _line(lines[i], isBold);
        if (spent.elapsedMicroseconds < _slice) continue;
        await Future<void>.delayed(Duration.zero);
        if (_disposed || mine != _build) return null;
        spent.reset();
      }
    }
    if (_disposed) return null;
    final (image, slots) = _column(regular, false)!;
    // (the two textures in two frames: each is several MB to draw)
    await Future<void>.delayed(const Duration(milliseconds: 16));
    if (_disposed || mine != _build) {
      image.dispose();
      return null;
    }
    final second = _column(bold, true);
    return InkAtlas._(image, second?.$1, slots, second?.$2 ?? const {});
  }

  void dispose() {
    _disposed = true;
    for (final picture in _drawn.values) {
      picture.dispose();
    }
    _drawn.clear();
  }

  double _scale(bool bold) => devicePixelRatio * (bold ? 1 : InkParams.restScale);

  (InkImage, Map<int, Rect>)? _column(InkLineRange range, bool bold) {
    if (bold && range.last < range.first) return null;
    final k = _scale(bold);
    const pad = InkParams.pad;
    final slotWidth = (width + 2 * pad) * k;
    final slots = <int, Rect>{};
    var top = 0;
    for (var i = range.first; i <= range.last; i++) {
      final height = (lines[i].height + 2 * pad) * k;
      if (top + height.ceil() + 2 > maxHeight && slots.isNotEmpty) break;
      slots[i] = Rect.fromLTWH(0, top.toDouble(), slotWidth, height);
      top += height.ceil() + 2;
    }
    final w = slotWidth.ceil() + 1;
    final h = math.max(1, top);
    // the letters once, then three times through a colour filter: whole columns, few passes
    final letters = inkShoot(w, h, (canvas) {
      for (final MapEntry(key: i, value: slot) in slots.entries) {
        canvas.save();
        canvas.translate(0, slot.top);
        canvas.drawPicture(_drawn[(i, bold)]!);
        canvas.restore();
      }
    });
    final image = inkShoot(w, h, (canvas) {
      canvas.drawColor(const Color(0xFF000000), BlendMode.src);
      for (final (channel, blur) in const [(0, 0.0), (1, 1.6), (2, 5.0)]) {
        final paint = Paint()
          ..blendMode = BlendMode.plus
          ..colorFilter = ColorFilter.matrix(_into(channel));
        if (blur > 0) {
          final sigma = blur * devicePixelRatio;
          paint.imageFilter = ui.ImageFilter.blur(sigmaX: sigma, sigmaY: sigma, tileMode: TileMode.decal);
        }
        canvas.drawImage(letters.image, Offset.zero, paint);
      }
    });
    letters.dispose();
    return (image, slots);
  }

  /// Puts a drawing's coverage into one channel. Plain type counts whole; a colour glyph counts by its shade, so a
  /// face keeps its eyes and mouth in one ink (darker parts get more of a dark ink, lighter parts more of a light one).
  List<double> _into(int channel) {
    final by = lightType ? .7 : -.7;
    final row = [.2126 * by, .7152 * by, .0722 * by, 0.0, lightType ? .3 * 255 : 255.0];
    const none = [0.0, 0.0, 0.0, 0.0, 0.0];
    return [for (var c = 0; c < 3; c++) ...(c == channel ? row : none), 0, 0, 0, 1, 0];
  }

  ui.Picture _line(InkAtlasLine line, bool bold) {
    final k = _scale(bold);
    final recorder = ui.PictureRecorder();
    final canvas = Canvas(recorder);
    final row = type.size * InkParams.lineHeight;
    for (var r = 0; r < line.rows.length; r++) {
      if (line.rows[r].isEmpty) continue;
      final paragraph = inkRowParagraph(line.rows[r], type, bold: bold, scale: k, colour: lightType ? const Color(0xFFFFFFFF) : const Color(0xFF000000));
      final baseline = (InkParams.pad + (r + .5) * row + type.size * .02 + _toMiddle) * k;
      canvas.drawParagraph(paragraph, Offset(InkParams.pad * k, baseline - paragraph.alphabeticBaseline));
      paragraph.dispose();
    }
    return recorder.endRecording();
  }

  /// From a row's middle down to its baseline (dp), by the current style's own ascent and descent: every row of both
  /// styles sits on it, whatever font a glyph falls back to.
  static double _middleOf(TextStyle style) {
    final paragraph = _paragraph([('x', 0)], style, 1, TextDirection.ltr);
    final line = paragraph.computeLineMetrics().first;
    final middle = (line.ascent - line.descent) / 2;
    paragraph.dispose();
    return middle;
  }
}

ui.Paragraph _paragraph(
  List<(String, double)> pieces,
  TextStyle style,
  double scale,
  TextDirection direction, {
  List<FontFeature>? features,
  Color colour = const Color(0xFF000000),
}) {
  final sized = style.copyWith(fontSize: style.fontSize! * scale, color: colour, fontFeatures: features);
  final builder = ui.ParagraphBuilder(ui.ParagraphStyle(textDirection: direction, textAlign: TextAlign.left, maxLines: 1));
  for (final (text, spacing) in pieces) {
    builder
      ..pushStyle(sized.copyWith(letterSpacing: spacing).getTextStyle())
      ..addText(text)
      ..pop();
  }
  final paragraph = builder.build()..layout(const ui.ParagraphConstraints(width: double.infinity));
  if (paragraph.maxIntrinsicWidth.isFinite) {
    paragraph.layout(ui.ParagraphConstraints(width: paragraph.maxIntrinsicWidth.ceilToDouble() + 1));
  }
  return paragraph;
}

/// Where each grapheme of a laid-out left-to-right row starts, and the row's end last.
List<(int, double)> _origins(ui.Paragraph paragraph, String row) {
  final out = <(int, double)>[];
  var at = 0;
  var end = 0.0;
  while (at < row.length) {
    final glyph = paragraph.getGlyphInfoAt(at);
    if (glyph == null || glyph.graphemeClusterCodeUnitRange.end <= at) break;
    out.add((at, glyph.graphemeClusterLayoutBounds.left));
    end = glyph.graphemeClusterLayoutBounds.right;
    at = glyph.graphemeClusterCodeUnitRange.end;
  }
  return out..add((row.length, end));
}

/// One row of a line, laid out at [scale] px per dp in its style. Each grapheme is centred in the mean of both styles'
/// cells, so the two renders of a row match; a row whose letters join, or that the two styles cut up differently, is whole.
ui.Paragraph inkRowParagraph(String row, InkLyricType type, {required bool bold, required double scale, Color colour = const Color(0xFF000000)}) {
  final mine = bold ? type.current : type.rest;
  // (the rest style's own size is .875 of the current one's; both columns are drawn at the current size x their scale)
  final own = scale * type.size / mine.fontSize!;
  if (inkJoinsLetters(row)) return _paragraph([(row, 0)], mine, own, inkRowDirection(row), colour: colour);
  List<(int, double)> placesOf(TextStyle style, List<FontFeature> features) {
    final p = _paragraph([(row, 0)], style, scale * type.size / style.fontSize!, TextDirection.ltr, features: features);
    final places = _origins(p, row);
    p.dispose();
    return places;
  }

  final a = placesOf(type.current, _separate);
  final b = placesOf(type.rest, _separate);
  // each piece is its own run, so the letters' own widths are the ones without kerning
  const alone = [..._separate, FontFeature.disable('kern')];
  final widths = placesOf(mine, alone);
  var same = a.length == b.length && a.length == widths.length && a.length > 1;
  for (var i = 0; same && i < a.length; i++) {
    same = a[i].$1 == b[i].$1 && a[i].$1 == widths[i].$1;
  }
  if (!same) return _paragraph([(row, 0)], mine, own, inkRowDirection(row), features: _separate, colour: colour);
  final pieces = <(String, double)>[];
  for (var i = 0; i + 1 < a.length; i++) {
    final wanted = ((a[i + 1].$2 - a[i].$2) + (b[i + 1].$2 - b[i].$2)) / 2;
    pieces.add((row.substring(a[i].$1, a[i + 1].$1), wanted - (widths[i + 1].$2 - widths[i].$2)));
  }
  return _paragraph(pieces, mine, own, TextDirection.ltr, features: alone, colour: colour);
}
