// The key beside the album's score (YOI-253): the library row's states where the service takes albums, the album's
// heart on a server whose albums have one, nothing elsewhere; and where it stands. With
// --dart-define=YOIN_SCREENSHOT_DIR=/some/dir the last group writes PNGs of the page, as
// album_header_screenshots_test.dart does.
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
import 'package:yoin/data/applemusic/apple_music_source.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/profile/profile_repository.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/detail/album_desktop_hero.dart';
import 'package:yoin/detail/album_detail_screen.dart';
import 'package:yoin/detail/album_detail_view_model.dart';
import 'package:yoin/detail/album_hero_marks.dart';
import 'package:yoin/detail/album_keep_key.dart';
import 'package:yoin/library/playlist_writes.dart';
import 'package:yoin/memories/memory_rate_sheet.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/app_messages.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/artwork_image.dart';

import '../support/apple_album_fakes.dart';
import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

/// A server whose albums have hearts.
class _HeartSource extends LibraryFakeSource implements MusicAlbumFavorites {
  _HeartSource({super.albumDetails});

  final albumWrites = <(MediaId, bool)>[];
  bool refuses = false;

  /// The writes answer when these do, in order.
  List<Completer<void>> gates = const [];

  @override
  Set<Capability> get capabilities => {...super.capabilities, Capability.albumFavorite};

  @override
  Future<void> setAlbumFavorite(MediaId albumId, bool favorite) async {
    albumWrites.add((albumId, favorite));
    if (albumWrites.length <= gates.length) await gates[albumWrites.length - 1].future;
    if (refuses) throw Exception('no');
  }

  @override
  String? resolveCoverUrl(CoverRef ref, {int? size}) => DemoArtwork.url(3);
}

final _album = MediaId.subsonic('al1');

Album _glass({bool starred = false}) => Album(
  id: _album,
  name: 'Glass Orchard',
  artist: 'The Meridians',
  artistId: MediaId.subsonic('ar1'),
  coverArt: const CoverSourceRelative('al1'),
  year: 2019,
  songCount: 9,
  isStarred: starred,
  tracks: [
    for (final (i, title) in const [
      'Neon Saints',
      'Glass Orchard',
      'Copper Wire',
      'Paper Crowns',
      'Satellites',
      'Running Lights',
      'Coastline',
      'Wildfire Season',
      'Goodnight, Tokyo',
    ].indexed)
      Track(
        id: MediaId.subsonic('t$i'),
        title: title,
        artist: 'The Meridians',
        albumId: _album,
        trackNumber: i + 1,
        durationSec: 200 + i * 11,
      ),
  ],
);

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

