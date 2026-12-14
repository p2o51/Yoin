import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/about/song_about_store.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/ui/component/component_strings.dart';
import 'package:yoin/ui/component/track_menu_record_row.dart';
import 'package:yoin/ui/component/track_menu_sheet.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

/// The song sheet's record row (Android TrackMenuRecordRowTest, owner 2026-12-03): the counts inside the rating
/// bar, a part left out at 0 and no words at 0 / 0; the note button is the way to the Scrapbook, and the bar rates
/// instead of opening it.
/// The bar's own semantics node (the slider).
final Finder _bar = find.descendant(
  of: find.byKey(trackMenuRecordBarKey),
  matching: find.byWidgetPredicate((w) => w is Semantics && (w.properties.slider ?? false)),
);

void main() {
  final track = Track(id: MediaId.subsonic('s1'), title: 'Lantern', artist: 'Mono', album: 'Glow');

  Widget body({TrackMenuRecord? record, Locale locale = const Locale('en')}) => MaterialApp(
    locale: locale,
    supportedLocales: const [Locale('en'), Locale('zh')],
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    home: Scaffold(
      body: TrackMenuContent(
        track: track,
        record: record,
        quick: const [],
        groups: const [],
        onQuick: (_) {},
        onRow: (_) {},
      ),
    ),
  );

  group('trackMenuRecordLine', () {
    test('should_joinBothCountsWithAComma_when_bothAreThere', () {
      expect(trackMenuRecordLine(4, 2, ComponentStrings.en), '4 notes, 2 About');
      expect(trackMenuRecordLine(1, 1, ComponentStrings.en), '1 note, 1 About');
    });

    test('should_leaveOutAPart_when_itsCountIsZero', () {
      expect(trackMenuRecordLine(4, 0, ComponentStrings.en), '4 notes');
      expect(trackMenuRecordLine(0, 2, ComponentStrings.en), '2 About');
      expect(trackMenuRecordLine(0, 0, ComponentStrings.en), isNull);
    });

    testWidgets('should_writeChineseCountsWithAFullWidthComma_when_localeIsChinese', (tester) async {
      late ComponentStrings zh;
      await tester.pumpWidget(
        Localizations(
          locale: const Locale('zh'),
          delegates: GlobalMaterialLocalizations.delegates,
          child: Builder(
            builder: (context) {
              zh = ComponentStrings.of(context);
              return const SizedBox();
            },
          ),
        ),
      );
      expect(trackMenuRecordLine(4, 2, zh), '4 条笔记，2 条关于');
      expect(trackMenuRecordLine(1, 0, zh), '1 条笔记');
      expect(trackMenuRecordLine(0, 3, zh), '3 条关于');
    });
  });

  group('TrackMenuRecordRow', () {
    testWidgets('should_openScrapbookFromTheNoteButton_and_rateFromTheBar', (tester) async {
      final semantics = tester.ensureSemantics();
      var opened = 0;
      final commits = <double>[];
      await tester.pumpWidget(
        body(
          record: TrackMenuRecord(
            songId: 'subsonic:t1',
            notes: 4,
            about: 2,
            rating: 9.2,
            onRatingCommit: commits.add,
            onOpenScrapbook: () => opened++,
          ),
        ),
      );
      await tester.pumpAndSettle();
      final bar = tester.getSemantics(_bar);
      expect(bar.label, '4 notes, 2 About');
      expect(bar.value, 'Rated 9.2 out of 10');

      await tester.tap(find.bySemanticsLabel('View in Scrapbook'));
      await tester.pumpAndSettle();
      expect(opened, 1);
      expect(commits, isEmpty);

      // A tap on the bar (its words included) rates; it never opens the Scrapbook.
      await tester.tapAt(tester.getTopLeft(find.byKey(trackMenuRecordBarKey)) + const Offset(24, 20));
      await tester.pumpAndSettle();
      expect(opened, 1);
      expect(commits, hasLength(1));
      expect(commits.single, lessThan(2));
      semantics.dispose();
    });

    testWidgets('should_draftWhileDraggingAndCommitOnce_when_aSidewaysDragLifts', (tester) async {
      final semantics = tester.ensureSemantics();
      final commits = <double>[];
      await tester.pumpWidget(
        body(
          record: TrackMenuRecord(songId: 'subsonic:t1', notes: 0, about: 0, rating: null, onRatingCommit: commits.add),
        ),
      );
      final box = tester.getRect(find.byKey(trackMenuRecordBarKey));
      final gesture = await tester.startGesture(box.centerLeft + const Offset(20, 0));
      await gesture.moveBy(const Offset(40, 0));
      await gesture.moveTo(Offset(box.left + box.width * 0.75, box.center.dy));
      await tester.pump();
      expect(commits, isEmpty);
      expect(tester.getSemantics(_bar).value, 'Rated 7.5 out of 10');
      await gesture.up();
      await tester.pumpAndSettle();
      expect(commits, [7.5]);
      semantics.dispose();
    });

    testWidgets('should_showNoWordsAndNoNumber_when_nothingIsLeftAndUnrated', (tester) async {
      final semantics = tester.ensureSemantics();
      await tester.pumpWidget(
        body(
          record: TrackMenuRecord(songId: 'subsonic:t2', notes: 0, about: 0, rating: null, onRatingCommit: (_) {}),
        ),
      );
      expect(find.byKey(trackMenuRecordBarKey), findsOneWidget);
      final bar = tester.getSemantics(_bar);
      expect(bar.label, isEmpty);
      expect(bar.value, 'Not rated');
      // No Scrapbook to go to: no note button.
      expect(find.byIcon(YoinSymbols.note), findsNothing);
      semantics.dispose();
    });

    testWidgets('should_leaveTheRowOut_when_theSheetHasNoRecord', (tester) async {
      await tester.pumpWidget(body());
      expect(find.byKey(trackMenuRecordBarKey), findsNothing);
      expect(find.byIcon(YoinSymbols.note), findsNothing);
    });
  });

  group('trackMenuRecordCountsProvider', () {
    test('should_countNonBlankNotesAndAskedAndOwnAbout_when_theStoresHoldThem', () async {
      final kv = InMemoryStore();
      final memory = MemoryStore(kv, profileId: 'p');
      SongNote note(String id, String content, {MediaId? track}) =>
          SongNote(id: id, trackId: track ?? MediaId.subsonic('s1'), content: content, createdAt: 1, updatedAt: 1);
      await memory.putSongNote(note('n1', 'the bridge'));
      await memory.putSongNote(note('n2', 'the outro'));
      await memory.putSongNote(note('n3', '   '));
      await memory.putSongNote(note('n4', 'another song', track: MediaId.subsonic('s2')));
      SongAboutEntry about(String kind, String key, String answer) => SongAboutEntry(
        titleKey: 'lantern',
        artistKey: 'mono',
        albumKey: 'glow',
        titleDisplay: 'Lantern',
        artistDisplay: 'Mono',
        albumDisplay: 'Glow',
        kind: kind,
        entryKey: key,
        answerText: answer,
        createdAt: 1,
        updatedAt: 1,
      );
      final aboutStore = SongAboutStore.shared(kv);
      await aboutStore.upsert(about(SongAboutKinds.canonical, 'composer', 'Mono'));
      await aboutStore.upsert(about(SongAboutKinds.ask, 'why', 'Because.'));
      await aboutStore.upsert(about(SongAboutKinds.own, 'mine', 'My line'));
      await aboutStore.upsert(about(SongAboutKinds.own, 'gone', ''));

      final container = ProviderContainer(
        overrides: [
          keyValueStoreProvider.overrideWithValue(kv),
          memoryStoreProvider.overrideWith((ref) async => memory),
        ],
      );
      addTearDown(container.dispose);
      final key = (id: MediaId.subsonic('s1'), title: 'Lantern', artist: 'Mono', album: 'Glow');
      final sub = container.listen(trackMenuRecordCountsProvider(key), (_, _) {});
      addTearDown(sub.close);
      Future<TrackMenuRecordCounts> settle() async {
        for (var i = 0; i < 20; i++) {
          await Future<void>.delayed(Duration.zero);
        }
        return container.read(trackMenuRecordCountsProvider(key)).value!;
      }

      expect(await settle(), const TrackMenuRecordCounts(notes: 2, about: 2));
      // Live: a new note shows without reopening.
      await memory.putSongNote(note('n5', 'the coda'));
      expect(await settle(), const TrackMenuRecordCounts(notes: 3, about: 2));
    });
  });
}
