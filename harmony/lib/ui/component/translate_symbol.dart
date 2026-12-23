import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../theme/motion.dart';
import '../../theme/tokens.dart';

/// The Translate symbol (yoin-symbols' `rememberTranslateSymbolPainter`; its Flutter package has only the still
/// glyph). While [translating], 文 and A each travel half a turn round one circle and change places, rest a moment,
/// then change back; when it ends they finish the turn they are on and always come to rest as 文A. With animations
/// off the glyphs stay in place and their strength breathes instead (SymbolMotion.reduced).
class TranslateSymbol extends StatefulWidget {
  const TranslateSymbol({super.key, required this.translating, this.size = 24, this.color});

  final bool translating;
  final double size;

  /// Null: the icon theme's.
  final Color? color;

  /// How faint a breath gets.
  static const double breathLow = 0.42;

  /// The rest between two swaps (SymbolMotion.holdMillis).
  static const Duration hold = Duration(milliseconds: 320);

  @override
  State<TranslateSymbol> createState() => _TranslateSymbolState();
}

class _TranslateSymbolState extends State<TranslateSymbol> with TickerProviderStateMixin {
  /// Half turns: whole and even = 文A.
  late final SpringValue _turn;
  int _half = 0;
  bool _moving = false;
  Timer? _hold;
  late final SpringValue _breath;

  bool get _still => MediaQuery.disableAnimationsOf(context);

  @override
  void initState() {
    super.initState();
    _turn = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial)
      ..animation.addStatusListener(_onTurn);
    _breath = SpringValue(vsync: this, initial: 1, spring: YoinSprings.of(MotionTokens.expressiveSlowEffects))
      ..animation.addStatusListener(_onBreath);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_still) {
      _stop();
      if (widget.translating && !_breath.animation.isAnimating) _breathe();
    } else {
      _breath.snapTo(1);
      if (widget.translating && !_moving) _swap();
    }
  }

  @override
  void didUpdateWidget(TranslateSymbol old) {
    super.didUpdateWidget(old);
    if (old.translating == widget.translating) return;
    if (_still) {
      widget.translating ? _breathe() : _breath.animateTo(1);
      return;
    }
    if (widget.translating) {
      if (!_moving) _swap();
    } else if (_hold != null) {
      // Resting between two swaps: on its way home at once.
      _hold?.cancel();
      _hold = null;
      _next();
    }
  }

  void _breathe() => _breath.animateTo(_breath.value > 0.99 ? TranslateSymbol.breathLow : 1);

  void _onBreath(AnimationStatus status) {
    if (status == AnimationStatus.completed && widget.translating && mounted && _still) _breathe();
  }

  void _stop() {
    _hold?.cancel();
    _hold = null;
    _half = 0;
    _moving = false;
    _turn.snapTo(0);
  }

  void _swap() {
    _moving = true;
    _half++;
    _turn.animateTo(_half.toDouble());
  }

  void _onTurn(AnimationStatus status) {
    if (status != AnimationStatus.completed || !_moving || !mounted) return;
    if (!widget.translating) return _next();
    _hold = Timer(TranslateSymbol.hold, () {
      _hold = null;
      if (mounted) _next();
    });
  }

  void _next() {
    if (widget.translating || _half.isOdd) return _swap();
    setState(_stop);
  }

  @override
  void dispose() {
    _hold?.cancel();
    _turn.dispose();
    _breath.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final color = widget.color ?? IconTheme.of(context).color ?? Theme.of(context).colorScheme.onSurface;
    if (!_moving) {
      return AnimatedBuilder(
        animation: _breath.animation,
        child: Icon(YoinSymbols.translate, size: widget.size, color: color),
        builder: (context, child) => Opacity(opacity: _breath.value.clamp(0.0, 1.0), child: child),
      );
    }
    return CustomPaint(
      key: const ValueKey('translate-symbol-moving'),
      size: Size.square(widget.size),
      painter: _TranslatePainter(turn: _turn.animation, color: color),
    );
  }
}

/// One glyph of the pair [turn] half turns round the symbol's centre: where it is, and how large and strong it draws
/// there (it passes in front at the upper right, behind at the lower left).
({Offset shift, double scale, double alpha}) translateOrbit(double turn, Offset home) {
  final v = home - const Offset(12, 12);
  final a = turn * math.pi;
  final p = Offset(v.dx * math.cos(a) - v.dy * math.sin(a), v.dx * math.sin(a) + v.dy * math.cos(a));
  final depth = (p.dx - p.dy) / (v.distance * math.sqrt2);
  return (
    shift: p - v,
    scale: 1 + (depth > 0 ? 0.08 : 0.14) * depth,
    alpha: (1 - 0.42 * math.max(0.0, -depth)).clamp(0.0, 1.0),
  );
}

/// The symbol's own geometry (yoin-symbols SymbolGeometry, 24 × 24, stroke 1.5).
class _TranslatePainter extends CustomPainter {
  _TranslatePainter({required this.turn, required this.color}) : super(repaint: turn);

  final Animation<double> turn;
  final Color color;

  static const _wenHome = Offset(8.2, 8.3);
  static const _latinHome = Offset(15.75, 15.75);
  static final Path _wen = Path()
    ..moveTo(8.2, 3.55)
    ..lineTo(8.2, 4.75)
    ..moveTo(3.85, 6.25)
    ..lineTo(12.55, 6.25)
    ..moveTo(10.75, 6.25)
    ..cubicTo(10.1, 9.55, 7.7, 11.95, 3.95, 13.15)
    ..moveTo(5.65, 6.25)
    ..cubicTo(6.3, 9.55, 8.7, 11.95, 12.45, 13.15);
  static final Path _latin = Path()
    ..moveTo(11.75, 20.35)
    ..lineTo(15.75, 11.15)
    ..lineTo(19.75, 20.35)
    ..moveTo(13.25, 17.25)
    ..lineTo(18.25, 17.25);

  @override
  void paint(Canvas canvas, Size size) {
    canvas.scale(size.width / 24);
    for (final (path, home) in [(_wen, _wenHome), (_latin, _latinHome)]) {
      final at = translateOrbit(turn.value, home);
      canvas
        ..save()
        ..translate(home.dx + at.shift.dx, home.dy + at.shift.dy)
        ..scale(at.scale)
        ..translate(-home.dx, -home.dy)
        ..drawPath(
          path,
          Paint()
            ..color = color.withValues(alpha: color.a * at.alpha)
            ..style = PaintingStyle.stroke
            ..strokeWidth = 1.5
            ..strokeCap = StrokeCap.round
            ..strokeJoin = StrokeJoin.round,
        )
        ..restore();
    }
  }

  @override
  bool shouldRepaint(_TranslatePainter old) => old.turn != turn || old.color != color;
}
