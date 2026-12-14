import 'package:flutter/material.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';

/// The way Open in Yoin's cards come and go (Android OpenInCard's
/// AnimatedVisibility, the Continue On card's): bottom centre, rising from
/// half its height and scale 0.92 with a fade on the Expressive spatial
/// spring, sinking out on the Standard one. [child] null = leave; the last
/// child stays drawn while it leaves. [settled] is true once it is fully in
/// (the Paste button only stands over a card that has stopped moving).
class RisingCard extends StatefulWidget {
  const RisingCard({super.key, required this.child, this.settled});

  final Widget? child;
  final ValueNotifier<bool>? settled;

  @override
  State<RisingCard> createState() => _RisingCardState();
}

class _RisingCardState extends State<RisingCard> with TickerProviderStateMixin {
  late final SpringValue _move = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _alpha = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  Widget? _shown;
  bool _leaving = false;

  @override
  void initState() {
    super.initState();
    _shown = widget.child;
    _alpha.animation.addStatusListener(_onAlphaStatus);
    _move.animation.addStatusListener(_onMoveStatus);
    if (_shown != null) WidgetsBinding.instance.addPostFrameCallback((_) => _enter());
  }

  @override
  void didUpdateWidget(RisingCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    final child = widget.child;
    if (child != null) {
      final wasAway = oldWidget.child == null || _leaving;
      _shown = child;
      if (wasAway) _enter();
    } else if (oldWidget.child != null) {
      _leave();
    }
  }

  bool get _reduce => MediaQuery.maybeDisableAnimationsOf(context) ?? false;

  void _enter() {
    if (!mounted) return;
    _leaving = false;
    _move.spring = YoinSprings.defaultSpatial;
    if (_reduce) {
      _move.snapTo(1);
      widget.settled?.value = true;
    } else {
      _move.animateTo(1);
    }
    _alpha.animateTo(1);
  }

  void _leave() {
    _leaving = true;
    widget.settled?.value = false;
    _move.spring = YoinSprings.standardDefaultSpatial;
    _reduce ? _move.snapTo(0) : _move.animateTo(0);
    _alpha.animateTo(0);
  }

  void _onMoveStatus(AnimationStatus status) {
    if (status == AnimationStatus.completed && !_leaving && _move.value > 0.99) widget.settled?.value = true;
  }

  void _onAlphaStatus(AnimationStatus status) {
    if (status != AnimationStatus.completed || !_leaving || _alpha.value > 0.01 || !mounted) return;
    setState(() => _shown = null);
  }

  @override
  void dispose() {
    widget.settled?.value = false;
    _alpha.animation.removeStatusListener(_onAlphaStatus);
    _move.animation.removeStatusListener(_onMoveStatus);
    _move.dispose();
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final shown = _shown;
    if (shown == null) return const SizedBox.shrink();
    return Align(
      alignment: Alignment.bottomCenter,
      child: Padding(
        padding: const EdgeInsets.all(OpenInCardTokens.outer),
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: OpenInCardTokens.maxWidth),
          child: AnimatedBuilder(
            animation: Listenable.merge([_move.animation, _alpha.animation]),
            builder: (context, child) {
              final m = _move.value;
              final scale = _leaving ? 1.0 : OpenInCardTokens.enterScale + (1 - OpenInCardTokens.enterScale) * m;
              return IgnorePointer(
                ignoring: _leaving,
                child: FractionalTranslation(
                  translation: Offset(0, (1 - m) / 2),
                  child: Transform.scale(
                    scale: scale,
                    child: Opacity(opacity: _alpha.value.clamp(0.0, 1.0), child: child),
                  ),
                ),
              );
            },
            child: Semantics(liveRegion: true, container: true, child: shown),
          ),
        ),
      ),
    );
  }
}
