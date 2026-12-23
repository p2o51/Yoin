// The full lyric list opens on the song's title card (Android ExpandedDetailPage, YOI-48): the first item while the
// lyrics load, through the intro and at the hand-over, faint and never lit, in every layout that shows the list.
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/lyric_tools.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';
import 'package:yoin/nowplaying/lyrics_view.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/playhead_clock.dart';
import 'package:yoin/nowplaying/up_next_timing.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/nowplaying_fakes.dart';

/// A card's strength (Android TitleCardAlpha).
const _faint = 0.5;
const _lineMs = 4000;
const _durationMs = 30 * _lineMs + 10000;

LyricSheet _sheet(String prefix, {bool translated = false}) => LyricSheet([
  for (var i = 0; i < 30; i++)
    LyricRow('$prefix line $i', startMs: (i + 1) * _lineMs, translation: translated ? '$prefix said $i' : null),
]);

class _Host {
  _Host(this.tester) : clock = PlayheadClock(now: () => 0) {
    addTearDown(clock.dispose);
    addTearDown(follow.dispose);
    addTearDown(tools.dispose);
  }

  final WidgetTester tester;
  final PlayheadClock clock;
  final ValueNotifier<bool> follow = ValueNotifier(true);
  late final LyricToolsController tools = LyricToolsController(autoFollow: follow);
  final List<int> seeks = [];

  void at(int positionMs) => clock.update(
    Playhead(entryId: 'a', positionMs: positionMs, sampledAtMs: 0, durationMs: _durationMs),
  );

  Widget view({
    String song = 'a',
    String? title = 'This song',
    LyricsState? lyrics,
    UpNextLyrics? upNext,
    bool translation = false,
    Widget? emptyKeys,
    double emptyKeysReserve = 0,
  }) => MaterialApp(
    home: Material(
      child: LyricToolsScope(
        controller: tools,
        child: LyricsView(
          mode: LyricsListMode.full,
          lyrics: lyrics ?? LyricsReady(_sheet('this')),
          songKey: song,
          title: title,
          artist: 'Someone',
          clock: clock,
          autoFollow: follow,
          onSeek: seeks.add,
          durationMs: _durationMs,
          upNext: upNext,
          showTranslation: translation,
          emptyKeys: emptyKeys,
          emptyKeysReserve: emptyKeysReserve,
        ),
      ),
    ),
  );

  double top(String text) => tester.getRect(find.text(text)).top;
}

/// The strength [text] is drawn at: every Opacity over it.
double _alpha(WidgetTester tester, String text) => tester
    .widgetList<Opacity>(find.ancestor(of: find.text(text), matching: find.byType(Opacity)))
    .fold(1.0, (a, o) => a * o.opacity);

