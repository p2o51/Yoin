// The album header's length (Android DurationMetaGroupTest; owner 2026-11-27: "1 h 16 min" → "1h 16min";
// 「1 小时 16 分钟」 keeps its gaps).
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/component/meta_line.dart';

List<(String, String)> _parts(MetaStats group) => [for (final p in group.parts) (p.value, p.unit)];

void main() {
  test('should_setLatinUnitsFlush_and_keepHoursAndMinutesInOneGroup', () {
    final group = durationMetaGroup(76 * 60 + 40, hourUnit: 'h', minuteUnit: 'min');

    expect(_parts(group), [('1', 'h'), ('16', 'min')]);
    expect(group.flush, isTrue);
    expect(group.value, '1h 16min');
  });

  test('should_keepTheGap_when_theUnitsAreWords', () {
    final group = durationMetaGroup(76 * 60, hourUnit: '小时', minuteUnit: '分钟');

    expect(_parts(group), [('1', '小时'), ('16', '分钟')]);
    expect(group.flush, isFalse);
    expect(group.value, '1 小时 16 分钟');
  });

  test('should_leaveOutZeroMinutesOnTheHour_and_showMinutesAloneUnderAnHour', () {
    expect(_parts(durationMetaGroup(2 * 3600 + 30, hourUnit: 'h', minuteUnit: 'min')), [('2', 'h')]);
    expect(_parts(durationMetaGroup(44 * 60 + 59, hourUnit: 'h', minuteUnit: 'min')), [('44', 'min')]);
    expect(_parts(durationMetaGroup(40, hourUnit: 'h', minuteUnit: 'min')), [('0', 'min')]);
  });

  test('should_setOnlyLatinAbbreviationsFlush', () {
    expect(unitSetsFlush('h'), isTrue);
    expect(unitSetsFlush('min'), isTrue);
    expect(unitSetsFlush('分钟'), isFalse);
    expect(unitSetsFlush('hr.'), isFalse);
    expect(unitSetsFlush(''), isFalse);
  });

  testWidgets('should_drawTheLengthAsOneGroup_when_inAMetaLine', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: MetaLine(groups: [const MetaStat('12', 'tracks'), durationMetaGroup(76 * 60, hourUnit: 'h', minuteUnit: 'min')]),
        ),
      ),
    );

    // Each flush unit rides in its number's text: "1h", "16min".
    expect(find.text('1h', findRichText: true), findsOneWidget);
    expect(find.text('16min', findRichText: true), findsOneWidget);
    // Hours and minutes sit a word space (the 4dp inner gap) apart, not the 12dp gap between groups.
    final hours = tester.getRect(find.text('1h', findRichText: true));
    final minutes = tester.getRect(find.text('16min', findRichText: true));
    expect(minutes.left - hours.right, moreOrLessEquals(4, epsilon: 0.5));
  });
}
