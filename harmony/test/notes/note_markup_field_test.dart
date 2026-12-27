import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/notes/note_editor_text.dart';
import 'package:yoin/data/notes/note_markup.dart';
import 'package:yoin/memories/memories_ui_state.dart';
import 'package:yoin/notes/editor/mention_picker.dart';
import 'package:yoin/notes/editor/note_editor_controller.dart';
import 'package:yoin/notes/editor/note_editor_display.dart';
import 'package:yoin/notes/editor/note_format_toolbar.dart';
import 'package:yoin/notes/editor/note_markup_field.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

Track _song(String title, {String artist = 'X'}) =>
    Track(id: MediaId.subsonic('t-$title'), title: title, artist: artist, durationSec: 200);

NoteMention _mention(String title, String? account, {String artist = 'X'}) => NoteMention(
  kind: MentionKind.track,
  provider: 'subsonic',
  id: 't-$title',
  title: title,
  artist: artist,
  account: account,
);

const _home = MentionPickerAccount(
  face: MemoryOtherProfile(id: 'p-home', name: 'home', provider: 'subsonic'),
  key: 's-home',
  isActive: true,
);
const _studio = MentionPickerAccount(
  face: MemoryOtherProfile(id: 'p-studio', name: 'studio', provider: 'subsonic', shape: 1),
  key: 's-studio',
);

/// Two accounts: each plays its own songs lately, and its search finds its own.
class _FakePicker implements MentionPickerSource {
  final searches = <(String, String)>[];

  /// Holds every worded search until it opens.
  Completer<void>? gate;

  static const _recent = {
    'p-home': ['Animal'],
    'p-studio': ['Studio Demo'],
  };
  static const _library = {
    'p-home': ['New York', 'Nights'],
    'p-studio': ['Low Tide'],
  };

  @override
  Future<List<MentionPickerAccount>> accounts() async => const [_home, _studio];

  @override
  Future<SearchResults> search(String profileId, String query) async {
    searches.add((profileId, query));
    final q = query.trim().toLowerCase();
    if (q.isEmpty) return SearchResults(tracks: [for (final t in _recent[profileId]!) _song(t)]);
    await gate?.future;
    return SearchResults(
      tracks: [
        for (final t in _library[profileId]!)
          if (t.toLowerCase().contains(q)) _song(t),
      ],
    );
  }
}

Future<(NoteEditorController, FocusNode)> _pump(WidgetTester tester, _FakePicker picker, {String stored = ''}) async {
  final controller = NoteEditorController(stored: stored);
  final focus = FocusNode();
  addTearDown(focus.dispose);
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => LibraryFakeSource()),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      ],
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Scaffold(
          body: Column(
            children: [
              const Spacer(),
              NoteMarkupField(controller: controller, focusNode: focus, picker: picker, maxLines: 4),
              NoteFormatToolbar(controller: controller),
            ],
          ),
        ),
      ),
    ),
  );
  return (controller, focus);
}

Finder get _picker => find.byType(MentionPicker);

Finder get _pickerField => find.descendant(of: _picker, matching: find.byType(TextField));

Finder _shown(String text) => find.descendant(of: _picker, matching: find.text(text, findRichText: true));