void main() {
  testWidgets('should_keepTheCardFaintAndInPlace_when_introEndsOnTheFirstLine', (tester) async {
    final host = _Host(tester)..at(0);
    await tester.pumpWidget(host.view());
    await tester.pumpAndSettle();
    expect(host.top('This song'), closeTo(LyricsPaneMetrics.contentPad + LyricsPaneMetrics.rowPadV, 2));
    expect(host.top('Someone'), greaterThan(host.top('This song')));
    expect(host.top('this line 0'), greaterThan(host.top('Someone')));
    expect(_alpha(tester, 'This song'), closeTo(_faint, 0.01));
    final card = host.top('This song');
    host.at(_lineMs + 10);
    await tester.pumpAndSettle();
    expect(host.top('This song'), card);
    expect(_alpha(tester, 'This song'), closeTo(_faint, 0.01));
    expect(_alpha(tester, 'this line 0'), closeTo(1, 0.01));
  });

  testWidgets('should_seekToTheLineTapped_and_toTheStart_when_theCardIsTapped', (tester) async {
    final host = _Host(tester)..at(0);
    await tester.pumpWidget(host.view());
    await tester.pumpAndSettle();
    await tester.tap(find.text('this line 2'));
    await tester.tap(find.text('This song'));
    expect(host.seeks, [3 * _lineMs, 0]);
  });

  testWidgets('should_pickLinesOnly_when_selecting', (tester) async {
    final host = _Host(tester)..at(0);
    await tester.pumpWidget(host.view());
    await tester.pumpAndSettle();
    host.tools.selection.enter();
    await tester.pumpAndSettle();
    await tester.tap(find.text('This song'));
    await tester.tap(find.text('this line 0'));
    await tester.tap(find.text('this line 3'));
    await tester.pumpAndSettle();
    expect(host.tools.selection.selected, {0, 3});
    expect(host.seeks, isEmpty);
  });

  testWidgets('should_holdTheCardStill_when_itsLyricsArrive', (tester) async {
    final host = _Host(tester)..at(0);
    await tester.pumpWidget(host.view(lyrics: const LyricsLoading()));
    for (var i = 0; i < 60; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    final card = host.top('This song');
    await tester.pumpWidget(host.view());
    // The lines come in under it: clear at first, no jump of the card in any frame.
    expect(_alpha(tester, 'this line 0'), closeTo(0, 0.05));
    for (var i = 0; i < 60; i++) {
      expect(host.top('This song'), card);
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(_alpha(tester, 'this line 0'), greaterThan(0.5));
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });

  testWidgets('should_seatTheLineSung_when_lyricsArriveMidSong', (tester) async {
    final host = _Host(tester)..at(20 * _lineMs + 100);
    await tester.pumpWidget(host.view());
    await tester.pumpAndSettle();
    final seated = host.top('this line 19');
    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(host.view(lyrics: const LyricsLoading()));
    await tester.pump(const Duration(seconds: 1));
    await tester.pumpWidget(host.view());
    await tester.pump();
    await tester.pumpAndSettle();
    expect(host.top('this line 19'), closeTo(seated, 1));
  });

  testWidgets('should_sayNoLyricsUnderTheCard_when_thereAreNone', (tester) async {
    final host = _Host(tester)..at(0);
    await tester.pumpWidget(host.view(lyrics: const LyricsReady(LyricSheet.empty)));
    await tester.pumpAndSettle();
    expect(host.top('No lyrics available'), greaterThan(host.top('Someone')));
  });

  for (final title in ['Next song', null]) {
    testWidgets('should_swapInPlace_when_theNextSongTakesOver${title == null ? 'WithoutACard' : ''}', (tester) async {
      final host = _Host(tester);
      final next = UpNextLyrics(songKey: 'b', title: 'Next song', artist: 'Someone else', sheet: _sheet('next'));
      final handoff = upNextTimingFor(_sheet('this').rows, next, _durationMs)!.handoffAtMs;
      host.at(handoff - 3000);
      await tester.pumpWidget(host.view(title: title == null ? null : 'This song', upNext: next));
      await tester.pumpAndSettle();
      host.at(handoff + 50);
      await tester.pumpAndSettle();
      final parked = [host.top('next line 0'), host.top('next line 5')];
      final card = title == null ? null : (host.top('Next song'), _alpha(tester, 'Next song'));
      // The song changes: its own list is where the staged one left it, from its first frame on.
      host.at(0);
      await tester.pumpWidget(host.view(song: 'b', title: title, lyrics: LyricsReady(_sheet('next'))));
      for (var i = 0; i < 30; i++) {
        expect(host.top('next line 0'), closeTo(parked[0], 0.5));
        expect(host.top('next line 5'), closeTo(parked[1], 0.5));
        if (card != null) {
          expect(host.top('Next song'), closeTo(card.$1, 0.5));
          expect(_alpha(tester, 'Next song'), closeTo(card.$2, 0.02));
        }
        await tester.pump(const Duration(milliseconds: 16));
      }
    });
  }

  // The line, its keys and its doodle in a large text size: the block under the card grows, the page scrolls.
  for (final (size, keys) in const [
    (Size(360, 420), false),
    (Size(500, 220), false),
    (Size(380, 500), true),
    (Size(280, 600), true),
  ]) {
    testWidgets('should_growUnderTheCard_when_textIsLarge_$size', (tester) async {
      tester.view.physicalSize = size;
      tester.view.devicePixelRatio = 1;
      tester.platformDispatcher.textScaleFactorTestValue = 2;
      addTearDown(tester.view.reset);
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final host = _Host(tester)..at(0);
      final session = !keys
          ? null
          : Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                FilledButton.tonal(onPressed: () {}, child: const Text('Search lyrics')),
                TextButton(onPressed: () {}, child: const Text('Add lyrics')),
              ],
            );
      Widget none(LyricsState lyrics) =>
          host.view(lyrics: lyrics, emptyKeys: session, emptyKeysReserve: keys ? 60 : 0);
      await tester.pumpWidget(none(const LyricsReady(LyricSheet.empty)));
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
      expect(host.top('No lyrics available'), greaterThan(tester.getRect(find.text('Someone')).bottom - 0.5));
      if (keys) {
        await tester.ensureVisible(find.text('Add lyrics'));
        await tester.pumpAndSettle();
        expect(find.text('Add lyrics').hitTestable(), findsOneWidget);
      }
      // Lyrics found: the block fades out under them, in no less room.
      await tester.pumpWidget(none(LyricsReady(_sheet('this'))));
      await tester.pump(const Duration(milliseconds: 16));
      expect(find.text('No lyrics available'), findsOneWidget);
      expect(tester.takeException(), isNull);
      await tester.pumpAndSettle();
      expect(find.text('No lyrics available'), findsNothing);
    });
  }

  for (final showing in [true, false]) {
    for (final late in [true, false]) {
      final when = late ? 'afterItParked' : 'asItParks';
      testWidgets('should_swapInPlace_when_translations${showing ? 'Shown' : 'Hidden'}_$when', (tester) async {
        final host = _Host(tester);
        final next = UpNextLyrics(songKey: 'b', title: 'Next song', artist: 'Someone else', sheet: _sheet('next'));
        final handoff = upNextTimingFor(_sheet('this').rows, next, _durationMs)!.handoffAtMs;
        Widget view(bool translation) => host.view(
          lyrics: LyricsReady(_sheet('this', translated: true)),
          upNext: next,
          translation: translation,
        );
        host.at(handoff - 3000);
        await tester.pumpWidget(view(!showing));
        await tester.pumpAndSettle();
        if (late) {
          host.at(handoff + 50);
          await tester.pumpAndSettle();
          final parked = host.top('Next song');
          await tester.pumpWidget(view(showing));
          for (var i = 0; i < 130; i++) {
            await tester.pump(const Duration(milliseconds: 16));
            expect(host.top('Next song'), closeTo(parked, 0.5), reason: 'frame $i');
          }
        } else {
          // The song's last line hands over while its translations are still moving.
          await tester.pumpWidget(view(showing));
          await tester.pump(const Duration(milliseconds: 48));
          host.at(handoff + 50);
          // The time left of the song.
          for (var i = 0; i < 80; i++) {
            await tester.pump(const Duration(milliseconds: 16));
          }
        }
        final left = host.top('Next song');
        host.at(0);
        await tester.pumpWidget(host.view(song: 'b', title: 'Next song', lyrics: LyricsReady(_sheet('next'))));
        await tester.pumpAndSettle();
        expect(left, closeTo(host.top('Next song'), 1));
      });
    }
  }

  for (final (name, size, expand) in const [
    ('phone', Size(412, 915), true),
    ('tabletColumn', Size(800, 1280), true),
    ('sidePanel', Size(1280, 800), true),
    ('dualPane', Size(1280, 800), false),
    ('landscape', Size(851, 393), false),
  ]) {
    testWidgets('should_openOnTheCardAndStageTheNextSong_in_$name', (tester) async {
      tester.view.physicalSize = size;
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final lyrics = SyncedLyrics([for (var i = 0; i < 30; i++) LyricLine(i * 4000, 'line $i')]);
      final controller = NowPlayingOverlayController(vsync: tester);
      addTearDown(controller.dispose);
      final info = YoinWindowInfo(size.width, size.height);
      controller.window = info;
      controller.height = size.height;
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            ...nowPlayingOverrides(
              controller: NowPlayingFakeController(playingState(nowPlayingTracks(2))),
              source: NowPlayingFakeSource(lyrics: {'t0': lyrics, 't1': lyrics}),
            ),
            upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
          ],
          child: MaterialApp(
            home: YoinWindowScope(
              info: info,
              child: Material(
                child: NowPlayingOverlayScope(
                  controller: controller,
                  child: NowPlayingScreen(controller: controller),
                ),
              ),
            ),
          ),
        ),
      );
      controller.openPlayer();
      await tester.pump();
      if (expand) controller.expandStage();
      if (name == 'dualPane') controller.toggleFullscreen();
      for (var i = 0; i < 60; i++) {
        await tester.pump(const Duration(milliseconds: 16));
      }
      expect(tester.takeException(), isNull);
      final list = find.byWidgetPredicate((w) => w is LyricsView && w.mode == LyricsListMode.full);
      expect(list, findsOneWidget);
      final view = tester.widget<LyricsView>(list);
      expect((view.title, view.artist), ('Song 0', 'Artist 0'));
      expect(find.descendant(of: list, matching: find.text('Song 0')), findsOneWidget);
      expect(view.upNext?.title, 'Song 1');
      expect(view.durationMs, isNotNull);
    });
  }
}
