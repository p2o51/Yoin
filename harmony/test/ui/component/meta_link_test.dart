// A MetaPlain with onTap is a link (Android MetaGroup.Plain onClick, the album header's artist): no ripple,
// underlined only while pressed, its own rect handed to the tap for a menu under it.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/component/meta_line.dart';

TextDecoration? _decoration(WidgetTester tester, String text) {
  final rich = tester.widget<RichText>(find.descendant(of: find.byType(MetaLine), matching: find.byType(RichText)).first);
  // Text.rich wraps its span in the default style's root span.
  final span = (rich.text as TextSpan).children!.single as TextSpan;
  expect(span.toPlainText(), text);
  return span.style?.decoration;
}

void main() {
  testWidgets('should_underlineOnlyWhilePressed_when_theGroupIsALink', (tester) async {
    Rect? anchor;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Align(
            alignment: Alignment.topLeft,
            child: MetaLine(
              groups: [
                MetaPlain('Kanye West', onTap: (rect) => anchor = rect, onTapLabel: 'Go to artist'),
                const MetaPlain('2004'),
              ],
            ),
          ),
        ),
      ),
    );
    final link = find.text('Kanye West', findRichText: true);
    expect(_decoration(tester, 'Kanye West'), TextDecoration.none);
    expect(find.byType(InkWell), findsNothing);

    final gesture = await tester.startGesture(tester.getCenter(link));
    await tester.pump();
    expect(_decoration(tester, 'Kanye West'), TextDecoration.underline);

    await gesture.up();
    await tester.pump();
    expect(_decoration(tester, 'Kanye West'), TextDecoration.none);
    expect(anchor, tester.getRect(link));
  });
}
