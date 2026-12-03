import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/scheduler.dart';

import '../../../theme/motion.dart';
import '../../../theme/tokens.dart';

// The app's hand-drawn doodles, in one hand (Doodle.kt; owner 2026-10-08 and
// 2026-12-02): the Note empty state's drawings and the empty / error states'
// doodles all draw with what is here.
//
// - Every drawing sits in one 260 × 170 box ([doodleViewBoxWidth] × [doodleViewBoxHeight]).
// - Lines are a few weights ([DoodleWeight]): outlines 2.4, writing 3, the long
//   ribbon 3.2, bold marks 5; round caps and joins. The wobble is in the paths
//   themselves: no edge is ruled, each is a slightly bent cubic.
// - Colours are theme roles ([DoodleInk]), so a doodle follows dynamic colour,
//   dark theme and the playing palette.
// - Strokes draw themselves in order on effects springs (no overshoot: a stroke
//   never draws past its end); fills pop in on the expressive spatial spring.
//   Once drawn a doodle rests (a caret blinks a few times, then stays), so an
//   idle empty page asks for no frames. Reduced motion: drawn, still.
//
// This is artwork, not an icon: the path data is Android's, as drawn there.

/// The drawings' coordinate box; callers size the canvas at this aspect ratio.
const double doodleViewBoxWidth = 260;
const double doodleViewBoxHeight = 170;

const int _caretBlinks = 3;
const int _caretBlinkMs = 500;
const double _paperTint = 0.45;

/// The theme role a doodle mark is drawn in (DoodleInk).
enum DoodleInk {
  primary,
  secondary,
  tertiary,
  paper,
  outline;

  Color color(ColorScheme scheme) => switch (this) {
    primary => scheme.primary,
    secondary => scheme.secondary,
    tertiary => scheme.tertiary,
    // A tint of paper, not a block of accent: tertiaryContainer is loud on
    // some playing palettes, so it is mixed into the page's own surface.
    paper => Color.lerp(scheme.surfaceContainerHigh, scheme.tertiaryContainer, _paperTint)!,
    outline => scheme.outlineVariant,
  };
}

/// The doodles' line weights, in box units (DoodleWeight).
abstract final class DoodleWeight {
  /// Outlines: sheets, sleeves, frames, motion ticks.
  static const double outline = 2.4;

  /// Writing on a sheet, stems, carets.
  static const double line = 3;

  /// A long ribbon or wave.
  static const double ribbon = 3.2;

  /// Bold marks (the app mark's arrows, a magnifier's handle).
  static const double bold = 5;
}

/// One mark of a doodle, in the order it draws itself in ([delayMs] after the doodle starts).
sealed class DoodleMark {
  DoodleMark(this.path, this.ink, {required this.delayMs});

  final Path path;
  final DoodleInk ink;
  final int delayMs;

  /// The spring that draws it in.
  SpringDescription get spring;
}

/// A stroke that draws itself along its path; [long] ones take the slow effects spring.
final class DoodleLine extends DoodleMark {
  DoodleLine(String d, DoodleInk ink, {required this.width, required int delayMs, this.long = false})
    : super(doodlePath(d), ink, delayMs: delayMs);

  final double width;
  final bool long;

  @override
  SpringDescription get spring => long ? _slowEffects : YoinSprings.defaultEffects;
}

/// A filled shape that pops in from its centre (turned [rotationDegrees] about it).
final class DoodleFill extends DoodleMark {
  DoodleFill(String d, DoodleInk ink, {required int delayMs, this.rotationDegrees = 0})
    : super(doodlePath(d), ink, delayMs: delayMs);

  DoodleFill.path(super.path, super.ink, {required super.delayMs, this.rotationDegrees = 0});

  final double rotationDegrees;

  @override
  SpringDescription get spring => YoinSprings.defaultSpatial;
}

/// A caret that fades in, then blinks [_caretBlinks] times once the drawing is done.
final class DoodleCaret extends DoodleMark {
  DoodleCaret(String d, DoodleInk ink, {required this.width, required int delayMs})
    : super(doodlePath(d), ink, delayMs: delayMs);

  final double width;

  @override
  SpringDescription get spring => YoinSprings.defaultEffects;
}

final SpringDescription _slowEffects = YoinSprings.of(MotionTokens.expressiveSlowEffects);

