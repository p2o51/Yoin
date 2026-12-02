// Screenshots of the tips redrawn on the app's real pages (Android TipDemoRenders, after the 2026-12 redraw):
// each demo at several moments of its loop, dark (and light for the last), with the app's fonts. Off by default:
//
//   flutter test test/tips/tip_pages_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// YOIN_PROBE=true writes a frame every 250ms instead, to find the moments.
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
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/tips/tip_illustration.dart';

import '../support/fake_music_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');
const _only = String.fromEnvironment('YOIN_TIP');
const _probe = bool.fromEnvironment('YOIN_PROBE');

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

/// The moments to keep (ms into the page), per tip.
const _moments = <HomeBubbleTip, List<int>>{
  HomeBubbleTip.albumArtistLink: [1200, 2400, 3000, 3600, 4400, 6000],
  HomeBubbleTip.albumAbout: [1200, 2400, 3400, 4600, 6000, 8000],
  HomeBubbleTip.libraryKindFilter: [1200, 2400, 3400, 4600, 6000, 8000],
  HomeBubbleTip.longPressNote: [1200, 2400, 3400, 4600, 6000, 8000],
  HomeBubbleTip.shareCards: [1200, 2400, 3400, 4600, 6000, 8000],
  HomeBubbleTip.albumLinks: [1200, 2400, 3400, 4600, 6000, 8000],
};

void main() {
  setUpAll(_loadFonts);

  for (final MapEntry(key: tip, value: moments) in _moments.entries) {
    for (final brightness in Brightness.values) {
      testWidgets('tip demo ${tip.name} ${brightness.name}', (tester) async {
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
              theme: yoinTheme(brightness).copyWith(splashFactory: InkRipple.splashFactory),
              supportedLocales: const [Locale('en'), Locale('zh')],
              localizationsDelegates: GlobalMaterialLocalizations.delegates,
              home: Scaffold(
                body: Center(
                  child: RepaintBoundary(
                    key: boundary,
                    child: SizedBox(width: 320, height: 545, child: TipIllustration(tip: tip, playing: true)),
                  ),
                ),
              ),
            ),
          ),
        );
        final keep = _probe ? [for (var t = 250; t < 12000; t += 250) t] : moments;
        var t = 0;
        for (final (i, at) in keep.indexed) {
          if (brightness == Brightness.light && !_probe && i != keep.length - 1) {
            // Light: the answer only.
            while (t < at) {
              await tester.pump(const Duration(milliseconds: 16));
              t += 16;
            }
            continue;
          }
          while (t < at) {
            await tester.pump(const Duration(milliseconds: 16));
            t += 16;
          }
          final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
          await tester.runAsync(() async {
            final image = await render.toImage(pixelRatio: 2);
            final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
            Directory(_dir).createSync(recursive: true);
            final name = _probe ? 't$at' : 'f${i + 1}';
            File('$_dir/tip-${tip.name}-$name-${brightness.name}.png').writeAsBytesSync(bytes!.buffer.asUint8List());
          });
        }
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox());
        await tester.pump(const Duration(seconds: 1));
      }, skip: _dir.isEmpty || (_only.isNotEmpty && _only != tip.name) || (_probe && brightness == Brightness.light));
    }
  }
}
