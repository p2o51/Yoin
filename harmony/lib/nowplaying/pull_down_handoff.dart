/// The resting single column's pull-down hand-off (Android NowPlayingOverlayHost pullDownToClose, PR
/// #382): a page that scrolls on its own — the collapsed About, unsynced lyrics — hands a pull past its
/// top on to the player's drag-to-dismiss; pushing back up first takes it back.
library;

import 'dart:math' as math;

import 'package:flutter/widgets.dart';

/// Where a scrolled-to-the-top page hands a pull on (NowPlayingOverlayHost pullDownToClose): the
/// player's own drag-to-dismiss. [dragged] is how far the player has been pulled down; [onDrag] moves
/// it by a delta (down positive), [onEnd] lets go with the finger's downward velocity.
final class PullDownHandoff {
  const PullDownHandoff({required this.dragged, required this.onDrag, required this.onEnd});

  final double Function() dragged;
  final ValueChanged<double> onDrag;
  final ValueChanged<double> onEnd;
}

/// The scroll physics of a page that hands its pull on: past the top the finger moves the player
/// instead of overscrolling; pushing back up first takes back what was handed on, then scrolls.
class PullDownHandoffPhysics extends ScrollPhysics {
  const PullDownHandoffPhysics(this.handoff, {super.parent});

  final PullDownHandoff handoff;

  @override
  PullDownHandoffPhysics applyTo(ScrollPhysics? ancestor) =>
      PullDownHandoffPhysics(handoff, parent: buildParent(ancestor));

  @override
  ScrollPhysics? buildParent(ScrollPhysics? ancestor) =>
      const AlwaysScrollableScrollPhysics(parent: ClampingScrollPhysics()).applyTo(ancestor);

  @override
  double applyPhysicsToUserOffset(ScrollMetrics position, double offset) {
    // offset > 0: the finger moves down (the content would scroll toward its top).
    final dragged = handoff.dragged();
    if (offset < 0 && dragged > 0) {
      final take = math.min(-offset, dragged);
      handoff.onDrag(-take);
      return super.applyPhysicsToUserOffset(position, offset + take);
    }
    if (offset > 0 && position.pixels <= position.minScrollExtent) {
      handoff.onDrag(offset);
      return 0;
    }
    return super.applyPhysicsToUserOffset(position, offset);
  }
}

/// Lets go of a handed-on pull when the finger lifts (the player settles open or closes).
class PullDownHandoffListener extends StatelessWidget {
  const PullDownHandoffListener({super.key, required this.handoff, required this.child});

  final PullDownHandoff handoff;
  final Widget child;

  @override
  Widget build(BuildContext context) => NotificationListener<ScrollEndNotification>(
    onNotification: (n) {
      if (handoff.dragged() > 0) handoff.onEnd(n.dragDetails?.velocity.pixelsPerSecond.dy ?? 0);
      return false;
    },
    child: child,
  );
}
