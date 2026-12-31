// An opened Inbox picture (YOI-226): the picture and the list of its songs on one screen, several pictures in one
// entry, words picked on the picture, the accounts, listening and saving under the thumb, and what was copied
// elsewhere sorted in (docs/copied-text.md). Songs, people and pictures are made up.
//
// The widget tests always run. Screenshots, off by default:
//
//   flutter test test/inbox/inbox_image_screen_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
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
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/inbox/image/inbox_image_model.dart';
import 'package:yoin/inbox/image/inbox_image_page.dart';
import 'package:yoin/inbox/image/inbox_image_panels.dart';
import 'package:yoin/inbox/image/inbox_image_screen.dart';
import 'package:yoin/inbox/image/inbox_paste_slot.dart';
import 'package:yoin/inbox/inbox_text_lines.dart';
import 'package:yoin/landing/landing_store.dart';
import 'package:yoin/ui/component/cookie_tick.dart';
import 'package:yoin_symbols/yoin_symbols.dart';
import 'package:yoin/openin/clipboard_links.dart';
import 'package:yoin/platform/browser/url_opener.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/platform/openin/open_in_host.dart';
import 'package:yoin/platform/share/file_share.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/inbox_picture_bench.dart';
import '../support/playlist_picker_fakes.dart';
import 'inbox_image_model_test.dart' show FakeImageDoors, FakeImagePlayer, imageWording;

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _phone = Size(412, 915);
const _tablet = Size(800, 1280);
const _wide = Size(1280, 800);

/// The system's side of the clipboard: its change count, whether it holds a link, and what the Paste key reads.
class _Host implements OpenInHost {
  ClipboardProbe? holds = const ClipboardProbe(changeCount: 1, hasUrl: false);
  final reads = StreamController<InboxPaste>.broadcast();
  Rect? key;

  @override
  bool get supportsPaste => true;
  @override
  Stream<String> get shared => const Stream.empty();
  @override
  Stream<SharedFiles> get sharedFiles => const Stream.empty();
  @override
  Stream<String> get pasted => const Stream.empty();
  @override
  Stream<InboxPaste> get inboxPasted => reads.stream;
  @override
  Future<void> ready() async {}
  @override
  Future<ClipboardProbe?> probe() async => holds;
  @override
  Future<void> showPaste(Rect rect, {required Color background, required Color foreground}) async {}
  @override
  Future<void> hidePaste() async {}
  @override
  Future<void> showInboxPaste(
    Rect rect, {
    required Color background,
    required Color foreground,
    required InboxPasteLook look,
  }) async => key = rect;
  @override
  Future<void> hideInboxPaste() async => key = null;
}

class _Browser implements UrlOpener {
  final opened = <Uri>[];
  @override
  Future<bool> open(Uri url) async {
    opened.add(url);
    return true;
  }
}

class _Files implements FileShare {
  final sent = <(String, String?)>[];
  @override
  Future<bool> shareFile(String path, {required SharedFileKind kind, String? title}) async {
    sent.add((path, title));
    return true;
  }
}

const _first = [
  'Listening this week',
  'Citron - 水野ハル',
  '夜明けの自転車 / ミナトノオト',
  'Blue Rev, Half Lantern',
  'Paper Weather - Low Tide',
  '月台以北 — 南方邮差',
];
const _second = ['On the way home', 'Slow Ferry - Anna Verin', 'Citron'];

