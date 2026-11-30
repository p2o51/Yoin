// Screenshots of the release labels on a cover's band and at a list row's end (owner 2026-11-29: plain text,
// not chips): BackdropCovers over shapes in a spread of real palette bases (dark navy, mid brown / red / blue,
// the 3 : 1 borderline green, bright yellow, pale grey, and the no-palette fallback) wearing EP / Single /
// EP + version / Single + Live / version + E / EP + E, then a few Library list rows' end marks. Phone-width sheet, light and
// dark, Chinese and English, with the app's fonts. Off by default:
//
//   flutter test test/ui/cover_band_labels_screenshots_test.dart \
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
import 'package:yoin/data/cache/cover_color_cache.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/home/widgets/home_artwork.dart';
import 'package:yoin/home/home_ui_state.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/artwork_image.dart';
import 'package:yoin/ui/component/cover_band_badges.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

/// The shapes' bases: real palette tones (HSL lightness 0.24–0.62, as the extractor tones them), null = no
/// cover (the theme's fallback, secondaryContainer).
const _bases = <(String, int?)>[
  ('navy', 0xFF273353),
  ('brown', 0xFF856B55),
  ('red', 0xFFCD4732),
  ('blue', 0xFF506E99),
  ('green', 0xFF509169),
  ('yellow', 0xFFE0C138),
  ('pale', 0xFFB08D8D),
  ('fallback', null),
];

/// A demo cover's url that names its own palette entry: the index past [DemoArtwork.count] still paints
/// cover `index % count`, but keys its colours apart.
String _url(int column) => DemoArtwork.url(0).replaceFirst(RegExp(r'\d+$'), '${100 + column}');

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
  // The demo covers paint off the fake clock.
  await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 300)));
  for (var i = 0; i < 5; i++) {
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

const _tile = 112.0;
const _sheet = Size(8 * (_tile + 8) + 24, 1130);

class _Sheet extends StatelessWidget {
  const _Sheet({required this.zh});

  final bool zh;

  @override
  Widget build(BuildContext context) {
    final ep = 'EP';
    final single = zh ? '单曲' : 'Single';
    final atmos = zh ? '全景声' : 'Dolby Atmos';
    final marks = <(String?, String?, bool)>[
      (ep, null, false),
      (single, null, false),
      (ep, atmos, false),
      (single, 'Live', false),
      (null, atmos, true),
      (ep, null, true),
    ];
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsets.all(12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          for (final (kind, version, explicit) in marks)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Row(
                spacing: 8,
                children: [
                  for (final (i, (_, base)) in _bases.indexed)
                    BackdropCover(
                      cover: base == null ? null : CoverUrl(_url(i)),
                      kind: HomeCardKind.album,
                      size: _tile,
                      pressMorph: false,
                      kindTag: kind,
                      version: version,
                      explicit: explicit,
                    ),
                ],
              ),
            ),
          const SizedBox(height: 8),
          for (final (title, kind, version, explicit) in <(String, String?, String?, bool)>[
            ('Section.80', ep, null, true),
            ('HUMBLE.', single, null, false),
            ('Midnights', ep, atmos, true),
            ('A Night at the Opera', null, zh ? '全景声 · 2011 年重制豪华版' : 'Dolby Atmos Deluxe Remaster', false),
            ('DAMN.', null, null, true),
            ('good kid, m.A.A.d city', null, 'Deluxe', false),
          ])
            SizedBox(
              width: 412,
              height: 56,
              child: Row(
                children: [
                  const SizedBox(width: 16),
                  Expanded(
                    child: Text(title, style: text.bodyLarge, maxLines: 1, overflow: TextOverflow.ellipsis),
                  ),
                  const SizedBox(width: 8),
                  RowEndBadges(kind: kind, version: version, explicit: explicit),
                  const SizedBox(width: 16),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

void main() {
  setUpAll(() async {
    await _loadFonts();
    for (final (i, (_, base)) in _bases.indexed) {
      if (base != null) CoverColorStore.instance.putBackdrop(_url(i), base, base);
    }
  });

  for (final brightness in Brightness.values) {
    for (final lang in ['zh', 'en']) {
      final tag = '${brightness.name}-$lang';
      testWidgets('cover band labels $tag', (tester) async {
        tester.view.physicalSize = _sheet * 2;
        tester.view.devicePixelRatio = 2;
        addTearDown(tester.view.reset);
        final boundary = GlobalKey();
        await tester.pumpWidget(
          RepaintBoundary(
            key: boundary,
            child: ProviderScope(
              child: MaterialApp(
                debugShowCheckedModeBanner: false,
                theme: yoinTheme(brightness),
                locale: Locale(lang),
                supportedLocales: const [Locale('en'), Locale('zh')],
                localizationsDelegates: GlobalMaterialLocalizations.delegates,
                home: Scaffold(body: _Sheet(zh: lang == 'zh')),
              ),
            ),
          ),
        );
        await _settle(tester);
        await _capture(tester, boundary, 'band-labels-$tag');
        await tester.pumpWidget(const SizedBox());
        await tester.pump(const Duration(milliseconds: 1));
      }, skip: _dir.isEmpty);
    }
  }
}
