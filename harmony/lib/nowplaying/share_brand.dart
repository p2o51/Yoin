/// Yoin's brand on share images (Android ShareBrand.kt, YOI-246): the mark, the tide code (its anchor is the mark),
/// "Yoin" and "From Yoin", and where they stand: a Card's foot, a poster's, and the row on a Story's backdrop.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';

import '../data/tidecode/tide_code.dart';
import '../data/tidecode/tide_mark.dart';
import '../detail/album_hero_marks.dart' show parseSvgPathData;
import '../theme/theme.dart';
import '../theme/tokens.dart';
import 'nowplaying_strings.dart';

abstract final class ShareBrandMetrics {
  /// The mark's (and the code's) height: the foot row's.
  static const double footCode = 22;

  /// The code's height on a story's backdrop: larger than a card's, so a photo of a screen reads it from farther away.
  /// The mark alone keeps [footCode].
  static const double storyCode = 28;

  /// The code's width at [footCode]: the mark's box and the dots after it.
  static const double footCodeWidth = footCode * TideCode.v2Width / TideCode.height;
  static const double markGap = 6;

  /// The dot paper's blank around the code: about the distance between two of its dots.
  static const double codeClearing = 4;

  /// At least this between the brand and the sign (or "From Yoin").
  static const double signGap = 16;

  /// Between a poster foot's lines.
  static const double footLineGap = 10;

  /// Between a Story's card and the brand row under it.
  static const double storyBrandGap = 16;

  /// Between the Poster's song and a code that doesn't fit beside it.
  static const double posterCodeGap = 14;
}

/// How a layout's body is framed: the Card format, a card on a Story's backdrop, or a whole Story poster.
enum ShareFrame { card, storyCard, poster }

/// The share's code; [id] null: the mark alone. Nothing above an image: no code either.
class ShareTideCodeScope extends InheritedWidget {
  const ShareTideCodeScope({super.key, required this.id, required super.child});

  final int? id;

  static int? of(BuildContext context) => context.dependOnInheritedWidgetOfExactType<ShareTideCodeScope>()?.id;

  @override
  bool updateShouldNotify(ShareTideCodeScope old) => old.id != id;
}

final Path _glyph = parseSvgPathData(TideMark.path)..fillType = PathFillType.evenOdd;

/// The mark in a [side] square box at the canvas's origin, as the code's reader looks for it.
void _paintMark(Canvas canvas, double side, Color ink) {
  canvas
    ..save()
    ..scale(TideMark.scale(side))
    ..translate(-TideMark.originX, -TideMark.originY)
    ..drawPath(_glyph, Paint()..color = ink)
    ..restore();
}

/// The Yoin mark alone, exactly as a tide code of this height draws it.
class ShareMark extends StatelessWidget {
  const ShareMark({super.key, required this.ink});

  final Color ink;

  static const double _s = ShareBrandMetrics.footCode / TideCode.height;

  @override
  Widget build(BuildContext context) => SizedBox(
    key: const ValueKey('share-mark'),
    width: TideCode.markSize * _s,
    height: ShareBrandMetrics.footCode,
    child: CustomPaint(painter: _MarkPainter(ink)),
  );
}

class _MarkPainter extends CustomPainter {
  const _MarkPainter(this.ink);

  final Color ink;

  @override
  void paint(Canvas canvas, Size size) {
    final s = size.height / TideCode.height;
    canvas
      ..save()
      ..translate(0, TideCode.markTop * s);
    _paintMark(canvas, TideCode.markSize * s, ink);
    canvas.restore();
  }

  @override
  bool shouldRepaint(_MarkPainter old) => old.ink != ink;
}

/// The tide code for [id]: the mark, then its dots, [height] tall.
class ShareTideCode extends LeafRenderObjectWidget {
  const ShareTideCode({
    super.key = const ValueKey('share-tide-code'),
    required this.id,
    required this.ink,
    this.height = ShareBrandMetrics.footCode,
  });

  final int id;
  final Color ink;
  final double height;

  @override
  RenderShareTideCode createRenderObject(BuildContext context) => RenderShareTideCode(id, ink, height);

  @override
  void updateRenderObject(BuildContext context, RenderShareTideCode renderObject) {
    renderObject
      ..id = id
      ..ink = ink
      ..height = height;
  }
}

class RenderShareTideCode extends RenderBox {
  RenderShareTideCode(this._id, this._ink, this._height) : _layout = TideCode.encode(_id);

  int _id;
  Color _ink;
  double _height;
  TideCodeLayout _layout;

