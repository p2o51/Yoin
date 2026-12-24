// YOI-93: a right click in the desktop shell opens a compact menu at the pointer (desktopApp
// ContextMenu.kt), never the phone's bottom sheet; a touch long-press keeps the sheet; the touch shell
// is unchanged.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_rail.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/detail/detail_track_menu.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/cover_art.dart';
import 'package:yoin/ui/component/desktop_context_menu.dart';

import 'desktop_harness.dart';

final _menu = find.byKey(const ValueKey('desktop-context-menu'));

Future<void> _openAlbum(WidgetTester tester) async {
  fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
  await desktopFrames(tester, 60);
}

/// A right click (the mouse's secondary button) at [at].
Future<void> _rightClick(WidgetTester tester, Offset at) async {
  final mouse = await tester.startGesture(at, kind: PointerDeviceKind.mouse, buttons: kSecondaryMouseButton);
  await mouse.up();
  await desktopFrames(tester, 12);
}

void main() {
  setUp(ContextMenuOrigin.reset);

  testWidgets('should_drawNoFocusRing_when_theMenuHoldsTheKeys', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openAlbum(tester);
    // The keyboard was used last, as after Tab or a shortcut.
    FocusManager.instance.highlightStrategy = FocusHighlightStrategy.alwaysTraditional;
    addTearDown(() => FocusManager.instance.highlightStrategy = FocusHighlightStrategy.automatic);
    final ring = find.byWidgetPredicate((w) => w is CustomPaint && w.painter.runtimeType.toString() == '_RingPainter');
    await _rightClick(tester, tester.getCenter(find.text('Copper Wire').first));
    expect(_menu, findsOneWidget);
    // The window's own ring layer paints over everything, so it comes last (a rating ring has a painter too).
    expect(ring.last, isNot(paints..rrect(style: PaintingStyle.stroke)), reason: 'a frame round the whole menu');
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openMenuAtThePointer_when_songRightClickedInDesktopShell', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openAlbum(tester);
    expect(find.byType(AlbumDesktopPage), findsOneWidget);
    final at = tester.getCenter(find.text('Copper Wire').first);
    await _rightClick(tester, at);

    expect(_menu, findsOneWidget, reason: 'the desktop menu');
    expect(find.byType(BottomSheet), findsNothing, reason: 'never the phone sheet');
    final rect = tester.getRect(_menu);
    expect(rect.left, closeTo(at.dx, 1), reason: 'its corner at the pointer');
    // Below the pointer, or above it where the window has no room below.
    final below = (rect.top - at.dy).abs() < 1;
    final above = (rect.bottom - at.dy).abs() < 1;
    expect(below || above, isTrue, reason: '$rect at $at');
    expect(rect.width, DesktopMenuTokens.width);
    // The song's own actions, as the sheet has them.
    for (final label in ['Play next', 'Add to queue', 'Share']) {
      expect(
        find.descendant(of: _menu, matching: find.text(label)),
        findsOneWidget,
        reason: label,
      );
    }

    // Esc closes it.
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 12);
    expect(_menu, findsNothing);
    expect(find.byType(AlbumDesktopPage), findsOneWidget, reason: 'Esc spent on the menu, not the page');

    // So does a press outside it.
    await _rightClick(tester, at);
    expect(_menu, findsOneWidget);
    await tester.tapAt(const Offset(640, 120), kind: PointerDeviceKind.mouse);
    await desktopFrames(tester, 12);
    expect(_menu, findsNothing);

    // A row closes the menu and acts.
    await _rightClick(tester, at);
    await tester.tap(
      find.descendant(of: _menu, matching: find.text('Play next')),
      kind: PointerDeviceKind.mouse,
    );
    await desktopFrames(tester, 12);
    expect(_menu, findsNothing);
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_moveTheHighlightAndChoose_when_arrowKeysAndEnterPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openAlbum(tester);
    await _rightClick(tester, tester.getCenter(find.text('Copper Wire').first));
    expect(_menu, findsOneWidget);
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    await tester.pump();
    await tester.sendKeyEvent(LogicalKeyboardKey.enter);
    await desktopFrames(tester, 12);
    expect(_menu, findsNothing, reason: 'Enter chose the highlighted row (Add to queue)');
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openToThePointersLeft_when_rightClickedNearTheWindowsEnd', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openAlbum(tester);
    // The song row reaches the stage's end: right-clicked there, the menu opens to the pointer's left.
    final row = find.ancestor(of: find.text('Copper Wire').first, matching: find.byType(InkWell)).first;
    final rect = tester.getRect(row);
    final at = Offset(rect.right - 4, rect.center.dy);
    expect(at.dx + DesktopMenuTokens.width, greaterThan(1280), reason: 'no room to the right');
    await _rightClick(tester, at);
    final menu = tester.getRect(_menu);
    expect(menu.right, closeTo(at.dx, 1));
    expect((menu.top - at.dy).abs() < 1 || (menu.bottom - at.dy).abs() < 1, isTrue, reason: '$menu at $at');
    expect(menu.bottom, lessThanOrEqualTo(800 - DesktopMenuTokens.margin + 0.5), reason: 'inside the window');
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 12);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepThePhoneSheet_when_songLongPressedByTouch', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _openAlbum(tester);
    await tester.longPress(find.text('Copper Wire').first);
    await desktopFrames(tester, 30);
    expect(find.byType(BottomSheet), findsOneWidget, reason: 'touch keeps the sheet');
    expect(_menu, findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepThePhoneSheet_when_rightClickedInTheTouchShell', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(900, 800));
    // A right click, then a song's menu opening (as a row's right click opens it): the touch shell's sheet.
    final mouse = await tester.startGesture(
      const Offset(450, 400),
      kind: PointerDeviceKind.mouse,
      buttons: kSecondaryMouseButton,
    );
    fire(openTrackMenu(desktopNavigatorContext(), desktopTracks()[2]));
    await mouse.up();
    await desktopFrames(tester, 30);
    expect(_menu, findsNothing, reason: 'the touch shell is unchanged');
    expect(find.byType(BottomSheet), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openTheCoversMenu_when_railCoverRightClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    final cover = find.descendant(of: find.byType(DesktopRail), matching: find.byType(CoverArt)).first;
    final at = tester.getCenter(cover);
    await _rightClick(tester, at);
    expect(_menu, findsOneWidget);
    expect(find.byType(BottomSheet), findsNothing);
    expect(tester.getRect(_menu).left, closeTo(at.dx, 1));
    for (final label in ['Play', 'Shuffle play', 'Open', 'Play next', 'Add to queue']) {
      expect(
        find.descendant(of: _menu, matching: find.text(label)),
        findsOneWidget,
        reason: label,
      );
    }
    await tester.tap(
      find.descendant(of: _menu, matching: find.text('Open')),
      kind: PointerDeviceKind.mouse,
    );
    await desktopFrames(tester, 60);
    expect(_menu, findsNothing);
    expect(find.byType(AlbumDesktopPage), findsOneWidget, reason: "Open: the cover's page in the stage");
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });
}
