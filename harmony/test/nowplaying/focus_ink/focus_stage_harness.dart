// Now Playing with its ink stage, for the Focus tests and pictures: the real cover art, glyphs and shaders over a
// made-up cover, one test frame at a time.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart' show Capability;
import 'package:yoin/nowplaying/focus_ink/cover_art.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_host.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_stage.dart';
import 'package:yoin/nowplaying/focus_ink/ink_idle.dart';
import 'package:yoin/nowplaying/focus_ink/ink_shaders.dart';
import 'package:yoin/nowplaying/focus_ink/ink_tiles.dart';
import 'package:yoin/nowplaying/now_playing_presentation.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/artwork_image.dart';

import '../../support/nowplaying_fakes.dart';

const inkLines = {
  'en': [
    'The river turns to light',
    'I heard you calling out my name across the water',
    'And let the colours run',
    'Hold on to every word I never said when the evening came',
    'Until the morning',
    'We were only passing through',
    'Carry me over',
    'The river turns to light',
  ],
  'zh': ['故事的小黄花', '从出生那年就飘着', '童年的荡秋千', '没想到失去的勇气我还留着', '好想再问一遍', '你会等待还是离开', '刮风这天我试过握着你手', '但偏偏雨渐渐'],
  'ja': [
    '夢ならばどれほどよかったでしょう', '未だにあなたのことを夢にみる', '忘れた物を取りに帰るように', '古びた思い出の埃を払う', //
    '戻らない幸せがあることを', '最後にあなたが教えてくれた', '言えずに隠してた昏い過去も', 'あなたがいなきゃ永遠に昏いまま',
  ],
};

/// Song [i] of the queue. [covers]: the demo cover each song has.
Track inkTrack(int i, {required List<int> covers, String lang = 'en'}) => Track(
  id: MediaId.subsonic('t$i'),
  title: switch (lang) {
    'zh' => ['晴天', '七里香', '枫'][i % 3],
    'ja' => ['レモン', '夜に駆ける', '群青'][i % 3],
    _ => ['Turn to Light', 'Passing Through', 'Carry Me'][i % 3],
  },
  artist: switch (lang) {
    'zh' => '周杰伦',
    'ja' => '米津玄師',
    _ => 'The Night Rivers',
  },
  album: 'Album ${covers[i % covers.length]}',
  albumId: MediaId.subsonic('al${covers[i % covers.length]}'),
  artistId: MediaId.subsonic('ar'),
  coverArt: CoverUrl(DemoArtwork.url(covers[i % covers.length])),
  durationSec: 200,
);

class InkFocusSource extends NowPlayingFakeSource {
  InkFocusSource({super.lyrics, required this.favourites});
  final bool favourites;

  @override
  Set<Capability> get capabilities => {...super.capabilities}..removeWhere((c) => !favourites && c == Capability.favorites);
}

class InkFocusBench {
  InkFocusBench(this.tester, this.controller, this.playback, this.boundary);

  final WidgetTester tester;
  final NowPlayingOverlayController controller;
  final NowPlayingFakeController playback;
  final GlobalKey boundary;

  FocusInkStageState get stage => tester.state(find.byType(FocusInkStage));
  FocusInkHost get host => tester.widget<FocusInkStage>(find.byType(FocusInkStage)).host;

  /// [ms] of the player, a frame at a time, with the work off the test's clock let through.
  Future<void> run(int ms, {int step = 33}) async {
    for (var t = 0; t < ms; t += step) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 1)));
      await tester.pump(Duration(milliseconds: step));
    }
  }

  /// Until [ready], at most [tries] frames.
  Future<void> until(bool Function() ready, {int tries = 400, String? what}) async {
    for (var i = 0; i < tries && !ready(); i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 4)));
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(ready(), isTrue, reason: '$what: ${stage.toDiagnosticsNode().toStringDeep()}');
  }

  Future<void> prepared() => until(() => stage.prepared, what: 'programs, tiles and cover');

  /// Into Focus by its cover, all the way.
  Future<void> open() async {
    await prepared();
    controller.toggleFocus();
    await run(1200);
    expect(stage.progress, 1);
  }

  Future<void> playheadAt(int ms) async {
    playback.emit(playback.state.copyWith(positionMs: ms));
    ProviderScope.containerOf(tester.element(find.byType(NowPlayingScreen)))
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: ms, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 200000));
    await tester.pump();
  }

  /// The player as it stands, as a PNG at [path]. (Everything up to there runs coarsely: the host draws the shaders
  /// in software.)
  Future<void> shoot(String path, {double dpr = 1.5}) async {
    final size = tester.view.physicalSize / tester.view.devicePixelRatio;
    tester.view.devicePixelRatio = dpr;
    tester.view.physicalSize = size * dpr;
    await run(330, step: 33);
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: tester.view.devicePixelRatio);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      File(path)
        ..parent.createSync(recursive: true)
        ..writeAsBytesSync(bytes!.buffer.asUint8List());
      image.dispose();
    });
  }

  Future<List<int>> picture() async {
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    return (await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 1);
      final bytes = await image.toByteData();
      image.dispose();
      return bytes!.buffer.asUint8List();
    }))!;
  }

  Future<void> close() async {
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(milliseconds: 50));
  }
}

