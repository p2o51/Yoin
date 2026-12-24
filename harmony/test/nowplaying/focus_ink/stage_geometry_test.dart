import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/solo_layout.dart';
import 'package:yoin/nowplaying/focus_ink/stage_geometry.dart';

import 'focus_support.dart';

const _nan = double.nan;

void _near(List<double> got, List<double> want) {
  expect(got.length, want.length);
  for (var i = 0; i < want.length; i++) {
    expect(got[i], closeTo(want[i], 1e-9), reason: '$got');
  }
}

void main() {
  test('aligns portrait About with the artist after placement', () {
    expect(focusPortraitAbout(_nan, 800, 400), isNull);
    expect(focusPortraitAbout(44, _nan, 400), isNull);
    final rect = focusPortraitAbout(44, 800, 400)!;
    expect([rect[0], rect[2], rect[3]], [44, 312, 792]);
  });

  test('keeps the phone full bleed, and the lyrics\' room on near-square windows', () {
    final phone = stage(412, 915, false, 28, 356, 694, 813, _nan, _nan, 0, 0);
    _near(phone.coverFull, [0, 0, 412, 412]);
    expect(phone.frame.winTop, closeTo(495, 0.5));
    _near(phone.layout.edges, [0, 0, 0, 1]);
    expect(phone.spine, isNull);
    final square = stage(690, 840, false, 24, 642, 640, 760, _nan, _nan, 0, 0);
    final side = square.coverFull[2];
    expect(side, greaterThanOrEqualTo(0.82 * 690));
    expect(square.coverFull[0], 0);
    _near(square.layout.edges, [0, 0, 1, 1]);
    final spine = square.spine!;
    expect(spine[0], greaterThanOrEqualTo(side + focusSpineGap - 0.5));
    expect(spine[0] + spine[2], lessThanOrEqualTo(690));
    expect(spine[1], greaterThanOrEqualTo(0));
    expect(spine[1] + spine[3], lessThanOrEqualTo(side));
    expect(square.frame.winBottom - square.frame.winTop, greaterThanOrEqualTo(2 * 38.4 + 13));
    expect(square.frame.emergeAt, inInclusiveRange(square.frame.winTop + 80, 760));
    final short = stage(475, 751, false, 24, 427, 600, 690, _nan, _nan, 0, 0);
    expect(short.coverFull[0], closeTo((475 - 375.5) / 2, 0.5));
    expect(short.spine, isNull);
    expect(short.frame.ahead, focusAllAhead);
  });

  test('keeps the lyrics off the cover when it is set down', () {
    for (final (w, h) in [(411.0, 914.0), (427.0, 952.0), (360.0, 640.0), (480.0, 1066.0), (800.0, 1280.0)]) {
      final inset = 0.05 * h;
      final g = stage(w, h, false, 24, w - 48, h - 220, h - 110, h * 0.48, h - 230, 0, 0, inset);
      final foot = g.coverFull[1] + g.coverFull[3] + inset;
      expect(g.frame.winTop, greaterThanOrEqualTo(foot + focusBigCoverLyricGap - 1e-9), reason: '$w x $h');
      expect(g.frame.topGone, closeTo(foot, 4.01), reason: '$w x $h');
      expect(g.frame.topGone, lessThan(g.frame.winTop));
      if (w < focusSpineMinWindow && w > h / 2) expect(foot, closeTo(h / 2, 0.01), reason: '$w x $h');
    }
  });

  test('leaves air between the cover and the lyrics when the window is near square', () {
    final square = stage(701, 841, false, 24, 653, 593, 737, 412, _nan, 0, 0, 42.05);
    expect(square.frame.winTop, closeTo(587, 0.01));
    expect(square.coverFull[2], closeTo(520.95, 0.01));
    expect(square.frame.winTop - square.coverFull[3] - 42.05, closeTo(focusCoverLyricGap, 0.01));
    expect(square.frame.topGone, greaterThanOrEqualTo(square.coverFull[3] + 42.05));
    for (final (w, h, left, width) in [
      (841.0, 701.0, 438.0, 355.0),
      (800.0, 840.0, 480.0, 272.0),
      (690.0, 720.0, 384.0, 258.0),
      (1000.0, 800.0, 520.0, 440.0),
    ]) {
      final g = stage(w, h, true, left, width, _nan, _nan, 40, h - 90, 300, 300);
      expect(g.coverFull[2], lessThanOrEqualTo(g.frame.lyricX - focusCoverLyricGap + 0.01));
      if (w / h <= 1.3) expect(g.coverFull[2] * 1.13, lessThanOrEqualTo(g.frame.lyricX - 11.9));
    }
    var wide = stage(1000, 800, true, 520, 440, _nan, _nan, 40, 710, 300, 300);
    for (var w = 1001.0; w <= 1300; w++) {
      final g = stage(w, 800, true, w * 0.52, w * 0.44, _nan, _nan, 40, 710, 300, 300);
      expect((g.coverFull[2] - wide.coverFull[2]).abs(), lessThanOrEqualTo(2.5), reason: '$w');
      wide = g;
    }
    var last = stage(700, 780, false, 24, 652, 536, 680, _nan, _nan, 0, 0, 39);
    for (var h = 781.0; h <= 1100; h++) {
      final g = stage(700, h, false, 24, 652, h - 244, h - 100, _nan, _nan, 0, 0, h * 0.05);
      expect((g.coverFull[2] - last.coverFull[2]).abs(), lessThanOrEqualTo(2.01), reason: '$h');
      expect(
        g.frame.winTop - g.coverFull[3] - h * 0.05,
        inInclusiveRange(focusBigCoverLyricGap - 0.01, focusCoverLyricGap + 0.01),
        reason: '$h',
      );
      last = g;
    }
  });

  test('ends the cover\'s ink at the lyrics in every two columns', () {
    for (final (w, h, left, width) in [
      (640.0, 360.0, 316.0, 300.0),
      (780.0, 360.0, 316.0, 440.0),
      (914.0, 411.0, 326.0, 564.0),
      (841.0, 701.0, 438.0, 355.0),
      (1000.0, 800.0, 520.0, 440.0),
      (1280.0, 800.0, 638.0, 540.0),
      (1000.0, 480.0, 420.0, 556.0),
    ]) {
      final g = stage(w, h, true, left, width, _nan, _nan, 40, h - 90, h * 0.6, h * 0.6);
      for (final fade in [0.2, 0.4, 0.9]) {
        final reach = focusCoverReach(g.coverFull, g.layout, fade, 1);
        expect(reach[0] + reach[2], lessThanOrEqualTo(g.frame.lyricX + 8.01), reason: '$w x $h');
        expect(reach[0] + reach[2], greaterThan(g.coverFull[0] + g.coverFull[2]));
      }
      expect(focusFloatingLayout(g.layout, 1, edges: const [1, 0, 0, 0]).inkEnd, greaterThan(2 * w));
    }
  });

  test('fits tablet lyrics inside the right margin', () {
    final width = focusWideLyricWidth(1200, 800, 590);
    final tablet = stage(1200, 800, true, 570, width, 0, 0, 72, 740, 500, 500);
    expect(tablet.frame.lyricX, closeTo(636, 0.01));
    expect(tablet.frame.lyricX + width, closeTo(1176, 0.01));
    expect(focusWideLyricWidth(862, 400, 480), 480);
  });

  test('puts the cover top left and the lyrics right in two columns', () {
    final g = stage(1280, 800, true, 724, 480, _nan, _nan, 150, 716, 600, 600);
    _near(g.coverFull, [0, 0, 608, 608]);
    expect(g.spine, isNull);
    final about = g.about!;
    expect(about[1], lessThan(608));
    expect(about[0] + about[2], lessThanOrEqualTo(600));
    expect(g.frame.lyricX, 724);
    expect(g.layout.dir, -1);
    expect(g.layout.general, isTrue);
    final tight = stage(1000, 800, true, 520, 440, _nan, _nan, 150, 716, 700, 700);
    expect(tight.coverFull[2], closeTo((530 - focusCoverLyricGap / 2) / 1.13, 0.01));
    expect(tight.frame.lyricX, closeTo(530, 0.01));
    expect(tight.frame.winTop, closeTo(176, 0.01));
    expect(tight.frame.winBottom, closeTo(716, 0.01));
    expect(tight.frame.history, 3);
    final phone = stage(862, 400, true, 352, 480, 0, 0, 0, 0, 300, 300);
    expect(phone.coverFull[2], 300);
    expect(phone.frame.lyricX, 352);
    expect(phone.frame.winTop, 14);
  });

  test('only dissolves toward the text when the cover stands in the window\'s edge', () {
    final base = FocusInkLayout.wide(345, 915, 412);
    final right = focusFloatingLayout(base, 1, edges: focusSoloEdges(0, short: false));
    _near(right.edges, [1, 0, 0, 0]);
    _near(right.far, [0, 1, 1, 1]);
    _near(focusFloatingLayout(base, 1, edges: focusSoloEdges(1, short: false)).edges, [0, 0, 1, 0]);
    _near(focusSoloEdges(0.5, short: false), [1, 0, 1, 0]);
    expect(focusSoloEdges(0, short: true)[3], 1);
    expect(focusFloatingLayout(base, 0, edges: focusSoloEdges(0, short: false)), same(base));
  });

  test('eases every cover edge into the pool for the centred composition', () {
    final phone = FocusInkLayout.phone(412, 915);
    final half = focusFloatingLayout(phone, 0.5);
    final full = focusFloatingLayout(phone, 1);
    _near(full.edges, [1, 1, 1, 1]);
    expect(half.edges[1], closeTo(0.5, 1e-4));
    expect(full.layK, closeTo(1, 1e-4));
    expect(full.dir, phone.dir);
    expect(full.patternScale, phone.patternScale);
    const cover = [24.0, 150.0, 364.0, 364.0];
    final none = focusCoverReach(cover, phone, 0.3, 1);
    final reach = focusCoverReach(cover, full, 0.3, 1);
    expect(reach[1], lessThan(none[1] - 20));
    expect(reach[0], lessThan(none[0] - 20));
  });

  group('without lyrics', () {
    test('keeps the column clear of the cover in every window', () {
      for (final (w, h) in const [
        (640.0, 360.0),
        (800.0, 360.0),
        (914.0, 411.0),
        (921.0, 528.0),
        (841.0, 701.0),
        (960.0, 600.0),
        (1280.0, 800.0),
        (1000.0, 460.0),
      ]) {
        for (final (l, r) in const [(0.0, 0.0), (48.0, 0.0), (0.0, 48.0), (32.0, 32.0)]) {
          final min = h < 480 ? focusSoloDenseColumnMin : focusSoloColumnMin;
          final mirrored = focusSoloCoverLeft(l, r);
          final at = focusSoloLayout(
            width: w,
            height: h,
            textLeft: l + 24,
            textRight: r + 24,
            columnMin: min,
            coverLeft: mirrored,
          );
          final name = '$w x $h, cutout $l/$r';
          final [x, y, side, _] = at.cover;
          expect(y, 0);
          expect(x, closeTo(mirrored ? 0 : w - side, 0.01), reason: name);
          expect(at.columnWidth, greaterThanOrEqualTo(min - 0.01), reason: name);
          if (mirrored) {
            expect(at.columnX, greaterThanOrEqualTo(x + side), reason: name);
            expect(at.columnX + at.columnWidth, lessThanOrEqualTo(w - r - 24 + 0.01), reason: name);
          } else {
            expect(at.columnX, closeTo(l + 24, 0.01), reason: name);
            expect(at.columnX + at.columnWidth, lessThanOrEqualTo(x), reason: name);
          }
          expect(side, lessThanOrEqualTo(h));
        }
      }
    });

    test('stands on the side without the cutout', () {
      expect(focusSoloCoverLeft(0, 0), isFalse);
      expect(focusSoloCoverLeft(100, 0), isFalse);
      expect(focusSoloCoverLeft(0, 100), isTrue);
      expect(focusSoloCoverLeft(80, 80), isFalse);
    });

    test('hides the column while it changes sides', () {
      FocusSoloLayout at(double left, double right, bool coverLeft) => focusSoloLayout(
        width: 914,
        height: 411,
        textLeft: left,
        textRight: right,
        columnMin: 272,
        coverLeft: coverLeft,
      );
      final right = at(64, 24, false);
      final left = at(24, 64, true);
      expect(FocusSolo(right, left, 0).shown(1), 1);
      expect(FocusSolo(right, left, 0.5).shown(1), 0);
      expect(FocusSolo(right, left, 1).shown(1), 1);
      expect(FocusSolo(right, left, 0.5).shown(0), 1);
      expect(FocusSolo(right, left, 1).shown(0.5), 0);
    });
  });
}
