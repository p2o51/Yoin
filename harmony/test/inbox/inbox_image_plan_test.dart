import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/inbox/image/inbox_image_plan.dart';

/// Where an opened picture's parts lie: on a phone, a tablet both ways, a
/// phone on its side and half folded (Android's InboxImagePlanTest).
void main() {
  const phone = ImageSpace(412, 915, top: 44, bottom: 16);
  const tablet = ImageSpace(800, 1280, top: 28, bottom: 16);
  const lying = ImageSpace(1280, 800, top: 28, bottom: 16);
  const folded = ImageSpace(720, 840, top: 28, bottom: 16, hinge: (410, 430));
  const row = 64.0;
  Matcher near(double value, [double by = .5]) => moreOrLessEquals(value, epsilon: by);

  ImagePlan at(
    ImageSpace space, {
    double ratio = 600 / 320,
    int rows = 5,
    bool big = false,
    double extra = 0,
    bool bar = true,
    double tools = 56,
    double rowHeight = row,
  }) => placeImage(space, [ratio], ImageWants(rows, rowHeight, extra: extra, tools: tools, bar: bar, big: big));

  ImagePlan words(ImageSpace space, List<double> ratios) =>
      placeImage(space, ratios, ImageWants(5, row, words: true, dots: ratios.length > 1));

  test('should_showEverySong_when_theyFit', () {
    final plan = at(phone);
    expect(plan.rowsHeight, 5 * row);
    expect(plan.rowsTop + plan.rowsHeight, near(plan.barTop - 16, .1), reason: 'the rows end over the bar');
    expect(plan.toolsTop, near(plan.pictureTop + plan.pictureHeight + 12, .1), reason: 'its keys right under it');
    expect(plan.rowsTop, near(plan.toolsTop + 56 + 16, .1), reason: 'the list under them');
    expect(plan.grows, isTrue, reason: 'the picture shows only part of itself');
  });

  test('should_leaveHalfARowShowing_when_thereAreMore', () {
    final plan = at(phone, rows: 12);
    expect((plan.rowsHeight / row) % 1, near(.5, .001));
    expect(plan.pictureHeight, greaterThanOrEqualTo(240));
  });

  test('should_standBetweenTheKeysAndTheSongs_when_textsAndLinksCameBack', () {
    for (final space in const [phone, ImageSpace(1280, 800, top: 24), ImageSpace(674, 841, hinge: (440, 460))]) {
      final before = at(space, rows: 12);
      final plan = placeImage(space, const [600 / 320], const ImageWants(12, row, copied: 56));
      expect(plan.rowsTop, near(plan.copiedTop + 56 + 8, .1), reason: 'the songs right under them');
      expect(plan.copiedTop, near(before.rowsTop - (before.toolsTop - plan.toolsTop), .1));
      expect(plan.rowsTop + plan.rowsHeight, lessThanOrEqualTo(plan.barTop - 15.9));
    }
    final alone = placeImage(phone, const [600 / 320], const ImageWants(0, row, copied: 56));
    expect(alone.copiedTop + 56, lessThanOrEqualTo(alone.barTop - 15.9), reason: 'with no song either');
  });

  test('should_giveThePictureAllTheRoom_when_enlarged', () {
    final plan = at(phone, big: true);
    expect(plan.rowsHeight, 0);
    expect(plan.pictureHeight, greaterThan(at(phone).pictureHeight));
    expect(plan.grows, isTrue, reason: 'a tap takes it back');
  });

  test('should_standTogetherAtTheTop_when_thereIsRoom', () {
    final plan = at(phone, ratio: .6, rows: 2);
    expect(plan.pictureHeight, near(plan.imageHeight, .1));
    expect(plan.rowsTop, near(plan.toolsTop + 56 + 16, .1));
    expect(plan.rowsTop + plan.rowsHeight, lessThan(plan.barTop - 16));
  });

  test('should_makeRoomForThePrints_cutWhereverTheListEnds', () {
    final all = at(const ImageSpace(412, 1400), ratio: .6, rows: 2, extra: 250);
    expect(all.rowsHeight, 2 * row + 250);
    final some = at(phone, rows: 2, extra: 250);
    expect(some.rowsHeight, greaterThan(2 * row), reason: 'more than the songs shows');
    expect(some.rowsTop + some.rowsHeight, near(some.barTop - 16, .1));
  });

  test('should_useTheBarsPlace_when_thereIsNoBar', () {
    expect(at(phone, rows: 12, bar: false).rowsHeight, greaterThan(at(phone, rows: 12).rowsHeight));
  });

  test('should_letThePictureGiveFirst_when_theTypeIsLarge', () {
    final plan = at(phone, rows: 6, rowHeight: 112, tools: 116);
    expect(plan.pictureHeight, greaterThanOrEqualTo(140));
    expect(plan.rowsHeight, greaterThanOrEqualTo(1.5 * 112));
  });

  test('should_keepEverythingOnScreen_when_theKeyboardIsUp', () {
    final plan = at(const ImageSpace(412, 915, top: 44, bottom: 340), rows: 4);
    expect(plan.pictureHeight, greaterThanOrEqualTo(0));
    expect(plan.rowsTop, greaterThanOrEqualTo(plan.pictureTop + plan.pictureHeight));
    expect(plan.rowsHeight, greaterThanOrEqualTo(row));
    expect(plan.barTop + 64, lessThanOrEqualTo(915 - 340));
  });

  test('should_showThePictureWhole_when_aTabletStands', () {
    final plan = at(tablet);
    expect(plan.pictureHeight, near(plan.imageHeight));
    expect(plan.pictureLeft + plan.pictureWidth / 2, near(400));
    expect(plan.columnWidth, 640);
    expect(plan.toolsWidth, greaterThanOrEqualTo(400));
  });

  test('should_standSideBySide_when_aTabletLies', () {
    final plan = at(lying);
    expect(plan.columnLeft, greaterThan(plan.pictureLeft + plan.pictureWidth));
    expect(plan.toolsTop + plan.toolsHeight, near(plan.barTop + 64), reason: "the keys' foot is the bar's");
    expect(plan.rowsTop, plan.pictureTop);
    expect(plan.toolsLeft + plan.columnLeft + plan.columnWidth, near(1280), reason: 'in the middle');
    expect(plan.grows, isFalse);
  });

  test('should_clearTheRoundButtons_when_aPhoneLies', () {
    final plan = at(const ImageSpace(915, 412, top: 24, bottom: 16, low: true));
    expect(plan.pictureLeft, greaterThanOrEqualTo(24 + 48), reason: 'beside the back button');
    expect(plan.columnLeft + plan.columnWidth, lessThanOrEqualTo(915 - 24 - 48), reason: 'and the menu');
    expect(plan.pictureHeight, greaterThan(200));
    expect(plan.rowsHeight, greaterThanOrEqualTo(row));
  });

  test('should_keepOffTheHinge_when_halfFolded', () {
    final plan = at(folded);
    expect(plan.pictureTop + plan.pictureHeight, lessThanOrEqualTo(410));
    expect(plan.toolsTop, greaterThanOrEqualTo(430));
    expect(plan.rowsTop, greaterThanOrEqualTo(plan.toolsTop + plan.toolsHeight));
    expect(plan.rowsTop + plan.rowsHeight, lessThanOrEqualTo(plan.barTop));
  });

  test('should_letALongScreenshotScroll_ratherThanShrink', () {
    for (final space in [tablet, lying, folded]) {
      final plan = at(space, ratio: 9);
      expect(plan.pictureWidth, greaterThanOrEqualTo(280));
      expect(plan.imageHeight, greaterThan(plan.pictureHeight));
    }
  });

  test('should_moveThePicture_soTheNamesAreSeen', () {
    final plan = at(phone);
    final frame = plan.frame(plan.ratio);
    final pan = panFor(frame, const [500, 560], 0);
    expect(500 + pan, greaterThan(0));
    expect(560 + pan, lessThan(plan.pictureHeight));
    expect(panFor(frame, [plan.imageHeight], 0), near(plan.pictureHeight - plan.imageHeight, .01));
    expect(panFor(frame, const [4], -80), 0, reason: 'nor over its top');
    expect(panFor(frame, null, -20), -20, reason: 'left as it is');
    expect(panFor(frame, const [4], -9999, zoom: 2), near(-(plan.imageHeight * 2 - plan.pictureHeight), .1));
  });

  test('should_showAPictureWhole_withNoListUnderIt_when_wordsArePicked', () {
    for (final space in const [phone, tablet]) {
      final plan = words(space, const [1.6]);
      final frame = plan.frame(1.6);
      expect(frame.cropped, isFalse);
      expect(frame.height / frame.width, near(1.6, .01), reason: 'its own ratio');
      expect(plan.rowsHeight, 0);
      expect(plan.folds, isTrue);
      expect(plan.toolsTop + plan.toolsHeight, near(plan.barTop - 16), reason: 'its keys right over the bar');
    }
    expect(words(phone, const [1.6]).frame(1.6).height, greaterThan(at(phone, ratio: 1.6).frame(1.6).height));
  });

  test('should_letALongOneScroll_readable_when_wordsArePicked', () {
    for (final space in const [phone, tablet, lying, folded]) {
      final frame = words(space, const [9]).frame(9);
      expect(frame.width, greaterThanOrEqualTo(380));
      expect(frame.cropped, isTrue);
    }
  });

  test('should_moveNothing_fromOnePictureToTheNext', () {
    const ratios = [.5, 2.0, 9.0];
    for (final space in const [phone, tablet, lying]) {
      final plan = placeImage(space, ratios, const ImageWants(5, row, dots: true));
      // Each is whole in the one place, or as wide as it may be, and stays in it.
      for (final ratio in ratios) {
        expect(plan.frame(ratio).height, lessThanOrEqualTo(plan.pictureHeight + .1));
        expect(plan.step, greaterThan(plan.frame(ratio).width), reason: 'next to it is another');
      }
      expect(plan.dotsY, greaterThan(plan.pictureTop + plan.pictureHeight));
      expect(plan.dotsY, lessThan(plan.toolsTop));
    }
  });

  test('should_keepTheListBesideIt_onlyWhereItTakesNothingFromThePicture', () {
    final tall = words(lying, const [2.1]);
    expect(tall.folds, isFalse);
    expect(tall.rowsHeight, greaterThan(0));
    expect(tall.frame(2.1).height, near(tall.pictureHeight), reason: 'as large as alone');

    final wide = words(lying, const [.56]);
    expect(wide.folds, isTrue);
    expect(wide.rowsHeight, 0);
    expect(wide.frame(.56).width, greaterThan(900));
    // Under it one line: the keys, then the bar's.
    expect(wide.toolsLeft + wide.toolsWidth, lessThan(wide.columnLeft));
    expect(wide.toolsTop + wide.toolsHeight / 2, near(wide.barTop + 32));
    expect(wide.pictureTop + wide.pictureHeight, lessThan(wide.toolsTop));
  });

  test('should_keepTheListOnTheLowerHalf_when_halfFolded_andWordsArePicked', () {
    final plan = words(folded, const [1.6]);
    expect(plan.folds, isFalse);
    expect(plan.rowsHeight, greaterThan(0));
    expect(plan.pictureTop + plan.pictureHeight, lessThanOrEqualTo(410));
  });
}