  int get id => _id;
  set id(int value) {
    if (value == _id) return;
    _id = value;
    _layout = TideCode.encode(value);
    markNeedsLayout();
  }

  Color get ink => _ink;
  set ink(Color value) {
    if (value == _ink) return;
    _ink = value;
    markNeedsPaint();
  }

  set height(double value) {
    if (value == _height) return;
    _height = value;
    markNeedsLayout();
  }

  Size get _size => Size(_height * _layout.width / _layout.height, _height);

  @override
  double computeMinIntrinsicWidth(double height) => _size.width;
  @override
  double computeMaxIntrinsicWidth(double height) => _size.width;
  @override
  double computeMinIntrinsicHeight(double width) => _height;
  @override
  double computeMaxIntrinsicHeight(double width) => _height;
  @override
  Size computeDryLayout(BoxConstraints constraints) => constraints.constrain(_size);
  @override
  void performLayout() => size = constraints.constrain(_size);

  @override
  void paint(PaintingContext context, Offset offset) {
    final canvas = context.canvas;
    final s = _height / _layout.height;
    canvas
      ..save()
      ..translate(offset.dx, offset.dy);
    if (_layout.mark case final mark?) {
      canvas
        ..save()
        ..translate(mark.x * s, mark.y * s);
      _paintMark(canvas, mark.size * s, _ink);
      canvas.restore();
    }
    final paint = Paint()..color = _ink;
    for (final dot in _layout.dots) {
      canvas.drawCircle(Offset(dot.x * s, dot.y * s), dot.diameter / 2 * s, paint);
    }
    canvas.restore();
  }
}

/// The code, [codeHeight] tall, when the image has one ([ShareTideCodeScope]), else the mark.
class ShareCodeOrMark extends StatelessWidget {
  const ShareCodeOrMark({super.key, required this.ink, this.codeHeight = ShareBrandMetrics.footCode});

  final Color ink;
  final double codeHeight;

  @override
  Widget build(BuildContext context) {
    final id = ShareTideCodeScope.of(context);
    return id == null ? ShareMark(ink: ink) : ShareTideCode(id: id, ink: ink, height: codeHeight);
  }
}

/// The code alone, or the mark and "Yoin" in the rounded cut.
class ShareBrand extends StatelessWidget {
  const ShareBrand({super.key, required this.ink});

  final Color ink;

  @override
  Widget build(BuildContext context) {
    final code = ShareCodeOrMark(ink: ink);
    if (ShareTideCodeScope.of(context) != null) return code;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        code,
        const SizedBox(width: ShareBrandMetrics.markGap),
        Text(
          NowPlayingStrings.of(context).shareBrand,
          key: const ValueKey('share-wordmark'),
          style: _wordmark(Theme.of(context).textTheme.labelLarge!).copyWith(color: ink),
        ),
      ],
    );
  }
}

TextStyle _cut(TextStyle style, int weight, {double round = 0}) => style.merge(
  gsf(
    style.fontSize ?? 14,
    weight: weight,
    height: style.height,
    letterSpacing: style.letterSpacing ?? TypeTokens.letterSpacing,
    round: round,
  ),
);

TextStyle _wordmark(TextStyle style) => _cut(style, 600, round: 100);

/// "From Yoin" / 「来自 Yoin」: the words regular, "Yoin" as the wordmark.
class ShareFromBrand extends StatelessWidget {
  const ShareFromBrand({super.key, required this.ink});

  final Color ink;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final brand = strings.shareBrand;
    final words = strings.shareBrandFrom(brand);
    final at = words.indexOf(brand);
    final label = Theme.of(context).textTheme.labelLarge!;
    return Text.rich(
      TextSpan(
        style: _cut(label, 400).copyWith(color: ink),
        children: [
          TextSpan(text: words.substring(0, at)),
          TextSpan(
            text: brand,
            style: _wordmark(label).copyWith(color: ink),
          ),
          TextSpan(text: words.substring(at + brand.length)),
        ],
      ),
      key: const ValueKey('share-from-brand'),
    );
  }
}

/// The row under a Story's card, on the backdrop: the code (or the mark) at the start, "From Yoin" at the end; as tall
/// with a code as without.
class StoryBrandRow extends StatelessWidget {
  const StoryBrandRow({super.key = const ValueKey('story-brand-row'), required this.ink});

  final Color ink;

  @override
  Widget build(BuildContext context) => ConstrainedBox(
    constraints: const BoxConstraints(minHeight: ShareBrandMetrics.storyCode),
    child: Row(
      children: [
        ShareCodeOrMark(ink: ink, codeHeight: ShareBrandMetrics.storyCode),
        const SizedBox(width: ShareBrandMetrics.signGap),
        const Spacer(),
        ShareFromBrand(ink: ink),
      ],
    ),
  );
}

