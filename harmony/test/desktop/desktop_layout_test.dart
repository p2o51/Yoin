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
    });

    test('should_leaveListRoom_when_scrapbookOpens', () {
      expect(desktopScrapbookWidth(1180), closeTo(1180 * DesktopShellTokens.scrapbookFraction, 0.01));
      expect(desktopScrapbookWidth(700), 700 - DesktopShellTokens.albumListMinWidth);
      expect(desktopScrapbookWidth(500), DesktopShellTokens.scrapbookFloor);
    });

    test('should_keepBarCentreReadable_when_windowResizes', () {
      expect(desktopBarCentreWidth(960), DesktopShellTokens.barCentreMin);
      expect(desktopBarCentreWidth(1280), closeTo(435.2, 0.01));
      expect(desktopBarCentreWidth(2560), DesktopShellTokens.barCentreMax);
    });
  });

  group('held heart', () {
    test('should_writeNothing_when_heldWithoutDrag', () {
      expect(shouldCommitHeldRating(lifted: true, moved: false, stored: null, draft: 0), isFalse);
      expect(shouldCommitHeldRating(lifted: true, moved: false, stored: 7, draft: 7), isFalse);
    });

    test('should_writeOnce_when_draggedToNewScore', () {
      expect(shouldCommitHeldRating(lifted: true, moved: true, stored: null, draft: 5), isTrue);
      expect(shouldCommitHeldRating(lifted: true, moved: true, stored: 5, draft: 5), isFalse);
      expect(shouldCommitHeldRating(lifted: false, moved: true, stored: null, draft: 5), isFalse);
    });

    test('should_followPointerInTenths_when_dragged', () {
      expect(heldRatingAt(0, -80), 5.0);
      expect(heldRatingAt(7, 16), 6.0);
      expect(heldRatingAt(9, -100), 10.0);
      expect(heldRatingAt(1, 100), 0.0);
      expect(heldRatingAt(0, -17), 1.1);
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
