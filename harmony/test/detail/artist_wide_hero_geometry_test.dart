// The Medium / Wide artist hero keeps its ring clear of the name column, the pane's edge and the header (owner
// 2026-11-30: at Wide the ring, 61.6 past a 220 portrait, ran into the name 56 away). Same numbers as Android's
// ArtistWideHeroGeometryTest.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/detail/artist_detail_screen.dart';

void main() {
  test('should_keepTheRingClearOfTheText_when_wideOrMedium', () {
    for (final desktop in [true, false]) {
      final g = ArtistWideHeroGeometry.of(desktop: desktop);
      expect(g.textGap, greaterThanOrEqualTo(g.ringOverhang + 24), reason: 'text gap, desktop $desktop');
      expect(g.inset, greaterThanOrEqualTo(g.ringOverhang), reason: 'inset, desktop $desktop');
      expect(g.vertical, greaterThanOrEqualTo(g.ringOverhang), reason: 'vertical, desktop $desktop');
    }
  });

  test('should_keepTheBoardsSpacing_when_theRingAlreadyClearsIt', () {
    final medium = ArtistWideHeroGeometry.of(desktop: false);
    expect([medium.portrait, medium.inset, medium.vertical, medium.textGap], [180, 24, 56, 56]);
    final wide = ArtistWideHeroGeometry.of(desktop: true);
    expect(wide.portrait, 220);
    expect(wide.inset, 64);
    expect(wide.vertical, closeTo(61.6, 0.01));
    expect(wide.textGap, closeTo(85.6, 0.01));
  });
}
