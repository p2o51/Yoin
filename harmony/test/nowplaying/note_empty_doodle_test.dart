import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/note_empty_doodle.dart';
import 'package:yoin/theme/tokens.dart';

// The empty Note page's doodle (NoteEmptyDoodle.kt, NoteFullscreenPane
// NoteEmptyState): one of three drawings per song, drawing itself in, then resting. The shared
// hand (path parser, caret blink, reduced motion) is tested in test/ui/component/doodle_test.dart.

Future<void> _pump(
  WidgetTester tester, {
  required double width,
  required double height,
  NoteDoodle doodle = NoteDoodle.paper,
}) => tester.pumpWidget(
  MaterialApp(
    home: Scaffold(
      body: Align(
        alignment: Alignment.topLeft,
        child: SizedBox(
          width: width,
          height: height,
          child: NoteEmptyState(doodle: doodle, label: 'No notes yet'),
        ),
      ),
    ),
  ),
);

void main() {
  setUp(resetNoteDoodlePicks);

  test('should_keepTheSameDoodle_when_theSameSongComesBack', () {
    final song = MediaId.subsonic('a');
    final first = noteDoodleFor(song, random: math.Random(1));
    for (var seed = 0; seed < 20; seed++) {
      expect(noteDoodleFor(song, random: math.Random(seed)), first);
    }
  });

  test('should_pickEveryDoodle_when_manySongsPlay', () {
    final random = math.Random(7);
    final picks = {for (var i = 0; i < 60; i++) noteDoodleFor(MediaId.subsonic('s$i'), random: random)};
    expect(picks, NoteDoodle.values.toSet());
  });

  testWidgets('should_showTheDoodleOverTheLabel_when_thereIsRoom', (tester) async {
    await _pump(tester, width: 400, height: 600);
    expect(find.byType(NoteEmptyDoodle), findsOneWidget);
    expect(find.text('No notes yet'), findsOneWidget);
    // At most 240 wide, at the drawing's aspect ratio.
    final size = tester.getSize(find.byType(NoteEmptyDoodle));
    expect(size.width, NowPlayingNoteTokens.doodleMaxWidth);
    expect(size.height, closeTo(240 * 170 / 260, 0.01));
    await tester.pumpAndSettle();
  });

  testWidgets('should_shrinkTheDoodle_when_theColumnIsNarrow', (tester) async {
    await _pump(tester, width: 130, height: 600, doodle: NoteDoodle.mark);
    expect(tester.getSize(find.byType(NoteEmptyDoodle)).width, 130);
    await tester.pumpAndSettle();
  });

  testWidgets('should_dropTheDoodle_when_theRegionIsTooShort', (tester) async {
    await _pump(tester, width: 400, height: 120, doodle: NoteDoodle.stroke);
    expect(find.byType(NoteEmptyDoodle), findsNothing);
    expect(find.text('No notes yet'), findsOneWidget);
  });

  testWidgets('should_restAndAskForNoFrames_when_drawn', (tester) async {
    for (final doodle in NoteDoodle.values) {
      await _pump(tester, width: 400, height: 600, doodle: doodle);
      await tester.pump(const Duration(milliseconds: 100));
      expect(tester.binding.hasScheduledFrame, isTrue);
      await tester.pumpAndSettle();
      expect(tester.binding.hasScheduledFrame, isFalse);
    }
  });
}
