// Now Playing's restructure (Android PRs #377 / #382 / #383, owner 2026-11-27) on HarmonyOS: the
// expectations of Android's NowPlayingP0LayoutTest, NowPlayingSingleColumnTest and NowPlayingTwoColumnTest
// (915 × 412, 851 × 393, 740 × 360, 568 × 320) replayed against the Flutter player.
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/about_logic.dart';
import 'package:yoin/nowplaying/about_widgets.dart';
import 'package:yoin/nowplaying/lyrics_view.dart';
import 'package:yoin/nowplaying/now_playing_chrome.dart';
import 'package:yoin/nowplaying/now_playing_presentation.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/rating_and_heart.dart';
import 'package:yoin/nowplaying/stage_tabs.dart';
import 'package:yoin/nowplaying/transport.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/nowplaying_fakes.dart';

Future<NowPlayingOverlayController> _pump(
  WidgetTester tester,
  Size size, {
  EdgeInsets padding = EdgeInsets.zero,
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
      Track(id: MediaId.subsonic('t$i'), title: 'Song $i', artist: 'Artist $i', album: 'Album', durationSec: 200),
  ];
  final playback = NowPlayingFakeController(playingState(tracks));
  final source = NowPlayingFakeSource(
    lyrics: {
      't0': SyncedLyrics([for (var i = 0; i < 30; i++) LyricLine(i * 4000, 'line $i')]),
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

void main() {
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
        expect(left, lessThanOrEqualTo(math46(size.width) + 0.5));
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
    testWidgets('should_carryTheTabsInTheTopBar_when_theLyricsFoldToOneLine', (tester) async {
      // 16:9: 360 × 640 folds the resting lyrics to one line.
      final controller = await _pump(tester, const Size(360, 640), padding: const EdgeInsets.only(top: 24, bottom: 16));
      expect(_topBarTabs, findsOneWidget);
      // At rest Lyrics shows selected; tapping About expands to About.
      await tester.tap(find.descendant(of: _topBarTabs, matching: find.text('About')));
      await _settle(tester);
      expect(controller.stage, NowPlayingStage.expanded);
      expect(_topBarTabs, findsOneWidget, reason: 'expanded too: no 52 tab group');
      expect(find.byType(AboutPane), findsOneWidget);
      expect(tester.takeException(), isNull);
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
      // No title card over the expanded lyrics: the title is under them already.
      final lists = tester.widgetList<LyricsView>(find.byType(LyricsView));
      expect(lists.every((v) => v.title == null), isTrue);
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
