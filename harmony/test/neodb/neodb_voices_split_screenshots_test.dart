// Screenshots of the "别人怎么说" page's split button (YOI-98): the page's bottom with NeoDB's button and the
// split button side by side in one centred row (the not-found page: the split button alone), and its ▾ menu
// open, on a phone (393 × 852), light and dark, Chinese and English, with the app's fonts (Google Sans Flex,
// HarmonyOS Sans SC, Yoin Symbols). Off by default:
//
//   flutter test test/neodb/neodb_voices_split_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// Writes PNGs into YOIN_SCREENSHOT_DIR; HarmonyOS Sans SC is read from YOIN_CJK_FONT_DIR, else ~/Library/Fonts.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/neodb/neodb_voices.dart';
import 'package:yoin/neodb/neodb_voices_screen.dart';
import 'package:yoin/neodb/neodb_voices_view_model.dart';
import 'package:yoin/theme/theme.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _phone = Size(393, 852);
const _tablet = Size(1280, 800);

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

const _album = NeoDbAlbumVoices(
  itemUuid: 'main',
  itemUrl: 'https://neodb.social/album/main',
  title: 'OK Computer',
  rating: 9.1,
  ratingCount: 510,
  distribution: [2, 4, 11, 31, 52],
  doubanUrl: 'https://music.douban.com/subject/1/',
);

NeoDbVoice _voice(String id, String text, int rating) =>
    NeoDbVoice(id: id, author: '听众 $id', handle: 'listener$id', rating: rating, text: text);

final _content = NeoDbVoicesContent(
  album: _album,
  voices: [_voice('1', '二十多年过去了，听起来还是像未来来得太早了一点。', 10), _voice('2', 'Airbag 一响就回到那年夏天', 9), _voice('3', 'Lucky', 8)],
  count: 3,
  endReached: true,
);

void main() {
  setUpAll(_loadFonts);

  Future<void> shoot(
    WidgetTester tester, {
    required String name,
    required Brightness brightness,
    required String lang,
    bool menuOpen = false,
    NeoDbVoicesUiState? state,
    Size size = _phone,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    addTearDown(tester.view.reset);
    final boundary = GlobalKey();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: MaterialApp(
          debugShowCheckedModeBanner: false,
          // No InkSparkle: this toolchain can't always load its shader.
          theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
          locale: Locale(lang),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: NeoDbVoicesView(
            state: state ?? _content,
            albumName: 'OK Computer',
            artistName: 'Radiohead',
            onRetry: () {},
            onLoadMore: () {},
            onOpenUrl: (_) {},
            elsewhere: const ElsewhereLinks(discogs: 'https://www.discogs.com/master/21491'),
            leadSite: ElsewhereSite.lead,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    if (menuOpen) {
      await tester.tap(find.bySemanticsLabel(lang == 'zh' ? '更多网站' : 'More sites'));
      await tester.pumpAndSettle();
    }
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 1));
  }

  // NeoDB's button and the split button side by side in one centred row; the not-found page has the split alone.
  for (final brightness in Brightness.values) {
    for (final lang in ['zh', 'en']) {
      final tag = '${brightness.name}-$lang';
      testWidgets('row $tag', (tester) async {
        await shoot(tester, name: 'row-harmony-$tag', brightness: brightness, lang: lang);
      }, skip: _dir.isEmpty);
      testWidgets('row menu $tag', (tester) async {
        await shoot(tester, name: 'row-harmony-menu-$tag', brightness: brightness, lang: lang, menuOpen: true);
      }, skip: _dir.isEmpty);
      testWidgets('row not found $tag', (tester) async {
        await shoot(
          tester,
          name: 'row-harmony-notfound-$tag',
          brightness: brightness,
          lang: lang,
          state: const NeoDbVoicesNotFound('https://neodb.social/search?c=music&q=OK+Computer'),
        );
      }, skip: _dir.isEmpty);
    }
  }

  // 51's sketch (2026-12-16): NeoDB's pill, the site's pill and the ▾ circle, all 40 tall, on a phone and a tablet.
  for (final brightness in Brightness.values) {
    final theme = brightness.name;
    testWidgets('sketch phone $theme', (tester) async {
      await shoot(tester, name: 'sketch-harmony-phone-$theme-zh', brightness: brightness, lang: 'zh');
    }, skip: _dir.isEmpty);
    testWidgets('sketch tablet $theme', (tester) async {
      await shoot(tester, name: 'sketch-harmony-tablet-$theme-zh', brightness: brightness, lang: 'zh', size: _tablet);
    }, skip: _dir.isEmpty);
  }
  testWidgets('sketch menu light', (tester) async {
    await shoot(tester, name: 'sketch-harmony-menu-light-zh', brightness: Brightness.light, lang: 'zh', menuOpen: true);
  }, skip: _dir.isEmpty);
}
