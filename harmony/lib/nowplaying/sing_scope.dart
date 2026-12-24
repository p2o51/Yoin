import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../platform/playback/playback_engine.dart' show SingPhase;
import '../sing/sing_controller.dart';

/// Sing as the player's surfaces see it: what it is doing, and what they may ask of it.
@immutable
final class SingUi {
  const SingUi({required this.state, required this.onEnter, required this.onExit, required this.onLevel, required this.onStep});

  final SingState state;
  final VoidCallback onEnter;
  final VoidCallback onExit;

  /// The vocal level moved to 0–1.
  final ValueChanged<double> onLevel;

  /// One step of the level, up (1) or down (-1).
  final ValueChanged<int> onStep;

  /// The vocal level can be set. Not while a speaker plays the queue: all there is then is the way out.
  bool get on => state.enabled && state.block == null && state.phase == SingPhase.on;
  bool get preparing => state.enabled && state.block == null && state.phase == SingPhase.preparing;
}

/// Hands Sing to the lyric keys and the rating column (Android LocalNowPlayingSing). Without one, or while [ui] is null
/// ([SingState.shown]), there is no trace of it.
class SingScope extends InheritedWidget {
  const SingScope({super.key, required this.ui, this.lyricKeys = true, this.openLyrics, required super.child});

  final SingUi? ui;

  /// The lyric keys are on screen: the level lives there, else in the rating column (never lost, never twice).
  final bool lyricKeys;

  /// Brings the lyrics up, for Sing turned on from the cover's menu.
  final VoidCallback? openLyrics;

  static SingScope? maybeOf(BuildContext context) => context.dependOnInheritedWidgetOfExactType<SingScope>();

  /// For a tap: no rebuilds.
  static SingScope? read(BuildContext context) => context.getInheritedWidgetOfExactType<SingScope>();

  @override
  bool updateShouldNotify(SingScope old) => old.ui?.state != ui?.state || old.lyricKeys != lyricKeys;
}

/// The [SingScope] of the song that plays. A level that moves rebuilds only what reads the scope, not [child].
class SingHost extends ConsumerWidget {
  const SingHost({super.key, this.lyricKeys = true, this.openLyrics, required this.child});

  final bool lyricKeys;
  final VoidCallback? openLyrics;
  final Widget child;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(singControllerProvider);
    final sing = ref.read(singControllerProvider.notifier);
    return SingScope(
      ui: state.shown
          ? SingUi(
              state: state,
              onEnter: sing.enter,
              onExit: sing.exit,
              onLevel: sing.setPosition,
              onStep: sing.step,
            )
          : null,
      lyricKeys: lyricKeys,
      openLyrics: openLyrics,
      child: child,
    );
  }
}
