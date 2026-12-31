import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/inbox/image/inbox_image_pictures.dart' show inboxDecodeWidth;
import 'package:yoin/inbox/image/inbox_scrapbook.dart';
import 'package:yoin/inbox/inbox_add_sheet.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/platform/openin/open_in_host.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';

/// The system Paste button as the drop area sees it: where it was put, and what it reads.
class _PasteHost implements OpenInHost {
  final shown = <Rect>[];
  final looks = <InboxPasteLook>[];
  int hides = 0;
  final reads = StreamController<InboxPaste>.broadcast();

  @override
  bool get supportsPaste => true;
  @override
  Stream<String> get shared => const Stream.empty();
  @override
  Stream<SharedFiles> get sharedFiles => const Stream.empty();
  @override
  Stream<String> get pasted => const Stream.empty();
  @override
  Stream<InboxPaste> get inboxPasted => reads.stream;
  @override
  Future<void> ready() async {}
  @override
  Future<ClipboardProbe?> probe() async => null;
  @override
  Future<void> showPaste(Rect rect, {required Color background, required Color foreground}) async {}
  @override
  Future<void> hidePaste() async {}
  @override
  Future<void> showInboxPaste(
    Rect rect, {
    required Color background,
    required Color foreground,
    required InboxPasteLook look,
  }) async {
    shown.add(rect);
    looks.add(look);
  }

  @override
  Future<void> hideInboxPaste() async => hides++;
}

Future<ProviderContainer> _pump(WidgetTester tester, InboxRepository repository, {OpenInHost? host}) async {
  final container = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => LibraryFakeSource()),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      inboxRepositoryProvider.overrideWithValue(repository),
      inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({})),
      if (host != null) openInHostProvider.overrideWithValue(host),
    ],
  );
  addTearDown(container.dispose);
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: const Scaffold(body: LibraryScreen()),
      ),
    ),
  );
  container.read(libraryInboxOnProvider.notifier).set(true);
  await _settle(tester);
  return container;
}

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 20; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

InboxRepository _repository() {
  var seq = 0;
  var now = DateTime.now().millisecondsSinceEpoch - 3600 * 1000;
  return InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', clock: () => now += 1000, debug: false);
}

InboxDraft _song(String title) =>
    InboxDraft(kind: InboxKind.song, title: title, artist: 'Artist', origin: InboxOrigin.searched);

