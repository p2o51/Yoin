import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_home_header.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/memories/home_memory_pill.dart';
import 'package:yoin/theme/tokens.dart';

void main() {
  group('useDesktopShell', () {
    bool use(DesktopLayoutMode mode, {bool desktop = true, double w = 1280, double h = 800}) =>
        useDesktopShell(mode: mode, desktopWindow: desktop, width: w, height: h);

    test('should_useShell_when_autoOnADesktopWindowBigEnough', () {
      expect(use(DesktopLayoutMode.auto), isTrue);
      expect(use(DesktopLayoutMode.auto, w: 960, h: 600), isTrue);
    });

    test('should_keepTouchShell_when_autoOnATabletFullScreen', () {
      expect(use(DesktopLayoutMode.auto, desktop: false), isFalse);
    });

    test('should_useShell_when_onWithoutADesktopWindow', () {
      expect(use(DesktopLayoutMode.on, desktop: false), isTrue);
    });

    test('should_fallBackToTouchShell_when_windowSmallerThan960x600', () {
      for (final mode in [DesktopLayoutMode.auto, DesktopLayoutMode.on]) {
        expect(use(mode, w: 959), isFalse, reason: '$mode narrow');
        expect(use(mode, h: 599), isFalse, reason: '$mode short');
      }
    });

    test('should_neverUseShell_when_off', () {
      expect(use(DesktopLayoutMode.off), isFalse);
      expect(use(DesktopLayoutMode.off, w: 1920, h: 1080), isFalse);
    });

    test('should_treatCaptionedOrDesktopPlatformWindowAsDesktop_when_deciding', () {
      expect(isDesktopWindow(captionActive: true), isTrue);
      expect(isDesktopWindow(captionActive: false), isFalse);
      expect(isDesktopWindow(captionActive: false, desktopPlatform: true), isTrue);
    });

    test('should_readStoredMode_when_keyKnown', () {
      expect(DesktopLayoutMode.fromKey('On'), DesktopLayoutMode.on);
      expect(DesktopLayoutMode.fromKey('Off'), DesktopLayoutMode.off);
      expect(DesktopLayoutMode.fromKey(null), DesktopLayoutMode.auto);
      expect(DesktopLayoutMode.fromKey('nonsense'), DesktopLayoutMode.auto);
    });
  });

  group('narrow windows', () {
    test('should_narrowPanelFirst_when_windowNarrows', () {
      expect(desktopPanelWidth(1440), DesktopShellTokens.panelWidth);
      // 960 − (8 + 76 + 8) − 16 − 560 = 292.
      expect(desktopPanelWidth(960), 292);
      expect(desktopPanelWidth(700), DesktopShellTokens.panelMinWidth);
    });

    test('should_keepStageMinWidth_when_panelOpensInAnyShellWindow', () {
      for (final w in const <double>[960, 1024, 1280, 1440, 1920]) {
        expect(desktopStageWidth(w, 1), greaterThanOrEqualTo(DesktopShellTokens.stageMinWidth), reason: '$w');
      }
    });

    test('should_keepRailCollapsed_when_listLeavesStageTooNarrow', () {
      expect(desktopRailWidth(1440, expanded: true, panelOpen: false), DesktopShellTokens.railExpandedWidth);
      expect(desktopRailWidth(960, expanded: true, panelOpen: true), DesktopShellTokens.railWidth);
      expect(desktopRailWidth(1440, expanded: false, panelOpen: false), DesktopShellTokens.railWidth);
    });

    test('should_shrinkSearchToRoundKey_when_rowTooNarrow', () {
      expect(desktopSearchWidth(2000), DesktopShellTokens.searchMaxWidth);
      expect(desktopSearchWidth(1000), closeTo(320, 0.01));
      expect(desktopSearchWidth(600), isNull);
    });

    test('should_centreTitleRowOnCaption_when_windowHasCaption', () {
      final bare = desktopTitleRow(0);
      expect(bare.top, DesktopShellTokens.stripTop);
      expect(bare.height, DesktopShellTokens.stripHeight);
      final framed = desktopTitleRow(48);
      expect(framed.top, 0);
      expect(framed.height, 48);
      expect(framed.roomsTop, 48 + DesktopShellTokens.roomsGap);
      // A thin caption still fits 40 keys: the row overhangs it evenly.
      expect(desktopTitleRow(30).height, DesktopShellTokens.stripHeight - 4);
      // The row centres on the window buttons, 2 × their centre tall (a 52 strip, buttons centred at 26).
      final centred = desktopTitleRow(52, buttonsCentre: 26);
      expect(centred.top + centred.height / 2, 26);
      expect(centred.height, 52);
      expect(centred.roomsTop, 52 + DesktopShellTokens.roomsGap);
      // Buttons above the strip's middle: the row follows them, not the strip.
      final high = desktopTitleRow(52, buttonsCentre: 22);
      expect(high.top + high.height / 2, 22);
      expect(high.roomsTop, 52 + DesktopShellTokens.roomsGap);
    });

    test('should_leaveListRoom_when_scrapbookOpens', () {
      expect(desktopScrapbookWidth(1180), closeTo(1180 * DesktopShellTokens.scrapbookFraction, 0.01));
      expect(desktopScrapbookWidth(700), 700 - DesktopShellTokens.albumListMinWidth);
      expect(desktopScrapbookWidth(500), DesktopShellTokens.scrapbookFloor);
    });

    test('should_sizeTheBarsWaveAndTitle_when_windowResizes', () {
      // The wave: 20 % of the window, 200–340.
      expect(desktopBarLayout(960, tools: 4).waveWidth, DesktopShellTokens.barWaveMin);
      expect(desktopBarLayout(1280, tools: 4).waveWidth, closeTo(256, 0.01));
      expect(desktopBarLayout(2560, tools: 4).waveWidth, DesktopShellTokens.barWaveMax);
      // 1280: the slider and a full title.
      final wide = desktopBarLayout(1280, tools: 4);
      expect(wide.volumeSlider, isTrue);
      expect(wide.titleWidth, DesktopShellTokens.barTitleMax);
      // 1000: the slider stays while the title keeps its least.
      final mid = desktopBarLayout(1000, tools: 4);
      expect(mid.volumeSlider, isTrue);
      expect(mid.titleWidth, greaterThanOrEqualTo(DesktopShellTokens.barTitleMin));
      // The narrowest shell (960) still keeps both; narrower, the slider gives way first.
      expect(desktopBarLayout(960, tools: 4).volumeSlider, isTrue);
      final narrow = desktopBarLayout(900, tools: 4);
      expect(narrow.volumeSlider, isFalse);
      expect(narrow.titleWidth, greaterThan(DesktopShellTokens.barTitleMin));
    });
  });

  group('memory deck', () {
    test('should_fanAlternately_when_deeper', () {
      expect(memoryDeckAngle(0), 0);
      expect(memoryDeckAngle(1), -DesktopShellTokens.memoryDeckFanDegrees);
      expect(memoryDeckAngle(2), DesktopShellTokens.memoryDeckFanDegrees);
      expect(memoryDeckAngle(3), -2 * DesktopShellTokens.memoryDeckFanDegrees);
    });

    test('should_fillHandWithJumpBackInCovers_when_fewMemories', () {
      expect(memoryDeckCards(const HomeMemoryPillState(), const []), isEmpty);
    });
  });
}
