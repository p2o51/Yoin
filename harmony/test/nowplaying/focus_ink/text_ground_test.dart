import 'dart:math' as math;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';
import 'package:yoin/nowplaying/focus_ink/text_ground.dart';

/// Android FocusTextGroundTest, and the sung line's ground of FocusLyricGroundTest.
void main() {
  const black = [.025, .035, .055];
  Rgb mix(Rgb a, Rgb b, double t) => [for (var i = 0; i < 3; i++) a[i] + (b[i] - a[i]) * t];
  const eighths = [0, 51, 102, 153, 204, 255];
  final feet = <Rgb>[
    for (final r in eighths)
      for (final g in eighths)
        for (final b in eighths) [r / 255, g / 255, b / 255],
  ];

  /// The shader's textGround at the middle of the type (its reach at 1), on [under].
  Rgb carried(Rgb under, Rgb paper, Rgb ink, {bool dark = false}) {
    final need = focusTextNeed(ink, dark: dark);
    final ground = focusTextPaper(paper, need, dark: dark);
    double lum(Rgb c) => .2126 * c[0] * c[0] + .7152 * c[1] * c[1] + .0722 * c[2] * c[2];
    Rgb blend(double t) => [
      for (var i = 0; i < 3; i++) math.sqrt(under[i] * under[i] * (1 - t) + ground[i] * ground[i] * t),
    ];
    if (dark) {
      final low = focusGroundLum(need) * .7;
      if (lum(under) <= low) return under;
      final aim = focusGroundLum(need) * (1 - .3 * math.pow(low / lum(under), 2.33));
      return blend(((lum(under) - aim) / math.max(lum(under) - lum(ground), .001)).clamp(0.0, 1.0));
    }
    final top = focusGroundLum(need) * 1.3;
    if (lum(under) >= top) return under;
    final want = focusGroundLum(need) * (1 + .3 * math.pow(lum(under) / top, 4.33));
    return blend(((want - lum(under)) / math.max(lum(ground) - lum(under), .001)).clamp(0.0, 1.0));
  }

  void same(Rgb want, Rgb got, double tol) {
    for (var i = 0; i < 3; i++) {
      expect(got[i], closeTo(want[i], tol));
    }
  }

  test('carries the faintest type on any light paper and any foot', () {
    for (final paper in feet.where((c) => relativeLuminance(c) >= .18)) {
      final ink = mix(mix(black, paper, .085), paper, .16);
      for (final foot in feet) {
        final under = carried(foot, paper, ink);
        final contrast = (relativeLuminance(under) + .05) / (relativeLuminance(ink) + .05);
        expect(contrast, greaterThanOrEqualTo(4.5), reason: 'paper $paper, foot $foot');
      }
    }
  });

  test('carries the faintest light type on any dark paper and any foot', () {
    for (final ink in [
      [.84, .82, .79],
      [.79, .82, .87],
    ]) {
      for (final paper in feet.where((c) => relativeLuminance(c) < .18)) {
        for (final foot in feet) {
          final under = carried(foot, paper, ink, dark: true);
          final contrast = (relativeLuminance(ink) + .05) / (relativeLuminance(under) + .05);
          expect(contrast, greaterThanOrEqualTo(4.5), reason: 'paper $paper, foot $foot');
        }
      }
    }
  });

  test('leaves a dark ground alone and keeps its shading under light type', () {
    const paper = [.12, .16, .34];
    const ink = [.84, .82, .79];
    const navy = [.10, .12, .24];
    same(navy, carried(navy, paper, ink, dark: true), 1e-6);
    var last = 0.0;
    for (var k = 0; k <= 100; k++) {
      final l = relativeLuminance(carried([k / 100, k / 100, k / 100], paper, ink, dark: true));
      expect(l, greaterThanOrEqualTo(last - 0.004), reason: 'grey $k');
      last = l;
    }
  });

  test('leaves a ground that carries the type alone', () {
    const paper = [.92, .88, .80];
    final ink = mix(mix(black, paper, .085), paper, .16);
    for (final foot in [
      paper,
      [.95, .78, .74],
      [.80, .84, .90],
      [1.0, 1.0, 1.0],
    ]) {
      same(foot, carried(foot, paper, ink), 1e-6);
    }
  });

  test("keeps the ink's shading under the type", () {
    const paper = [.92, .88, .80];
    final ink = mix(mix(black, paper, .085), paper, .16);
    var last = 0.0;
    for (var k = 0; k <= 100; k++) {
      final l = relativeLuminance(carried([k / 100, k / 100, k / 100], paper, ink));
      expect(l, greaterThanOrEqualTo(last - 0.004), reason: 'grey $k');
      last = l;
    }
  });

  test('takes in the About facts as they show, and runs off the window', () {
    FocusTextGround at(double shown, {double left = 24}) => focusTextGround(
      left: left,
      top: 560,
      bottom: 617,
      width: 180,
      about: (top: 512, width: 260),
      aboutShown: shown,
      windowWidth: 841,
      ink: black,
    )!;
    expect(at(0).top, 560);
    expect(at(0).right, 204);
    expect(at(.5).top, closeTo(536, 0.01));
    expect(at(1).top, 512);
    expect(at(1).right, 284);
    expect(at(1).left < -200 && at(1).bottom > 841, isTrue);
    final far = at(1, left: 560);
    expect(far.left, 560);
    expect(far.right, greaterThan(1041));
    expect(focusTextGround(left: double.nan, top: 560, bottom: 617, width: 180, windowWidth: 841, ink: black), isNull);
    expect(at(0).signature, isNot(at(.5).signature));
    expect(at(.5).signature, at(.5).signature);
  });

  test('takes in the times over the title while the controls show', () {
    FocusTextGround at(double shown, [({double top, double width}) times = (top: 480, width: 500)]) => focusTextGround(
      left: 24,
      top: 560,
      bottom: 617,
      width: 180,
      about: (top: 512, width: 260),
      aboutShown: 1 - shown,
      windowWidth: 1280,
      ink: black,
      times: times,
      timesShown: shown,
    )!;
    expect(at(1).top, 480);
    expect(at(1).right, 524);
    // the facts, which make room for the controls, have it to themselves at ease
    expect(at(0).top, 512);
    expect(at(0).right, 284);
    // times under the title are on its ground already: it is only as wide as they are
    expect(at(1, (top: 640, width: 500)).top, 560);
    expect(at(1, (top: 640, width: 500)).right, 524);
  });

  FocusTextGround wide({double beside = 0, List<double>? aside, double asideShown = 0, double window = 1280}) =>
      focusTextGround(
        left: 24,
        top: 740,
        bottom: 800,
        width: 300,
        windowWidth: window,
        ink: black,
        beside: beside,
        aside: aside,
        asideShown: asideShown,
      )!;

  test('ends short of the cover when it stands beside the title', () {
    expect(150 / wide().thinning, greaterThan(400));
    expect(150 / wide(beside: 1).thinning, lessThanOrEqualTo(100));
    expect(wide().signature, isNot(wide(beside: 1).signature));
  });

  test('carries the facts beside the cover only while they show', () {
    const strip = [533.0, 8.0, 577.0, 512.0];
    FocusTextGround at(double shown, [List<double>? aside = strip]) =>
        wide(window: 701, aside: aside, asideShown: shown);
    expect(at(1).aside, strip);
    expect(at(1).asideShown, 1);
    expect(at(1, null).asideShown, 0);
    expect(at(0).signature, isNot(at(1).signature));
    expect(at(1).signature, isNot(at(1, null).signature));
  });

  test("stands under the facts' own letters, not the whole strip", () {
    const strip = [533.0, 8.0, 44.0, 512.0];
    expect(focusSpineInk(strip, 70), [546, 430, 564, 500]);
    // one that pans is as long as the strip shows of it
    expect(focusSpineInk(strip, 900)[1], 28);
  });

  test('lights a paper in its own hue', () {
    const ochre = [.715, .53, .261];
    final lit = focusPaperLit(ochre, .38);
    expect(relativeLuminance(lit), closeTo(.38, 0.002));
    expect(lit[2] / lit[0], closeTo(ochre[2] / ochre[0], 1e-6));
    // one that is light enough stays; one with a full channel thins
    same([.9, .86, .78], focusPaperLit([.9, .86, .78], .4), 1e-9);
    expect(relativeLuminance(focusPaperLit([1.0, .5, .4], .6)), closeTo(.6, 0.002));
  });

  test("the paper's ink carries the current line on any paper", () {
    for (final paper in feet) {
      final dark = relativeLuminance(paper) < .18;
      final ink = dark ? [1.0, .99, .965] : black;
      expect(contrastRatio(ink, focusSungGround(paper, dark: dark)), greaterThanOrEqualTo(4.5), reason: '$paper');
    }
    // a paper that carries it already is left alone
    final pale = [.9, .85, .8];
    expect(identical(focusSungGround(pale, dark: false), pale), isTrue);
  });
}
