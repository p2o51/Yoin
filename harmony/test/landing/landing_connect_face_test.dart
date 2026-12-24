import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/landing/landing_connect.dart';
import 'package:yoin/landing/landing_models.dart';
import 'package:yoin/platform/storage/stores.dart';

import '../support/fake_music_source.dart';

class _Reactions implements LandingReactions {
  @override
  void refused() {}

  @override
  void connected(LandingService service) {}
}

void main() {
  final forms = LandingForms();
  tearDownAll(forms.dispose);

  Future<void> pump(WidgetTester tester, {required bool connected, bool reduced = false}) async {
    final store = InMemoryStore();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          keyValueStoreProvider.overrideWithValue(store),
          secretStoreProvider.overrideWithValue(store),
          musicSourceFactoryProvider.overrideWithValue((_) => FakeMusicSource()),
        ],
        child: MaterialApp(
          home: MediaQuery(
            data: MediaQueryData(size: const Size(800, 600), disableAnimations: reduced),
            child: Scaffold(
              body: SingleChildScrollView(
                child: SubsonicConnectScene(forms: forms, connected: connected, reactions: _Reactions()),
              ),
            ),
          ),
        ),
      ),
    );
  }

  double shown(WidgetTester tester, String label) => tester
      .widget<FadeTransition>(find.ancestor(of: find.text(label), matching: find.byType(FadeTransition)).first)
      .opacity
      .value;

  testWidgets('should_crossFadeTheButtonsFace_when_connected', (tester) async {
    await pump(tester, connected: false);
    await tester.pumpAndSettle();
    expect(find.text('Connected'), findsNothing);
    await pump(tester, connected: true);
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 32));
    expect(shown(tester, 'Connect'), inExclusiveRange(0.0, 1.0));
    expect(shown(tester, 'Connected'), inExclusiveRange(0.0, 1.0));
    await tester.pumpAndSettle();
    expect(find.text('Connect'), findsNothing);
    expect(shown(tester, 'Connected'), closeTo(1, 0.001));
  });

  testWidgets('should_swapTheFaceAtOnce_when_motionIsReduced', (tester) async {
    await pump(tester, connected: false, reduced: true);
    await tester.pumpAndSettle();
    await pump(tester, connected: true, reduced: true);
    await tester.pump();
    expect(find.text('Connect'), findsNothing);
    expect(find.text('Connected'), findsOneWidget);
  });
}
