// Song rows' "artist  album" sharing the line (Android MetaOverflow.Share; MetaLineTest.kt's cases).
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/meta_line.dart';
import 'package:yoin/ui/component/song_list_item.dart';

/// `--dart-define=YOIN_SCREENSHOT_DIR=…` also writes a before / after frame.
const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

const _artist = 'Kendrick Lamar, SZA, Travis Scott & Future';
const _album = 'Black Panther: The Album (Music From and Inspired By)';

List<double> _share(List<double> natural, double maxWidth, {List<bool>? fixed, double minShare = 0}) =>
    metaLineShareWidths(
      natural: natural,
      fixed: fixed ?? List.filled(natural.length, false),
      gap: 12,
      maxWidth: maxWidth,
      minShare: minShare,
    );

void main() {
  group('metaLineShareWidths', () {
    test('should_keepNaturalWidths_when_everyGroupFits', () => expect(_share([40, 30], 100), [40, 30]));

    test('should_splitThreeToTwo_when_bothAreTooLong', () => expect(_share([500, 500], 212), [120, 80]));

    test('should_giveTheRestToTheLongOne_when_theOtherIsShort', () {
      expect(_share([500, 40], 212), [160, 40]);
      expect(_share([30, 500], 212), [30, 170]);
    });

    test('should_keepCountsWhole_when_namesAreTooLong', () {
      expect(_share([400, 50], 200, fixed: [false, true]), [138, 50]);
    });

    test('should_dropTheLaterGroup_when_itWouldBeSqueezedToADot', () {
      expect(_share([500, 500], 60, minShare: 30), [60, 0]);
    });

    test('should_cutTheFirstToTheLine_when_nothingElseFits', () {
      expect(_share([500], 10), [10]);
      expect(_share([500, 500], 0), [0, 0]);
      expect(_share([], 100), isEmpty);
    });

    test('should_neverPassTheLine_when_groupsKeepTheirWidth', () {
      expect(_share([80, 80], 100, fixed: [true, true]), [80, 0]);
      expect(_share([80, 80, 60], 100, fixed: [true, true, false]), [80, 0, 0]);
    });
  });

  Future<void> pump(WidgetTester tester, Widget child, {double width = 212, TextDirection? direction}) =>
      tester.pumpWidget(
        MaterialApp(
          theme: yoinTheme(Brightness.light),
          home: Scaffold(
            body: Directionality(
              textDirection: direction ?? TextDirection.ltr,
              child: Center(
                child: SizedBox(width: width, child: child),
              ),
            ),
          ),
        ),
      );

  Rect rectOf(WidgetTester tester, String text) => tester.getRect(find.text(text, findRichText: true));

  testWidgets('should_showBothCut_when_artistAndAlbumAreLong', (tester) async {
    await pump(tester, const MetaLine(groups: [MetaPlain(_artist), MetaMuted(_album)], overflow: MetaOverflow.share));
    final line = tester.getRect(find.byType(MetaLine));
    final artist = rectOf(tester, _artist);
    final album = rectOf(tester, _album);
    expect(artist.left, line.left);
    expect(artist.width, closeTo(120, 0.01));
    expect(album.left, closeTo(artist.right + MetaLineTokens.groupGap, 0.01));
    expect(album.width, closeTo(80, 0.01));
    expect(tester.takeException(), isNull);
  });

  testWidgets('should_showAShortAlbumWhole_when_theArtistIsLong', (tester) async {
    await pump(tester, const MetaLine(groups: [MetaPlain(_artist), MetaMuted('DAMN.')], overflow: MetaOverflow.share));
    final album = find.text('DAMN.', findRichText: true);
    expect(tester.renderObject<RenderParagraph>(album).didExceedMaxLines, isFalse);
    expect(tester.getRect(album).right, closeTo(tester.getRect(find.byType(MetaLine)).right, 1));
  });

  testWidgets('should_dropTheAlbum_when_theLineIsTooNarrowForTwo', (tester) async {
    await pump(
      tester,
      const MetaLine(groups: [MetaPlain(_artist), MetaMuted(_album)], overflow: MetaOverflow.share),
      width: 90,
    );
    expect(find.text(_album, findRichText: true), findsNothing);
    expect(rectOf(tester, _artist).width, closeTo(90, 0.01));
  });

  testWidgets('should_keepDroppingTheAlbum_when_theLineDoesNotShare', (tester) async {
    await pump(tester, const MetaLine(groups: [MetaPlain(_artist), MetaMuted(_album)]));
    expect(find.text(_album, findRichText: true), findsNothing);
  });

  testWidgets('should_startAtTheRight_when_rightToLeft', (tester) async {
    await pump(
      tester,
      const MetaLine(groups: [MetaPlain(_artist), MetaMuted(_album)], overflow: MetaOverflow.share),
      direction: TextDirection.rtl,
    );
    expect(rectOf(tester, _album).right, lessThan(rectOf(tester, _artist).left));
  });

  testWidgets('should_shareTheSongRow_when_itsNamesAreLong', (tester) async {
    if (_dir.isNotEmpty) {
      final font = File('assets/fonts/GoogleSansFlex-Variable.ttf').readAsBytesSync();
      await (FontLoader('GoogleSansFlex')..addFont(Future.value(ByteData.sublistView(font)))).load();
    }
    final boundary = GlobalKey();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [activeSourceProvider.overrideWith((ref) async => null)],
        child: MaterialApp(
          debugShowCheckedModeBanner: false,
          theme: yoinTheme(Brightness.light),
          home: Scaffold(
            body: Center(
              child: RepaintBoundary(
                key: boundary,
                child: SizedBox(
                  width: 360,
                  child: Material(
                    child: SongListItem(
                      title: 'All The Stars',
                      coverUrl: null,
                      artist: _artist,
                      album: _album,
                      durationSec: 232,
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pump(const Duration(milliseconds: 300));
    if (_dir.isNotEmpty) {
      await tester.runAsync(() async {
        final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
        final image = await render.toImage(pixelRatio: 3);
        final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
        Directory(_dir).createSync(recursive: true);
        File('$_dir/song-row.png').writeAsBytesSync(bytes!.buffer.asUint8List());
      });
    }
    final artist = rectOf(tester, _artist);
    final album = rectOf(tester, _album);
    expect(artist.width / album.width, closeTo(3 / 2, 0.01));
  });
}
