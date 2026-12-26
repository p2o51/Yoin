// Share elsewhere's and Magic sharing's screens (parity of Android #438): the panel (searching, found with
// song.link's banner and the friends' apps first, a failed and an empty tile, nothing found, an album), the re-pick
// sheet, Settings › Magic links & sharing's friends' apps, the landing's friends step, the one-time What's new page,
// the track menu's hold on Share and the Magic sharing tip. Widget tests always; with
//
//   flutter test test/shareelsewhere/share_elsewhere_screens_test.dart --dart-define=YOIN_SCREENSHOT_DIR=/some/dir
//
// also PNGs of each (a phone and a tablet, light and dark, English and Chinese).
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
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/open_in_settings.dart';
import 'package:yoin/data/shareelsewhere/aggregate_link_client.dart';
import 'package:yoin/data/shareelsewhere/friends_apps_store.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_models.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_searcher.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_session.dart';
import 'package:yoin/home/home_bubble_tips.dart';
import 'package:yoin/landing/landing_host.dart';
import 'package:yoin/landing/landing_models.dart';
import 'package:yoin/landing/landing_store.dart';
import 'package:yoin/landing/landing_view_model.dart';
import 'package:yoin/openin/music_links_screen.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shareelsewhere/friends_apps.dart';
import 'package:yoin/shareelsewhere/share_elsewhere_panel.dart';
import 'package:yoin/shareelsewhere/share_elsewhere_parts.dart';
import 'package:yoin/shareelsewhere/share_elsewhere_repick.dart';
import 'package:yoin/shareelsewhere/share_elsewhere_sheet.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/tips/tip_illustration.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/artwork_image.dart';
import 'package:yoin/ui/component/seam/seam_field.dart';
import 'package:yoin/ui/component/track_menu_sheet.dart';

import '../support/fake_music_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

const _phone = Size(412, 915);
const _tablet = Size(800, 1280);

const _apple = MusicLinkService.appleMusic;
const _qq = MusicLinkService.qqMusic;
const _netease = MusicLinkService.netEaseMusic;
const _deezer = MusicLinkService.deezer;
const _spotify = MusicLinkService.spotify;

/// The services the canned searchers here can't search (HarmonyOS has no Spotify search either).
const _noSearch = {
  MusicLinkService.spotify,
  MusicLinkService.tidal,
  MusicLinkService.amazonMusic,
  MusicLinkService.qobuz,
  MusicLinkService.lineMusic,
};

/// The song held: 夜に駆ける on a Subsonic server (no link of its own; song.link is seeded by Apple Music's match).
final _yoru = ShareSubject(
  kind: ShareKind.track,
  title: '夜に駆ける',
  artist: 'YOASOBI',
  album: 'THE BOOK',
  durationSec: 261,
  isrc: 'JPP301900716',
  coverUrl: DemoArtwork.url(1),
  sourceName: 'Navidrome',
);

final _theBook = ShareSubject(
  kind: ShareKind.album,
  title: 'THE BOOK',
  artist: 'YOASOBI',
  year: 2021,
  trackCount: 9,
  coverUrl: DemoArtwork.url(3),
  sourceName: 'Navidrome',
);

ShareCandidate _c(
  MusicLinkService service,
  String title, {
  String album = 'THE BOOK',
  int seconds = 261,
  String? isrc,
  int cover = 1,
  String artist = 'YOASOBI',
  ShareKind kind = ShareKind.track,
  int? year,
  int? tracks,
}) => ShareCandidate(
  service: service,
  kind: kind,
  title: title,
  artist: artist,
  url: 'https://${service.wire.toLowerCase()}.example/$title/$cover/$seconds',
  album: kind == ShareKind.track ? album : null,
  durationSec: kind == ShareKind.track ? seconds : null,
  isrc: isrc,
  artworkUrl: DemoArtwork.url(cover),
  year: year,
  trackCount: tracks,
);

/// A searcher whose answers are set per service: a list (found or empty), an error, or null (never answers).
final class _CannedSearcher implements ShareElsewhereSearcher {
  _CannedSearcher(this.answers);

  final Map<MusicLinkService, Object?> answers;
  final calls = <(MusicLinkService, String)>[];

  @override
  bool canSearch(MusicLinkService service, ShareKind kind) => answers.containsKey(service);

  @override
  Future<List<ShareCandidate>> search(MusicLinkService service, ShareSubject subject, String query) {
    calls.add((service, query));
    final answer = answers[service];
    if (answer is List<ShareCandidate>) return Future.value(answer);
    if (answer is Exception) return Future.error(answer);
    return Completer<List<ShareCandidate>>().future;
  }