/// The caret's alpha [sinceDrawnMs] after the drawing settled (the blinks
/// before it rests): each half-second on is followed by a half-second off,
/// [_caretBlinks] times; on from then on.
double doodleCaretBlink(double sinceDrawnMs) {
  if (sinceDrawnMs < 0 || sinceDrawnMs >= _caretBlinks * _caretBlinkMs * 2) return 1;
  return (sinceDrawnMs ~/ _caretBlinkMs).isOdd ? 0 : 1;
}

/// A four-point sparkle of [radius] around [c] (Smart assist's sparkle).
Path doodleSparkle(Offset c, double radius) {
  final k = radius * 0.13;
  final m = radius * 0.3;
  return Path()
    ..moveTo(c.dx, c.dy - radius)
    ..cubicTo(c.dx + k, c.dy - m, c.dx + m, c.dy - k, c.dx + radius, c.dy)
    ..cubicTo(c.dx + m, c.dy + k, c.dx + k, c.dy + m, c.dx, c.dy + radius)
    ..cubicTo(c.dx - k, c.dy + m, c.dx - m, c.dy + k, c.dx - radius, c.dy)
    ..cubicTo(c.dx - m, c.dy - k, c.dx - k, c.dy - m, c.dx, c.dy - radius)
    ..close();
}

/// A filled dot of [radius] around ([x], [y]), as path data.
String doodleDot(double x, double y, double radius) =>
    'M${x - radius} $y a$radius $radius 0 1 0 ${radius * 2} 0 a$radius $radius 0 1 0 ${-radius * 2} 0 Z';

/// A circle of [r] around ([cx], [cy]) as four cubics from the top, clockwise (drawn as one stroke).
String doodleCircle(double cx, double cy, double r) {
  final k = r * 0.552;
  return 'M$cx ${cy - r} '
      'C${cx + k} ${cy - r} ${cx + r} ${cy - k} ${cx + r} $cy '
      'C${cx + r} ${cy + k} ${cx + k} ${cy + r} $cx ${cy + r} '
      'C${cx - k} ${cy + r} ${cx - r} ${cy + k} ${cx - r} $cy '
      'C${cx - r} ${cy - k} ${cx - k} ${cy - r} $cx ${cy - r}';
}

/// The size a doodle takes in [maxWidth] × [maxHeight] with [reserve] kept
/// under it for its words: as wide as [widest] allows, or null when the box is
/// too short to hold it (a landscape phone, the keyboard up).
Size? doodleSize(double maxWidth, double maxHeight, {required double reserve, double widest = DoodleTokens.maxWidth}) {
  final width = math.max(0.0, math.min(maxWidth, widest));
  final height = width * doodleViewBoxHeight / doodleViewBoxWidth;
  return maxHeight >= height + reserve ? Size(width, height) : null;
}

