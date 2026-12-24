import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/neodb/elsewhere_links_resolver.dart';
import 'package:yoin/data/neodb/neodb_api.dart';
import 'package:yoin/data/neodb/neodb_config.dart';
import 'package:yoin/data/neodb/neodb_voices.dart';
import 'package:yoin/data/neodb/neodb_voices_service.dart';
import 'package:yoin/neodb/neodb_providers.dart';
import 'package:yoin/neodb/neodb_voices_screen.dart';
import 'package:yoin/neodb/neodb_voices_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/ui/component/expressive/expressive_split_button.dart';
import 'package:yoin/ui/component/expressive/expressive_surface_button.dart';

const _album = NeoDbAlbumVoices(
  itemUuid: 'u1',
  itemUrl: 'https://neodb.social/album/u1',
  title: 'Blue',
  rating: 8.6,
  ratingCount: 120,
  distribution: [2, 3, 10, 35, 50],
  doubanUrl: 'https://music.douban.com/subject/1/',
);

NeoDbVoice _voice(String id, {String text = 'Short words.', bool folded = false, String? title}) => NeoDbVoice(
  id: id,
  author: 'Listener $id',
  handle: 'l$id@neodb.social',
  text: text,
  rating: 8,
  folded: folded,
  reviewTitle: title,
  url: 'https://neodb.social/p/$id',
);

class _FakeVoices extends NeoDbVoicesService {
  _FakeVoices()
    : super(
        api: NeoDbApi(MockClient((_) async => http.Response('', 500))),
        config: NeoDbConfigStore(InMemoryStore(), null),
        client: MockClient((_) async => http.Response('', 500)),
      );

  NeoDbAlbumVoices? album = _album;
  bool failFind = false;
  bool failPage = false;
  final pages = <int, NeoDbVoicePage>{};
  final asked = <int>[];
  List<NeoDbReferenceScore> references = const [];

  @override
  Future<NeoDbAlbumVoices?> findAlbum(String albumName, String? artist) async {
    if (failFind) throw Exception('offline');
    return album;
  }

  @override
  Future<NeoDbVoicePage> voices(String itemUuid, int page) async {
    asked.add(page);
    if (failPage && page > 1) throw Exception('offline');
    return pages[page] ?? NeoDbVoicePage(voices: const [], page: page, pages: page, count: 0);
  }

  @override
  Future<String> searchUrl(String albumName, String? artist) async => 'https://neodb.social/search?q=$albumName';

  @override
  Future<List<NeoDbReferenceScore>> referenceScores(NeoDbAlbumVoices album) async => references;
}

const _query = (albumName: 'Blue', artistName: 'Joni Mitchell');

