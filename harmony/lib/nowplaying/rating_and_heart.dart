import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/semantics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/expressive/expressive_shapes.dart';
import '../ui/component/expressive/expressive_surface_button.dart';
import '../ui/shapes/shape_path.dart';
import 'action_glow.dart';
import 'haptics.dart';
import 'now_playing_chrome.dart';
import 'nowplaying_strings.dart';
import 'sing_rating_column.dart';
import 'transport_signal.dart';

/// "7.4", a full 10 shows "10" (RatingFormat.kt).
String formatRating(double rating) => rating >= 10 ? '10' : rating.toStringAsFixed(1);

/// Rating at a vertical fraction (1 = top), in 0.1 steps.
double ratingAtFraction(double fraction) => (fraction.clamp(0.0, 1.0) * 100).round() / 10;

/// How long a still finger holds the bar before the clear button shows (a plain tap never shows it).
const Duration ratingClearArmDelay = Duration(milliseconds: 220);

/// How far around the clear button a finger still counts as on it (dp).
const double ratingClearSlop = 12;

/// How much the clear button swells under the finger.
const double _ratingClearOverSwell = 0.14;

/// Whether a finger at [point] lands on a drop zone laid out at [bounds], counting [slop] around it.
bool ratingClearHit(Rect? bounds, Offset point, {double slop = ratingClearSlop}) {
  if (bounds == null || bounds.isEmpty) return false;
  return bounds.inflate(slop).contains(point);
}

/// Shared drop-zone state between [RatingSlider] and [RatingClearSlot] (Android RatingClear.kt).
///
/// While a finger holds or drags the bar ([armed]), the heart under it morphs into a clear button;
/// [over] tracks whether the finger is over that button, and lifting there clears the rating
/// instead of committing a score.
class RatingClearTarget extends ChangeNotifier {
  bool _armed = false;
  bool _over = false;

  /// The clear button's bounds in global logical pixels (null until laid out).
  final GlobalRectProbe bounds = GlobalRectProbe();

  /// A finger has held or dragged the bar long enough to mean it: show the clear button.
  bool get armed => _armed;
  set armed(bool value) {
    if (_armed == value) return;
    _armed = value;
    notifyListeners();
  }

  /// The held finger is over the clear button: lifting it there clears the rating.
  bool get over => _over;
  set over(bool value) {
    if (_over == value) return;
    _over = value;
    notifyListeners();
  }

  /// Whether [pointGlobal] lands on the button, give or take [slop] around it.
  bool hit(Offset pointGlobal, {double slop = ratingClearSlop}) =>
      ratingClearHit(bounds.rect, pointGlobal, slop: slop);

  /// Resets [armed] and [over] when a press ends or is cancelled.
  void reset() {
    if (!_armed && !_over) return;
    _armed = false;
    _over = false;
    notifyListeners();
  }
}

/// One-pointer recognizer that wins the arena immediately on pointer DOWN, so Now Playing's
/// drag-to-dismiss never steals the rating gesture, and delivers exact down / move / up / cancel
/// events (with global and local coordinates and timestamps).
///
/// Sing's vocal level is dragged with the same recognizer.
class BarPointerRecognizer extends OneSequenceGestureRecognizer {
  BarPointerRecognizer({super.allowedButtonsFilter});

  void Function(PointerDownEvent event)? onDown;
  void Function(PointerMoveEvent event)? onMove;
  void Function(PointerUpEvent event)? onUp;
  void Function()? onCancel;

  int? _pointer;

  @override
  String get debugDescription => 'rating pointer';

  @override
  void addAllowedPointer(PointerDownEvent event) {
    if (_pointer != null) return;
    _pointer = event.pointer;
    startTrackingPointer(event.pointer, event.transform);
    resolve(GestureDisposition.accepted);
    onDown?.call(event);
  }

  @override
  void handleEvent(PointerEvent event) {
    if (event.pointer != _pointer) return;
    if (event is PointerMoveEvent) {
      onMove?.call(event);
    } else if (event is PointerUpEvent) {
      stopTrackingPointer(event.pointer);
      _pointer = null;
      onUp?.call(event);
    } else if (event is PointerCancelEvent) {
      stopTrackingPointer(event.pointer);
      _pointer = null;
      onCancel?.call();
    }
  }

  @override
  void didStopTrackingLastPointer(int pointer) {
    if (_pointer == pointer) _pointer = null;
  }

  @override
  void rejectGesture(int pointer) {
    super.rejectGesture(pointer);
    if (_pointer == pointer) {
      stopTrackingPointer(pointer);
      _pointer = null;
      onCancel?.call();
    }
  }
}

