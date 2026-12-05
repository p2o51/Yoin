import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/home/home_edit.dart';
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/home/home_shelves.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/home/widgets/home_text.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import 'home_fakes.dart';

const _long = 'A Very Long Album Title That Never Fits On One Shelf Card';

/// The phone's Home shelves (Android #434): 108 covers in Jump Back In's rhythm, titles that scroll when they
/// don't fit, held still while Home is being edited.
void main() {
  Future<ProviderContainer> pumpHome(WidgetTester tester) async {
    HomeViewModel.clearProcessCache();
    HomeScreen.resetProcessState();
    tester.view.physicalSize = const Size(412, 2400) * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    final h = await homeContainer(
      store: InMemoryStore(),
      source: HomeFakeSource(
        playlists: [for (var i = 0; i < 4; i++) playlist('p$i')],
        recent: [
          Album(id: MediaId.subsonic('long'), name: _long, artist: 'Artist', coverArt: CoverSourceRelative('long')),
          for (var i = 0; i < 6; i++) album('r$i'),
        ],
      ),
    );
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: h.container,
        child: MaterialApp(
          theme: yoinTheme(Brightness.light),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          builder: (context, child) => YoinWindowScope.measured(child: child!),
          home: const Scaffold(body: HomeScreen()),
        ),
      ),
    );
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 32));
    }
    return h.container;
  }

  Future<void> finish(WidgetTester tester, ProviderContainer c) async {
    await tester.pumpWidget(const SizedBox.shrink());
    await tester.pump(const Duration(seconds: 1));
    c.dispose();
  }

  Finder longCard() => find.ancestor(of: find.text(_long), matching: find.byType(AlbumShelfCard));

  testWidgets('should_showShelfCardsAt108_and_scrollALongTitle_when_onAPhone', (tester) async {
    final c = await pumpHome(tester);
    expect(HomeTokens.recentlyAddedAlbumCover, 108);
    expect(longCard(), findsWidgets);
    expect(tester.getSize(longCard().first).width, 108);
    expect(find.descendant(of: longCard().first, matching: find.byType(MarqueeText)), findsOneWidget);
    await finish(tester, c);
  });

  testWidgets('should_holdShelfTitlesStill_when_homeIsBeingEdited', (tester) async {
    final c = await pumpHome(tester);
    c.read(homeEditProvider.notifier).enter(haptic: false);
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 32));
    }
    expect(longCard(), findsWidgets);
    expect(find.descendant(of: longCard().first, matching: find.byType(MarqueeText)), findsNothing);
    await finish(tester, c);
  });
}