  @override
  Future<ShareCandidate?> describe(MusicLinkService service, ShareKind kind, String url) async => ShareCandidate(
    service: service,
    kind: kind,
    title: kind == ShareKind.track ? '夜に駆ける' : 'THE BOOK',
    artist: 'YOASOBI',
    url: url,
    album: kind == ShareKind.track ? 'THE BOOK' : null,
    durationSec: kind == ShareKind.track ? 261 : null,
    artworkUrl: DemoArtwork.url(1),
  );
}

final class _CannedAggregate implements AggregateLinkClient {
  _CannedAggregate({this.never = false});

  final bool never;

  @override
  Future<AggregateLinks?> links(String sourceUrl, ShareKind kind, String region) => never
      ? Completer<AggregateLinks?>().future
      : Future.value(
          const AggregateLinks('https://song.link/i/1544390460', {
            'spotify': 'https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js',
            'tidal': 'https://tidal.com/browse/track/138223489',
            'amazonMusic': 'https://music.amazon.com/albums/B08?trackAsin=B09',
            'deezer': 'https://www.deezer.com/track/1',
            'appleMusic': 'https://music.apple.com/jp/song/1544390460',
            'youtube': 'https://youtube.com/watch?v=x',
          }),
        );
}

/// Every service answering: Apple Music's ISRC match seeds song.link; QQ Music has a second take, NetEase another
/// version first, Deezer the same recording.
Map<MusicLinkService, Object?> _foundEverywhere() => {
  _apple: [_c(_apple, '夜に駆ける', isrc: 'JPP301900716', cover: 1)],
  _qq: [_c(_qq, '夜に駆ける', cover: 1), _c(_qq, '夜に駆ける (伴奏)', cover: 2), _c(_qq, '夜に駆ける', album: '夜に駆ける', cover: 4)],
  _netease: [_c(_netease, '夜に駆ける (Live)', seconds: 280, cover: 5), _c(_netease, '夜に駆ける', cover: 1)],
  _deezer: [_c(_deezer, 'Yoru ni Kakeru', isrc: 'JPP301900716', cover: 1)],
};

ShareElsewhereSession _session(
  ShareSubject subject,
  Map<MusicLinkService, Object?> answers, {
  List<MusicLinkService> friends = const [],
  AggregateLinkClient? aggregate,
}) => ShareElsewhereSession(
  subject: subject,
  services: ShareElsewhereServices.forSubject(subject, MusicLinkService.values.toSet(), friends),
  friends: friends.toSet(),
  searcher: _CannedSearcher(answers),
  aggregate: aggregate ?? _CannedAggregate(),
  region: 'JP',
)..start();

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
  final cjk = '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf']);
}

