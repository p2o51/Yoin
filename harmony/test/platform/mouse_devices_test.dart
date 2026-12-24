import 'package:flutter/gestures.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/platform/input/mouse_devices.dart';

const _mouse = PointerDeviceKind.mouse;

void main() {
  test('should_dropTheWheelsOwnMouse_when_itIsTurned', () {
    final mice = MouseDevices();
    // The mouse itself, as HarmonyOS reports it.
    mice.drops(const PointerAddedEvent(kind: _mouse, device: -104));
    expect(mice.drops(const PointerHoverEvent(kind: _mouse, device: -104)), isFalse);
    // Its wheel, turned: the engine brings a second mouse in, moves it there, then scrolls.
    expect(mice.drops(const PointerAddedEvent(kind: _mouse, device: 7)), isTrue);
    expect(mice.drops(const PointerHoverEvent(kind: _mouse, device: 7, synthesized: true)), isTrue);
    expect(mice.drops(const PointerScrollEvent(device: 7, scrollDelta: Offset(0, 60))), isFalse);
    expect(mice.drops(const PointerHoverEvent(kind: _mouse, device: -104)), isFalse);
  });

  test('should_keepAMouse_when_itMovesOrPresses', () {
    final mice = MouseDevices();
    expect(mice.drops(const PointerHoverEvent(kind: _mouse, device: 1)), isFalse);
    expect(mice.drops(const PointerHoverEvent(kind: _mouse, device: 1, synthesized: true)), isFalse);
    expect(mice.drops(const PointerDownEvent(kind: _mouse, device: 2)), isFalse);
    expect(mice.drops(const PointerRemovedEvent(kind: _mouse, device: 1)), isFalse);
    expect(mice.drops(const PointerRemovedEvent(kind: _mouse, device: 1)), isTrue, reason: 'gone already');
  });

  test('should_leaveFingersAlone_when_theyTouch', () {
    final mice = MouseDevices();
    expect(mice.drops(const PointerAddedEvent(device: 3)), isFalse);
    expect(mice.drops(const PointerRemovedEvent(device: 3)), isFalse);
  });
}