void main() {
  final boundary = GlobalKey();
  final said = <String>[];
  late ProviderContainer container;
  late MemoryStore memory;

  const phone = Size(412, 915);
  const short = Size(420, 640);
  const medium = Size(800, 1100);

  setUpAll(() async {
    if (_dir.isNotEmpty) await _loadFonts();
  });
  setUp(() {
    said.clear();
    AppleMusicSource.albumSaveConfirmWaits = const [Duration.zero, Duration.zero];
  });

  Future<void> settle(WidgetTester tester, [int frames = 20]) async {
    for (var i = 0; i < frames; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  Future<void> open(
    WidgetTester tester,
    MusicSource source,
    MediaId album, {
    Size size = phone,
    String lang = 'en',
    Brightness brightness = Brightness.light,
    String? review,
    bool rated = false,
    bool wait = true,
    Widget? page,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    final kv = InMemoryStore();
    final repo = ProfileRepository(kv, InMemoryStore());
    final profile = await repo.add(
      provider: MediaId.providerSubsonic,
      displayName: 'Home',
      credentials: const SubsonicCredentials(baseUrl: 'https://m.test', username: 'u', password: 'p'),
    );
    memory = MemoryStore.shared(kv, profile.id);
    final now = DateTime.now().millisecondsSinceEpoch;
    if (review != null) await memory.setAlbumReview(album, review, nowMs: now);
    if (rated) await memory.setAlbumRating(album, 8.5, nowMs: now);
    container = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => source),
        playlistAccountProvider.overrideWith((ref) async => profile.id),
        profileRepositoryProvider.overrideWithValue(repo),
        keyValueStoreProvider.overrideWithValue(kv),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        appMessageSinkProvider.overrideWithValue(said.add),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      ],
    );
    addTearDown(container.dispose);
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: UncontrolledProviderScope(
          container: container,
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
            locale: Locale(lang),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            builder: (context, child) => YoinWindowScope.measured(child: child!),
            home: Scaffold(body: page ?? AlbumDetailScreen(albumId: album)),
          ),
        ),
      ),
    );
    if (wait) await settle(tester);
  }

  Future<void> close(WidgetTester tester) async {
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 1));
  }

  Future<void> shoot(WidgetTester tester, String name) async {
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
  }

  // The pulled-up list carries a second copy of the blocks at its foot; the hero's own is the row's.
  Finder inRow(Finder of) => find.descendant(of: find.byType(AlbumScoreRow), matching: of);
  AlbumKeep? shown(WidgetTester tester) =>
      tester.widgetList<AlbumKeepButton>(inRow(find.byType(AlbumKeepButton))).lastOrNull?.keep;
  Rect key(WidgetTester tester) => tester.getRect(inRow(find.byType(AlbumKeepKey)));
  Rect emblem(WidgetTester tester) => tester.getRect(inRow(find.byType(AlbumScoreEmblem)));

  group('what it keeps', () {
    testWidgets('should_followTheAlbumIntoTheLibrary_when_theServiceTakesAlbums', (tester) async {
      final semantics = tester.ensureSemantics();
      final api = FakeAppleAlbums()..addGate = Completer();
      await open(tester, api.source(), FakeAppleAlbums.album);
      expect(shown(tester), AlbumKeep.save);
      expect(find.bySemanticsLabel('Save to library'), findsOneWidget);

      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(shown(tester), AlbumKeep.saving);
      // It only says so.
      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(api.posts, hasLength(1));

      api.addGate!.complete();
      await settle(tester);
      expect(shown(tester), AlbumKeep.inLibrary);
      expect(find.bySemanticsLabel('In library'), findsOneWidget);
      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(api.posts, hasLength(1));
      await close(tester);
      semantics.dispose();
    });

    testWidgets('should_sayItFailed_andOfferItAgain_when_appleRefuses', (tester) async {
      final api = FakeAppleAlbums()..addStatus = 404;
      await open(tester, api.source(), FakeAppleAlbums.album);
      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(said, ["Couldn't save to library"]);
      expect(shown(tester), AlbumKeep.save);
      await close(tester);
    });

    testWidgets('should_turnTheAlbumsHeart_when_theServerHasOne', (tester) async {
      final source = _HeartSource(albumDetails: {_album: _glass()});
      await open(tester, source, _album);
      expect(shown(tester), AlbumKeep.favorite);
      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(shown(tester), AlbumKeep.unfavorite);
      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(shown(tester), AlbumKeep.favorite);
      expect(source.albumWrites, [(_album, true), (_album, false)]);
      // As an album, not as a song.
      expect(source.favoriteWrites, isEmpty);
      await close(tester);
    });

    testWidgets('should_turnTheHeartBack_andSaySo_when_theServerRefuses', (tester) async {
      final source = _HeartSource(albumDetails: {_album: _glass(starred: true)})..refuses = true;
      await open(tester, source, _album);
      expect(shown(tester), AlbumKeep.unfavorite);
      await tester.tap(inRow(find.byType(AlbumKeepButton)));
      await settle(tester);
      expect(shown(tester), AlbumKeep.unfavorite);
      expect(said, ["Couldn't change favorites"]);
      await close(tester);
    });

    testWidgets('should_keepTheLastTap_when_anEarlierWriteFailsLate', (tester) async {
      final source = _HeartSource(albumDetails: {_album: _glass()})..gates = List.generate(3, (_) => Completer());
      await open(tester, source, _album);
      // On, off, on.
      for (var i = 0; i < 3; i++) {
        await tester.tap(inRow(find.byType(AlbumKeepButton)));
        await tester.pump();
      }
      expect(source.albumWrites, [(_album, true)]);
      source.gates[0].completeError(Exception('late'));
      await settle(tester);
      expect(shown(tester), AlbumKeep.unfavorite);
      source.gates[1].complete();
      source.gates[2].complete();
      await settle(tester);
      expect(shown(tester), AlbumKeep.unfavorite);
      expect(source.albumWrites, [(_album, true), (_album, false), (_album, true)]);
      // Nothing the user asked for is missing.
      expect(said, isEmpty);
      await close(tester);
    });

    testWidgets('should_showWhatTheServerHas_when_everyWriteFails', (tester) async {
      final source = _HeartSource(albumDetails: {_album: _glass()})..refuses = true;
      source.gates = [Completer()];
      await open(tester, source, _album);
      // On, off: the second failure doesn't bring back an "on" that never was.
      for (var i = 0; i < 2; i++) {
        await tester.tap(inRow(find.byType(AlbumKeepButton)));
        await tester.pump();
      }
      source.gates[0].complete();
      await settle(tester);
      expect(shown(tester), AlbumKeep.favorite);
      expect(said, ["Couldn't change favorites"]);
      await close(tester);
    });

    testWidgets('should_showNoKey_when_theServiceHasNeither', (tester) async {
      await open(tester, LibraryFakeSource(albumDetails: {_album: _glass()}), _album);
      expect(shown(tester), isNull);
      await close(tester);
    });
  });

  group('where it stands', () {
    testWidgets('should_sitRightBesideTheScore_when_nothingIsWritten', (tester) async {
      await open(tester, _HeartSource(albumDetails: {_album: _glass()}), _album);
      expect(key(tester).left, emblem(tester).right + 20);
      expect(key(tester).center.dy, emblem(tester).center.dy);
      expect(key(tester).size, const Size.square(40));
      await close(tester);
    });

    testWidgets('should_glideToTheRowsEnd_when_theFirstWordsAreWritten', (tester) async {
      await open(tester, _HeartSource(albumDetails: {_album: _glass()}), _album);
      final before = key(tester).left;
      final end = tester.getRect(find.byType(AlbumScoreRow)).right - 40;
      await memory.setAlbumReview(_album, 'Rain on the window all through side two.', nowMs: 1);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 16));
      await tester.pump(const Duration(milliseconds: 64));
      expect(key(tester).left, inExclusiveRange(before, end));
      await settle(tester);
      expect(key(tester).left, moreOrLessEquals(end, epsilon: 0.1));
      final words = tester.getRect(inRow(find.byType(AlbumReviewText)));
      expect(words.left, emblem(tester).right + 20);
      expect(words.right, lessThanOrEqualTo(end - 20 + 0.1));
      // Cleared: it comes back beside the score.
      await memory.setAlbumReview(_album, '', nowMs: 2);
      await settle(tester);
      expect(key(tester).left, moreOrLessEquals(before, epsilon: 0.1));
      expect(inRow(find.byType(AlbumReviewText)), findsNothing);
      await close(tester);
    });

    testWidgets('should_standAtTheEndFromTheStart_when_thePageOpensOnACommentedAlbum', (tester) async {
      await open(tester, _HeartSource(albumDetails: {_album: _glass()}), _album, review: 'Side two.', wait: false);
      final xs = <double>{};
      for (var i = 0; i < 30; i++) {
        await tester.pump(const Duration(milliseconds: 16));
        if (inRow(find.byType(AlbumReviewText)).evaluate().isNotEmpty) xs.add(key(tester).left);
      }
      expect(xs, {tester.getRect(find.byType(AlbumScoreRow)).right - 40});
      await close(tester);
    });

    testWidgets('should_giveTheCommentTheWholeRow_when_theServiceHasNoKey', (tester) async {
      const long = 'Rain on the window all through side two, and the bridge that never resolves, and then the quiet.';
      await open(tester, LibraryFakeSource(albumDetails: {_album: _glass()}), _album, review: long);
      final row = tester.getRect(find.byType(AlbumScoreRow));
      expect(tester.getRect(inRow(find.byType(AlbumReviewText))).right, greaterThan(row.right - 40));
      await close(tester);
    });

    testWidgets('should_standBeforeTheScore_when_lastPlayIsOnTheRow', (tester) async {
      await open(tester, _HeartSource(albumDetails: {_album: _glass()}), _album, size: medium);
      final k = tester.getRect(find.byType(AlbumKeepKey));
      final e = tester.getRect(find.byType(AlbumScoreEmblem).first);
      expect(k.right, e.left - 16);
      expect(k.center.dy, moreOrLessEquals(e.center.dy, epsilon: 0.5));
      await close(tester);
    });

    testWidgets('should_fitBesideTheScore_when_theColumnIsNarrow', (tester) async {
      await open(tester, _HeartSource(albumDetails: {_album: _glass()}), _album, size: short);
      final k = tester.getRect(find.byType(AlbumKeepKey).first);
      final e = tester.getRect(find.byType(AlbumScoreEmblem).first);
      expect(k.left, e.right + 8);
      expect(k.center.dy, moreOrLessEquals(e.center.dy, epsilon: 0.5));
      expect(tester.takeException(), isNull);
      await close(tester);
    });
  });

  group('the PC window', () {
    Widget hero(ValueNotifier<double> width) => ValueListenableBuilder(
      valueListenable: width,
      builder: (context, width, _) => Align(
        alignment: Alignment.topLeft,
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: SizedBox(
            width: width,
            child: CustomScrollView(
              slivers: [
                AlbumDesktopHero(
                  state: AlbumDetailContent(_glass()),
                  coverUrl: DemoArtwork.url(3),
                  restingWidth: width,
                  holdSongs: false,
                ),
              ],
            ),
          ),
        ),
      ),
    );

    testWidgets('should_moveTheKeyAcrossTheScore_when_theListNarrows', (tester) async {
      final width = ValueNotifier(700.0);
      addTearDown(width.dispose);
      await open(tester, _HeartSource(), _album, size: const Size(800, 700), review: 'Side two.', page: hero(width));
      Rect k() => tester.getRect(find.byType(AlbumKeepKey));
      Rect e() => tester.getRect(find.byType(AlbumScoreEmblem));
      expect(k().right, e().left - 16);
      expect(k().center.dy, moreOrLessEquals(e().center.dy, epsilon: 0.5));
      if (_dir.isNotEmpty) {
        await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 300)));
        await settle(tester);
        await shoot(tester, 'harmony-10-pc-window-wide');
      }
      width.value = 400;
      await settle(tester);
      expect(k().left, moreOrLessEquals(e().right + 16, epsilon: 0.5));
      expect(k().center.dy, moreOrLessEquals(e().center.dy, epsilon: 0.5));
      expect(tester.getRect(find.byType(AlbumReviewText)).top, moreOrLessEquals(e().bottom + 14, epsilon: 0.5));
      if (_dir.isNotEmpty) await shoot(tester, 'harmony-11-pc-window-narrow');
      await close(tester);
    });
  });

  testWidgets('should_openTheSheetWithTheComment_when_theScoreIsTapped', (tester) async {
    await open(tester, _HeartSource(albumDetails: {_album: _glass()}), _album);
    await tester.tap(inRow(find.byType(AlbumScoreEmblem)));
    await settle(tester);
    expect(find.byType(AlbumRateSheet), findsOneWidget);
    expect(find.descendant(of: find.byType(AlbumRateSheet), matching: find.byType(TextField)), findsOneWidget);
    await close(tester);
  });

  // ---------------------------------------------------------------------------------------- pictures

  const words = '第二面一直有雨打在窗上，桥段到最后也没有落下来。';
  for (final (name, kind, size, brightness, lang, review, rated) in const [
    ('01-phone-apple-save-zh', 'save', phone, Brightness.light, 'zh', false, false),
    ('02-phone-apple-in-library-comment-zh', 'in', phone, Brightness.light, 'zh', true, true),
    ('03-phone-navidrome-zh-dark', 'heart', phone, Brightness.dark, 'zh', false, false),
    ('04-phone-navidrome-on-comment-zh', 'hearted', phone, Brightness.light, 'zh', true, true),
    ('05-phone-no-key-zh', 'none', phone, Brightness.light, 'zh', false, false),
    ('06-short-navidrome-zh', 'heart', short, Brightness.light, 'zh', false, false),
    ('07-tablet-portrait-navidrome-zh', 'heart', medium, Brightness.light, 'zh', true, true),
    ('08-wide-apple-save-zh', 'save', Size(1280, 800), Brightness.light, 'zh', false, false),
    ('09-phone-apple-save-en', 'save', phone, Brightness.light, 'en', false, false),
  ]) {
    testWidgets('picture $name', (tester) async {
      final api = FakeAppleAlbums();
      if (kind == 'in') api.inLibrary.addAll(api.songs);
      final apple = kind == 'save' || kind == 'in';
      await open(
        tester,
        switch (kind) {
          'save' || 'in' => api.source(),
          'none' => LibraryFakeSource(albumDetails: {_album: _glass()}),
          _ => _HeartSource(albumDetails: {_album: _glass(starred: kind == 'hearted')}),
        },
        apple ? FakeAppleAlbums.album : _album,
        size: size,
        brightness: brightness,
        lang: lang,
        review: review ? words : null,
        rated: rated,
      );
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 300)));
      await settle(tester);
      await shoot(tester, 'harmony-$name');
      await close(tester);
    }, skip: _dir.isEmpty);
  }
}
