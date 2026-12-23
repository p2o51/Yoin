import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';

import '../sing/sing_controller.dart';
import '../platform/playback/playback_engine.dart' show SingPhase, SingReason;
import '../sing/sing_gain_curve.dart';
import '../sing/sing_strings.dart';
import '../theme/motion.dart';
import 'haptics.dart';
import 'sing_level_input.dart';
import 'sing_mic.dart';
import 'sing_scope.dart';

/// What the Sing key says it is, by what Sing is doing.
String singKeyLabel(SingUi ui, SingStrings strings) => switch (ui.state) {
  _ when ui.on => strings.vocalVolume,
  _ when ui.preparing => strings.preparing,
  SingState(enabled: true) => strings.exit,
  _ => strings.sing,
};

String singFailureText(SingReason? reason, SingStrings strings) => switch (reason) {
  SingReason.open || SingReason.noSource => strings.noSource,
  _ => strings.failed,
};

/// Hands [builder] how far the Sing key has opened into the capsule: 0 a key, 1 the vocal level. It opens a moment
/// after Sing is on, once the three bars have closed back into a microphone.
class SingOpening extends StatefulWidget {
  const SingOpening({super.key, required this.on, required this.builder});

  final bool on;
  final Widget Function(BuildContext context, double open) builder;

  @override
  State<SingOpening> createState() => _SingOpeningState();
}

class _SingOpeningState extends State<SingOpening> with SingleTickerProviderStateMixin {
  static const Duration _hold = Duration(milliseconds: 160);

  late final SpringValue _open = SpringValue(
    vsync: this,
    initial: widget.on ? 1 : 0,
    spring: YoinSprings.standardDefaultSpatial,
  );
  Timer? _wait;

  @override
  void didUpdateWidget(SingOpening old) {
    super.didUpdateWidget(old);
    if (old.on == widget.on) return;
    _wait?.cancel();
    if (MediaQuery.disableAnimationsOf(context)) {
      _open.snapTo(widget.on ? 1 : 0);
    } else if (widget.on) {
      _wait = Timer(_hold, () => _open.animateTo(1));
    } else {
      _open.animateTo(0);
    }
  }

  @override
  void dispose() {
    _wait?.cancel();
    _open.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _open.animation,
    builder: (context, _) => widget.builder(context, _open.value),
  );
}

/// The Sing key (Android SingCapsule): a microphone; three bars in its cradle while Sing gets ready; then, [open], a
/// capsule that fills to the vocal level, dragged left and right. Its microphone, or a pull past the right end,
/// turns Sing off. When Sing can't start it shakes and turns red for a moment.
class SingKey extends StatefulWidget {
  const SingKey({
    super.key,
    required this.ui,
    required this.open,
    required this.width,
    required this.size,
    this.corner = 0.31,
    this.iconSize = 24,
    this.color,
    this.contentColor,
    this.trackColor,
    this.flash = const Duration(milliseconds: 220),
  });

  final SingUi ui;

  /// From [SingOpening]; a spring, so it may run past 1.
  final double open;
  final double width;

  /// The key's side, and the capsule's height.
  final double size;

  /// The closed key's corner, as a share of [size].
  final double corner;
  final double iconSize;

  /// The closed key's colours (primaryContainer and what goes on it) and the open capsule's track.
  final Color? color;
  final Color? contentColor;
  final Color? trackColor;

  /// How long it stays red when Sing can't start.
  final Duration flash;

  @override
  State<SingKey> createState() => _SingKeyState();
}

class _SingKeyState extends State<SingKey> with TickerProviderStateMixin {
  static const double _shakeBy = 6;

  /// How long a screen reader finds the reason on the key.
  static const Duration _reasonStays = Duration(seconds: 5);

