// YOI-93: the desktop shell has one search, the title row's field (and Ctrl+K): its results come up in
// the stage right under it — never out of Library's pill or the bottom of the window — Esc and a press
// outside (nothing typed) close it, and the touch shell keeps its own search.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/library/library_search.dart';
import 'package:yoin/library/library_search_view.dart';
import 'package:yoin/shell/desktop_shortcuts.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';

import 'desktop_harness.dart';

final _field = find.byKey(const ValueKey('desktop-search-field'));
final _results = find.byType(LibrarySearchSurface);

bool _fieldFocused(WidgetTester tester) =>
    FocusManager.instance.primaryFocus?.context?.findAncestorWidgetOfExactType<TextField>()?.key ==
    const ValueKey('desktop-search-field');

Future<void> _ctrlK(WidgetTester tester) async {
  await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
  await tester.sendKeyEvent(LogicalKeyboardKey.keyK);
  await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
  await desktopFrames(tester, 20);
}

void main() {
  testWidgets('should_openResultsUnderTheField_when_titleRowSearchClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    expect(_field, findsOneWidget);
    final field = tester.getRect(_field);
    await tester.tap(_field, kind: PointerDeviceKind.mouse);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 16));
    // Mid-way in, the page is already at the stage's top: it settles down from there, not up from below.
    expect(_results, findsOneWidget);
    final early = tester.getRect(_results);
    await desktopFrames(tester, 20);
    final settled = tester.getRect(_results);
    expect(settled.top, greaterThan(field.bottom), reason: 'under the title row');
    expect(settled.top - field.bottom, lessThan(40), reason: 'right under the field');
    expect((early.top - settled.top).abs(), lessThan(DesktopLibrarySearchRoute.rise + 4), reason: 'from the top');
    expect(_fieldFocused(tester), isTrue, reason: 'typing happens in the title row');
    expect(
      find.descendant(of: _results, matching: find.byType(TextField)),
      findsNothing,
      reason: 'one search field',
    );
    expect(app.container.read(shellSectionProvider), YoinSection.home, reason: 'Library is not switched to');
    expect(find.text('Search library'), findsNothing, reason: "no Library pill flashing by");

    // Typing searches.
    await tester.enterText(_field, 'glass');
    await desktopFrames(tester, 4);
    expect(app.container.read(librarySearchProvider).query, 'glass');

    // Esc closes the search and forgets the query.
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 20);
    expect(_results, findsNothing);
    expect(app.container.read(librarySearchProvider).query, isEmpty);
    expect(tester.widget<TextField>(_field).controller!.text, isEmpty);
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_fadeOut_when_searchClosed', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _ctrlK(tester);
    double shown() => tester.widget<Opacity>(find.ancestor(of: _results, matching: find.byType(Opacity)).first).opacity;
    expect(shown(), closeTo(1, 0.01));
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pump();
    // Three frames on, most of it is still there; it goes over some ten of them.
    for (var i = 0; i < 3; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(shown(), inInclusiveRange(0.4, 0.95));
    for (var i = 0; i < 4; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(shown(), inInclusiveRange(0.05, 0.4));
    await desktopFrames(tester, 30);
    expect(_results, findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveAtOnce_when_closedWithReducedMotion', (tester) async {
    tester.platformDispatcher.accessibilityFeaturesTestValue = const FakeAccessibilityFeatures(disableAnimations: true);
    addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
    final app = await pumpDesktopApp(tester);
    await _ctrlK(tester);
    expect(_results, findsOneWidget);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 16));
    expect(_results, findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_focusTheTitleRowField_when_ctrlKPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _ctrlK(tester);
    expect(_results, findsOneWidget);
    expect(_fieldFocused(tester), isTrue);
    expect(app.container.read(shellSectionProvider), YoinSection.home);
    // Ctrl+K again keeps the one page.
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 20);
    expect(_results, findsNothing);
    await _ctrlK(tester);
    await _ctrlK(tester);
    expect(_results, findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_closeEmptySearch_when_pressedOutside', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(_field, kind: PointerDeviceKind.mouse);
    await desktopFrames(tester, 20);
    expect(_results, findsOneWidget);
    // A press on the results is inside: the search stays.
    await tester.tapAt(tester.getRect(_results).center, kind: PointerDeviceKind.mouse);
    await desktopFrames(tester, 20);
    expect(_results, findsOneWidget);
    // A press outside with nothing typed (the bar) closes it.
    await tester.tapAt(const Offset(640, 790), kind: PointerDeviceKind.mouse);
    await desktopFrames(tester, 20);
    expect(_results, findsNothing);

    // With a query the results stay; the field lets go of the keyboard.
    await tester.tap(_field, kind: PointerDeviceKind.mouse);
    await desktopFrames(tester, 10);
    await tester.enterText(_field, 'orchard');
    await desktopFrames(tester, 10);
    await tester.tapAt(const Offset(640, 790), kind: PointerDeviceKind.mouse);
    await desktopFrames(tester, 20);
    expect(_results, findsOneWidget);
    expect(_fieldFocused(tester), isFalse);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_showNoLibraryPill_when_libraryShownInDesktopShell', (tester) async {
    final app = await pumpDesktopApp(tester);
    // The Library page is the Library panel's full screen (YOI-93).
    await tester.tap(find.byKey(const ValueKey('desktop-rail-expand')));
    await desktopFrames(tester, 30);
    await tester.tap(find.byKey(const ValueKey('desktop-library-full-screen')));
    await desktopFrames(tester, 30);
    expect(app.container.read(shellSectionProvider), YoinSection.library);
    expect(find.text('Search library'), findsNothing, reason: 'the title row holds the one search');
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepLibrarysOwnSearch_when_ctrlKPressedInTouchShell', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(900, 800));
    expect(_field, findsNothing);
    final before = app.container.read(librarySearchRequestsProvider);
    await _ctrlK(tester);
    await desktopFrames(tester, 20);
    expect(app.container.read(shellSectionProvider), YoinSection.library);
    expect(app.container.read(librarySearchRequestsProvider), before + 1, reason: "Library's pill opens it");
    expect(_results, findsOneWidget, reason: "Library's own search, with its field");
    expect(ModalRoute.of(tester.element(_results)), isNot(isA<DesktopLibrarySearchRoute>()));
    expect(find.descendant(of: _results, matching: find.byType(TextField)), findsOneWidget);
    await finishDesktopApp(tester, app);
  });
}