/// Now Playing in a window of [size], open and at rest. [shaders] false: as where the shaders can't be had.
Future<InkFocusBench> pumpInkFocus(
  WidgetTester tester, {
  Size size = const Size(360, 780),
  double dpr = .4,
  EdgeInsets padding = EdgeInsets.zero,
  List<int> covers = const [3, 4],
  String lang = 'en',
  bool lyrics = true,
  Set<int> without = const {},
  Brightness brightness = Brightness.light,
  bool playing = true,
  bool reduced = false,
  bool canFavorite = true,
  bool screenReader = false,
  FocusCoverArtLoader? loader,
  int positionMs = 0,
}) async {
  tester.view.physicalSize = size * dpr;
  tester.view.devicePixelRatio = dpr;
  tester.view.padding = FakeViewPadding(
    left: padding.left * dpr,
    top: padding.top * dpr,
    right: padding.right * dpr,
    bottom: padding.bottom * dpr,
  );
  addTearDown(tester.view.reset);
  tester.platformDispatcher.accessibilityFeaturesTestValue = FakeAccessibilityFeatures(
    disableAnimations: reduced,
    accessibleNavigation: screenReader,
  );
  addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
  FocusIdleCount.testClock = () => tester.binding.clock.now().millisecondsSinceEpoch;
  addTearDown(() => FocusIdleCount.testClock = null);
  await tester.runAsync(() async {
    await InkPrograms.instance.load();
    await InkTiles.load();
  });

  final tracks = [for (var i = 0; i < 3; i++) inkTrack(i, covers: covers, lang: lang)];
  final playback = NowPlayingFakeController(playingState(tracks, playWhenReady: playing));
  final lines = inkLines[lang]!;
  final source = InkFocusSource(
    favourites: canFavorite,
    lyrics: {
      for (var i = 0; i < 3; i++)
        if (lyrics && !without.contains(i))
          't$i': SyncedLyrics([for (var l = 0; l < 24; l++) LyricLine(l * 4000, lines[(l + i) % lines.length])]),
    },
  );
  final controller = NowPlayingOverlayController(vsync: tester);
  addTearDown(controller.dispose);
  final info = YoinWindowInfo(size.width, size.height);
  controller.window = info;
  controller.height = size.height;
  controller.reduceMotion = reduced;
  final boundary = GlobalKey();
  final kv = InMemoryStore();
  await tester.pumpWidget(
    RepaintBoundary(
      key: boundary,
      child: ProviderScope(
        overrides: [
          ...nowPlayingOverrides(controller: playback, source: source),
          upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
          keyValueStoreProvider.overrideWithValue(kv),
          secretStoreProvider.overrideWithValue(kv),
          focusCoverArtLoaderProvider.overrideWith((ref) {
            final made = loader ?? FocusCoverArtLoader();
            ref.onDispose(made.dispose);
            return made;
          }),
        ],
        child: MaterialApp(
          debugShowCheckedModeBanner: false,
          theme: yoinTheme(brightness),
          locale: Locale(lang == 'zh' ? 'zh' : 'en'),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: YoinWindowScope(
            info: info,
            child: Material(
              child: NowPlayingOverlayScope(
                controller: controller,
                child: NowPlayingScreen(controller: controller),
              ),
            ),
          ),
        ),
      ),
    ),
  );
  controller.openPlayer();
  final bench = InkFocusBench(tester, controller, playback, boundary);
  // (a wide window opens the player as its side panel: over the whole of it, it is the two columns)
  if (controller.frame.presentation == NowPlayingPresentation.panel) controller.toggleFullscreen();
  await bench.run(600);
  await bench.playheadAt(positionMs);
  return bench;
}
