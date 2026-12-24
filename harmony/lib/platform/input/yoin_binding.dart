import 'package:flutter/widgets.dart';

import 'mouse_devices.dart';
import 'wheel_glide.dart';

/// The app's binding: a mouse wheel scrolls as a glide ([WheelGlide]), and is no second mouse ([MouseDevices]).
class YoinBinding extends WidgetsFlutterBinding {
  static YoinBinding? _instance;

  /// The system asks for less motion. flutter_ohos never says so itself: SystemReduceMotionScope does.
  static bool systemReducesMotion = false;

  static WidgetsBinding ensureInitialized() {
    if (_instance == null) YoinBinding();
    return WidgetsBinding.instance;
  }

  final MouseDevices _mice = MouseDevices();
  late final WheelGlide _wheel = WheelGlide(
    deliver: super.handlePointerEvent,
    onFrame: (callback) => scheduleFrameCallback(callback),
    reduceMotion: () => systemReducesMotion || platformDispatcher.accessibilityFeatures.disableAnimations,
  );

  @override
  void initInstances() {
    super.initInstances();
    _instance = this;
  }

  @override
  void handlePointerEvent(PointerEvent event) {
    if (_mice.drops(event)) return;
    if (!_wheel.take(event)) super.handlePointerEvent(event);
  }
}
