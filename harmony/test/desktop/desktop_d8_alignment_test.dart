// HarmonyOS desktop alignment with D8 & YOI-141:
// 1. Rating completion snackbar: score cookie badge + track title with a11y readout (no "已评" / "·").
// 2. Unified DesktopTip hover bubble: action label left + light keycaps right (no "·"), reduced motion.
// 3. AlbumDesktopPage one-time 3 s bottom floating pill persisted via keyValueStoreProvider, reduced motion.
// 4. DesktopStrings Chinese/English copy and Library terminology ("播放列表", "艺术家", "暂无内容").
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_rate_hold.dart';
import 'package:yoin/desktop/desktop_strings.dart';
import 'package:yoin/desktop/desktop_tip.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/album_detail_view_model.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/app_chrome.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';

import 'desktop_harness.dart';

void main() {
  group('DesktopStrings D8 & YOI-141 copy', () {
    test('should_matchZhCopyAndGlossary_withNoMiddleDotsOrLegacyTerms', () {
      const s = DesktopStrings.forLanguage(chinese: true);
      expect(s.likeHold, '喜欢\n长按添加到播放列表');
      expect(s.unlikeHold, '取消喜欢\n长按添加到播放列表');
      expect(s.barScore('8.6'), '你的评分 8.6\n长按评分或清除');
      expect(s.barNotRated, '未评分\n长按评分');
      expect(s.snackRatedBadge('8.6'), '评分 8.6 / 10');
      expect(s.albumHint, '轻点以查看剪贴簿，双击以播放，右键点按以查看更多');
      expect(s.libraryEmpty, '暂无内容');
      expect(s.filterPlaylists, '播放列表');
      expect(s.filterArtists, '艺术家');
      expect(s.kindPlaylist, '播放列表');
      expect(s.kindArtist, '艺术家');

      final all = [
        s.likeHold,
        s.unlikeHold,
        s.barScore('8.6'),
        s.barNotRated,
        s.snackRatedBadge('8.6'),
        s.albumHint,
        s.libraryEmpty,
        s.filterPlaylists,
        s.filterArtists,
        s.kindPlaylist,
        s.kindArtist,
      ];
      for (final text in all) {
        expect(text, isNot(contains('·')));
        expect(text, isNot(contains('已评')));
        expect(text, isNot(contains('歌单')));
        expect(text, isNot(contains('艺人')));
      }
    });

    test('should_matchEnCopy_withNoMiddleDots', () {
      const s = DesktopStrings.forLanguage(chinese: false);
      expect(s.likeHold, 'Like\nLong-press to add to a playlist');
      expect(s.unlikeHold, 'Unlike\nLong-press to add to a playlist');
      expect(s.barScore('8.6'), 'Your score 8.6\nLong-press to rate or clear');
      expect(s.barNotRated, 'Not rated\nLong-press to rate');
      expect(s.snackRatedBadge('8.6'), 'Rated 8.6 out of 10');
      expect(s.albumHint, 'Click to open the scrapbook, double-click to play, right-click for more');
      expect(s.libraryEmpty, 'Nothing here yet');
      expect(s.filterPlaylists, 'Playlists');
      expect(s.filterArtists, 'Artists');
      expect(s.kindPlaylist, 'Playlist');
      expect(s.kindArtist, 'Artist');

      for (final text in [s.likeHold, s.unlikeHold, s.barScore('8.6'), s.barNotRated, s.snackRatedBadge('8.6'), s.albumHint]) {
        expect(text, isNot(contains('·')));
      }
    });
  });

  group('Score badge snackbar', () {
    testWidgets('should_showScoreBadgeAndTitleWithZhSemantics_when_ratedInChineseDesktop', (tester) async {
      final app = await pumpDesktopApp(tester, lang: 'zh');
      final ring = find.byKey(const ValueKey('desktop-bar-ring'));
      final ringRect = tester.getRect(ring);
      final gesture = await tester.startGesture(
        ringRect.center,
        kind: PointerDeviceKind.mouse,
        buttons: kPrimaryMouseButton,
      );
      await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 40));
      await desktopFrames(tester, 6);
      final target = ringRect.topLeft +
          Offset(
            DesktopRateGeometry.ring / 2 + 16,
            DesktopRateGeometry.barBottom - (8.6 + 0.02) / 10 * DesktopShellTokens.rateBarHeight,
          );
      for (var i = 0; i < 6; i++) {
        await gesture.moveTo(target + Offset(0, (5 - i) * 4.0));
        await tester.pump(const Duration(milliseconds: 16));
      }
      await desktopFrames(tester, 10);
      await gesture.up();
      await desktopFrames(tester, 20);

      final snackbar = find.byType(YoinSnackbar);
      expect(snackbar, findsOneWidget);
      final badge = find.descendant(of: snackbar, matching: find.byKey(const ValueKey('snackbar-score-badge')));
      expect(badge, findsOneWidget);
      expect(find.descendant(of: badge, matching: find.text('8.6')), findsOneWidget);
      expect(find.descendant(of: snackbar, matching: find.text('Satellites')), findsOneWidget);
      expect(find.descendant(of: snackbar, matching: find.bySemanticsLabel('评分 8.6 / 10')), findsOneWidget);
      expect(find.textContaining('已评'), findsNothing);
      expect(find.textContaining('·'), findsNothing);

      await finishDesktopApp(tester, app);
    });
  });

  group('DesktopTip shortcut hover bubbles', () {
    setUp(DesktopTip.resetWarmthForTest);

    testWidgets('should_renderLabelAndLightKeycapsWithoutMiddleDot_when_hoveringShortcutKeys', (tester) async {
      final app = await pumpDesktopApp(tester, lang: 'zh');
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      await mouse.addPointer(location: Offset.zero);
      await tester.pump();

      Future<void> expectHoverTip(Finder target, String label, List<String> keys) async {
        await mouse.moveTo(tester.getCenter(target));
        await tester.pump(const Duration(milliseconds: DesktopShellTokens.tipDelayMs + 40));
        await desktopFrames(tester, 8);
        final bubble = find.byType(DesktopTipBubble);
        expect(bubble, findsOneWidget, reason: 'bubble should appear for $label');
        expect(tester.getSize(bubble).height, lessThan(48), reason: 'bubble must stay compact vertically');
        expect(find.descendant(of: bubble, matching: find.text(label)), findsOneWidget);
        final capTexts = tester
            .widgetList<DesktopTipKeyCap>(find.descendant(of: bubble, matching: find.byType(DesktopTipKeyCap)))
            .map((c) => c.text)
            .toList();
        expect(capTexts, keys);
        expect(find.descendant(of: bubble, matching: find.textContaining('·')), findsNothing);
        await mouse.moveTo(Offset.zero);
        await tester.pump();
        expect(find.byType(DesktopTipBubble), findsNothing, reason: 'bubble hides on exit');
      }

      // Bottom bar keys: Focus (Ctrl L), Write a note (Ctrl N), Shuffle (Ctrl Alt S), Cover panel (Ctrl ⇧ P).
      await expectHoverTip(find.bySemanticsLabel('聚焦'), '聚焦', ['Ctrl', 'L']);
      await expectHoverTip(find.bySemanticsLabel('写笔记'), '写笔记', ['Ctrl', 'N']);
      await expectHoverTip(find.byKey(const ValueKey('desktop-bar-shuffle')), '随机播放', ['Ctrl', 'Alt', 'S']);
      await expectHoverTip(find.byKey(const ValueKey('desktop-bar-cover')), '打开歌词、关于和笔记', ['Ctrl', '⇧', 'P']);

      // Rail expand (Ctrl B), then open panel to verify Full screen (Ctrl 2) and Collapse (Ctrl B).
      await expectHoverTip(find.byKey(const ValueKey('desktop-rail-expand')), '展开资料库', ['Ctrl', 'B']);
      await tester.tap(find.byKey(const ValueKey('desktop-rail-expand')));
      await desktopFrames(tester, 40);
      await expectHoverTip(find.byKey(const ValueKey('desktop-library-full-screen')), '全屏', ['Ctrl', '2']);
      await expectHoverTip(find.byKey(const ValueKey('desktop-library-collapse')), '收起资料库', ['Ctrl', 'B']);

      await finishDesktopApp(tester, app);
    });

    testWidgets('should_showAndHideInstantlyWithoutAnimation_when_disableAnimationsIsTrue', (tester) async {
      await tester.pumpWidget(
        MediaQuery(
          data: const MediaQueryData(disableAnimations: true),
          child: MaterialApp(
            theme: yoinTheme(Brightness.dark),
            home: const Scaffold(
              body: Center(
                child: DesktopTip(
                  label: '聚焦',
                  shortcut: 'Ctrl L',
                  child: SizedBox(key: ValueKey('tip-target'), width: 40, height: 40),
                ),
              ),
            ),
          ),
        ),
      );
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      await mouse.addPointer(location: Offset.zero);
      await mouse.moveTo(tester.getCenter(find.byKey(const ValueKey('tip-target'))));
      await tester.pump(const Duration(milliseconds: DesktopShellTokens.tipDelayMs + 10));
      expect(find.byType(DesktopTipBubble), findsOneWidget);
      // Reduced motion: bubble is rendered directly without Transform.scale/Opacity animation wrapper.
      expect(
        find.descendant(of: find.byType(DesktopTipBubble), matching: find.byType(Transform)),
        findsNothing,
      );
      await mouse.moveTo(Offset.zero);
      await tester.pump();
      expect(find.byType(DesktopTipBubble), findsNothing);
    });
  });

  group('AlbumDesktopPage first-visit 3 s hint', () {
    testWidgets('should_showOnceFor3sAndPersist_when_openingNonEmptyAlbum', (tester) async {
      final app = await pumpDesktopApp(tester, lang: 'zh');
      final store = app.container.read(keyValueStoreProvider) as InMemoryStore;
      expect(store.values[AlbumDesktopPage.hintShownKey], isNull);

      fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
      await desktopFrames(tester, 20);
      expect(find.byType(AlbumDesktopPage), findsOneWidget);
      final hint = find.byKey(const ValueKey('desktop-album-hint'));
      expect(hint, findsOneWidget);
      expect(
        find.descendant(of: hint, matching: find.text('轻点以查看剪贴簿，双击以播放，右键点按以查看更多')),
        findsOneWidget,
      );
      expect(store.values[AlbumDesktopPage.hintShownKey], '1');

      // Auto-dismisses after 3 s.
      await tester.pump(const Duration(milliseconds: DesktopShellTokens.albumHintMs + 100));
      await desktopFrames(tester, 30);
      expect(hint, findsNothing);

      // Navigating back and reopening the album does not repeat the hint.
      await tester.tap(find.byTooltip('返回').first);
      await desktopFrames(tester, 30);
      expect(find.byType(AlbumDesktopPage), findsNothing);
      fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
      await desktopFrames(tester, 20);
      expect(find.byType(AlbumDesktopPage), findsOneWidget);
      expect(find.byKey(const ValueKey('desktop-album-hint')), findsNothing);
      expect(find.text('轻点以查看剪贴簿，双击以播放，右键点按以查看更多'), findsNothing);

      await finishDesktopApp(tester, app);
    });

    testWidgets('should_notShowHint_when_albumHasNoTracks', (tester) async {
      final store = InMemoryStore();
      final emptyAlbum = Album(id: MediaId.subsonic('empty-al'), name: 'Empty', artist: 'Nobody');
      final content = AlbumDetailContent(emptyAlbum);
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            keyValueStoreProvider.overrideWithValue(store),
            activeSourceProvider.overrideWith((ref) async => null),
          ],
          child: MaterialApp(
            locale: const Locale('zh'),
            theme: yoinTheme(Brightness.dark),
            home: Scaffold(
              body: AlbumDesktopPage(state: content, coverUrl: null, artistLinkTap: null),
            ),
          ),
        ),
      );
      await desktopFrames(tester, 15);
      expect(find.byKey(const ValueKey('desktop-album-hint')), findsNothing);
      expect(store.values[AlbumDesktopPage.hintShownKey], isNull);
    });

    testWidgets('should_snapHintInAndOut_when_disableAnimationsIsTrue', (tester) async {
      tester.platformDispatcher.accessibilityFeaturesTestValue = const FakeAccessibilityFeatures(
        disableAnimations: true,
      );
      addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
      final app = await pumpDesktopApp(tester, lang: 'zh');
      fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
      await desktopFrames(tester, 10);
      final hint = find.byKey(const ValueKey('desktop-album-hint'));
      expect(hint, findsOneWidget);
      await tester.pump(const Duration(milliseconds: DesktopShellTokens.albumHintMs + 10));
      expect(hint, findsNothing);
      await finishDesktopApp(tester, app);
    });
  });

  group('Library panel Chinese terminology', () {
    testWidgets('should_showCanonicalTermsAndEmptyCopy_when_libraryPanelOpenInChinese', (tester) async {
      final app = await pumpDesktopApp(tester, lang: 'zh');
      await tester.tap(find.byKey(const ValueKey('desktop-rail-expand')));
      await desktopFrames(tester, 40);

      final panel = find.byKey(const ValueKey('desktop-library-panel'));
      expect(panel, findsOneWidget);
      expect(find.descendant(of: panel, matching: find.text('播放列表')), findsWidgets);
      expect(find.descendant(of: panel, matching: find.text('艺术家')), findsOneWidget);
      expect(find.descendant(of: panel, matching: find.text('歌单')), findsNothing);
      expect(find.descendant(of: panel, matching: find.text('艺人')), findsNothing);

      // Search for a query nothing matches -> says so, not that the library is empty.
      await tester.tap(find.byKey(const ValueKey('desktop-library-search')));
      await desktopFrames(tester, 10);
      await tester.enterText(find.byKey(const ValueKey('desktop-library-search-field')), 'zzzz-no-match');
      await desktopFrames(tester, 10);
      expect(find.descendant(of: panel, matching: find.text('未找到结果')), findsOneWidget);
      expect(find.descendant(of: panel, matching: find.text('暂无内容')), findsNothing);
      expect(find.descendant(of: panel, matching: find.text('这里还什么都没有')), findsNothing);

      await finishDesktopApp(tester, app);
    });
  });
}
