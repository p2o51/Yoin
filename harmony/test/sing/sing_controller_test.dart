// Sing as an interface sees it, and its way through the output router and the channel.
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/platform/playback/channel_playback_engine.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/playback/output/output_providers.dart';
import 'package:yoin/playback/output/playback_router.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/sing/sing_controller.dart';
import 'package:yoin/sing/sing_gain_curve.dart';

import '../playback/output/output_fakes.dart';
import '../support/playback_fakes.dart';

class _SingEngine extends PlaybackFakeQueueEngine implements SingPlayback {
  bool supported = true;
  final List<String> asked = [];

  /// The host: what it was told last, and a word of what it did before that is still on its way at every call.
  bool echoes = false;
  bool on = false;
  double level = 1;
  void _say() => event(SingEvent(enabled: on, phase: on ? SingPhase.on : SingPhase.off, gain: level));
  @override
  Future<bool> singSupported() async => supported;
  @override
  Future<void> setSing({required bool on, required double gain}) async {
    asked.add('${on ? 'on' : 'off'} ${gain.toStringAsFixed(3)}');
    if (!echoes) return;
    _say();
    await Future<void>.delayed(Duration.zero);
    this.on = on;
    level = on ? gain : 1;
    _say();
    await Future<void>.delayed(Duration.zero);
  }

  @override
  Future<void> setSingGain(double gain) async => asked.add('gain ${gain.toStringAsFixed(3)}');
}

class _Player extends PlaybackController {
  @override
  NowPlayingState build() => const NowPlayingState();
  void load(String provider) => state = NowPlayingState(
    queue: [Track(id: MediaId(provider, 'a'), title: 'A')],
    index: 0,
  );
}

