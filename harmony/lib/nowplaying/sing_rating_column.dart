import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';

import '../sing/sing_gain_curve.dart';
import '../sing/sing_strings.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import 'haptics.dart';
import 'now_playing_chrome.dart';
import 'rating_and_heart.dart';
import 'sing_level_input.dart';
import 'sing_mic.dart';
import 'sing_scope.dart';

/// Whether the rating column carries Sing now: it is on and the lyric keys, its first place, are not on screen.
SingUi? _here(BuildContext context) {
  final scope = SingScope.maybeOf(context);
  return scope == null || scope.lyricKeys ? null : scope.ui;
}

/// The rating bar, which turns into the vocal level while Sing is on and the lyric keys are away (Android
/// SingAwareRatingBarSlot): the fill glides from the score to the level, the score gives its place to a microphone.
class SingRatingBar extends StatefulWidget {
  const SingRatingBar({super.key, required this.rating, required this.child});

  final double? rating;

  /// The rating slider, always there; under the vocal bar it takes no touch and says nothing.
  final Widget child;

  @override
  State<SingRatingBar> createState() => _SingRatingBarState();
}

class _SingRatingBarState extends State<SingRatingBar> with TickerProviderStateMixin {
  late final SpringValue _turn = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _level = SpringValue(
    vsync: this,
    initial: SingGainCurve.defaultPosition,
    spring: YoinSprings.standardFastSpatial,
  );
  late final SpringValue _pull = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  bool _on = false;
  bool _held = false;

  /// Sing as last seen here: the bar still draws its way back to the score.
  SingUi? _ui;

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final ui = _here(context);
    final on = ui?.on ?? false;
    if (on) {
      _ui = ui;
      final level = ui!.state.position;
      _held || _reduced || !_on ? _level.snapTo(level) : _level.animateTo(level);
    }
    if (on == _on) return;
    _on = on;
    if (!on && _held) _onDrag(null);
    _reduced ? _turn.snapTo(on ? 1 : 0) : _turn.animateTo(on ? 1 : 0);
  }

  void _onDrag(double? pull) {
    _held = pull != null;
    pull == null && !_reduced ? _pull.animateTo(0) : _pull.snapTo(pull ?? 0);
  }

  @override
  void dispose() {
    _turn.dispose();
    _level.dispose();
    _pull.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _turn.animation,
    child: widget.child,
    builder: (context, child) {
      final showing = _on || _turn.value.abs() > 0.002;
      return Stack(
        fit: StackFit.passthrough,
        alignment: Alignment.center,
        children: [
          ExcludeFocus(
            excluding: showing,
            child: ExcludeSemantics(
              excluding: showing,
              child: Visibility.maintain(visible: !showing, child: child!),
            ),
          ),
          if (showing) Positioned.fill(child: _vocal(context, _ui!)),
        ],
      );
    },
  );

  Widget _vocal(BuildContext context, SingUi ui) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Center(
      child: SizedBox(
        width: NowPlayingTokens.ratingBarWidth,
        height: double.infinity,
        child: SingLevelInput(
          ui: ui,
          active: _on,
          axis: Axis.vertical,
          onDrag: _onDrag,
          child: LayoutBuilder(
            builder: (context, constraints) => AnimatedBuilder(
              animation: Listenable.merge([_turn.animation, _level.animation, _pull.animation]),
              builder: (context, _) {
                final turn = _turn.value;
                final rating = widget.rating;
                return Transform.translate(
                  offset: Offset(0, -6 * _pull.value),
                  child: CustomPaint(
                    painter: RatingBarPainter(
                      fraction: lerpDouble((rating ?? 0) / 10, _level.value, turn)!.clamp(0.0, 1.0),
                      trackColor: colors.surfaceContainerHighest,
                      fillColor: colors.primary,
                      label: rating == null ? '' : formatRating(rating),
                      labelAlpha: NowPlayingChrome.ratingLabelFits(constraints.maxHeight, vertical: true)
                          ? (1 - turn * 2).clamp(0.0, 1.0)
                          : 0,
                      labelStyle: theme.textTheme.titleLarge!.copyWith(
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                      trackLabelColor: colors.onSurfaceVariant,
                      fillLabelColor: colors.onPrimary,
                      textDirection: Directionality.of(context),
                      textScaler: MediaQuery.textScalerOf(context),
                    ),
                    foregroundPainter: _VocalMarks(
                      turn: turn.clamp(0.0, 1.0),
                      level: _level.value.clamp(0.0, 1.0),
                      onTrack: colors.onSurfaceVariant,
                      onFill: colors.onPrimary,
                    ),
                    child: const SizedBox.expand(),
                  ),
                );
              },
            ),
          ),
        ),
      ),
    );
  }
}

/// The vocal bar's microphone, where the score was, and the notch at the default level.
class _VocalMarks extends CustomPainter {
  const _VocalMarks({required this.turn, required this.level, required this.onTrack, required this.onFill});

  final double turn, level;
  final Color onTrack, onFill;