void main() {
  setUpAll(() async {
    if (_dir.isNotEmpty) await _loadFonts();
  });

  ProviderContainer container([InMemoryStore? store]) {
    final s = store ?? InMemoryStore();
    return ProviderContainer(
      overrides: [
        keyValueStoreProvider.overrideWithValue(s),
        secretStoreProvider.overrideWithValue(s),
        musicSourceFactoryProvider.overrideWithValue((_) => FakeMusicSource()),
      ],
    );
  }

  final shot = GlobalKey();

  Widget app(
    Widget home, {
    Brightness brightness = Brightness.light,
    String lang = 'en',
    required ProviderContainer c,
    GlobalKey<NavigatorState>? navigator,
    bool reduced = true,
    bool landing = false,
  }) => RepaintBoundary(
    key: shot,
    child: UncontrolledProviderScope(
      container: c,
      child: MaterialApp(
        navigatorKey: navigator,
        debugShowCheckedModeBanner: false,
        theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
        locale: Locale(lang),
        supportedLocales: const [Locale('en'), Locale('zh')],
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context).copyWith(disableAnimations: reduced),
          // The landing host sits above the app's content, as main.dart mounts it.
          child: YoinWindowScope.measured(child: landing ? LandingHost(child: child!) : child!),
        ),
        home: home,
      ),
    ),
  );

  Future<void> settle(WidgetTester tester, [int frames = 30]) async {
    for (var i = 0; i < frames; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }
  }

  void sized(WidgetTester tester, Size size) {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    addTearDown(tester.view.reset);
  }

  Future<void> capture(WidgetTester tester, String name) async {
    if (_dir.isEmpty) return;
    final render = shot.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
  }

  /// The panel raised as the app raises it, over a page.
  Future<ShareElsewhereSession> raise(WidgetTester tester, ShareElsewhereSession session, ProviderContainer c, {
    Brightness brightness = Brightness.light,
    String lang = 'en',
  }) async {
    final navigator = GlobalKey<NavigatorState>();
    await tester.pumpWidget(
      app(
        Builder(
          builder: (context) => ColoredBox(
            color: Theme.of(context).colorScheme.surface,
            child: const SizedBox.expand(),
          ),
        ),
        c: c,
        navigator: navigator,
        brightness: brightness,
        lang: lang,
      ),
    );
    unawaited(
      showModalBottomSheet<void>(
        context: navigator.currentContext!,
        isScrollControlled: true,
        showDragHandle: false,
        backgroundColor: Theme.of(navigator.currentContext!).colorScheme.surfaceContainerLow,
        builder: (_) => ShareElsewhereSheet(session: session),
      ),
    );
    await settle(tester);
    return session;
  }

  /// Every combination for the renders: phone and tablet, light and dark, English and Chinese.
  final variants = [
    for (final (device, size) in [('phone', _phone), ('tablet', _tablet)])
      for (final brightness in Brightness.values)
        for (final lang in ['en', 'zh']) (device: device, size: size, brightness: brightness, lang: lang),
  ];
  String suffix(({String device, Size size, Brightness brightness, String lang}) v) =>
      '${v.device}-${v.brightness == Brightness.dark ? 'dark' : 'light'}-${v.lang}';

  group('panel', () {
    testWidgets('should_showSongLinkAndTilesFriendsFirst_when_everyServiceAnswered', (tester) async {
      sized(tester, _phone);
      final c = container();
      addTearDown(c.dispose);
      final session = _session(_yoru, _foundEverywhere(), friends: [_netease, _qq]);
      await raise(tester, session, c);

      expect(find.text('Share from another app'), findsOneWidget);
      expect(find.text('One link for every app'), findsOneWidget);
      expect(find.text('On Navidrome'), findsOneWidget);
      // The friends' apps lead in their order, then the panel's order.
      expect(session.value.cards.map((s) => s.service).take(3), [_netease, _qq, _apple]);
      final netease = tester.getTopLeft(find.text('NetEase Music'));
      final qq = tester.getTopLeft(find.text('QQ Music'));
      expect(netease.dy, closeTo(qq.dy, 0.5));
      expect(netease.dx, lessThan(qq.dx));
      // Same recording (ISRC) and another version, as the matcher said.
      expect(find.text('Same recording'), findsWidgets);
      // QQ Music found three: "2 more".
      expect(find.text('2 more'), findsOneWidget);
      // Services Yoin can't search (HarmonyOS has no Spotify search) are rows at the bottom, whatever song.link
      // lists (YOI-99, "用不了就放到最底下，而且改成那种长条的").
      expect(session.value.cards.map((s) => s.service).skip(4).toSet(), session.value.unsearchable);
      expect(session.value.rows.map((s) => s.service).toSet(), session.value.unsearchable);
      await tester.drag(find.byType(ListView).last, const Offset(0, -900));
      await settle(tester, 10);
      expect(find.byKey(const ValueKey('row-Spotify')), findsOneWidget);
      expect(find.text('Qobuz'), findsOneWidget);
      expect(find.text('Search in the app'), findsNWidgets(session.value.rows.length));
      expect(find.bySemanticsLabel('Search on Qobuz'), findsOneWidget);
      expect(find.text('Hold a result to copy its link'), findsOneWidget);
    });

    testWidgets('should_keepEveryTileInPlaceAndSize_whileAnswersArrive', (tester) async {
      // Tall enough for every tile; the fade runs (animations on), so the check also holds mid-fade (YOI-99).
      sized(tester, const Size(412, 1600));
      final c = container();
      addTearDown(c.dispose);
      final services = ShareElsewhereServices.forSubject(_yoru, MusicLinkService.values.toSet());
      final found = _foundEverywhere();
      ServiceResult answer(MusicLinkService s) => switch (s) {
        _deezer => const ServiceEmpty(),
        _netease => const ServiceFailed(ShareFailure.timeout),
        _ => ServiceFound(found[s]! as List<ShareCandidate>),
      };
      // As the session opens it: the services Yoin can't search are 去平台里搜 rows from the first frame.
      ServiceResult before(MusicLinkService s) =>
          _noSearch.contains(s) ? const ServiceSearchOnWeb('https://example.invalid/search') : const ServiceLoading();
      ShareElsewhereState stateWith(Set<MusicLinkService> arrived, {required bool link}) => ShareElsewhereState(
        subject: _yoru,
        query: _yoru.defaultQuery,
        slots: [for (final s in services) ServiceSlot(s, arrived.contains(s) ? answer(s) : before(s))],
        aggregate: link ? const AggregateReady('https://song.link/i/1', 14) : const AggregateLoading(),
        unsearchable: _noSearch,
      );
      final state = ValueNotifier(stateWith(const {}, link: false));
      addTearDown(state.dispose);
      final tiles = [for (final s in state.value.tiles) s.service];
      final rows = [for (final s in state.value.rows) s.service];
      // The services Yoin can't search are the rows, in the listener's order (YOI-99, "用不了就放到最底下").
      expect(rows, services.where(_noSearch.contains));
      await tester.pumpWidget(
        app(
          Scaffold(
            body: ValueListenableBuilder<ShareElsewhereState>(
              valueListenable: state,
              builder: (_, s, _) => ShareElsewhereContent(state: s, actions: const ShareElsewhereActions()),
            ),
          ),
          c: c,
          reduced: false,
        ),
      );
      await settle(tester);
      Rect box(MusicLinkService s) =>
          tester.getRect(find.byKey(ValueKey(rows.contains(s) ? 'row-${s.wire}' : 'tile-${s.wire}')));
      final start = {for (final s in services) s: box(s)};
      // Tiles row by row, in the panel's order.
      for (final (i, s) in tiles.indexed.skip(1)) {
        final before = start[tiles[i - 1]]!;
        expect(start[s]!.top > before.top || (start[s]!.top == before.top && start[s]!.left > before.left), isTrue);
      }
      // Then the full-width rows under every tile, one under another.
      final lowestTile = tiles.map((s) => start[s]!.bottom).reduce((a, b) => a > b ? a : b);
      final tileWidth = start[tiles.first]!.width;
      for (final (i, s) in rows.indexed) {
        expect(start[s]!.top, greaterThanOrEqualTo(lowestTile), reason: '$s under the tiles');
        expect(start[s]!.width, greaterThan(tileWidth * 1.8), reason: '$s spans the grid');
        if (i > 0) expect(start[s]!.top, greaterThan(start[rows[i - 1]]!.top));
      }
      final arrived = <MusicLinkService>{};
      for (final (i, s) in tiles.reversed.indexed) {
        arrived.add(s);
        state.value = stateWith(arrived, link: i >= 2);
        await tester.pump();
        await tester.pump(const Duration(milliseconds: MotionTokens.fillInPlaceMs ~/ 2));
        for (final t in services) {
          expect(box(t), start[t], reason: '$t mid-fade after $s');
        }
        await settle(tester, 10);
        for (final t in services) {
          expect(box(t), start[t], reason: '$t after $s');
        }
      }
    });

    testWidgets('should_shareTheTilesLink_when_itsShareIsTapped', (tester) async {
      sized(tester, _phone);
      final shared = <ShareCandidate>[];
      final repicks = <MusicLinkService>[];
      final session = _session(_yoru, _foundEverywhere());
      await tester.runAsync(() => Future<void>.delayed(Duration.zero));
      await tester.pumpWidget(
        app(
          Scaffold(
            body: ValueListenableBuilder(
              valueListenable: session.state,
              builder: (context, state, _) => ShareStaggerScope(
                enabled: false,
                child: ShareElsewhereContent(
                  state: state,
                  actions: ShareElsewhereActions(onShare: shared.add, onRepick: repicks.add),
                ),
              ),
            ),
          ),
          c: container(),
        ),
      );
      await settle(tester);
      await tester.tap(find.bySemanticsLabel('Share Apple Music link'));
      await settle(tester, 4);
      expect(shared.single.service, _apple);
      expect(shared.single.match, ShareMatch.sameRecording);
      await tester.tap(find.text('2 more'));
      await settle(tester, 4);
      expect(repicks, [_qq]);
    });

    testWidgets('should_offerRetryAndTextOnly_when_servicesFailOrFindNothing', (tester) async {
      sized(tester, _phone);
      final c = container();
      addTearDown(c.dispose);
      final failing = _session(
        _yoru,
        {_apple: const <ShareCandidate>[], _qq: const ShareRateLimitedException(), _netease: const <ShareCandidate>[]},
        aggregate: _CannedAggregate(never: true),
      );
      await raise(tester, failing, c);
      expect(find.text('Busy, try again'), findsOneWidget);
      expect(find.bySemanticsLabel('Retry'), findsOneWidget);
      expect(find.text('No results'), findsWidgets);
    });

    testWidgets('should_sayNothingFound_when_everyServiceIsEmpty', (tester) async {
      sized(tester, _phone);
      final c = container();
      addTearDown(c.dispose);
      final session = ShareElsewhereSession(
        subject: _yoru,
        services: const [_apple, _qq, _netease],
        searcher: _CannedSearcher({_apple: <ShareCandidate>[], _qq: <ShareCandidate>[], _netease: <ShareCandidate>[]}),
        aggregate: null,
        region: 'JP',
      )..start();
      await raise(tester, session, c);
      expect(find.text('No matching songs'), findsOneWidget);
      expect(find.text('Share title and artist only'), findsOneWidget);
      expect(find.text('Tap the song above to search other words'), findsOneWidget);
    });

    testWidgets('should_searchEveryServiceAgain_when_theReferenceIsEdited', (tester) async {
      sized(tester, _phone);
      final c = container();
      addTearDown(c.dispose);
      final searcher = _CannedSearcher(_foundEverywhere());
      final session = ShareElsewhereSession(
        subject: _yoru,
        services: const [_apple, _qq],
        searcher: searcher,
        aggregate: null,
        region: 'JP',
      )..start();
      await raise(tester, session, c);
      await tester.tap(find.text('夜に駆ける').first);
      await settle(tester, 4);
      await tester.enterText(find.byType(TextField), 'Into The Night');
      await tester.testTextInput.receiveAction(TextInputAction.search);
      await settle(tester, 6);
      expect(searcher.calls.where((c) => c.$2 == 'Into The Night').length, 2);
      expect(session.value.queryEdited, isTrue);
    });
  });

  group('re-pick', () {
    testWidgets('should_markTheShownOneAndPickAnother_when_aResultIsTapped', (tester) async {
      sized(tester, _phone);
      final picked = <ShareCandidate>[];
      final session = _session(_yoru, _foundEverywhere());
      await tester.runAsync(() => Future<void>.delayed(Duration.zero));
      await tester.pumpWidget(
        app(
          Scaffold(
            body: RepickContent(
              service: _qq,
              state: session.value,
              onSearch: (_) {},
              onPick: picked.add,
              onRetry: () {},
            ),
          ),
          c: container(),
        ),
      );
      await settle(tester);
      expect(find.text('Pick on QQ Music'), findsOneWidget);
      expect(find.text('Use'), findsNWidgets(2));
      await tester.tap(find.text('Use').first);
      // The next one down (the tile's own is checked); another version ranks last.
      expect(picked.single.url, isNot(session.value.shown(_qq)!.url));
      expect(picked.single.title, '夜に駆ける');
      expect((session.value.slotOf(_qq)!.result as ServiceFound).candidates.last.otherVersion, isTrue);
    });
  });

  testWidgets('should_fadeTheOldResultsAndSpringTheHeight_when_searchedAgain', (tester) async {
    sized(tester, _phone);
    final answers = _foundEverywhere();
    final session = _session(_yoru, answers);
    final c = container();
    addTearDown(c.dispose);
    await tester.pumpWidget(
      app(
        Scaffold(
          body: ValueListenableBuilder(
            valueListenable: session.state,
            builder: (context, state, _) => RepickContent(
              service: _qq,
              state: state,
              onSearch: (_) {},
              onPick: (_) {},
              onRetry: () {},
            ),
          ),
        ),
        c: c,
        reduced: false,
      ),
    );
    await settle(tester);
    expect(find.byType(PickRow), findsNWidgets(3));
    double height() => tester.getSize(find.byType(RepickContent)).height;
    final found = height();
    // The next search finds nothing.
    answers[_qq] = <ShareCandidate>[];
    session.searchService(_qq, 'nothing like it');
    for (var i = 0; i < 4; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(find.byType(PickRow), findsNWidgets(3), reason: 'the old results fade');
    final fade = tester.widget<FadeTransition>(
      find.ancestor(of: find.byType(PickRow).first, matching: find.byType(FadeTransition)).first,
    );
    expect(fade.opacity.value, inExclusiveRange(0.0, 1.0));
    final between = height();
    await settle(tester);
    expect(find.byType(PickRow), findsNothing);
    expect(find.textContaining('No results'), findsOneWidget);
    expect(between, inExclusiveRange(height(), found));
    // Other words: the field empties in one tap.
    await tester.tap(find.byTooltip('Clear search'));
    await settle(tester);
    expect(tester.widget<TextField>(find.byType(TextField)).controller!.text, isEmpty);
    expect(find.byTooltip('Clear search'), findsNothing);
  });

  group('track menu', () {
    testWidgets('should_runShareElsewhere_when_shareIsHeld', (tester) async {
      sized(tester, _phone);
      var held = 0;
      var tapped = 0;
      await tester.pumpWidget(
        app(
          Scaffold(
            body: TrackMenuContent(
              track: Track(id: MediaId.subsonic('t'), title: '夜に駆ける', artist: 'YOASOBI'),
              quick: [
                TrackMenuQuickAction(
                  id: TrackMenuActionId.favorite,
                  label: 'Favorite',
                  icon: Icons.favorite,
                  keepsOpen: true,
                  onTap: () {},
                ),
                TrackMenuQuickAction(
                  id: TrackMenuActionId.share,
                  label: 'Share',
                  icon: Icons.share,
                  keepsOpen: false,
                  onTap: () => tapped++,
                  onLongPress: () => held++,
                  longPressLabel: 'Share from another app',
                ),
              ],
              groups: const [],
              onQuick: (a) => a.onTap(),
              onRow: (r) => r.onTap(),
            ),
          ),
          c: container(),
        ),
      );
      await settle(tester, 4);
      await tester.longPress(find.text('Share'));
      await settle(tester, 4);
      expect((held, tapped), (1, 0));
      await tester.tap(find.text('Share'));
      expect((held, tapped), (1, 1));
    });

    testWidgets('should_buildTheSessionFromTheSwitchesAndFriends_when_opened', (tester) async {
      final store = InMemoryStore()
        ..values[OpenInSettings.disabledServicesKey] = '["Tidal"]'
        ..values[FriendsAppsStore.appsKey] = 'Deezer,NetEaseMusic';
      final c = container(store);
      addTearDown(c.dispose);
      final session = await tester.runAsync(
        () => ShareElsewhere.createSession(c, _yoru.copyWith(sourceService: _apple)),
      );
      session!.close();
      // Friends first; TIDAL off; Apple Music is the song's own service; no Apple Music account, no catalog search.
      expect(session.services, [
        _deezer,
        _netease,
        _spotify,
        _qq,
        MusicLinkService.amazonMusic,
        MusicLinkService.qobuz,
        MusicLinkService.lineMusic,
      ]);
      expect(session.searcher.canSearch(_apple, ShareKind.track), isFalse);
      expect(session.searcher.canSearch(_spotify, ShareKind.track), isFalse);
    });
  });

  group('friends apps', () {
    testWidgets('should_numberThePicksInOrder_when_settingsRowsAreTapped', (tester) async {
      sized(tester, _phone);
      final store = InMemoryStore();
      final c = container(store);
      addTearDown(c.dispose);
      await tester.pumpWidget(app(const MusicLinksScreen(), c: c));
      await settle(tester);
      final deezer = find.byKey(friendAppRowKey(_deezer));
      await tester.dragUntilVisible(deezer, find.byType(Scrollable).first, const Offset(0, -200));
      await settle(tester, 5);
      expect(find.text("Your friends' music apps"), findsOneWidget);
      await tester.tap(deezer);
      await settle(tester, 4);
      await tester.ensureVisible(find.byKey(friendAppRowKey(_qq)));
      await settle(tester, 4);
      await tester.tap(find.byKey(friendAppRowKey(_qq)));
      await settle(tester, 4);
      expect(c.read(friendsAppsProvider).apps, [_deezer, _qq]);
      expect(store.values[FriendsAppsStore.appsKey], 'Deezer,QQMusic');
      expect(find.descendant(of: deezer, matching: find.text('1')), findsOneWidget);
      expect(find.descendant(of: find.byKey(friendAppRowKey(_qq)), matching: find.text('2')), findsOneWidget);
      // The logos (Simple Icons), not the letters, where Yoin has one.
      expect(find.text('D'), findsNothing);
    });

    testWidgets('should_askOnceAfterTheUpdate_andRememberIt_when_doneWithNothingPicked', (tester) async {
      sized(tester, _phone);
      final store = InMemoryStore()..values[KeyValueLandingStore.key] = 'true';
      final c = container(store);
      addTearDown(c.dispose);
      await tester.pumpWidget(
        app(
          const Scaffold(body: Center(child: Text('shell'))),
          c: c,
          navigator: appNavigatorKey,
          landing: true,
        ),
      );
      for (var i = 0; i < 6; i++) {
        await tester.runAsync(() => Future<void>.delayed(Duration.zero));
        await tester.pump();
      }
      await settle(tester);
      expect(find.text('Magic links & sharing'), findsOneWidget);
      expect(find.text('New'), findsOneWidget);
      expect(find.text('What do your friends listen on?'), findsOneWidget);
      // No Skip beside it: Done with nothing picked leaves the picks empty, as back does.
      expect(find.text('Skip'), findsNothing);
      await tester.tap(find.text('Done'));
      await settle(tester);
      expect(store.values[FriendsAppsStore.promptSeenKey], 'true');
      expect(find.text('What do your friends listen on?'), findsNothing);
      expect(find.text('shell'), findsOneWidget);
    });

    testWidgets('should_saveThePicks_when_doneOnTheWhatsNewPage', (tester) async {
      sized(tester, _phone);
      List<MusicLinkService>? saved;
      await tester.pumpWidget(
        app(
          FriendsAppsPromptPage(initial: const [], onDone: (p) => saved = p, onSkip: () {}, animate: false),
          c: container(),
        ),
      );
      await settle(tester);
      await tester.ensureVisible(find.byKey(const ValueKey('friend-chip-AppleMusic')));
      await tester.tap(find.byKey(const ValueKey('friend-chip-AppleMusic')));
      await settle(tester, 4);
      await tester.ensureVisible(find.byKey(const ValueKey('friend-chip-LineMusic')));
      await tester.tap(find.byKey(const ValueKey('friend-chip-LineMusic')));
      await settle(tester, 4);
      await tester.tap(find.text('Done'));
      expect(saved, [_apple, MusicLinkService.lineMusic]);
    });

    for (final (size, name) in const [(_phone, 'phone'), (_tablet, 'tablet'), (Size(1440, 900), 'desktop')]) {
      testWidgets('should_scrollOnUnderThePillToTheWindowsEdge_when_theWhatsNewPageOutgrowsIt_$name', (tester) async {
        sized(tester, size);
        tester.view.padding = const FakeViewPadding(bottom: 28);
        addTearDown(tester.view.resetPadding);
        await tester.pumpWidget(
          app(
            FriendsAppsPromptPage(initial: const [], onDone: (_) {}, onSkip: () {}, animate: false),
            c: container(),
          ),
        );
        await settle(tester);
        final done = tester.getRect(find.widgetWithText(FilledButton, 'Done'));
        // Nothing cuts the content above the pill: the list runs on to the window's own edge, clear of a bar.
        expect(tester.getRect(find.byType(SingleChildScrollView)).bottom, size.height);
        expect(done.bottom, lessThan(size.height - 28));
        // Under the pill the sections break into the bar's halftone.
        final field = SeamFieldScope.maybeOf(tester.element(find.byType(HoldShareIllustration)))!;
        expect(field.active, isTrue);
        expect(field.bar!.bounds.contains(done.center), isTrue);
        // Its end scrolls clear of the pill.
        await tester.drag(find.byType(SingleChildScrollView), const Offset(0, -2000));
        await settle(tester);
        final last = tester.getRect(find.byType(FriendsAppsChips));
        expect(last.bottom, lessThan(field.bar!.bounds.top));
      });
    }

    test('should_neverAskAgain_when_theLandingAnsweredIt', () {
      const asked = FriendsAppsState(promptSeen: true, loaded: true);
      expect(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: asked), isFalse);
    });
  });

  // ── Renders ───────────────────────────────────────────────────────────
  if (_dir.isEmpty) return;

  group('renders', () {
    for (final v in variants) {
      testWidgets('should_render_${suffix(v)}', (tester) async {
        sized(tester, v.size);
        final s = suffix(v);
        final store = InMemoryStore();
        final c = container(store);
        addTearDown(c.dispose);

        // The panel searching: Apple Music and QQ Music still out, song.link not read yet.
        await raise(
          tester,
          _session(_yoru, {_apple: null, _qq: null, _netease: _foundEverywhere()[_netease], _deezer: null}),
          c,
          brightness: v.brightness,
          lang: v.lang,
        );
        await capture(tester, 'panel-searching-$s');

        // The first frame: nothing has answered, and the services Yoin can't search already sit at the bottom (YOI-99).
        await raise(
          tester,
          _session(
            _yoru,
            {for (final k in _foundEverywhere().keys) k: null},
            friends: [_qq, _netease],
            aggregate: _CannedAggregate(never: true),
          ),
          c,
          brightness: v.brightness,
          lang: v.lang,
        );
        await capture(tester, 'panel-0ms-$s');
        await tester.drag(find.byType(ListView).last, const Offset(0, -1200));
        await settle(tester, 10);
        await capture(tester, 'panel-0ms-bottom-$s');

        // Found everywhere, friends first.
        final found = await raise(
          tester,
          _session(_yoru, _foundEverywhere(), friends: [_qq, _netease]),
          c,
          brightness: v.brightness,
          lang: v.lang,
        );
        await capture(tester, 'panel-found-$s');
        await tester.drag(find.byType(ListView).last, const Offset(0, -1200));
        await settle(tester, 10);
        await capture(tester, 'panel-found-bottom-$s');

        // A tile's 搜索: the re-pick sheet.
        await tester.drag(find.byType(ListView).last, const Offset(0, 1200));
        await settle(tester, 10);
        final state = found.value;
        await tester.pumpWidget(
          app(
            Builder(
              builder: (context) => ColoredBox(
                color: Theme.of(context).colorScheme.surfaceContainerLow,
                child: Align(
                  alignment: Alignment.bottomCenter,
                  child: Material(
                    color: Theme.of(context).colorScheme.surfaceContainerLow,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const ShareSheetHandle(),
                        RepickContent(
                          service: _qq,
                          state: state,
                          onSearch: (_) {},
                          onPick: (_) {},
                          onRetry: () {},
                          bottomPadding: 16,
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
            c: c,
            brightness: v.brightness,
            lang: v.lang,
          ),
        );
        await settle(tester);
        await capture(tester, 'repick-$s');

        // Failed, empty, rate-limited.
        await raise(
          tester,
          _session(
            _yoru,
            {
              _apple: const ShareHttpExceptionForRender(),
              _qq: const ShareRateLimitedException(),
              _netease: const <ShareCandidate>[],
              _deezer: [_c(_deezer, '夜に駆ける', isrc: 'JPP301900716')],
            },
            aggregate: _CannedAggregate(never: true),
          ),
          c,
          brightness: v.brightness,
          lang: v.lang,
        );
        await capture(tester, 'panel-failed-$s');

        // Nothing found.
        await raise(
          tester,
          ShareElsewhereSession(
            subject: _yoru,
            services: const [_apple, _qq, _netease, _deezer],
            searcher: _CannedSearcher({
              _apple: <ShareCandidate>[],
              _qq: <ShareCandidate>[],
              _netease: <ShareCandidate>[],
              _deezer: <ShareCandidate>[],
            }),
            aggregate: null,
            region: 'JP',
          )..start(),
          c,
          brightness: v.brightness,
          lang: v.lang,
        );
        await capture(tester, 'panel-nothing-$s');

        // An album.
        await raise(
          tester,
          _session(_theBook, {
            _apple: [_c(_apple, 'THE BOOK', kind: ShareKind.album, year: 2021, tracks: 9, cover: 3)],
            _qq: [
              _c(_qq, 'THE BOOK', kind: ShareKind.album, year: 2021, tracks: 9, cover: 3),
              _c(_qq, 'THE BOOK 2', kind: ShareKind.album, year: 2021, tracks: 10, cover: 4),
            ],
            _netease: [_c(_netease, 'THE BOOK', kind: ShareKind.album, tracks: 9, cover: 3)],
            _deezer: [_c(_deezer, 'THE BOOK (Live)', kind: ShareKind.album, tracks: 11, cover: 5)],
          }),
          c,
          brightness: v.brightness,
          lang: v.lang,
        );
        await capture(tester, 'panel-album-$s');

        // Settings › Smart assist › Magic links & sharing: the logos, the friends' apps picked.
        await c.read(friendsAppsProvider.notifier).setFriendsApps([_qq, _netease]);
        await tester.pumpWidget(app(const MusicLinksScreen(), c: c, brightness: v.brightness, lang: v.lang));
        await settle(tester);
        await capture(tester, 'settings-services-$s');
        await tester.dragUntilVisible(
          find.text(v.lang == 'zh' ? '朋友常用的音乐 App' : "Your friends' music apps"),
          find.byType(Scrollable).first,
          const Offset(0, -300),
        );
        await tester.drag(find.byType(Scrollable).first, const Offset(0, -260));
        await settle(tester, 10);
        await capture(tester, 'settings-friends-$s');

        // The one-time What's new page.
        await tester.pumpWidget(
          app(
            FriendsAppsPromptPage(initial: const [_qq], onDone: (_) {}, onSkip: () {}, animate: false),
            c: c,
            brightness: v.brightness,
            lang: v.lang,
          ),
        );
        await settle(tester);
        await capture(tester, 'whats-new-$s');
        await tester.drag(find.byType(Scrollable).first, const Offset(0, -900));
        await settle(tester, 10);
        await capture(tester, 'whats-new-bottom-$s');

        // The landing's friends step.
        final landing = InMemoryStore();
        final lc = container(landing);
        addTearDown(lc.dispose);
        await tester.pumpWidget(
          app(
            const Scaffold(body: SizedBox.expand()),
            c: lc,
            navigator: appNavigatorKey,
            brightness: v.brightness,
            lang: v.lang,
            landing: true,
          ),
        );
        for (var i = 0; i < 6; i++) {
          await tester.runAsync(() => Future<void>.delayed(Duration.zero));
          await tester.pump();
        }
        await settle(tester);
        lc
            .read(landingViewModelProvider(const LandingSession(LandingMode.firstRun, 1)).notifier)
            .goTo(LandingStep.friends);
        await settle(tester, 40);
        await capture(tester, 'landing-friends-$s');
        await tester.pumpWidget(const SizedBox());
        await settle(tester, 4);

        // The Magic sharing tip, at its steps.
        await tester.pumpWidget(
          app(
            const Scaffold(
              body: Center(child: TipIllustration(tip: HomeBubbleTip.magicSharing, playing: true)),
            ),
            c: c,
            brightness: v.brightness,
            lang: v.lang,
            reduced: false,
          ),
        );
        var at = 0;
        for (final (i, ms) in [4200, 6000, 8200, 11400, 17200, 20800, 25600].indexed) {
          while (at < ms) {
            await tester.pump(const Duration(milliseconds: 50));
            at += 50;
          }
          await capture(tester, 'tip-${i + 1}-$s');
        }
        await tester.pumpWidget(const SizedBox());
        await settle(tester, 10);
      });
    }
  });
}

/// A search that failed outright (a transport error), for the render.
final class ShareHttpExceptionForRender implements Exception {
  const ShareHttpExceptionForRender();
}
