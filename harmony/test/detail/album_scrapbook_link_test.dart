import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin_symbols/yoin_symbols.dart';
import 'package:yoin/data/albumabout/album_about_models.dart';
import 'package:yoin/data/albumlink/album_links.dart';
import 'package:yoin/data/memory/album_memory_candidate.dart';
import 'package:yoin/data/memory/memory_ledger.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/detail/album_link_widgets.dart';
import 'package:yoin/detail/album_scrapbook.dart';
import 'package:yoin/detail/album_scrapbook_page.dart' show ScrapbookColors;
import 'package:yoin/detail/detail_strings.dart';

MediaId _sp(String id) => MediaId('spotify', id);

Track _track(String id, String title, {int? number, int? disc}) =>
    Track(id: _sp(id), title: title, artist: 'Taylor Swift', trackNumber: number, discNumber: disc);

Album _album(String id, String name, List<Track> tracks) =>
    Album(id: _sp(id), name: name, artist: 'Taylor Swift', tracks: tracks);

void main() {
  group('mergeLinkedScrapbookData & mapLinkedTracks', () {
    test('maps tracks by title, merges notes/plays, and keeps own ratings/review/title winning', () {
      final current = _album('a1', 'Lover', [
        _track('t1', 'Cruel Summer', number: 1),
        _track('t2', 'Lover', number: 2),
        _track('t3', 'Paper Rings', number: 3),
      ]);
      final other = _album('a2', 'Lover (Deluxe)', [
        _track('o1', 'Lover', number: 1),
        _track('o2', 'Cruel Summer', number: 2),
        _track('o3', 'Bonus Track 1', number: 3),
        _track('o4', 'Bonus Track 2', number: 4),
      ]);

      final trackMap = mapLinkedTracks(current.tracks, other.tracks);
      expect(trackMap, {_sp('o1'): _sp('t2'), _sp('o2'): _sp('t1')});

      final own = AlbumScrapbookData(
        review: 'Own review',
        reviewAt: 1000,
        ratings: {_sp('t1'): 9.5},
        notes: {
          _sp('t1'): [
            SongNote(
              id: 'n1',
              trackId: _sp('t1'),
              title: 'Cruel Summer',
              content: 'Own note',
              createdAt: 100,
              updatedAt: 100,
            ),
          ],
        },
        trackPlays: {_sp('t1'): 4},
        plays: AlbumPlays(
          albumId: _sp('a1'),
          albumName: 'Lover',
          artistName: 'Taylor Swift',
          playCount: 4,
          firstPlayedAt: 200,
          lastPlayedAt: 500,
        ),
        title: 'Own title',
        albumNotes: [
          AlbumNote(
            id: 'an1',
            albumId: _sp('a1'),
            albumName: 'Lover',
            artist: 'Taylor Swift',
            content: 'Own sticky',
            createdAt: 300,
            updatedAt: 300,
          ),
        ],
      );

      final linked = AlbumScrapbookData(
        review: 'Other review',
        reviewAt: 900,
        ratings: {_sp('o2'): 7.0, _sp('o1'): 8.5, _sp('o3'): 6.0},
        notes: {
          _sp('o2'): [
            SongNote(
              id: 'n2',
              trackId: _sp('o2'),
              title: 'Cruel Summer',
              content: 'Other copy note',
              createdAt: 50,
              updatedAt: 50,
            ),
          ],
        },
        trackPlays: {_sp('o2'): 3, _sp('o1'): 2},
        plays: AlbumPlays(
          albumId: _sp('a2'),
          albumName: 'Lover (Deluxe)',
          artistName: 'Taylor Swift',
          playCount: 5,
          firstPlayedAt: 100,
          lastPlayedAt: 900,
        ),
        title: 'Other title',
        aiTitle: 'AI title from linked',
        albumNotes: [
          AlbumNote(
            id: 'an2',
            albumId: _sp('a2'),
            albumName: 'Lover (Deluxe)',
            artist: 'Taylor Swift',
            content: 'Linked sticky',
            createdAt: 150,
            updatedAt: 150,
          ),
        ],
        albumAbout: const AlbumAboutContent(blurb: 'Linked blurb', generated: true),
      );

      final merged = mergeLinkedScrapbookData(own, [
        LinkedAlbumScrapbook(albumId: _sp('a2'), name: 'Lover (Deluxe)', data: linked, trackMap: trackMap),
      ]);

      expect(merged.review, 'Own review');
      expect(merged.title, 'Own title');
      expect(merged.aiTitle, 'AI title from linked');
      expect(merged.ratings[_sp('t1')], 9.5); // own wins
      expect(merged.ratings[_sp('t2')], 8.5); // mapped from o1
      expect(merged.ratings.containsKey(_sp('o3')), isFalse); // unmapped bonus stays unmapped
      expect(merged.notes[_sp('t1')]?.map((n) => n.id), ['n1', 'n2']);
      expect(merged.trackPlays[_sp('t1')], 7);
      expect(merged.trackPlays[_sp('t2')], 2);
      expect(merged.plays?.playCount, 9);
      expect(merged.plays?.firstPlayedAt, 100);
      expect(merged.plays?.lastPlayedAt, 900);
      expect(merged.albumNotes.map((n) => n.id), ['an2', 'an1']); // oldest first
      expect(merged.albumAbout.blurb, 'Linked blurb');
      expect(merged.linkedCopies, [ScrapLinkedCopy(id: _sp('a2'), name: 'Lover (Deluxe)')]);
    });

    test('hasListenerRecords ignores AI-only About but detects user records', () {
      const aiOnly = AlbumScrapbookData(
        albumAbout: AlbumAboutContent(blurb: 'AI editorial', generated: true),
      );
      expect(aiOnly.hasListenerRecords, isFalse);

      final withRating = AlbumScrapbookData(ratings: {_sp('t1'): 8.0});
      expect(withRating.hasListenerRecords, isTrue);
    });
  });

  group('buildAlbumScrapbook link pieces', () {
    test('places ScrapLinkHint and ScrapLinked directly after ScrapOpening', () {
      final album = _album('a1', 'Lover', [_track('t1', 'Cruel Summer', number: 1)]);
      final hint = AlbumLinkHint(
        albumId: _sp('a2'),
        name: 'Lover (Deluxe)',
        artist: 'Taylor Swift',
        year: 2019,
        notes: 3,
        ratings: 1,
        plays: 0,
      );

      final hintPieces = buildAlbumScrapbook(album, AlbumScrapbookData(linkHint: hint), nowMs: 1000);
      expect(hintPieces[0], isA<ScrapOpening>());
      expect(hintPieces[1], isA<ScrapLinkHint>());
      expect((hintPieces[1] as ScrapLinkHint).hint, hint);

      final linkedPieces = buildAlbumScrapbook(
        album,
        AlbumScrapbookData(linkedCopies: [ScrapLinkedCopy(id: _sp('a2'), name: 'Lover (Deluxe)')]),
        nowMs: 1000,
      );
      expect(linkedPieces[0], isA<ScrapOpening>());
      expect(linkedPieces[1], isA<ScrapLinked>());
      expect((linkedPieces[1] as ScrapLinked).names, ['Lover (Deluxe)']);
      expect((linkedPieces[1] as ScrapLinked).copies.single.id, _sp('a2'));
    });
  });

  group('memoryLedgerStats & buildAlbumMemoryCandidates deduplication', () {
    test('linkedLedgerKeys counts linked albums once per profile in memoryLedgerStats', () {
      final entries = [
        MemoryLedgerEntry(
          id: 'r1',
          kind: MemoryLedgerKind.review,
          at: 100,
          profileId: 'p1',
          text: 'Great',
          album: MemoryLedgerAlbum(albumId: _sp('a1'), name: 'Lover', profileId: 'p1'),
        ),
        MemoryLedgerEntry(
          id: 'r2',
          kind: MemoryLedgerKind.review,
          at: 200,
          profileId: 'p1',
          text: 'Still great',
          album: MemoryLedgerAlbum(albumId: _sp('a2'), name: 'Lover (Deluxe)', profileId: 'p1'),
        ),
        MemoryLedgerEntry(
          id: 'r3',
          kind: MemoryLedgerKind.review,
          at: 300,
          profileId: 'p2',
          text: 'Other account',
          album: MemoryLedgerAlbum(albumId: _sp('a2'), name: 'Lover (Deluxe)', profileId: 'p2'),
        ),
      ];

      final unlinked = memoryLedgerStats(entries);
      expect(unlinked.albums, 3);

      final keys = linkedLedgerKeys({
        'p1': [AlbumLinks.link('spotify', 'a1', 'a2', 1000)],
      });
      final linked = memoryLedgerStats(entries, sameAlbum: (a) => keys[a.key] ?? a.key);
      expect(linked.albums, 2);
      expect(linked.writings, 3);
    });

    test('buildAlbumMemoryCandidates drops weaker linked duplicate', () async {
      final a1 = _album('a1', 'Lover', [
        for (var i = 1; i <= 4; i++) _track('a1_$i', 'Track $i', number: i),
      ]);
      final a2 = _album('a2', 'Lover (Deluxe)', [
        for (var i = 1; i <= 4; i++) _track('a2_$i', 'Track $i', number: i),
      ]);
      final inputs = AlbumMemoryInputs(
        profileId: 'p1',
        provider: 'spotify',
        albumRatings: {
          _sp('a1'): AlbumRatingRow(albumId: _sp('a1'), rating: 9.5, review: 'Love it', updatedAt: 200),
          _sp('a2'): AlbumRatingRow(albumId: _sp('a2'), rating: 8.0, review: 'Also nice', updatedAt: 100),
        },
        songNotes: const [],
        albumPlays: const [],
        trackRatings: const {},
      );
      Future<Album?> loader(MediaId id) async => id == _sp('a1') ? a1 : a2;

      final unlinked = await buildAlbumMemoryCandidates(inputs, loadAlbum: loader);
      expect(unlinked.map((c) => c.albumId), [_sp('a1'), _sp('a2')]);

      final linked = await buildAlbumMemoryCandidates(
        inputs,
        loadAlbum: loader,
        linkEdges: [AlbumLinks.link('spotify', 'a1', 'a2', 500)],
      );
      expect(linked.map((c) => c.albumId), [_sp('a1')]);
    });
  });

  group('DetailStrings.albumLinkRecords & link widgets', () {
    test('formats record counts in EN and ZH', () {
      expect(DetailStrings.zhHans.albumLinkRecords(notes: 3, ratings: 1, plays: 0), '3 条笔记和评分');
      expect(DetailStrings.zhHans.albumLinkRecords(notes: 2, ratings: 4, plays: 5), '2 条笔记、4 个评分和5 次播放');
      expect(DetailStrings.zhHans.albumLinkRecords(notes: 2, ratings: 1, plays: 5, list: true), '2 条笔记 · 评分 · 5 次播放');
      expect(DetailStrings.en.albumLinkRecords(notes: 3, ratings: 1, plays: 0), '3 notes and a rating');
      expect(DetailStrings.en.albumLinkRecords(notes: 1, ratings: 2, plays: 1), '1 note, 2 ratings and 1 play');
      expect(DetailStrings.en.albumLinkRecords(notes: 1, ratings: 1, plays: 0, list: true), '1 note · a rating');
    });

    testWidgets('ScrapLinkHintCard fires onLink and onDismiss after folding away', (tester) async {
      MediaId? linkedId;
      MediaId? dismissedId;
      final hint = AlbumLinkHint(
        albumId: _sp('a2'),
        name: 'Lover (Deluxe)',
        artist: 'Taylor Swift',
        year: 2019,
        notes: 3,
        ratings: 1,
        plays: 0,
      );
      final colors = ScrapbookColors.of(ColorScheme.fromSeed(seedColor: Colors.teal));

      await tester.pumpWidget(
        MaterialApp(
          locale: const Locale('zh'),
          supportedLocales: const [Locale('zh'), Locale('en')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: Scaffold(
            body: ScrapLinkHintCard(
              piece: ScrapLinkHint(hint: hint),
              colors: colors,
              onLink: (id) => linkedId = id,
              onDismiss: (id) => dismissedId = id,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('你在另一个版本里有 3 条笔记和评分'), findsOneWidget);
      expect(find.text('Lover (Deluxe) · Taylor Swift · 2019'), findsOneWidget);

      await tester.tap(find.text('链接起来'));
      await tester.pumpAndSettle();
      expect(linkedId, _sp('a2'));
      expect(dismissedId, isNull);
    });

    testWidgets('should_springOpenAndAnswerOnceFolded_when_theHintIsAnswered', (tester) async {
      final answered = <MediaId>[];
      final hint = AlbumLinkHint(
        albumId: _sp('a2'),
        name: 'Lover (Deluxe)',
        artist: 'Taylor Swift',
        year: 2019,
        notes: 3,
        ratings: 1,
        plays: 0,
      );
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: ScrapLinkHintCard(
                piece: ScrapLinkHint(hint: hint),
                colors: ScrapbookColors.of(ColorScheme.fromSeed(seedColor: Colors.teal)),
                onLink: answered.add,
                onDismiss: answered.add,
              ),
            ),
          ),
        ),
      );
      double height() => tester.getSize(find.byType(ScrapLinkHintCard)).height;
      expect(height(), 0);
      await tester.pump(const Duration(milliseconds: 16));
      await tester.pump(const Duration(milliseconds: 48));
      final opening = height();
      await tester.pump(const Duration(milliseconds: 220));
      expect(tester.hasRunningAnimations, isTrue, reason: 'a spring, not a fixed 240 ms');
      await tester.pumpAndSettle();
      final full = height();
      expect(opening, inExclusiveRange(0, full));
      await tester.tap(find.byType(TextButton));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 48));
      expect(height(), inExclusiveRange(0, full));
      expect(answered, isEmpty);
      await tester.pumpAndSettle();
      expect(height(), closeTo(0, 0.1));
      expect(answered, [_sp('a2')]);
    });

    testWidgets('ScrapLinkedLine displays linked album names', (tester) async {
      final colors = ScrapbookColors.of(ColorScheme.fromSeed(seedColor: Colors.teal));
      await tester.pumpWidget(
        MaterialApp(
          locale: const Locale('zh'),
          supportedLocales: const [Locale('zh'), Locale('en')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: Scaffold(
            body: ScrapLinkedLine(
              piece: ScrapLinked(
                copies: [
                  ScrapLinkedCopy(id: _sp('a2'), name: 'Lover'),
                  ScrapLinkedCopy(id: _sp('a3'), name: 'Lover (Live)'),
                ],
              ),
              colors: colors,
            ),
          ),
        ),
      );
      expect(find.text('也显示另一个版本「Lover、Lover (Live)」里的记录'), findsOneWidget);
      // Without an opener the line is only words: no chevron, no tap.
      expect(find.byIcon(YoinSymbols.chevronRight), findsNothing);
      expect(find.byType(InkWell), findsNothing);
    });

    Future<void> pumpLine(WidgetTester tester, List<ScrapLinkedCopy> copies, ValueChanged<MediaId> onOpen) =>
        tester.pumpWidget(
          MaterialApp(
            home: Scaffold(
              body: Center(
                child: ScrapLinkedLine(
                  piece: ScrapLinked(copies: copies),
                  colors: ScrapbookColors.of(ColorScheme.fromSeed(seedColor: Colors.teal)),
                  onOpen: onOpen,
                ),
              ),
            ),
          ),
        );

    testWidgets('should_openTheCopy_when_oneLinkedCopyIsTapped', (tester) async {
      final opened = <MediaId>[];
      await pumpLine(tester, [ScrapLinkedCopy(id: _sp('a2'), name: 'Lover (Deluxe)')], opened.add);
      expect(find.byIcon(YoinSymbols.chevronRight), findsOneWidget);

      await tester.tap(find.textContaining('Lover (Deluxe)'));
      await tester.pumpAndSettle();
      expect(opened, [_sp('a2')]);
    });

    testWidgets('should_offerAMenu_when_severalLinkedCopiesAreTapped', (tester) async {
      final opened = <MediaId>[];
      await pumpLine(tester, [
        ScrapLinkedCopy(id: _sp('a2'), name: 'Lover'),
        ScrapLinkedCopy(id: _sp('a3'), name: 'Lover (Live)'),
      ], opened.add);

      await tester.tap(find.textContaining('Lover (Live)'));
      await tester.pumpAndSettle();
      // Nothing opens yet: the menu names both copies.
      expect(opened, isEmpty);
      expect(find.text('Lover'), findsOneWidget);
      expect(find.text('Lover (Live)'), findsOneWidget);

      await tester.tap(find.text('Lover (Live)'));
      await tester.pumpAndSettle();
      expect(opened, [_sp('a3')]);
    });
  });
}
