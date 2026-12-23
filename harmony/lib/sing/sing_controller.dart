/// Sing: the vocals of the song that plays turned down, live (Android player/sing/SingController.kt). What an interface
/// binds to: whether this device can at all, whether this song can and otherwise why not, how far it is, and the
/// vocal slider. The work is the native player's ([SingPlayback]).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/model/model.dart' show MediaId;
import '../platform/playback/playback_engine.dart';
import '../playback/output/output_providers.dart';
import '../playback/playback_controller.dart';
import 'sing_gain_curve.dart';

/// Why the song that plays can't be sung.
enum SingBlock {
  /// Nothing is loaded.
  noSource,

  /// Apple Music and Spotify give no song to work on; Navidrome and downloaded songs do.
  provider,

  /// A speaker or the system's cast device plays the queue, as it is.
  onSpeaker,
}

@immutable
final class SingState {
  const SingState({
    this.supported = false,
    this.enabled = false,
    this.phase = SingPhase.off,
    this.progress = 0,
    this.block = SingBlock.noSource,
    this.failure,
    this.failures = 0,
    required this.position,
  });

  /// The device can. Until then nothing of Sing shows.
  final bool supported;

  /// Turned on; it stays so from song to song, a song that can't included.
  final bool enabled;
  final SingPhase phase;

  /// 0–1 while [phase] is [SingPhase.preparing].
  final double progress;

  /// null: this song can be sung.
  final SingBlock? block;

  /// Why it turned itself off, while [phase] is [SingPhase.failed].
  final SingReason? failure;

  /// Goes up with every failure: the cue for telling the listener once.
  final int failures;

  /// The vocal slider, 0–1 ([SingGainCurve]).
  final double position;

  bool get available => supported && block == null;

  /// Whether anything of Sing shows. It stays while a speaker plays the queue, to be turned off there.
  bool get shown => available || (supported && enabled && block == SingBlock.onSpeaker);
  double get gain => SingGainCurve.gainFor(position);

  SingState copyWith({
    bool? supported,
    bool? enabled,
    SingPhase? phase,
    double? progress,
    SingBlock? Function()? block,
    SingReason? Function()? failure,
    int? failures,
    double? position,
  }) => SingState(
    supported: supported ?? this.supported,
    enabled: enabled ?? this.enabled,
    phase: phase ?? this.phase,
    progress: progress ?? this.progress,
    block: block != null ? block() : this.block,
    failure: failure != null ? failure() : this.failure,
    failures: failures ?? this.failures,
    position: position ?? this.position,
  );

  @override
  bool operator ==(Object other) =>
      other is SingState &&
      other.supported == supported &&
      other.enabled == enabled &&
      other.phase == phase &&
      other.progress == progress &&
      other.block == block &&
      other.failure == failure &&
      other.failures == failures &&
      other.position == position;

  @override
  int get hashCode => Object.hash(supported, enabled, phase, progress, block, failure, failures, position);
}

/// One step of the level, by an arrow key or a screen reader.
const singLevelStep = 0.05;

/// Leaving with the slider here or above (the drag past the top that turns Sing off) forgets the level.
const singResetPosition = 0.995;

class SingController extends Notifier<SingState> {
  /// Calls to the player that it hasn't answered. What it says until then may be of the time before them: the last of
  /// it waits in [_heard].
  int _asking = 0;
  SingEvent? _heard;

  /// Neither heard nor asked anything yet: if Sing is on, it was before this isolate (the window was closed meanwhile),
  /// and its level is the player's.
  bool _fresh = true;

  SingPlayback? get _player => switch (ref.read(playbackEngineProvider)) {
    final SingPlayback sing => sing,
    _ => null,
  };

  @override
  SingState build() {
    final player = _player;
    final engine = ref.read(playbackEngineProvider);
    if (player == null || engine is! QueuePlaybackEngine) return SingState(position: SingGainCurve.defaultPosition);
    final events = engine.events.listen(_onEvent, onError: (Object _) {});
    ref.onDispose(events.cancel);
    ref.listen(playbackControllerProvider.select((s) => s.current?.id.provider), (_, _) => _look());
    final route = ref.read(playbackRouterProvider)?.route;
    route?.addListener(_look);
    ref.onDispose(() => route?.removeListener(_look));
    unawaited(_ask(player));
    return SingState(position: SingGainCurve.defaultPosition, block: _blockNow());
  }

  Future<void> _ask(SingPlayback player) async {
    bool supported;
    try {
      supported = await player.singSupported();
    } catch (_) {
      supported = false;
    }
    if (ref.mounted && supported) state = state.copyWith(supported: true);
  }

  SingBlock? _blockNow() {
    final provider = ref.read(playbackControllerProvider).current?.id.provider;
    if (provider == null) return SingBlock.noSource;
    if (provider != MediaId.providerSubsonic) return SingBlock.provider;
    return ref.read(playbackRouterProvider)?.isRemote ?? false ? SingBlock.onSpeaker : null;
  }

  void _look() {
    if (ref.mounted) state = state.copyWith(block: _blockNow);
  }

  void _onEvent(EngineEvent event) {
    if (event is! SingEvent || !ref.mounted) return;
    if (_asking > 0) {
      _heard = event;
      return;
    }
    final fresh = _fresh;
    _fresh = false;
    state = state.copyWith(
      enabled: event.enabled,
      phase: event.phase,
      progress: event.progress,
      failure: () => event.phase == SingPhase.failed ? event.reason : null,
      failures: event.failures,
      position: fresh && event.enabled && (event.gain - state.gain).abs() > 1e-6
          ? SingGainCurve.positionFor(event.gain)
          : null,
    );
  }

  Future<void> _set(SingPlayback player, {required bool on}) async {
    _fresh = false;
    _asking++;
    try {
      await player.setSing(on: on, gain: state.gain);
    } finally {
      _asking--;
      final heard = _heard;
      if (_asking == 0 && heard != null) {
        _heard = null;
        _onEvent(heard);
      }
    }
  }

  /// Sing on for the song that plays. False when it can't be sung ([SingState.block] says why).
  Future<bool> enter() async {
    final player = _player;
    if (player == null || !state.available) return false;
    state = state.copyWith(enabled: true, phase: SingPhase.preparing, progress: 0, failure: () => null);
    await _set(player, on: true);
    return true;
  }

  Future<void> exit() async {
    final player = _player;
    if (player == null || !state.enabled) return;
    state = state.copyWith(
      enabled: false,
      phase: SingPhase.off,
      progress: 0,
      position: state.position >= singResetPosition ? SingGainCurve.defaultPosition : null,
    );
    await _set(player, on: false);
  }

  /// Moves the vocal slider ([position] 0–1); near the default it snaps to it.
  Future<void> setPosition(double position) async {
    final next = SingGainCurve.snap(position);
    if (next == state.position) return;
    state = state.copyWith(position: next);
    if (state.enabled) await _player?.setSingGain(state.gain);
  }

  /// One step of the level, up (1) or down (-1). A step the snap would take back goes on to the next one, so stepping
  /// always gets past the default (the Mac's stepVocalLevel).
  Future<void> step(int direction) => setPosition(steppedFrom(state.position, direction));

  static double steppedFrom(double position, int direction) {
    var to = position;
    for (var n = 1; to == position && n * singLevelStep <= 1; n++) {
      to = SingGainCurve.snap(position + direction * singLevelStep * n);
    }
    return to;
  }
}

final singControllerProvider = NotifierProvider<SingController, SingState>(SingController.new);