/// An image's foot: a Card's the brand, then at the end who wrote the words ([sign]: "由 Gemini 整理", "写于 …"); a card
/// on a Story's backdrop the sign alone ([StoryBrandRow] has the brand); a poster's [_PosterFoot].
class ShareFoot extends StatelessWidget {
  const ShareFoot({super.key, required this.ink, required this.frame, this.sign});

  final Color ink;
  final ShareFrame frame;
  final Widget? sign;

  @override
  Widget build(BuildContext context) {
    final sign = this.sign;
    return switch (frame) {
      ShareFrame.card => Row(
        children: [
          ShareBrand(ink: ink),
          if (sign == null)
            const Spacer()
          else ...[
            // The sign keeps its distance from the brand and wraps (right-aligned) rather than ever being cut.
            const SizedBox(width: ShareBrandMetrics.signGap),
            Expanded(
              child: Align(alignment: AlignmentDirectional.centerEnd, child: sign),
            ),
          ],
        ],
      ),
      ShareFrame.storyCard =>
        sign == null
            ? const SizedBox.shrink()
            : Align(alignment: AlignmentDirectional.centerEnd, heightFactor: 1, child: sign),
      ShareFrame.poster => _PosterFoot(
        code: ShareTideCodeScope.of(context) != null
            ? ShareCodeOrMark(ink: ink)
            // Nothing moves when a code prints: without one the mark keeps its width.
            : SizedBox(
                width: ShareBrandMetrics.footCodeWidth,
                child: Align(
                  alignment: Alignment.centerLeft,
                  heightFactor: 1,
                  child: ShareMark(ink: ink),
                ),
              ),
        brand: ShareFromBrand(ink: ink),
        sign: sign,
      ),
    };
  }
}

enum _FootSlot { code, brand, sign }

/// A poster story's foot (the layout is the whole image, no backdrop): the code's place on the first line; the sign at
/// that line's end when it fits there on one line, else on the next, right-aligned after "From Yoin" when that fits
/// too, else on a line of its own.
class _PosterFoot extends SlottedMultiChildRenderObjectWidget<_FootSlot, RenderBox> {
  const _PosterFoot({required this.code, required this.brand, this.sign});

  final Widget code;
  final Widget brand;
  final Widget? sign;

  @override
  Iterable<_FootSlot> get slots => _FootSlot.values;

  @override
  Widget? childForSlot(_FootSlot slot) => switch (slot) {
    _FootSlot.code => code,
    _FootSlot.brand => brand,
    _FootSlot.sign => sign,
  };

  @override
  _RenderPosterFoot createRenderObject(BuildContext context) => _RenderPosterFoot();
}

/// Paints its slots where their parent data puts them; an image is never touched.
abstract class _RenderSlots<S> extends RenderBox with SlottedContainerRenderObjectMixin<S, RenderBox> {
  void place(RenderBox child, double x, double y) => (child.parentData! as BoxParentData).offset = Offset(x, y);

  @override
  void paint(PaintingContext context, Offset offset) {
    for (final child in children) {
      context.paintChild(child, offset + (child.parentData! as BoxParentData).offset);
    }
  }
}

class _RenderPosterFoot extends _RenderSlots<_FootSlot> {
  @override
  void performLayout() {
    final width = constraints.maxWidth;
    final loose = BoxConstraints(maxWidth: width);
    final code = childForSlot(_FootSlot.code)!..layout(loose, parentUsesSize: true);
    final brand = childForSlot(_FootSlot.brand)!..layout(loose, parentUsesSize: true);
    final sign = childForSlot(_FootSlot.sign);
    const gap = ShareBrandMetrics.signGap;
    const lineGap = ShareBrandMetrics.footLineGap;
    final besideRoom = width - code.size.width - gap;
    final brandRoom = width - brand.size.width - gap;
    final wanted = sign?.getMaxIntrinsicWidth(double.infinity) ?? 0;
    final beside = sign != null && wanted <= besideRoom;
    final withBrand = sign != null && !beside && wanted <= brandRoom;
    sign?.layout(
      BoxConstraints(maxWidth: math.max(0, beside ? besideRoom : (withBrand ? brandRoom : width))),
      parentUsesSize: true,
    );
    final signSize = sign?.size ?? Size.zero;
    final first = math.max(code.size.height, beside ? signSize.height : 0.0);
    final second = math.max(brand.size.height, withBrand ? signSize.height : 0.0);
    final secondTop = first + lineGap;
    final below = secondTop + second + lineGap;
    place(code, 0, (first - code.size.height) / 2);
    place(brand, 0, secondTop + (second - brand.size.height) / 2);
    if (sign != null) {
      final top = beside
          ? (first - signSize.height) / 2
          : (withBrand ? secondTop + (second - signSize.height) / 2 : below);
      place(sign, width - signSize.width, top);
    }
    final height = sign != null && !beside && !withBrand ? below + signSize.height : secondTop + second;
    size = constraints.constrain(Size(width, height));
  }
}

