import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/inbox/inbox_playlist_page.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/yoin_loading_indicator.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';

InboxRepository _repository() {
  var seq = 0;
  // Midday, so the entries share a day whenever the test runs.
  final today = DateTime.now();
  var now = DateTime(today.year, today.month, today.day, 0, 0, 1).millisecondsSinceEpoch;
  return InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', clock: () => now += 10, debug: false);
}

InboxDraft _song(String title) =>
    InboxDraft(kind: InboxKind.song, title: title, artist: 'Artist', origin: InboxOrigin.searched);

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 20; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

/// A frame for the change, one that starts the springs, and a little of their way.
Future<void> _midway(WidgetTester tester, [int ms = 60]) async {
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 16));
  await tester.pump(Duration(milliseconds: ms));
}

Future<ProviderContainer> _pump(
  WidgetTester tester,
  InboxRepository repository, {
  Widget? home,
  Map<String, InboxFakeSource> accounts = const {},
  bool reduced = false,
}) async {
  tester.view.physicalSize = const Size(400, 900);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  final container = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith(
        (ref) async => LibraryFakeSource(
          albums: [LibraryFixtures.album('al1', name: 'Odelay', artist: 'Beck')],
        ),
      ),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      inboxRepositoryProvider.overrideWithValue(repository),
      inboxAccountsProvider.overrideWithValue(FakeInboxAccounts(accounts)),
    ],
  );
  addTearDown(container.dispose);
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context).copyWith(disableAnimations: reduced),
          child: child!,
        ),
        home: home ?? const Scaffold(body: InboxPane()),
      ),
    ),
  );
  await _settle(tester);
  return container;
}

