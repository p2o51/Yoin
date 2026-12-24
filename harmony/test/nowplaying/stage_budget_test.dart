import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_budget.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart' show stageSpineBand;
import 'package:yoin/nowplaying/now_playing_spine.dart' show spineBand;
import 'package:yoin/nowplaying/stage_budget.dart';
import 'package:yoin/theme/tokens.dart';

double _sum(StageColumnBudget b) =>
    b.topBar + b.cover + b.coverGap + b.tabs + b.tabGap + b.lyrics + b.controls + b.hero + b.accessory;

void main() {
  test('should_matchAndroidExample_when_412x892Phone', () {
    // 892 − 40 status − 24 nav = 828.
    final b = resolveStageColumnBudget(width: 412, height: 828);
    expect(b.cover, 296);
    expect(b.topBar, 56);
    // The Lyrics | Note text tabs (30 + 4) take the list down to its two
    // clean lines; the controls' slot carries the time labels' row under the
    // wave (owner 2026-11-27, no width threshold) and gives its air first.
    expect(b.tabs, 30);
    expect(b.tabGap, 4);
    expect(b.controls, 146);
    expect(b.hero, 86);
    expect(b.accessory, 68);
    expect(b.lyrics, 126);
    expect(b.lyricFrame, LyricFrame.list);
    expect(b.heroOneLine, isFalse);
    expect(b.labelsUnderWave, isTrue);
    expect(_sum(b), 828);
  });

  test('should_needAbout126dp_when_twoCleanLines', () {
    expect(minLyricWindow(const StageMetrics()), closeTo(125.64, 0.01));
  });

  test('should_squeezeLowerGapsFirst_when_slightlyShort', () {
    final b = resolveStageColumnBudget(width: 412, height: 812);
    expect(b.lyrics, greaterThanOrEqualTo(minLyricWindow(const StageMetrics()) - 1));
    expect(b.topBar, 56, reason: 'upper gaps wait until lower gaps are spent');
    expect(b.controls, lessThan(168));
    expect(_sum(b), closeTo(812, 0.01));
  });

  test('should_foldHeroThenLyrics_when_veryShort', () {
    final b = resolveStageColumnBudget(width: 412, height: 600);
    expect(b.heroOneLine, isTrue);
    expect(b.lyricFrame, LyricFrame.oneLine);
    expect(b.tabs + b.tabGap, 0, reason: 'the one-line row is not a pager page: no tab row');
    expect(b.cover, greaterThanOrEqualTo(NowPlayingTokens.coverFloor));
    expect(_sum(b), closeTo(600, 0.01));
  });

  test('should_hideCover_when_belowFloor', () {
    final b = resolveStageColumnBudget(width: 412, height: 420);
    expect(b.coverHidden, isTrue);
    expect(b.lyrics, greaterThanOrEqualTo(0));
  });

  test('should_dropTimeLabelsUnderWave_when_narrow', () {
    final b = resolveStageColumnBudget(width: 380, height: 828);
    expect(b.labelsUnderWave, isTrue);
    expect(b.controls, 168);
  });

  test('should_keepTimeLabelsUnderTheWave_when_wideSingleColumn', () {
    // Owner 2026-11-27: no 360 threshold — a 412 / 406 phone, the enlarged column, all under the wave.
    expect(resolveStageColumnBudget(width: 406, height: 828).labelsUnderWave, isTrue);
    expect(resolveStageColumnBudget(width: 412, height: 915).labelsUnderWave, isTrue);
  });

  test('should_holdOneLineFrame_when_withinHysteresis', () {
    // The first height (1 dp steps) where the list fits again.
    var h = 500.0;
    while (resolveStageColumnBudget(width: 412, height: h).lyricFrame == LyricFrame.oneLine) {
      h += 1;
    }
    expect(
      resolveStageColumnBudget(width: 412, height: h, previousFrame: LyricFrame.oneLine).lyricFrame,
      LyricFrame.oneLine,
    );
    expect(
      resolveStageColumnBudget(width: 412, height: h + 9, previousFrame: LyricFrame.oneLine).lyricFrame,
      LyricFrame.list,
    );
  });

  test('should_giveReleasedSlotsToLyrics_when_expanded', () {
    final rest = resolveStageColumnBudget(width: 412, height: 828);
    final full = StageSlots.lerp(rest, 1);
    expect(full.coverRow, 0);
    expect(full.controls, 0);
    expect(full.hero, rest.hero);
    expect(full.tabs, NowPlayingTokens.expandedTabRow);
    expect(full.tabGap, NowPlayingTokens.expandedTabGap);
    expect(
      full.topBar +
          full.coverRow +
          full.coverGap +
          full.tabs +
          full.tabGap +
          full.lyrics +
          full.controls +
          full.hero +
          full.accessory,
      828,
    );
    expect(full.lyrics, greaterThan(rest.lyrics + rest.cover));
    final half = StageSlots.lerp(rest, 0.5);
    expect(half.coverRow, rest.cover / 2);
  });

  test('should_roundSlotsToDevicePixels_when_fractionalDensity', () {
    final b = resolveStageColumnBudget(width: 411.4, height: 827.3, devicePixelRatio: 2.625);
    for (final v in [b.topBar, b.cover, b.coverGap, b.tabs, b.tabGap, b.controls, b.hero, b.accessory, b.lyrics]) {
      expect((v * 2.625 - (v * 2.625).roundToDouble()).abs(), lessThan(1e-6));
    }
  });

  group('a short phone window: the cover gives way to the spine', () {
    double room(StageColumnBudget b) =>
        b.stageWidth - 2 * NowPlayingTokens.columnPadding - NowPlayingTokens.phoneRatingColumn - b.cover;

    // Insets: 52 over the player, the 16 floor under it.
    StageColumnBudget window(double width, double height) =>
        resolveStageColumnBudget(width: width, height: height - 68, devicePixelRatio: 2);

    test('should_keepFold8Proportions_when_thePcWindowIs434Wide', () {
      final b = window(434, 738);
      expect(b.lyricFrame, LyricFrame.oneLine);
      expect(b.cover, closeTo(434 * 312 / 475, 0.6));
      expect(room(b), closeTo(45, 0.6));
      expect(stageSpineBand(b), closeTo(37, 0.6), reason: '12 before the bar, which stands 4 into its column');
      expect(b.controls, closeTo(148, 1), reason: 'the height the cover gives goes to the gaps');
      expect(b.accessory, closeTo(68, 1.5));
      expect(_sum(b), closeTo(670, 0.01));
    });

    test('should_matchAndroid_when_aFold8OuterWindow', () {
      final b = window(475, 750);
      expect(b.cover, 312);
      expect(stageSpineBand(b), 51);
      final low = window(420, 640);
      expect(low.cover, 236, reason: 'the height binds before the width does');
      expect(stageSpineBand(low), 72, reason: 'under 84 of room the ribbon takes it up to the rating');
    });

    test('should_leaveTheSpineItsLeastBand_when_360Wide', () {
      final b = window(360, 640);
      expect(b.cover, 220);
      expect(stageSpineBand(b), 28);
    });

    test('should_leaveTheCoverAlone_when_tooNarrowForTheSpine', () {
      expect(shortCoverCap(320), NowPlayingTokens.shortCoverFloor);
      expect(shortCoverCap(319), double.infinity, reason: 'no spine: the cover gives nothing for it');
      expect(window(300, 700).cover, 300 - 48 - 12 - 56);
    });

    test('should_alwaysShowTheSpine_when_theCoverIsSmallerThanItsWidthAllows', () {
      for (final (scale, metrics) in [
        (1.0, const StageMetrics()),
        (
          1.3,
          const StageMetrics(
            activeLyricLine: 24 * 1.3,
            inactiveLyricLine: 20 * 1.3,
            timeLabelLine: 20 * 1.3,
            heroTitleLine: 44 * 1.3,
            heroArtistLine: 24 * 1.3,
            tabTextLine: 20 * 1.3,
          ),
        ),
      ]) {
        for (var w = 320.0; w <= 475; w++) {
          final full = (w - 48 - 12 - 56).clamp(0, NowPlayingTokens.phoneCoverMax);
          for (var h = 560.0; h <= 900; h += 2) {
            final b = resolveStageColumnBudget(width: w, height: h - 68, metrics: metrics, devicePixelRatio: 2);
            if (b.cover >= full - 0.5) continue;
            expect(stageSpineBand(b), greaterThan(0), reason: '$w x $h at $scale: cover ${b.cover} of $full');
          }
        }
      }
    });

    test('should_leaveTallPhonesAlone_when_theLyricsAreAList', () {
      for (final (width, height, cover) in const [(412.0, 828.0, 296.0), (360.0, 720.0, 244.0)]) {
        final b = resolveStageColumnBudget(width: width, height: height);
        expect(b.lyricFrame, LyricFrame.list);
        expect(b.cover, cover);
        expect(stageSpineBand(b), 0);
      }
    });

    test('should_changeSmoothly_when_theWidthGoesFrom400To500', () {
      var before = window(400, 738);
      for (var w = 401.0; w <= 500; w++) {
        final b = window(w, 738);
        expect(b.cover, inInclusiveRange(before.cover, before.cover + 1.5), reason: 'cover at $w');
        expect(stageSpineBand(b), greaterThanOrEqualTo(NowPlayingEffectTokens.spineMinWidth), reason: 'band at $w');
        for (final (name, a, z) in _slots(before, b)) {
          expect((a - z).abs(), lessThanOrEqualTo(3), reason: '$name at $w');
        }
        before = b;
      }
    });

    test('should_changeSmoothly_when_theHeightGoesFrom600To900', () {
      for (final down in [false, true]) {
        final heights = [for (var h = 600.0; h <= 900; h++) h];
        StageColumnBudget? before;
        for (final h in down ? heights.reversed : heights) {
          final b = resolveStageColumnBudget(
            width: 434,
            height: h - 68,
            devicePixelRatio: 2,
            previousFrame: before?.lyricFrame,
          );
          expect(_sum(b), closeTo(h - 68, 0.01));
          if (before != null) {
            // The cover takes its short size with the fold, in one step: the spine is there at once.
            final folds = b.lyricFrame != before.lyricFrame;
            expect((b.cover - before.cover).abs(), lessThanOrEqualTo(folds ? 27.5 : 2), reason: 'cover at $h');
            if (folds) {
              before = b;
              continue;
            }
            // (the list has steps of its own, where its title folds)
            if (b.lyricFrame == LyricFrame.list && before.lyricFrame == LyricFrame.list) {
              before = b;
              continue;
            }
            for (final (name, a, z) in _slots(before, b)) {
              expect((a - z).abs(), lessThanOrEqualTo(3.5), reason: '$name at $h');
            }
          }
          before = b;
        }
      }
    });

    test('should_standClearOfBothSides_when_theRoomIsWide', () {
      expect(spineBand(31), 0);
      expect(spineBand(32), 24);
      expect(spineBand(83), 75);
      expect(spineBand(84), 64);
      expect(spineBand(160), 140);
    });

    test('should_neverShrinkTheCoverInFocus_when_theWindowIsShort', () {
      for (final (w, h) in const [(434.0, 738.0), (475.0, 750.0), (420.0, 640.0), (360.0, 640.0), (400.0, 600.0)]) {
        final rest = window(w, h);
        final focus = resolveStageFocus(rest: rest, ink: true)!;
        expect(focus.cover, greaterThanOrEqualTo(rest.cover), reason: '$w x $h');
      }
    });

    test('should_keepTheTransportsHeight_when_focusOpensInAShortWindow', () {
      for (final (w, h) in const [(434.0, 738.0), (475.0, 750.0)]) {
        final rest = window(w, h);
        expect(resolveStageFocus(rest: rest, ink: true)!.controls, closeTo(rest.controls, 1), reason: '$w x $h');
      }
    });
  });
}

/// The slots of two budgets by name; the lyrics with the tab row over them.
List<(String, double, double)> _slots(StageColumnBudget a, StageColumnBudget b) => [
  ('topBar', a.topBar, b.topBar),
  ('coverGap', a.coverGap, b.coverGap),
  ('lyrics', a.tabs + a.tabGap + a.lyrics, b.tabs + b.tabGap + b.lyrics),
  ('controls', a.controls, b.controls),
  ('hero', a.hero, b.hero),
  ('accessory', a.accessory, b.accessory),
];
