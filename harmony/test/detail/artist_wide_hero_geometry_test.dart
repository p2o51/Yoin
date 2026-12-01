// The Medium / Wide artist hero keeps its ring clear of the name column (owner 2026-11-30: at Wide the ring, 61.6
// past a 220 portrait, ran into the name 56 away), lines its outer edge up with the section titles below instead of
// running to ~2 off the window's edge, and keeps it clear of the top of the page. Same numbers as Android's
// ArtistWideHeroGeometryTest.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/detail/artist_detail_screen.dart';

void main() {
  test('should_keepTheRingClearOfTheTextAndTheEdges_when_wideOrMedium', () {
    for (final desktop in [true, false]) {
      final g = ArtistWideHeroGeometry.of(desktop: desktop);
      expect(g.textGap, greaterThanOrEqualTo(g.ringOverhang + 24), reason: 'text gap, desktop $desktop');
      expect(g.vertical, greaterThanOrEqualTo(g.ringOverhang + 24), reason: 'top, desktop $desktop');
      // The ring's outer edge sits as far in as the section titles (最常播放 / 作品列表).
      expect(g.inset - g.ringOverhang, closeTo(desktop ? 48 : 24, 0.01), reason: 'side, desktop $desktop');
    }
  });

  test('should_spaceTheHeroAroundTheRing_when_wideOrMedium', () {
    final medium = ArtistWideHeroGeometry.of(desktop: false);
    expect(medium.portrait, 180);
    expect(medium.inset, closeTo(45.6, 0.01));
    expect([medium.vertical, medium.textGap], [56, 56]);
    final wide = ArtistWideHeroGeometry.of(desktop: true);
    expect(wide.portrait, 220);
    expect(wide.inset, closeTo(109.6, 0.01));
    expect(wide.vertical, closeTo(85.6, 0.01));
    expect(wide.textGap, closeTo(85.6, 0.01));
  });
}