/// SVG path data → [Path]: M L H V C S Z and A, absolute and relative (the
/// doodles' strings use M, L, l, C, S, a and Z). A command's extra coordinate
/// sets repeat it; M's repeat as L.
Path doodlePath(String d) {
  final tokens = RegExp(r'[A-Za-z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?').allMatches(d).map((m) => m[0]!).toList();
  final path = Path();
  var current = Offset.zero;
  var start = Offset.zero;
  // The last cubic's second control point, for S's reflection.
  Offset? lastControl;
  var i = 0;
  String? command;
  double next() => double.parse(tokens[i++]);
  bool hasNumber() => i < tokens.length && double.tryParse(tokens[i]) != null;
  while (i < tokens.length) {
    if (!hasNumber()) command = tokens[i++];
    final c = command;
    if (c == null) throw FormatException('Path data starts without a command: $d');
    final relative = c == c.toLowerCase();
    Offset point(double x, double y) => relative ? current + Offset(x, y) : Offset(x, y);
    switch (c.toUpperCase()) {
      case 'M':
        current = point(next(), next());
        start = current;
        path.moveTo(current.dx, current.dy);
        lastControl = null;
        // Further pairs are line-tos.
        command = relative ? 'l' : 'L';
      case 'L':
        current = point(next(), next());
        path.lineTo(current.dx, current.dy);
        lastControl = null;
      case 'H':
        final x = next();
        current = Offset(relative ? current.dx + x : x, current.dy);
        path.lineTo(current.dx, current.dy);
        lastControl = null;
      case 'V':
        final y = next();
        current = Offset(current.dx, relative ? current.dy + y : y);
        path.lineTo(current.dx, current.dy);
        lastControl = null;
      case 'C':
        final c1 = point(next(), next());
        final c2 = point(next(), next());
        final end = point(next(), next());
        path.cubicTo(c1.dx, c1.dy, c2.dx, c2.dy, end.dx, end.dy);
        lastControl = c2;
        current = end;
      case 'S':
        final c1 = lastControl == null ? current : current * 2 - lastControl;
        final c2 = point(next(), next());
        final end = point(next(), next());
        path.cubicTo(c1.dx, c1.dy, c2.dx, c2.dy, end.dx, end.dy);
        lastControl = c2;
        current = end;
      case 'A':
        final rx = next();
        final ry = next();
        final rotation = next();
        final largeArc = next() != 0;
        final sweep = next() != 0;
        final end = point(next(), next());
        // SVG's positive-angle sweep is clockwise on a y-down canvas, as Flutter's is.
        path.arcToPoint(
          end,
          radius: Radius.elliptical(rx, ry),
          rotation: rotation,
          largeArc: largeArc,
          clockwise: sweep,
        );
        current = end;
        lastControl = null;
      case 'Z':
        path.close();
        current = start;
        lastControl = null;
        command = null;
      default:
        throw FormatException('Unsupported path command $c in $d');
    }
  }
  return path;
}

/// [marks] drawn into the 260 × 170 box scaled to the canvas's width (size it
/// at that aspect ratio, e.g. with [doodleSize]). The draw-in restarts when
/// [restartKey] changes (by default, when [marks] is another list); under
/// reduced motion the drawing is shown finished and still. Decorative: it
/// says nothing to a screen reader (the words beside it do).
class Doodle extends StatefulWidget {
  const Doodle({super.key, required this.marks, this.restartKey});

  final List<DoodleMark> marks;
  final Object? restartKey;

  @override
  State<Doodle> createState() => _DoodleState();
}

class _DoodleState extends State<Doodle> with SingleTickerProviderStateMixin {
  late List<SpringSimulation> _sims = _simulations(widget.marks);
  late final Ticker _ticker = createTicker(_tick);
  final ValueNotifier<double> _elapsedMs = ValueNotifier(0);

  /// When every mark had settled (ms), or null while some still move.
  double? _drawnAtMs;
  bool _reduced = false;

  static List<SpringSimulation> _simulations(List<DoodleMark> marks) => [
    for (final m in marks)
      SpringSimulation(m.spring, 0, 1, 0, tolerance: const Tolerance(distance: 0.001, velocity: 0.01)),
  ];

  bool get _hasCaret => widget.marks.any((m) => m is DoodleCaret);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _reduced = MediaQuery.disableAnimationsOf(context);
    if (_reduced) {
      // Reduced motion arriving mid-draw: the drawing is finished at once.
      _ticker.stop();
    } else if (!_ticker.isActive && _drawnAtMs == null) {
      _ticker.start();
    }
  }

  @override
  void didUpdateWidget(Doodle old) {
    super.didUpdateWidget(old);
    final restart = widget.restartKey == null
        ? !identical(old.marks, widget.marks)
        : old.restartKey != widget.restartKey;
    if (!restart) return;
    _sims = _simulations(widget.marks);
    _drawnAtMs = null;
    _elapsedMs.value = 0;
    _ticker.stop();
    if (!_reduced) _ticker.start();
  }

  @override
  void dispose() {
    _ticker.dispose();
    _elapsedMs.dispose();
    super.dispose();
  }

  void _tick(Duration elapsed) {
    final ms = elapsed.inMicroseconds / 1000;
    _elapsedMs.value = ms;
    final marks = widget.marks;
    if (_drawnAtMs == null) {
      var settled = true;
      for (var i = 0; i < marks.length; i++) {
        final t = (ms - marks[i].delayMs) / 1000;
        if (t < 0 || !_sims[i].isDone(t)) {
          settled = false;
          break;
        }
      }
      if (settled) _drawnAtMs = ms;
    }
    final drawnAt = _drawnAtMs;
    if (drawnAt == null) return;
    // Rest once drawn; a caret blinks a few times first.
    final blinkFor = _hasCaret ? _caretBlinks * _caretBlinkMs * 2 : 0;
    if (ms >= drawnAt + blinkFor) _ticker.stop();
  }

  /// Mark [i]'s progress at [ms]: 0 before its delay, its spring after, 1 at rest.
  double _progress(int i, double ms) {
    if (_reduced || (_drawnAtMs != null && !_ticker.isActive)) return 1;
    final t = (ms - widget.marks[i].delayMs) / 1000;
    if (t <= 0) return 0;
    final sim = _sims[i];
    return sim.isDone(t) ? 1 : sim.x(t);
  }

  /// The caret's blink at [ms] once drawn: on half a second, off half a second, three times, then on.
  double _blink(double ms) {
    final drawnAt = _drawnAtMs;
    if (_reduced || drawnAt == null || !_ticker.isActive) return 1;
    return doodleCaretBlink(ms - drawnAt);
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return ExcludeSemantics(
      child: RepaintBoundary(
        child: ValueListenableBuilder<double>(
          valueListenable: _elapsedMs,
          builder: (context, ms, _) => CustomPaint(
            size: Size.infinite,
            painter: DoodlePainter(
              marks: widget.marks,
              progress: [for (var i = 0; i < widget.marks.length; i++) _progress(i, ms)],
              blink: _blink(ms),
              scheme: scheme,
            ),
          ),
        ),
      ),
    );
  }
}

