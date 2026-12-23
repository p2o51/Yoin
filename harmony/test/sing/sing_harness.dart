// The player with a device that can sing: the touch player at any window size, over a fake engine that says what Sing
// is doing; the desktop shell takes the same engine through desktop_harness.dart.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/lyrics/lyrics_repository.dart' show lyricsRegistryProvider;
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/lyrics/lyrics_registry.dart';
import 'package:yoin/nowplaying/lyric_tools.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/sing_scope.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/playback/output/output_providers.dart';
import 'package:yoin/playback/output/playback_router.dart';
import 'package:yoin/sing/sing_controller.dart';
import 'package:yoin/sing/sing_gain_curve.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../playback/output/output_fakes.dart';
import '../support/nowplaying_fakes.dart';
import '../support/playback_fakes.dart';

class SingFakeEngine extends PlaybackFakeQueueEngine implements SingPlayback {
  SingFakeEngine({this.supported = true});

  final bool supported;
  final List<String> asked = [];

  @override
  Future<bool> singSupported() async => supported;
  @override
  Future<void> setSing({required bool on, required double gain}) async =>
      asked.add('${on ? 'on' : 'off'} ${gain.toStringAsFixed(3)}');
  @override
  Future<void> setSingGain(double gain) async => asked.add('gain ${gain.toStringAsFixed(3)}');

  int failures = 0;

  void says(SingPhase phase, {double gain = 0.12}) => event(
    SingEvent(enabled: phase != SingPhase.failed && phase != SingPhase.off, phase: phase, failures: failures, gain: gain),
  );

  void fails([SingReason reason = SingReason.separation]) =>
      event(SingEvent(enabled: false, phase: SingPhase.failed, reason: reason, failures: ++failures, gain: 0.12));
}

typedef SingApp = ({
  SingFakeEngine engine,
  NowPlayingOverlayController overlay,
  ProviderContainer container,
  GlobalKey boundary,
  Future<void> Function() stepBack,
});

Future<void> singFrames(WidgetTester tester, [int ms = 1200]) async {
  for (var t = 0; t < ms; t += 16) {
    await tester.pump(const Duration(milliseconds: 16));
  }
}

/// The touch player at [size], opened; [expand]: on its lyrics page.
Future<SingApp> pumpSingPlayer(
  WidgetTester tester, {
  Size size = const Size(412, 892),
  bool supported = true,
  bool expand = true,
  String provider = MediaId.providerSubsonic,
  Brightness brightness = Brightness.light,
  String lang = 'en',
  double textScale = 1,
  PlaybackRouter? router,
  SingFakeEngine? native,
}) async {
  tester.view.physicalSize = size * 2;
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
  final engine = native ?? SingFakeEngine(supported: supported);
  final tracks = [
    for (var i = 0; i < 2; i++)
      Track(id: MediaId(provider, 't$i'), title: 'Coastline $i', artist: 'The Meridians', album: 'Glass Orchard', durationSec: 200),
  ];
  const lines = ['Fog rises from the sea', 'The lighthouse counts each ship', 'I left my name in the tide'];
  final source = NowPlayingFakeSource(
    lyrics: {
      't0': SyncedLyrics([for (var i = 0; i < 30; i++) LyricLine(i * 4000, lines[i % lines.length])]),
    },
  );
  final overlay = NowPlayingOverlayController(vsync: tester);
  addTearDown(overlay.dispose);
  overlay.window = YoinWindowInfo(size.width, size.height);
  overlay.height = size.height;
  final builds = ValueNotifier(0);
  addTearDown(builds.dispose);
  final container = ProviderContainer(
    overrides: [
      playbackEngineProvider.overrideWithValue(router ?? engine),
      if (router != null) playbackRouterProvider.overrideWithValue(router),
      ...nowPlayingOverrides(
        controller: NowPlayingFakeController(playingState(tracks)),
        source: source,
        sing: true,
      ),
      upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
      lyricsRegistryProvider.overrideWithValue(LyricsProviderRegistry(providers: const [])),
    ],
  );
  addTearDown(container.dispose);
  final boundary = GlobalKey();
  await tester.pumpWidget(
    RepaintBoundary(
      key: boundary,
      child: UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          debugShowCheckedModeBanner: false,
          theme: yoinTheme(brightness),
          locale: Locale(lang),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: ValueListenableBuilder(
            valueListenable: builds,
            builder: (context, _, _) => MediaQuery(
              data: MediaQuery.of(context).copyWith(textScaler: TextScaler.linear(textScale)),
              child: Material(
                child: NowPlayingOverlayScope(
                  controller: overlay,
                  child: NowPlayingScreen(controller: overlay),
                ),
              ),
            ),
          ),
        ),
      ),
    ),
  );
  overlay.openPlayer();
  await singFrames(tester);
  if (size.width > 1000 && !overlay.fullscreen) {
    overlay.toggleFullscreen();
    await singFrames(tester);
  }
  if (expand) {
    overlay.expandStage();
    await singFrames(tester);
  }
  Future<void> stepBack() async {
    overlay.stepBackStage();
    await singFrames(tester);
    // The lyrics page leaves with the first build after it has faded.
    builds.value++;
    await tester.pump();
  }

  return (engine: engine, overlay: overlay, container: container, boundary: boundary, stepBack: stepBack);
}

/// The output router over [engine], for [pumpSingPlayer].
PlaybackRouter singRouter(SingFakeEngine engine) => testRouter(clock: FakeClock(), native: engine, speakers: {});

/// Turns Sing on by its key, and lets it get ready.
Future<void> singOn(WidgetTester tester, SingFakeEngine engine) async {
  await tester.tap(find.byKey(const ValueKey('sing-key')));
  await singFrames(tester, 100);
  engine.says(SingPhase.on);
  await singFrames(tester);
}

/// The lyric tools alone, [ui] saying what Sing does.
Widget singTools(SingUi ui, {bool reduced = false, double width = 364, Brightness brightness = Brightness.light}) =>
    MaterialApp(
      theme: yoinTheme(brightness),
      home: Builder(
        builder: (context) => MediaQuery(
          data: MediaQuery.of(context).copyWith(disableAnimations: reduced),
          child: Material(
            child: Center(
              child: SizedBox(
                width: width,
                child: SingScope(
                  ui: ui,
                  child: LyricsActionBar(
                    busy: false,
                    canTranslate: true,
                    canSelect: true,
                    canRecenter: true,
                    onSearch: (_) {},
                    onSelect: () {},
                    onRecenter: () {},
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );

SingUi singUi(SingPhase phase, {double? level, SingReason? failure, int failures = 0}) => SingUi(
  state: SingState(
    supported: true,
    enabled: phase == SingPhase.on || phase == SingPhase.preparing,
    phase: phase,
    block: null,
    failure: failure,
    failures: failures,
    position: level ?? SingGainCurve.defaultPosition,
  ),
  onEnter: () {},
  onExit: () {},
  onLevel: (_) {},
  onStep: (_) {},
);

SingState singOf(ProviderContainer c) => c.read(singControllerProvider);

const _shots = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

/// What [boundary] shows, as `name.png` in YOIN_SCREENSHOT_DIR (nothing without one).
Future<void> singShot(WidgetTester tester, GlobalKey boundary, String name, {double pixelRatio = 2}) async {
  if (_shots.isEmpty) return;
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await render.toImage(pixelRatio: pixelRatio);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(_shots).createSync(recursive: true);
    File('$_shots/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}