/// The vertical rating slider (RatingSlider.kt): a 48 dp stadium track,
/// filled from the bottom to rating / 10 on the Expressive default spatial
/// spring; the number at the top splits onSurfaceVariant / onPrimary along the
/// fill's capsule edge. Claims the pointer on down, shows a draft while held
/// (tick per 0.1), and commits only on lift. Unrated draws an empty bar and no
/// number. Dragging onto [clearTarget] clears back to unrated via [onClear]
/// instead of committing 0.0.
class RatingSlider extends StatefulWidget {
  const RatingSlider({
    super.key,
    required this.rating,
    required this.onCommit,
    required this.songKey,
    this.clearTarget,
    this.onClear,
  });

  final double? rating;
  final ValueChanged<double> onCommit;

  /// A new song cancels a held press without committing.
  final String songKey;

  /// Optional drop zone under the bar that clears the rating back to unrated.
  final RatingClearTarget? clearTarget;

  /// Called when lifted over [clearTarget] or invoked via the accessibility Clear rating action.
  final VoidCallback? onClear;

  @override
  State<RatingSlider> createState() => _RatingSliderState();
}

class _RatingSliderState extends State<RatingSlider> with TickerProviderStateMixin {
  late final SpringValue _fill = SpringValue(
    vsync: this,
    initial: (widget.rating ?? 0) / 10,
    spring: YoinSprings.defaultSpatial,
  );

  /// The number's visibility (1 shown): at rest only where the bar is long enough and rated, always while held.
  late final SpringValue _labelShown = SpringValue(
    vsync: this,
    initial: widget.rating == null ? 0 : 1,
    spring: YoinSprings.defaultEffects,
  );

  double? _labelTarget;
  String _lastLabel = '';
  bool _held = false;
  double? _draft;
  double? _committed;
  bool _clearedDraft = false;

  Timer? _armTimer;
  Offset? _downLocal;
  Duration? _downTime;
  double _trackHeight = 1;
  double _trackWidth = NowPlayingTokens.ratingBarWidth;

  /// Action lights (ActionGlow.kt): a column up the bar while held, a band
  /// across the room when the rating lands, a drain when it is cleared.
  final GlobalRectProbe _glowBounds = GlobalRectProbe();
  NowPlayingTransportSignal? _signal;

  @override
  void initState() {
    super.initState();
    if (widget.rating != null) _lastLabel = formatRating(widget.rating!);
    widget.clearTarget?.addListener(_onClearTargetChanged);
  }

  void _onClearTargetChanged() {
    if (!mounted) return;
    _sync();
    setState(() {});
  }

  void _glowHold(double value) {
    final signal = _signal;
    final b = _glowBounds.rect;
    if (signal == null || b == null) return;
    signal.glowHold.value = GlowHold(
      kind: GlowHoldKind.rating,
      pointRoot: ratingPoint(b, value, vertical: true, rtl: false),
      barRoot: b,
      value: value,
    );
  }

  void _glowLetGo() {
    final signal = _signal;
    if (signal != null && signal.glowHold.value?.kind == GlowHoldKind.rating) signal.glowHold.value = null;
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _signal = NowPlayingSignalScope.maybeOf(context);
  }

