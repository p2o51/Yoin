import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/queue_sheet.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/theme/tokens.dart';

import '../support/nowplaying_fakes.dart';

/// Moves its own queue, as the player does.
class _Controller extends NowPlayingFakeController {
  _Controller(super.initial);

  @override
  Future<void> moveQueueItem(int from, int to) async {
    calls.add('move:$from>$to');
    final queue = [...state.queue];
    final ids = [...state.entryIds];
    queue.insert(to, queue.removeAt(from));
    ids.insert(to, ids.removeAt(from));
    state = state.copyWith(queue: queue, entryIds: ids);
  }
}

NowPlayingState _state({int n = 5, int index = 0, Set<int> userQueued = const {}, String ids = 'e'}) => playingState(
  nowPlayingTracks(n),
  index: index,
).copyWith(entryIds: [for (var i = 0; i < n; i++) '$ids$i'], userQueued: userQueued);

void main() {
  late _Controller controller;

  Future<void> pump(WidgetTester tester, NowPlayingState state, {bool reduced = false}) async {
    controller = _Controller(state);
    await tester.pumpWidget(
      ProviderScope(
        overrides: nowPlayingOverrides(controller: controller),
        child: MaterialApp(
          home: MediaQuery(
            data: MediaQueryData(size: const Size(800, 600), disableAnimations: reduced),
            child: Scaffold(
              body: Align(
                alignment: Alignment.topCenter,
                child: QueueSheet(onSkip: (_) {}),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  double top(WidgetTester tester, String text) => tester.getTopLeft(find.text(text)).dy;
  double height(WidgetTester tester) => tester.getSize(find.byType(QueueSheet)).height;

  testWidgets('should_glideRowsAndLabels_andSpringTheHeight_when_theQueuedPartIsCleared', (tester) async {
    await pump(tester, _state(userQueued: {1}));
    final label = top(tester, 'Next up');
    final song = top(tester, 'Song 2');
    final tall = height(tester);
    final all = nowPlayingTracks(5);
    controller.emit(
      _state().copyWith(
        queue: [all[0], ...all.skip(2)],
        entryIds: ['e0', 'e2', 'e3', 'e4'],
        upcoming: [1, 2, 3],
        userQueued: const {},
      ),
    );
    await tester.pump();
    expect(top(tester, 'Next up'), closeTo(label, 0.5));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 60));
    final labelBetween = top(tester, 'Next up');
    final songBetween = top(tester, 'Song 2');
    final heightBetween = height(tester);
    await tester.pumpAndSettle();
    expect(labelBetween, inExclusiveRange(top(tester, 'Next up'), label));
    expect(songBetween, inExclusiveRange(top(tester, 'Song 2'), song));
    expect(heightBetween, inExclusiveRange(height(tester), tall));
    expect(find.text('Song 1'), findsNothing);
  });

  testWidgets('should_glideTheNextSongIntoNowPlaying_when_thePlayerMovesOn', (tester) async {
    await pump(tester, _state());
    final before = top(tester, 'Song 1');
    controller.emit(_state(index: 1));
    await tester.pump();
    expect(top(tester, 'Song 1'), closeTo(before, 0.5));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 60));
    final between = top(tester, 'Song 1');
    await tester.pumpAndSettle();
    expect(between, inExclusiveRange(top(tester, 'Song 1'), before));
    expect(find.text('Song 0'), findsNothing);
  });

  testWidgets('should_simplyBeThere_when_anotherQueueComes', (tester) async {
    await pump(tester, _state());
    controller.emit(_state(n: 200, ids: 'x'));
    await tester.pump();
    final there = top(tester, 'Song 3');
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 60));
    expect(top(tester, 'Song 3'), there);
    expect(find.text('Song 199'), findsNothing, reason: 'the list stays lazy');
  });

  Finder handle(int i) => find.byWidgetPredicate((w) => w is Icon && w.semanticLabel == 'Move Song $i');

  /// The lifted copy while there is one, else the row.
  double shown(WidgetTester tester, String text) => tester.getTopLeft(find.text(text).last).dy;

  testWidgets('should_settleFromTheFinger_when_droppedBetweenSlots', (tester) async {
    await pump(tester, _state());
    const h = SheetTokens.queueRowHeight;
    final one = top(tester, 'Song 1');
    final finger = await tester.startGesture(tester.getCenter(handle(1)));
    await finger.moveBy(const Offset(0, 30));
    await tester.pump(const Duration(milliseconds: 16));
    await finger.moveBy(Offset(0, one + h * 1.35 - shown(tester, 'Song 1')));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pumpAndSettle();
    final held = tester.getTopLeft(find.text('Song 1').first).dy > one + 1
        ? tester.getTopLeft(find.text('Song 1').first).dy
        : shown(tester, 'Song 1');
    expect(held, closeTo(one + h * 1.35, 1));
    final two = top(tester, 'Song 2');
    await finger.up();
    await tester.pump();
    expect(controller.calls, contains('move:1>2'));
    double copy() => [
      for (final e in find.text('Song 1').evaluate())
        if (e.findAncestorWidgetOfExactType<IgnorePointer>()?.ignoring ?? false)
          (e.renderObject! as RenderBox).localToGlobal(Offset.zero).dy,
    ].single;
    expect(copy(), closeTo(held, 1), reason: 'the first frame shows it where the finger left it');
    expect(top(tester, 'Song 2'), closeTo(two, 1), reason: 'its neighbour is there already');
    await tester.pump(const Duration(milliseconds: 60));
    expect(copy(), inExclusiveRange(one + h + 0.5, held - 0.5));
    await tester.pumpAndSettle();
    expect(find.text('Song 1'), findsOneWidget);
    expect(top(tester, 'Song 1'), closeTo(one + h, 0.5));
  });

  testWidgets('should_landAtOnce_when_droppedWithReducedMotion', (tester) async {
    await pump(tester, _state(), reduced: true);
    final one = top(tester, 'Song 1');
    await tester.timedDrag(handle(1), const Offset(0, 100), const Duration(milliseconds: 200));
    await tester.pump();
    expect(find.text('Song 1'), findsOneWidget);
    expect((top(tester, 'Song 1') - one) % SheetTokens.queueRowHeight, closeTo(0, 0.5));
  });

  group('a row held while the queue changes', () {
    Future<TestGesture> hold(WidgetTester tester, int song) async {
      final finger = await tester.startGesture(tester.getCenter(handle(song)));
      for (var i = 0; i < 5; i++) {
        await finger.moveBy(const Offset(0, 25));
        await tester.pump(const Duration(milliseconds: 16));
      }
      return finger;
    }

    Future<void> letGo(WidgetTester tester, TestGesture finger) async {
      await tester.pump();
      await finger.moveBy(const Offset(0, 10));
      await tester.pump(const Duration(milliseconds: 16));
      await finger.up();
      await tester.pumpAndSettle();
    }

    void expectNoGaps(WidgetTester tester, List<int> songs) {
      final tops = [for (final i in songs) top(tester, 'Song $i')];
      for (var i = 1; i < tops.length; i++) {
        expect(tops[i] - tops[i - 1], closeTo(SheetTokens.queueRowHeight, 0.5));
      }
    }

    testWidgets('should_moveNoOtherSong_when_theHeldOneIsTakenOut', (tester) async {
      await pump(tester, _state(n: 6));
      final finger = await hold(tester, 2);
      final all = nowPlayingTracks(6);
      controller.emit(
        _state().copyWith(queue: [...all.take(2), ...all.skip(3)], entryIds: ['e0', 'e1', 'e3', 'e4', 'e5']),
      );
      await letGo(tester, finger);
      expect(controller.calls.where((c) => c.startsWith('move')), isEmpty);
      expectNoGaps(tester, [1, 3, 4, 5]);
    });

    testWidgets('should_moveNoOtherSong_when_thePlayerMovesOn', (tester) async {
      await pump(tester, _state(n: 7));
      final finger = await hold(tester, 3);
      controller.emit(_state(n: 7, index: 1));
      await letGo(tester, finger);
      expect(controller.calls.where((c) => c.startsWith('move')), isEmpty);
      expectNoGaps(tester, [2, 3, 4, 5, 6]);
    });

    testWidgets('should_closeTheGap_when_theHeldOneStartsPlaying', (tester) async {
      await pump(tester, _state(n: 6));
      final finger = await hold(tester, 1);
      controller.emit(_state(n: 6, index: 1));
      await letGo(tester, finger);
      expect(controller.calls.where((c) => c.startsWith('move')), isEmpty);
      expectNoGaps(tester, [2, 3, 4, 5]);
      // And a row can be moved again.
      await tester.timedDrag(handle(2), const Offset(0, 100), const Duration(milliseconds: 200));
      await tester.pumpAndSettle();
      expect(controller.calls.where((c) => c.startsWith('move')), hasLength(1));
    });
  });
}