  late final SpringValue _level = SpringValue(
    vsync: this,
    initial: widget.ui.state.position,
    spring: YoinSprings.standardFastSpatial,
  );
  late final SpringValue _pull = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  late final SpringValue _error = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  late final SpringValue _shake = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  late final SingMicBeat _beat = SingMicBeat(vsync: this);
  late final Listenable _moves = Listenable.merge([
    _level.animation,
    _pull.animation,
    _error.animation,
    _shake.animation,
    _beat.listenable,
  ]);
  bool _held = false;
  Timer? _calm;
  Timer? _forget;

  /// Why Sing just stopped.
  String? _why;

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _beat.run(widget.ui.preparing, reduced: _reduced);
  }

  @override
  void didUpdateWidget(SingKey old) {
    super.didUpdateWidget(old);
    final now = widget.ui.state, was = old.ui.state;
    _beat.run(widget.ui.preparing, reduced: _reduced);
    // Sing going off puts a level at the top back to the default: not while the capsule still shows it.
    if (widget.ui.state.enabled || widget.open <= 0) {
      _held || _reduced || widget.open <= 0 ? _level.snapTo(now.position) : _level.animateTo(now.position);
    }
    // Sing stopped under the finger.
    if (!widget.ui.on && _held) _onDrag(null);
    if (now.enabled) _why = null;
    if (now.failures > was.failures) _fail(now.failure);
  }

  void _fail(SingReason? reason) {
    YoinHaptics.reject();
    final text = singFailureText(reason, SingStrings.of(context));
    unawaited(SemanticsService.sendAnnouncement(View.of(context), text, Directionality.of(context)));
    _calm?.cancel();
    _reduced ? _error.snapTo(1) : _error.animateTo(1);
    _why = text;
    _forget?.cancel();
    _forget = Timer(_reasonStays, () => setState(() => _why = null));
    _calm = Timer(widget.flash, () => _reduced ? _error.snapTo(0) : _error.animateTo(0));
    if (_reduced) return;
    _shake
      ..snapTo(_shakeBy)
      ..animateTo(0);
  }

  void _onDrag(double? pull) {
    _held = pull != null;
    pull == null && !_reduced ? _pull.animateTo(0) : _pull.snapTo(pull ?? 0);
  }

  void _tap() {
    YoinHaptics.contextClick();
    widget.ui.state.enabled ? widget.ui.onExit() : widget.ui.onEnter();
  }

  @override
  void dispose() {
    _calm?.cancel();
    _forget?.cancel();
    _level.dispose();
    _pull.dispose();
    _error.dispose();
    _shake.dispose();
    _beat.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = SingStrings.of(context);
    final ui = widget.ui;
    final on = ui.on;
    final open = widget.open.clamp(0.0, 1.0);
    final size = widget.size;
    final exitZone = singMicZone(size);
    final radius = BorderRadius.circular(lerpDouble(size * widget.corner, size / 2, open)!);
    final face = AnimatedBuilder(
      animation: _moves,
      builder: (context, child) => Transform.translate(
        offset: Offset(_shake.value + 6 * _pull.value, 0),
        child: CustomPaint(
          painter: SingKeyPainter(
            open: open,
            level: _level.value.clamp(0.0, 1.0),
            error: _error.value.clamp(0.0, 1.0),
            radius: radius,
            iconSize: widget.iconSize,
            color: widget.color ?? colors.primaryContainer,
            content: widget.contentColor ?? colors.onPrimaryContainer,
            track: widget.trackColor ?? colors.surfaceContainerHighest,
            onTrack: colors.onSurfaceVariant,
            fill: colors.primary,
            onFill: colors.onPrimary,
            errorColor: colors.errorContainer,
            onError: colors.onErrorContainer,
            beat: _beat,
          ),
          child: child,
        ),
      ),
      child: on
          ? null
          : Material(
              type: MaterialType.transparency,
              child: InkWell(
                key: const ValueKey('sing-key'),
                borderRadius: radius,
                canRequestFocus: false,
                excludeFromSemantics: true,
                onTap: _tap,
              ),
            ),
    );
    return SizedBox(
      width: widget.width,
      height: size,
      child: Stack(
        fit: StackFit.expand,
        children: [
          Semantics(
            container: !on,
            button: on ? null : true,
            label: on ? null : singKeyLabel(ui, strings),
            hint: on ? null : _why,
            onTap: on ? null : _tap,
            child: SingLevelInput(
              ui: ui,
              active: on,
              axis: Axis.horizontal,
              relative: true,
              inset: 16,
              exitZone: exitZone,
              onDrag: _onDrag,
              onTap: _tap,
              radius: radius,
              child: face,
            ),
          ),
          // The microphone in the capsule, for a screen reader: its own button.
          if (on)
            PositionedDirectional(
              start: 0,
              top: 0,
              bottom: 0,
              width: exitZone,
              child: Semantics(
                key: const ValueKey('sing-exit'),
                container: true,
                button: true,
                label: strings.exit,
                onTap: ui.onExit,
                child: const SizedBox.expand(),
              ),
            ),
        ],
      ),
    );
  }
}

