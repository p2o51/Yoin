import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/widgets.dart';

import '../theme/motion.dart';

/// Sing's microphone and what it turns into (Android SingMotionIcons.kt), in Yoin Symbols' 24 grid with its 1.5
/// stroke. The mic is drawn, not set from the font, because it comes apart: into three bars while Sing gets ready,
/// into the heart as Sing goes.
abstract final class SingMicArt {
  static const double box = 24;
  static const double stroke = 1.5;

  /// The mic's capsule and `yoin_favorite`'s heart, both from their bottom in six cubics going the same way round.
  static const _capsule = <double>[
    12, 13, //
    10.343, 13, 9, 11.657, 9, 10, //
    9, 8.73, 9, 7.47, 9, 6.2, //
    9, 4.543, 10.343, 3.2, 12, 3.2, //
    13.657, 3.2, 15, 4.543, 15, 6.2, //
    15, 7.47, 15, 8.73, 15, 10, //
    15, 11.657, 13.657, 13, 12, 13, //
  ];
  static const _heart = <double>[
    12, 19.35, //
    12, 19.35, 3.75, 14.55, 3.75, 9.15, //
    3.75, 6.5, 5.7, 4.65, 8.05, 4.65, //
    9.7, 4.65, 11.15, 5.5, 12, 6.95, //
    12.85, 5.5, 14.3, 4.65, 15.95, 4.65, //
    18.3, 4.65, 20.25, 6.5, 20.25, 9.15, //
    20.25, 14.55, 12, 19.35, 12, 19.35, //
  ];

  /// The outline [t] of the way from the capsule (0) to the heart (1); a spring may run past either.
  static Path outline(double t) {
    double at(int i) => _capsule[i] + (_heart[i] - _capsule[i]) * t;
    final path = Path()..moveTo(at(0), at(1));
    for (var i = 2; i < _capsule.length; i += 6) {
      path.cubicTo(at(i), at(i + 1), at(i + 2), at(i + 3), at(i + 4), at(i + 5));
    }
    return path..close();
  }

  static Paint _line(Color color, [double alpha = 1]) => Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = stroke
    ..strokeCap = StrokeCap.round
    ..strokeJoin = StrokeJoin.round
    ..color = color.withValues(alpha: color.a * alpha.clamp(0.0, 1.0));

  static void _cradle(Canvas canvas, Paint paint) =>
      canvas.drawArc(Rect.fromCircle(center: const Offset(12, 10.6), radius: 5.7), 0, math.pi, false, paint);

  static void _inBox(Canvas canvas, Offset center, double size, VoidCallback draw) {
    canvas
      ..save()
      ..translate(center.dx - size / 2, center.dy - size / 2)
      ..scale(size / box);
    draw();
    canvas.restore();
  }

  /// The mic as [beat] has it, [size] square about [center].
  static void mic(Canvas canvas, Offset center, double size, Color color, SingMicBeat? beat) =>
      _inBox(canvas, center, size, () {
        final split = (beat?._split.value ?? 0).clamp(0.0, 1.0);
        final alpha = beat?._alpha.value ?? 1;
        final line = _line(color, alpha);
        _cradle(canvas, line);
        canvas.drawLine(const Offset(12, 16.4), const Offset(12, 20.5), line);
        final whole = 1 - split * 1.6;
        if (whole > 0.01) {
          canvas
            ..save()
            ..translate(12, 8.1)
            ..scale(1 - 0.12 * split, 1 - 0.16 * split)
            ..translate(-12, -8.1)
            ..drawPath(outline(0), _line(color, alpha * whole))
            ..restore();
        }
        final bars = (split - 0.15) / 0.85;
        if (beat != null && bars > 0.01) {
          for (final (i, bar) in beat._bars.indexed) {
            final half = math.max(bar.value / 2, 0.4);
            final x = 9.0 + 3 * i;
            canvas.drawLine(Offset(x, 8.1 - half), Offset(x, 8.1 + half), _line(color, alpha * bars));
          }
        }
      });