  @override
  void didUpdateWidget(RatingSlider oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.clearTarget != widget.clearTarget) {
      oldWidget.clearTarget?.removeListener(_onClearTargetChanged);
      widget.clearTarget?.addListener(_onClearTargetChanged);
    }
    if (oldWidget.songKey != widget.songKey) {
      // A new song cancels the press without a lift: its light and drop zone go too.
      _armTimer?.cancel();
      _armTimer = null;
      if (_held || _draft != null) _glowLetGo();
      oldWidget.clearTarget?.reset();
      widget.clearTarget?.reset();
      _held = false;
      _draft = null;
      _committed = null;
      _clearedDraft = false;
    }
    // The draft stays until the stored rating catches up (unless a finger is on the bar).
    if (!_held) {
      if (_committed != null && widget.rating == _committed) _committed = null;
      if (_clearedDraft && widget.rating == null) _clearedDraft = false;
    }
    _sync();
  }

  @override
  void dispose() {
    _armTimer?.cancel();
    widget.clearTarget?.removeListener(_onClearTargetChanged);
    _glowLetGo();
    _fill.dispose();
    _labelShown.dispose();
    super.dispose();
  }

  double? get _shown {
    if (widget.clearTarget?.over ?? false) return null;
    if (_draft != null) return _draft;
    if (_clearedDraft) return null;
    return _committed ?? widget.rating;
  }

  void _sync() {
    final shown = _shown;
    if (shown != null) _lastLabel = formatRating(shown);
    final target = (shown ?? 0) / 10;
    if (mounted && MediaQuery.disableAnimationsOf(context)) {
      _fill.snapTo(target);
    } else {
      _fill.animateTo(target);
    }
  }

  void _setFromLocal(Offset local) {
    final value = ratingAtFraction(1 - local.dy / _trackHeight);
    if (_draft != null && value != _draft) YoinHaptics.tick();
    if (value == _draft) return;
    setState(() {
      _draft = value;
      _clearedDraft = false;
    });
    _glowHold(value);
    _sync();
  }

  RatingClearTarget? get _activeClearTarget => widget.onClear == null ? null : widget.clearTarget;

  bool _trackOver(Offset local, Offset global) {
    final target = _activeClearTarget;
    if (target == null || !target.armed) return false;
    // On the bar is never the clear button: its bottom end is 0.0, a score.
    final onBar = local.dx >= 0 && local.dx <= _trackWidth && local.dy >= 0 && local.dy <= _trackHeight;
    final now = !onBar && target.hit(global);
    if (now != target.over) {
      target.over = now;
      now ? YoinHaptics.threshold() : YoinHaptics.lightTick();
    }
    return now;
  }

  void _maybeArm(Offset local, Duration timeStamp) {
    final target = _activeClearTarget;
    if (target == null || target.armed) return;
    final moved = _downLocal != null && (local - _downLocal!).distance > kTouchSlop;
    final heldLong = _downTime != null && (timeStamp - _downTime!) >= ratingClearArmDelay;
    if (moved || heldLong) {
      _armTimer?.cancel();
      _armTimer = null;
      target.armed = true;
    }
  }

  void _onDown(PointerDownEvent event) {
    _armTimer?.cancel();
    _armTimer = null;
    _activeClearTarget?.reset();
    _downLocal = event.localPosition;
    _downTime = event.timeStamp;
    _held = true;
    _draft = null;
    _clearedDraft = false;
    _setFromLocal(event.localPosition);
    final target = _activeClearTarget;
    if (target != null) {
      _armTimer = Timer(ratingClearArmDelay, () {
        if (!mounted || !_held) return;
        target.armed = true;
      });
    }
  }

  void _onMove(PointerMoveEvent event) {
    if (!_held) return;
    _maybeArm(event.localPosition, event.timeStamp);
    final over = _trackOver(event.localPosition, event.position);
    // Over the button the value holds; the bar previews empty.
    if (!over) _setFromLocal(event.localPosition);
  }

  void _onUp(PointerUpEvent event) {
    if (!_held) return;
    _armTimer?.cancel();
    _armTimer = null;
    _maybeArm(event.localPosition, event.timeStamp);
    final over = _trackOver(event.localPosition, event.position);
    _activeClearTarget?.reset();
    _held = false;
    _glowLetGo();
    if (over && widget.onClear != null) {
      YoinHaptics.confirm();
      _triggerClear();
      return;
    }
    // UP may carry movement that had no preceding MOVE.
    final value = ratingAtFraction(1 - event.localPosition.dy / _trackHeight);
    setState(() {
      _committed = value;
      _draft = null;
      _clearedDraft = false;
    });
    _sync();
    final b = _glowBounds.rect;
    if (b != null) {
      _signal?.glow(
        ratingGlowKind(value),
        Rect.fromCircle(center: ratingPoint(b, value, vertical: true, rtl: false), radius: 1),
        value: value,
      );
    }
    widget.onCommit(value);
  }

  void _onCancel() {
    _armTimer?.cancel();
    _armTimer = null;
    _activeClearTarget?.reset();
    _glowLetGo();
    if (!mounted) return;
    setState(() {
      _held = false;
      _draft = null;
    });
    _sync();
  }

  void _triggerClear() {
    final onClear = widget.onClear;
    if (onClear == null) return;
    _glowLetGo();
    setState(() {
      _draft = null;
      _committed = null;
      _clearedDraft = true;
    });
    _sync();
    final b = _glowBounds.rect;
    if (b != null) {
      _signal?.glow(
        ActionGlowKind.ratingClear,
        Rect.fromCircle(center: ratingPoint(b, 0, vertical: true, rtl: false), radius: 1),
        value: 0,
      );
    }
    onClear();
  }

  @override
  Widget build(BuildContext context) => ReportBounds(
    probe: _glowBounds,
    child: Builder(builder: _buildSlider),
  );

  Widget _buildSlider(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = NowPlayingStrings.of(context);
    final shown = _shown;
    if (shown != null) _lastLabel = formatRating(shown);
    return LayoutBuilder(
      builder: (context, constraints) {
        final height = constraints.maxHeight;
        _trackHeight = math.max(1, height);
        _trackWidth = NowPlayingTokens.ratingBarWidth;
        final labelRoom = NowPlayingChrome.ratingLabelFits(height, vertical: true);
        final labelTarget = shown != null && (labelRoom || _held) ? 1.0 : 0.0;
        if (labelTarget != _labelTarget) {
          final first = _labelTarget == null;
          _labelTarget = labelTarget;
          if (first) {
            _labelShown.snapTo(labelTarget);
          } else {
            WidgetsBinding.instance.addPostFrameCallback((_) {
              if (!mounted) return;
              if (MediaQuery.disableAnimationsOf(context)) {
                _labelShown.snapTo(_labelTarget ?? 0);
              } else {
                _labelShown.animateTo(_labelTarget ?? 0);
              }
            });
          }
        }
        final customActions = widget.onClear != null && widget.rating != null
            ? <CustomSemanticsAction, VoidCallback>{
                CustomSemanticsAction(label: strings.ratingClear): _triggerClear,
              }
            : null;
        return Semantics(
          container: true,
          slider: true,
          value: shown == null ? strings.ratingUnrated : strings.ratingState(formatRating(shown)),
          customSemanticsActions: customActions,
          child: RawGestureDetector(
            behavior: HitTestBehavior.opaque,
            gestures: {
              BarPointerRecognizer: GestureRecognizerFactoryWithHandlers<BarPointerRecognizer>(
                BarPointerRecognizer.new,
                (r) => r
                  ..onDown = _onDown
                  ..onMove = _onMove
                  ..onUp = _onUp
                  ..onCancel = _onCancel,
              ),
            },
            child: SizedBox(
              width: NowPlayingTokens.ratingBarWidth,
              child: AnimatedBuilder(
                animation: Listenable.merge([_fill.animation, _labelShown.animation]),
                builder: (context, _) {
                  final fill = _fill.value.clamp(0.0, 1.0);
                  final labelAlpha = _labelShown.value.clamp(0.0, 1.0);
                  final textStyle = Theme.of(context).textTheme.titleLarge!.copyWith(
                    fontFeatures: const [FontFeature.tabularFigures()],
                  );
                  return CustomPaint(
                    painter: RatingBarPainter(
                      fraction: fill,
                      trackColor: colors.surfaceContainerHighest,
                      fillColor: colors.primary,
                      label: _lastLabel,
                      labelAlpha: labelAlpha,
                      labelStyle: textStyle,
                      trackLabelColor: colors.onSurfaceVariant,
                      fillLabelColor: colors.onPrimary,
                      textDirection: Directionality.of(context),
                      textScaler: MediaQuery.textScalerOf(context),
                    ),
                    child: const SizedBox.expand(),
                  );
                },
              ),
            ),
          ),
        );
      },
    );
  }
}

