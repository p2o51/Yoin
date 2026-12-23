import 'package:flutter/material.dart';

import 'yoin_push_route.dart';

/// The ground of a pushed page with a colour of its own, running on past the page's sides: while [YoinPushRoute]
/// slides the page in, no strip of what is under it (the desktop shell's stage, the page below) shows beside it.
class PushedPageGround extends StatelessWidget {
  const PushedPageGround({super.key, required this.color, required this.child});

  final Color color;
  final Widget child;

  @override
  Widget build(BuildContext context) => CustomPaint(painter: _GroundPainter(color), child: child);
}

class _GroundPainter extends CustomPainter {
  const _GroundPainter(this.color);

  final Color color;

  @override
  void paint(Canvas canvas, Size size) => canvas.drawRect(
    Rect.fromLTRB(-YoinPushRoute.travel, 0, size.width + YoinPushRoute.travel, size.height),
    Paint()..color = color,
  );

  @override
  bool shouldRepaint(_GroundPainter old) => old.color != color;
}
