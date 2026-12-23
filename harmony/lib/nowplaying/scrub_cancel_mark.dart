import 'package:flutter/material.dart';

import 'transport_signal.dart';
import 'wave_progress_bar.dart';

/// The return mark over a dragged wave bar (YOI-70; ScrubCancelMark.kt): an oval with a back arrow above the
/// finger. With the finger on it ([ScrubMark.hot]) it fills with the accent; letting go there calls the drag off
/// and the song stays where it was. Laid over the whole of Now Playing (the bar reports where, in global px,
/// through the signal), so the transport row it rides above doesn't clip it. It never takes a touch.
class ScrubCancelMark extends StatelessWidget {
  const ScrubCancelMark({super.key, required this.signal});

  final NowPlayingTransportSignal signal;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return IgnorePointer(
      child: RepaintBoundary(
        child: CustomPaint(
          painter: _ScrubCancelMarkPainter(
            signal: signal,
            // The mark arrives in global px: read back into this box as it paints.
            toLocal: (global) => (context.findRenderObject()! as RenderBox).globalToLocal(global),
            surface: colors.inverseSurface.withValues(alpha: 0.9),
            ink: colors.onInverseSurface,
            hot: colors.primary,
            onHot: colors.onPrimary,
          ),
        ),
      ),
    );
  }
}

class _ScrubCancelMarkPainter extends CustomPainter {
  _ScrubCancelMarkPainter({
    required this.signal,
    required this.toLocal,
    required this.surface,
    required this.ink,
    required this.hot,
    required this.onHot,
  }) : super(repaint: signal.scrubMark);

  final NowPlayingTransportSignal signal;
  final Offset Function(Offset global) toLocal;
  final Color surface;
  final Color ink;
  final Color hot;
  final Color onHot;

  @override
  void paint(Canvas canvas, Size size) {
    final mark = signal.scrubMark.value;
    if (mark == null) return;
    final c = toLocal(mark.center);
    canvas.drawRRect(
      RRect.fromRectAndRadius(
        Rect.fromCenter(center: c, width: WaveBarMetrics.cancelWidth, height: WaveBarMetrics.cancelHeight),
        const Radius.circular(WaveBarMetrics.cancelHeight / 2),
      ),
      Paint()..color = mark.hot ? hot : surface,
    );
    // Back to where it was: a shaft from the arrowhead to the right, a half turn down and back. A 16 box,
    // the arrowhead at the left of its top line.
    final o = c - const Offset(8, 8);
    final arrow = Path()
      ..moveTo(o.dx + 2, o.dy + 6)
      ..lineTo(o.dx + 10, o.dy + 6)
      ..arcToPoint(Offset(o.dx + 10, o.dy + 14), radius: const Radius.circular(4))
      ..lineTo(o.dx + 6, o.dy + 14)
      ..moveTo(o.dx + 5.5, o.dy + 2.5)
      ..lineTo(o.dx + 2, o.dy + 6)
      ..lineTo(o.dx + 5.5, o.dy + 9.5);
    canvas.drawPath(
      arrow,
      Paint()
        ..color = mark.hot ? onHot : ink
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2.5
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round,
    );
  }

  @override
  bool shouldRepaint(_ScrubCancelMarkPainter old) =>
      old.signal != signal || old.surface != surface || old.ink != ink || old.hot != hot || old.onHot != onHot;
}
