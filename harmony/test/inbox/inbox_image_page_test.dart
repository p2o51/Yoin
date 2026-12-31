// The Inbox's pictures (YOI-97): the scrapbook (drop area, day header, a picture taped down with its found song
// stuck on it) and an opened picture (privacy line, 认出的歌 / 待确认 / 没找到, 选词 opening into the word tiles).
// The picture has no search of its own: 「Yoin 搜索」 and the field at the bottom hand their words to Yoin's one
// search (Library's), already searching, and the page goes.
// The widget tests always run. Screenshots, off by default:
//
//   flutter test test/inbox/inbox_image_page_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// write PNGs of each on a phone (412 × 915) and a wide window (1280 × 800), light and dark, English and Chinese.
import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/image/song_name_models.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/home/widgets/spring_height.dart';
import 'package:yoin/inbox/image/inbox_image_page.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/library/library_search.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/desktop_shortcuts.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _phone = Size(412, 915);
const _wide = Size(1280, 800);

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

/// A made-up screenshot: a share card with a song's name lines, as a music app draws one.
Future<(String, List<OcrLine>)> _screenshot(Directory dir, String name, List<String> lines, {Color? accent}) async {
  const w = 540.0;
  const h = 960.0;
  final recorder = ui.PictureRecorder();
  final canvas = Canvas(recorder);
  canvas.drawRect(const Rect.fromLTWH(0, 0, w, h), Paint()..color = const Color(0xFFF4EFE6));
  canvas.drawRRect(
    RRect.fromRectAndRadius(const Rect.fromLTWH(60, 120, 420, 420), const Radius.circular(24)),
    Paint()..color = accent ?? const Color(0xFF6B7FD7),
  );
  final ocr = <OcrLine>[];
  var y = 600.0;
  for (final (i, text) in lines.indexed) {
    final builder =
        ui.ParagraphBuilder(
            ui.ParagraphStyle(fontFamily: 'HarmonyOS Sans SC', fontSize: i == 0 ? 40 : 28, fontWeight: FontWeight.w500),
          )
          ..pushStyle(ui.TextStyle(color: i == 0 ? const Color(0xFF1B1B1F) : const Color(0xFF5B5B66)))
          ..addText(text);
    final p = builder.build()..layout(const ui.ParagraphConstraints(width: 440));
    canvas.drawParagraph(p, Offset(60, y));
    ocr.add(OcrLine(text, 60, y.round(), (60 + p.maxIntrinsicWidth).round(), (y + p.height).round()));
    y += p.height + 18;
  }
  final image = await recorder.endRecording().toImage(w.toInt(), h.toInt());
  final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
  final file = File('${dir.path}/$name.png')..writeAsBytesSync(bytes!.buffer.asUint8List());
  return (file.path, ocr);
}

