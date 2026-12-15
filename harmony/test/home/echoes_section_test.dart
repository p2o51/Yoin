// Home's 回响 / Echoes on HarmonyOS: the wording (echoes_copy.dart), the
// section's four layouts in one column and on the two-column grid
// (echoes_section.dart), and the day read from this device's rows
// (home_echoes_provider.dart) on a real Home.
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/echoes/echoes.dart';
import 'package:yoin/data/echoes/echoes_release_dates.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/detail/scrapbook_focus.dart';
import 'package:yoin/home/echoes_copy.dart';
import 'package:yoin/home/echoes_section.dart';
import 'package:yoin/home/home_echoes_provider.dart';
import 'package:yoin/home/home_feed_rows.dart';
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/home/home_selection.dart';
import 'package:yoin/home/home_strings.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/home/rediscover_section.dart';
import 'package:yoin/home/rediscover_selection.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import 'home_fakes.dart';

const _today = EchoDate(2026, 11, 13);

EchoWriting _writing(
  String id,
  EchoWritingKind kind,
  int year, {
  String profile = 'p1',
  String album = 'Charm',
  String? text,
  double? score,
  String? song,
}) => EchoWriting(
  id: id,
  kind: kind,
  date: EchoDate(year, 11, 13),
  at: DateTime(year, 11, 13, 12).millisecondsSinceEpoch,
  albumKey: '$profile|subsonic|$album',
  albumName: album,
  artist: 'Clairo',
  coverKey: 'c-$album',
  songKey: song == null ? null : '$profile|subsonic|$song',
  trackTitle: song == null ? null : 'Song $song',
  text: text,
  score: score,
);

EchoRelease _release(String name, int year, {String profile = 'p1'}) => EchoRelease(
  albumKey: '$profile|subsonic|$name',
  albumName: name,
  artist: 'Halsey',
  coverKey: 'c-$name',
  released: EchoDate(year, 11, 13),
);

/// A day with two notes (one on another account's album), a score and an anniversary.
EchoesDay _writtenDay() => YoinEchoes.day(
  _today,
  [
    _writing('song-note:1', EchoWritingKind.songNote, 2025, text: '副歌那段贝斯像在慢慢走路。', song: 's1'),
    _writing('track-rating:1', EchoWritingKind.trackRating, 2025, score: 9, song: 's1'),
    _writing('review:2', EchoWritingKind.review, 2024, profile: 'p2', album: 'Titanic', text: '一场很长的拥抱。'),
    _writing('album-rating:3', EchoWritingKind.albumRating, 2023, album: 'Scored', score: 7.5),
  ],
  [_release('Ten', 2016)],
  const [],
);

EchoesDay _rowDay() => YoinEchoes.day(
  _today,
  [
    _writing('album-rating:1', EchoWritingKind.albumRating, 2024, album: 'A', score: 7),
    _writing('album-rating:2', EchoWritingKind.albumRating, 2023, album: 'B', score: 8),
  ],
  [_release('Ten', 2016), _release('Five', 2021)],
  const [],
);

HomeFeedFrame _frame(double width) =>
    HomeFeedFrame(start: 16, content: width - 32, end: 16, density: homeColumnDensity(width - 32));

HomeRediscoverItem _pick(String id) =>
    HomeRediscoverItem(albumId: MediaId.subsonic(id), albumName: 'Kept $id', artistName: 'Someone', lastPlayedAt: 0);