/// Debounces, the sheet's rise and the results' fade.
Future<void> _settle(WidgetTester tester) async {
  await tester.pump(const Duration(milliseconds: 400));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('should_openThePicker_when_anAtIsTyped_andListWhatWasPlayedLately', (tester) async {
    final picker = _FakePicker();
    await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), 'hi @');
    await _settle(tester);

    expect(_picker, findsOneWidget);
    expect(_shown('Played lately'), findsOneWidget);
    expect(_shown('Animal'), findsOneWidget);
    expect(picker.searches, [('p-home', '')], reason: 'the account in use, blank');
  });

  testWidgets('should_startWithTheWordsAfterTheAt_when_theyWereTypedAlready', (tester) async {
    final picker = _FakePicker();
    await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), '这首像＠new');
    await _settle(tester);

    expect(tester.widget<TextField>(_pickerField).controller!.text, 'new');
    expect(picker.searches, [('p-home', 'new')]);
    expect(_shown('New York'), findsWidgets);
  });

  testWidgets('should_keepWhatWasPlayedLately_when_theFirstLettersAreAsked', (tester) async {
    final picker = _FakePicker()..gate = Completer();
    await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), 'hi @');
    await _settle(tester);
    await tester.enterText(_pickerField, 'n');
    await tester.pump();
    expect(_shown('No results found'), findsNothing);
    expect(_shown('Animal'), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pump(const Duration(milliseconds: 400));
    expect(_shown('No results found'), findsNothing);
    expect(_shown('Animal'), findsOneWidget);
    picker.gate!.complete();
    await _settle(tester);
    expect(_shown('Nights'), findsWidgets);
    expect(_shown('Animal'), findsNothing);
    // Nothing found is said once it is the answer.
    await tester.enterText(_pickerField, 'zzz');
    await _settle(tester);
    expect(_shown('No results found'), findsOneWidget);
  });

  testWidgets('should_searchAsTyped_andMentionTheTappedResultWithItsAccount', (tester) async {
    final picker = _FakePicker();
    final (controller, focus) = await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), 'hi @');
    await _settle(tester);

    await tester.enterText(_pickerField, 'nig');
    await _settle(tester);
    expect(picker.searches.last, ('p-home', 'nig'));
    expect(_shown('Nights'), findsWidgets);
    expect(_shown('New York'), findsNothing);

    await tester.tap(_shown('Nights').first);
    await _settle(tester);
    expect(_picker, findsNothing, reason: 'a pick closes the sheet');
    expect(controller.storedText, 'hi ${NoteMarkup.serializeMention(_mention('Nights', 's-home'))} ');
    expect(controller.storedText, contains('acc=s-home'));
    expect(find.byType(NoteEditorChip), findsOneWidget);
    expect(focus.hasFocus, isTrue, reason: 'the keyboard comes back to the note');
    expect(controller.selection, TextSelection.collapsed(offset: controller.text.length));
  });

  testWidgets('should_searchAnotherAccount_andNameItsKey_when_itsChipIsChosen', (tester) async {
    final picker = _FakePicker();
    final (controller, _) = await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), '@');
    await _settle(tester);

    await tester.tap(find.byKey(const ValueKey('mentionPickerAccount-p-studio')));
    await _settle(tester);
    expect(picker.searches.last, ('p-studio', ''));
    expect(_shown('Studio Demo'), findsOneWidget);

    await tester.enterText(_pickerField, 'low');
    await _settle(tester);
    expect(picker.searches.last, ('p-studio', 'low'));
    await tester.tap(_shown('Low Tide').first);
    await _settle(tester);

    final mention = NoteMarkup.mentions(controller.storedText).single;
    expect(mention.account, 's-studio');
    expect(mention.id, 't-Low Tide');
  });

  testWidgets('should_keepTheAt_andNotReopenForIt_when_dismissed', (tester) async {
    final picker = _FakePicker();
    final (controller, _) = await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), '@');
    await _settle(tester);
    expect(_picker, findsOneWidget);

    await tester.tap(find.descendant(of: _picker, matching: find.byTooltip('Close search')));
    await _settle(tester);
    expect(_picker, findsNothing);
    expect(controller.storedText, '@');
    expect(controller.trigger, isNull);

    await tester.enterText(find.byType(TextField), '@a');
    await _settle(tester);
    expect(_picker, findsNothing, reason: 'that @ was dismissed');

    await tester.enterText(find.byType(TextField), '@a @');
    await _settle(tester);
    expect(_picker, findsOneWidget, reason: 'another @');
  });

  testWidgets('should_openThePicker_fromTheMentionTool', (tester) async {
    final picker = _FakePicker();
    await _pump(tester, picker);
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), 'so ');
    await tester.pump();
    await tester.tap(find.bySemanticsLabel('Mention a song, album, or artist'));
    await _settle(tester);

    expect(_picker, findsOneWidget);
  });

  testWidgets('should_growTheChipOnce_when_theSystemTextIsLarger', (tester) async {
    // YOI-152: the text enlarges its inline widgets, and the chip's own words did it again.
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final link = NoteMarkup.serializeMention(_mention('Andromeda', null));
    Future<Size> chip(double scale) async {
      tester.platformDispatcher.textScaleFactorTestValue = scale;
      await _pump(tester, _FakePicker(), stored: 'a $link');
      await tester.pumpAndSettle();
      return tester.getRect(find.byType(NoteEditorChip)).size;
    }

    final plain = await chip(1);
    final large = await chip(1.3);
    expect(large.width / plain.width, moreOrLessEquals(1.3, epsilon: 0.02));
    expect(large.height / plain.height, moreOrLessEquals(1.3, epsilon: 0.02));
  });

  testWidgets('should_drawAStoredMentionAsOneChip_andTakeItWholeOnBackspace', (tester) async {
    final link = NoteMarkup.serializeMention(_mention('Andromeda', null));
    final (controller, _) = await _pump(tester, _FakePicker(), stored: 'a $link');
    expect(find.byType(NoteEditorChip), findsOneWidget);
    expect(find.text('@Andromeda'), findsOneWidget);
    expect(controller.text, 'a $objectReplacement');
    await tester.showKeyboard(find.byType(TextField));
    // Backspace at the end: the chip's one character goes, its mention with it
    tester.testTextInput.updateEditingValue(
      const TextEditingValue(text: 'a ', selection: TextSelection.collapsed(offset: 2)),
    );
    await tester.pump();
    expect(controller.storedText, 'a ');
    expect(controller.atoms, isEmpty);
  });

  testWidgets('should_keepAChip_when_boldIsAppliedAcrossIt', (tester) async {
    final link = NoteMarkup.serializeMention(_mention('Andromeda', 's-home'));
    final (controller, _) = await _pump(tester, _FakePicker(), stored: 'x $link y');
    controller.selection = const TextSelection(baseOffset: 0, extentOffset: 5);
    await tester.tap(find.bySemanticsLabel('Bold'));
    await tester.pump();
    expect(controller.storedText, '**x $link y**', reason: 'the account the mention names stays');
    expect(find.byType(NoteEditorChip), findsOneWidget);
  });

  testWidgets('should_continueAListOnEnter_andFormatFromTheRow', (tester) async {
    final (controller, _) = await _pump(tester, _FakePicker());
    await tester.showKeyboard(find.byType(TextField));
    await tester.enterText(find.byType(TextField), '- one');
    await tester.enterText(find.byType(TextField), '- one\n');
    await tester.pump();
    expect(controller.storedText, '- one\n- ');
    await tester.enterText(find.byType(TextField), 'hook');
    controller.selection = const TextSelection(baseOffset: 0, extentOffset: 4);
    await tester.tap(find.bySemanticsLabel('Bold'));
    await tester.pump();
    expect(controller.storedText, '**hook**');
    expect(controller.activeTools, contains(NoteTool.bold));
  });
}
