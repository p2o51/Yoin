// Screenshots of the album header after PR #380's port (artist link, "1h 16min", the cover 4 under the header):
// a phone held portrait (412 × 915) at rest, light and dark, English and Chinese; the several-artists chooser
// open; and a Wide window (1280 × 800) with the identity column's cover level with the list. With the app's
// fonts (Google Sans Flex, HarmonyOS Sans SC, Yoin Symbols). Off by default:
//
//   flutter test test/detail/album_header_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// Writes PNGs into YOIN_SCREENSHOT_DIR; HarmonyOS Sans SC is read from YOIN_CJK_FONT_DIR, else ~/Library/Fonts.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/detail/reshape_scaffold.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _titles = [
  'Intro',
  "We Don't Care",
  'Graduation Day',
  'All Falls Down',
  "I'll Fly Away",
  'Spaceship',
  'Jesus Walks',
  'Never Let Me Down',
  'Get Em High',
  'Workout Plan',
  'The New Workout Plan',
  'Slow Jamz',
];

/// Twelve songs of 6:20: 76 minutes, "1h 16min" / 「1 小时 16 分钟」.
Album _album({bool several = false}) {
  final ye = MediaId.subsonic('ar-ye');
  final jay = MediaId.subsonic('ar-jay');
  return Album(
    id: MediaId.subsonic(several ? 'al2' : 'al1'),
    name: several ? 'Watch the Throne' : 'The College Dropout',
    artist: several ? 'JAY-Z' : 'Kanye West',
    artistId: several ? jay : ye,
    coverArt: CoverSourceRelative('al1'),
    releaseDate: several ? '2011-08-08' : '2004-02-10',
    year: several ? 2011 : 2004,
    artistCredits: several ? [ArtistCredit('JAY-Z', jay), ArtistCredit('Kanye West', ye)] : const [],
    songCount: _titles.length,
    tracks: [
      for (final (i, t) in _titles.indexed)
        Track(
          id: MediaId.subsonic('t$i'),
          title: t,
          artist: several ? 'JAY-Z' : 'Kanye West',
          artistId: several ? jay : ye,
          trackNumber: i + 1,
          durationSec: 380,
        ),
    ],
  );
}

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
  // The sibling checkout pubspec.yaml builds Yoin Symbols from.
  await load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
  final cjk = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [
    for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf',
  ]);
}

void main() {
  setUpAll(_loadFonts);

  const phone = Size(412, 915);
  const wide = Size(1280, 800);

  Future<void> shoot(
    WidgetTester tester, {
    required String name,
    required Size size,
    required Brightness brightness,
    required String lang,
    bool several = false,
    bool chooser = false,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    final album = _album(several: several);
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => LibraryFakeSource(albumDetails: {album.id: album})),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      ],
    );
    addTearDown(c.dispose);
    c.listen(playbackControllerProvider, (_, _) {});
    final boundary = GlobalKey();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: UncontrolledProviderScope(
          container: c,
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            // No InkSparkle: this toolchain can't load its shader.
            theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
            locale: Locale(lang),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            // The window the page lays out for (Compact phone, Wide tablet), as the app root provides it.
            builder: (context, child) => YoinWindowScope.measured(child: child!),
            home: Builder(
              builder: (context) => Scaffold(
                body: Center(
                  child: TextButton(
                    onPressed: () => DetailRoutes.openAlbum(context, album.id),
                    child: const Text('open'),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
    Future<void> settle() async {
      for (var i = 0; i < 25; i++) {
        await tester.pump(const Duration(milliseconds: 100));
      }
    }

    await tester.tap(find.text('open'));
    await settle();
    if (chooser) {
      await tester.tap(
        find.descendant(of: find.byType(DetailBarHeader), matching: find.text(album.artist!, findRichText: true)),
      );
      await settle();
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
    await tester.pump(const Duration(milliseconds: 1));
  }

  for (final brightness in Brightness.values) {
    for (final lang in ['en', 'zh']) {
      final tag = '${brightness.name}-$lang';
      testWidgets('album header phone $tag', (tester) async {
        await shoot(tester, name: 'album-header-phone-$tag', size: phone, brightness: brightness, lang: lang);
      }, skip: _dir.isEmpty);
    }
  }
  for (final lang in ['en', 'zh']) {
    testWidgets('album header chooser phone light $lang', (tester) async {
      await shoot(
        tester,
        name: 'album-header-chooser-phone-light-$lang',
        size: phone,
        brightness: Brightness.light,
        lang: lang,
        several: true,
        chooser: true,
      );
    }, skip: _dir.isEmpty);
    testWidgets('album header wide light $lang', (tester) async {
      await shoot(tester, name: 'album-header-wide-light-$lang', size: wide, brightness: Brightness.light, lang: lang);
    }, skip: _dir.isEmpty);
  }
}
