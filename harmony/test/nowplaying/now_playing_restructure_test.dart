// Now Playing's restructure (Android PRs #377 / #382 / #383, owner 2026-11-27) on HarmonyOS: the
// expectations of Android's NowPlayingP0LayoutTest, NowPlayingSingleColumnTest and NowPlayingTwoColumnTest
// (915 × 412, 851 × 393, 740 × 360, 568 × 320) replayed against the Flutter player.
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/about_logic.dart';
import 'package:yoin/nowplaying/about_widgets.dart';
import 'package:yoin/nowplaying/lyric_idle_hint.dart';
import 'package:yoin/nowplaying/lyrics_view.dart';
import 'package:yoin/nowplaying/now_playing_chrome.dart';
import 'package:yoin/nowplaying/now_playing_presentation.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_spine.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/rating_and_heart.dart';
import 'package:yoin/nowplaying/stage_tabs.dart';
import 'package:yoin/nowplaying/transport.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/explicit_badge.dart';

import '../support/nowplaying_fakes.dart';

Future<NowPlayingOverlayController> _pump(
  WidgetTester tester,
  Size size, {
  EdgeInsets padding = EdgeInsets.zero,
  String title = 'Song',
  String line = 'line',
  ContentRating? rating,
  Brightness brightness = Brightness.light,
}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  tester.view.padding = FakeViewPadding(
    left: padding.left,
    top: padding.top,
    right: padding.right,
    bottom: padding.bottom,
  );
  addTearDown(tester.view.reset);
  final tracks = [
    for (var i = 0; i < 2; i++)
      Track(
        id: MediaId.subsonic('t$i'),
        title: '$title $i',
        artist: 'Artist $i',
        album: 'Album',
        durationSec: 200,
        contentRating: rating,
      ),
  ];
  final playback = NowPlayingFakeController(playingState(tracks));
  final source = NowPlayingFakeSource(
    lyrics: {
      't0': SyncedLyrics([for (var i = 0; i < 30; i++) LyricLine(i * 4000, '$line $i')]),
    },
  );
  final controller = NowPlayingOverlayController(vsync: tester);
  addTearDown(controller.dispose);
  final info = YoinWindowInfo(size.width, size.height);
  controller.window = info;
  controller.height = size.height;
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        ...nowPlayingOverrides(controller: playback, source: source),
        upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
      ],
      child: MaterialApp(
        theme: ThemeData(brightness: brightness),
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
  await _settle(tester);
  return controller;
}

Future<void> _settle(WidgetTester tester) async {
  // Marquees and the wave never settle: pump a fixed time.
  for (var i = 0; i < 60; i++) {
    await tester.pump(const Duration(milliseconds: 16));
  }
}

final _cover = find.byKey(const ValueKey('np-stage-cover'));
final _previous = find.bySemanticsLabel('Skip previous');
final _topBarTabs = find.byKey(const ValueKey('np-topbar-tabs'));
final _play = find.byKey(const ValueKey('np-transport-play'));
final _window = find.byKey(const ValueKey('np-lyrics-window'));

/// The shown line's centre is as far under the cover as above PLAY, and its neighbours are drawn clear.
void _expectOneLineCentred(WidgetTester tester, Size size, {String line = 'line 0'}) {
  final tag = '${size.width.toInt()}×${size.height.toInt()}';
  expect(find.byType(LyricIdleHint), findsOneWidget, reason: '$tag folds to one line');
  expect(tester.widget<LyricIdleHint>(find.byType(LyricIdleHint)).enabled, isTrue, reason: '$tag folds to one line');
  final cover = tester.getRect(_cover);
  final shown = tester.getRect(find.descendant(of: _window, matching: find.text(line)));
  final play = tester.getRect(_play.first);
  final above = shown.center.dy - cover.bottom;
  final below = play.top - shown.center.dy;
  expect(above, greaterThan(0), reason: '$tag: air under the cover');
  expect((above - below).abs(), lessThan(1.5), reason: '$tag: above $above, below $below');
  // Alone: every other line in the window is drawn clear.
  for (final other in ['line 1', 'line 4', 'line 6']) {
    if (other == line) continue;
    final found = find.descendant(of: _window, matching: find.text(other));
    if (found.evaluate().isEmpty) continue;
    final opacity = tester.widget<Opacity>(find.ancestor(of: found, matching: find.byType(Opacity)).first).opacity;
    expect(opacity, 0, reason: '$tag: $other hidden');
  }
}

