import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/detail/album_scrapbook.dart';
import 'package:yoin/detail/album_scrapbook_page.dart' show ScrapAboutExit;
import 'package:yoin/ui/component/about_generating.dart';
import 'package:yoin/ui/component/expressive/loading_indicator.dart';

Widget _wrap(Widget child, {bool reduced = false}) => MaterialApp(
  home: MediaQuery(
    data: MediaQueryData(disableAnimations: reduced),
    child: Scaffold(
      body: SizedBox(width: 320, child: child),
    ),
  ),
);

void main() {
  group('AboutMotion', () {
    test('should_restThenSweep_acrossShimmerPeriod', () {
      expect(AboutMotion.shimmerPhaseAt(0.0), 0.0);
      // 450 ms rest out of 1850 ms (~0.243).
      expect(AboutMotion.shimmerPhaseAt(0.20), 0.0);
      expect(AboutMotion.shimmerPhaseAt(0.60), greaterThan(0.0));
      expect(AboutMotion.shimmerPhaseAt(0.60), lessThan(1.0));
      expect(AboutMotion.shimmerPhaseAt(1.0), 1.0);
    });
  });

  group('AboutPlaceholderLines', () {
    testWidgets('should_reserveExactLineHeightAndExposeWritingSemantics', (tester) async {
      const style = TextStyle(fontSize: 14, height: 1.5);
      await tester.pumpWidget(
        _wrap(const AboutPlaceholderLines(lines: 4, style: style, color: Colors.teal), reduced: true),
      );
      final size = tester.getSize(find.byType(AboutPlaceholderLines));
      expect(size.width, 320);
      expect(size.height, closeTo(4 * 14 * 1.5, 2));
      expect(find.bySemanticsLabel(RegExp('writing', caseSensitive: false)), findsOneWidget);
    });
  });

  group('AboutReveal', () {
    testWidgets('should_showCachedContentImmediately_withoutPlaceholder', (tester) async {
      await tester.pumpWidget(
        _wrap(
          AboutReveal(
            generating: false,
            placeholder: (_) => const Text('PLACEHOLDER'),
            content: (_) => const Text('CACHED'),
          ),
        ),
      );
      expect(find.text('CACHED'), findsOneWidget);
      expect(find.text('PLACEHOLDER'), findsNothing);
    });

    testWidgets('should_revealContentAndRetirePlaceholder_when_generatingFinishes', (tester) async {
      var generating = true;
      late StateSetter setModalState;
      await tester.pumpWidget(
        _wrap(
          StatefulBuilder(
            builder: (context, setState) {
              setModalState = setState;
              return AboutReveal(
                generating: generating,
                placeholder: (_) => const Text('PLACEHOLDER'),
                content: (_) => const Text('REVEALED'),
              );
            },
          ),
        ),
      );
      expect(find.text('PLACEHOLDER'), findsOneWidget);
      expect(find.text('REVEALED'), findsNothing);

      setModalState(() => generating = false);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 120));
      // Mid-reveal: both sides participate in the soft front.
      expect(find.text('REVEALED'), findsOneWidget);

      await tester.pumpAndSettle();
      expect(find.text('REVEALED'), findsOneWidget);
      expect(find.text('PLACEHOLDER'), findsNothing);
      expect(tester.takeException(), isNull);
    });

    testWidgets('should_crossfadeCleanly_underReducedMotion', (tester) async {
      var generating = true;
      late StateSetter setModalState;
      await tester.pumpWidget(
        _wrap(
          StatefulBuilder(
            builder: (context, setState) {
              setModalState = setState;
              return AboutReveal(
                generating: generating,
                placeholder: (_) => const Text('PLACEHOLDER'),
                content: (_) => const Text('REVEALED'),
              );
            },
          ),
          reduced: true,
        ),
      );
      expect(find.text('PLACEHOLDER'), findsOneWidget);
      setModalState(() => generating = false);
      await tester.pumpAndSettle();
      expect(find.text('REVEALED'), findsOneWidget);
      expect(find.text('PLACEHOLDER'), findsNothing);
    });
  });

  group('AboutPresence', () {
    testWidgets('should_foldToZeroAndNotifyOnGone_when_hidden', (tester) async {
      var visible = true;
      var gone = false;
      late StateSetter setModalState;
      await tester.pumpWidget(
        _wrap(
          StatefulBuilder(
            builder: (context, setState) {
              setModalState = setState;
              return AboutPresence(
                visible: visible,
                animateEnter: false,
                onGone: () => gone = true,
                child: const SizedBox(height: 120, child: Text('CARD')),
              );
            },
          ),
        ),
      );
      expect(tester.getSize(find.byType(AboutPresence)).height, 120);
      setModalState(() => visible = false);
      await tester.pumpAndSettle();
      expect(tester.getSize(find.byType(AboutPresence)).height, 0);
      expect(gone, isTrue);
    });
  });

  group('AboutWorkingMark', () {
    testWidgets('should_swapToLoadingIndicatorWhenWorkingAndKeepIdleWhenReduced', (tester) async {
      await tester.pumpWidget(
        _wrap(const AboutWorkingMark(working: true, color: Colors.teal, size: 16, idle: Text('STAR'))),
      );
      expect(find.byType(ExpressiveLoadingIndicator), findsOneWidget);

      await tester.pumpWidget(
        _wrap(
          const AboutWorkingMark(working: true, color: Colors.teal, size: 16, idle: Text('STAR')),
          reduced: true,
        ),
      );
      await tester.pumpAndSettle();
      expect(find.byType(ExpressiveLoadingIndicator), findsNothing);
      expect(find.text('STAR'), findsOneWidget);
    });
  });

  group('ScrapAboutExit', () {
    const opening = ScrapOpening(review: null, coverTilt: 0, reviewTilt: 0);
    const pendingAbout = ScrapAlbumAbout(text: null, pending: true, tilt: 0);
    const readyAbout = ScrapAlbumAbout(text: 'Notes', pending: false, tilt: 0);
    const notYet = ScrapNotYet();

    test('should_holdPendingCardAtOriginalIndexUntilFinished_when_firstTryFails', () {
      final exit = ScrapAboutExit();
      final step1 = exit.step(const [opening, pendingAbout, notYet]);
      expect(step1, const [opening, pendingAbout, notYet]);
      expect(exit.leaving, isNull);

      // First try failed -> piece dropped from book; exit holds it in place for fold animation.
      final step2 = exit.step(const [opening, notYet]);
      expect(step2, const [opening, pendingAbout, notYet]);
      expect(identical(exit.leaving, pendingAbout), isTrue);

      exit.finish();
      final step3 = exit.step(const [opening, notYet]);
      expect(step3, const [opening, notYet]);
      expect(exit.leaving, isNull);
    });

    test('should_notHoldReadyCard_when_removed', () {
      final exit = ScrapAboutExit();
      exit.step(const [opening, readyAbout, notYet]);
      final step2 = exit.step(const [opening, notYet]);
      expect(step2, const [opening, notYet]);
      expect(exit.leaving, isNull);
    });
  });
}
