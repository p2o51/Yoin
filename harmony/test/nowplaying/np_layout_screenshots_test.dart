// Screenshots of Now Playing across the restructure's windows (Android PRs #377 / #382 / #383): a tall and a
// 16:9 phone (Lyrics / About / Note, at rest and expanded), the phone on its side (851 × 393, 568 × 320) and
// the half-folded tablet, light and dark, Chinese (a few in English), with the app's fonts. Off by default:
//
//   flutter test test/nowplaying/np_layout_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// Writes PNGs into YOIN_SCREENSHOT_DIR; HarmonyOS Sans SC is read from YOIN_CJK_FONT_DIR when given.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/ai/ai_client.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import 'package:yoin/nowplaying/focus_ink/focus_ink_stage.dart';

import '../support/fake_ai_client.dart';
import '../support/nowplaying_fakes.dart';
import 'focus_ink/focus_stage_harness.dart';
import 'focus_ink/ink_scene.dart' show loadInkFonts;

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _aboutReply = {
  'zh': '''
[CREATION_TIME]2003[/CREATION_TIME]
[CREATION_LOCATION]台北，阿尔发音乐录音室[/CREATION_LOCATION]
[LYRICIST]周杰伦[/LYRICIST]
[COMPOSER]周杰伦[/COMPOSER]
[PRODUCER]周杰伦、林迈可[/PRODUCER]
[REVIEW]《晴天》收录在 2003 年的专辑《叶惠美》里，是周杰伦写给少年时代的一首歌。前奏的木吉他分解和弦几乎人人都弹过，歌词从故事的小黄花写到刮风这天，讲的是一段没有说出口的喜欢。编曲克制，鼓点到副歌才完全进来，最后一段吉他独奏把情绪推到最高，然后突然停下，像雨停了一样。[/REVIEW]''',
  'en': '''
[CREATION_TIME]2003[/CREATION_TIME]
[CREATION_LOCATION]Alfa Studio, Taipei[/CREATION_LOCATION]
[LYRICIST]Jay Chou[/LYRICIST]
[COMPOSER]Jay Chou[/COMPOSER]
[PRODUCER]Jay Chou, Michael Lin[/PRODUCER]
[REVIEW]"Sunny Day" closes out Ye Hui Mei (2003), a song Jay Chou wrote about his school years. Its fingerpicked acoustic intro is one almost every learner plays; the words run from a story of little yellow flowers to the windy day a crush went unspoken. The drums hold back until the chorus, and a long guitar solo lifts it to the top before it stops dead, like rain ending.[/REVIEW]''',
};

const _lines = {
  'zh': [
    '故事的小黄花', '从出生那年就飘着', '童年的荡秋千', '随记忆一直晃到现在', //
    'Re So So Si Do Si La', 'So La Si Si Si Si La Si La So', '吹着前奏望着天空', '我想起花瓣试着掉落',
    '为你翘课的那一天', '花落的那一天', '教室的那一间', '我怎么看不见', '消失的下雨天', '我好想再淋一遍',
    '没想到失去的勇气我还留着', '好想再问一遍', '你会等待还是离开',
  ],
  'en': [
    'The little yellow flowers of the story',
    'Have drifted since the year I was born',
    'The swing of my childhood',
    'Still sways in memory to this day',
    'Re So So Si Do Si La',
    'Humming the intro, looking at the sky',
    'I remember petals trying to fall',
    'The day I skipped class for you',
    'The day the flowers fell',
    'That one classroom',
    'Why can I not see it',
    'The rainy day that vanished',
    'I want to be rained on again',
    'I never thought I still had the courage I lost',
    'I want to ask once more',
    'Will you wait, or will you leave',
  ],
};

Track _track(String lang, int i) => Track(
  id: MediaId.subsonic('t$i'),
  title: lang == 'zh' ? (i == 0 ? '晴天' : '七里香') : (i == 0 ? 'Sunny Day' : 'Common Jasmine Orange'),
  artist: lang == 'zh' ? '周杰伦' : 'Jay Chou',
  album: lang == 'zh' ? '叶惠美' : 'Ye Hui Mei',
  albumId: MediaId.subsonic('al'),
  artistId: MediaId.subsonic('ar'),
  durationSec: 269,
  genre: 'Mandopop',
  year: 2003,
);