/// Paints [marks] at [progress] (one per mark, 0–1) into the canvas, the 260 ×
/// 170 box scaled to its width.
class DoodlePainter extends CustomPainter {
  DoodlePainter({required this.marks, required this.progress, required this.scheme, this.blink = 1});

  final List<DoodleMark> marks;
  final List<double> progress;
  final double blink;
  final ColorScheme scheme;

  @override
  void paint(Canvas canvas, Size size) {
    final unit = size.width / doodleViewBoxWidth;
    canvas.save();
    canvas.scale(unit, unit);
    for (var i = 0; i < marks.length; i++) {
      final p = progress[i];
      if (p <= 0) continue;
      final mark = marks[i];
      final color = mark.ink.color(scheme);
      switch (mark) {
        case DoodleLine(:final width):
          canvas.drawPath(
            _drawn(mark.path, p.clamp(0.0, 1.0)),
            Paint()
              ..color = color
              ..style = PaintingStyle.stroke
              ..strokeWidth = width
              ..strokeCap = StrokeCap.round
              ..strokeJoin = StrokeJoin.round,
          );
        case DoodleFill(:final rotationDegrees):
          final center = mark.path.getBounds().center;
          canvas.save();
          canvas.translate(center.dx, center.dy);
          canvas.scale(p, p);
          canvas.rotate(rotationDegrees * math.pi / 180);
          canvas.translate(-center.dx, -center.dy);
          canvas.drawPath(mark.path, Paint()..color = color.withValues(alpha: color.a * p.clamp(0.0, 1.0)));
          canvas.restore();
        case DoodleCaret(:final width):
          canvas.drawPath(
            mark.path,
            Paint()
              ..color = color.withValues(alpha: color.a * p.clamp(0.0, 1.0) * blink)
              ..style = PaintingStyle.stroke
              ..strokeWidth = width
              ..strokeCap = StrokeCap.round,
          );
      }
    }
    canvas.restore();
  }

  /// The first [fraction] of [path]'s length.
  static Path _drawn(Path path, double fraction) {
    if (fraction >= 1) return path;
    final metrics = path.computeMetrics().toList();
    final total = metrics.fold<double>(0, (sum, m) => sum + m.length);
    var left = total * fraction;
    final out = Path();
    for (final ui.PathMetric m in metrics) {
      if (left <= 0) break;
      out.addPath(m.extractPath(0, math.min(left, m.length)), Offset.zero);
      left -= m.length;
    }
    return out;
  }

  @override
  bool shouldRepaint(DoodlePainter old) =>
      old.marks != marks || old.blink != blink || old.scheme != scheme || !_same(old.progress, progress);

  static bool _same(List<double> a, List<double> b) {
    if (a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      if (a[i] != b[i]) return false;
    }
    return true;
  }
}
