import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/component/yoin_dialog.dart';

void main() {
  testWidgets('should_stayADialogsWidth_when_thePageIsWide', (tester) async {
    tester.view.physicalSize = const Size(1400, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      ProviderScope(
        child: MaterialApp(
          home: Builder(
            builder: (context) => TextButton(
              onPressed: () => showYoinDialog<void>(
                context: context,
                builder: (_) => AlertDialog(content: Text('A long line of help. ' * 30)),
              ),
              child: const Text('Open'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
    final panel = find.descendant(of: find.byType(AlertDialog), matching: find.byType(Material)).first;
    expect(tester.getSize(panel).width, 560);
  });
}