void main() {
  group('ScrapLean (Android scrapLean)', () {
    test('should_hashAsJavaDoes', () {
      expect(ScrapLean.javaHash(''), 0);
      expect(ScrapLean.javaHash('hello'), 99162322);
      expect(ScrapLean.javaHash('polygenelubricants'), -2147483648);
      expect(ScrapLean.javaHash('inbox-entry-42'), -1223143136);
    });

    test('should_leanTuckAndTape_asAndroidDoes', () {
      // Android: tilt ((|h| % 7) - 3) × 0.55, tuck (|h / 7| % 3) × 5 dp, taped unless |h / 31| % 3 == 0.
      final hello = ScrapLean.of('hello');
      expect(hello.tiltDegrees, closeTo(-1.65, 1e-9));
      expect(hello.tuck, 5);
      expect(hello.tape, isTrue);
      final entry = ScrapLean.of('inbox-entry-42');
      expect(entry.tiltDegrees, closeTo(1.1, 1e-9));
      expect(entry.tuck, 0);
      expect(entry.tape, isTrue);
      final e0 = ScrapLean.of('e0');
      expect(e0.tiltDegrees, closeTo(-1.1, 1e-9));
      expect(e0.tape, isFalse);
      // The first two of a day sit under the header.
      expect(ScrapLean.of('hello', first: true).tuck, 0);
    });

    test('should_neverLeanMoreThanAndroid', () {
      final tilts = {for (var i = 0; i < 500; i++) ScrapLean.of('id-$i').tiltDegrees};
      expect(tilts.every((t) => t.abs() <= 1.65 + 1e-9), isTrue);
      // Every one of Android's seven leans turns up.
      expect(tilts.length, 7);
    });
  });

  group('ScrapLanes', () {
    test('should_haveTwoLanesOnAPhone_andAsManyAsFitOnWiderPanes', () {
      expect(ScrapLanes.lanesFor(390), 2);
      expect(ScrapLanes.lanesFor(599), 2);
      expect(ScrapLanes.lanesFor(800), 3);
      expect(ScrapLanes.lanesFor(1280), 6);
    });

    testWidgets('should_putEachPieceInTheLaneThatEndsHighest', (tester) async {
      Widget box(String key, double height) => SizedBox(key: ValueKey(key), height: height);
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: SizedBox(
              width: 204,
              child: ScrapLanes(children: [box('a', 100), box('b', 50), box('c', 30), box('d', 10)]),
            ),
          ),
        ),
      );
      Offset at(String key) => tester.getTopLeft(find.byKey(ValueKey(key)));
      expect(at('a'), Offset.zero);
      expect(at('b'), const Offset(104, 0));
      // b's lane ends higher (50 < 100): c goes under b, then d under c (80 < 100).
      expect(at('c'), const Offset(104, 50));
      expect(at('d'), const Offset(104, 80));
      expect(tester.getSize(find.byType(ScrapLanes)).height, 100);
    });
  });

  testWidgets('should_showSongsAsStickersInLanes_andOpenOneAcrossTheLanes', (tester) async {
    final repository = _repository();
    await repository.add(_song('Older'));
    await repository.add(_song('Newer'));
    await _pump(tester, repository);
    final newer = tester.getRect(find.text('Newer'));
    final older = tester.getRect(find.text('Older'));
    // Side by side, a lane each.
    expect(newer.left, lessThan(older.left));
    expect((newer.top - older.top).abs(), lessThan(20));

    await tester.tap(find.text('Newer'));
    await _settle(tester);
    // Opened: its full row across the lanes, its accounts under it, and the other sticker below.
    expect(find.text('Archive'), findsOneWidget);
    expect(tester.getRect(find.text('Older')).top, greaterThan(tester.getRect(find.text('Newer')).bottom));

    await tester.tap(find.text('Newer'));
    await _settle(tester);
    expect(find.text('Archive'), findsNothing);
  });

  testWidgets('should_standTheSystemPasteButtonOverPaste_andTakeItAway_when_aPageCoversIt', (tester) async {
    final host = _PasteHost();
    addTearDown(host.reads.close);
    await _pump(tester, _repository(), host: host);
    expect(host.shown, isNotEmpty);
    final slot = tester.getRect(find.text('Paste'));
    expect(host.shown.last.contains(slot.center), isTrue);

    // The add sheet over it: the platform's button goes (it would float over the sheet).
    final hides = host.hides;
    await tester.tap(find.byKey(const ValueKey('inbox-drop-more')));
    await _settle(tester);
    expect(host.hides, greaterThan(hides));
  });

  for (final textScale in [1.0, 1.3]) {
    testWidgets('should_giveTheSystemPasteButtonThePillsOwnMeasures_when_textIsScaled_$textScale', (tester) async {
      tester.platformDispatcher.textScaleFactorTestValue = textScale;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final host = _PasteHost();
      addTearDown(host.reads.close);
      await _pump(tester, _repository(), host: host);

      // What the pill draws, measured: the button that comes up over it must be neither bigger nor closer set.
      final look = host.looks.last;
      final label = find.text('Paste');
      final pill = tester.getRect(find.ancestor(of: label, matching: find.byType(FilledButton)));
      final icon = tester.getRect(
        find.descendant(
          of: find.ancestor(of: label, matching: find.byType(FilledButton)),
          matching: find.byType(Icon),
        ),
      );
      final paragraph = tester.renderObject<RenderParagraph>(
        find.descendant(of: label, matching: find.byType(RichText)),
      );
      final style = paragraph.text.style!;
      expect(host.shown.last.height, pill.height);
      expect(icon.width, look.iconSize);
      expect(icon.left - pill.left, closeTo(look.padding, 0.01));
      expect(tester.getRect(label).left - icon.right, closeTo(look.gap, 0.01));
      expect(pill.right - tester.getRect(label).right, closeTo(look.padding, 0.01));
      expect(paragraph.textScaler.scale(style.fontSize!), look.fontSize);
      expect(style.fontWeight!.value, look.fontWeight);
    });
  }

  test('should_drawTheSystemPasteButtonWithThoseMeasures_onTheArkTsSide', () {
    final plugin = File('ohos/entry/src/main/ets/yoin/openin/OpenInPlugin.ets').readAsStringSync();
    final page = File('ohos/entry/src/main/ets/pages/Index.ets').readAsStringSync();
    final button = page.substring(page.lastIndexOf('PasteButton({'), page.indexOf('OpenInHost.onInboxPasteClick'));
    const attributes = {
      'fontSize': 'FontSize',
      'fontWeight': 'FontWeight',
      'iconSize': 'IconSize',
      'gap': 'Gap',
      'padding': 'Padding',
    };
    for (final MapEntry(key: argument, value: name) in attributes.entries) {
      expect(plugin, contains("call.argument('$argument')"));
      expect(plugin, contains("'yoinInboxPaste$name'"));
      expect(page, contains("@StorageLink('yoinInboxPaste$name')"));
      expect(button, contains('this.inboxPaste$name'));
    }
  });

  testWidgets('should_keepTheSystemPasteButtonOnItsSlot_when_thePageFadesMovesOrChangesColour', (tester) async {
    final host = _PasteHost();
    addTearDown(host.reads.close);
    final container = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => LibraryFakeSource()),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
        inboxRepositoryProvider.overrideWithValue(_repository()),
        inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({})),
        openInHostProvider.overrideWithValue(host),
      ],
    );
    addTearDown(container.dispose);
    // What a shell does around the page, which never hears of it.
    final pose = ValueNotifier((opacity: 0.4, left: 80.0));
    addTearDown(pose.dispose);
    final seed = ValueNotifier<Color>(Colors.blue);
    addTearDown(seed.dispose);
    const page = Scaffold(body: InboxPane());
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: ValueListenableBuilder(
          valueListenable: seed,
          builder: (_, colour, _) => MaterialApp(
            theme: ThemeData(colorSchemeSeed: colour),
            themeAnimationDuration: Duration.zero,
            home: ValueListenableBuilder(
              valueListenable: pose,
              builder: (_, p, child) => Opacity(
                opacity: p.opacity,
                child: Padding(
                  padding: EdgeInsets.only(left: p.left),
                  child: child,
                ),
              ),
              child: page,
            ),
          ),
        ),
      ),
    );
    await _settle(tester);
    expect(host.shown, isEmpty, reason: 'half there: the pill alone fades');
    pose.value = (opacity: 1, left: 80);
    await _settle(tester);
    expect(host.shown.last.left, greaterThan(80));
    final left = host.shown.last.left;
    pose.value = (opacity: 1, left: 0);
    await _settle(tester);
    expect(host.shown.last.left, closeTo(left - 80, 0.5));
    final shown = host.shown.length;
    seed.value = Colors.green;
    await _settle(tester);
    expect(host.shown.length, greaterThan(shown), reason: 'in the new colours');
    final hides = host.hides;
    pose.value = (opacity: 0.9, left: 0);
    await tester.pump();
    expect(host.hides, hides + 1);
  });

  test('should_readAPictureOnceForNearbyWidths_when_aColumnSlides', () {
    expect({for (var w = 250.0; w <= 470; w++) inboxDecodeWidth(w)}, {480});
  });

  testWidgets('should_openTheSheetWithThePastedText_when_theClipboardHeldNoPicture', (tester) async {
    final host = _PasteHost();
    addTearDown(host.reads.close);
    await _pump(tester, _repository(), host: host);
    host.reads.add(const InboxPaste(text: 'Loser Beck'));
    await _settle(tester);
    expect(find.byType(InboxAddSheet), findsOneWidget);
    expect(find.widgetWithText(TextField, 'Loser Beck'), findsOneWidget);
  });
}