void main() {
  testWidgets('should_setTheArtistRightAfterTheTitle_when_theyShareARow', (tester) async {
    await _pump(tester, const Size(434, 670));
    final title = tester.getRect(find.text('Song 0'));
    final artist = tester.getRect(find.text('Artist 0'));
    expect(artist.left, greaterThan(title.left));
    expect(artist.right, lessThan(434 - 24 - 20), reason: 'not at the far end of the row');
    expect(tester.takeException(), isNull);
  });

  testWidgets('should_keepTheArtistOnTheTitlesBaseline_when_theTitleScrolls', (tester) async {
    await _pump(tester, const Size(434, 670));
    final still = tester.getRect(find.text('Artist 0'));
    await tester.pumpWidget(const SizedBox());
    await _pump(tester, const Size(434, 670), title: 'A title far too long for its row');
    final beside = tester.getRect(find.text('Artist 0'));
    expect(beside.left, greaterThan(still.left), reason: 'the title fills its room');
    expect(beside.top, closeTo(still.top, 0.5));
  });

  testWidgets('should_setTheArtistAfterTheExplicitBadge_when_theSongIsExplicit', (tester) async {
    await _pump(tester, const Size(434, 670), title: 'Sun', rating: ContentRating.explicit);
    final badge = tester.getRect(find.byType(ExplicitBadge));
    final artist = tester.getRect(find.text('Artist 0'));
    expect(artist.left - badge.right, inInclusiveRange(NowPlayingTokens.heroOneLineGap - 2, 24));
  });

  testWidgets('should_endTheOneLineLyricInAnEllipsis_when_itIsTooLong', (tester) async {
    await _pump(tester, const Size(434, 670));
    final short = tester.getSize(find.descendant(of: _window, matching: find.text('line 0')));
    await tester.pumpWidget(const SizedBox());
    const long = 'Hold on to every word I never said when the evening came';
    await _pump(tester, const Size(434, 670), line: long);
    final shown = find.descendant(of: _window, matching: find.text('$long 0'));
    expect(tester.getSize(shown).height, short.height, reason: 'one row, as the row is high enough for');
    expect(tester.widget<Text>(shown).overflow, TextOverflow.ellipsis);
    final (line, window) = (tester.getRect(shown), tester.getRect(_window));
    expect(line.top, greaterThanOrEqualTo(window.top));
    expect(line.bottom, lessThanOrEqualTo(window.bottom));
  });

  for (final brightness in Brightness.values) {
    testWidgets('should_inkTheSpineForItsRoom_when_${brightness.name}', (tester) async {
      await _pump(tester, const Size(434, 670), brightness: brightness);
      final text = find.descendant(of: find.byType(NowPlayingSpine), matching: find.byType(Text));
      final colors = Theme.of(tester.element(text.first)).colorScheme;
      expect(
        tester.widget<Text>(text.first).textSpan!.style!.color,
        brightness == Brightness.dark ? colors.onSurface : colors.onSurfaceVariant,
      );
    });
  }

  group('dense two columns (phone landscape)', () {
    for (final size in const [Size(915, 412), Size(851, 393), Size(740, 360), Size(568, 320)]) {
      testWidgets('should_layTheDenseTwoColumns_when_${size.width.toInt()}x${size.height.toInt()}', (tester) async {
        final controller = await _pump(tester, size);
        expect(controller.frame.presentation, NowPlayingPresentation.landscape);
        expect(tester.takeException(), isNull, reason: 'nothing overflows');
        // The cover leads the left column, the rating column (bar + heart) at its right.
        final cover = tester.getRect(_cover);
        final rating = tester.getRect(find.byType(RatingSlider));
        expect(rating.left, greaterThan(cover.right));
        expect(rating.top, closeTo(cover.top, 1));
        expect(find.byType(FavoriteHeart), findsOneWidget);
        // The controls always under the cover: the progress row, then one row of 48 keys.
        final previous = tester.getRect(_previous);
        expect(previous.top, greaterThan(cover.bottom));
        expect(previous.height, closeTo(NowPlayingChrome.denseControlSize, 0.5));
        final elapsed = tester.getRect(find.text('0:00'));
        expect(
          elapsed.bottom,
          lessThanOrEqualTo(previous.top),
          reason: 'the times sit beside the wave, above the keys',
        );
        // The left column is resolveDenseTwoColumn's width: at least the keys' 272, at most 46 % of the row.
        expect(cover.left, closeTo(NowPlayingChrome.denseFramePadding, 0.5));
        final left = rating.right - cover.left;
        expect(left, lessThanOrEqualTo(math.max(NowPlayingChrome.denseTransportMin, math46(size.width)) + 0.5));
        final transport = tester.getRect(find.byType(TransportControls));
        expect(
          transport.width - 2 * NowPlayingTokens.columnPadding,
          greaterThanOrEqualTo(NowPlayingChrome.denseTransportMin),
        );
        // The right column: back, Lyrics / About / Note and queue / devices; the lyric keys at its foot.
        final back = tester.getRect(find.byKey(const ValueKey('np-dense-back')));
        expect(back.left, greaterThan(transport.right - NowPlayingTokens.columnPadding));
        expect(back.size, const Size.square(NowPlayingChrome.denseTopRowHeight));
        expect(find.byKey(const ValueKey('np-dense-tabs')), findsOneWidget);
        final select = tester.getRect(find.byKey(const ValueKey('lyrics-tool-select')));
        expect(select.height, closeTo(NowPlayingChrome.denseControlSize, 0.5));
        expect(select.width, greaterThanOrEqualTo(NowPlayingChrome.lyricsKeyMinWidth));
        expect(select.bottom, greaterThan(size.height - 80));
      });
    }

    testWidgets('should_dropTheTabsToASecondLine_when_theTopRowCantHoldThem', (tester) async {
      await _pump(tester, const Size(568, 320));
      final back = tester.getRect(find.byKey(const ValueKey('np-dense-back')));
      final tabs = tester.getRect(find.byKey(const ValueKey('np-dense-tabs')));
      expect(tabs.top, greaterThanOrEqualTo(back.bottom), reason: 'a second line under the back arrow');
      await _pump(tester, const Size(915, 412));
      final back2 = tester.getRect(find.byKey(const ValueKey('np-dense-back')));
      final tabs2 = tester.getRect(find.byKey(const ValueKey('np-dense-tabs')));
      expect(tabs2.center.dy, closeTo(back2.center.dy, 1), reason: 'one line where it fits');
    });

    testWidgets('should_haveNoExpandedStage_when_landscape', (tester) async {
      final controller = await _pump(tester, const Size(851, 393));
      controller.expandStage();
      await _settle(tester);
      expect(find.byType(StageTabs), findsNothing, reason: 'no tab group: the page is always present');
      expect(tester.takeException(), isNull);
    });

    testWidgets('should_foldTheKeysAway_when_focusIsLeftIdle', (tester) async {
      final controller = await _pump(tester, const Size(851, 393));
      final rest = tester.getSize(_cover).height;
      await tester.tap(_cover);
      await _settle(tester);
      expect(controller.stage, NowPlayingStage.immersive);
      // Focus: the rating steps away, the cover grows into its room (here the height already caps it).
      expect(tester.getSize(_cover).height, greaterThanOrEqualTo(rest - 0.5));
      expect(tester.takeException(), isNull);
    });
  });

  group('single column', () {
    // Android b0c575d / 5c2fe76 (owner 2026-11-30): the top bar's tabs come and go with the docked cover.
    for (final size in const [Size(360, 640), Size(475, 751)]) {
      testWidgets('should_bringTheTopBarTabsOnlyWithTheExpandedPage_when_${size.width.toInt()}x'
          '${size.height.toInt()}FoldsToOneLine', (tester) async {
        final controller = await _pump(tester, size, padding: const EdgeInsets.only(top: 24, bottom: 16));
        expect(_topBarTabs, findsNothing, reason: 'none at rest');
        controller.expandStage();
        // Mid-way in: rising with the docked cover, not yet at full alpha.
        await tester.pump(const Duration(milliseconds: 16));
        await tester.pump(const Duration(milliseconds: 48));
        final rising = controller.detail.value;
        expect(rising, inExclusiveRange(0.0, 1.0));
        expect(_topBarTabs, findsOneWidget);
        expect(
          tester.widget<Opacity>(find.ancestor(of: _topBarTabs, matching: find.byType(Opacity)).first).opacity,
          closeTo(rising, 0.02),
        );
        await _settle(tester);
        expect(controller.stage, NowPlayingStage.expanded);
        expect(_topBarTabs, findsOneWidget, reason: 'expanded: no 52 tab group');
        await tester.tap(find.descendant(of: _topBarTabs, matching: find.text('About')));
        await _settle(tester);
        expect(find.byType(AboutPane), findsOneWidget);
        // Collapsing takes them away; on the way out they take no taps.
        controller.stepBackStage();
        await tester.pump(const Duration(milliseconds: 16));
        await tester.pump(const Duration(milliseconds: 32));
        if (_topBarTabs.evaluate().isNotEmpty) {
          expect(
            tester
                .widget<IgnorePointer>(find.ancestor(of: _topBarTabs, matching: find.byType(IgnorePointer)).first)
                .ignoring,
            isTrue,
          );
        }
        await _settle(tester);
        expect(controller.stage, NowPlayingStage.compact);
        expect(_topBarTabs, findsNothing);
        expect(tester.takeException(), isNull);
      });
    }

    // Android a56df33 (owner 2026-11-30): the resting one-line lyric sits midway between the cover's
    // bottom edge and the PLAY row's top edge, alone.
    for (final size in const [Size(360, 640), Size(475, 751), Size(411, 731)]) {
      testWidgets('should_centreTheOneLineLyric_when_a${size.width.toInt()}x${size.height.toInt()}PhoneRests', (
        tester,
      ) async {
        final controller = await _pump(tester, size, padding: const EdgeInsets.only(top: 24, bottom: 16));
        expect(controller.frame.presentation, NowPlayingPresentation.phone);
        _expectOneLineCentred(tester, size);
      });
    }

    testWidgets('should_centreTheOneLineLyric_when_theNarrowPanelRests', (tester) async {
      final controller = await _pump(
        tester,
        const Size(1000, 600),
        padding: const EdgeInsets.only(top: 24, bottom: 24),
      );
      expect(controller.frame.presentation, NowPlayingPresentation.panel);
      _expectOneLineCentred(tester, const Size(1000, 600));
    });

    testWidgets('should_keepTheOneLineLyricCentred_when_theSongMovesOn', (tester) async {
      await _pump(tester, const Size(475, 751), padding: const EdgeInsets.only(top: 24, bottom: 16));
      ProviderScope.containerOf(tester.element(find.byType(NowPlayingScreen)))
          .read(playheadProvider.notifier)
          .update(Playhead(entryId: 'e0', positionMs: 21000, sampledAtMs: DateTime.now().millisecondsSinceEpoch));
      await _settle(tester);
      _expectOneLineCentred(tester, const Size(475, 751), line: 'line 5');
    });

    testWidgets('should_keepTheTabGroup_when_aTallPhoneExpands', (tester) async {
      final controller = await _pump(tester, const Size(393, 852), padding: const EdgeInsets.only(top: 36, bottom: 24));
      expect(_topBarTabs, findsNothing);
      controller.expandStage();
      await _settle(tester);
      expect(_topBarTabs, findsNothing);
      expect(find.byType(StageTabs), findsOneWidget);
    });

    testWidgets('should_setTheTimesUnderTheWave_when_singleColumnAtAnyWidth', (tester) async {
      await _pump(tester, const Size(412, 915), padding: const EdgeInsets.only(top: 36, bottom: 24));
      final previous = tester.getRect(_previous);
      final elapsed = tester.getRect(find.text('0:00'));
      expect(elapsed.top, greaterThan(previous.bottom - 1));
    });

    testWidgets('should_neverPutTheLyricToolsOnTheRestingTabRow_when_enlarged', (tester) async {
      // A foldable's inner screen, full: the enlarged column at rest has only the text tabs.
      final controller = await _pump(tester, const Size(690, 840));
      if (controller.frame.presentation == NowPlayingPresentation.panel) controller.toggleFullscreen();
      await _settle(tester);
      expect(find.byKey(const ValueKey('lyrics-tool-select')), findsNothing);
      expect(find.byType(RatingSlider), findsOneWidget);
      expect(tester.getSize(find.byType(RatingSlider)).width, lessThanOrEqualTo(NowPlayingChrome.ratingColumn));
    });

    testWidgets('should_orderTheLyricKeysWithSelectLast_when_expanded', (tester) async {
      final controller = await _pump(tester, const Size(393, 852));
      controller.expandStage();
      await _settle(tester);
      final keys = [
        for (final k in ['search', 'translate', 'recenter', 'select'])
          tester.getRect(find.byKey(ValueKey('lyrics-tool-$k'))).left,
      ];
      expect(keys, orderedEquals([...keys]..sort()));
      // The expanded list alone opens on the title card (YOI-48 took back 2026-11-27's "no card").
      final lists = tester.widgetList<LyricsView>(find.byType(LyricsView));
      expect(lists.every((v) => (v.title != null) == (v.mode == LyricsListMode.full)), isTrue);
    });

    testWidgets('should_hideTheRatingNumberAtRest_when_theBarIsShort', (tester) async {
      await _pump(tester, const Size(360, 640));
      final bar = tester.getSize(find.byType(RatingSlider));
      expect(bar.height, lessThan(NowPlayingChrome.ratingLabelMinVertical));
    });
  });

  testWidgets('should_sayAboutIsEmpty_when_readyWithNothing', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Material(
          child: SongInfoDisplay(state: const AboutReady([]), onRetry: () {}, onOpenSettings: () {}),
        ),
      ),
    );
    expect(find.text('Nothing about this song yet.'), findsOneWidget);
    await tester.pumpWidget(
      MaterialApp(
        home: Material(
          child: AboutPane(state: const AboutReady([]), onRetry: () {}, onOpenSettings: () {}),
        ),
      ),
    );
    await tester.pump(const Duration(milliseconds: 500));
    expect(find.text('Nothing about this song yet.'), findsOneWidget);
  });
}

double math46(double width) => width * NowPlayingChrome.denseLeftMaxShare;