void main() {
  group('wording', () {
    test('should_wordEveryKindOfEcho_when_english', () {
      final copy = EchoesCopy.of(_writtenDay(), const HomeStrings.forLanguage(chinese: false));
      expect(copy.cards.map((c) => c.key), ['w:song-note:1', 'w:review:2']);
      final note = copy.cards.first;
      expect(note.title, 'Song s1');
      expect(note.byline, 'Clairo · Charm');
      expect(note.eyebrow, '1 year ago today · you wrote');
      expect(note.footer, 'Note · 2025');
      expect(note.label, '1 year ago · Note · 9.0');
      expect(note.words, '副歌那段贝斯像在慢慢走路。');
      expect(note.song, isTrue);
      expect(note.score, 9, reason: "the song's score the same day merges into its note");

      final anniversary = copy.row.firstWhere((c) => c.kind == EchoPickKind.anniversary);
      expect(anniversary.band, 'Turns 10');
      expect(anniversary.subtitle, 'Halsey · 2016');
      expect(anniversary.label, 'Released today · Turns 10');
      final score = copy.row.firstWhere((c) => c.key == 'w:album-rating:3');
      expect(score.band, '3 years ago');
      expect(score.subtitle, 'Rated · Clairo');
      expect(copy.mode(0), EchoesHomeMode.cards);
    });

    test('should_wordInChinese_when_zh', () {
      final copy = EchoesCopy.of(_writtenDay(), const HomeStrings.forLanguage(chinese: true));
      expect(copy.cards.first.eyebrow, '1 年前的今天 · 你写下');
      expect(copy.cards.first.footer, '笔记 · 2025 年');
      expect(copy.cards.last.footer, '乐评 · 2024 年');
      expect(copy.row.firstWhere((c) => c.kind == EchoPickKind.anniversary).band, '10 周年');
      const zh = HomeStrings.forLanguage(chinese: true);
      expect(zh.echoesName, '回响');
      expect(zh.echoesTitleDate(11, 13), '11 月 13 日');
      expect(const HomeStrings.forLanguage(chinese: false).echoesTitleDate(11, 13), 'November 13');
    });

    test('should_openOnlyTheAccountInUsesAlbums_when_asked', () {
      final copy = EchoesCopy.of(_writtenDay(), const HomeStrings.forLanguage(chinese: false));
      expect(copy.cards.first.openable('p1'), MediaId.subsonic('Charm'));
      expect(copy.cards.last.openable('p1'), isNull, reason: "another account's album");
      expect(echoCover(copy.cards.last, 'p1'), isNull, reason: "its cover id is another server's");
      expect(echoCover(copy.cards.first, 'p1'), isNotNull);
    });

    test('should_takeEachLayout_when_theDayHasIt', () {
      final strings = const HomeStrings.forLanguage(chinese: false);
      expect(homeEchoesMode(HomeEchoes(day: _writtenDay(), activeProfileId: 'p1'), 0), EchoesHomeMode.cards);
      final empty = YoinEchoes.day(_today, const [], const [], const []);
      expect(homeEchoesMode(HomeEchoes(day: empty), 3), EchoesHomeMode.fallback);
      expect(homeEchoesMode(HomeEchoes(day: empty), 0), EchoesHomeMode.hidden);
      expect(homeEchoesMode(null, 2), EchoesHomeMode.fallback);
      expect(homeEchoesHasContent(null, 0), isFalse);
      expect(EchoesCopy.of(empty, strings).isEmpty, isTrue);
    });
  });

  group('the section', () {
    Future<void> pump(
      WidgetTester tester,
      Widget child, {
      double width = 412,
      Locale locale = const Locale('en'),
    }) async {
      tester.view.physicalSize = Size(width, 1600) * 2;
      tester.view.devicePixelRatio = 2;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(
        ProviderScope(
          overrides: [activeSourceProvider.overrideWith((ref) async => HomeFakeSource())],
          child: MaterialApp(
            theme: yoinTheme(Brightness.light),
            locale: locale,
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            builder: (context, child) => YoinWindowScope.measured(child: child!),
            home: Scaffold(body: SingleChildScrollView(child: child)),
          ),
        ),
      );
      await tester.pump(const Duration(milliseconds: 300));
    }

    testWidgets('should_showBigCardsDotsAndTheRow_when_somethingWasWritten', (tester) async {
      await pump(
        tester,
        EchoesSection(
          echoes: HomeEchoes(day: _writtenDay(), activeProfileId: 'p1'),
          fallback: const [],
          frame: _frame(412),
          nowMs: 0,
        ),
      );
      expect(find.text('Echoes'), findsOneWidget);
      expect(find.text('November 13'), findsOneWidget);
      expect(find.byType(EchoBigCard), findsNWidgets(2));
      expect(find.text('“副歌那段贝斯像在慢慢走路。”'), findsOneWidget);
      expect(find.text('1 year ago today · you wrote'), findsOneWidget);
      // Only the account in use's album has 「打开专辑」.
      expect(find.text('Open album'), findsOneWidget);
      expect(find.text('Also today'), findsOneWidget);
      expect(find.byType(EchoTile), findsNWidgets(2));
      expect(find.text('Turns 10'), findsOneWidget);
      // Every page as tall as the next.
      final heights = tester
          .widgetList<EchoBigCard>(find.byType(EchoBigCard))
          .map((c) => tester.getSize(find.byWidget(c)).height)
          .toSet();
      expect(heights.length, 1);
      expect(tester.takeException(), isNull);
    });

    testWidgets('should_openTheScrapbookOnTheSong_when_aNoteIsTapped', (tester) async {
      await pump(
        tester,
        EchoesSection(
          echoes: HomeEchoes(day: _writtenDay(), activeProfileId: 'p1'),
          fallback: const [],
          frame: _frame(412),
          nowMs: 0,
        ),
      );
      final container = ProviderScope.containerOf(tester.element(find.byType(EchoesSection)));
      await tester.tap(find.text('Open album'));
      await tester.pump();
      expect(container.read(scrapbookFocusRequestProvider)?.songId, MediaId.subsonic('s1'));
      await tester.pump(const Duration(seconds: 1));
    });

    testWidgets('should_putTheCoverBesideEverything_when_theColumnIsWide', (tester) async {
      await pump(
        tester,
        EchoesSection(
          echoes: HomeEchoes(day: _writtenDay(), activeProfileId: 'p1'),
          fallback: const [],
          frame: _frame(800),
          nowMs: 0,
        ),
        width: 800,
      );
      final card = tester.widget<EchoBigCard>(find.byType(EchoBigCard).first);
      expect(card.form, EchoCardForm.sideBySide);
      expect(tester.takeException(), isNull);
    });

    testWidgets('should_promoteUpToThreePicksToCards_when_nothingWasWritten', (tester) async {
      await pump(
        tester,
        EchoesSection(
          echoes: HomeEchoes(day: _rowDay(), activeProfileId: 'p1'),
          fallback: const [],
          frame: _frame(412),
          nowMs: 0,
        ),
        locale: const Locale('zh'),
      );
      // Four picks without words: three promoted to cards, the fourth the row.
      expect(find.text('回响'), findsOneWidget);
      expect(find.byType(EchoBigCard), findsNWidgets(3));
      expect(find.byType(EchoTile), findsOneWidget);
      expect(find.text('也是今天'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });

    testWidgets('should_fallBackToRediscoverUnderEchoesTitle_when_theDayIsEmpty', (tester) async {
      final empty = YoinEchoes.day(_today, const [], const [], const []);
      await pump(
        tester,
        EchoesSection(
          echoes: HomeEchoes(day: empty),
          fallback: [_pick('a')],
          frame: _frame(412),
          nowMs: 0,
        ),
      );
      expect(find.text('Echoes'), findsOneWidget);
      expect(find.byType(RediscoverCard), findsOneWidget);
      expect(find.text('Kept a'), findsOneWidget);
    });

    testWidgets('should_drawNothing_when_hidden', (tester) async {
      final empty = YoinEchoes.day(_today, const [], const [], const []);
      await pump(
        tester,
        EchoesSection(
          echoes: HomeEchoes(day: empty),
          fallback: const [],
          frame: _frame(412),
          nowMs: 0,
        ),
      );
      expect(find.text('Echoes'), findsNothing);
      expect(find.byType(EchoBigCard), findsNothing);
    });

    testWidgets('should_fitTheGridBox_andAddTheRowAtTwoUnits_when_inTwoColumns', (tester) async {
      for (final units in [1, 2]) {
        final cell = HomeColumnCell(units: units, half: true);
        await pump(
          tester,
          SizedBox(
            height: homeGridHeightDpForTest(units),
            child: GridEchoesSection(
              echoes: HomeEchoes(day: _writtenDay(), activeProfileId: 'p1'),
              fallback: const [],
              nowMs: 0,
              frame: homeCellFrame(start: 16, content: 400, end: 8),
              cell: cell,
              scrollable: true,
            ),
          ),
          width: 900,
        );
        expect(find.byType(EchoBigCard), findsNWidgets(2), reason: '$units units');
        expect(tester.widget<EchoBigCard>(find.byType(EchoBigCard).first).form, EchoCardForm.compact);
        expect(find.byType(EchoTile), units == 1 ? findsNothing : findsNWidgets(2), reason: '$units units');
        expect(tester.takeException(), isNull, reason: '$units units');
      }
    });
  });

  group('on Home', () {
    setUp(() {
      HomeViewModel.clearProcessCache();
      HomeScreen.resetProcessState();
    });

    testWidgets('should_readTodaysEchoesFromThisDevice_when_HomeShows', (tester) async {
      tester.view.physicalSize = const Size(412, 3200) * 2;
      tester.view.devicePixelRatio = 2;
      addTearDown(tester.view.reset);
      final noon = DateTime(2026, 11, 13, 12);
      final source = _DatedSource([
        Album(id: MediaId.subsonic('ten'), name: 'Ten Years', artist: 'Band', releaseDate: '2016-11-13'),
        Album(id: MediaId.subsonic('june'), name: 'June', artist: 'Band', releaseDate: '2016-06-01'),
      ]);
      final h = await homeContainer(store: InMemoryStore(), source: source, clock: () => noon);
      final c = h.container;
      final profileId = ((jsonDecode(h.store.values['profiles.v1']!) as List).single as Map)['id'] as String;
      final memories = MemoryStore.shared(h.store, profileId);
      final lastYear = DateTime(2025, 11, 13, 20).millisecondsSinceEpoch;
      await memories.putSongNote(
        SongNote(
          id: 'n1',
          trackId: MediaId.subsonic('s1'),
          content: '副歌那段贝斯像在慢慢走路。',
          createdAt: lastYear,
          updatedAt: lastYear,
          title: 'Slow Dance',
          artist: 'Clairo',
        ),
      );
      await memories.putAlbumNote(
        AlbumNote(
          id: 'an1',
          albumId: MediaId.subsonic('blonde'),
          content: '夜里开车听。',
          createdAt: DateTime(2023, 11, 13, 9).millisecondsSinceEpoch,
          updatedAt: 0,
          albumName: 'Blonde',
          artist: 'Frank Ocean',
        ),
      );
      await tester.pumpWidget(
        UncontrolledProviderScope(
          container: c,
          child: MaterialApp(
            theme: yoinTheme(Brightness.light),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            builder: (context, child) => YoinWindowScope.measured(child: child!),
            home: const Scaffold(body: HomeScreen()),
          ),
        ),
      );
      for (var i = 0; i < 60; i++) {
        await tester.pump(const Duration(milliseconds: 32));
      }

      final echoes = c.read(homeEchoesProvider).value!;
      expect(echoes.activeProfileId, profileId);
      expect(echoes.day.today, _today);
      expect(echoes.day.picks.map((p) => p.writing?.id ?? p.anniversary!.release.albumName), [
        'song-note:n1',
        'album-note:an1',
        'Ten Years',
      ]);
      // The account in use's album list was read once for its release dates and kept.
      expect(source.calls.where((call) => call == 'newest'), hasLength(1));
      final kept = await EchoesReleaseDates(h.store).read(profileId);
      expect(kept!.rows.map((r) => r.albumId), ['ten', 'june']);

      await tester.dragUntilVisible(find.byType(EchoesSection), find.byType(HomeScreen), const Offset(0, -300));
      await tester.pump(const Duration(milliseconds: 300));
      expect(find.text('Echoes'), findsOneWidget);
      expect(find.byType(EchoBigCard), findsNWidgets(2));
      expect(find.text('Rediscover'), findsNothing);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump(const Duration(seconds: 1));
      c.dispose();
    });
  });
}

/// The grid box's height at [units] (title row + units).
double homeGridHeightDpForTest(int units) => 40 + units * 150 + (units - 1) * 14;

/// Home's source with an album list carrying release dates.
class _DatedSource extends HomeFakeSource {
  _DatedSource(this.library_);

  final List<Album> library_;

  @override
  Future<List<Album>> getAlbumList(AlbumListType type, {int size = 20, int offset = 0}) {
    if (type != AlbumListType.newest) return super.getAlbumList(type, size: size, offset: offset);
    calls.add('newest');
    return Future.value(library_.skip(offset).take(size).toList());
  }
}