RRect _verticalTrackRRect(Size size) =>
    RRect.fromRectAndRadius(Offset.zero & size, Radius.circular(math.min(size.width, size.height) / 2));

RRect _verticalFillRRect(Size size, double fraction) {
  final fillH = size.height * fraction.clamp(0.0, 1.0);
  final rect = Rect.fromLTWH(0, size.height - fillH, size.width, fillH);
  final radius = math.min(rect.width, rect.height) / 2;
  return RRect.fromRectAndRadius(rect, Radius.circular(radius));
}

/// The vertical fill's capsule geometry, intersected with the stadium track when the fill is
/// shorter than the bar's width (low ratings like 0.2), so no pixel ever extends outside the
/// track even before GPU clipping. The desktop bar's rising bar draws the same fill.
Path ratingVerticalFillPath(Size size, double fraction) {
  final f = fraction.clamp(0.0, 1.0);
  if (f <= 0 || size.isEmpty) return Path();
  final fill = _verticalFillRRect(size, f);
  final fillPath = Path()..addRRect(fill);
  if (fill.height >= size.width) return fillPath;
  final trackPath = Path()..addRRect(_verticalTrackRRect(size));
  return Path.combine(PathOperation.intersect, trackPath, fillPath);
}

/// The rating bar's drawing; Sing's vocal bar starts from it ([SingRatingBar]).
class RatingBarPainter extends CustomPainter {
  const RatingBarPainter({
    required this.fraction,
    required this.trackColor,
    required this.fillColor,
    required this.label,
    required this.labelAlpha,
    required this.labelStyle,
    required this.trackLabelColor,
    required this.fillLabelColor,
    required this.textDirection,
    required this.textScaler,
  });

