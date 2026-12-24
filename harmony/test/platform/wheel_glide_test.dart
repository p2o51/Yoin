import 'package:flutter/gestures.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/platform/input/wheel_glide.dart';

class _Desk {
  _Desk({this.reduced = false}) {
    glide = WheelGlide(deliver: steps.add, onFrame: (c) => _next = c, reduceMotion: () => reduced, turnedSideways: () => shift);
  }

  final bool reduced;
  bool shift = false;
  final List<PointerEvent> steps = [];
  late final WheelGlide glide;
  FrameCallback? _next;
  Duration _now = const Duration(seconds: 5);

  bool notch(double dy, {PointerDeviceKind kind = PointerDeviceKind.mouse, Offset at = const Offset(50, 50)}) =>
      glide.take(PointerScrollEvent(kind: kind, position: at, scrollDelta: Offset(0, dy)));

  /// Runs up to [count] frames; returns how many had work.
  int frames(int count) {
    var ran = 0;
    for (var i = 0; i < count; i++) {
      _now += const Duration(microseconds: 16667);
      final callback = _next;
      _next = null;
      if (callback == null) continue;
      callback(_now);
      ran++;
    }
    return ran;
  }

  List<double> get dy => [for (final s in steps) (s as PointerScrollEvent).scrollDelta.dy];
  double get sum => dy.fold(0, (a, b) => a + b);
}

void main() {
  test('should_spreadTheStepOverFrames_when_wheelNotches', () {
    final desk = _Desk();
    expect(desk.notch(60), isTrue);
    expect(desk.steps, isEmpty, reason: 'nothing jumps with the event itself');
    final ran = desk.frames(60);
    expect(ran, inInclusiveRange(8, 30), reason: 'a short glide, then rest');
    expect(desk.sum, closeTo(60, 0.001), reason: 'as far as the notch asked');
    expect(desk.dy.every((d) => d > 0 && d < 30), isTrue, reason: '${desk.dy}');
    expect(desk.frames(5), 0, reason: 'no frames at rest');
  });

  test('should_addUp_when_notchesFollowEachOther', () {
    final desk = _Desk()..notch(60);
    desk.frames(3);
    final before = desk.dy.last;
    desk.notch(60);
    desk.frames(1);
    expect(desk.dy.last, greaterThan(before * 0.9), reason: 'keeps its speed');
    desk.frames(80);
    expect(desk.sum, closeTo(120, 0.001));
  });

  test('should_turnAtOnce_when_wheelGoesTheOtherWay', () {
    final desk = _Desk()..notch(180);
    desk.frames(3);
    desk.notch(-60);
    desk.frames(1);
    expect(desk.dy.last, lessThan(0));
  });

  test('should_stop_when_shiftIsLetGo', () {
    final desk = _Desk()..shift = true;
    desk.notch(60);
    desk.frames(3);
    final sideways = desk.steps.length;
    desk.shift = false;
    desk.frames(30);
    expect(desk.steps.length, sideways, reason: 'the rest would scroll the page behind');
  });

  test('should_stop_when_pressed', () {
    final desk = _Desk()..notch(180);
    desk.frames(2);
    final count = desk.steps.length;
    expect(desk.glide.take(const PointerDownEvent()), isFalse);
    desk.frames(20);
    expect(desk.steps, hasLength(count));
  });

  test('should_scrollUnderThePointer_when_itMovesDuringTheGlide', () {
    final desk = _Desk()..notch(60);
    desk.frames(1);
    desk.glide.take(const PointerHoverEvent(kind: PointerDeviceKind.mouse, position: Offset(300, 200)));
    desk.frames(1);
    expect(desk.steps.last.position, const Offset(300, 200));
  });

  test('should_leaveTheEventAlone_when_trackpadOrSmallOrReducedMotion', () {
    expect(_Desk().notch(60, kind: PointerDeviceKind.trackpad), isFalse);
    expect(_Desk().notch(3), isFalse, reason: 'a fine wheel is smooth already');
    expect(_Desk(reduced: true).notch(60), isFalse);
  });

  testWidgets('should_moveAListByTheWholeNotch_when_itsStepsAreHandedOn', (tester) async {
    final controller = ScrollController();
    addTearDown(controller.dispose);
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: ListView(controller: controller, children: const [SizedBox(height: 5000)]),
      ),
    );
    final glide = WheelGlide(
      deliver: tester.binding.handlePointerEvent,
      onFrame: tester.binding.scheduleFrameCallback,
      reduceMotion: () => false,
    );
    glide.take(const PointerScrollEvent(position: Offset(100, 100), scrollDelta: Offset(0, 60)));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 16));
    expect(controller.offset, inExclusiveRange(0, 40));
    await tester.pump(const Duration(milliseconds: 16));
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(controller.offset, closeTo(60, 0.001));
  });
}
