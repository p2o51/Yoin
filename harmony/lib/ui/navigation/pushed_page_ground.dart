import 'package:flutter/material.dart';

import 'yoin_push_route.dart';

/// The ground of a page with a [color] or top-to-bottom [gradient] of its own. While its route's transition slides it
/// ([YoinPushRoute]) the ground runs on past the page's sides, so no strip of what is under it (the desktop shell's
/// stage, the page below) shows beside it; at rest it ends where the page does.
class PushedPageGround extends StatelessWidget {
  const PushedPageGround({super.key, this.color, this.gradient, this.child}) : assert(color != null || gradient != null);

  final Color? color;
  final Gradient? gradient;
  final Widget? child;

  @override
  Widget build(BuildContext context) {
    final route = ModalRoute.of(context);
    return CustomPaint(
      painter: _GroundPainter(color, gradient, route?.animation, route?.secondaryAnimation),
      size: child == null ? Size.infinite : Size.zero,
      child: child,
    );
  }
}

class _GroundPainter extends CustomPainter {
  _GroundPainter(this.color, this.gradient, this.enter, this.cover)
    : super(repaint: Listenable.merge([enter, cover]));

  final Color? color;
  final Gradient? gradient;
  final Animation<double>? enter;
  final Animation<double>? cover;

  @override
  void paint(Canvas canvas, Size size) {
    final sliding = (enter?.isAnimating ?? false) || (cover?.isAnimating ?? false);
    final past = sliding ? YoinPushRoute.travel : 0.0;
    final paint = Paint();
    if (color case final color?) paint.color = color;
    if (gradient case final gradient?) paint.shader = gradient.createShader(Offset.zero & size);
    canvas.drawRect(Rect.fromLTRB(-past, 0, size.width + past, size.height), paint);
  }

  @override
  bool shouldRepaint(_GroundPainter old) =>
      old.color != color || old.gradient != gradient || old.enter != enter || old.cover != cover;
}
