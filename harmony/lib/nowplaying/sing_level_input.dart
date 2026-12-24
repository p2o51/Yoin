import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

import '../sing/sing_controller.dart';
import '../sing/sing_gain_curve.dart';
import '../sing/sing_slide.dart';
import '../sing/sing_strings.dart';
import '../ui/component/desktop_input.dart';
import 'haptics.dart';
import 'rating_and_heart.dart' show BarPointerRecognizer;
import 'sing_scope.dart';

class _StepIntent extends Intent {
  const _StepIntent(this.direction);

  final int direction;
}

/// "34%".
String singPercent(double level) => '${(level * 100).round()}%';

/// The mouse wheel on the vocal level. A notch is 60 dp, but it may come in many small pieces, each too short to get
/// out of the snap at the default level: the pieces add up here, unsnapped.
class SingWheel {
  static const double _notch = 60;
  static const double _perNotch = 0.06;
  static const Duration _rest = Duration(milliseconds: 600);

  double _raw = 0;
  Duration? _last;

  /// The unsnapped level after the wheel moved [dy] (up is louder) at [time]. It never turns Sing off.
  double turn(double dy, Duration time, double level) {
    final last = _last;
    if (last == null || time - last > _rest) _raw = level;
    _last = time;
    return _raw = (_raw - dy / _notch * _perNotch).clamp(0.0, 1.0);
  }
}

/// Everything that moves the vocal level, over what draws it: a finger, the mouse and its wheel, the ↑ and ↓ keys, a
/// screen reader. [axis] is the way the bar fills. While [active] is false it only lets its child through.
class SingLevelInput extends StatefulWidget {
  const SingLevelInput({
    super.key,
    required this.ui,
    required this.active,
    required this.axis,
    required this.onDrag,
    this.exitZone = 0,
    this.relative = false,
    this.inset = 0,
    this.onTap,
    this.radius,
    required this.child,
  });

  final SingUi ui;
  final bool active;
  final Axis axis;

  /// While the level is held: how far it pulls past its top (0–1); null as it is let go. Not told when [active] ends
  /// under the finger.
  final ValueChanged<double?> onDrag;

  /// A tap on this much of the bar's start (the microphone) turns Sing off.
  final double exitZone;

  /// A finger moves the level from where it was instead of setting it where it is (the short capsule).
  final bool relative;

  /// How much of the bar's length a relative drag leaves out.
  final double inset;

  /// While not [active]: what Enter and Space do.
  final VoidCallback? onTap;
  final BorderRadius? radius;
  final Widget child;

  @override
  State<SingLevelInput> createState() => _SingLevelInputState();
}

class _SingLevelInputState extends State<SingLevelInput> {
  /// A finger that moved less than this tapped.
  static const double _tapSlop = 5;

  late final SingSlide _slide = SingSlide();
  final SingWheel _wheel = SingWheel();
  final FocusNode _focus = FocusNode();
  Offset? _down;
  Offset _from = Offset.zero;
  bool _moving = false;
  bool _absolute = false;

  /// The level this drag set last: more than one move can come before the next build.
  double _last = 0;

  bool get _vertical => widget.axis == Axis.vertical;

  double get _length {
    final size = context.size ?? Size.zero;
    return math.max(1, _vertical ? size.height : size.width);
  }

  @override
  void didUpdateWidget(SingLevelInput old) {
    super.didUpdateWidget(old);
    // Sing went off under the finger.
    if (old.active && !widget.active && _down != null) _down = null;
  }

  @override
  void dispose() {
    _focus.dispose();
    super.dispose();
  }

  void _onDown(PointerDownEvent e) {
    // The level a mouse has pressed is the one ↑ and ↓ then step.
    if (e.kind == PointerDeviceKind.mouse) _focus.requestFocus();
    _down = e.localPosition;
    _absolute = !widget.relative || e.kind == PointerDeviceKind.mouse;
    _moving = false;
    _last = widget.ui.state.position;
    _slide.begin(_last);
    if (_absolute && !_onExit(e.localPosition)) _start(e.localPosition);
  }

  bool _onExit(Offset at) => widget.exitZone > 0 && (_vertical ? _length - at.dy : at.dx) < widget.exitZone;