void main() {
  late _SingEngine engine;
  late _Player player;
  late PlaybackRouter router;
  late ProviderContainer c;

  Future<void> start({bool supported = true}) async {
    engine = _SingEngine()..supported = supported;
    player = _Player();
    router = testRouter(clock: FakeClock(), native: engine, speakers: {});
    c = ProviderContainer(
      overrides: [
        playbackEngineProvider.overrideWithValue(router),
        playbackRouterProvider.overrideWithValue(router),
        playbackControllerProvider.overrideWith(() => player),
      ],
    );
    addTearDown(c.dispose);
    addTearDown(router.dispose);
    c.listen(singControllerProvider, (_, _) {});
    await pumpEventQueue();
  }

  SingState sing() => c.read(singControllerProvider);
  SingController ctl() => c.read(singControllerProvider.notifier);
  Future<void> says(SingPhase phase, {bool enabled = true, SingReason? reason, int failures = 0, double gain = 0.12}) {
    engine.event(SingEvent(enabled: enabled, phase: phase, reason: reason, failures: failures, gain: gain));
    return pumpEventQueue();
  }

  test('should_offerNothing_when_theDeviceCant', () async {
    await start(supported: false);
    player.load('subsonic');
    expect(sing().supported, isFalse);
    expect(sing().available, isFalse);
    expect(await ctl().enter(), isFalse);
    expect(engine.asked, isEmpty);
  });

  test('should_sayWhyNot_when_theSongOrTheOutputCant', () async {
    await start();
    expect(sing().supported, isTrue);
    expect(sing().block, SingBlock.noSource);
    for (final provider in ['spotify', 'applemusic']) {
      player.load(provider);
      await pumpEventQueue();
      expect(sing().block, SingBlock.provider, reason: provider);
      expect(await ctl().enter(), isFalse);
    }
    player.load('subsonic');
    await pumpEventQueue();
    expect(sing().available, isTrue);
    router.route.value = DlnaOutput(fakeSpeaker('uuid:a'));
    expect(sing().block, SingBlock.onSpeaker);
    expect(await ctl().enter(), isFalse);
    router.route.value = const LocalOutput();
    expect(sing().available, isTrue);
    expect(engine.asked, isEmpty);
  });

  test('should_prepareThenSing_when_turnedOn', () async {
    await start();
    player.load('subsonic');
    await pumpEventQueue();
    expect(await ctl().enter(), isTrue);
    expect(sing().phase, SingPhase.preparing);
    expect(engine.asked, ['on 0.120']);
    await says(SingPhase.on);
    expect(sing().phase, SingPhase.on);
    await ctl().setPosition(0.5);
    expect(engine.asked.last, 'gain ${SingGainCurve.gainFor(0.5).toStringAsFixed(3)}');
    await ctl().exit();
    expect(sing().phase, SingPhase.off);
    expect(engine.asked.last, startsWith('off'));
    expect(sing().position, 0.5, reason: 'the level is kept');
  });

  test('should_snapAndForget_when_theSliderIsAtTheDefaultOrTheTop', () async {
    await start();
    player.load('subsonic');
    await pumpEventQueue();
    await ctl().setPosition(SingGainCurve.positionFor(0.125));
    expect(sing().position, SingGainCurve.defaultPosition);
    await ctl().setPosition(0.3);
    expect(engine.asked, isEmpty, reason: 'off, the level only waits');
    await ctl().enter();
    await ctl().setPosition(1);
    await ctl().exit();
    expect(sing().position, SingGainCurve.defaultPosition);
  });

  test('should_beOffAndSayWhy_when_itFails', () async {
    await start();
    player.load('subsonic');
    await pumpEventQueue();
    await ctl().enter();
    await says(SingPhase.failed, enabled: false, reason: SingReason.separation, failures: 1);
    expect(sing().enabled, isFalse);
    expect(sing().failure, SingReason.separation);
    expect(sing().failures, 1);
    expect(await ctl().enter(), isTrue, reason: 'one tap tries again');
    expect(sing().failure, isNull);
  });

  test('should_takeOverItsLevel_when_itWasOnBeforeThisWindow', () async {
    await start();
    player.load('subsonic');
    await says(SingPhase.on, gain: 0.5);
    expect(sing().enabled, isTrue);
    expect(sing().gain, closeTo(0.5, 1e-6));
  });

  test('should_keepWhatWasAskedAndTheLevel_when_theHostStillSaysWhatWasBefore', () async {
    await start();
    player.load('subsonic');
    await pumpEventQueue();
    engine.echoes = true;
    final seen = <(bool, SingPhase)>[];
    c.listen(singControllerProvider, (was, now) {
      if (was?.enabled != now.enabled) seen.add((now.enabled, now.phase));
    });
    await ctl().enter();
    await pumpEventQueue();
    await ctl().setPosition(0.6);
    await ctl().exit();
    await pumpEventQueue();
    expect((sing().enabled, sing().phase), (false, SingPhase.off));
    expect(sing().position, 0.6);
    expect(seen, [(true, SingPhase.preparing), (false, SingPhase.off)], reason: 'it never comes back on by itself');
    await ctl().enter();
    await pumpEventQueue();
    expect(sing().phase, SingPhase.on);
    expect(engine.asked.last, 'on ${SingGainCurve.gainFor(0.6).toStringAsFixed(3)}');
    // Off and on again before the host has answered: the last word counts.
    ctl().exit();
    ctl().enter();
    await pumpEventQueue();
    expect((sing().enabled, sing().phase, sing().position), (true, SingPhase.on, 0.6));
    // A late word from before is no level to take over.
    engine.event(const SingEvent(enabled: false, phase: SingPhase.off));
    engine.event(const SingEvent(enabled: true, phase: SingPhase.on, gain: 1));
    await pumpEventQueue();
    expect(sing().position, 0.6);
  });

  test('should_stillBeTurnedOff_when_aSpeakerPlaysTheQueue', () async {
    await start();
    player.load('subsonic');
    await pumpEventQueue();
    await ctl().enter();
    await says(SingPhase.on);
    router.route.value = DlnaOutput(fakeSpeaker('uuid:a'));
    expect((sing().available, sing().shown), (false, true));
    await ctl().exit();
    expect(engine.asked.last, startsWith('off'));
    expect(sing().shown, isFalse, reason: 'there it cannot be turned on');
    player.load('spotify');
    await pumpEventQueue();
    expect(sing().shown, isFalse);
  });

  group('channel', () {
    TestWidgetsFlutterBinding.ensureInitialized();
    const methods = MethodChannel(ChannelPlaybackEngine.methodChannelName);
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    tearDown(() => messenger.setMockMethodCallHandler(methods, null));

    test('should_sendSing_when_asked', () async {
      final calls = <MethodCall>[];
      messenger.setMockMethodCallHandler(methods, (call) async {
        calls.add(call);
        return call.method == 'singSupported' ? true : null;
      });
      final engine = ChannelPlaybackEngine();
      expect(await engine.singSupported(), isTrue);
      await engine.setSing(on: true, gain: 0.12);
      await engine.setSingGain(0.3);
      expect(calls.map((c) => (c.method, c.arguments)).skip(1).map((c) => '$c'), [
        '(setSing, {on: true, gain: 0.12})',
        '(setSingGain, {gain: 0.3})',
      ]);
    });

    test('should_answerNo_when_theHostDoesntKnowSing', () async {
      messenger.setMockMethodCallHandler(methods, null);
      expect(await ChannelPlaybackEngine().singSupported(), isFalse);
      messenger.setMockMethodCallHandler(methods, (_) async => throw PlatformException(code: 'x'));
      expect(await ChannelPlaybackEngine().singSupported(), isFalse);
    });

    test('should_readTheEvent_when_theHostSendsOne', () {
      final e =
          EngineEvent.fromMap({
                'type': 'sing', 'enabled': true, 'state': 'preparing', 'progress': 0.6, 'reason': null, //
                'gain': 0.12, 'failures': 2,
              })!
              as SingEvent;
      expect((e.enabled, e.phase, e.progress, e.reason, e.gain, e.failures), (
        true, SingPhase.preparing, 0.6, null, 0.12, 2, //
      ));
      final failed = EngineEvent.fromMap({'type': 'sing', 'state': 'failed', 'reason': 'timeout', 'gain': 1})! as SingEvent;
      expect((failed.enabled, failed.phase, failed.reason, failed.gain), (false, SingPhase.failed, SingReason.timeout, 1.0));
      expect((EngineEvent.fromMap({'type': 'sing', 'state': 'later'})! as SingEvent).phase, SingPhase.off);
    });
  });
}
