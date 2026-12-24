import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/detail/album_link_widgets.dart';

void main() {
  testWidgets('should_listEverythingAgain_when_theSearchIsCleared', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [memoryStoreProvider.overrideWith((ref) async => null)],
        child: MaterialApp(
          home: Scaffold(
            body: AlbumLinkPickerSheet(
              album: Album(id: MediaId.subsonic('1'), name: 'Halo'),
              onPicked: (_) {},
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    final before = tester.widgetList<Text>(find.byType(Text)).map((t) => t.data).toList();
    await tester.enterText(find.byType(TextField), 'zzz');
    await tester.pumpAndSettle();
    expect(tester.widgetList<Text>(find.byType(Text)).map((t) => t.data), isNot(before));
    await tester.tap(find.byTooltip('Clear search'));
    await tester.pumpAndSettle();
    expect(tester.widgetList<Text>(find.byType(Text)).map((t) => t.data), before);
    expect(find.byTooltip('Clear search'), findsNothing);
  });
}
