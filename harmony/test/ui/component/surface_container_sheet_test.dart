import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/component/surface_container_sheet.dart';

void main() {
  testWidgets('should_takeTheNewColours_when_theThemeChangesUnderAnOpenSheet', (tester) async {
    final purple = ColorScheme.fromSeed(seedColor: Colors.purple);
    final blue = ColorScheme.fromSeed(seedColor: Colors.blue);
    Widget app(ColorScheme scheme) => MaterialApp(
      theme: ThemeData(colorScheme: scheme),
      themeAnimationDuration: Duration.zero,
      home: Scaffold(
        body: Builder(
          builder: (context) => TextButton(
            onPressed: () => showSurfaceContainerSheet<void>(context: context, builder: (_) => const Text('rows')),
            child: const Text('open'),
          ),
        ),
      ),
    );
    Color? surface() => tester
        .widget<Material>(find.ancestor(of: find.text('rows'), matching: find.byType(Material)).first)
        .color;
    await tester.pumpWidget(app(purple));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    expect(surface(), purple.surfaceContainer);
    await tester.pumpWidget(app(blue));
    await tester.pump();
    expect(surface(), blue.surfaceContainer);
  });
}