void main() {
  Offset at(WidgetTester tester, String title) => tester.getCenter(find.text(title));

  testWidgets('should_glideTheOtherPieces_when_aStickerOpens', (tester) async {
    final repository = _repository();
    for (final t in ['Third', 'Second', 'First']) {
      await repository.add(_song(t));
    }
    await _pump(tester, repository);
    final before = at(tester, 'Second');
    await tester.tap(find.text('First'));
    await tester.pump();
    expect((at(tester, 'Second') - before).distance, lessThan(1), reason: 'the first frame shows it where it was');
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 60));
    final between = at(tester, 'Second');
    await _settle(tester);
    final after = at(tester, 'Second');
    expect(after.dy, greaterThan(before.dy + 50));
    expect(between.dy, inExclusiveRange(before.dy + 1, after.dy - 1));
  });

  testWidgets('should_slideOffBeforeLeaving_andGlideTheRestUp_when_swiped', (tester) async {
    final repository = _repository();
    for (final t in ['Third', 'Second', 'First']) {
      await repository.add(_song(t));
    }
    await repository.markArchiveNoteSeen();
    await _pump(tester, repository);
    final id = repository.items.first.entry.id;
    final second = at(tester, 'Second');
    final finger = await tester.startGesture(at(tester, 'First'));
    for (var i = 0; i < 10; i++) {
      await finger.moveBy(const Offset(12, 0));
      await tester.pump(const Duration(milliseconds: 40));
    }
    final let = at(tester, 'First').dx;
    await finger.up();
    await _midway(tester, 16);
    expect(repository.entry(id)!.listed, isTrue, reason: 'still sliding off');
    expect(at(tester, 'First').dx, greaterThan(let));
    var frames = 0;
    while (repository.entry(id)!.listed && frames++ < 100) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    await _midway(tester);
    final between = at(tester, 'Second').dx;
    await _settle(tester);
    expect(find.text('First'), findsNothing);
    final after = at(tester, 'Second').dx;
    expect(after, lessThan(second.dx - 50));
    expect(between, inExclusiveRange(after + 1, second.dx - 1));
  });

  testWidgets('should_archiveAtOnce_when_motionIsReduced', (tester) async {
    final repository = _repository();
    await repository.add(_song('Second'));
    await repository.add(_song('First'));
    await repository.markArchiveNoteSeen();
    await _pump(tester, repository, reduced: true);
    await tester.drag(find.text('First'), const Offset(150, 0));
    await tester.pump();
    await tester.pump();
    expect(repository.items, hasLength(1));
    expect(find.text('First'), findsNothing);
  });

  testWidgets('should_stillArchive_when_thePaneLeavesMidSlide', (tester) async {
    final repository = _repository();
    await repository.add(_song('Only'));
    await _pump(tester, repository);
    await tester.drag(find.text('Only'), const Offset(150, 0));
    await tester.pump(const Duration(milliseconds: 16));
    expect(repository.items, hasLength(1));
    await tester.pumpWidget(const SizedBox());
    await tester.pump();
    expect(repository.items, isEmpty);
  });

  testWidgets('should_fadeTheEmptyPageIn_andKeepTheDropArea_when_theLastOneIsArchived', (tester) async {
    final repository = _repository();
    await repository.add(_song('Only'));
    await repository.markArchiveNoteSeen();
    await _pump(tester, repository);
    final drop = tester.element(find.text('Drop anything in here'));
    await repository.archive(repository.items.single.entry.id);
    await _midway(tester);
    const words = 'Any song you want to hear can wait here';
    expect(find.text('Only'), findsOneWidget);
    double opacity() => tester
        .widgetList<Opacity>(find.ancestor(of: find.text(words), matching: find.byType(Opacity)))
        .fold(1, (a, o) => a * o.opacity);
    expect(opacity(), inExclusiveRange(0, 1));
    await _settle(tester);
    expect(find.text('Only'), findsNothing);
    expect(opacity(), closeTo(1, 0.01));
    expect(tester.element(find.text('Drop anything in here')), same(drop));
  });

  testWidgets('should_comeBackAtRest_when_undoneRightAfterASwipe', (tester) async {
    final repository = _repository();
    await repository.add(_song('Second'));
    await repository.add(_song('First'));
    await repository.markArchiveNoteSeen();
    await _pump(tester, repository);
    final rest = at(tester, 'First');
    final id = repository.items.first.entry.id;
    await tester.drag(find.text('First'), const Offset(150, 0));
    while (repository.items.length == 2) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    await tester.pump(const Duration(milliseconds: 16));
    await repository.restore(id);
    await _settle(tester);
    expect(find.text('First'), findsOneWidget);
    expect((at(tester, 'First') - rest).distance, lessThan(1));
  });

  testWidgets('should_comeBackAtRest_when_undoneWhileItsWholeDayFolds', (tester) async {
    final repository = _repository();
    await repository.add(_song('Only'));
    await repository.markArchiveNoteSeen();
    await _pump(tester, repository);
    final rest = at(tester, 'Only');
    final id = repository.items.first.entry.id;
    await tester.drag(find.text('Only'), const Offset(150, 0));
    while (repository.items.isNotEmpty) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    await tester.pump(const Duration(milliseconds: 16));
    await repository.restore(id);
    await _settle(tester);
    expect((at(tester, 'Only') - rest).distance, lessThan(1));
    // And it can be swiped again.
    await tester.drag(find.text('Only'), const Offset(150, 0));
    await _settle(tester);
    expect(repository.items, isEmpty);
  });

  testWidgets('should_crossFadeInboxAndCollection_when_theChipIsTapped', (tester) async {
    final c = await _pump(tester, _repository(), home: const Scaffold(body: LibraryScreen()));
    c.read(libraryInboxOnProvider.notifier).set(true);
    await _midway(tester, 30);
    expect(find.text('Odelay'), findsOneWidget);
    expect(find.text('Drop anything in here'), findsOneWidget);
    await _settle(tester);
    expect(find.text('Odelay'), findsNothing);
  });

  Future<void> openReplaceSheet(WidgetTester tester, InboxFakeSource source) async {
    final repository = _repository();
    await repository.keepTextPlaylist('List', '', const [InboxPlaylistTrack(title: 'Lost')]);
    await repository.savePlaylistMatch(
      InboxPlaylistMatch(
        entryId: repository.items.single.entry.id,
        profileId: 'p1',
        provider: MediaId.providerSubsonic,
        checkedCount: 1,
        totalTracks: 1,
        tracks: const [InboxPlaylistTrackMatch(position: 0, status: InboxPlaylistTrackMatch.notFound)],
        completed: true,
        updatedAt: 1,
      ),
    );
    await _pump(
      tester,
      repository,
      home: InboxPlaylistPage(entryId: repository.items.single.entry.id),
      accounts: {'p1': source},
    );
    await tester.tap(find.byType(PopupMenuButton<int>));
    await _settle(tester);
    await tester.tap(find.byType(PopupMenuItem<int>).first);
    await _settle(tester);
  }

  testWidgets('should_sayItCouldNotConnect_when_replacingOffline', (tester) async {
    final source = InboxFakeSource(results: SearchResults(tracks: [song('a', 'Old hit', 'X')]))
      ..failSearch = const SourceNetworkException('down');
    await openReplaceSheet(tester, source);
    expect(find.text('No matching songs'), findsNothing);
    source.failSearch = null;
    await tester.tap(find.text('Retry'));
    await _settle(tester);
    expect(find.text('Old hit'), findsOneWidget);
    expect(find.text('Retry'), findsNothing);
    // Finding nothing is still said as such.
    source.results = const SearchResults();
    await tester.testTextInput.receiveAction(TextInputAction.search);
    await _settle(tester);
    expect(find.text('No matching songs'), findsOneWidget);
    // The field empties in one tap.
    await tester.tap(find.byTooltip('Clear search'));
    await _settle(tester);
    expect(tester.widget<TextField>(find.byType(TextField)).controller!.text, isEmpty);
    expect(find.byTooltip('Clear search'), findsNothing);
  });

  testWidgets('should_goBackToBeforeASearch_when_theReplaceFieldIsEmptied', (tester) async {
    final source = _GatedSource(SearchResults(tracks: [song('a', 'Old hit', 'X')]));
    await openReplaceSheet(tester, source);
    expect(find.text('Old hit'), findsOneWidget);
    await tester.tap(find.byTooltip('Clear search'));
    await _settle(tester);
    expect(find.text('Old hit'), findsNothing);

    // An answer still on its way is no answer to an empty field.
    source.gate = Completer();
    await tester.enterText(find.byType(TextField), 'Again');
    await tester.testTextInput.receiveAction(TextInputAction.search);
    await _midway(tester, 30);
    await tester.enterText(find.byType(TextField), '');
    source.gate!.complete();
    await _settle(tester);
    expect(find.text('Old hit'), findsNothing);
    expect(find.byType(YoinLoadingIndicator), findsNothing);
  });

  testWidgets('should_crossFadeTheReplaceSheetsResults_when_searched', (tester) async {
    final source = InboxFakeSource(
      byQuery: {
        'Lost': SearchResults(tracks: [song('a', 'Old hit', 'X')]),
        'Again': SearchResults(tracks: [song('b', 'New hit', 'Y')]),
      },
    );
    await openReplaceSheet(tester, source);
    expect(find.text('Old hit'), findsOneWidget);
    await tester.enterText(find.byType(TextField), 'Again');
    await tester.testTextInput.receiveAction(TextInputAction.search);
    await _midway(tester, 30);
    expect(find.text('Old hit'), findsOneWidget);
    expect(find.text('New hit'), findsOneWidget);
    await _settle(tester);
    expect(find.text('Old hit'), findsNothing);
  });
}

/// Answers once [gate] (if any) opens.
class _GatedSource extends InboxFakeSource {
  _GatedSource(SearchResults results) : super(results: results);
  Completer<void>? gate;

  @override
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20}) async {
    await gate?.future;
    return super.search(query, trackCount: trackCount, albumCount: albumCount, artistCount: artistCount);
  }
}