/// The Inbox with a screenshot whose song was found, one with a likely one and one not found, and a song row.
Future<(InboxRepository, String)> _fill(Directory dir) async {
  var seq = 0;
  // Two hours ago, but never before today's midnight: the pieces sit under Today whatever the hour the test runs.
  final now = DateTime.now();
  var clock = math.max(
    now.millisecondsSinceEpoch - 2 * 3600 * 1000,
    DateTime(now.year, now.month, now.day).millisecondsSinceEpoch,
  );
  final repository = InboxRepository(
    MemoryInboxBookStorage(),
    // Ids that lean both ways as far as Android's do (±1.1°, ±1.65°): what the scrapbook looks like.
    newId: () => 'piece-${seq++}',
    clock: () => clock += 60 * 1000,
    debug: false,
  );
  await repository.add(
    InboxDraft(kind: InboxKind.song, title: '后来', artist: '刘若英', origin: InboxOrigin.searched),
  );
  Future<String> keep(String name, List<String> lines, {required String hash, String? app, Color? accent}) async {
    final (path, ocr) = await _screenshot(dir, name, lines, accent: accent);
    final kept = await repository.keepImages(
      [InboxNewPicture(hash, (id, entryId) => InboxImage(
        id: id,
        entryId: entryId,
        filePath: path,
        mimeType: 'image/png',
        width: 540,
        height: 960,
        sizeBytes: 1,
        contentHash: hash,
        screenshot: true,
        appName: app,
      ))],
      origin: InboxOrigin.shared,
      appName: app,
      copyExists: (_) => true,
    );
    await repository.setImageText(kept.entryId, ImageTextState.read, lines.join('\n'), ocr);
    return kept.entryId;
  }

  final quiet = await keep('quiet', ['正在播放', 'Hello Stranger', '未知歌手'], hash: 'h2', accent: const Color(0xFFD08770));
  await repository.setImageNames(quiet, NamesBy.rules.code, const []);
  await repository.setImageSongs(quiet, const [
    ImageSong(key: 'hello stranger', candidateTitle: 'Hello Stranger', state: ImageSong.notFound, lines: [1]),
  ]);
  final found = await keep('found', ['晴天', '周杰伦 · 叶惠美', '分享自网易云音乐'], hash: 'h1', app: '网易云音乐');
  await repository.setImageNames(found, NamesBy.cloud.code, const []);
  await repository.setImageSongs(found, const [
    ImageSong(
      key: '晴天',
      candidateTitle: '晴天',
      candidateArtist: '周杰伦',
      state: ImageSong.found,
      lines: [0, 1],
      profileId: 'p1',
      provider: MediaId.providerSubsonic,
      mediaId: 't1',
      title: '晴天',
      artist: '周杰伦',
      album: '叶惠美',
    ),
    ImageSong(
      key: '七里香',
      candidateTitle: '七里香',
      state: ImageSong.review,
      lines: [0],
      profileId: 'p1',
      provider: MediaId.providerSubsonic,
      mediaId: 't2',
      title: '七里香',
      artist: '周杰伦',
    ),
  ]);
  return (repository, found);
}

List<Override> _overrides(InboxRepository repository, InboxFakeSource? account) => [
  activeSourceProvider.overrideWith((ref) async => LibraryFakeSource()),
  keyValueStoreProvider.overrideWithValue(InMemoryStore()),
  secretStoreProvider.overrideWithValue(InMemoryStore()),
  activityLogProvider.overrideWith((ref) async => null),
  playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
  inboxRepositoryProvider.overrideWithValue(repository),
  inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({'p1': account ?? InboxFakeSource()})),
];

Widget _app(
  InboxRepository repository,
  Widget home, {
  Brightness brightness = Brightness.light,
  String lang = 'en',
  InboxFakeSource? account,
}) =>
    ProviderScope(
      overrides: _overrides(repository, account),
      child: MaterialApp(
        debugShowCheckedModeBanner: false,
        theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
        locale: Locale(lang),
        supportedLocales: const [Locale('en'), Locale('zh')],
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        home: home,
      ),
    );

