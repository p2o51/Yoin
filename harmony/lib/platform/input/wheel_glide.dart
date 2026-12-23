import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/widgets.dart';

/// The app's binding: a mouse wheel scrolls as a glide ([WheelGlide]).
class YoinBinding extends WidgetsFlutterBinding {
  static YoinBinding? _instance;

  static WidgetsBinding ensureInitialized() {
    if (_instance == null) YoinBinding();
    return WidgetsBinding.instance;
  }

  late final WheelGlide _wheel = WheelGlide(
    deliver: super.handlePointerEvent,
    onFrame: (callback) => scheduleFrameCallback(callback),
    reduceMotion: () => platformDispatcher.accessibilityFeatures.disableAnimations,
  );

  @override
  void initInstances() {
    super.initInstances();
    _instance = this;
  }

  @override
  void handlePointerEvent(PointerEvent event) {
    if (!_wheel.take(event)) super.handlePointerEvent(event);
  }
}

/// Turns a mouse wheel's notches into a glide. A notch comes as one large step (some 60 dp), which Flutter scrolls
/// in a single frame: on a computer every list and page jumped from place to place. Here the step is handed on over
/// the next frames, on a critically damped spring, so whatever is under the pointer scrolls there; another notch
/// adds to the way still to go and keeps the speed, one the other way turns round at once.
///
/// It works on the events, before anything reads them, so every scrollable has it and none knows. A trackpad's two
/// fingers come as a pan of their own and are not touched. A press, or reduced motion, ends the glide.
class WheelGlide {
  WheelGlide({required this.deliver, required this.onFrame, required this.reduceMotion});

  /// Hands an event on, as it would have been.
  final void Function(PointerEvent event) deliver;

  /// Asks for the next frame.
  final void Function(FrameCallback callback) onFrame;
  final ValueGetter<bool> reduceMotion;

  /// The spring's natural frequency (1/s), critically damped: nine tenths of a notch in about 160 ms.
  static const _omega = 24.0;

  /// Less than this left, or a step this small to begin with, goes at once.
  static const _least = 0.5;
  static const _smallStep = 4.0;

  PointerScrollEvent? _last;
  Offset _position = Offset.zero;
  Offset _left = Offset.zero;
  Offset _speed = Offset.zero;
  Duration? _at;
  bool _scheduled = false;

  /// Takes [event] over; false leaves it to go its own way.
  bool take(PointerEvent event) {
    if (event is PointerScrollEvent && event.kind == PointerDeviceKind.mouse) {
      if (reduceMotion()) {
        stop();
        return false;
      }
      if (_left == Offset.zero && event.scrollDelta.distance <= _smallStep) return false;
      if (_turns(event.scrollDelta)) stop();
      _last = event;
      _position = event.position;
      _left += event.scrollDelta;
      _schedule();
      return true;
    }
    if (event is PointerDownEvent || event is PointerPanZoomStartEvent || event is PointerScrollInertiaCancelEvent) {
      stop();
    } else if (event is PointerHoverEvent && event.kind == PointerDeviceKind.mouse) {
      _position = event.position;
    }
    return false;
  }

  void stop() {
    _left = Offset.zero;
    _speed = Offset.zero;
    _at = null;
  }

  bool _turns(Offset step) => step.dx * _left.dx + step.dy * _left.dy < 0;

  void _schedule() {
    if (_scheduled) return;
    _scheduled = true;
    onFrame(_frame);
  }

  void _frame(Duration now) {
    _scheduled = false;
    final event = _last;
    if (event == null || _left == Offset.zero) return;
    // The first frame after a rest moves already, as long as a frame lasts.
    final since = _at == null ? const Duration(microseconds: 16667) : now - _at!;
    _at = now;
    final dt = (since.inMicroseconds / Duration.microsecondsPerSecond).clamp(0.001, 0.05);
    final e = math.exp(-_omega * dt);
    // The way left, x, of a critically damped spring at speed v towards its end.
    final b = _left * _omega - _speed;
    final left = (_left + b * dt) * e;
    final speed = (_speed + b * (_omega * dt)) * e;
    final done = left.distance < _least || _left.dx * left.dx + _left.dy * left.dy < 0;
    final step = done ? _left : _left - left;
    if (done) {
      stop();
    } else {
      _left = left;
      _speed = speed;
      _schedule();
    }
    deliver(
      PointerScrollEvent(
        viewId: event.viewId,
        timeStamp: event.timeStamp,
        kind: event.kind,
        device: event.device,
        position: _position,
        scrollDelta: step,
        embedderId: event.embedderId,
      ),
    );
  }
}