/// [lines] as a post shows them, drawn at half of [size]; where they stand on it, in the picture's own pixels.
Future<(Uint8List, List<OcrLine>)> _drawn(List<String> lines, Size size, Color ground) async {
  final recorder = ui.PictureRecorder();
  final canvas = Canvas(recorder)..scale(.5);
  canvas.drawRect(Offset.zero & size, Paint()..color = ground);
  canvas.drawRRect(
    RRect.fromRectAndRadius(Rect.fromLTWH(70, 220, size.width - 140, size.height * .3), const Radius.circular(40)),
    Paint()..color = Color.lerp(ground, Colors.indigo, .35)!,
  );
  final ocr = <OcrLine>[];
  var y = size.height * .3 + 320;
  for (final (i, text) in lines.indexed) {
    final p = (ui.ParagraphBuilder(
      ui.ParagraphStyle(fontFamily: 'HarmonyOS Sans SC', fontSize: i == 0 ? 64 : 50, fontWeight: FontWeight.w500),
    )..pushStyle(ui.TextStyle(color: const Color(0xFF23232A))))..addText(text);
    final laid = p.build()..layout(ui.ParagraphConstraints(width: size.width - 140));
    canvas.drawParagraph(laid, Offset(80, y));
    ocr.add(OcrLine(text, 80, y.round(), (80 + laid.maxIntrinsicWidth).round(), (y + laid.height).round()));
    y += laid.height + 60;
  }
  final image = await recorder.endRecording().toImage(size.width ~/ 2, size.height ~/ 2);
  final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
  return (bytes!.buffer.asUint8List(), ocr);
}

/// Copied out of an assistant's answer.
const _list = 'Songs from the picture:\n1. Glass Harbour - Half Lantern\n2. 夜を渡る傘 - 柊そら\n3. Slow Ferry - Marlow Pines';

ImageSong _song(String id, String title, String artist, int line, {String state = ImageSong.found}) => ImageSong(
  key: id,
  candidateTitle: title,
  candidateArtist: artist,
  state: state,
  lines: [line],
  profileId: 'nav',
  provider: MediaId.providerSubsonic,
  mediaId: state == ImageSong.notFound ? null : id,
  title: state == ImageSong.notFound ? null : title,
  artist: state == ImageSong.notFound ? null : artist,
);

final _songs = [
  _song('citron', 'Citron', '水野ハル', 1),
  _song('dawn', '夜明けの自転車', 'ミナトノオト', 2),
  _song('bluerev', 'Blue Rev', 'Half Lantern', 3),
  _song('paper', 'Paper Weather', 'Low Tide', 4, state: ImageSong.review),
  _song('platform', '月台以北', '南方邮差', 5, state: ImageSong.notFound),
];

final _more = [_song('ferry', 'Slow Ferry', 'Anna Verin', 1), _song('citron', 'Citron', '水野ハル', 2)];

class _Bench {
  _Bench() : pictures = PictureBench() {
    pictures.open();
  }

  final PictureBench pictures;
  final host = _Host();
  final browser = _Browser();
  final files = _Files();
  final engine = FakePlaybackEngine();
  final said = <TextNotice>[];
  late String entryId;

  InboxRepository get repository => pictures.repository;

  /// One picture more ([into] the entry), read, with [songs] on it.
  Future<String> picture(
    String name,
    List<String> lines,
    List<ImageSong> songs, {
    bool into = false,
    Color ground = const Color(0xFFF4EFE6),
  }) async {
    final intake = pictures.picture(name);
    final (bytes, ocr) = await _drawn(lines, const Size(1080, 2400), ground);
    File(intake.path!).writeAsBytesSync(bytes);
    final kept = (await pictures.share([intake], into: into ? entryId : null)).single;
    await pictures.images.idle();
    await repository.setImageText(
      kept.picture,
      lines.isEmpty ? ImageTextState.none : ImageTextState.read,
      lines.join('\n'),
      ocr,
    );
    await repository.setImageSongs(kept.picture, songs);
    entryId = kept.entryId;
    return kept.picture;
  }

  Widget app(
    Widget home, {
    Brightness brightness = Brightness.light,
    String lang = 'en',
    bool rtl = false,
    bool still = false,
  }) => ProviderScope(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => pictures.nav),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(engine),
      inboxRepositoryProvider.overrideWithValue(repository),
      inboxImagesProvider.overrideWithValue(pictures.images),
      inboxAccountsProvider.overrideWithValue(pictures),
      openInHostProvider.overrideWithValue(host),
      urlOpenerProvider.overrideWithValue(browser),
      fileShareProvider.overrideWithValue(files),
    ],
    child: MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
      locale: Locale(lang),
      supportedLocales: const [Locale('en'), Locale('zh')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      builder: (context, child) => MediaQuery(
        data: MediaQuery.of(context).copyWith(disableAnimations: still),
        child: Directionality(textDirection: rtl ? TextDirection.rtl : TextDirection.ltr, child: child!),
      ),
      home: home,
    ),
  );
}