void main() {
  late Directory dir;

  setUp(() => dir = Directory.systemTemp.createTempSync('inbox-image-page'));
  tearDown(() {
    if (dir.existsSync()) dir.deleteSync(recursive: true);
  });

  Future<void> settle(WidgetTester tester, [int frames = 20]) async {
    for (var i = 0; i < frames; i++) {
      await tester.runAsync(() => Future<void>.delayed(Duration.zero));
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  testWidgets('should_showTheDropArea_andThePicturesAsPieces_underTheirDay', (tester) async {
    final (repository, _) = (await tester.runAsync(() => _fill(dir)))!;
    tester.view.physicalSize = _phone * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(_app(repository, const Scaffold(body: InboxPane())));
    await settle(tester);
    expect(find.text('Drop anything in here'), findsOneWidget);
    expect(find.text('More ways'), findsOneWidget);
    expect(find.text('Today'), findsOneWidget);
    expect(find.text('3 things'), findsOneWidget);
    expect(find.text('网易云音乐 screenshot'), findsOneWidget);
    expect(find.text('1 song found'), findsOneWidget);
    expect(find.text('No song found'), findsOneWidget);
    expect(find.text('后来'), findsOneWidget);
  });

  // YOI-226: nothing of a picture goes into the Library from the wall; its songs are looked at first.
  for (final rtl in [false, true]) {
    testWidgets('should_openThePicture_when_itIsPulledToTheStart_${rtl ? 'rtl' : 'ltr'}', (tester) async {
      final (repository, _) = (await tester.runAsync(() => _fill(dir)))!;
      final account = InboxFakeSource();
      tester.view.physicalSize = _phone * 2;
      tester.view.devicePixelRatio = 2;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(
        _app(
          repository,
          Directionality(
            textDirection: rtl ? TextDirection.rtl : TextDirection.ltr,
            child: const Scaffold(body: InboxPane()),
          ),
          account: account,
        ),
      );
      await settle(tester);
      final piece = find.text('网易云音乐 screenshot');
      final at = tester.getCenter(piece);
      final finger = await tester.startGesture(at);
      for (var i = 0; i < 12; i++) {
        await finger.moveBy(Offset(rtl ? 14 : -14, 0));
        await tester.pump(const Duration(milliseconds: 16));
      }
      expect(find.text('Check songs'), findsOneWidget);
      await finger.up();
      await settle(tester);
      expect(find.byType(InboxImagePage), findsOneWidget);
      expect(account.favorited, isEmpty);
      await tester.binding.handlePopRoute();
      await settle(tester);
      expect((tester.getCenter(piece) - at).distance, lessThan(1), reason: 'it sprang home under the page');
      expect(repository.items.length, 3);
    });
  }

  testWidgets('should_offerCheckSongsAndArchive_when_aPictureIsHeld', (tester) async {
    final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
    tester.view.physicalSize = _phone * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(_app(repository, const Scaffold(body: InboxPane())));
    await settle(tester);
    final piece = find.text('网易云音乐 screenshot');
    await tester.longPress(piece);
    await settle(tester);
    expect(find.text('Add to Library'), findsNothing);
    await tester.tap(find.text('Check songs'));
    await settle(tester);
    expect(find.byType(InboxImagePage), findsOneWidget);
    await tester.binding.handlePopRoute();
    await settle(tester);
    await tester.longPress(piece);
    await settle(tester);
    await tester.tap(find.text('Archive'));
    await settle(tester);
    expect(piece, findsNothing);
    expect(repository.entry(found)?.listed ?? false, isFalse);
  });

  testWidgets('should_groupTheSongs_andOpenThePickedWordsIntoTiles', (tester) async {
    final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
    tester.view.physicalSize = _phone * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(_app(repository, InboxImagePage(entryId: found), lang: 'zh'));
    await settle(tester);
    expect(find.text('网易云音乐截图'), findsOneWidget);
    expect(find.text('识别出的文字会发给你设置的 AI 服务'), findsOneWidget);
    expect(find.text('认出的歌'), findsOneWidget);
    expect(find.text('待确认'), findsOneWidget);
    expect(find.text('就是这首'), findsOneWidget);
    // A model read the names: the songs lead, 选词 follows them.
    await tester.scrollUntilVisible(find.text('选词'), 200, scrollable: find.byType(Scrollable).first);
    await tester.tap(find.text('选词'));
    await settle(tester, 10);
    expect(find.text('逐字'), findsOneWidget);
    expect(find.text('晴天'), findsWidgets);
    final google = tester.widget<FilledButton>(find.byKey(const ValueKey('inbox-image-google')));
    expect(google.onPressed, isNull, reason: 'nothing picked yet');
  });

  testWidgets('should_springThePickerOpen_when_pickWordsIsTapped', (tester) async {
    final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
    tester.view.physicalSize = _phone * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(_app(repository, InboxImagePage(entryId: found), lang: 'zh'));
    await settle(tester);
    await tester.scrollUntilVisible(find.text('选词'), 200, scrollable: find.byType(Scrollable).first);
    await settle(tester, 5);
    final surface = find.ancestor(of: find.text('选词'), matching: find.byType(SpringHeight)).first;
    expect(tester.getSize(surface).height, 56);
    await tester.tap(find.text('选词'));
    await tester.pump();
    expect(tester.getSize(surface).height, closeTo(56, 0.5));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 48));
    final between = tester.getSize(surface).height;
    await settle(tester);
    expect(between, inExclusiveRange(56, tester.getSize(surface).height));
  });

  testWidgets('should_confirmALikelySong_onToTheWall', (tester) async {
    final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
    tester.view.physicalSize = _phone * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(_app(repository, InboxImagePage(entryId: found)));
    await settle(tester);
    await tester.scrollUntilVisible(find.text("That's it"), 200, scrollable: find.byType(Scrollable).first);
    await tester.drag(find.byType(Scrollable).first, const Offset(0, -200));
    await settle(tester, 3);
    await tester.tap(find.text("That's it"));
    await settle(tester, 5);
    expect(repository.image(found)!.songList.where((s) => s.state == ImageSong.found), hasLength(2));
    expect(find.text('Check these'), findsNothing);
  });

  testWidgets('should_sayItCouldNotConnect_when_fixingOffline', (tester) async {
    final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
    tester.view.physicalSize = _phone * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    final account = InboxFakeSource(results: SearchResults(tracks: [song('x', 'Right one', 'Someone')]))
      ..failSearch = const SourceNetworkException('down');
    await tester.pumpWidget(_app(repository, InboxImagePage(entryId: found), account: account));
    await settle(tester);
    await tester.scrollUntilVisible(find.text('Fix').first, 200, scrollable: find.byType(Scrollable).first);
    await tester.drag(find.byType(Scrollable).first, const Offset(0, -200));
    await settle(tester, 3);
    await tester.tap(find.text('Fix').first);
    await settle(tester);
    expect(find.text('Pick the right song'), findsOneWidget);
    expect(find.text('Nothing found for these words.'), findsNothing);
    account.failSearch = null;
    await tester.tap(find.text('Retry'));
    await settle(tester);
    expect(find.text('Right one'), findsOneWidget);
    await tester.tap(find.byTooltip('Clear search'));
    await settle(tester, 5);
    expect(find.byTooltip('Clear search'), findsNothing);
    // And the sheet is as it was before a search: none of the last one's songs to pick.
    await settle(tester);
    expect(find.text('Right one'), findsNothing);
  });

  group("Yoin's one search", () {
    /// The picture opened over a stand-in for the shell, so the hand-off has a page to leave.
    Future<(ProviderContainer, String)> open(WidgetTester tester) async {
      final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
      tester.view.physicalSize = _phone * 2;
      tester.view.devicePixelRatio = 2;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(_app(repository, const Scaffold(body: Text('shell'))));
      final container = ProviderScope.containerOf(tester.element(find.text('shell')));
      tester.state<NavigatorState>(find.byType(Navigator)).push(
        MaterialPageRoute<void>(builder: (_) => InboxImagePage(entryId: found)),
      );
      await settle(tester);
      expect(find.byType(InboxImagePage), findsOneWidget);
      return (container, found);
    }

    void expectHandedOver(ProviderContainer container, String words, int requestsBefore) {
      expect(find.byType(InboxImagePage), findsNothing, reason: 'the page goes');
      final search = container.read(librarySearchProvider);
      expect(search.query, words, reason: 'prefilled');
      expect(search.searched, words, reason: 'and searching already');
      expect(container.read(shellSectionProvider), YoinSection.library);
      expect(container.read(librarySearchRequestsProvider), requestsBefore + 1, reason: "Library opens its search");
    }

    testWidgets('should_handThePickedWords_toYoinsOneSearch_when_yoinSearchTapped', (tester) async {
      final (container, _) = await open(tester);
      final before = container.read(librarySearchRequestsProvider);
      final pick = find.byKey(const ValueKey('inbox-image-pick-words'));
      await tester.scrollUntilVisible(pick, 200, scrollable: find.byType(Scrollable).first);
      await tester.tap(pick);
      await settle(tester, 5);
      final tile = find.text('晴天').last;
      await tester.ensureVisible(tile);
      await settle(tester, 3);
      await tester.tap(tile);
      await settle(tester, 3);
      final yoin = find.byKey(const ValueKey('inbox-image-yoin-search'));
      await tester.ensureVisible(yoin);
      await settle(tester, 3);
      await tester.tap(yoin);
      await settle(tester);
      expectHandedOver(container, '晴天', before);
      expect(find.text('No songs found'), findsNothing, reason: 'no results under the picker');
    });

    testWidgets('should_handTheDockWords_trimmed_toYoinsOneSearch_andIgnoreBlank', (tester) async {
      final (container, _) = await open(tester);
      final before = container.read(librarySearchRequestsProvider);
      final dock = find.descendant(
        of: find.byKey(const ValueKey('inbox-image-search-dock')),
        matching: find.byType(TextField),
      );
      await tester.enterText(dock, '   ');
      await tester.testTextInput.receiveAction(TextInputAction.search);
      await settle(tester);
      expect(find.byType(InboxImagePage), findsOneWidget, reason: 'blank words do nothing');
      expect(container.read(librarySearchProvider).query, isEmpty);
      expect(container.read(librarySearchRequestsProvider), before);

      await tester.enterText(dock, '  七里香 周杰伦 ');
      await tester.testTextInput.receiveAction(TextInputAction.search);
      await settle(tester);
      expectHandedOver(container, '七里香 周杰伦', before);
    });
  });

  group('screenshots', skip: _dir.isEmpty ? 'set YOIN_SCREENSHOT_DIR to write them' : null, () {
    setUpAll(_loadFonts);

    Future<void> shoot(WidgetTester tester, String name, Widget Function(InboxRepository, String) home, Size size, Brightness b, String lang, {Future<void> Function(WidgetTester)? before}) async {
      final (repository, found) = (await tester.runAsync(() => _fill(dir)))!;
      tester.view.physicalSize = size * 2;
      tester.view.devicePixelRatio = 2;
      tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
      addTearDown(tester.view.reset);
      final boundary = GlobalKey();
      await tester.pumpWidget(
        RepaintBoundary(key: boundary, child: _app(repository, home(repository, found), brightness: b, lang: lang)),
      );
      await settle(tester, 30);
      // Pictures decode off the test clock: give them real time.
      for (var i = 0; i < 10; i++) {
        await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
        await tester.pump(const Duration(milliseconds: 16));
      }
      if (before != null) {
        await before(tester);
        await settle(tester, 15);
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

    for (final b in Brightness.values) {
      for (final lang in ['en', 'zh']) {
        final tag = '${b.name}-$lang';
        for (final (label, size) in [('phone', _phone), ('wide', _wide)]) {
          testWidgets('scrapbook $label $tag', (tester) async {
            await shoot(tester, '$label-scrapbook-$tag', (_, _) => const Scaffold(body: InboxPane()), size, b, lang);
          });
          testWidgets('picture $label $tag', (tester) async {
            await shoot(tester, '$label-picture-$tag', (_, id) => InboxImagePage(entryId: id), size, b, lang);
          });
          testWidgets('words $label $tag', (tester) async {
            await shoot(
              tester,
              '$label-words-$tag',
              (_, id) => InboxImagePage(entryId: id),
              size,
              b,
              lang,
              before: (tester) async {
                final pick = find.byKey(const ValueKey('inbox-image-pick-words'));
                await tester.scrollUntilVisible(pick, 200, scrollable: find.byType(Scrollable).first);
                await tester.tap(pick);
                await settle(tester, 5);
                // A word picked, and 「Yoin 搜索」 (it hands them to Yoin's one search) in view.
                final tile = find.text('晴天').last;
                await tester.ensureVisible(tile);
                await settle(tester, 3);
                await tester.tap(tile);
                await settle(tester, 3);
                await tester.ensureVisible(find.byKey(const ValueKey('inbox-image-yoin-search')));
              },
            );
          });
        }
      }
    }
  });
}
