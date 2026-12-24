// The desktop shell with Focus's ink stage: the real cover art, glyphs and shaders over the demo covers, one test frame
// at a time.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin/data/ai/ai_service.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/data/lyrics/lyrics_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/nowplaying/focus_ink/cover_art.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_host.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_stage.dart';
import 'package:yoin/nowplaying/focus_ink/ink_idle.dart';
import 'package:yoin/nowplaying/focus_ink/ink_shaders.dart';
import 'package:yoin/nowplaying/focus_ink/ink_tiles.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/platform/window/window_caption.dart';

import 'desktop_harness.dart';

class DesktopFocusBench {
  DesktopFocusBench(this.tester, this.app);
  final WidgetTester tester;
  final DesktopApp app;

  FocusInkStageState get stage => tester.state(find.byType(FocusInkStage, skipOffstage: false));
  FocusInkHost get host => tester.widget<FocusInkStage>(find.byType(FocusInkStage, skipOffstage: false)).host;
  DesktopShellControls get controls => tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

  /// [ms] of the app, a frame at a time, with the work off the test's clock let through.
  Future<void> run(int ms, {int step = 33}) async {
    for (var t = 0; t < ms; t += step) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 1)));
      await tester.pump(Duration(milliseconds: step));
    }
  }

  Future<void> until(bool Function() ready, {int tries = 400, String? what}) async {
    for (var i = 0; i < tries && !ready(); i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 4)));
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(ready(), isTrue, reason: '$what: ${stage.toDiagnosticsNode().toStringDeep()}');
  }

  Future<void> prepared() => until(() => stage.prepared, what: 'programs, tiles and cover');

  Future<void> open() async {
    await prepared();
    controls.focusOpen = true;
    await run(1400);
    expect(host.stage.value, 1);
  }

  Future<void> playheadAt(int ms) async {
    app.player.emit(app.player.state.copyWith(positionMs: ms));
    app.container
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: ms, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 200000));
    await tester.pump();
  }

  Future<void> resize(Size size) async {
    tester.view.physicalSize = size * tester.view.devicePixelRatio;
    await tester.pump(const Duration(milliseconds: 16));
  }

  /// A picture at [dpr] (up to there everything runs coarsely: the host draws the shaders in software).
  Future<void> shoot(String name, {double dpr = 1}) async {
    if (desktopScreenshotDir.isEmpty) return;
    final before = tester.view.devicePixelRatio;
    final size = tester.view.physicalSize / before;
    void at(double r) {
      tester.view.devicePixelRatio = r;
      tester.view.physicalSize = size * r;
    }

    at(dpr);
    await run(330);
    await captureDesktop(tester, app.boundary, name);
    at(before);
    await run(100);
  }

  Future<void> close() => finishDesktopApp(tester, app);
}

const desktopFocusLines = [
  'Fog rises from the sea',
  'The lighthouse counts each ship',
  'You said far is just another near',
  'I left my name in the tide where nobody would ever think to look for it',
  'Night sailors never say goodbye',
  'Only the light is left on the shore',
  'The wind turns an old ticket over',
  'That line has not faded yet',
  'The letter north is still on its way',
  'We wait inside the echo',
];

Lyrics desktopFocusLyrics() => SyncedLyrics([
  for (var i = 0; i < 40; i++) LyricLine(i * 4000, desktopFocusLines[i % desktopFocusLines.length]),
]);

class _Translated extends LyricsRepository {
  _Translated(Ref ref)
    : super(
        registry: ref.watch(lyricsRegistryProvider),
        cache: null,
        aiSettings: () async => const AiSettings(),
        ai: ref.watch(aiServiceProvider),
      );

  @override
  Future<LyricsTranslationResult> translateLyrics({
    required Track track,
    required LyricSheet sheet,
    required String? currentProviderName,
    required String? currentProviderSongId,
  }) async => LyricsTranslated({for (var i = 0; i < 40; i++) i: '海上升起雾气，第 $i 句'});
}

Future<DesktopFocusBench> pumpDesktopFocus(
  WidgetTester tester, {
  Size size = const Size(1280, 800),
  Brightness brightness = Brightness.dark,
  String lang = 'en',
  Lyrics? lyrics,
  bool none = false,
  bool reduced = false,
  int positionMs = 0,
  double dpr = .3,
  PlaybackEngine? engine,
}) async {
  tester.platformDispatcher.accessibilityFeaturesTestValue = FakeAccessibilityFeatures(disableAnimations: reduced);
  addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
  FocusIdleCount.testClock = () => tester.binding.clock.now().millisecondsSinceEpoch;
  addTearDown(() => FocusIdleCount.testClock = null);
  await tester.runAsync(() async {
    await InkPrograms.instance.load();
    await InkTiles.load();
  });
  final app = await pumpDesktopApp(
    tester,
    size: size,
    brightness: brightness,
    lang: lang,
    dpr: dpr,
    engine: engine,
    caption: const FakeCaptionHost(
      WindowCaption(active: true, height: 40, buttonsRight: 8, buttonsWidth: 120),
    ),
    lyrics: none ? const {} : {'t4': lyrics ?? desktopFocusLyrics(), 't5': desktopFocusLyrics()},
    overrides: [
      lyricsRepositoryProvider.overrideWith(_Translated.new),
      focusCoverArtLoaderProvider.overrideWith((ref) {
        final loader = FocusCoverArtLoader();
        ref.onDispose(loader.dispose);
        return loader;
      }),
    ],
  );
  final bench = DesktopFocusBench(tester, app);
  await bench.playheadAt(positionMs);
  return bench;
}