Future<void> _loadFonts() async {
  Future<void> load(String family, List<String> files) async {
    final loader = FontLoader(family);
    for (final f in files) {
      final file = File(f);
      if (file.existsSync()) loader.addFont(Future.value(ByteData.sublistView(file.readAsBytesSync())));
    }
    await loader.load();
  }

  await load('GoogleSansFlex', ['assets/fonts/GoogleSansFlex-Variable.ttf']);
  await load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
  if (_cjkDir.isNotEmpty) {
    await load('HarmonyOS Sans SC', [
      for (final w in ['Regular', 'Medium', 'Bold']) '$_cjkDir/HarmonyOS_Sans_SC_$w.ttf',
    ]);
  }
}

enum _Page { lyrics, about, note }

/// A window: its size, the system bars / cutout, and the hinge for the half-folded one.
typedef _Window = ({Size size, EdgeInsets padding, Rect? hinge});

const _windows = <String, _Window>{
  'phone-393x852': (size: Size(393, 852), padding: EdgeInsets.only(top: 36, bottom: 24), hinge: null),
  'phone-360x640': (size: Size(360, 640), padding: EdgeInsets.only(top: 24, bottom: 16), hinge: null),
  'phone-475x751': (size: Size(475, 751), padding: EdgeInsets.only(top: 24, bottom: 16), hinge: null),
  'land-851x393': (size: Size(851, 393), padding: EdgeInsets.only(left: 36, bottom: 16), hinge: null),
  'land-568x320': (size: Size(568, 320), padding: EdgeInsets.only(left: 24, bottom: 12), hinge: null),
  'tabletop-400x880': (size: Size(400, 880), padding: EdgeInsets.only(top: 24), hinge: Rect.fromLTWH(0, 436, 400, 8)),
  'tabletop-1280x800': (
    size: Size(1280, 800),
    padding: EdgeInsets.only(top: 24),
    hinge: Rect.fromLTWH(0, 396, 1280, 8),
  ),
};