void main() {
  late _FakeVoices fake;

  setUp(() => fake = _FakeVoices());

  ProviderContainer container() {
    final c = ProviderContainer(overrides: [neoDbVoicesServiceProvider.overrideWithValue(fake)]);
    addTearDown(c.dispose);
    return c;
  }

  Future<NeoDbVoicesUiState> settle(ProviderContainer c) async {
    for (var i = 0; i < 20; i++) {
      await Future<void>.delayed(Duration.zero);
    }
    return c.read(neoDbVoicesViewModelProvider(_query));
  }

  test('should_showContentWithReferences_when_albumFound', () async {
    fake.pages[1] = NeoDbVoicePage(voices: [_voice('1'), _voice('2')], page: 1, pages: 2, count: 30);
    fake.references = const [NeoDbReferenceScore(source: 'Discogs', value: 4.31, scale: 5, url: 'https://d')];
    final c = container();
    final sub = c.listen(neoDbVoicesViewModelProvider(_query), (_, _) {});
    addTearDown(sub.close);

    final state = await settle(c) as NeoDbVoicesContent;

    expect(state.voices.map((v) => v.id), ['1', '2']);
    expect(state.count, 30);
    expect(state.endReached, isFalse);
    expect(state.references.single.source, 'Discogs');
  });

  test('should_appendNextPageWithoutRepeats_when_loadMore', () async {
    fake.pages[1] = NeoDbVoicePage(voices: [_voice('1'), _voice('2')], page: 1, pages: 2, count: 3);
    fake.pages[2] = NeoDbVoicePage(voices: [_voice('2'), _voice('3')], page: 2, pages: 2, count: 3);
    final c = container();
    final sub = c.listen(neoDbVoicesViewModelProvider(_query), (_, _) {});
    addTearDown(sub.close);
    await settle(c);

    await c.read(neoDbVoicesViewModelProvider(_query).notifier).loadMore();
    final state = c.read(neoDbVoicesViewModelProvider(_query)) as NeoDbVoicesContent;

    expect(state.voices.map((v) => v.id), ['1', '2', '3']);
    expect(state.endReached, isTrue);
    // At the end, no more pages are asked for.
    await c.read(neoDbVoicesViewModelProvider(_query).notifier).loadMore();
    expect(fake.asked, [1, 2]);
  });

  test('should_endInRetry_when_nextPageFails', () async {
    fake.failPage = true;
    fake.pages[1] = NeoDbVoicePage(voices: [_voice('1')], page: 1, pages: 3, count: 50);
    final c = container();
    final sub = c.listen(neoDbVoicesViewModelProvider(_query), (_, _) {});
    addTearDown(sub.close);
    await settle(c);

    await c.read(neoDbVoicesViewModelProvider(_query).notifier).loadMore();

    final state = c.read(neoDbVoicesViewModelProvider(_query)) as NeoDbVoicesContent;
    expect(state.moreFailed, isTrue);
    expect(state.loadingMore, isFalse);
    expect(state.voices, hasLength(1));
  });

  test('should_offerSearch_when_neoDbHasNoSuchAlbum', () async {
    fake.album = null;
    final c = container();
    final sub = c.listen(neoDbVoicesViewModelProvider(_query), (_, _) {});
    addTearDown(sub.close);
    final state = await settle(c);
    expect(state, isA<NeoDbVoicesNotFound>());
    expect((state as NeoDbVoicesNotFound).searchUrl, contains('Blue'));
  });

  test('should_fail_when_neoDbUnreachable', () async {
    fake.failFind = true;
    final c = container();
    final sub = c.listen(neoDbVoicesViewModelProvider(_query), (_, _) {});
    addTearDown(sub.close);
    expect(await settle(c), isA<NeoDbVoicesFailed>());
  });

  group('page', () {
    Future<List<String>> pump(
      WidgetTester tester,
      NeoDbVoicesUiState state, {
      ElsewhereLinks elsewhere = ElsewhereLinks.none,
      Locale? locale,
      ElsewhereSite leadSite = ElsewhereSite.lead,
      ValueChanged<ElsewhereSite>? onLeadSiteChanged,
    }) async {
      final opened = <String>[];
      await tester.pumpWidget(
        MaterialApp(
          locale: locale,
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: NeoDbVoicesView(
            state: state,
            albumName: 'Blue',
            artistName: 'Joni Mitchell',
            onRetry: () {},
            onLoadMore: () {},
            onOpenUrl: opened.add,
            elsewhere: elsewhere,
            leadSite: leadSite,
            onLeadSiteChanged: onLeadSiteChanged,
          ),
        ),
      );
      await tester.pumpAndSettle();
      return opened;
    }

    final lead = find.byKey(const ValueKey('elsewhere-lead'));
    Finder more() => find.bySemanticsLabel('More sites');

    /// Opens the split button's ▾ and picks [name].
    Future<void> pickSite(WidgetTester tester, String name) async {
      await tester.tap(more());
      await tester.pumpAndSettle();
      await tester.tap(find.text(name).last);
      await tester.pumpAndSettle();
    }

    testWidgets('should_showSpreadVoicesAndWaysOut_when_content', (tester) async {
      final opened = await pump(
        tester,
        NeoDbVoicesContent(
          album: _album,
          voices: [
            _voice('1'),
            _voice('2', title: 'A long review', text: 'Its opening.'),
          ],
          count: 2,
          endReached: true,
        ),
      );
      expect(find.text('What others say on NeoDB'), findsOneWidget);
      expect(find.text('8.6'), findsOneWidget);
      expect(find.text('120 ratings'), findsOneWidget);
      expect(find.text('50%'), findsOneWidget);
      expect(find.text('A long review'), findsOneWidget);
      expect(find.text('2 comments in all'), findsOneWidget);

      // Douban and the 在别处看看 line are gone: NeoDB's button, then the one split button.
      expect(find.text('Douban'), findsNothing);
      expect(find.textContaining('Look elsewhere'), findsNothing);
      await tester.tap(find.text('View on NeoDB'));
      await tester.tap(lead);
      await tester.tap(find.text('Short words.'));
      expect(opened, [
        'https://neodb.social/album/u1',
        'https://rateyourmusic.com/search?searchtype=l&searchterm=Blue+Joni+Mitchell',
        'https://neodb.social/p/1',
      ]);
    });

    /// The rects of the site's pill and the ▾ circle.
    (Rect, Rect) splitParts(WidgetTester tester) => (
      tester.getRect(find.ancestor(of: lead, matching: find.byType(ExpressiveSurfaceButton))),
      tester.getRect(find.ancestor(of: find.byType(ExpandChevron), matching: find.byType(ExpressiveSurfaceButton))),
    );

    testWidgets('should_growTheColumnsOnce_when_scrolledAwayAndBack', (tester) async {
      await pump(
        tester,
        NeoDbVoicesContent(
          album: _album,
          voices: [for (var i = 0; i < 40; i++) _voice('$i', title: 'Review $i', text: 'Long words. ' * 40)],
          count: 40,
          endReached: true,
        ),
      );
      final tallest = find.descendant(
        of: find.ancestor(of: find.text('50%'), matching: find.byType(Column)).first,
        matching: find.byType(DecoratedBox),
      );
      final grown = tester.getSize(tallest.first).height;
      final list = tester.state<ScrollableState>(find.byType(Scrollable).first).position;
      list.jumpTo(4000);
      await tester.pumpAndSettle();
      expect(find.text('50%'), findsNothing, reason: 'built again on the way back');
      list.jumpTo(0);
      await tester.pump();
      expect(tester.getSize(tallest.first).height, closeTo(grown, 0.1));
      await tester.pump(const Duration(milliseconds: 32));
      expect(tester.getSize(tallest.first).height, closeTo(grown, 0.1));
    });

    testWidgets('should_fadeALaterPageInOnce_when_scrolledAwayAndBack', (tester) async {
      NeoDbVoicesContent content(int n) => NeoDbVoicesContent(
        album: _album,
        voices: [for (var i = 0; i < n; i++) _voice('$i', title: 'Review $i', text: 'Long words. ' * 40)],
        count: 40,
        endReached: true,
      );
      tester.view.physicalSize = const Size(800, 1600);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      await pump(tester, content(1));
      await pump(tester, content(40));
      final list = tester.state<ScrollableState>(find.byType(Scrollable).first).position;
      expect(find.text('Review 1'), findsOneWidget);
      list.jumpTo(6000);
      await tester.pumpAndSettle();
      expect(find.text('Review 1'), findsNothing);
      list.jumpTo(0);
      await tester.pump();
      final fades = tester.widgetList<FadeTransition>(
        find.ancestor(of: find.text('Review 1'), matching: find.byType(FadeTransition)),
      );
      expect(fades.every((f) => f.opacity.value == 1), isTrue);
    });

    testWidgets('should_sitSideBySideInTheMiddle_when_neoDbHasTheAlbum', (tester) async {
      await pump(tester, NeoDbVoicesContent(album: _album, voices: [_voice('1')], count: 1, endReached: true));
      final pageWidth = tester.getSize(find.byType(NeoDbVoicesView)).width;
      final neoDb = tester.getRect(find.widgetWithText(FilledButton, 'View on NeoDB'));
      final (site, chevron) = splitParts(tester);
      // One row (51's sketch): NeoDB's pill, 8, the site's pill, 4, the ▾ circle; all 40 tall on one centre line.
      for (final r in [neoDb, site, chevron]) {
        expect(r.height, 40);
        expect(r.center.dy, closeTo(neoDb.center.dy, 0.5));
        // Each as wide as its content.
        expect(r.width, lessThan(pageWidth / 2));
      }
      expect(chevron.width, chevron.height, reason: 'the ▾ is a circle');
      expect(site.left - neoDb.right, closeTo(8, 0.5));
      expect(chevron.left - site.right, closeTo(4, 0.5));
      // The row centred.
      expect(neoDb.left, closeTo(pageWidth - chevron.right, 0.5));
    });

    testWidgets('should_pointTheChevronUp_when_theMenuIsClosed', (tester) async {
      await pump(tester, const NeoDbVoicesFailed());
      // The menu opens upward from the page's foot.
      expect(tester.widget<ExpandChevron>(find.byType(ExpandChevron)).expanded, isTrue);
      await tester.tap(more());
      await tester.pumpAndSettle();
      expect(tester.widget<ExpandChevron>(find.byType(ExpandChevron)).expanded, isFalse);
    });

    testWidgets('should_centreTheSplitButtonAlone_when_neoDbHasNoItem', (tester) async {
      await pump(tester, const NeoDbVoicesNotFound('https://neodb.social/search?q=Blue'));
      final pageWidth = tester.getSize(find.byType(NeoDbVoicesView)).width;
      expect(find.widgetWithText(FilledButton, 'View on NeoDB'), findsNothing);
      final (site, chevron) = splitParts(tester);
      expect(site.height, 40);
      expect(chevron.width, chevron.height);
      expect(chevron.right - site.left, lessThan(pageWidth / 2));
      expect(site.left, closeTo(pageWidth - chevron.right, 0.5));
    });

    testWidgets('should_unfoldNotOpen_when_foldedVoiceTapped', (tester) async {
      final opened = await pump(
        tester,
        NeoDbVoicesContent(
          album: _album,
          voices: [_voice('9', text: 'Hidden words', folded: true)],
          count: 1,
        ),
      );
      expect(find.text('Hidden words'), findsNothing);
      await tester.tap(find.text('Folded by the writer. Tap to read'));
      await tester.pumpAndSettle();
      expect(find.text('Hidden words'), findsOneWidget);
      expect(opened, isEmpty);
    });

    testWidgets('should_setTheInstanceApartByTone_when_theWriterIsElsewhere', (tester) async {
      const away = NeoDbVoice(
        id: 'm',
        author: 'Bob',
        handle: 'bob@mastodon.social',
        text: 'Elsewhere.',
        url: 'https://mastodon.social/p/m',
      );
      await pump(tester, NeoDbVoicesContent(album: _album, voices: [_voice('1'), away], count: 2, endReached: true));
      final colors = Theme.of(tester.element(find.text('Bob'))).colorScheme;
      // The name stronger, the instance quieter beside it: no dot between them.
      expect(tester.widget<Text>(find.text('Bob')).style?.color, colors.onSurface);
      expect(tester.widget<Text>(find.text('mastodon.social')).style?.color, colors.onSurfaceVariant);
      final byline = find.ancestor(of: find.text('Bob'), matching: find.byType(Row)).last;
      expect(find.descendant(of: byline, matching: find.textContaining('·')), findsNothing);
      // The page's own instance isn't named.
      expect(find.text('Listener 1'), findsOneWidget);
      expect(find.text('neodb.social'), findsNothing);
    });

    testWidgets('should_giveTheInstanceTheRestOfTheLine_when_theNameIsShort', (tester) async {
      // A long instance after a short name: the name keeps its width, the instance takes all that
      // is left (not half the line) and sits 6dp after the name.
      const host = 'listening-room.example.social';
      const away = NeoDbVoice(
        id: 'm',
        author: 'Bo',
        handle: 'bo@$host',
        text: 'Elsewhere, and long enough to take the whole width of the page on its own line.',
        url: 'https://example.social/p/m',
      );
      await pump(tester, NeoDbVoicesContent(album: _album, voices: [away], count: 1, endReached: true));
      final name = tester.getRect(find.text('Bo'));
      final instance = tester.getRect(find.text(host));
      expect(instance.left - name.right, closeTo(6, 0.01));
      final line = tester.getRect(find.ancestor(of: find.text(host), matching: find.byType(Row)).first);
      final paragraph = tester.renderObject<RenderParagraph>(
        find.descendant(of: find.text(host), matching: find.byType(RichText)),
      );
      expect(paragraph.didExceedMaxLines, isFalse, reason: 'the whole instance fits in what the name leaves');
      expect(instance.width, greaterThan(line.width / 2), reason: 'more than half the line, so not split evenly');
    });

    testWidgets('should_showEmptyLine_when_noOneWrote', (tester) async {
      await pump(tester, const NeoDbVoicesContent(album: _album, voices: [], count: 0, endReached: true));
      expect(find.text('No one on NeoDB has written about this album yet.'), findsOneWidget);
    });

    testWidgets('should_leadWithRym_when_nothingWasPicked', (tester) async {
      final opened = await pump(tester, const NeoDbVoicesNotFound('https://neodb.social/search?q=Blue'));
      expect(tester.widget<Text>(lead).data, 'RYM');
      expect(find.text('AOTY'), findsNothing, reason: 'the other sites wait in the menu');
      await tester.tap(lead);
      expect(opened, ['https://rateyourmusic.com/search?searchtype=l&searchterm=Blue+Joni+Mitchell']);
    });

    testWidgets('should_listEverySiteWithTheLeadChecked_when_theMenuOpens', (tester) async {
      await pump(tester, const NeoDbVoicesFailed(), leadSite: ElsewhereSite.allMusic);
      await tester.tap(more());
      await tester.pumpAndSettle();
      for (final name in ['RYM', 'AOTY', 'Discogs', 'Wikipedia']) {
        expect(find.text(name), findsOneWidget);
      }
      // AllMusic is both the lead's label and a menu row.
      expect(find.text('AllMusic'), findsNWidgets(2));
      final top = <String, double>{
        for (final name in ['RYM', 'AOTY', 'Discogs', 'Wikipedia']) name: tester.getRect(find.text(name)).top,
      };
      expect(
        top['RYM']! < top['AOTY']! && top['AOTY']! < top['Discogs']! && top['Discogs']! < top['Wikipedia']!,
        isTrue,
      );
    });

    testWidgets('should_openAndLeadWithIt_when_aSiteIsPicked', (tester) async {
      final picked = <ElsewhereSite>[];
      var site = ElsewhereSite.lead;
      final opened = <String>[];
      await tester.pumpWidget(
        MaterialApp(
          home: StatefulBuilder(
            builder: (context, setState) => NeoDbVoicesView(
              state: const NeoDbVoicesNotFound('https://neodb.social/search?q=Blue'),
              albumName: 'Blue',
              artistName: 'Joni Mitchell',
              onRetry: () {},
              onLoadMore: () {},
              onOpenUrl: opened.add,
              leadSite: site,
              onLeadSiteChanged: (s) {
                picked.add(s);
                setState(() => site = s);
              },
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      await pickSite(tester, 'Discogs');
      expect(picked, [ElsewhereSite.discogs]);
      expect(tester.widget<Text>(lead).data, 'Discogs');
      await tester.tap(lead);
      expect(opened, [
        'https://www.discogs.com/search/?q=Blue+Joni+Mitchell&type=master',
        'https://www.discogs.com/search/?q=Blue+Joni+Mitchell&type=master',
      ]);
    });

    testWidgets('should_openTheAlbumsPages_when_theyAreFound', (tester) async {
      final content = NeoDbVoicesContent(album: _album, voices: [_voice('1')], count: 1, endReached: true);
      final opened = await pump(
        tester,
        content,
        locale: const Locale('zh'),
        elsewhere: const ElsewhereLinks(
          rym: 'https://rateyourmusic.com/release/album/joni-mitchell/blue/',
          discogs: 'https://www.discogs.com/master/1',
          wikipedia: {'zh': 'https://zh.wikipedia.org/wiki/Blue', 'en': 'https://en.wikipedia.org/wiki/Blue'},
        ),
      );
      expect(find.text('在别处看看'), findsNothing);
      await tester.tap(lead);
      for (final name in ['AOTY', 'Discogs', 'AllMusic', 'Wikipedia']) {
        await tester.tap(find.bySemanticsLabel('更多网站'));
        await tester.pumpAndSettle();
        await tester.tap(find.text(name).last);
        await tester.pumpAndSettle();
      }
      expect(opened, [
        'https://rateyourmusic.com/release/album/joni-mitchell/blue/',
        'https://www.albumoftheyear.org/search/albums/?q=Blue+Joni+Mitchell',
        'https://www.discogs.com/master/1',
        'https://www.allmusic.com/search/albums/Blue%20Joni%20Mitchell',
        'https://zh.wikipedia.org/wiki/Blue',
      ]);
    });

    testWidgets('should_offerRetry_when_failed', (tester) async {
      await pump(tester, const NeoDbVoicesFailed());
      expect(find.text("Couldn't reach NeoDB."), findsOneWidget);
      expect(find.text('Retry'), findsOneWidget);
      // No item yet: NeoDB's own button stays folded; the split button is there.
      expect(find.text('View on NeoDB'), findsNothing);
      expect(tester.widget<Text>(lead).data, 'RYM');
    });
  });

  testWidgets('should_openPageOverEverything_when_voicesOpened', (tester) async {
    fake.pages[1] = NeoDbVoicePage(voices: [_voice('1')], page: 1, pages: 1, count: 1);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          neoDbVoicesServiceProvider.overrideWithValue(fake),
          elsewhereLinksResolverProvider.overrideWithValue(
            ElsewhereLinksResolver(client: MockClient((_) async => http.Response('', 503))),
          ),
          keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        ],
        child: MaterialApp(
          home: Builder(
            builder: (context) => TextButton(
              onPressed: () => openNeoDbVoices(context, albumName: 'Blue', artistName: 'Joni Mitchell'),
              child: const Text('open'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    expect(find.text('Short words.'), findsOneWidget);
    // The explicit back pops the page.
    await tester.tap(find.byTooltip('Back'));
    await tester.pumpAndSettle();
    expect(find.byType(NeoDbVoicesScreen), findsNothing);
  });

  group('lead site', () {
    Future<ElsewhereSite> settled(ProviderContainer c) async {
      c.read(neoDbElsewhereSiteProvider);
      await Future<void>.delayed(Duration.zero);
      return c.read(neoDbElsewhereSiteProvider);
    }

    test('should_leadWithRym_when_nothingIsStored', () async {
      final c = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(InMemoryStore())]);
      addTearDown(c.dispose);
      expect(await settled(c), ElsewhereSite.rym);
    });

    test('should_keepThePick_when_theAppStartsAgain', () async {
      final store = InMemoryStore();
      final first = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(store)]);
      await settled(first);
      first.read(neoDbElsewhereSiteProvider.notifier).pick(ElsewhereSite.discogs);
      await Future<void>.delayed(Duration.zero);
      first.dispose();
      expect(store.values[neoDbElsewhereSiteKey], 'discogs');

      final next = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(store)]);
      addTearDown(next.dispose);
      expect(await settled(next), ElsewhereSite.discogs);
    });

    test('should_leadWithRym_when_theStoredSiteIsUnknown', () async {
      final store = InMemoryStore()..values[neoDbElsewhereSiteKey] = 'douban';
      final c = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(store)]);
      addTearDown(c.dispose);
      expect(await settled(c), ElsewhereSite.rym);
    });
  });
}
