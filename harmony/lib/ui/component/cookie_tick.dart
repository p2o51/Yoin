/// Yoin's check box (Android ui/component/CookieTick.kt): chosen or not, in a list one goes through row by row. Not
/// chosen it is a quiet ring; chosen the ring turns and swells into a primary cookie, and once that is on its way the
/// tick is drawn along its line, a little past its end and back. Taking it off is quicker. With reduced motion the two
/// only cross-fade.
library;

import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';

import '../../nowplaying/haptics.dart';
import '../../theme/motion.dart';
import '../shapes/shape_path.dart';

class CookieTick extends StatefulWidget {
  const CookieTick({super.key, required this.checked, required this.onChanged, this.label});

  final bool checked;

  /// Null: it can't be turned.
  final ValueChanged<bool>? onChanged;

  /// What it ticks, for a screen reader.
  final String? label;

  /// How far the ring has turned when the tick sets out.
  static const tickStarts = 0.35;

  @override
  State<CookieTick> createState() => _CookieTickState();
}

class _CookieTickState extends State<CookieTick> with TickerProviderStateMixin {
  late final SpringValue _turn = _value(YoinSprings.defaultSpatial);
  late final SpringValue _drawn = _value(YoinSprings.defaultSpatial);
  late final SpringValue _filled = _value(YoinSprings.fastEffects);
  late final SpringValue _held = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  late final Listenable _frames = Listenable.merge([
    _turn.animation,
    _drawn.animation,
    _filled.animation,
    _held.animation,
  ]);

  /// The tick waits until the cookie is on its way.
  bool _waits = false;

  SpringValue _value(SpringDescription spring) =>
      SpringValue(vsync: this, initial: widget.checked ? 1 : 0, spring: spring);

  bool get _reduced => MediaQuery.maybeDisableAnimationsOf(context) ?? false;

  @override
  void initState() {
    super.initState();
    _turn.animation.addListener(() {
      if (!_waits || _turn.value < CookieTick.tickStarts) return;
      _waits = false;
      _drawn.animateTo(1);
    });
    // Eagerly: a lazy field first read in dispose() would build a ticker on a dead element.
    _frames;
  }

  @override
  void didUpdateWidget(CookieTick old) {
    super.didUpdateWidget(old);
    if (old.checked == widget.checked) return;
    final on = widget.checked;
    final goal = on ? 1.0 : 0.0;
    _filled.animateTo(goal);
    _waits = false;
    if (_reduced) {
      // Whole under the fade: the cookie stays one until the ring has taken its place.
      _turn.snapTo(goal);
      _drawn.snapTo(goal);
      return;
    }
    _turn.spring = _drawn.spring = on ? YoinSprings.defaultSpatial : YoinSprings.fastSpatial;
    if (on) {
      _waits = true;
    } else {
      _drawn.animateTo(0);
    }
    _turn.animateTo(goal);
  }

  @override
  void dispose() {
    _turn.dispose();
    _drawn.dispose();
    _filled.dispose();
    _held.dispose();
    super.dispose();
  }

  void _hold(bool down) => _held.animateTo(down && !_reduced ? 1 : 0);

  void _change() {
    final to = !widget.checked;
    YoinHaptics.toggle(on: to);
    widget.onChanged?.call(to);
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final reduced = _reduced;
    final enabled = widget.onChanged != null;
    return Semantics(
      label: widget.label,
      checked: widget.checked,
      enabled: enabled,
      child: InkResponse(
        radius: 22,
        onTap: enabled ? _change : null,
        onHighlightChanged: _hold,
        // Its own answer to a finger is the squeeze.
        splashFactory: NoSplash.splashFactory,
        highlightColor: colors.primary.withValues(alpha: 0),
        child: SizedBox.square(
          dimension: 48,
          child: AnimatedBuilder(
            animation: _frames,
            builder: (_, _) => CustomPaint(
              painter: CookieTickPainter(
                turn: _turn.value,
                drawn: _drawn.value,
                filled: _filled.value.clamp(0.0, 1.0),
                held: _held.value,
                reduced: reduced,
                ring: colors.onSurfaceVariant,
                cookie: colors.primary,
                tick: colors.onPrimary,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// One frame of the tick.
@visibleForTesting
class CookieTickPainter extends CustomPainter {
  const CookieTickPainter({
    required this.turn,
    required this.drawn,
    required this.filled,
    required this.held,
    required this.reduced,
    required this.ring,
    required this.cookie,
    required this.tick,
  });

  final double turn;
  final double drawn;
  final double filled;
  final double held;
  final bool reduced;
  final Color ring;
  final Color cookie;
  final Color tick;

  static const _cookieSize = 30.0;
  static const _ringSize = 22.0;
  static const _ringLine = 2.0;
  static const _tickWidth = 3.0;
  static const _heldScale = 0.86;

  /// A ninth of a turn, so it comes to rest upright.
  static const _cookieTurn = 40.0;

  /// Where the tick starts, bends and ends, in parts of the cookie.
  static const _line = [Offset(.31, .52), Offset(.445, .655), Offset(.70, .37)];

  static final Morph _morph = Morph(MaterialShapes.circle, MaterialShapes.cookie9Sided);

  /// The cookie's or the ring's width in this frame.
  double get across =>
      reduced ? _cookieSize : lerpDouble(_ringSize, _cookieSize, turn)! * lerpDouble(1, _heldScale, held)!;

  @override
  void paint(Canvas canvas, Size size) {
    final center = size.center(Offset.zero);
    if (filled < 1) {
      final wide = reduced ? _ringSize : across;
      canvas.drawCircle(
        center,
        (wide - _ringLine) / 2,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = _ringLine
          ..color = ring.withValues(alpha: ring.a * (1 - filled)),
      );
    }
    if (filled <= 0) return;
    final rect = Rect.fromCenter(center: center, width: across, height: across);
    canvas
      ..save()
      ..translate(center.dx, center.dy)
      ..rotate(reduced ? 0 : _cookieTurn * (turn - 1) * math.pi / 180)
      ..translate(-center.dx, -center.dy)
      ..drawPath(
        morphOutline(_morph, reduced ? 1 : turn, rect),
        Paint()..color = cookie.withValues(alpha: cookie.a * filled),
      )
      ..restore();
    _paintTick(canvas, rect, reduced ? 1 : drawn);
  }

  /// The tick, drawn as far as [upTo] of its length; past 1 its long arm reaches further.
  void _paintTick(Canvas canvas, Rect rect, double upTo) {
    if (upTo <= 0) return;
    final [start, knee, end] = [for (final p in _line) rect.topLeft + Offset(p.dx * rect.width, p.dy * rect.height)];
    final short = (knee - start).distance;
    final long = (end - knee).distance;
    final far = upTo * (short + long);
    final bend = Offset.lerp(start, knee, math.min(far / short, 1))!;
    final path = Path()
      ..moveTo(start.dx, start.dy)
      ..lineTo(bend.dx, bend.dy);
    if (far > short) {
      final tip = knee + (end - knee) * ((far - short) / long);
      path.lineTo(tip.dx, tip.dy);
    }
    canvas.drawPath(
      path,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = _tickWidth
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round
        ..color = tick.withValues(alpha: tick.a * filled),
    );
  }

  @override
  bool shouldRepaint(CookieTickPainter old) =>
      old.turn != turn ||
      old.drawn != drawn ||
      old.filled != filled ||
      old.held != held ||
      old.reduced != reduced ||
      old.ring != ring ||
      old.cookie != cookie ||
      old.tick != tick;
}