/// How much of the open capsule, [size] tall, is its microphone.
double singMicZone(double size) => math.min(34, size * 34 / 48);

/// The key and the capsule it opens into, in one drawing.
class SingKeyPainter extends CustomPainter {
  SingKeyPainter({
    required this.open,
    required this.level,
    required this.error,
    required this.radius,
    required this.iconSize,
    required this.color,
    required this.content,
    required this.track,
    required this.onTrack,
    required this.fill,
    required this.onFill,
    required this.errorColor,
    required this.onError,
    required this.beat,
  });

  final double open, level, error, iconSize;
  final BorderRadius radius;
  final Color color, content, track, onTrack, fill, onFill, errorColor, onError;
  final SingMicBeat beat;

  static const double _notchFillAlpha = 0.48;
  static const double _notchTrackAlpha = 0.36;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final h = size.height;
    final zone = singMicZone(h);
    final shape = radius.toRRect(Offset.zero & size);
    final body = Color.lerp(Color.lerp(color, track, open), errorColor, error)!;
    if (body.a > 0) canvas.drawRRect(shape, Paint()..color = body);

    // The fill comes in early in the opening: halfway between two colours the microphone would be lost in it.
    final shown = math.min(1.0, open * 3);
    final edge = size.width * level;
    final filled = Rect.fromLTRB(0, 0, edge, h);
    if (open > 0.001 && edge > 0) {
      canvas
        ..save()
        ..clipRRect(shape)
        ..drawRect(filled, Paint()..color = fill.withValues(alpha: fill.a * shown))
        ..restore();
    }
    final x = math.max(zone, size.width * SingGainCurve.defaultPosition);
    // The fill's own edge marks it while it stands there.
    if (open > 0.001 && (x - edge).abs() > 2) {
      final notch = RRect.fromRectAndRadius(
        Rect.fromCenter(center: Offset(x, h / 2), width: 2, height: math.min(10, h * 10 / 48)),
        const Radius.circular(1),
      );
      final ink = x < edge
          ? onFill.withValues(alpha: _notchFillAlpha * open)
          : onTrack.withValues(alpha: _notchTrackAlpha * open);
      canvas.drawRRect(notch, Paint()..color = ink);
    }

    final center = Offset(lerpDouble(h / 2, zone / 2 + 1, open)!, h / 2);
    final mic = lerpDouble(iconSize, math.min(18, iconSize), open)!;
    final plain = Color.lerp(content, onError, error)!;
    void draw(Rect clip, Color ink) {
      canvas
        ..save()
        ..clipRect(clip);
      SingMicArt.mic(canvas, center, mic, ink, beat);
      canvas.restore();
    }

    if (open <= 0.001) {
      SingMicArt.mic(canvas, center, mic, plain, beat);
      return;
    }
    // Two-tone where the fill's edge crosses it.
    draw(Rect.fromLTRB(edge, 0, math.max(edge, size.width), h), Color.lerp(plain, onTrack, shown)!);
    if (edge > 0) draw(filled, Color.lerp(plain, onFill, shown)!);
  }

  @override
  bool shouldRepaint(SingKeyPainter old) => true;
}
