import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/ai/ask_context.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/about_logic.dart';
import 'package:yoin/nowplaying/ask_bar.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';

/// The open Ask card's @ button (YOI-94): lyrics are offered only when the song has some, a pick shows as a
/// chip, a tap on the chip takes it off, and what is attached goes with the question.
void main() {
  final sent = <(String, Set<AskAttachment>)>[];

  Future<void> pump(WidgetTester tester, Set<AskAttachment> attachable) async {
    sent.clear();
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Align(
            alignment: Alignment.bottomCenter,
            child: AskGeminiBar(
              state: const AskFocused(),
              onSubmit: (q, attached) => sent.add((q, attached)),
              onFocus: () {},
              onCollapse: () {},
              onDismissError: () {},
              attachable: attachable,
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('should_offerOnlyNotes_when_theSongHasNoLyrics', (tester) async {
    await pump(tester, {AskAttachment.notes});
    await tester.tap(find.byKey(const ValueKey('askAttach')));
    await tester.pumpAndSettle();
    expect(find.text('Attach notes'), findsOneWidget);
    expect(find.text('Attach lyrics'), findsNothing);
  });

  testWidgets('should_hideTheAtButton_when_nothingToAttach', (tester) async {
    await pump(tester, const {});
    expect(find.byKey(const ValueKey('askAttach')), findsNothing);
    expect(find.bySemanticsLabel('Attach lyrics or notes'), findsNothing);
  });

  testWidgets('should_sendWhatIsAttached_when_aChipIsAddedAndRemoved', (tester) async {
    await pump(tester, {AskAttachment.lyrics, AskAttachment.notes});
    for (final label in ['Attach lyrics', 'Attach notes']) {
      await tester.tap(find.byKey(const ValueKey('askAttach')));
      await tester.pumpAndSettle();
      await tester.tap(find.text(label));
      await tester.pumpAndSettle();
    }
    expect(find.byKey(const ValueKey('askAttached.lyrics')), findsOneWidget);
    expect(find.byKey(const ValueKey('askAttached.notes')), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('askAttached.notes')));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('askAttached.notes')), findsNothing);

    await tester.enterText(find.byType(TextField), 'What is this line about?');
    await tester.testTextInput.receiveAction(TextInputAction.send);
    await tester.pump();
    expect(sent, hasLength(1));
    expect(sent.single.$1, 'What is this line about?');
    expect(sent.single.$2, {AskAttachment.lyrics});
  });

  test('should_offerLyricsAndNotes_when_theSongHasThem', () {
    final note = SongNote(
      id: 'n',
      trackId: MediaId.subsonic('t'),
      content: 'hi',
      createdAt: 1,
      updatedAt: 2,
      positionMs: 3000,
    );
    expect(askAttachable(lyrics: const [LyricRow('  ')], notes: const []), isEmpty);
    expect(askAttachable(lyrics: const [LyricRow('la')], notes: [note]), {AskAttachment.lyrics, AskAttachment.notes});
    final context = askContextOf(
      {AskAttachment.lyrics},
      lyrics: const [LyricRow('la', startMs: 1000)],
      notes: [note],
      positionMs: 1500,
    );
    expect(context.lyrics!.positionMs, 1500);
    expect(context.notes, isEmpty);
  });
}
