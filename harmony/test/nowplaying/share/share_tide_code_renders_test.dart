// Share cards with a tide code (YOI-246), songs and people made up. Off by default:
//
//   flutter test test/nowplaying/share/share_tide_code_renders_test.dart --dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir     the sheet on a phone and on a PC, and the receipt of a read code
//     --dart-define=YOIN_TIDECODE_CARD_DIR=<dir>/cards     every layout's export with and without its code, and the
//       manifest scripts/tidecode/real_pipelines.py reads (Android TideCodeCardRenders)
import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/open_in_coordinator.dart';
import 'package:yoin/data/tidecode/share_tide_codes.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';
import 'package:yoin/inbox/share_receipt.dart';
import 'package:yoin/nowplaying/lyrics_share.dart';
import 'package:yoin/nowplaying/share_brand.dart';
import 'package:yoin/nowplaying/share_cards.dart';
import 'package:yoin/nowplaying/share_content.dart';
import 'package:yoin/nowplaying/share_sheet.dart';
import 'package:yoin/platform/share/image_share.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/artwork_image.dart';

import '../../support/inbox_fakes.dart';
import '../../support/inbox_picture_bench.dart';
import 'share_fixtures.dart';

const _shots = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cards = String.fromEnvironment('YOIN_TIDECODE_CARD_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

final _ids = {
  for (final (lang, number) in [('en', 363228460), ('zh', 1864842347)])
    lang: TideCodeContent(TideCodeKind.song, number).id,
};

ShareContent _content(String lang) {
  if (lang == 'en') return shareFixture(lang: 'en', translation: true);
  return ShareContent(
    song: ShareSong(
      songId: 'preview',
      title: '夜航',
      artist: '林小舟',
      coverArtUrl: DemoArtwork.url(2),
      albumName: '潮水以北',
      durationMs: 305000,
    ),
    lyrics: const ShareLyrics(
      lines: [
        ShareLyricLine(startMs: 226800, text: '灯塔替我们数着浪', translation: 'The lighthouse counts the waves for us'),
        ShareLyricLine(startMs: 230700, text: '船慢慢开进了天亮', translation: 'And slowly we sail into the morning'),
      ],
      showTranslation: true,
    ),
    about: const ShareAbout(
      credits: [
        ShareCredit('作词', '林小舟'),
        ShareCredit('作曲', '周以南'),
        ShareCredit('制作人', '周以南', ai: true),
        ShareCredit('年份', '2019', fact: true),
      ],
      heading: '关于',
      paragraph: '在一条渡轮上写成，歌里的灯塔是出发的地方，也是回来的地方。',
    ),
    note: ShareNote(
      noteId: 'n1',
      content: '最后一段鼓整个打开，**船慢慢开进了天亮**。每次下班走出地铁，刚好听到这里。',
      positionMs: 226000,
      createdAt: DateTime(2026, 7, 18, 12).millisecondsSinceEpoch,
    ),
    aiProvider: shareFixture().aiProvider,
  );
}

Future<void> _loadFonts() async {
  Future<void> load(String family, List<String> files) async {
    final loader = FontLoader(family);
    for (final f in files) {
      if (File(f).existsSync()) loader.addFont(Future.value(ByteData.sublistView(File(f).readAsBytesSync())));
    }
    await loader.load();
  }

  await load('GoogleSansFlex', ['assets/fonts/GoogleSansFlex-Variable.ttf']);
  await load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
  if (_cjkDir.isNotEmpty) {
    await load('HarmonyOS Sans SC', [
      for (final w in ['Regular', 'Medium', 'Bold']) '$_cjkDir/HarmonyOS_Sans_SC_$w.ttf',
    ]);
  }
}

class _Known implements ShareCodeSource {
  const _Known(this.id);
  final int id;
  @override
  int? known(ShareSong song) => id;
  @override
  Future<int?> codeFor(ShareSong song) async => id;
}

class _Share implements ImageShare {
  @override
  bool get canSave => true;
  @override
  Future<bool> save(Uint8List png, {required String fileName}) async => true;
  @override
  Future<bool> share(Uint8List png, {required String fileName, String? caption}) async => true;
}

void main() {
  setUpAll(() async {
    if (_shots.isNotEmpty || _cards.isNotEmpty) await _loadFonts();
  });

  final shot = GlobalKey();

  Widget app(Widget home, {required String lang, Brightness brightness = Brightness.light}) => MaterialApp(
    debugShowCheckedModeBanner: false,
    theme: yoinTheme(brightness),
    locale: Locale(lang),
    supportedLocales: const [Locale('en'), Locale('zh')],
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    home: home,
  );

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 20; i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 1)));
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  Future<void> write(WidgetTester tester, String path, double ratio) => tester.runAsync(() async {
    final image = await tester.renderObject<RenderRepaintBoundary>(find.byKey(shot)).toImage(pixelRatio: ratio);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    File(path)
      ..createSync(recursive: true)
      ..writeAsBytesSync(bytes!.buffer.asUint8List());
    image.dispose();
  });

  void window(WidgetTester tester, Size size) {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
  }

  const sizes = {'phone': Size(412, 915), 'pc': Size(1440, 900)};
  for (final MapEntry(key: device, value: size) in sizes.entries) {
    for (final (lang, brightness, tab, format) in [
      ('zh', Brightness.light, ShareTab.lyrics, ShareFormat.card),
      ('zh', Brightness.dark, ShareTab.note, ShareFormat.story),
      ('en', Brightness.light, ShareTab.about, ShareFormat.card),
    ]) {
      testWidgets('sheet $device $lang ${tab.name}', (tester) async {
        window(tester, size);
        final content = _content(lang);
        await tester.pumpWidget(
          RepaintBoundary(
            key: shot,
            child: ProviderScope(
              overrides: [
                imageShareProvider.overrideWithValue(_Share()),
                shareLayoutStoreProvider.overrideWithValue(ShareLayoutStore.inMemory()),
              ],
              child: app(
                lang: lang,
                brightness: brightness,
                Scaffold(
                  body: Builder(
                    builder: (context) => TextButton(
                      onPressed: () => showShareSheet(
                        context,
                        content: content,
                        initialTab: tab,
                        onMessage: (_) {},
                        tideCodes: _Known(_ids[lang]!),
                      ),
                      child: const Text('open'),
                    ),
                  ),
                ),
              ),
            ),
          ),
        );
        await tester.runAsync(
          () => precacheImage(shareCoverImage(content.song.coverArtUrl!), tester.element(find.text('open'))),
        );
        await tester.tap(find.text('open'));
        await settle(tester);
        if (format == ShareFormat.story) {
          await tester.tap(find.byKey(const ValueKey('share-format-Story')));
          await settle(tester);
        }
        await write(tester, '$_shots/share-$device-${brightness.name}-$lang-${tab.name}-${format.name}.png', 2);
      }, skip: _shots.isEmpty);
    }

    testWidgets('receipt $device', (tester) async {
      window(tester, size);
      final bench = PictureBench()..open();
      addTearDown(bench.close);
      final container = ProviderContainer(
        overrides: [
          activeSourceProvider.overrideWith((ref) async => bench.nav),
          keyValueStoreProvider.overrideWithValue(InMemoryStore()),
          secretStoreProvider.overrideWithValue(InMemoryStore()),
          inboxRepositoryProvider.overrideWithValue(bench.repository),
          inboxImagesProvider.overrideWithValue(bench.images),
          inboxAccountsProvider.overrideWithValue(bench),
          musicLinkLookupProvider.overrideWithValue(FakeLinkLookup()),
        ],
      );
      addTearDown(container.dispose);
      await tester.pumpWidget(
        RepaintBoundary(
          key: shot,
          child: UncontrolledProviderScope(
            container: container,
            child: app(lang: 'zh', const Scaffold(body: Text(''))),
          ),
        ),
      );
      final context = tester.element(find.byType(Scaffold));
      await tester.runAsync(() => precacheImage(shareCoverImage(DemoArtwork.url(2)), context));
      unawaited(
        showShareToInboxSheet(
          context,
          container,
          'https://music.apple.com/cn/song/1864842347',
          known: MusicLinkMetadata(
            kind: MusicLinkKind.track,
            title: '夜航',
            artist: '林小舟',
            album: '潮水以北',
            durationSec: 305,
            artworkUrl: DemoArtwork.url(2),
          ),
        ),
      );
      await settle(tester);
      await write(tester, '$_shots/inbox-receipt-$device-light-zh.png', 2);
    }, skip: _shots.isEmpty);
  }

  testWidgets('cards', (tester) async {
    window(tester, const Size(800, 1400));
    final manifest = [
      'file,case,layout,format,tone,theme,seed,lang,id,codeHeightPx,codeX,codeY,codeW,signLeft,fits,ink,card',
    ];
    for (final layout in ShareLayout.values) {
      for (final format in ShareFormat.values) {
        final turn = layout.index + format.index * 5;
        final lang = layout == ShareLayout.lyricsVertical || turn.isEven ? 'zh' : 'en';
        final brightness = turn % 4 < 2 ? Brightness.light : Brightness.dark;
        final tones = layout.tab.role.tones();
        final tone = tones[turn % tones.length];
        final content = _content(lang);
        final name = [layout.storeValue, format.kotlinName, tone.kotlinName, brightness.name, 'default', lang];
        for (final id in [_ids[lang]!, null]) {
          await tester.pumpWidget(
            ProviderScope(
              child: app(
                lang: lang,
                brightness: brightness,
                SingleChildScrollView(
                  child: Align(
                    alignment: Alignment.topLeft,
                    child: ShareTideCodeScope(
                      id: id,
                      child: RepaintBoundary(
                        key: shot,
                        child: ShareImage(
                          content: content,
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
          );
          await tester.runAsync(
            () => precacheImage(shareCoverImage(content.song.coverArtUrl!), tester.element(find.byType(ShareImage))),
          );
          await settle(tester);
          final ratio = sharePixelRatio(format);
          var box = Rect.zero;
          if (id != null) {
            final code = tester.renderObject<RenderBox>(find.byType(ShareTideCode));
            final to = code.getTransformTo(tester.renderObject(find.byKey(shot)));
            box = MatrixUtils.transformRect(to, Offset.zero & code.size);
          }
          final kind = id == null ? 'none' : 'h${box.height > 24 ? 28 : 22}--$id';
          final file = '${name.join('-')}--$kind.png';
          await write(tester, '$_cards/$file', ratio);
          manifest.add(
            [
              file, name.join('-'), ...name, id ?? -1, //
              for (final v in [box.height, box.left, box.top, box.width]) (v * ratio).toStringAsFixed(2),
              '', 'true', '', '', //
            ].join(','),
          );
        }
      }
    }
    File('$_cards/manifest.csv').writeAsStringSync('${manifest.join('\n')}\n');
  }, skip: _cards.isEmpty);
}