  void _start(Offset at) {
    _moving = true;
    // From where the finger went down: its first move can be a large one.
    _from = _down!;
    _move(at);
  }

  void _move(Offset at) {
    final length = _length;
    final step = _absolute
        ? _slide.at((_vertical ? length - at.dy : at.dx) / length, length)
        : _slide.drag(_vertical ? _from.dy - at.dy : at.dx - _from.dx, length - widget.inset);
    if (step.leave) {
      _down = null;
      YoinHaptics.confirm();
      widget.ui.onLevel(1);
      widget.onDrag(null);
      widget.ui.onExit();
      return;
    }
    widget.onDrag(step.pull);
    if (step.level == _last) return;
    _last = step.level;
    if (_last == SingGainCurve.defaultPosition) YoinHaptics.tick();
    widget.ui.onLevel(_last);
  }

  void _onMove(PointerMoveEvent e) {
    final down = _down;
    if (down == null) return;
    if (_moving) {
      _move(e.localPosition);
    } else if ((e.localPosition - down).distance >= _tapSlop) {
      _start(e.localPosition);
    }
  }

  void _onUp(PointerUpEvent e) {
    final down = _down;
    if (down == null) return;
    _onMove(PointerMoveEvent(position: e.localPosition));
    _down = null;
    widget.onDrag(null);
    if (!_moving && _onExit(down)) {
      YoinHaptics.contextClick();
      widget.ui.onExit();
    }
  }

  void _onCancel() {
    _down = null;
    if (mounted) widget.onDrag(null);
  }

  void _onSignal(PointerSignalEvent event) {
    if (event is! PointerScrollEvent || event.scrollDelta.dy == 0) return;
    GestureBinding.instance.pointerSignalResolver.register(event, (e) {
      widget.ui.onLevel(_wheel.turn((e as PointerScrollEvent).scrollDelta.dy, e.timeStamp, widget.ui.state.position));
    });
  }

  @override
  Widget build(BuildContext context) {
    final strings = SingStrings.of(context);
    final ui = widget.ui;
    final active = widget.active;
    final level = ui.state.position;
    // The same tree on and off, so the keyboard stays on it as the key opens.
    return YoinFocusRing(
      radius: widget.radius,
      child: FocusableActionDetector(
        focusNode: _focus,
        includeFocusSemantics: false,
        mouseCursor: SystemMouseCursors.click,
        shortcuts: active
            ? const {
                SingleActivator(LogicalKeyboardKey.arrowUp): _StepIntent(1),
                SingleActivator(LogicalKeyboardKey.arrowDown): _StepIntent(-1),
              }
            : const {},
        actions: {
          _StepIntent: CallbackAction<_StepIntent>(onInvoke: (i) => ui.onStep(i.direction)),
          ActivateIntent: CallbackAction<ActivateIntent>(
            onInvoke: (_) => active ? ui.onExit() : widget.onTap?.call(),
          ),
        },
        child: Listener(
          onPointerSignal: active ? _onSignal : null,
          child: Semantics(
            key: active ? const ValueKey('sing-level') : null,
            container: active,
            slider: active ? true : null,
            label: active ? strings.vocalVolume : null,
            value: active ? singPercent(level) : null,
            increasedValue: active ? singPercent(SingController.steppedFrom(level, 1)) : null,
            decreasedValue: active ? singPercent(SingController.steppedFrom(level, -1)) : null,
            onIncrease: active ? () => ui.onStep(1) : null,
            onDecrease: active ? () => ui.onStep(-1) : null,
            child: RawGestureDetector(
              behavior: active ? HitTestBehavior.opaque : HitTestBehavior.deferToChild,
              excludeFromSemantics: true,
              gestures: {
                if (active)
                  BarPointerRecognizer: GestureRecognizerFactoryWithHandlers<BarPointerRecognizer>(
                    () => BarPointerRecognizer(allowedButtonsFilter: (buttons) => buttons == kPrimaryButton),
                    (r) => r
                      ..onDown = _onDown
                      ..onMove = _onMove
                      ..onUp = _onUp
                      ..onCancel = _onCancel,
                  ),
              },
              child: widget.child,
            ),
          ),
        ),
      ),
    );
  }
}