/// The Poster's last row: [song], and the mark at its end. A code stands there too when the song's names fit beside it
/// whole, else under them.
class PosterSongRow extends StatelessWidget {
  const PosterSongRow({super.key, required this.ink, required this.song});

  final Color ink;
  final Widget song;

  @override
  Widget build(BuildContext context) => ShareTideCodeScope.of(context) == null
      ? Row(
          children: [
            Expanded(child: song),
            ShareMark(ink: ink),
          ],
        )
      : _SongAndCode(
          song: song,
          code: ShareCodeOrMark(ink: ink),
        );
}

enum _SongSlot { song, code }

class _SongAndCode extends SlottedMultiChildRenderObjectWidget<_SongSlot, RenderBox> {
  const _SongAndCode({required this.song, required this.code});

  final Widget song;
  final Widget code;

  @override
  Iterable<_SongSlot> get slots => _SongSlot.values;

  @override
  Widget? childForSlot(_SongSlot slot) => switch (slot) {
    _SongSlot.song => song,
    _SongSlot.code => code,
  };

  @override
  _RenderSongAndCode createRenderObject(BuildContext context) => _RenderSongAndCode();
}

class _RenderSongAndCode extends _RenderSlots<_SongSlot> {
  @override
  void performLayout() {
    final width = constraints.maxWidth;
    final song = childForSlot(_SongSlot.song)!;
    final code = childForSlot(_SongSlot.code)!..layout(BoxConstraints(maxWidth: width), parentUsesSize: true);
    final room = math.max(0.0, width - code.size.width - ShareBrandMetrics.signGap);
    final beside = song.getMaxIntrinsicWidth(double.infinity) <= room;
    song.layout(BoxConstraints(maxWidth: beside ? room : width), parentUsesSize: true);
    final double height;
    if (beside) {
      height = math.max(song.size.height, code.size.height);
      place(song, 0, (height - song.size.height) / 2);
      place(code, width - code.size.width, (height - code.size.height) / 2);
    } else {
      final top = song.size.height + ShareBrandMetrics.posterCodeGap;
      height = top + code.size.height;
      place(song, 0, 0);
      place(code, 0, top);
    }
    size = constraints.constrain(Size(width, height));
  }
}

/// The scrapbook's dot paper behind [child]: a 16 grid of 1.2 dots in [dot], blank where the image's code stands.
class ShareDotPaper extends SingleChildRenderObjectWidget {
  const ShareDotPaper({super.key, required this.dot, super.child});

  final Color dot;

  @override
  RenderShareDotPaper createRenderObject(BuildContext context) => RenderShareDotPaper(dot);

  @override
  void updateRenderObject(BuildContext context, RenderShareDotPaper renderObject) => renderObject.dot = dot;
}

class RenderShareDotPaper extends RenderProxyBox {
  RenderShareDotPaper(this._dot);

  static const double _step = 16;
  static const double _radius = 1.2;
  static const double _alpha = 0.7;

  Color _dot;
  set dot(Color value) {
    if (value == _dot) return;
    _dot = value;
    markNeedsPaint();
  }

  /// The blank round the code, in the paper's own coordinates; null without a code.
  Rect? get clearing {
    RenderShareTideCode? code;
    void look(RenderObject o) {
      if (code != null) return;
      if (o is RenderShareTideCode) {
        code = o;
      } else {
        o.visitChildren(look);
      }
    }

    visitChildren(look);
    final found = code;
    if (found == null) return null;
    final box = MatrixUtils.transformRect(found.getTransformTo(this), Offset.zero & found.size);
    return box.inflate(_radius + ShareBrandMetrics.codeClearing);
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    final blank = clearing;
    final paint = Paint()..color = _dot.withValues(alpha: _alpha);
    for (var y = _step / 2; y < size.height; y += _step) {
      for (var x = _step / 2; x < size.width; x += _step) {
        final at = Offset(x, y);
        if (blank == null || !blank.contains(at)) context.canvas.drawCircle(offset + at, _radius, paint);
      }
    }
    super.paint(context, offset);
  }
}
