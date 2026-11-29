/// Home's cold-start intro (Android ui/home/HomeGreetingTitle.kt, owner
/// 2026-10-09, prototype artifact GWEBwdavGiwS1ngqmcqTyF): on a cold start the
/// Yoin mark blooms where the title sits — each arm springing open a beat
/// after the last, with a little overshoot — then spins away; "Home" rises in behind it and
/// the greeting, at the row's other end, a beat later (one row since
/// 2026-11-27). Returning to Home, a rotation or a rebuilt shell never replays
/// it (once per process). Reduced motion: both are simply there.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/yoin_mark.dart';

/// Plays once per process; [running] is true while the bloom plays (the
/// Memories bubble, which speaks from the same place, waits for it).
abstract final class HomeIntroLatch {
  static bool played = false;
  static final ValueNotifier<bool> running = ValueNotifier(false);

  /// Tests start each case as a cold start.
  @visibleForTesting
  static void reset({bool played = false}) {
    HomeIntroLatch.played = played;
    running.value = false;
  }
}

/// Holds the cold-start intro both ends of the header's row play: wrap the
/// row in it, then put [HomeIntroTitle] around "Home" (where the mark blooms)
/// and [HomeIntroGreeting] around the greeting. Only the intro's own alpha and
/// rise are applied; the header keeps its edit crossfade.
class HomeIntro extends StatefulWidget {
  const HomeIntro({super.key, required this.child});

  final Widget child;

  @override
  State<HomeIntro> createState() => _HomeIntroState();
}

class _HomeIntroState extends State<HomeIntro> with TickerProviderStateMixin {
  late final bool _plays = !HomeIntroLatch.played;
  late final List<SpringValue> _arms;
  late final SpringValue _exit;
  late final SpringValue _fade;
  late final SpringValue _greeting;
  late final SpringValue _title;
  late bool _markShown = _plays;
  Ticker? _clock;
  int _stage = 0;
  bool _started = false;