void main() {
  setUpAll(_loadFonts);

  Future<void> shoot(
    WidgetTester tester, {
    required String name,
    required _Window window,
    required Brightness brightness,
    required String lang,
    required _Page page,
    required bool expanded,
  }) async {
    final size = window.size;
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = FakeViewPadding(
      left: window.padding.left * 2,
      top: window.padding.top * 2,
      right: window.padding.right * 2,
      bottom: window.padding.bottom * 2,
    );
    addTearDown(tester.view.reset);
    final kv = InMemoryStore();
    final secrets = InMemoryStore();
    await AiSettingsStore(kv, secrets).write(const AiSettings(provider: AiProvider.qwen, qwenKey: 'q'));
    final tracks = [_track(lang, 0), _track(lang, 1)];
    final playback = NowPlayingFakeController(playingState(tracks));
    final lines = _lines[lang]!;
    final source = NowPlayingFakeSource(
      lyrics: {
        't0': SyncedLyrics([for (var i = 0; i < lines.length; i++) LyricLine(i * 4000, lines[i])]),
      },
    );
    final controller = NowPlayingOverlayController(vsync: tester);
    addTearDown(controller.dispose);
    final info = YoinWindowInfo(size.width, size.height, isTabletop: window.hinge != null, hingeBounds: window.hinge);
    controller.window = info;
    controller.height = size.height;
    final boundary = GlobalKey();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: ProviderScope(
          overrides: [
            ...nowPlayingOverrides(controller: playback, source: source),
            upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
            keyValueStoreProvider.overrideWithValue(kv),
            secretStoreProvider.overrideWithValue(secrets),
            aiClientProvider.overrideWithValue(FakeAiClient(reply: _aboutReply[lang]!)),
          ],
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: yoinTheme(brightness),
            locale: Locale(lang),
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
    Future<void> settle([int frames = 30]) async {
      for (var i = 0; i < frames; i++) {
        await tester.pump(const Duration(milliseconds: 100));
      }
    }

    controller.openPlayer();
    await settle();
    // Twenty seconds into the song, so the lyrics have a current line with lines above it.
    playback.emit(playback.state.copyWith(positionMs: 21000));
    // The lyric index reads the playhead (the engine's sample), not the state.
    ProviderScope.containerOf(tester.element(find.byType(NowPlayingScreen)))
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: 21000, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 269000));
    await settle(10);
    if (expanded) {
      controller.expandStage();
      await settle();
    }
    if (page != _Page.lyrics) {
      final label = switch (page) {
        _Page.about => lang == 'zh' ? '关于' : 'About',
        _Page.note => lang == 'zh' ? '笔记' : 'Note',
        _Page.lyrics => '',
      };
      final tab = find.text(label).hitTestable();
      if (tab.evaluate().isNotEmpty) {
        await tester.tap(tab.last);
        await settle();
      }
    }
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(milliseconds: 1));
  }

  for (final MapEntry(key: tag, value: window) in _windows.entries) {
    final portrait = tag.startsWith('phone');
    for (final page in _Page.values) {
      for (final expanded in portrait ? [false, true] : [false]) {
        final pose = '${page.name}-${expanded ? 'expanded' : 'rest'}';
        for (final brightness in Brightness.values) {
          // Dark only for the resting Lyrics / About and the landscape Lyrics: enough to see the colours.
          if (brightness == Brightness.dark && (expanded || page == _Page.note)) continue;
          final name = '$tag-$pose-${brightness.name}-zh';
          testWidgets(name, (tester) async {
            await shoot(
              tester,
              name: name,
              window: window,
              brightness: brightness,
              lang: 'zh',
              page: page,
              expanded: expanded,
            );
          }, skip: _dir.isEmpty);
        }
      }
    }
  }
  for (final (tag, page, expanded) in [
    ('phone-393x852', _Page.lyrics, true),
    ('phone-393x852', _Page.about, false),
    ('land-851x393', _Page.lyrics, false),
  ]) {
    final name = '$tag-${page.name}-${expanded ? 'expanded' : 'rest'}-light-en';
    testWidgets(name, (tester) async {
      await shoot(
        tester,
        name: name,
        window: _windows[tag]!,
        brightness: Brightness.light,
        lang: 'en',
        page: page,
        expanded: expanded,
      );
    }, skip: _dir.isEmpty);
  }

  // ---- Focus on its ink: every touch layout, with the controls stepped away and up, with and without timed lyrics.
  const focusWindows = {
    'phone-360x780': (Size(360, 780), EdgeInsets.only(top: 36, bottom: 24)),
    'phone-412x915': (Size(412, 915), EdgeInsets.only(top: 36, bottom: 24)),
    'square-841x701': (Size(841, 701), EdgeInsets.only(top: 24)),
    'tablet-800x1280': (Size(800, 1280), EdgeInsets.only(top: 24, bottom: 16)),
    'tablet-1280x800': (Size(1280, 800), EdgeInsets.only(top: 24)),
    'land-914x411': (Size(914, 411), EdgeInsets.only(left: 36, bottom: 16)),
  };
  for (final MapEntry(key: tag, value: (size, padding)) in focusWindows.entries) {
    for (final (pose, lang, cover, lyrics, controls, brightness) in [
      ('dark-en', 'en', 3, true, false, Brightness.dark),
      ('dark-en-controls', 'en', 3, true, true, Brightness.dark),
      ('light-zh', 'zh', 4, true, false, Brightness.light),
      ('light-ja-controls', 'ja', 4, true, true, Brightness.light),
      ('nolyrics-dark', 'en', 0, false, false, Brightness.light),
      ('nolyrics-light-controls', 'zh', 4, false, true, Brightness.light),
    ]) {
      testWidgets('focus-$tag-$pose', (tester) async {
        await tester.runAsync(loadInkFonts);
        focusInkFontFallback = const ['HarmonyOS Sans SC'];
        addTearDown(() => focusInkFontFallback = const []);
        final bench = await pumpInkFocus(
          tester,
          size: size,
          padding: padding,
          lang: lang,
          covers: [cover, 2],
          lyrics: lyrics,
          brightness: brightness,
          positionMs: 13500,
        );
        await bench.open();
        await bench.run(1500);
        if (controls) {
          bench.playback.emit(bench.playback.state.copyWith(playWhenReady: false));
          await bench.run(1200);
        }
        expect(tester.takeException(), isNull);
        await bench.shoot('$_dir/focus-$tag-$pose.png');
        await bench.close();
      }, skip: _dir.isEmpty);
    }
  }
}
