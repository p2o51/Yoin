import 'package:flutter/rendering.dart';
import 'package:flutter/widgets.dart';

import '../theme/tokens.dart';

/// PlaybackControls.kt repeatOffSlash: a diagonal stroke across a play-mode symbol ([child]) for repeat
/// off, [progress] of it drawn from the top-left. It cuts a gap in the symbol, not in what is behind, so
/// it reads over the strands it crosses on any container ([RepeatOffSlashTokens]).
class RepeatOffSlash extends SingleChildRenderObjectWidget {
  const RepeatOffSlash({super.key, required this.progress, required this.color, required Widget super.child});

  final double progress;
  final Color color;

  @override
  RenderRepeatOffSlash createRenderObject(BuildContext context) => RenderRepeatOffSlash(progress, color);

  @override
  void updateRenderObject(BuildContext context, RenderRepeatOffSlash renderObject) => renderObject
    ..progress = progress
    ..color = color;
}

class RenderRepeatOffSlash extends RenderProxyBox {
  RenderRepeatOffSlash(this._progress, this._color);

  double get progress => _progress;
  double _progress;
  set progress(double value) {
    if (value == _progress) return;
    _progress = value;
    markNeedsPaint();
  }

  Color get color => _color;
  Color _color;
  set color(Color value) {
    if (value == _color) return;
    _color = value;
    markNeedsPaint();
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    if (progress <= 0) {
      super.paint(context, offset);
      return;
    }
    final side = size.shortestSide;
    final inset = side * RepeatOffSlashTokens.inset;
    final start = offset + Offset(inset, inset);
    final end = offset + Offset(size.width - inset, size.height - inset);
    final tip = Offset.lerp(start, end, progress.clamp(0.0, 1.0))!;
    final stroke = side * RepeatOffSlashTokens.stroke;
    final line = Paint()
      ..strokeCap = StrokeCap.round
      ..strokeWidth = stroke * RepeatOffSlashTokens.halo
      ..blendMode = BlendMode.clear;
    // The symbol may draw past its box (shuffle + repeat one's 1).
    context.canvas.saveLayer((offset & size).inflate(side / 2), Paint());
    super.paint(context, offset);
    context.canvas
      ..drawLine(start, tip, line)
      ..restore()
      ..drawLine(
        start,
        tip,
        Paint()
          ..color = color
          ..strokeCap = StrokeCap.round
          ..strokeWidth = stroke,
      );
  }
}
