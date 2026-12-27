// The Open in Yoin cards stand above the app's Navigator (main.dart), so nothing around them gives their tooltips
// an Overlay or their account menu a Navigator: mounted here as the app mounts them, with a mouse over them.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/open_in_coordinator.dart';
import 'package:yoin/openin/clipboard_links.dart';
import 'package:yoin/openin/open_in_card.dart';
import 'package:yoin/openin/open_in_host_widget.dart';
import 'package:yoin/openin/paste_offer_card.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

class _Clipboard extends ClipboardLinks {
  _Clipboard(this.offer);
  final PasteOffer? offer;
  @override
  PasteOffer? build() => offer;
}

class _Coordinator extends OpenInCoordinator {
  _Coordinator(this.prompt);
  final OpenInPrompt? prompt;
  final picked = <String>[];
  @override
  OpenInPrompt? build() => prompt;
  @override
  Future<void> acceptProfile(String profileId) async => picked.add(profileId);
}

const _song = MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd');

void main() {
  Future<({_Coordinator coordinator, List<String> page})> pump(
    WidgetTester tester, {
    PasteOffer? offer,
    OpenInPrompt? prompt,
  }) async {
    tester.view.physicalSize = const Size(1000, 660);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final coordinator = _Coordinator(prompt);
    final page = <String>[];
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          keyValueStoreProvider.overrideWithValue(InMemoryStore()),
          clipboardLinksProvider.overrideWith(() => _Clipboard(offer)),
          openInCoordinatorProvider.overrideWith(() => coordinator),
        ],
        child: MaterialApp(
          theme: yoinTheme(Brightness.light),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          navigatorKey: appNavigatorKey,
          builder: (context, child) => YoinWindowScope.measured(
            child: Stack(fit: StackFit.expand, children: [child!, const OpenInCardHost()]),
          ),
          home: GestureDetector(behavior: HitTestBehavior.opaque, onTap: () => page.add('tap')),
        ),
      ),
    );
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }
    return (coordinator: coordinator, page: page);
  }

  Future<void> Function(Finder) mouse(WidgetTester tester) {
    TestGesture? pointer;
    addTearDown(() => pointer?.removePointer());
    return (over) async {
      if (pointer == null) {
        pointer = await tester.createGesture(kind: PointerDeviceKind.mouse);
        await pointer!.addPointer(location: const Offset(2, 2));
      }
      await pointer!.moveTo(tester.getCenter(over));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 600));
    };
  }

  testWidgets('should_keepItsShapeAndNameTheKey_when_theMouseStandsOnThePasteCardsClose', (tester) async {
    await pump(tester, offer: const PasteOffer(1));
    expect(tester.takeException(), isNull);
    final card = find.descendant(of: find.byType(PasteOfferCard), matching: find.byType(Material)).first;
    final before = tester.getRect(card);
    expect(before.height, lessThan(120));

    final hover = mouse(tester);
    await hover(find.byType(PasteButtonSlot));
    expect(tester.takeException(), isNull);
    expect(tester.getRect(card), before);

    await hover(find.byType(IconButton));
    expect(tester.takeException(), isNull);
    expect(tester.getRect(card), before);
    expect(find.text('Dismiss'), findsOneWidget);
  });

  testWidgets('should_leaveThePageItsTaps_when_aCardStandsOverIt', (tester) async {
    final app = await pump(tester, offer: const PasteOffer(1));
    await tester.tapAt(const Offset(500, 100));
    expect(app.page, ['tap']);
  });

  testWidgets('should_openTheAccountMenuClearOfTheCard_and_pick_when_itsArrowIsTapped', (tester) async {
    final app = await pump(tester, prompt: sampleOpenInPrompt(hit: false, metadata: _song));
    expect(tester.takeException(), isNull);
    final card = find.descendant(of: find.byType(OpenInCard), matching: find.byType(Material)).first;
    await tester.tap(find.bySemanticsLabel('More account options'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    // The menu's route is under the card's layer: it opens above the card, never behind it.
    final heading = find.text('Other accounts');
    expect(heading, findsOneWidget);
    final other = app.coordinator.prompt!.accounts.firstWhere((a) => !a.isCurrent);
    final row = find.text(other.displayName).last;
    expect(tester.getRect(row).bottom, lessThan(tester.getRect(card).top));
    await tester.tap(row);
    await tester.pumpAndSettle();
    expect(app.coordinator.picked, [other.profileId]);
  });

  testWidgets('should_onlyCloseTheMenu_when_theCardIsTappedUnderAnOpenMenu', (tester) async {
    final app = await pump(tester, prompt: sampleOpenInPrompt(hit: false, metadata: _song));
    await tester.tap(find.bySemanticsLabel('More account options'));
    await tester.pumpAndSettle();
    await tester.tap(find.byIcon(tester.widget<Icon>(find.descendant(
      of: find.byType(IconButton).first, matching: find.byType(Icon))).icon!), warnIfMissed: false);
    await tester.pumpAndSettle();
    expect(find.text('Other accounts'), findsNothing);
    expect(find.byType(OpenInCardBody), findsOneWidget);
    expect(app.coordinator.picked, isEmpty);
  });
}
