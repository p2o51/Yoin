// Screenshots of the 12-01 / 12-03 small fixes on HarmonyOS (parity h7, Android #433 #434 #450): Library
// search's marker over three cover schemes, the scrapbook's tappable "also showing" line and the rating clear
// button while held and with the finger over it, light and dark; and the phone's Home shelves (108 covers).
// Off by default:
//
//   flutter test test/ui/parity_h7_screenshots_test.dart \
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
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/search/search_match.dart';
import 'package:yoin/detail/album_link_widgets.dart';
import 'package:yoin/detail/album_scrapbook.dart';
import 'package:yoin/detail/album_scrapbook_page.dart' show ScrapbookColors;
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/library/library_search_tiles.dart' show MarkedText;
import 'package:yoin/nowplaying/rating_and_heart.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/color_scheme.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../home/home_fakes.dart';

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

Future<void> _capture(WidgetTester tester, GlobalKey boundary, String name) async {
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await render.toImage(pixelRatio: 2);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(_dir).createSync(recursive: true);
    File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}

/// Cover seeds: Yoin's violet, a green cover (a lime tertiary in SPEC_2025's dark), a red one.
const _seeds = [Color(0xFF6750A4), Color(0xFF4E7A3A), Color(0xFFC62828)];

class _Panel extends StatelessWidget {
  const _Panel({required this.lang});

  final String lang;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final colors = ScrapbookColors.of(scheme);
    final one = RatingClearTarget()..armed = true;
    final over = RatingClearTarget()
      ..armed = true
      ..over = true;
    const hit = 'GRWM';
    final line = lang == 'zh' ? '早上 $hit 的时候一直在放' : 'On repeat during my morning $hit';
    final start = line.indexOf(hit);
    return Container(
      color: scheme.surface,
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12,
        children: [
          MarkedText(
            text: hit,
            marks: const [SearchRange(0, 4)],
            style: text.titleMedium!.copyWith(color: scheme.onSurface),
            maxLines: 1,
          ),
          MarkedText(
            text: line,
            marks: [SearchRange(start, start + hit.length)],
            style: text.bodyMedium!.copyWith(color: scheme.onSurfaceVariant),
            maxLines: 2,
          ),
          ScrapLinkedLine(
            piece: ScrapLinked(
              copies: [ScrapLinkedCopy(id: MediaId.subsonic('a2'), name: 'Lover (Deluxe)')],
            ),
            colors: colors,
            onOpen: (_) {},
          ),
          Row(
            spacing: 24,
            children: [
              DecoratedBox(
                decoration: BoxDecoration(color: colors.ask, borderRadius: BorderRadius.circular(16)),
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                  child: Text(
                    lang == 'zh' ? '关于' : 'About',
                    style: text.labelLarge!.copyWith(
                      color: colors.onAsk,
                      decoration: TextDecoration.underline,
                      decorationColor: colors.onAsk,
                    ),
                  ),
                ),
              ),
              RatingClearSlot(target: one, starred: false, child: const SizedBox.square(dimension: 44)),
              RatingClearSlot(target: over, starred: false, child: const SizedBox.square(dimension: 44)),
            ],
          ),
        ],
      ),
    );
  }
}

void main() {
  setUpAll(_loadFonts);

  for (final brightness in Brightness.values) {
    for (final lang in ['en', 'zh']) {
      final tag = '${brightness.name}-$lang';
      testWidgets('markers and clear $tag', (tester) async {
        tester.view.physicalSize = const Size(412 * 3, 260) * 2;
        tester.view.devicePixelRatio = 2;
        addTearDown(tester.view.reset);
        final boundary = GlobalKey();
        await tester.pumpWidget(
          RepaintBoundary(
            key: boundary,
            child: MaterialApp(
              debugShowCheckedModeBanner: false,
              theme: yoinTheme(brightness),
              locale: Locale(lang),
              supportedLocales: const [Locale('en'), Locale('zh')],
              localizationsDelegates: GlobalMaterialLocalizations.delegates,
              home: Scaffold(
                body: Row(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (final seed in _seeds)
                      Expanded(
                        child: Theme(
                          data: yoinTheme(brightness).copyWith(colorScheme: yoinExpressiveScheme(seed, brightness)),
                          child: _Panel(lang: lang),
                        ),
                      ),
                  ],
                ),
              ),
            ),
          ),
        );
        for (var i = 0; i < 20; i++) {
          await tester.pump(const Duration(milliseconds: 50));
        }
        await _capture(tester, boundary, 'h7-markers-clear-$tag');
      }, skip: _dir.isEmpty);

      testWidgets('home shelves phone $tag', (tester) async {
        HomeViewModel.clearProcessCache();
        HomeScreen.resetProcessState();
        tester.view.physicalSize = const Size(412, 2000) * 2;
        tester.view.devicePixelRatio = 2;
        addTearDown(tester.view.reset);
        final h = await homeContainer(
          store: InMemoryStore(),
          source: HomeFakeSource(
            starred: Starred(
              tracks: [for (var i = 0; i < 8; i++) track('s$i', starred: '2026-11-1${i % 3}T00:00:00Z')],
              albums: [for (var i = 0; i < 8; i++) album('n$i', starred: '2026-11-0${1 + i % 9}T00:00:00Z')],
            ),
            playlists: [for (var i = 0; i < 6; i++) playlist('p$i')],
            recent: [
              Album(
                id: MediaId.subsonic('long'),
                name: 'A Very Long Album Title That Scrolls',
                artist: 'Artist',
                coverArt: CoverSourceRelative('long'),
              ),
              for (var i = 0; i < 8; i++) album('r$i'),
            ],
          ),
          log: MemoryActivityLog([for (var i = 0; i < 8; i++) albumEvent('a$i', minutesAgo: i * 3 + 1)]),
        );
        final boundary = GlobalKey();
        await tester.pumpWidget(
          RepaintBoundary(
            key: boundary,
            child: UncontrolledProviderScope(
              container: h.container,
              child: MaterialApp(
                debugShowCheckedModeBanner: false,
                theme: yoinTheme(brightness),
                locale: Locale(lang),
                supportedLocales: const [Locale('en'), Locale('zh')],
                localizationsDelegates: GlobalMaterialLocalizations.delegates,
                builder: (context, child) => YoinWindowScope.measured(child: child!),
                home: const Scaffold(body: HomeScreen()),
              ),
            ),
          ),
        );
        for (var i = 0; i < 60; i++) {
          await tester.pump(const Duration(milliseconds: 32));
        }
        await _capture(tester, boundary, 'h7-home-shelves-phone-$tag');
        await tester.pumpWidget(const SizedBox.shrink());
        await tester.pump(const Duration(seconds: 1));
        h.container.dispose();
      }, skip: _dir.isEmpty);
    }
  }
}
