import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/about_logic.dart';
import 'package:yoin/nowplaying/ask_bar.dart';
import 'package:yoin/nowplaying/devices/devices_sheet.dart';
import 'package:yoin/nowplaying/devices/devices_view_model.dart';
import 'package:yoin/nowplaying/note_controller.dart';
import 'package:yoin/nowplaying/note_logic.dart';
import 'package:yoin/nowplaying/note_page.dart';
import 'package:yoin/nowplaying/playhead_clock.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/playhead.dart';

Future<void> _midway(WidgetTester tester, [int ms = 60]) async {
  await tester.pump(const Duration(milliseconds: 16));
  await tester.pump(Duration(milliseconds: ms));
}

void main() {
  group('Ask bar', () {
    Widget bar(AskBarState state) => MaterialApp(
      home: Scaffold(
        body: Align(
          alignment: Alignment.bottomCenter,
          child: AskGeminiBar(
            state: state,
            onSubmit: (_, _) {},
            onFocus: () {},
            onCollapse: () {},
            onDismissError: () {},
          ),
        ),
      ),
    );

    testWidgets('should_keepTheLineAtTheCardsTop_andCrossFade_when_itFolds', (tester) async {
      await tester.pumpWidget(bar(const AskFocused()));
      await tester.pumpAndSettle();
      await tester.pumpWidget(bar(const AskLoading('Reading the liner notes')));
      final line = find.text('Reading the liner notes');
      double inCard() => tester.getCenter(line).dy - tester.getTopLeft(find.byType(AskGeminiBar)).dy;
      expect(tester.getSize(find.byType(AskGeminiBar)).height, greaterThan(200));
      expect(inCard(), closeTo(28, 1));
      // The loading indicator never settles.
      await _midway(tester, 40);
      expect(find.byType(TextField), findsOneWidget, reason: 'the field is fading out');
      expect(inCard(), closeTo(28, 1));
      for (var i = 0; i < 20; i++) {
        await tester.pump(const Duration(milliseconds: 100));
      }
      expect(find.byType(TextField), findsNothing);
      expect(tester.getSize(find.byType(AskGeminiBar)).height, closeTo(56, 0.5));
    });
  });

  group('Devices', () {
    YoinDevice device(String id, String name) => YoinDevice(
      id: id,
      kind: id == YoinDevice.localId ? DeviceKind.local : DeviceKind.dlna,
      name: name,
      isActive: id == YoinDevice.localId,
      isSelectable: id != YoinDevice.localId,
      status: id == YoinDevice.localId ? DeviceStatus.none : DeviceStatus.dlna,
    );
    Widget sheet(List<YoinDevice> devices, {bool loading = false}) => MaterialApp(
      home: Scaffold(
        body: Align(
          alignment: Alignment.bottomCenter,
          child: DevicesSheetBody(
            state: DevicesSheetState(providerId: MediaId.providerSubsonic, devices: devices, loading: loading),
            onRefresh: () {},
            onSelect: (_) {},
          ),
        ),
      ),
    );

    testWidgets('should_openFoundSpeakersIn_andSpringTheSheet_when_theSearchEnds', (tester) async {
      final local = device(YoinDevice.localId, '');
      double height() => tester.getSize(find.byType(DevicesSheetBody)).height;
      await tester.pumpWidget(sheet([local], loading: true));
      await tester.pump(const Duration(milliseconds: 100));
      final low = height();
      await tester.pumpWidget(sheet([local, device('k', 'Kitchen'), device('b', 'Bedroom')]));
      expect(height(), closeTo(low, 1));
      await _midway(tester);
      final between = height();
      await tester.pumpAndSettle();
      expect(between, inExclusiveRange(low + 1, height() - 1));
      expect(find.text('Bedroom'), findsOneWidget);
    });
  });

  group('Notes', () {
    testWidgets('should_glideTheNotes_andFadeTheirDates_when_theOrderChanges', (tester) async {
      const now = 1700000000000;
      final store = MemoryStore(InMemoryStore(), profileId: 'p');
      final song = MediaId.subsonic('song');
      for (final (id, at, written) in [('late', 90000, 1), ('early', 10000, 2), ('mid', 50000, 3)]) {
        await store.putSongNote(
          SongNote(
            id: id,
            trackId: song,
            content: id,
            positionMs: at,
            createdAt: now - 100000 + written,
            updatedAt: now - 100000 + written,
          ),
        );
      }
      final clock = PlayheadClock(now: () => now)
        ..update(const Playhead(entryId: 'e', positionMs: 0, sampledAtMs: now, durationMs: 240000));
      final notes = NowPlayingNotes(loadStore: () async => store, positionMs: () => 0, nowMs: () => now, seekTo: (_) {})
        ..setCurrent(NoteTarget(trackId: song, albumId: MediaId.subsonic('album'), title: 'Song'));
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: NotePage(notes: notes, clock: clock),
          ),
        ),
      );
      await tester.pumpAndSettle();
      double top(String id) => tester.getTopLeft(find.text(id, findRichText: true)).dy;
      final before = {
        for (final id in ['early', 'mid', 'late']) id: top(id),
      };
      expect(before['early'], lessThan(before['late']!));
      notes.setSortMode(notes.sortMode == NoteSortMode.created ? NoteSortMode.timeline : NoteSortMode.created);
      await tester.pump();
      for (final id in before.keys) {
        expect(top(id), closeTo(before[id]!, 1), reason: 'the first frame shows $id where it was');
      }
      await _midway(tester);
      final between = {for (final id in before.keys) id: top(id)};
      await tester.pumpAndSettle();
      final moved = [
        for (final id in before.keys)
          if ((top(id) - before[id]!).abs() > 20) id,
      ];
      expect(moved, isNotEmpty);
      for (final id in moved) {
        final ends = [before[id]!, top(id)]..sort();
        expect(between[id], inExclusiveRange(ends.first, ends.last), reason: id);
      }
      notes.setSortMode(NoteSortMode.timeline);
      await _midway(tester, 30);
      await tester.pumpAndSettle();
      expect(top('early'), closeTo(before['early']!, 1));
      notes.dispose();
      store.dispose();
    });
  });
}
