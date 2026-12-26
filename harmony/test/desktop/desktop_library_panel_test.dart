// The Library panel beside the stage (YOI-93, the Mac's #591 LibraryPanelUiTest): the gutter's drag, its snap
// to the rail and its 45 % cap, the double-click, the panel's Full screen (a state of the place: an album
// opened from it shows beside the panel, Back brings it again), Home's columns by the stage's width, and the
// panel's own search.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_history.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/desktop/desktop_rail.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/home/home_edit.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/library/library_search.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_screen.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/tokens.dart';

import 'desktop_harness.dart';

DesktopShellControls _controls(WidgetTester tester) =>
    tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

final _room = find.byKey(const ValueKey('desktop-library-room'));
final _gutter = find.byKey(const ValueKey('desktop-library-gutter'));
final _panel = find.byKey(const ValueKey('desktop-library-panel'));
final _rail = find.byKey(const ValueKey('desktop-rail'));

double _libraryWidth(WidgetTester tester) => tester.getSize(_room).width;
double _stageWidth(WidgetTester tester) => tester.getSize(find.byType(ShellScreen)).width;

/// The panel's rows (their keys carry the item's id).
Finder _rows() => find.byWidgetPredicate((w) {
  final key = w.key;
  return key is ValueKey && key.value is (String, MediaId) && (key.value as (String, MediaId)).$1 == 'desktop-library-row';
});

/// Drags the gutter by [dx] with a mouse, in steps, and lets the Library settle.
Future<void> _dragGutter(WidgetTester tester, double dx) async {
  final mouse = await tester.startGesture(tester.getCenter(_gutter), kind: PointerDeviceKind.mouse);
  const steps = 12;
  for (var i = 0; i < steps; i++) {
    await mouse.moveBy(Offset(dx / steps, 0));
    await tester.pump(const Duration(milliseconds: 16));
  }
  await mouse.up();
  await desktopFrames(tester, 30);
}

Future<void> _doubleClickGutter(WidgetTester tester) async {
  final at = tester.getCenter(_gutter);
  await tester.tapAt(at, kind: PointerDeviceKind.mouse);
  await tester.pump(const Duration(milliseconds: 60));
  await tester.tapAt(at, kind: PointerDeviceKind.mouse);
  await desktopFrames(tester, 40);
}

Future<void> _openPanel(WidgetTester tester) async {
  await tester.tap(find.byKey(const ValueKey('desktop-rail-expand')));
  await desktopFrames(tester, 40);
}