  /// The crossed-out mic ([heart] 0) on its way to the heart (1), the line across it [slash] drawn, the heart
  /// [filled].
  static void toHeart(
    Canvas canvas,
    Offset center,
    Color color, {
    required double heart,
    required double slash,
    required double filled,
  }) {
    final h = heart.clamp(0.0, 1.0);
    // The exit key's mic is 22, the heart 24.
    _inBox(canvas, center, lerpDouble(22, 24, h)!, () {
      final path = outline(heart);
      if (filled > 0.01) canvas.drawPath(path, Paint()..color = color.withValues(alpha: color.a * filled.clamp(0.0, 1.0)));
      final rest = 1 - h * 1.65;
      if (rest > 0.01) {
        canvas
          ..save()
          ..translate(12, 14 + 3.2 * h)
          ..scale(lerpDouble(1, 0.55, h)!)
          ..translate(-12, -14);
        _cradle(canvas, _line(color, rest));
        canvas
          ..restore()
          ..drawLine(Offset(12, lerpDouble(16.4, 19.2, h)!), Offset(12, lerpDouble(20.5, 19.35, h)!), _line(color, rest));
      }
      canvas.drawPath(path, _line(color));
      final s = slash.clamp(0.0, 1.0);
      final drawn = (s - 0.14) / 0.86;
      if (drawn > 0.01) {
        final from = lerpDouble(7.5, 4.5, s)!, to = lerpDouble(7.5, 19.5, s)!;
        canvas.drawLine(Offset(from, from), Offset(to, to), _line(color, drawn));
      }
    });
  }
}

/// The mic getting ready: its capsule opens into three bars that sway inside the cradle and close again, over and
/// over, until Sing is on. With reduced motion it only dims.
class SingMicBeat {
  SingMicBeat({required TickerProvider vsync})
    : _split = SpringValue(vsync: vsync, initial: 0, spring: YoinSprings.defaultSpatial),
      _alpha = SpringValue(vsync: vsync, initial: 1, spring: YoinSprings.defaultEffects),
      _bars = [for (final h in _rest) SpringValue(vsync: vsync, initial: h, spring: YoinSprings.fastSpatial)];

  static const _rest = [3.2, 8.8, 3.2];

  /// Split, the three bars' heights, and how long the pose stands once its springs have landed (ms).
  static const _beats = [
    (1.0, [3.2, 9.2, 5.2], 240),
    (1.0, [7.6, 3.8, 8.2], 240),
    (1.0, [4.4, 8.8, 3.4], 240),
    (0.0, _rest, 340),
  ];
  static const _landMs = 360;
  static const _dimmed = 0.58;

  final SpringValue _split;
  final SpringValue _alpha;
  final List<SpringValue> _bars;
  Timer? _next;
  bool _running = false;

  late final Listenable listenable = Listenable.merge([
    _split.animation,
    _alpha.animation,
    for (final b in _bars) b.animation,
  ]);

  void run(bool preparing, {required bool reduced}) {
    if (preparing == _running) return;
    _running = preparing;
    _next?.cancel();
    if (reduced) {
      _pose(0, _rest, jump: true);
      _alpha.snapTo(preparing ? _dimmed : 1);
    } else {
      _alpha.animateTo(1);
      preparing ? _beat(0) : _pose(0, _rest);
    }
  }

  void _beat(int i) {
    final (split, bars, hold) = _beats[i % _beats.length];
    _pose(split, bars);
    _next = Timer(Duration(milliseconds: _landMs + hold), () => _beat(i + 1));
  }

  void _pose(double split, List<double> bars, {bool jump = false}) {
    void go(SpringValue v, double to) => jump ? v.snapTo(to) : v.animateTo(to);
    go(_split, split);
    for (final (i, b) in _bars.indexed) {
      go(b, bars[i]);
    }
  }

  void dispose() {
    _next?.cancel();
    _split.dispose();
    _alpha.dispose();
    for (final b in _bars) {
      b.dispose();
    }
  }
}