  final double fraction;
  final Color trackColor;
  final Color fillColor;
  final String label;
  final double labelAlpha;
  final TextStyle labelStyle;
  final Color trackLabelColor;
  final Color fillLabelColor;
  final TextDirection textDirection;
  final TextScaler textScaler;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final trackRRect = _verticalTrackRRect(size);
    canvas.drawRRect(trackRRect, Paint()..color = trackColor);

    final fillPath = ratingVerticalFillPath(size, fraction);
    if (fraction > 0) {
      canvas.drawPath(fillPath, Paint()..color = fillColor);
    }

    if (labelAlpha > 0.001 && label.isNotEmpty) {
      TextPainter makeLabel(Color color) => TextPainter(
        text: TextSpan(
          text: label,
          style: labelStyle.copyWith(color: color),
        ),
        textAlign: TextAlign.center,
        textDirection: textDirection,
        textScaler: textScaler,
        maxLines: 1,
      )..layout(minWidth: 36, maxWidth: size.width);

      final trackTp = makeLabel(trackLabelColor.withValues(alpha: labelAlpha));
      final offset = Offset((size.width - trackTp.width) / 2, 8);
      trackTp.paint(canvas, offset);

      final fillTop = size.height * (1 - fraction.clamp(0.0, 1.0));
      if (fraction > 0 && fillTop < offset.dy + trackTp.height) {
        final fillRRect = _verticalFillRRect(size, fraction);
        canvas.save();
        if (fillRRect.height >= size.width) {
          canvas.clipRRect(fillRRect);
        } else {
          canvas.clipPath(fillPath);
        }
        makeLabel(fillLabelColor.withValues(alpha: labelAlpha)).paint(canvas, offset);
        canvas.restore();
      }
    }
  }

  @override
  bool shouldRepaint(RatingBarPainter old) =>
      old.fraction != fraction ||
      old.trackColor != trackColor ||
      old.fillColor != fillColor ||
      old.label != label ||
      old.labelAlpha != labelAlpha ||
      old.labelStyle != labelStyle ||
      old.trackLabelColor != trackLabelColor ||
      old.fillLabelColor != fillLabelColor ||
      old.textDirection != textDirection ||
      old.textScaler != textScaler;
}

/// The clear button's faces (Android RatingClearFaces): the heart's own fill at rest, a neutral
/// `surfaceContainerHighest` with an `onSurfaceVariant` trash can while the bar is only held, and
/// `error` / `onError` once the finger is over it (owner's 12-01 notes).
@immutable
final class RatingClearFaces {
  const RatingClearFaces({
    required this.heart,
    required this.armed,
    required this.armedIcon,
    required this.over,
    required this.overIcon,
  });

  factory RatingClearFaces.of(ColorScheme colors, {required bool hasHeart, required bool starred}) => RatingClearFaces(
    heart: hasHeart
        ? (starred ? colors.tertiary : colors.tertiaryContainer)
        : colors.surfaceContainerHighest.withValues(alpha: 0),
    armed: colors.surfaceContainerHighest,
    armedIcon: colors.onSurfaceVariant,
    over: colors.error,
    overIcon: colors.onError,
  );

  final Color heart, armed, armedIcon, over, overIcon;
}

/// The heart's place under the rating bar, with its clear-button morph (Android RatingClearSlot.kt).
///
/// While [target] is armed (a finger holds or drags the rating bar), [child] withdraws into a 44 dp
/// button that morphs from a circle into a rounded square in `surfaceContainerHighest`, a delete icon
/// growing in it. With the finger over it ([RatingClearTarget.over]) it swells by 14 %, fills with
/// `error` and morphs into a 9-sided cookie — lifting there clears. Reduced motion crossfades without
/// morph or swell ([RatingClearFaces]).
class RatingClearSlot extends StatefulWidget {
  const RatingClearSlot({
    super.key,
    required this.target,
    required this.starred,
    required this.child,
    this.hasHeart = true,
  });

  final RatingClearTarget? target;
  final bool starred;
  final Widget child;

  /// False when the song has no favorite button: the slot stays invisible at rest and fades in from
  /// a transparent armed face when armed.
  final bool hasHeart;