  @override
  void initState() {
    super.initState();
    final rest = _plays ? 0.0 : 1.0;
    final bloom = YoinSprings.of(HomeIntroTokens.bloom);
    _arms = [for (var i = 0; i < 3; i++) SpringValue(vsync: this, initial: rest, spring: bloom)];
    _exit = SpringValue(vsync: this, initial: rest, spring: YoinSprings.defaultSpatial);
    _fade = SpringValue(vsync: this, initial: rest, spring: YoinSprings.defaultEffects);
    _greeting = SpringValue(vsync: this, initial: rest, spring: YoinSprings.defaultSpatial);
    _title = SpringValue(vsync: this, initial: rest, spring: YoinSprings.defaultSpatial);
    _greeting.animation.addListener(_onGreeting);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_started || !_plays) return;
    _started = true;
    HomeIntroLatch.played = true;
    if (MediaQuery.disableAnimationsOf(context)) {
      // Reduce motion: the title and the greeting are simply there.
      for (final v in [..._arms, _exit, _fade, _greeting, _title]) {
        v.snapTo(1);
      }
      _markShown = false;
      return;
    }
    HomeIntroLatch.running.value = true;
    _clock = createTicker(_onClock)..start();
  }

  /// The schedule, on frames (no timers): the arms' stagger, the exit, "Home", then the greeting.
  void _onClock(Duration elapsed) {
    final ms = elapsed.inMilliseconds;
    const stagger = HomeIntroTokens.armStaggerMs;
    const exitAt = HomeIntroTokens.exitAtMs;
    const titleAt = exitAt + HomeIntroTokens.titleAfterExitMs;
    const greetingAt = titleAt + HomeIntroTokens.greetingAfterTitleMs;
    while (_stage < 3 && ms >= _stage * stagger) {
      _arms[_stage].animateTo(1);
      _stage++;
    }
    if (_stage == 3 && ms >= exitAt) {
      _exit.animateTo(1);
      _fade.animateTo(1);
      _stage++;
    }
    if (_stage == 4 && ms >= titleAt) {
      _title.animateTo(1);
      _stage++;
    }
    if (_stage == 5 && ms >= greetingAt) {
      _greeting.animateTo(1);
      _stage++;
      _clock?.stop();
    }
  }

  /// The greeting, last in, has risen: the mark is gone, the intro is over.
  void _onGreeting() {
    if (!_markShown || _stage < 6 || (_greeting.value - 1).abs() > 0.002) return;
    setState(() => _markShown = false);
    HomeIntroLatch.running.value = false;
  }

  @override
  void dispose() {
    if (_markShown && _started) HomeIntroLatch.running.value = false;
    _clock?.dispose();
    _greeting.animation.removeListener(_onGreeting);
    for (final v in [..._arms, _exit, _fade, _greeting, _title]) {
      v.dispose();
    }
    super.dispose();
  }

  Widget _rise(SpringValue v, double distance, Widget child) {
    if (!_plays) return child;
    return AnimatedBuilder(
      animation: v.animation,
      builder: (context, child) {
        final p = v.value;
        return Opacity(
          opacity: p.clamp(0.0, 1.0),
          child: Transform.translate(offset: Offset(0, (1 - p) * distance), child: child),
        );
      },
      child: child,
    );
  }

  Widget _titleWithMark(BuildContext context, Widget title) {
    final lines = _rise(_title, HomeIntroTokens.titleRise, title);
    if (!_markShown) return lines;
    final scheme = Theme.of(context).colorScheme;
    final rtl = Directionality.of(context) == TextDirection.rtl;
    return Stack(
      alignment: AlignmentDirectional.centerStart,
      clipBehavior: Clip.none,
      children: [
        lines,
        PositionedDirectional(
          start: HomeIntroTokens.markOffsetX,
          child: IgnorePointer(
            child: SizedBox.square(
              dimension: HomeIntroTokens.markSize,
              child: AnimatedBuilder(
                animation: Listenable.merge([for (final a in _arms) a.animation, _exit.animation, _fade.animation]),
                builder: (context, _) {
                  final e = _exit.value;
                  final s = 1 - HomeIntroTokens.exitShrink * e;
                  return Opacity(
                    opacity: (1 - _fade.value).clamp(0.0, 1.0),
                    child: Transform(
                      alignment: Alignment.center,
                      transform: Matrix4.identity()
                        ..translateByDouble((rtl ? 1 : -1) * HomeIntroTokens.exitShift * e, 0, 0, 1)
                        ..rotateZ(HomeIntroTokens.exitTurn * e * math.pi / 180)
                        ..scaleByDouble(s, s, 1, 1),
                      child: YoinMark(
                        transforms: [
                          for (final arm in _arms)
                            YoinArmTransform(
                              scale: math.max(0, arm.value),
                              rotationDeg: (1 - arm.value) * HomeIntroTokens.armStartTurn,
                            ),
                        ],
                        // Arm roles as in the launcher mark: tertiary, primary, secondary.
                        colors: [scheme.tertiary, scheme.primary, scheme.secondary],
                        lineColor: Colors.white,
                      ),
                    ),
                  );
                },
              ),
            ),
          ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) => _HomeIntroScope(state: this, markShown: _markShown, child: widget.child);
}

class _HomeIntroScope extends InheritedWidget {
  const _HomeIntroScope({required this.state, required this.markShown, required super.child});

  final _HomeIntroState state;
  final bool markShown;

  static _HomeIntroState? of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<_HomeIntroScope>()?.state;

  @override
  bool updateShouldNotify(_HomeIntroScope old) => old.state != state || old.markShown != markShown;
}

/// The greeting's half of the intro: it rises in a beat after "Home". Outside a [HomeIntro], [child] as is.
class HomeIntroGreeting extends StatelessWidget {
  const HomeIntroGreeting({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) {
    final intro = _HomeIntroScope.of(context);
    if (intro == null) return child;
    return intro._rise(intro._greeting, HomeIntroTokens.greetingRise, child);
  }
}

/// "Home"'s half of the intro: the Yoin mark blooms where it sits, then it rises in behind the mark.
/// Outside a [HomeIntro], [child] as is.
class HomeIntroTitle extends StatelessWidget {
  const HomeIntroTitle({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) {
    final intro = _HomeIntroScope.of(context);
    if (intro == null) return child;
    return intro._titleWithMark(context, child);
  }
}