  static const double _mic = 20;
  static const double _micCenter = 24;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final edge = size.height * (1 - level);
    final y = size.height - math.max(16.0, size.height * SingGainCurve.defaultPosition);
    // The fill's own edge marks it while it stands there.
    if ((y - edge).abs() > 2) {
      final notch = Rect.fromCenter(center: Offset(size.width / 2, y), width: 12, height: 2);
      canvas.drawRRect(
        RRect.fromRectAndRadius(notch, const Radius.circular(1)),
        Paint()..color = y > edge ? onFill.withValues(alpha: 0.48 * turn) : onTrack.withValues(alpha: 0.34 * turn),
      );
    }
    // A bar too short for both keeps the notch.
    if (size.height < _micCenter * 2) return;
    final center = Offset(size.width / 2, _micCenter + 12 * (1 - turn));
    void draw(double top, double bottom, Color ink) {
      if (bottom <= top) return;
      canvas
        ..save()
        ..clipRect(Rect.fromLTRB(0, top, size.width, bottom));
      SingMicArt.mic(canvas, center, _mic * lerpDouble(0.72, 1, turn)!, ink.withValues(alpha: turn), null);
      canvas.restore();
    }

    draw(0, edge, onTrack);
    draw(edge, size.height, onFill);
  }

  @override
  bool shouldRepaint(_VocalMarks old) =>
      old.turn != turn || old.level != level || old.onTrack != onTrack || old.onFill != onFill;
}

/// The heart, which turns into the key that leaves Sing while Sing is on (or getting ready) and the lyric keys are
/// away (Android SingAwareFavoriteSlot): the heart's outline becomes the microphone's, crossed out.
class SingHeart extends StatefulWidget {
  const SingHeart({super.key, required this.starred, required this.hasHeart, required this.child});

  final bool starred;
  final bool hasHeart;
  final Widget child;

  @override
  State<SingHeart> createState() => _SingHeartState();
}

class _SingHeartState extends State<SingHeart> with TickerProviderStateMixin {
  /// After Sing has gone off the heart takes no touch for this long: the second tap of two was meant for the exit,
  /// which stood in the same place.
  static const Duration _guard = Duration(milliseconds: 600);
  late final SpringValue _turn = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _slash = SpringValue(vsync: this, initial: 0, spring: YoinSprings.standardDefaultSpatial);
  late final SingMicBeat _beat = SingMicBeat(vsync: this);
  bool _shown = false;
  Timer? _guarded;
  SingUi? _ui;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final ui = _here(context);
    final reduced = MediaQuery.disableAnimationsOf(context);
    final was = _shown;
    _shown = ui?.state.enabled ?? false;
    if (was && !_shown) {
      _guarded?.cancel();
      _guarded = Timer(_guard, () => setState(() => _guarded = null));
    }
    if (_shown) _ui = ui;
    final preparing = _shown && ui!.preparing;
    _beat.run(preparing, reduced: reduced);
    void go(SpringValue v, bool there) => reduced ? v.snapTo(there ? 1 : 0) : v.animateTo(there ? 1 : 0);
    go(_turn, _shown);
    go(_slash, _shown && !preparing);
  }

  @override
  void dispose() {
    _guarded?.cancel();
    _turn.dispose();
    _slash.dispose();
    _beat.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([_turn.animation, _slash.animation, _beat.listenable]),
    child: widget.child,
    builder: (context, child) {
      final showing = _shown || _turn.value.abs() > 0.002;
      return Stack(
        alignment: Alignment.center,
        children: [
          ExcludeFocus(
            excluding: showing,
            child: ExcludeSemantics(
              excluding: showing,
              child: AbsorbPointer(
                absorbing: showing || _guarded != null,
                child: Visibility.maintain(visible: !showing, child: child!),
              ),
            ),
          ),
          if (showing) _exit(context, _ui!),
        ],
      );
    },
  );

  Widget _exit(BuildContext context, SingUi ui) {
    final colors = Theme.of(context).colorScheme;
    final strings = SingStrings.of(context);
    final turn = _turn.value.clamp(0.0, 1.0);
    final starred = widget.starred;
    final heart = widget.hasHeart
        ? (starred ? colors.tertiary : colors.tertiaryContainer)
        : colors.primaryContainer.withValues(alpha: 0);
    final onHeart = widget.hasHeart
        ? (starred ? colors.onTertiary : colors.onTertiaryContainer)
        : colors.onPrimaryContainer.withValues(alpha: 0);
    void leave() {
      YoinHaptics.contextClick();
      ui.onExit();
    }

    return IgnorePointer(
      ignoring: !_shown,
      child: Semantics(
        key: const ValueKey('sing-heart-exit'),
        container: true,
        button: true,
        label: strings.exit,
        value: ui.preparing ? strings.preparing : null,
        onTap: leave,
        child: SizedBox.square(
          dimension: NowPlayingTokens.heartSize,
          child: Material(
            color: lerpOklab(heart, colors.primaryContainer, turn),
            shape: const CircleBorder(),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              excludeFromSemantics: true,
              onTap: leave,
              child: CustomPaint(
                painter: _ExitPainter(
                  turn: _turn.value,
                  slash: _slash.value,
                  filled: starred && widget.hasHeart,
                  color: Color.lerp(onHeart, colors.onPrimaryContainer, turn)!,
                  // The bars only once the outline has become the microphone.
                  beat: turn > 0.98 && _slash.value < 0.02 ? _beat : null,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _ExitPainter extends CustomPainter {
  const _ExitPainter({
    required this.turn,
    required this.slash,
    required this.filled,
    required this.color,
    required this.beat,
  });

  final double turn, slash;
  final bool filled;
  final Color color;
  final SingMicBeat? beat;

  @override
  void paint(Canvas canvas, Size size) {
    final center = size.center(Offset.zero);
    if (beat case final beat?) {
      SingMicArt.mic(canvas, center, 22, color, beat);
      return;
    }
    SingMicArt.toHeart(canvas, center, color, heart: 1 - turn, slash: slash, filled: filled ? 1 - turn : 0);
  }

  @override
  bool shouldRepaint(_ExitPainter old) => true;
}