  @override
  State<RatingClearSlot> createState() => _RatingClearSlotState();
}

class _RatingClearSlotState extends State<RatingClearSlot> with TickerProviderStateMixin {
  static final Morph _toSquare = Morph(MaterialShapes.circle, MaterialShapes.square);
  static final Morph _toCookie = Morph(MaterialShapes.square, MaterialShapes.cookie9Sided);

  late final SpringValue _armed = SpringValue(
    vsync: this,
    initial: (widget.target?.armed ?? false) ? 1 : 0,
    spring: YoinSprings.defaultSpatial,
  );
  late final SpringValue _over = SpringValue(
    vsync: this,
    initial: (widget.target?.over ?? false) ? 1 : 0,
    spring: YoinSprings.fastSpatial,
  );

  @override
  void initState() {
    super.initState();
    widget.target?.addListener(_onTargetChanged);
  }

  @override
  void didUpdateWidget(RatingClearSlot oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.target != widget.target) {
      oldWidget.target?.removeListener(_onTargetChanged);
      widget.target?.addListener(_onTargetChanged);
      _onTargetChanged();
    }
  }

  @override
  void dispose() {
    widget.target?.removeListener(_onTargetChanged);
    _armed.dispose();
    _over.dispose();
    super.dispose();
  }

  void _onTargetChanged() {
    if (!mounted) return;
    final target = widget.target;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final armedTarget = (target?.armed ?? false) ? 1.0 : 0.0;
    final overTarget = (target?.over ?? false) ? 1.0 : 0.0;
    _armed
      ..spring = reduced ? YoinSprings.defaultEffects : YoinSprings.defaultSpatial
      ..animateTo(armedTarget);
    _over
      ..spring = reduced ? YoinSprings.fastEffects : YoinSprings.fastSpatial
      ..animateTo(overTarget);
    setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    final target = widget.target;
    if (target == null) return widget.child;
    final colors = Theme.of(context).colorScheme;
    final strings = NowPlayingStrings.of(context);
    final reduced = MediaQuery.disableAnimationsOf(context);
    final faces = RatingClearFaces.of(colors, hasHeart: widget.hasHeart, starred: widget.starred);

    return SizedBox.square(
      dimension: _heartTouchTarget,
      child: AnimatedBuilder(
        animation: Listenable.merge([_armed.animation, _over.animation]),
        builder: (context, child) {
          final a = _armed.value;
          final aClamped = a.clamp(0.0, 1.0);
          final o = _over.value;
          final oClamped = o.clamp(0.0, 1.0);
          final showing = a > 0.002 || target.armed;
          final swell = reduced ? 1.0 : 1.0 + _ratingClearOverSwell * o;
          final heartAlpha = (1.0 - aClamped * (reduced ? 1.0 : 2.2)).clamp(0.0, 1.0);
          final heartScale = reduced ? 1.0 : 1.0 - 0.4 * aClamped;

          return Stack(
            alignment: Alignment.center,
            clipBehavior: Clip.none,
            children: [
              // Drop-zone bounds reported continuously on the 44 dp button box.
              ReportBounds(
                probe: target.bounds,
                child: SizedBox.square(
                  dimension: NowPlayingTokens.heartSize,
                  child: showing
                      ? Transform.scale(
                          scale: swell,
                          child: Opacity(
                            opacity: reduced ? aClamped : 1.0,
                            child: CustomPaint(
                              painter: _RatingClearBodyPainter(
                                toSquare: _toSquare,
                                toCookie: _toCookie,
                                armed: aClamped,
                                over: oClamped,
                                morphs: !reduced,
                                color: lerpOklab(
                                  lerpOklab(faces.heart, faces.armed, aClamped),
                                  faces.over,
                                  oClamped,
                                ),
                              ),
                            ),
                          ),
                        )
                      : null,
                ),
              ),
              // The heart withdraws into the morphing button.
              IgnorePointer(
                ignoring: target.armed,
                child: Opacity(
                  opacity: heartAlpha,
                  child: Transform.scale(scale: heartScale, child: child),
                ),
              ),
              // Delete icon growing in over the button; turns onError when the finger is over it.
              if (showing)
                Semantics(
                  label: target.armed ? strings.ratingClearDrop : null,
                  child: SizedBox.square(
                    dimension: NowPlayingTokens.heartSize,
                    child: Opacity(
                      opacity: reduced ? aClamped : ((aClamped - 0.4) / 0.6).clamp(0.0, 1.0),
                      child: Transform.rotate(
                        angle: reduced ? 0.0 : (-24.0 * (1.0 - aClamped)) * math.pi / 180.0,
                        child: Transform.scale(
                          scale: reduced ? 1.0 : (0.5 + 0.5 * aClamped) * swell,
                          child: Stack(
                            alignment: Alignment.center,
                            children: [
                              ExcludeSemantics(
                                child: Icon(YoinSymbols.delete, size: _heartGlyph, color: faces.armedIcon),
                              ),
                              if (oClamped > 0.001)
                                ExcludeSemantics(
                                  child: Opacity(
                                    opacity: oClamped,
                                    child: Icon(YoinSymbols.delete, size: _heartGlyph, color: faces.overIcon),
                                  ),
                                ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
            ],
          );
        },
        child: widget.child,
      ),
    );
  }
}

class _RatingClearBodyPainter extends CustomPainter {
  const _RatingClearBodyPainter({
    required this.toSquare,
    required this.toCookie,
    required this.armed,
    required this.over,
    required this.morphs,
    required this.color,
  });

  final Morph toSquare;
  final Morph toCookie;
  final double armed;
  final double over;
  final bool morphs;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Offset.zero & size;
    final o = morphs ? over : 0.0;
    final path = o > 0.001
        ? morphOutline(toCookie, o, rect)
        : morphOutline(toSquare, morphs ? armed : 1.0, rect);
    canvas.drawPath(path, Paint()..color = color);
  }

  @override
  bool shouldRepaint(_RatingClearBodyPainter old) =>
      old.armed != armed || old.over != over || old.morphs != morphs || old.color != color;
}

/// Perceptual Oklab color blend (Björn Ottosson): green heart → red clear avoids muddy olive midpoints.
Color lerpOklab(Color a, Color b, double t) {
  final u = t.clamp(0.0, 1.0);
  if (u <= 0) return a;
  if (u >= 1) return b;
  final (la, oa, ba) = _srgbToOklab(a.r, a.g, a.b);
  final (lb, ob, bb) = _srgbToOklab(b.r, b.g, b.b);
  final (r, g, bl) = _oklabToSrgb(la + (lb - la) * u, oa + (ob - oa) * u, ba + (bb - ba) * u);
  final alpha = (a.a + (b.a - a.a) * u).clamp(0.0, 1.0);
  return Color.from(alpha: alpha, red: r, green: g, blue: bl);
}

double _srgbToLinear(double c) => c <= 0.04045 ? c / 12.92 : math.pow((c + 0.055) / 1.055, 2.4).toDouble();

double _linearToSrgb(double c) {
  final clamped = c.clamp(0.0, 1.0);
  return clamped <= 0.0031308 ? clamped * 12.92 : 1.055 * math.pow(clamped, 1.0 / 2.4).toDouble() - 0.055;
}

double _cbrt(double x) => x < 0 ? -math.pow(-x, 1.0 / 3.0).toDouble() : math.pow(x, 1.0 / 3.0).toDouble();

(double, double, double) _srgbToOklab(double r, double g, double b) {
  final lr = _srgbToLinear(r);
  final lg = _srgbToLinear(g);
  final lb = _srgbToLinear(b);
  final l = _cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb);
  final m = _cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb);
  final s = _cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb);
  return (
    0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
    1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
    0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
  );
}

(double, double, double) _oklabToSrgb(double L, double a, double b) {
  final l_ = L + 0.3963377774 * a + 0.2158037573 * b;
  final m_ = L - 0.1055613458 * a - 0.0638541728 * b;
  final s_ = L - 0.0894841775 * a - 1.2914855480 * b;
  final l = l_ * l_ * l_;
  final m = m_ * m_ * m_;
  final s = s_ * s_ * s_;
  return (
    _linearToSrgb(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
    _linearToSrgb(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
    _linearToSrgb(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s),
  );
}

/// The vertical rating bar and the favorite heart / clear-button drop zone stacked together.
class RatingColumn extends StatefulWidget {
  const RatingColumn({
    super.key,
    required this.rating,
    required this.songKey,
    required this.starred,
    required this.canFavorite,
    required this.onCommit,
    required this.onClear,
    required this.onToggleFavorite,
  });

  final double? rating;
  final String songKey;
  final bool starred;
  final bool canFavorite;
  final ValueChanged<double> onCommit;
  final VoidCallback onClear;
  final VoidCallback onToggleFavorite;

  @override
  State<RatingColumn> createState() => _RatingColumnState();
}

class _RatingColumnState extends State<RatingColumn> {
  final RatingClearTarget _clear = RatingClearTarget();

  @override
  void dispose() {
    _clear.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Column(
    children: [
      Expanded(
        child: SingRatingBar(
          rating: widget.rating,
          child: RatingSlider(
            rating: widget.rating,
            onCommit: widget.onCommit,
            songKey: widget.songKey,
            clearTarget: _clear,
            onClear: widget.onClear,
          ),
        ),
      ),
      const SizedBox(height: NowPlayingTokens.ratingToHeartGap),
      SingHeart(
        starred: widget.starred,
        hasHeart: widget.canFavorite,
        child: RatingClearSlot(
          target: _clear,
          starred: widget.starred,
          hasHeart: widget.canFavorite,
          child: widget.canFavorite
              ? FavoriteHeart(starred: widget.starred, onToggle: widget.onToggleFavorite)
              : const SizedBox.square(dimension: _heartTouchTarget),
        ),
      ),
      const SizedBox(height: NowPlayingTokens.heartBottomGap),
    ],
  );
}

/// The heart (FavoriteButton): a 44 dp circle, tertiaryContainer → tertiary
/// when starred, squishing 1 → 1.25 (star) / 1.15 (un-star) in 90 ms, then
/// springing back.
class FavoriteHeart extends StatefulWidget {
  const FavoriteHeart({super.key, required this.starred, required this.onToggle});

  final bool starred;
  final VoidCallback onToggle;

  @override
  State<FavoriteHeart> createState() => _FavoriteHeartState();
}

class _FavoriteHeartState extends State<FavoriteHeart> with TickerProviderStateMixin {
  late final SpringValue _on = SpringValue(
    vsync: this,
    initial: widget.starred ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  late final AnimationController _scale = AnimationController.unbounded(vsync: this, value: 1);

  /// The heart's bounds, for its action light (ActionGlow.kt FavoriteOn / Off).
  final GlobalRectProbe _glowBounds = GlobalRectProbe();

  @override
  void didUpdateWidget(FavoriteHeart oldWidget) {
    super.didUpdateWidget(oldWidget);
    _on.animateTo(widget.starred ? 1 : 0);
  }

  @override
  void dispose() {
    _on.dispose();
    _scale.dispose();
    super.dispose();
  }

  Future<void> _tap() async {
    final starring = !widget.starred;
    starring ? YoinHaptics.confirm() : YoinHaptics.tick();
    NowPlayingSignalScope.maybeOf(
      context,
    )?.glow(starring ? ActionGlowKind.favoriteOn : ActionGlowKind.favoriteOff, _glowBounds.rect);
    widget.onToggle();
    if (MediaQuery.disableAnimationsOf(context)) return;
    await _scale.animateTo(starring ? 1.25 : 1.15, duration: const Duration(milliseconds: 90));
    if (!mounted) return;
    _scale.animateWith(SpringSimulation(YoinSprings.standardDefaultSpatial, _scale.value, 1, _scale.velocity));
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = NowPlayingStrings.of(context);
    // 44 dp circle inside a 48 dp touch target (minimumTouchTarget); the
    // squish scales the circle, its ripple and glyph together (graphicsLayer
    // before clip in FavoriteButton). Round, no press morph.
    return SizedBox.square(
      dimension: _heartTouchTarget,
      child: ReportBounds(
        probe: _glowBounds,
        child: Center(
          child: AnimatedBuilder(
            animation: Listenable.merge([_on.animation, _scale]),
            builder: (context, _) {
              final on = _on.value.clamp(0.0, 1.0);
              final content = Color.lerp(colors.onTertiaryContainer, colors.onTertiary, on)!;
              return Transform.scale(
                scale: _scale.value,
                child: SizedBox.square(
                  dimension: NowPlayingTokens.heartSize,
                  child: ExpressiveSurfaceButton(
                    shapes: const InteractionShapes.fixed(CornerRadii.full),
                    height: NowPlayingTokens.heartSize,
                    color: Color.lerp(colors.tertiaryContainer, colors.tertiary, on)!,
                    contentColor: content,
                    semanticLabel: widget.starred ? strings.cdRemoveFavorite : strings.cdAddFavorite,
                    onTap: _tap,
                    child: Icon(
                      widget.starred ? YoinSymbols.favoriteFilled : YoinSymbols.favorite,
                      size: _heartGlyph,
                      color: content,
                    ),
                  ),
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}

const double _heartTouchTarget = 48;
const double _heartGlyph = 24;
