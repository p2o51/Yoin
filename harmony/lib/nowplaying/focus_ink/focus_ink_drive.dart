import 'dart:math' as math;

import 'package:flutter/widgets.dart';

import '../overlay_controller.dart';

/// Whatever opens and closes Focus over the ink: the touch player's overlay, or the desktop shell. It tells its
/// listeners when [asked] or [offered] changes.
abstract interface class FocusInkDrive implements Listenable {
  /// The app's own progress into Focus: the ink's stand-in follows it.
  Animation<double> get focus;

  /// Focus is wanted open.
  bool get asked;

  /// There can be a Focus here.
  bool get offered;

  /// What [dismissedAfter] is read from.
  List<Listenable> get dismissing;

  /// How far what holds Focus is on its way out of the window, having been [before].
  double dismissedAfter(double before);
}

/// The touch player's.
class OverlayFocusDrive implements FocusInkDrive {
  const OverlayFocusDrive(this.controller);

  final NowPlayingOverlayController controller;

  @override
  Animation<double> get focus => controller.focus.animation;
  @override
  bool get asked => controller.stage == NowPlayingStage.immersive;
  @override
  bool get offered => controller.focusOffered;
  @override
  List<Listenable> get dismissing => [
    controller.dragDy.animation,
    controller.dragDx.animation,
    controller.open.animation,
  ];

  @override
  double dismissedAfter(double before) => controller.focusLeavesWhole
      ? 0
      : controller.expanded
      ? math.max(controller.dismissFraction, controller.panelDismissFraction)
      : math.max(before, 1 - controller.open.value.clamp(0.0, 1.0));

  @override
  void addListener(VoidCallback listener) => controller.addListener(listener);
  @override
  void removeListener(VoidCallback listener) => controller.removeListener(listener);
}