void main() {
  late _Bench bench;

  setUp(() => bench = _Bench());
  tearDown(() => bench.pictures.close());

  Future<void> settle(WidgetTester tester, [int frames = 20]) async {
    for (var i = 0; i < frames; i++) {
      await tester.runAsync(() => Future<void>.delayed(Duration.zero));
      await tester.pump(const Duration(milliseconds: 50));
    }
  }

  /// The page over a stand-in for the wall, as it is opened there.
  Future<void> open(
    WidgetTester tester, {
    Size size = _phone,
    Brightness brightness = Brightness.light,
    String lang = 'en',
    bool rtl = false,
    bool still = false,
    Key? shot,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    tester.view.viewPadding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    addTearDown(tester.view.reset);
    final app = bench.app(
      const Scaffold(body: Text('wall')),
      brightness: brightness,
      lang: lang,
      rtl: rtl,
      still: still,
    );
    await tester.pumpWidget(shot == null ? app : RepaintBoundary(key: shot, child: app));
    final wall = tester.element(find.text('wall'));
    final notices = ProviderScope.containerOf(wall).read(playbackControllerProvider.notifier).notices;
    final heard = notices.listen((n) => n is TextNotice ? bench.said.add(n) : null);
    addTearDown(heard.cancel);
    openInboxImage(wall, bench.entryId);
    await settle(tester, 24);
    expect(find.byType(InboxImagePage), findsOneWidget);
  }

  Future<void> one(WidgetTester tester) => tester.runAsync(() => bench.picture('one', _first, _songs));

  Future<void> two(WidgetTester tester) => tester.runAsync(() async {
    await bench.picture('one', _first, _songs);
    await bench.picture('two', _second, _more, into: true, ground: const Color(0xFFE2ECE9));
  });

  Finder label(Pattern text) => find.bySemanticsLabel(text);
  final said = label;

  List<ImageSong> songs() => bench.pictures.songs(bench.entryId);

  /// Out of Yoin and in again, the clipboard now as [probe] says.
  Future<void> comeBack(WidgetTester tester, ClipboardProbe probe) async {
    for (final s in [AppLifecycleState.inactive, AppLifecycleState.hidden, AppLifecycleState.paused]) {
      tester.binding.handleAppLifecycleStateChanged(s);
    }
    bench.host.holds = probe;
    for (final s in [AppLifecycleState.hidden, AppLifecycleState.inactive, AppLifecycleState.resumed]) {
      tester.binding.handleAppLifecycleStateChanged(s);
    }
    await settle(tester);
  }

  Future<void> paste(WidgetTester tester, String text) async {
    bench.host.reads.add(InboxPaste(text: text));
    await settle(tester, 40);
  }

  testWidgets('should_showThePicturesSongs_andWhatIsUnsureUnderThem', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester);
    expect(label('Citron, 水野ハル'), findsOneWidget);
    expect(label('Blue Rev, Half Lantern'), findsOneWidget);
    expect(find.text('To be checked'), findsOneWidget);
    expect(find.text('Not found'), findsOneWidget);
    expect(find.text('Listen'), findsOneWidget);
    // On a phone the picture is above its list, both in sight.
    final picture = tester.getRect(label(RegExp('Weibo')).first);
    final first = tester.getRect(label('Citron, 水野ハル'));
    expect(picture.bottom, lessThan(first.top));
    expect(first.bottom, lessThan(tester.getRect(find.text('Listen')).top));
    handle.dispose();
  });

  testWidgets('should_putTheListBesideThePicture_when_theWindowIsWide', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester, size: _wide);
    final picture = tester.getRect(label(RegExp('Weibo')).first);
    final first = tester.getRect(label('Citron, 水野ハル'));
    expect(picture.right, lessThan(first.left));
    handle.dispose();
  });

  testWidgets('should_mirror_when_readRightToLeft', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester, size: _wide, rtl: true);
    expect(
      tester.getCenter(find.byKey(const ValueKey('inbox-image-back'))).dx,
      greaterThan(tester.getCenter(find.byKey(const ValueKey('inbox-image-archive'))).dx),
    );
    handle.dispose();
  });

  testWidgets('should_haveOneListForSeveralPictures_andTurnToTheNext', (tester) async {
    final handle = tester.ensureSemantics();
    await two(tester);
    await open(tester);
    expect(label('Citron, 水野ハル'), findsOneWidget, reason: 'named on both, on the list once');
    expect(label('Slow Ferry, Anna Verin'), findsOneWidget);
    expect(label('Next picture').evaluate().isEmpty, isTrue, reason: 'an action of the picture, not a key');
    final picture = tester.getCenter(label(RegExp('Weibo')).first);
    await tester.flingFrom(picture, const Offset(-220, 0), 1200);
    await settle(tester);
    // Its own words can be chosen now.
    await tester.tap(find.text('Pick words'));
    await settle(tester);
    expect(label('way'), findsOneWidget);
    expect(label('Listening'), findsNothing);
    handle.dispose();
  });

  testWidgets('should_chooseWordsOnThePicture_andLookForThem', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester);
    await tester.tap(find.text('Pick words'));
    await settle(tester);
    bench.pictures.has([
      Track(id: MediaId(MediaId.providerSubsonic, 'this'), title: 'Listening this', artist: 'Low Tide'),
    ]);
    await tester.tapAt(tester.getCenter(label('Listening')));
    await tester.pump();
    await tester.tapAt(tester.getCenter(label('this')));
    await settle(tester, 4);
    expect(find.text('Listening this'), findsOneWidget, reason: 'in the field');
    await tester.tap(label('Add to the list'));
    await settle(tester, 40);
    expect(songs().first.title, 'Listening this');
    expect(label('Done (1 song)'), findsOneWidget);
    await tester.tap(label('Done (1 song)'));
    await settle(tester);
    expect(find.text('Listening this'), findsOneWidget);
    handle.dispose();
  });

  testWidgets('should_goBackThroughWhatIsOpen_beforeThePageGoes', (tester) async {
    await one(tester);
    await open(tester);
    Future<void> back() async {
      await tester.binding.handlePopRoute();
      await settle(tester);
    }

    await tester.tap(find.text('Pick words'));
    await settle(tester);
    expect(find.text('Done'), findsOneWidget);
    await back();
    expect(find.text('Listen'), findsOneWidget);
    await tester.tap(find.byIcon(YoinSymbols.moreHorizontal).first);
    await settle(tester);
    expect(find.text('Copy text'), findsOneWidget);
    await back();
    expect(find.text('Copy text'), findsNothing);
    expect(find.byType(InboxImagePage), findsOneWidget);
    await back();
    expect(find.byType(InboxImagePage), findsNothing);
  });

  testWidgets('should_saveOneSong_andThenAllOfThem', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester);
    final keys = find.byIcon(YoinSymbols.libraryAdd);
    await tester.tap(keys.first);
    await settle(tester);
    expect([for (final id in bench.pictures.nav.favorited) id.rawId], ['citron']);
    await tester.tap(label('Add all to library'));
    await settle(tester);
    expect(
      {for (final id in bench.pictures.nav.favorited) id.rawId},
      {'citron', 'dawn', 'bluerev'},
      reason: 'the found ones',
    );
    expect(songs().where((s) => s.saved), hasLength(3));
    handle.dispose();
  });

  testWidgets('should_takeTheSongItMayBe_from_itsPrint', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester, size: _tablet);
    await tester.tap(label('Use this song, Paper Weather, Low Tide'));
    await settle(tester);
    expect(songs().where((s) => s.isFound), hasLength(4));
    expect(find.text('To be checked'), findsNothing);
    expect(label('Paper Weather, Low Tide'), findsOneWidget);
    handle.dispose();
  });

  testWidgets('should_handThePictureOver_toTheShareSheet_when_itIsToBeLookedUpElsewhere', (tester) async {
    await one(tester);
    await open(tester);
    await tester.tap(find.text('Look up'));
    await settle(tester, 4);
    expect(bench.files.sent, [
      (bench.repository.pictures(bench.entryId).shown.single.filePath, 'Look up this picture'),
    ]);
  });

  testWidgets('should_showThePageAsItIs_atOnce_when_motionIsReduced', (tester) async {
    await one(tester);
    await open(tester, still: true);
    await tester.tap(find.text('Pick words'));
    for (var i = 0; i < 3; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    final there = tester.getRect(find.text('Done'));
    await settle(tester);
    expect(tester.getRect(find.text('Done')), there);
  });

  testWidgets('should_lookAtTheSongsInAnotherAccount_andSaveThere', (tester) async {
    final handle = tester.ensureSemantics();
    final other = InboxFakeSource(
      provider: MediaId.providerAppleMusic,
      results: SearchResults(
        tracks: [Track(id: MediaId(MediaId.providerAppleMusic, 'a1'), title: 'Citron', artist: '水野ハル')],
      ),
    );
    bench.pictures.sources['apple'] = other;
    await one(tester);
    await open(tester);
    expect(label('Listen in'), findsOneWidget);
    await tester.tap(label('Listen in'));
    await settle(tester, 40);
    expect(label('apple'), findsOneWidget);
    expect(find.text('3 songs'), findsOneWidget, reason: 'what the account in use has of them');
    await tester.tap(label('apple'));
    await settle(tester, 40);
    expect(find.text('Not found'), findsWidgets);
    expect(find.byIcon(YoinSymbols.libraryAdd), findsWidgets);
    await tester.tap(find.byIcon(YoinSymbols.libraryAdd).first);
    await settle(tester);
    expect([for (final id in other.favorited) id.rawId], ['a1']);
    expect(bench.pictures.nav.favorited, isEmpty);
    expect(songs().where((s) => s.isFound), hasLength(3), reason: "the first account's answers are still its own");
    // Its menu has nothing that only the account in use can do.
    await tester.longPress(said('Citron, 水野ハル'));
    await settle(tester);
    expect(find.text('Swap song'), findsOneWidget);
    expect(find.text('Play next'), findsNothing);
    expect(find.text('Add to queue'), findsNothing);
    await tester.binding.handlePopRoute();
    await settle(tester);
    handle.dispose();
  });

  testWidgets('should_sayItIsNotLookedUp_andLookAgain_when_theAccountCannotBeAsked', (tester) async {
    bench.pictures.reach = Reach.no;
    await tester.runAsync(() async {
      await bench.picture('one', _first, const []);
      await bench.repository.setImageSongs(bench.entryId, [
        _song('citron', 'Citron', '水野ハル', 1, state: ImageSong.notFound),
      ], reached: false);
    });
    await open(tester);
    expect(find.text('Not looked up yet'), findsWidgets);
    bench.pictures.reach = Reach.yes;
    bench.pictures.has([Track(id: MediaId(MediaId.providerSubsonic, 'citron'), title: 'Citron', artist: '水野ハル')]);
    await tester.tap(find.text('Look again'));
    await settle(tester, 40);
    expect(songs().where((s) => s.isFound).map((s) => s.title), ['Citron']);
    expect(find.text('Look again'), findsNothing);
  });

  testWidgets('should_haveAFoundSongsMenu_withWhatThePageAddsToIt', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    await open(tester);
    await tester.longPress(label('Citron, 水野ハル'));
    await settle(tester);
    expect(find.text('Swap song'), findsOneWidget);
    expect(find.text('Play next'), findsOneWidget);
    await tester.ensureVisible(find.text('Remove from the picture'));
    await settle(tester, 4);
    await tester.tap(find.text('Remove from the picture'));
    await settle(tester);
    expect(label('Citron, 水野ハル'), findsNothing);
    expect(bench.said.last.text, 'Removed');
    bench.said.last.onAction!();
    await settle(tester);
    expect(label('Citron, 水野ハル'), findsOneWidget);
    handle.dispose();
  });

  for (final (what, size, scale) in [
    ('large type', _phone, 2.0),
    ('a small phone', const Size(320, 568), 1.0),
    ('a phone on its side', const Size(915, 412), 1.0),
    ('a small window', const Size(360, 320), 1.3),
  ]) {
    testWidgets('should_fit $what', (tester) async {
      tester.platformDispatcher.textScaleFactorTestValue = scale;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      await two(tester);
      await open(tester, size: size);
      expect(tester.takeException(), isNull);
      bench.pictures.has([]);
      await comeBack(tester, const ClipboardProbe(changeCount: 9, hasUrl: false));
      await paste(tester, _list);
      final pick = find.byKey(const ValueKey('words'));
      await tester.tap(pick);
      await settle(tester);
      expect(tester.takeException(), isNull);
      await tester.tap(find.byIcon(YoinSymbols.moreHorizontal).first);
      await settle(tester);
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('should_listen_andPutThemAllIntoAPlaylist_fromTheBar', (tester) async {
    final handle = tester.ensureSemantics();
    await one(tester);
    final player = FakeImagePlayer();
    final doors = FakeImageDoors()
      ..playlists = FakePlaylistBackend(
        playlists: [Playlist(id: MediaId.subsonic('night'), name: 'Night Drive')],
        accountId: 'nav',
        hasFavorites: false,
      );
    final model = InboxImageModel(
      entryId: bench.entryId,
      repository: bench.repository,
      images: bench.pictures.images,
      player: player,
      doors: doors,
      wording: imageWording,
      accounts: ImageAccounts(all: await bench.pictures.profiles(), active: 'nav', source: bench.pictures.nav),
    );
    tester.view.physicalSize = _phone;
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      bench.app(
        InboxImageScreen(
          model: model,
          does: ImageMenuDoes(copy: (_) {}, google: (_) {}, sharePicture: () {}, addPictures: () {}),
          onBack: () {},
          onElsewhere: () {},
          onSongMenu: (_) {},
          onLink: (_) {},
          onCopiedMenu: (_) {},
          onPasted: (_) {},
        ),
      ),
    );
    await settle(tester);
    await tester.tap(find.text('Listen'));
    await settle(tester);
    expect(player.lists.single.$2, ['citron', 'dawn', 'bluerev']);
    expect((player.lists.single.$1, player.lists.single.$3), ('nav', 0));
    // The row that plays shows it: a tap on it pauses.
    await tester.tap(said('Citron, 水野ハル'));
    await settle(tester);
    expect(player.toggled, 1);
    await tester.tap(said('Add all to a playlist'));
    await settle(tester);
    await tester.tap(said('Night Drive'));
    await settle(tester);
    expect(doors.playlists.calls, ['add:night:citron,dawn,bluerev']);
    await tester.pumpWidget(const SizedBox());
    model.dispose();
    await tester.pump(const Duration(seconds: 3));
    handle.dispose();
  });

  group('what was copied elsewhere', () {
    final track = Track(
      id: MediaId(MediaId.providerSubsonic, 'harbour'),
      title: 'Glass Harbour',
      artist: 'Half Lantern',
    );

    testWidgets('should_offerTheSystemsPasteKey_onlyOnceTheClipboardIsAnother', (tester) async {
      await one(tester);
      await open(tester);
      await comeBack(tester, const ClipboardProbe(changeCount: 1, hasUrl: false));
      expect(find.text('Paste'), findsNothing, reason: 'nothing was copied meanwhile');
      expect(bench.host.key, isNull);
      await comeBack(tester, const ClipboardProbe(changeCount: 2, hasUrl: false));
      expect(find.text('Paste'), findsOneWidget);
      expect(bench.host.key, tester.getRect(find.byType(InboxPasteSlot)), reason: "the system's button stands on it");
      bench.host.reads.add(const InboxPaste(denied: true));
      await settle(tester);
      expect(find.text('Paste'), findsOneWidget, reason: 'nothing was read');
      expect(bench.said, isEmpty);
    });

    testWidgets('should_goByTheLinkInIt_when_theSystemDoesNotCount', (tester) async {
      await one(tester);
      await open(tester);
      await comeBack(tester, const ClipboardProbe(changeCount: -1, hasUrl: false));
      expect(find.text('Paste'), findsNothing);
      await comeBack(tester, const ClipboardProbe(changeCount: -1, hasUrl: true));
      expect(find.text('Paste'), findsOneWidget);
    });

    testWidgets('should_sortTheSongsOfATextIn_andTakeAllOfItBackAtOnce', (tester) async {
      final handle = tester.ensureSemantics();
      await one(tester);
      await open(tester);
      bench.pictures.has([track]);
      await comeBack(tester, const ClipboardProbe(changeCount: 2, hasUrl: false));
      await paste(tester, _list);
      expect(find.text('Paste'), findsNothing);
      expect(bench.host.key, isNull);
      expect(label('Copied text, 3 songs'), findsOneWidget);
      expect(songs(), hasLength(_songs.length + 3));
      expect(songs().first.candidateTitle, 'Glass Harbour');
      final said = bench.said.last;
      expect(said.text, 'Text detected, 3 songs found');
      said.onAction!();
      await settle(tester);
      expect(songs(), hasLength(_songs.length));
      expect(label('Copied text, 3 songs'), findsNothing);
      handle.dispose();
    });

    testWidgets('should_openAnUnknownLinkOutside', (tester) async {
      final handle = tester.ensureSemantics();
      await one(tester);
      await open(tester);
      await comeBack(tester, const ClipboardProbe(changeCount: 2, hasUrl: true));
      await paste(tester, 'https://example.com/an-evening-of-songs');
      final thing = label(RegExp('Link\$'));
      expect(thing, findsOneWidget);
      await tester.tap(thing);
      await settle(tester, 4);
      expect(bench.browser.opened.single.host, 'example.com');
      handle.dispose();
    });

    testWidgets('should_splitTheTextAgain_onItsSheet', (tester) async {
      final handle = tester.ensureSemantics();
      await one(tester);
      await open(tester);
      bench.pictures.has([track]);
      await comeBack(tester, const ClipboardProbe(changeCount: 2, hasUrl: false));
      await paste(tester, _list);
      await tester.tap(label('Copied text, 3 songs'));
      await settle(tester);
      expect(find.byType(InboxTextSheet), findsOneWidget);
      expect(find.text('Done (3 songs)'), findsOneWidget);
      await tester.tap(find.descendant(of: find.byType(InboxTextSheet), matching: find.byType(CookieTick)).last);
      await settle(tester);
      await tester.tap(find.text('Done (2 songs)'));
      await settle(tester, 30);
      expect(find.byType(InboxTextSheet), findsNothing);
      expect(label('Copied text, 2 songs'), findsOneWidget);
      expect(songs(), hasLength(_songs.length + 2));
      handle.dispose();
    });

    testWidgets('should_keepYoinsOwnCardAway_whileThePictureIsOpen', (tester) async {
      await one(tester);
      await open(tester);
      final container = ProviderScope.containerOf(tester.element(find.byType(InboxImagePage)));
      await container.read(landingStoreProvider).markDone();
      bench.host.holds = const ClipboardProbe(changeCount: 5, hasUrl: true);
      final cards = container.read(clipboardLinksProvider.notifier);
      await cards.check();
      expect(container.read(clipboardLinksProvider), isNull);
      expect(await container.read(keyValueStoreProvider).read(ClipboardLinks.lastSeenChangeCountKey), isNull);
      await paste(tester, 'nothing much');
      expect(
        await container.read(keyValueStoreProvider).read(ClipboardLinks.lastSeenChangeCountKey),
        isNull,
        reason: 'no key, no paste',
      );
      await comeBack(tester, const ClipboardProbe(changeCount: 6, hasUrl: true));
      await paste(tester, 'nothing much');
      expect(
        await container.read(keyValueStoreProvider).read(ClipboardLinks.lastSeenChangeCountKey),
        '6',
        reason: 'pasted here: the card has nothing to offer for it any more',
      );
    });
  });

  group('screenshots', skip: _dir.isEmpty ? 'set YOIN_SCREENSHOT_DIR to write them' : null, () {
    setUpAll(_loadFonts);

    final shot = GlobalKey();
    Future<void> shoot(WidgetTester tester, String name) async {
      for (var i = 0; i < 10; i++) {
        await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 40)));
        await tester.pump(const Duration(milliseconds: 40));
      }
      final render = shot.currentContext!.findRenderObject()! as RenderRepaintBoundary;
      await tester.runAsync(() async {
        final image = await render.toImage(pixelRatio: 1.5);
        final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
        Directory(_dir).createSync(recursive: true);
        File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
      });
    }

    for (final (label, size, b) in [
      ('phone', _phone, Brightness.light),
      ('phone', _phone, Brightness.dark),
      ('wide', _wide, Brightness.light),
    ]) {
      testWidgets('states $label ${b.name}', (tester) async {
        final handle = tester.ensureSemantics();
        bench.pictures.sources['apple'] = InboxFakeSource(
          provider: MediaId.providerAppleMusic,
          results: SearchResults(
            tracks: [Track(id: MediaId(MediaId.providerAppleMusic, 'a1'), title: 'Citron', artist: '水野ハル')],
          ),
        );
        await two(tester);
        final zh = b == Brightness.dark;
        await open(tester, size: size, brightness: b, lang: zh ? 'zh' : 'en', shot: shot);
        Future<void> back() async {
          await tester.binding.handlePopRoute();
          await settle(tester);
        }

        await comeBack(tester, const ClipboardProbe(changeCount: 2, hasUrl: false));
        await shoot(tester, 'paste-$label-${b.name}');
        bench.pictures.nav.byQuery = const {};
        bench.pictures.has([
          Track(id: MediaId(MediaId.providerSubsonic, 'harbour'), title: 'Glass Harbour', artist: 'Half Lantern'),
          Track(id: MediaId(MediaId.providerSubsonic, 'ferry2'), title: 'Slow Ferry', artist: 'Marlow Pines'),
        ]);
        await paste(tester, _list);
        await comeBack(tester, const ClipboardProbe(changeCount: 3, hasUrl: false));
        await paste(tester, 'https://open.spotify.com/album/1a2b3c4d5e6f7g8h9i0j1k');
        await shoot(tester, 'copied-$label-${b.name}');
        await tester.tap(said(zh ? '复制的文字, 3 首' : 'Copied text, 3 songs'));
        await settle(tester);
        await shoot(tester, 'text-$label-${b.name}');
        await back();
        await tester.tap(find.byIcon(YoinSymbols.moreHorizontal).first);
        await settle(tester);
        await shoot(tester, 'menu-$label-${b.name}');
        await back();
        await tester.tap(said(zh ? '播放来源' : 'Listen in'));
        await settle(tester, 40);
        await shoot(tester, 'sources-$label-${b.name}');
        await tester.tap(said('apple'));
        await settle(tester, 40);
        await shoot(tester, 'other-$label-${b.name}');
        await tester.tap(said(RegExp(r'^(Not found|未找到|.*, (Not found|未找到))$')).first);
        await settle(tester, 40);
        await shoot(tester, 'fix-$label-${b.name}');
        await back();
        handle.dispose();
      });
    }

    for (final (label, size) in [('phone', _phone), ('tablet', _tablet), ('wide', _wide)]) {
      for (final b in Brightness.values) {
        final lang = b == Brightness.light ? 'en' : 'zh';
        testWidgets('page $label ${b.name}', (tester) async {
          await two(tester);
          await open(tester, size: size, brightness: b, lang: lang, shot: shot);
          await shoot(tester, 'page-$label-${b.name}');
          await tester.tap(find.bySemanticsLabel(RegExp(lang == 'en' ? 'Pick words' : '分词')).first);
          await settle(tester);
          await shoot(tester, 'words-$label-${b.name}');
        });
      }
    }
  });
}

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
