// Home's Activities in the desktop shell (owner 2026-12-04, as the Mac and Android): the newest card takes
// the wide slot, 3 : 2, beside one wide card that widens to its title, never past half the row.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/home/activity_bento.dart';
import 'package:yoin/theme/tokens.dart';

import 'desktop_harness.dart';

void main() {
  testWidgets('should_giveTheNewestActivityTheWideSlot_3to2_when_inTheShell', (tester) async {
    final app = await pumpDesktopApp(tester, frames: 80);
    final hero = tester.getRect(find.byType(ActivityHeroCard).first);
    final wide = find.byType(ActivityWideCard).evaluate().map((e) => tester.getRect(find.byWidget(e.widget)));
    final second = wide.firstWhere((r) => (r.top - hero.top).abs() < 0.5);
    final row = second.right - hero.left - HomeTokens.activityRowGap;
    expect(second.width, greaterThanOrEqualTo(row * 2 / 5 - 0.5), reason: '3 : 2 at least');
    expect(second.width, lessThanOrEqualTo(row / 2 + 0.5), reason: 'never past half the row');
    expect(hero.width, greaterThanOrEqualTo(second.width), reason: 'the newest card is the wider');
    expect(hero.height, second.height);
    await finishDesktopApp(tester, app);
  });
}
