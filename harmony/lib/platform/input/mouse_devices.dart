import 'package:flutter/gestures.dart';

/// Keeps one mouse where the engine reports two. HarmonyOS moves the mouse as one device and turns its wheel as
/// another, and the engine brings the wheel's in as a mouse of its own, standing where it was turned. It never moves
/// on: whatever is there stayed hovered for good (a grey row, a lit entry in a menu that opens over it).
class MouseDevices {
  /// The devices that have moved or pressed.
  final Set<int> _real = {};

  /// Whether [event] only stands in for the wheel's own device, and is to be dropped.
  bool drops(PointerEvent event) {
    if (event.kind != PointerDeviceKind.mouse || event is PointerSignalEvent) return false;
    // A mouse's arrival says nothing its first move doesn't.
    if (event is PointerAddedEvent) return !_real.contains(event.device);
    if (event is PointerRemovedEvent) return !_real.remove(event.device);
    if (event is PointerHoverEvent && event.synthesized) return !_real.contains(event.device);
    _real.add(event.device);
    return false;
  }
}
