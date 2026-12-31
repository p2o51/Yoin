// The tide code on share images (YOI-246, Android ShareImageTest / ShareSheetTest / ShareBackdropInkTest): on every
// layout as a Card and as a Story, whole and read back off the export; the mark alone without one; never in the sign's
// way or cut a title; the dot paper blank behind it; the sheet waits for none and changes no image under way.
import 'dart:async';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/share_tide_codes.dart';
import 'package:yoin/data/tidecode/tide_code.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';
import 'package:yoin/data/tidecode/tide_pictures.dart';
import 'package:yoin/nowplaying/lyrics_share.dart';
import 'package:yoin/nowplaying/share_brand.dart';
import 'package:yoin/nowplaying/share_cards.dart';
import 'package:yoin/nowplaying/share_content.dart';
import 'package:yoin/nowplaying/share_sheet.dart';
import 'package:yoin/platform/share/image_share.dart';
import 'package:yoin/theme/theme.dart';

import 'share_fixtures.dart';

final _code = TideCodeContent(TideCodeKind.song, 1440316771).id;

final _image = GlobalKey();

Future<void> _draw(
  WidgetTester tester,
  ShareLayout layout,
  ShareFormat format, {
  ShareContent? content,
  int? code,
  ShareTone tone = ShareTone.soft,
}) => tester.pumpWidget(
  ProviderScope(
    child: MaterialApp(
      theme: yoinTheme(Brightness.light),
      home: Scaffold(
        body: SingleChildScrollView(
          child: Center(
            child: ShareTideCodeScope(
              id: code,
              child: RepaintBoundary(
                key: _image,
                child: ShareImage(
                  content: content ?? shareFixture(cover: false),
                  layout: layout,
                  format: format,
                  tone: tone,
                  animateTone: false,
                ),
              ),
            ),
          ),
        ),
      ),
    ),
  ),
);

ShareContent _titled(String title) {
  final base = shareFixture(cover: false);
  return ShareContent(
    song: ShareSong(
      songId: base.song.songId,
      title: title,
      artist: 'Ann',
      coverArtUrl: null,
      durationMs: base.song.durationMs,
    ),
    lyrics: base.lyrics,
    about: base.about,
    note: base.note,
  );
}

final _codes = find.byType(ShareTideCode);

Rect _rect(WidgetTester tester, Finder finder) {
  final box = tester.renderObject<RenderBox>(finder);
  return MatrixUtils.transformRect(box.getTransformTo(null), Offset.zero & box.size);
}

Future<int?> _readBack(WidgetTester tester, ShareFormat format) async {
  final boundary = tester.renderObject<RenderRepaintBoundary>(find.byKey(_image));
  return tester.runAsync<int?>(() async {
    final image = await boundary.toImage(pixelRatio: sharePixelRatio(format) / 2);
    final pixels = (await image.toByteData(format: ui.ImageByteFormat.rawStraightRgba))!;
    final id = TideCode.decode(TidePictures.grayOf(pixels.buffer.asUint8List(), image.width, image.height))?.id;
    image.dispose();
    return id;
  });
}

/// Answers when it is told to; [now] at once.
class _Source implements ShareCodeSource {
  _Source({this.now});

  final int? now;
  final answer = Completer<int?>();

  @override
  int? known(ShareSong song) => now;

  @override
  Future<int?> codeFor(ShareSong song) => answer.future;
}

/// Shares when it is told to.
class _Share implements ImageShare {
  final saved = Completer<bool>();

  @override
  bool get canSave => true;

  @override
  Future<bool> save(Uint8List png, {required String fileName}) => saved.future;

  @override
  Future<bool> share(Uint8List png, {required String fileName, String? caption}) async => true;
}

Future<_Share> _open(WidgetTester tester, ShareCodeSource? codes) async {
  tester.view.physicalSize = const Size(412, 915);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  final share = _Share();
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        imageShareProvider.overrideWithValue(share),
        shareLayoutStoreProvider.overrideWithValue(ShareLayoutStore.inMemory()),
      ],
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () => showShareSheet(
              context,
              content: shareFixture(cover: false),
              initialTab: ShareTab.lyrics,
              onMessage: (_) {},
              tideCodes: codes,
            ),
            child: const Text('open'),
          ),
        ),
      ),
    ),
  );
  await tester.tap(find.text('open'));
  await tester.pumpAndSettle();
  return share;
}

