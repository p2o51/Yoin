import 'package:flutter/material.dart';

import 'yoin_push_route.dart';

/// The ground of a page with a [color] or top-to-bottom [gradient] of its own. It tells the page's [YoinPushRoute],
/// which lays the same ground, still, under the page while it slides and fades: nothing of what is below (the desktop
/// shell's stage, the page before) shows beside the page or through it.
class PushedPageGround extends StatelessWidget {
  const PushedPageGround({super.key, this.color, this.gradient, this.child}) : assert(color != null || gradient != null);

  final Color? color;
  final Gradient? gradient;
  final Widget? child;

  @override
  Widget build(BuildContext context) {
    final decoration = BoxDecoration(color: color, gradient: gradient);
    // A ground inside a page that has one already (a Tip's picture of another page) is that page's own business.
    if (context.dependOnInheritedWidgetOfExactType<_Grounded>() == null) {
      if (ModalRoute.of(context) case final YoinPushRoute<dynamic> route) route.ground.value = decoration;
    }
    return _Grounded(
      child: DecoratedBox(decoration: decoration, child: child ?? const SizedBox.expand()),
    );
  }
}

class _Grounded extends InheritedWidget {
  const _Grounded({required super.child});

  @override
  bool updateShouldNotify(_Grounded oldWidget) => false;
}

/// [YoinPushRoute]'s own copy of its page's ground, drawn only while the page is not simply there.
class PushedGroundPainter extends CustomPainter {
  PushedGroundPainter({required this.ground, required this.enter, required this.cover})
    : super(repaint: Listenable.merge([ground, enter, cover]));

  final ValueNotifier<BoxDecoration?> ground;
  final Animation<double> enter;
  final Animation<double> cover;

  @override
  void paint(Canvas canvas, Size size) {
    final decoration = ground.value;
    if (decoration == null || (enter.value >= 1 && cover.value <= 0)) return;
    final alpha = YoinPushRoute.groundAlphaOf(enter: enter.value, cover: cover.value);
    if (alpha <= 0) return;
    final rect = Offset.zero & size;
    final paint = Paint();
    if (decoration.gradient case final gradient?) {
      paint
        ..shader = gradient.createShader(rect)
        ..color = Color.fromRGBO(0, 0, 0, alpha);
    } else {
      paint.color = decoration.color!.withValues(alpha: decoration.color!.a * alpha);
    }
    canvas.drawRect(rect, paint);
  }

  @override
  bool shouldRepaint(PushedGroundPainter old) => old.ground != ground || old.enter != enter || old.cover != cover;
}
