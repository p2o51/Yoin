// Add to playlist's Saved in sheet (YOI-49; Android PlaylistPickerSheet /
// NowPlayingPlaylistPickerControllerTest): the playlists holding the song
// checked above Find, a toggle only staged (the mark and its pending dot),
// leaving the sheet writing adds and removes with one summary and Undo,
// several songs only adding, Find, Sort, a new playlist staged then made, the
// Favorites row, and a playlist the service can't take songs out of.
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/playlist/playlist_picker.dart';
import 'package:yoin/library/playlist_picker_session.dart';
import 'package:yoin/ui/component/add_to_playlist_sheet.dart';
import 'package:yoin/ui/component/component_strings.dart';

import '../support/playlist_picker_fakes.dart';

typedef _Notice = ({String text, String? action, VoidCallback? onAction});

void main() {
  late FakePlaylistBackend backend;
  late List<_Notice> notices;
  late PlaylistPickerSession session;

  setUp(() {
    PlaylistPickerSession.lastSort = PlaylistPickerSort.recent;
    notices = [];
  });

  Future<void> open(WidgetTester tester, List<Track> tracks) async {
    session = PlaylistPickerSession(
      tracks: tracks,
      backend: backend,
      strings: ComponentStrings.en,
      notice: (text, {actionLabel, onAction}) => notices.add((text: text, action: actionLabel, onAction: onAction)),
      clock: () => DateTime(2026, 12, 7, 12),
    );
    await tester.pumpWidget(
      ProviderScope(
        child: MaterialApp(
          home: Builder(
            builder: (context) => Scaffold(
              body: Center(
                child: TextButton(
                  onPressed: () => showAddToPlaylistSheet(context, session: session),
                  child: const Text('open'),
                ),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
  }

  Future<void> leave(WidgetTester tester) async {
    await tester.tap(find.bySemanticsLabel('Close and save'));
    await tester.pumpAndSettle();
  }

  PlaylistToggleMark mark(WidgetTester tester, String title) => tester.widget<PlaylistToggleMark>(
    find.descendant(
      of: find.ancestor(of: find.text(title), matching: find.byType(InkWell)).first,
      matching: find.byType(PlaylistToggleMark),
    ),
  );

  double top(WidgetTester tester, Finder f) => tester.getTopLeft(f).dy;

  final song = fakeTrack('t1', title: 'blade bird');

  testWidgets('should_showHeldPlaylistsCheckedAboveFind_when_oneSongOpens', (tester) async {
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road', songs: 3), fakePlaylist('night', 'Night', songs: 6)],
      songs: {'road': ['x'], 'night': ['t1']},
    );
    await open(tester, [song]);
    expect(find.text('Saved in'), findsOneWidget);
    expect(find.text('Favorites'), findsOneWidget, reason: 'one song on a service with favourites');
    expect(mark(tester, 'Night').on, isTrue);
    expect(mark(tester, 'Road').on, isFalse);
    final findField = find.text('Find a playlist');
    expect(top(tester, find.text('Night')), lessThan(top(tester, findField)));
    expect(top(tester, find.text('Road')), greaterThan(top(tester, findField)));
    expect(find.text('6 songs'), findsOneWidget);
  });

  testWidgets('should_stageAToggleWithItsPendingDot_andWriteNothingYet', (tester) async {
    backend = FakePlaylistBackend(playlists: [fakePlaylist('road', 'Road')], songs: {'road': []});
    await open(tester, [song]);
    expect(find.byKey(const ValueKey('picker-pending-dot')), findsNothing);
    await tester.tap(find.text('Road'));
    await tester.pumpAndSettle();
    expect(mark(tester, 'Road').on, isTrue);
    expect(mark(tester, 'Road').pending, isTrue);
    expect(find.byKey(const ValueKey('picker-pending-dot')), findsOneWidget);
    expect(backend.calls, isEmpty, reason: 'nothing is written while the sheet is open');
    await tester.tap(find.text('Road'));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('picker-pending-dot')), findsNothing, reason: 'toggled back: no change');
  });

  testWidgets('should_writeAddsAndRemovesWithOneSummaryAndUndo_when_dismissed', (tester) async {
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road'), fakePlaylist('night', 'Night')],
      songs: {'road': [], 'night': ['t1']},
    );
    await open(tester, [song]);
    await tester.tap(find.text('Road'));
    await tester.tap(find.text('Night'));
    await tester.pumpAndSettle();
    await leave(tester);
    expect(find.text('Saved in'), findsNothing);
    expect(backend.calls, unorderedEquals(['add:road:t1', 'remove:night:t1']));
    expect(notices.single.text, 'Updated 2 playlists');
    expect(notices.single.action, 'Undo');
    expect(backend.membership.peek('p1', fakePlaylist('road', 'Road'))!.contents.trackIds, contains('t1'));
    notices.single.onAction!();
    await tester.pumpAndSettle();
    expect(backend.calls.skip(2), unorderedEquals(['remove:road:t1', 'add:night:t1']));
    expect(notices.last.text, 'Playlist changes undone');
  });

  testWidgets('should_sayAddedToTheOne_andNameAFailure', (tester) async {
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road'), fakePlaylist('night', 'Night')],
      songs: {'road': [], 'night': []},
    )..failing.add('Night');
    await open(tester, [song]);
    await tester.tap(find.text('Road'));
    await tester.tap(find.text('Night'));
    await tester.pumpAndSettle();
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect([for (final n in notices) n.text], ['Added to Road and 1 more', "Couldn't add to Night"]);
  });

  testWidgets('should_closeWithoutWriting_when_nothingStaged', (tester) async {
    backend = FakePlaylistBackend(playlists: [fakePlaylist('road', 'Road')], songs: {'road': []});
    await open(tester, [song]);
    await leave(tester);
    expect(backend.calls, isEmpty);
    expect(notices, isEmpty);
  });

  testWidgets('should_onlyAdd_when_severalSongs', (tester) async {
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road'), fakePlaylist('night', 'Night')],
      songs: {'road': [], 'night': ['t1']},
    );
    await open(tester, [song, fakeTrack('t2')]);
    expect(find.text('Add to playlist'), findsOneWidget);
    expect(find.text('Favorites'), findsNothing);
    expect(mark(tester, 'Night').on, isFalse, reason: 'no checks for several songs');
    expect(top(tester, find.text('Night')), greaterThan(top(tester, find.text('Find a playlist'))));
    await tester.tap(find.text('Night'));
    await tester.pumpAndSettle();
    await leave(tester);
    expect(backend.calls, ['add:night:t1,t2']);
    expect(notices.single.text, 'Added to Night');
  });

  testWidgets('should_filterByName_andSayWhenNothingMatches', (tester) async {
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road'), fakePlaylist('trip', 'Road trip'), fakePlaylist('night', 'Night')],
      songs: {'road': [], 'trip': [], 'night': ['t1']},
    );
    await open(tester, [song]);
    await tester.enterText(find.byType(TextField), 'road');
    await tester.pumpAndSettle();
    expect(find.text('Road'), findsOneWidget);
    expect(find.text('Road trip'), findsOneWidget);
    expect(find.text('Night'), findsNothing, reason: 'Saved in is filtered too');
    expect(find.text('Favorites'), findsNothing);
    await tester.enterText(find.byType(TextField), 'zzz');
    await tester.pumpAndSettle();
    expect(find.text('No playlist called “zzz”.'), findsOneWidget);
  });

  testWidgets('should_orderByRecentChange_andByNameWhenSortedSo', (tester) async {
    backend = FakePlaylistBackend(
      playlists: [
        fakePlaylist('a', 'Alpha', updatedAt: '2026-11-01T00:00:00Z'),
        fakePlaylist('z', 'Zulu', updatedAt: '2026-12-06T00:00:00Z'),
        fakePlaylist('m', 'Mike'),
      ],
      songs: {'a': [], 'z': [], 'm': []},
    );
    await open(tester, [song]);
    expect(find.text('Recently updated'), findsOneWidget);
    expect(top(tester, find.text('Zulu')), lessThan(top(tester, find.text('Alpha'))));
    expect(top(tester, find.text('Alpha')), lessThan(top(tester, find.text('Mike'))));
    expect(find.text('Updated yesterday'), findsOneWidget);
    expect(find.text('Updated in November'), findsOneWidget);
    await tester.tap(find.text('Recently updated'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Alphabetical').last);
    await tester.pumpAndSettle();
    expect(top(tester, find.text('Alpha')), lessThan(top(tester, find.text('Mike'))));
    expect(top(tester, find.text('Mike')), lessThan(top(tester, find.text('Zulu'))));
    expect(PlaylistPickerSession.lastSort, PlaylistPickerSort.alphabetical, reason: 'the next sheet opens sorted so');
  });

  testWidgets('should_stageANewPlaylist_thenMakeAndFillItOnDismiss', (tester) async {
    backend = FakePlaylistBackend(playlists: [fakePlaylist('road', 'Road')], songs: {'road': []});
    await open(tester, [song]);
    await tester.tap(find.text('New playlist'));
    await tester.pumpAndSettle();
    final create = find.widgetWithText(TextButton, 'Create');
    expect(tester.widget<TextButton>(create).onPressed, isNull, reason: 'a blank name can not be created');
    await tester.enterText(find.byType(EditableText).last, '  Mix ');
    await tester.pump();
    await tester.tap(create);
    await tester.pumpAndSettle();
    expect(find.text('Mix'), findsOneWidget);
    expect(find.text('New, made when you’re done'), findsOneWidget);
    expect(backend.calls, isEmpty);
    await leave(tester);
    expect(backend.calls, ['create:Mix', 'add:new-1:t1']);
    expect(notices.first.text, 'Added to Mix');
  });

  testWidgets('should_hideNewPlaylist_when_accountCannotCreate', (tester) async {
    backend = FakePlaylistBackend(playlists: [fakePlaylist('road', 'Road')], canCreate: false);
    await open(tester, [song]);
    expect(find.text('New playlist'), findsNothing);
    expect(find.text('Road'), findsOneWidget);
  });

  testWidgets('should_stageTheHeart_onTheFavoritesRow', (tester) async {
    backend = FakePlaylistBackend(playlists: [fakePlaylist('road', 'Road')], songs: {'road': []}, liked: true);
    await open(tester, [song]);
    expect(mark(tester, 'Favorites').on, isTrue);
    await tester.tap(find.text('Favorites'));
    await tester.pumpAndSettle();
    expect(mark(tester, 'Favorites').pending, isTrue);
    await leave(tester);
    expect(backend.calls, ['like:false']);
    expect(notices.single.text, 'Removed from Favorites');
  });

  testWidgets('should_keepTheCheck_when_theServiceCantTakeSongsOut', (tester) async {
    // An Apple Music library playlist: it takes songs (Add to playlist lists it) but can't be edited.
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('lib', 'Library mix', canWrite: false), fakePlaylist('other', 'Other', canWrite: false)],
      songs: {'lib': ['t1'], 'other': []},
    );
    await open(tester, [song]);
    expect(mark(tester, 'Library mix').on, isTrue);
    await tester.tap(find.text('Library mix'));
    await tester.pumpAndSettle();
    expect(mark(tester, 'Library mix').on, isTrue, reason: 'held, and the service removes nothing');
    await tester.tap(find.text('Other'));
    await tester.pumpAndSettle();
    expect(mark(tester, 'Other').on, isTrue, reason: 'adding still works');
    await leave(tester);
    expect(backend.calls, ['add:other:t1']);
  });

  testWidgets('should_sayItCouldntLoad_when_theListFails', (tester) async {
    backend = FakePlaylistBackend()..failList = true;
    await open(tester, [song]);
    expect(find.text("Couldn't load playlists"), findsOneWidget);
  });

  testWidgets('should_openWithTheCachedChecks_andReadAgainWhileChecking', (tester) async {
    final first = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road', updatedAt: '2026-12-01T00:00:00Z', songs: 1)],
      songs: {'road': ['t1']},
    );
    backend = first;
    await open(tester, [song]);
    expect(first.contentReads, 1);
    await leave(tester);
    // The next sheet on the same index: the playlist's version is unchanged, so it isn't read again.
    backend = FakePlaylistBackend(
      playlists: [fakePlaylist('road', 'Road', updatedAt: '2026-12-01T00:00:00Z', songs: 1)],
      songs: {'road': ['t1']},
      membership: first.membership,
    );
    await open(tester, [song]);
    expect(backend.contentReads, 0);
    expect(mark(tester, 'Road').on, isTrue);
  });
}
