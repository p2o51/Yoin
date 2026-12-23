import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';

import '../../theme/motion.dart';
import 'held_while_leaving.dart';
import 'pushed_page_ground.dart';

/// The shared PushPage route (AGENTS.md "Back Surface Types": PushPage).
/// Detail pages and Settings open with this and nothing else, so every
/// pushed page speaks the same back language.
///
/// Motion: shared-axis X like Android's in-window push (96 dp + fade), on the
/// expressive default spatial spring instead of a tween. Opening and closing
/// run the same spring through the route's own controller, so the HarmonyOS
/// back gesture / key (which has no progress, see harmony/README.md "Back")
/// commits through exactly the path the back button uses: Navigator.pop.
///
/// The page leaving is all but gone before the page coming in shows ([alphaOf], M3's shared axis): two pages are
/// never readable at once. The page underneath leaves the same way whatever its route is ([delegatedTransition]), so
/// the shell under a detail page fades too instead of standing there until the transition ends.
class YoinPushRoute<T> extends PageRoute<T> {
  YoinPushRoute({required this.builder, super.settings});

  final WidgetBuilder builder;

  /// Distance the pages travel along X (Android pane push, AOSP 96 dp).
  static const double travel = 96;

  /// The transition's progress over which the covered page fades out, and the page coming in fades in.
  static const double coveredGoneAt = 0.4;
  static const double enterFrom = 0.33;
  static const double enterFullAt = 0.85;

  /// A page's opacity at [enter] (its own transition) and [cover] (the transition of the page above it).
  static double alphaOf({required double enter, required double cover}) =>
      ((enter - enterFrom) / (enterFullAt - enterFrom)).clamp(0.0, 1.0) * (1 - (cover / coveredGoneAt).clamp(0.0, 1.0));

  /// The ground's opacity: all there before the page coming in shows on it, and still there under the page above
  /// until that one's ground (or, over the desktop stage, its content) has come.
  static double groundAlphaOf({required double enter, required double cover}) =>
      (enter / enterFrom).clamp(0.0, 1.0) * (1 - ((cover - enterFrom) / (enterFullAt - enterFrom)).clamp(0.0, 1.0));

  /// The page's own ground ([PushedPageGround] says it), laid still under the page while it slides.
  final ValueNotifier<BoxDecoration?> ground = ValueNotifier(null);

  @override
  bool get opaque => true;

  @override
  bool get maintainState => true;

  @override
  Color? get barrierColor => null;

  @override
  String? get barrierLabel => null;

  /// Unused while [createSimulation] drives the controller; kept positive for the framework's checks.
  @override
  Duration get transitionDuration => const Duration(milliseconds: 450);

  @override
  Simulation? createSimulation({required bool forward}) => SpringSimulation(
        YoinSprings.defaultSpatial,
        controller?.value ?? (forward ? 0 : 1),
        forward ? 1 : 0,
        controller?.velocity ?? 0,
        tolerance: const Tolerance(distance: 0.001, velocity: 0.01),
      );

  @override
  Widget buildPage(BuildContext context, Animation<double> animation, Animation<double> secondaryAnimation) =>
      Semantics(scopesRoute: true, explicitChildNodes: true, child: _PushedPage(
        animation: animation,
        secondaryAnimation: secondaryAnimation,
        child: builder(context),
      ));

  @override
  DelegatedTransitionBuilder? get delegatedTransition => _coverBelow;

  /// The page below another kind of route (the shell): it leaves as a pushed page does.
  static Widget? _coverBelow(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    bool allowSnapshotting,
    Widget? child,
  ) => _transition(context, kAlwaysCompleteAnimation, secondaryAnimation, child);

  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    if (MediaQuery.disableAnimationsOf(context)) return child;
    return CustomPaint(
      painter: PushedGroundPainter(ground: ground, enter: animation, cover: secondaryAnimation),
      child: _transition(context, animation, secondaryAnimation, child),
    );
  }

  static Widget _transition(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget? child,
  ) {
    if (MediaQuery.disableAnimationsOf(context)) return child ?? const SizedBox.shrink();
    return AnimatedBuilder(
      animation: Listenable.merge([animation, secondaryAnimation]),
      child: child,
      builder: (context, child) {
        final enter = animation.value;
        final cover = secondaryAnimation.value;
        final rtl = Directionality.of(context) == TextDirection.rtl ? -1.0 : 1.0;
        // Incoming: from +96 to 0. Covered: to −96.
        final dx = rtl * (travel * (1 - enter) - travel * cover);
        return Transform.translate(
          offset: Offset(dx, 0),
          child: Opacity(opacity: alphaOf(enter: enter, cover: cover), child: child),
        );
      },
    );
  }
}

/// The page keeps its layout while it leaves ([HeldWhileLeaving]): popped, or covered by the next page.
class _PushedPage extends StatefulWidget {
  const _PushedPage({required this.animation, required this.secondaryAnimation, required this.child});

  final Animation<double> animation;
  final Animation<double> secondaryAnimation;
  final Widget child;

  @override
  State<_PushedPage> createState() => _PushedPageState();
}

class _PushedPageState extends State<_PushedPage> {
  bool _leaving = false;

  @override
  void initState() {
    super.initState();
    widget.animation.addStatusListener(_onStatus);
    widget.secondaryAnimation.addStatusListener(_onStatus);
  }

  @override
  void dispose() {
    widget.animation.removeStatusListener(_onStatus);
    widget.secondaryAnimation.removeStatusListener(_onStatus);
    super.dispose();
  }

  void _onStatus(AnimationStatus _) {
    final leaving =
        widget.animation.status == AnimationStatus.reverse || widget.secondaryAnimation.status.isForwardOrCompleted;
    if (leaving != _leaving && mounted) setState(() => _leaving = leaving);
  }

  @override
  Widget build(BuildContext context) => HeldWhileLeaving(leaving: _leaving, child: widget.child);
}