void main() {
  for (final format in ShareFormat.values) {
    testWidgets(
      'every layout prints the code once, whole, and it reads back off the export: ${format.name}',
      (tester) async {
        for (final layout in ShareLayout.values) {
          final where = '$layout $format';
          await _draw(tester, layout, format, code: _code);
          expect(_codes, findsOneWidget, reason: where);
          expect(find.byType(ShareMark), findsNothing, reason: where);
          final image = _rect(tester, find.byKey(_image));
          final code = _rect(tester, _codes);
          expect(image.expandToInclude(code), image, reason: '$where: the code $code in the image $image');
          expect(await _readBack(tester, format), _code, reason: where);

          await _draw(tester, layout, format);
          expect(_codes, findsNothing, reason: where);
          expect(find.byType(ShareMark), findsOneWidget, reason: '$where: the mark as before');
          expect(await _readBack(tester, format), isNull, reason: '$where without a code');
        }
      },
      timeout: const Timeout(Duration(minutes: 5)),
    );
  }

  testWidgets("a card's code stands alone; without one the mark and Yoin", (tester) async {
    await _draw(tester, ShareLayout.lyricsClassic, ShareFormat.card, code: _code);
    expect(find.text('Yoin'), findsNothing);
    expect(tester.getSize(_codes).height, 22);
    await _draw(tester, ShareLayout.lyricsClassic, ShareFormat.card);
    expect(find.text('Yoin'), findsOneWidget);
  });

  testWidgets('a story keeps the brand on the backdrop, the code at the start and larger', (tester) async {
    for (final code in [_code, null]) {
      await _draw(tester, ShareLayout.noteBig, ShareFormat.story, code: code);
      final row = _rect(tester, find.byType(StoryBrandRow));
      final card = _rect(tester, find.byType(ShareBody));
      expect(row.height, 28, reason: 'nothing moves when a code prints');
      expect(card.bottom, lessThanOrEqualTo(row.top - 16));
      final brand = _rect(tester, find.byKey(const ValueKey('share-from-brand')));
      expect(brand.right, moreOrLessEquals(row.right));
      final ink = tester.widget<ShareFromBrand>(find.byType(ShareFromBrand)).ink;
      final inks = <Color?>{};
      final words = tester.widget<Text>(find.byKey(const ValueKey('share-from-brand'))).textSpan! as TextSpan;
      words.visitChildren((span) {
        inks.add(span.style?.color ?? words.style!.color);
        return true;
      });
      expect(inks, {ink}, reason: 'all of From Yoin in the ink of the backdrop');
      final mark = _rect(tester, code == null ? find.byType(ShareMark) : _codes);
      expect(mark.left, row.left);
      expect(mark.height, code == null ? 22 : 28);
      // The date stays on the card, with whose words they are.
      final sign = _rect(tester, find.byKey(const ValueKey('share-sign')));
      expect(card.expandToInclude(sign), card);
    }
  });

  testWidgets("a poster's foot: the sign clear of the code, From Yoin under it, and nothing moves", (tester) async {
    for (final layout in ShareLayout.values.where((l) => l.storyIsPoster)) {
      final tops = <double>[];
      for (final code in [_code, null]) {
        await _draw(tester, layout, ShareFormat.story, code: code);
        final brand = find.byKey(const ValueKey('share-from-brand'));
        if (brand.evaluate().isEmpty) continue;
        final mark = _rect(tester, code == null ? find.byType(ShareMark) : _codes);
        final words = _rect(tester, brand);
        expect(words.top, greaterThanOrEqualTo(mark.bottom + 9), reason: '$layout');
        final sign = find.byKey(const ValueKey('share-sign'));
        if (sign.evaluate().isNotEmpty) {
          final box = _rect(tester, sign);
          expect(box.overlaps(mark) || box.overlaps(words), isFalse, reason: '$layout: the sign $box');
        }
        tops.add(words.top);
      }
      expect(tops.toSet().length, lessThan(2), reason: '$layout $tops');
    }
  });

  testWidgets("the Poster's code goes under the song when the title needs the room", (tester) async {
    for (final format in ShareFormat.values) {
      Future<(Rect, Rect)> boxes(String title) async {
        await _draw(tester, ShareLayout.lyricsPoster, format, content: _titled(title), code: _code);
        return (_rect(tester, find.text(title)), _rect(tester, _codes));
      }

      final (short, beside) = await boxes('Dew');
      expect(beside.left, greaterThanOrEqualTo(short.right), reason: '$format');
      expect(beside.top, lessThan(short.bottom + 22), reason: '$format');
      final (long, under) = await boxes('A title far too long for half');
      expect(under.top, greaterThanOrEqualTo(long.bottom), reason: '$format');
      expect(under.left, lessThan(long.left), reason: '$format');
    }
  });

  testWidgets("the clipping's dot paper is blank behind the code", (tester) async {
    for (final format in ShareFormat.values) {
      await _draw(tester, ShareLayout.noteClipping, format, code: _code);
      final paper = find.byWidgetPredicate((w) => w is ShareDotPaper);
      final render = tester.renderObject<RenderShareDotPaper>(paper);
      final code = _rect(tester, _codes).shift(-_rect(tester, paper).topLeft);
      expect(render.clearing, rectMoreOrLessEquals(code.inflate(1.2 + 4), epsilon: 0.01), reason: '$format');
      final dots = <Offset>[];
      render.paint(_DotsContext(dots), Offset.zero);
      expect(dots.length, greaterThan(200), reason: '$format');
      expect(dots.where(code.inflate(5).contains), isEmpty, reason: '$format');
      await _draw(tester, ShareLayout.noteClipping, format);
      expect(tester.renderObject<RenderShareDotPaper>(paper).clearing, isNull);
    }
  });

  test("the brand's ink reads on every backdrop", () {
    const seeds = [0xFF6750A4, 0xFFE0B419, 0xFFD0478F, 0xFF2F5FD0, 0xFFE0702E, 0xFF3A7D44, 0xFF808080];
    for (final seed in seeds) {
      for (final brightness in Brightness.values) {
        final scheme = yoinTheme(brightness, seed: Color(seed)).colorScheme;
        for (final role in ShareRole.values) {
          for (final tone in ShareTone.values) {
            final colors = shareToneColors(tone, role, scheme);
            final light = [colors.backdrop.computeLuminance(), colors.onBackdrop.computeLuminance()]..sort();
            expect(
              (light[1] + 0.05) / (light[0] + 0.05),
              greaterThanOrEqualTo(3.0),
              reason: '$seed $brightness $role $tone',
            );
          }
        }
      }
    }
  });

  testWidgets('the sheet shows the code once it is found, and waits for none', (tester) async {
    final codes = _Source();
    await _open(tester, codes);
    expect(find.byKey(const ValueKey('share-preview-box')), findsOneWidget);
    expect(_codes, findsNothing, reason: 'the card as ever meanwhile');
    codes.answer.complete(_code);
    await tester.pumpAndSettle();
    expect(_codes, findsWidgets);
  });

  testWidgets('a known code is there at once; none found keeps the mark', (tester) async {
    await _open(tester, _Source(now: _code));
    expect(_codes, findsWidgets);
    await tester.pumpWidget(const SizedBox());
    final codes = _Source();
    await _open(tester, codes);
    codes.answer.complete(null);
    await tester.pumpAndSettle();
    expect(_codes, findsNothing);
    expect(find.byType(ShareMark), findsWidgets);
  });

  testWidgets('a code found while the image is saved waits for the next image', (tester) async {
    final codes = _Source();
    final share = await _open(tester, codes);
    await tester.runAsync(() async {
      await tester.tap(find.byKey(const ValueKey('share-save')));
      await Future<void>.delayed(const Duration(milliseconds: 300));
    });
    codes.answer.complete(_code);
    await tester.pump(const Duration(milliseconds: 500));
    expect(_codes, findsNothing, reason: 'the image is on its way');
    await tester.runAsync(() async {
      share.saved.complete(true);
      await Future<void>.delayed(const Duration(milliseconds: 50));
    });
    await tester.pump(const Duration(milliseconds: 500));
    expect(_codes, findsNothing, reason: 'what was saved is what the sheet shows');
    await tester.tap(find.byKey(const ValueKey('share-format-Story')));
    await tester.pumpAndSettle();
    expect(_codes, findsWidgets);
  });
}

/// Keeps where dots are drawn, and draws nothing else.
class _DotsContext extends Fake implements PaintingContext {
  _DotsContext(this.dots);

  final List<Offset> dots;

  @override
  late final Canvas canvas = _DotsCanvas(dots);

  @override
  void paintChild(RenderObject child, Offset offset) {}
}

class _DotsCanvas extends Fake implements Canvas {
  _DotsCanvas(this.dots);

  final List<Offset> dots;

  @override
  void drawCircle(Offset c, double radius, Paint paint) => dots.add(c);
}
