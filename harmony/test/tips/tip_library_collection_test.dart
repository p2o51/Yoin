// One Library's stepped tip (Android #448, TipSteppedScenesTest / TipRegistryTest): its place, day and copy, the
// caption under the phone at each step, and the real Library on the phone giving each step's answer. With
// YOIN_SCREENSHOT_DIR set it also writes every step, in English and in Chinese:
//
//   flutter test test/tips/tip_library_collection_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/home/home_bubble_tips.dart';
import 'package:yoin/library/library_collection.dart' show LibraryLayout;
import 'package:yoin/library/library_morph_cell.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/tips/demo_steps.dart';
import 'package:yoin/tips/tip_illustration.dart';
import 'package:yoin/tips/tip_scene_library_collection.dart';

import '../support/fake_music_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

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
  final cjk = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [
    for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf',
  ]);
}

/// Each step's moment (ms into the page) and its name.
const _steps = [
  (1500, '1-all-grid'),
  (4200, '2-artists'),
  (6800, '2b-albums'),
  (9500, '3-singles-eps'),
  (12800, '4-list'),
  (15800, '5-all-still-list'),
  (18800, '5b-grid-again'),
];

Future<GlobalKey> _pump(WidgetTester tester, Locale locale) async {
  tester.view.physicalSize = const Size(900, 1500) * 2;
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
  final store = InMemoryStore();
  final boundary = GlobalKey();
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        keyValueStoreProvider.overrideWithValue(store),
        secretStoreProvider.overrideWithValue(store),
        musicSourceFactoryProvider.overrideWithValue((_) => FakeMusicSource()),
      ],
      child: MaterialApp(
        debugShowCheckedModeBanner: false,
        locale: locale,
        theme: yoinTheme(Brightness.light).copyWith(splashFactory: InkRipple.splashFactory),
        supportedLocales: const [Locale('en'), Locale('zh')],
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        home: Scaffold(
          body: Center(
            child: RepaintBoundary(
              key: boundary,
              child: const SizedBox(
                width: 320,
                height: 680,
                child: TipIllustration(tip: HomeBubbleTip.libraryCollection, playing: true),
              ),
            ),
          ),
        ),
      ),
    ),
  );
  return boundary;
}

Future<void> _advanceTo(WidgetTester tester, int at, List<int> clock) async {
  while (clock[0] < at) {
    await tester.pump(const Duration(milliseconds: 16));
    clock[0] += 16;
  }
}

/// The step the dots show (the stretched one).
int _shownStep(WidgetTester tester) {
  final steps = tester.widget<DemoSteps>(find.byType(DemoSteps));
  return demoStepShown(steps.step, steps.lines.length);
}

bool _listShown(WidgetTester tester) =>
    tester.widgetList<LibraryMorphCell>(find.byType(LibraryMorphCell)).any((c) => c.progress.value > 0.99);

void main() {
  // The app's fonts (the repo's Google Sans Flex at least): the script finds the chips where the page lays them out.
  setUpAll(_loadFonts);

  test('One Library comes right after Magic sharing with its day, its copy and every step\'s caption (Android #448)', () {
    // Android order: Magic sharing, then One Library.
    expect(HomeBubbleTip.values.take(2), [HomeBubbleTip.magicSharing, HomeBubbleTip.libraryCollection]);
    expect(HomeBubbleTip.libraryCollection.updated, DateTime(2026, 12, 3));
    expect(HomeBubbleTip.available('ohos'), contains(HomeBubbleTip.libraryCollection));
    // home_tip_library_collection(_title), bd3287c0b.
    expect(HomeBubbleTip.libraryCollection.title(zh: false), 'One Library');
    expect(HomeBubbleTip.libraryCollection.title(zh: true), '资料库合为一处');
    expect(
      HomeBubbleTip.libraryCollection.text(zh: false),
      'Playlists, artists, and albums live in one grid — filter with chips or switch to a list from the sort row',
    );
    expect(HomeBubbleTip.libraryCollection.text(zh: true), '播放列表、艺术家和专辑排在同一个网格里，点标签筛选，在排序栏右侧随时切回列表');
    expect(libraryCollectionSteps, hasLength(5));
    expect(libraryCollectionSteps.map((l) => l.en), [
      'Playlists, artists, and albums in one grid',
      'Tap a chip to filter by kind',
      'Narrow albums further by release type',
      'Use the sort row toggle to switch to a list',
      'Tap ✕ to show all — your layout stays',
    ]);
    expect(libraryCollectionSteps.map((l) => l.zh), [
      '播放列表、艺术家和专辑，都排在同一个网格里',
      '轻点顶部标签，只看这一类',
      '选「专辑」后，还能按发行类型再筛',
      '点排序栏右侧图标，切换成列表',
      '点 ✕ 回到全部，选好的排版会一直保留',
    ]);
    expect(demoStepShown(-1, 5), 0);
    expect(demoStepShown(9, 5), 4);
    expect(demoStepShown(3, 0), 0);
  });

  testWidgets('One Library steps through filter, kind and layout on the real Library', (tester) async {
    await _pump(tester, const Locale('en'));
    final clock = [0];
    // 1. All: the playlists among the albums and artists, as a grid.
    await _advanceTo(tester, 1500, clock);
    expect(_shownStep(tester), 0);
    expect(find.text('Playlists, artists, and albums in one grid'), findsOneWidget);
    expect(find.text('Late Night Drive'), findsWidgets);
    expect(_listShown(tester), isFalse);
    // 2. Artists: a filter, the playlists gone.
    await _advanceTo(tester, 4200, clock);
    expect(_shownStep(tester), 1);
    expect(find.text('Tap a chip to filter by kind'), findsOneWidget);
    expect(find.text('Late Night Drive'), findsNothing);
    expect(find.text('The Lanterns'), findsWidgets);
    // 3. Albums › Singles & EPs.
    await _advanceTo(tester, 9500, clock);
    expect(_shownStep(tester), 2);
    // 4. The switch: a list now.
    await _advanceTo(tester, 12800, clock);
    expect(_shownStep(tester), 3);
    expect(_listShown(tester), isTrue);
    // 5. ✕: All again, still a list; then the grid.
    await _advanceTo(tester, 15800, clock);
    expect(_shownStep(tester), 4);
    expect(find.text('Late Night Drive'), findsWidgets);
    expect(_listShown(tester), isTrue);
    await _advanceTo(tester, 18800, clock);
    expect(_listShown(tester), isFalse);
    expect(LibraryLayout.values, hasLength(2));
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 1));
  });

  group('renders', () {
    for (final locale in const [Locale('en'), Locale('zh')]) {
      testWidgets('One Library ${locale.languageCode}', (tester) async {
        final boundary = await _pump(tester, locale);
        final clock = [0];
        for (final (at, name) in _steps) {
          await _advanceTo(tester, at, clock);
          final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
          await tester.runAsync(() async {
            final image = await render.toImage(pixelRatio: 2);
            final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
            Directory(_dir).createSync(recursive: true);
            File(
              '$_dir/harmony-LibraryCollection-${locale.languageCode}-$name.png',
            ).writeAsBytesSync(bytes!.buffer.asUint8List());
          });
        }
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox());
        await tester.pump(const Duration(seconds: 1));
      }, skip: _dir.isEmpty);
    }
  });
}
