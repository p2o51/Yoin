// Screenshots of the song sheet's record row (Android Polish1203Renders SongSheet, owner 2026-12-03): the sheet as
// the album page's long-press opens it, its notes · About counts and score in the bar and the note button at its
// end, at 9.2 (light and dark, Chinese and English), 10, 1, notes only and unrated. A phone held portrait
// (393 × 852), with the app's fonts. Off by default:
//
//   flutter test test/ui/track_menu_record_screenshots_test.dart \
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
import 'package:yoin/data/model/model.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/component_strings.dart';
import 'package:yoin/ui/component/track_menu_record_row.dart';
import 'package:yoin/ui/component/track_menu_sheet.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _phone = Size(393, 852);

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

/// The sheet as the album page's long-press opens it, over a scrim.
class _SongSheet extends StatelessWidget {
  const _SongSheet({required this.notes, required this.about, required this.rating});

  final int notes;
  final int about;
  final double? rating;

  @override
  Widget build(BuildContext context) {
    final strings = ComponentStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final track = Track(id: MediaId.subsonic('t1'), title: 'GRWM (Get Ready With Me)', artist: 'ILLIT');
    void none() {}
    return ColoredBox(
      color: colors.scrim.withValues(alpha: 0.32),
      child: Align(
        alignment: Alignment.bottomCenter,
        child: DecoratedBox(
          decoration: ShapeDecoration(
            color: colors.surfaceContainerLow,
            shape: const RoundedRectangleBorder(borderRadius: BorderRadius.vertical(top: Radius.circular(28))),
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 22),
                child: Container(
                  width: 32,
                  height: 4,
                  decoration: ShapeDecoration(
                    color: colors.onSurfaceVariant.withValues(alpha: 0.4),
                    shape: const StadiumBorder(),
                  ),
                ),
              ),
              TrackMenuContent(
                track: track,
                record: TrackMenuRecord(
                  songId: track.id.toString(),
                  notes: notes,
                  about: about,
                  rating: rating,
                  onRatingCommit: (_) {},
                  onOpenScrapbook: none,
                ),
                quick: [
                  TrackMenuQuickAction(
                    id: TrackMenuActionId.addToQueue,
                    label: strings.addToQueue,
                    icon: YoinSymbols.queue,
                    keepsOpen: true,
                    onTap: none,
                  ),
                  TrackMenuQuickAction(
                    id: TrackMenuActionId.favorite,
                    label: strings.favorited,
                    icon: YoinSymbols.favoriteFilled,
                    keepsOpen: true,
                    checked: true,
                    onTap: none,
                  ),
                  TrackMenuQuickAction(
                    id: TrackMenuActionId.share,
                    label: strings.share,
                    icon: YoinSymbols.share,
                    keepsOpen: false,
                    onTap: none,
                  ),
                ],
                groups: [
                  [TrackMenuRow(strings.addToPlaylist, YoinSymbols.playlist, none)],
                  [
                    TrackMenuRow(strings.goToAlbum, YoinSymbols.album, none),
                    TrackMenuRow(strings.goToArtist, YoinSymbols.artist, none),
                  ],
                ],
                onQuick: (_) {},
                onRow: (_) {},
              ),
            ],
          ),
        ),
      ),
    );
  }
}

void main() {
  setUpAll(_loadFonts);

  final cases = <(String, Brightness, String, int, int, double?)>[
    ('trackmenu', Brightness.light, 'zh', 4, 2, 9.2),
    ('trackmenu', Brightness.dark, 'zh', 4, 2, 9.2),
    ('trackmenu', Brightness.light, 'en', 4, 2, 9.2),
    ('trackmenu', Brightness.dark, 'en', 4, 2, 9.2),
    ('trackmenu-10', Brightness.light, 'zh', 12, 3, 10),
    ('trackmenu-10', Brightness.dark, 'zh', 12, 3, 10),
    ('trackmenu-1', Brightness.light, 'zh', 0, 1, 1),
    ('trackmenu-1', Brightness.dark, 'zh', 0, 1, 1),
    ('trackmenu-notes-only', Brightness.light, 'zh', 1, 0, 3.4),
    ('trackmenu-unrated', Brightness.light, 'zh', 0, 0, null),
    ('trackmenu-unrated', Brightness.dark, 'zh', 0, 0, null),
  ];

  for (final (scene, brightness, lang, notes, about, rating) in cases) {
    final name = '$scene-${brightness.name}-$lang';
    testWidgets('song sheet $name', (tester) async {
      tester.view.physicalSize = _phone * 2;
      tester.view.devicePixelRatio = 2;
      tester.view.padding = const FakeViewPadding(bottom: 16 * 2);
      addTearDown(tester.view.reset);
      final boundary = GlobalKey();
      await tester.pumpWidget(
        RepaintBoundary(
          key: boundary,
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
            locale: Locale(lang),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            home: Scaffold(
              body: _SongSheet(notes: notes, about: about, rating: rating),
            ),
          ),
        ),
      );
      for (var i = 0; i < 30; i++) {
        await tester.pump(const Duration(milliseconds: 100));
      }
      final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
      await tester.runAsync(() async {
        final image = await render.toImage(pixelRatio: 2);
        final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
        Directory(_dir).createSync(recursive: true);
        File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
      });
    }, skip: _dir.isEmpty);
  }
}
