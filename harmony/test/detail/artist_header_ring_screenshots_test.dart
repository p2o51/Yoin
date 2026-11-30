// Screenshots of the artist page's header at every width its hero changes at (owner 2026-11-30: at Wide the ring
// round the portrait ran into the name and the meta line). Built on the discography screenshots' data:  (owner 2026-11-27: SZA, US catalogue 2026-11-30,
// with Apple's " - Single" names and explicit / clean twins), phone and tablet, light and dark, English and Chinese, with the
// app's fonts. Off by default:
//
//   flutter test test/detail/artist_header_ring_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// Writes PNGs into YOIN_SCREENSHOT_DIR (artist-header-<frame>-<theme>-<lang>.png).
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

final _artistId = MediaId(MediaId.providerAppleMusic, '605800394');

Album _am(String id, String name, ContentRating? rating, String date, int tracks, ReleaseType kind) => Album(
  id: MediaId(MediaId.providerAppleMusic, id),
  name: name,
  artist: 'SZA',
  artistId: _artistId,
  songCount: tracks,
  year: int.parse(date.substring(0, 4)),
  releaseType: kind,
  releaseDate: date,
  contentRating: rating,
);

final _sza = ArtistDetail(
  id: _artistId,
  name: 'SZA',
  albums: [
    _am('1865239526', 'girl, get up. - Single', ContentRating.explicit, '2025-12-30', 1, ReleaseType.single),
    _am('1840031100', 'PT Cruiser - Single', ContentRating.explicit, '2025-10-15', 1, ReleaseType.single),
    _am('1796270264', 'SOS Deluxe: LANA', ContentRating.clean, '2025-02-08', 42, ReleaseType.album),
    _am('1865289044', 'girl, get up. - Single', ContentRating.clean, '2025-12-29', 1, ReleaseType.single),
    _am('1786643044', 'SOS Deluxe: LANA', ContentRating.explicit, '2024-12-20', 38, ReleaseType.album),
    _am('1794644675', 'SOS Deluxe: LANA', ContentRating.explicit, '2024-12-20', 42, ReleaseType.album),
    _am('1732348411', 'Saturn - Single', null, '2024-02-22', 5, ReleaseType.single),
    _am('1657869377', 'SOS', ContentRating.explicit, '2022-12-09', 23, ReleaseType.album),
    _am('1658650093', 'SOS', ContentRating.clean, '2022-12-09', 23, ReleaseType.album),
    _am('1648735510', 'Shirt - Single', ContentRating.explicit, '2022-10-28', 1, ReleaseType.single),
    _am('1648979398', 'Shirt - Single', ContentRating.clean, '2022-10-28', 1, ReleaseType.single),
    _am('1239976329', 'Ctrl', ContentRating.explicit, '2017-06-09', 14, ReleaseType.album),
    _am('1239977075', 'Ctrl', ContentRating.clean, '2017-06-09', 14, ReleaseType.album),
  ],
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
  final cjk = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [
    for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf',
  ]);
}

Future<void> _settle(WidgetTester tester, {int frames = 25}) async {
  for (var i = 0; i < frames; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

Future<void> _capture(WidgetTester tester, GlobalKey boundary, String name) async {
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await render.toImage(pixelRatio: 2);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(_dir).createSync(recursive: true);
    File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}

void main() {
  setUpAll(_loadFonts);

  const sizes = {
    'phone-412x915': Size(412, 915),
    'fold-673x841': Size(673, 841),
    'fold-841x673': Size(841, 673),
    'tablet-800x1280': Size(800, 1280),
    'tablet-pane-656x800': Size(656, 800),
    'tablet-1280x800': Size(1280, 800),
    'desktop-1440x900': Size(1440, 900),
  };

  Future<void> artist(WidgetTester tester, String device, Size size, Brightness brightness, String lang) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => LibraryFakeSource(artistDetails: {_artistId: _sza})),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        memoryStoreProvider.overrideWith((ref) async => MemoryStore(InMemoryStore(), profileId: 'p')),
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
          // The window the page reads its layout from (the app's shell provides it from its own box).
          child: YoinWindowScope(
            info: YoinWindowInfo(size.width, size.height),
            child: MaterialApp(
              debugShowCheckedModeBanner: false,
              theme: yoinTheme(brightness),
              locale: Locale(lang),
              supportedLocales: const [Locale('en'), Locale('zh')],
              localizationsDelegates: GlobalMaterialLocalizations.delegates,
              home: Builder(
                builder: (context) => Scaffold(
                  body: Center(
                    child: TextButton(
                      onPressed: () => DetailRoutes.openArtist(context, _artistId),
                      child: const Text('open'),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('open'));
    await _settle(tester, frames: 40);
    await _capture(tester, boundary, 'artist-header-$device-${brightness.name}-$lang');
  }

  for (final MapEntry(key: device, value: size) in sizes.entries) {
    for (final brightness in [Brightness.light]) {
      for (final lang in ['zh']) {
        testWidgets(
          'artist header $device ${brightness.name} $lang',
          (tester) => artist(tester, device, size, brightness, lang),
          skip: _dir.isEmpty,
        );
      }
    }
  }
}