void main() {
  testWidgets('should_startAsTheRail_and_haveOneHomeKeyInTheTitleRow', (tester) async {
    final app = await pumpDesktopApp(tester);
    expect(_rail, findsOneWidget);
    expect(_panel, findsNothing);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    expect(find.byKey(const ValueKey('desktop-title-home')), findsOneWidget);
    expect(find.byTooltip('Library'), findsNothing, reason: 'no Library key in the title row');
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_snapToTheRail_when_gutterDraggedUnderHalfTheLeastOpenWidth', (tester) async {
    final app = await pumpDesktopApp(tester);
    // From the rail (76): to about 136, under the snap (170): still the rail.
    await _dragGutter(tester, 60);
    expect(_controls(tester).libraryOpen, isFalse);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    // Past the snap: the panel opens at its least, never between.
    await _dragGutter(tester, 120);
    expect(_controls(tester).libraryOpen, isTrue);
    expect(_libraryWidth(tester), DesktopShellTokens.libraryMinOpen);
    expect(_panel, findsOneWidget);
    // Wider: it follows the pointer, and the width is kept.
    await _dragGutter(tester, 120);
    final width = _libraryWidth(tester);
    expect(width, greaterThan(370));
    expect(width, lessThan(390));
    expect(_controls(tester).libraryWidth, width);
    final store = app.container.read(keyValueStoreProvider) as InMemoryStore;
    expect(double.parse(store.values[DesktopShellControls.libraryWidthKey]!), closeTo(width, 0.1));
    expect(store.values[DesktopShellControls.libraryOpenKey], '1');
    // Back under the snap: the rail; the open width is kept for next time.
    await _dragGutter(tester, -(width - desktopLibrarySnap + 20));
    expect(_controls(tester).libraryOpen, isFalse);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    expect(_controls(tester).libraryWidth, width);
    expect(store.values[DesktopShellControls.libraryOpenKey], '0');
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_stopAt45PercentOfTheWindow_when_gutterDraggedFar', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openPanel(tester);
    await _dragGutter(tester, 900);
    expect(_libraryWidth(tester), closeTo(1280 * DesktopShellTokens.libraryMaxShare, 0.01));
    expect(_stageWidth(tester), greaterThanOrEqualTo(DesktopShellTokens.stageMinWidth));
    // A narrower window: the Library narrows first so the stage keeps its least.
    tester.view.physicalSize = const Size(1100, 800) * 2;
    await desktopFrames(tester, 30);
    expect(_stageWidth(tester), greaterThanOrEqualTo(DesktopShellTokens.stageMinWidth));
    expect(_libraryWidth(tester), lessThanOrEqualTo(1100 * DesktopShellTokens.libraryMaxShare));
    // Narrower still with the Now Playing panel open: it folds to the rail.
    _controls(tester).openPanel();
    tester.view.physicalSize = const Size(1000, 800) * 2;
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    expect(_stageWidth(tester), greaterThanOrEqualTo(DesktopShellTokens.stageMinWidth));
    expect(_controls(tester).libraryOpen, isTrue, reason: 'the choice is kept; it comes back with room');
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_foldAndUnfold_when_gutterDoubleClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _doubleClickGutter(tester);
    expect(_controls(tester).libraryOpen, isTrue);
    expect(_libraryWidth(tester), DesktopShellTokens.libraryDefaultWidth);
    expect(_panel, findsOneWidget);
    expect(_rail, findsNothing);
    await _doubleClickGutter(tester);
    expect(_controls(tester).libraryOpen, isFalse);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    expect(_rail, findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_nameACoverBesideIt_and_onlyInTheRail', (tester) async {
    final app = await pumpDesktopApp(tester);
    Finder tips(Finder area) => find.descendant(of: area, matching: find.byType(Tooltip));
    bool shows(Finder tip) => TooltipVisibility.of(tester.element(tip));
    final inRail = tips(_rail).evaluate().map((e) => e.widget as Tooltip).where((t) => t.positionDelegate != null);
    expect(inRail, isNotEmpty);
    // A cover 44 wide centred at (38, 60): the name starts right of it, level with its middle.
    const place = TooltipPositionContext(
      target: Offset(38, 60),
      targetSize: Size(44, 44),
      tooltipSize: Size(90, 24),
      verticalOffset: 24,
      overlaySize: Size(1280, 800),
    );
    expect(inRail.first.positionDelegate!(place), const Offset(68, 48));
    final cover = find.byWidgetPredicate((w) => w is Tooltip && w.positionDelegate != null);
    expect(shows(cover.first), isTrue);
    await _openPanel(tester);
    expect(shows(cover.first), isFalse, reason: 'the open Library has the name written beside the cover');
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_takeATooltipAlong_when_theSectionSwitchesUnderThePointer', (tester) async {
    final app = await pumpDesktopApp(tester);
    app.container.read(shellSectionProvider.notifier).select(YoinSection.library);
    await desktopFrames(tester, 60);
    final page = find.byType(LibraryScreen);
    final tip = find.descendant(of: page, matching: find.byType(Tooltip)).hitTestable().first;
    final message = tester.widget<Tooltip>(tip).message!;
    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    addTearDown(mouse.removePointer);
    await mouse.addPointer(location: tester.getCenter(tip));
    await tester.pump(const Duration(seconds: 1));
    await tester.pump(const Duration(milliseconds: 300));
    expect(find.text(message), findsOneWidget);
    app.container.read(shellSectionProvider.notifier).select(YoinSection.home);
    await desktopFrames(tester, 60);
    expect(find.text(message), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_glide_when_panelUnfolds', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(find.byKey(const ValueKey('desktop-rail-expand')));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 48));
    final mid = _libraryWidth(tester);
    expect(mid, greaterThan(DesktopShellTokens.railWidth));
    expect(mid, lessThan(DesktopShellTokens.libraryDefaultWidth), reason: 'on its way, not a jump');
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), DesktopShellTokens.libraryDefaultWidth);
    // Its Collapse key folds it back.
    await tester.tap(find.byKey(const ValueKey('desktop-library-collapse')));
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_fillTheContentArea_when_fullScreenPressed_and_giveItBack', (tester) async {
    final app = await pumpDesktopApp(tester);
    YoinSection section() => app.container.read(shellSectionProvider);
    await _openPanel(tester);
    final beside = _stageWidth(tester);
    await tester.tap(find.byKey(const ValueKey('desktop-library-full-screen')));
    await desktopFrames(tester, 40);
    expect(section(), YoinSection.library);
    expect(_libraryWidth(tester), 0);
    expect(_stageWidth(tester), 1280 - DesktopShellTokens.gap * 2, reason: 'the Library fills the content area');
    expect(DesktopHistory.instance.canGoBack, isFalse, reason: 'full screen is no place of its own');
    final exit = find.byKey(const ValueKey('desktop-library-exit-full-screen'));
    expect(exit, findsOneWidget);
    // Its exit key gives the content area back.
    await tester.tap(exit);
    await desktopFrames(tester, 40);
    expect(section(), YoinSection.home);
    expect(_stageWidth(tester), beside);
    expect(exit, findsNothing);
    // Again; then Home leaves it too.
    await tester.tap(find.byKey(const ValueKey('desktop-library-full-screen')));
    await desktopFrames(tester, 40);
    expect(section(), YoinSection.library);
    await tester.tap(find.byKey(const ValueKey('desktop-title-home')));
    await desktopFrames(tester, 40);
    expect(section(), YoinSection.home);
    expect(_libraryWidth(tester), DesktopShellTokens.libraryDefaultWidth);
    // Ctrl+B over the full-screen Library gives the content area back first (the panel stays open).
    await tester.tap(find.byKey(const ValueKey('desktop-library-full-screen')));
    await desktopFrames(tester, 40);
    _controls(tester).toggleLibrary();
    await desktopFrames(tester, 40);
    expect(section(), YoinSection.home);
    expect(_controls(tester).libraryOpen, isTrue);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_makeRoomForTheLibrary_when_theWindowFitsOnlyOneSide', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1045, 697));
    final controls = _controls(tester);
    controls.openPanel();
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    // The rail's handle always opens it: the Now Playing panel gives way.
    await _openPanel(tester);
    expect(_libraryWidth(tester), greaterThanOrEqualTo(DesktopShellTokens.libraryMinOpen));
    expect(controls.panelOpen, isFalse);
    // Opening that one again folds the Library; Ctrl+B brings it back, with one press.
    controls.openPanel();
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), DesktopShellTokens.railWidth);
    controls.toggleLibrary();
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), greaterThanOrEqualTo(DesktopShellTokens.libraryMinOpen));
    expect(controls.panelOpen, isFalse);
    // So does dragging the gutter open, as wide as the pointer goes.
    controls.openPanel();
    await desktopFrames(tester, 40);
    await _dragGutter(tester, 260);
    expect(_libraryWidth(tester), closeTo(DesktopShellTokens.railWidth + 260, 24));
    expect(controls.panelOpen, isFalse);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepTheWordsBeingWritten_when_thePanelGivesWay', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1045, 697));
    final controls = _controls(tester);
    controls.writeNote();
    await desktopFrames(tester, 40);
    tester.testTextInput.enterText('night train');
    await desktopFrames(tester, 10);
    await _openPanel(tester);
    expect(controls.panelOpen, isFalse);
    expect(find.text('night train'), findsNothing);
    controls.openPanel();
    await desktopFrames(tester, 40);
    expect(
      find.byWidgetPredicate((w) => w is EditableText && w.controller.text == 'night train'),
      findsOneWidget,
    );
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepBothSides_when_theWindowHasRoom', (tester) async {
    final app = await pumpDesktopApp(tester);
    final controls = _controls(tester);
    controls.openPanel();
    await desktopFrames(tester, 40);
    await _openPanel(tester);
    expect(_libraryWidth(tester), greaterThanOrEqualTo(DesktopShellTokens.libraryMinOpen));
    expect(controls.panelOpen, isTrue);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_showAPageBesideThePanel_and_bringFullScreenBackOnBack', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openPanel(tester);
    await tester.tap(find.byKey(const ValueKey('desktop-library-full-screen')));
    await desktopFrames(tester, 40);
    expect(_libraryWidth(tester), 0);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 60);
    expect(find.byType(AlbumDesktopPage), findsOneWidget);
    expect(_libraryWidth(tester), DesktopShellTokens.libraryDefaultWidth, reason: 'the page shows beside the panel');
    await tester.tap(find.byTooltip('Back').first);
    await desktopFrames(tester, 60);
    expect(find.byType(AlbumDesktopPage), findsNothing);
    expect(_libraryWidth(tester), 0, reason: 'Back brings the full-screen Library again');
    expect(app.container.read(shellSectionProvider), YoinSection.library);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_layHomeOutInTwoColumnsBesideTheRail_and_oneBesideTheOpenPanel', (tester) async {
    final app = await pumpDesktopApp(tester);
    bool twoColumn() => app.container.read(homeEditProvider.notifier).twoColumn;
    expect(twoColumn(), isTrue, reason: 'beside the rail on a 1280 window');
    await _openPanel(tester);
    expect(twoColumn(), isFalse, reason: 'beside a 320 Library: the phone Home in one column');
    await _dragGutter(tester, 160);
    expect(_libraryWidth(tester), greaterThan(460));
    expect(twoColumn(), isFalse);
    // Back to the rail: two columns again.
    await _doubleClickGutter(tester);
    expect(twoColumn(), isTrue);
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  test('should_matchAsLibrarySearchDoes_when_panelSearched', () {
    final items = desktopLibraryPanelRest(
      albums: [
        Album(id: MediaId.subsonic('1'), name: 'Halo', artist: 'Beyoncé'),
        Album(id: MediaId.subsonic('2'), name: '葉惠美', artist: '周杰倫'),
      ],
    );
    List<String> found(String q) => [for (final i in desktopPanelItems(items, DesktopPanelFilter.all, q)) i.title];
    expect(found('beyonce'), ['Halo']);
    expect(found('halo beyonce'), ['Halo']);
    expect(found('周杰伦'), ['葉惠美']);
    expect(found('  '), hasLength(2));
    expect(found('zzz'), isEmpty);
  });

  testWidgets('should_filterOnlyTheLibrary_when_panelSearched', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openPanel(tester);
    final all = tester.widgetList(_rows()).length;
    expect(all, greaterThan(2));
    await tester.tap(find.byKey(const ValueKey('desktop-library-search')));
    await desktopFrames(tester, 10);
    final field = find.byKey(const ValueKey('desktop-library-search-field'));
    expect(field, findsOneWidget);
    await tester.enterText(field, 'glass orchard');
    await desktopFrames(tester, 10);
    expect(tester.widgetList(_rows()).length, 1);
    expect(find.descendant(of: _panel, matching: find.text('Glass Orchard')), findsOneWidget);
    // Only the panel: no search page, the title row's search untouched, Home still on the stage.
    expect(DesktopHistory.instance.pageDepth, 0);
    expect(app.container.read(librarySearchProvider).query, isEmpty);
    expect(app.container.read(shellSectionProvider), YoinSection.home);
    // Playlists only, then a query nothing matches.
    await tester.enterText(field, '');
    await tester.tap(find.byKey(const ValueKey(('desktop-library-chip', DesktopPanelFilter.playlists))));
    await desktopFrames(tester, 10);
    final playlists = tester.widgetList(_rows()).length;
    expect(playlists, inInclusiveRange(1, all - 1));
    await tester.enterText(field, 'zzz');
    await desktopFrames(tester, 10);
    expect(_rows(), findsNothing);
    expect(find.text('No results found'), findsOneWidget);
    expect(find.text('Nothing here yet'), findsNothing);
    // The key again clears it and puts the field away.
    await tester.tap(find.byKey(const ValueKey('desktop-library-search')));
    await desktopFrames(tester, 10);
    expect(field, findsNothing);
    expect(tester.widgetList(_rows()).length, playlists);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_unfoldTheSearchFieldAndMoveTheRowsWithIt_when_searchToggled', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openPanel(tester);
    final key = find.byKey(const ValueKey('desktop-library-search'));
    final chip = find.byKey(const ValueKey(('desktop-library-chip', DesktopPanelFilter.all)));
    final shut = tester.getTopLeft(chip).dy;
    await tester.tap(key);
    final down = [shut];
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 16));
      down.add(tester.getTopLeft(chip).dy);
    }
    final open = down.last;
    expect(open, greaterThan(shut + 20));
    for (var i = 1; i < down.length; i++) {
      expect(down[i] - down[i - 1], lessThan((open - shut) / 2), reason: 'frame $i');
    }
    final field = find.byKey(const ValueKey('desktop-library-search-field'));
    expect(field, findsOneWidget);
    // Put away: it folds, and holds the keys no longer.
    await tester.tap(key);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 32));
    expect(tester.getTopLeft(chip).dy, inExclusiveRange(shut, open));
    expect(FocusManager.instance.primaryFocus?.debugLabel, isNot('library panel search'));
    await desktopFrames(tester, 60);
    expect(field, findsNothing);
    expect(tester.getTopLeft(chip).dy, shut);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_growTheChipAndFadeInNewRows_when_filterPicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openPanel(tester);
    Finder chip(DesktopPanelFilter f) => find.byKey(ValueKey(('desktop-library-chip', f)));
    final all = tester.widgetList(_rows()).length;
    final plain = tester.getSize(chip(DesktopPanelFilter.playlists)).width;
    await tester.tap(chip(DesktopPanelFilter.playlists));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 32));
    final under = tester.getSize(chip(DesktopPanelFilter.playlists)).width;
    await desktopFrames(tester, 60);
    final picked = tester.getSize(chip(DesktopPanelFilter.playlists)).width;
    expect(picked, greaterThan(plain + 10));
    expect(under, inExclusiveRange(plain, picked));
    final kept = tester.widgetList(_rows()).map((w) => w.key).toSet();
    await tester.tap(chip(DesktopPanelFilter.all));
    await tester.pump();
    double shown(Key key) => tester
        .widget<FadeTransition>(find.ancestor(of: find.byKey(key), matching: find.byType(FadeTransition)).first)
        .opacity
        .value;
    for (final row in tester.widgetList(_rows())) {
      expect(shown(row.key!), kept.contains(row.key) ? 1 : lessThan(0.5), reason: '${row.key}');
    }
    await desktopFrames(tester, 60);
    expect(tester.widgetList(_rows()).length, all);
    for (final row in tester.widgetList(_rows())) {
      expect(shown(row.key!), closeTo(1, 0.01));
    }
    await finishDesktopApp(tester, app);
  });
}
