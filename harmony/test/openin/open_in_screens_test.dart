// Open in Yoin's screens (parity of Android #420/#438): the card (hit, found, before the title is read, its
// account menu), the Paste card and its "no music link" answer, Settings › Magic links & sharing, and Search
// opened on a link nothing could be read off. Widget tests always; with
//
//   flutter test test/openin/open_in_screens_test.dart --dart-define=YOIN_SCREENSHOT_DIR=/some/dir
//
// also PNGs of each (phone portrait and a tablet width, light and dark, English and Chinese).
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/ui/component/meta_line.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/open_in_settings.dart';
import 'package:yoin/library/library_search_view.dart';
import 'package:yoin/library/library_search.dart';
import 'package:yoin/openin/clipboard_links.dart';
import 'package:yoin/openin/music_links_screen.dart';
import 'package:yoin/openin/open_in_card.dart';
import 'package:yoin/openin/paste_offer_card.dart';
import 'package:yoin/platform/openin/open_in_host.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

const _phone = Size(412, 915);
const _tablet = Size(800, 1280);

const _blinding = MusicLinkMetadata(
  kind: MusicLinkKind.track,
  title: 'Blinding Lights',
  artist: 'The Weeknd',
  artworkUrl: null,
);

class _RecordingHost implements OpenInHost {
  @override
  Stream<SharedFiles> get sharedFiles => const Stream.empty();

  final shown = <Rect>[];
  int hides = 0;

  @override
  bool get supportsPaste => true;
  @override
  Stream<String> get shared => const Stream.empty();
  @override
  Stream<String> get pasted => const Stream.empty();
  @override
  Future<void> ready() async {}
  @override
  Future<ClipboardProbe?> probe() async => null;
  @override
  Future<void> showPaste(Rect rect, {required Color background, required Color foreground}) async => shown.add(rect);
  @override
  Future<void> hidePaste() async => hides++;
  @override
  Stream<InboxPaste> get inboxPasted => const Stream.empty();
  @override
  Future<void> showInboxPaste(
    Rect rect, {
    required Color background,
    required Color foreground,
    required InboxPasteLook look,
  }) async {}
  @override
  Future<void> hideInboxPaste() async {}
}

Future<void> _loadFonts() async {
  Future<void> load(String family, List<String> files) async {
    final loader = FontLoader(family);
    for (final f in files) {
      final file = File(f);
      if (file.existsSync()) loader.addFont(Future.value(ByteData.sublistView(file.readAsBytesSync())));
    }
    await loader.load();
  }

  await load('GoogleSansFlex', ['assets/fonts/GoogleSansFlex-Variable.ttf']);
  await load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
  final cjk = '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf']);
}

void main() {
  setUpAll(() async {
    if (_dir.isNotEmpty) await _loadFonts();
  });

  Widget app(Widget home, {Brightness brightness = Brightness.light, String lang = 'en', ProviderContainer? c}) {
    final material = MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
      locale: Locale(lang),
      supportedLocales: const [Locale('en'), Locale('zh')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      builder: (context, child) => YoinWindowScope.measured(child: child!),
      home: home,
    );
    return UncontrolledProviderScope(
      container: c ?? ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(InMemoryStore())]),
      child: material,
    );
  }

  /// The page behind a card: Library's quiet surface.
  Widget page(Widget card) => Builder(
    builder: (context) => ColoredBox(
      color: Theme.of(context).colorScheme.surface,
      child: Stack(fit: StackFit.expand, children: [card]),
    ),
  );

  Future<void> settle(WidgetTester tester, [int frames = 30]) async {
    for (var i = 0; i < frames; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }
  }

  Future<void> shoot(WidgetTester tester, String name, Size size, Widget Function(GlobalKey) build, {
    Future<void> Function()? then,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    addTearDown(tester.view.reset);
    final boundary = GlobalKey();
    await tester.pumpWidget(RepaintBoundary(key: boundary, child: build(boundary)));
    await settle(tester);
    if (then != null) {
      await then();
      await settle(tester);
    }
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 13));
  }

  group('card', () {
    testWidgets('should_showServiceTitleAndArtist_when_aHitIsRead', (tester) async {
      var accepted = 0;
      await tester.pumpWidget(
        app(
          page(
            OpenInCard(
              prompt: sampleOpenInPrompt(hit: true, metadata: _blinding),
              onAccept: () => accepted++,
              onAcceptProfile: (_) {},
              onDismiss: () {},
            ),
          ),
        ),
      );
      await settle(tester);

      expect(find.text('Apple Music'), findsOneWidget);
      expect(find.text('Blinding Lights'), findsOneWidget);
      expect(find.text('The Weeknd'), findsOneWidget);
      expect(find.text('Apple Music · Open'), findsOneWidget);
      await tester.tap(find.text('Open in Yoin'));
      expect(accepted, 1);
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(seconds: 13));
    });

    testWidgets('should_sayTitleDotArtist_and_listAccounts_when_aFoundLinksMenuOpens', (tester) async {
      String? picked;
      await tester.pumpWidget(
        app(
          page(
            OpenInCard(
              prompt: sampleOpenInPrompt(hit: false, metadata: _blinding),
              onAccept: () {},
              onAcceptProfile: (id) => picked = id,
              onDismiss: () {},
            ),
          ),
        ),
      );
      await settle(tester);
      expect(find.text('Blinding Lights · The Weeknd'), findsOneWidget);
      expect(find.text('Navidrome · Search'), findsOneWidget);

      await tester.tap(find.bySemanticsLabel('More account options'));
      await settle(tester);
      expect(find.text('Current account'), findsOneWidget);
      expect(find.text('Other accounts'), findsOneWidget);
      expect(find.text('Search'), findsNWidgets(2));
      await tester.tap(find.text('Apple Music').last);
      await settle(tester);
      expect(picked, 'am');
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(seconds: 13));
    });

    testWidgets('should_sayTheLinkIsInTheClipboard_when_nothingIsReadYet', (tester) async {
      await tester.pumpWidget(
        app(
          page(
            OpenInCard(
              prompt: sampleOpenInPrompt(hit: false),
              onAccept: () {},
              onAcceptProfile: (_) {},
              onDismiss: () {},
            ),
          ),
          lang: 'zh',
        ),
      );
      await settle(tester);
      expect(find.text('剪贴板里有 Spotify 链接'), findsOneWidget);
      expect(find.text('在 Yoin 中打开'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(seconds: 13));
    });

    testWidgets('should_leave_when_twelveSecondsPassUntouched', (tester) async {
      var dismissed = 0;
      await tester.pumpWidget(
        app(
          page(
            OpenInCard(
              prompt: sampleOpenInPrompt(hit: true, metadata: _blinding),
              onAccept: () {},
              onAcceptProfile: (_) {},
              onDismiss: () => dismissed++,
            ),
          ),
        ),
      );
      await tester.pump(const Duration(seconds: 11));
      expect(dismissed, 0);
      await tester.pump(const Duration(seconds: 2));
      expect(dismissed, 1);
    });
  });

  group('paste card', () {
    testWidgets('should_standThePasteButtonOverItsSlot_when_theCardHasSettled', (tester) async {
      final host = _RecordingHost();
      final c = ProviderContainer(overrides: [openInHostProvider.overrideWithValue(host)]);
      addTearDown(c.dispose);
      await tester.pumpWidget(app(page(PasteOfferCard(offer: const PasteOffer(1), onDismiss: () {})), c: c));
      await settle(tester);

      expect(find.text('Link in clipboard'), findsOneWidget);
      expect(host.shown, isNotEmpty);
      final slot = tester.getRect(find.byType(PasteButtonSlot));
      final placed = host.shown.last;
      expect((placed.left - slot.left).abs() < 1 && (placed.top - slot.top).abs() < 1, isTrue);
      expect((placed.height - slot.height).abs() < 1, isTrue);

      await tester.pumpWidget(app(page(PasteOfferCard(offer: const PasteOffer(2, noLink: true), onDismiss: () {})), c: c));
      await settle(tester);
      expect(find.text('No music link found'), findsOneWidget);
      expect(host.hides, greaterThan(0));
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(seconds: 13));
    });
  });

  group('settings', () {
    testWidgets('should_turnAServiceOff_when_itsRowIsTapped', (tester) async {
      final store = InMemoryStore();
      final c = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(store)]);
      addTearDown(c.dispose);
      await tester.pumpWidget(app(const MusicLinksScreen(), c: c));
      await settle(tester);

      expect(find.text('Magic links & sharing'), findsWidgets);
      expect(find.text('Detect music links in clipboard'), findsOneWidget);
      expect(find.text('Supported apps'), findsOneWidget);
      // Deezer's switch row (the friends' apps group below names it too).
      final deezer = find.descendant(of: find.byKey(const ValueKey('link-service-Deezer')), matching: find.text('Deezer'));
      await tester.dragUntilVisible(deezer, find.byType(Scrollable).first, const Offset(0, -200));
      await settle(tester, 5);
      await tester.tap(deezer, warnIfMissed: true);
      await settle(tester, 5);

      expect(c.read(openInSettingsProvider).isServiceEnabled(MusicLinkService.deezer), isFalse);
      expect(store.values[OpenInSettings.disabledServicesKey], '["Deezer"]');
    });

    testWidgets('should_sayClipboardDetectionOff_when_theSwitchIsOff', (tester) async {
      final c = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(InMemoryStore())]);
      addTearDown(c.dispose);
      await c.read(openInSettingsProvider.notifier).setClipboardEnabled(false);
      await tester.pumpWidget(app(Material(child: MusicLinksEntryRow(onOpen: () {})), c: c));
      await settle(tester, 2);
      List<String> summary() => [
        for (final g in tester.widget<MetaLine>(find.byType(MetaLine)).groups)
          switch (g) {
            MetaPlain(:final text) || MetaMuted(:final text) => text,
            _ => '?',
          },
      ];
      expect(summary(), ['Clipboard detection off', 'All 9 apps']);
      await c.read(openInSettingsProvider.notifier).setServiceEnabled(MusicLinkService.deezer, false);
      await settle(tester, 2);
      expect(summary(), ['Clipboard detection off', '8 of 9 apps']);
    });
  });

  if (_dir.isEmpty) return;

  // ---------------------------------------------------------------- screenshots

  for (final brightness in Brightness.values) {
    for (final lang in ['en', 'zh']) {
      for (final (sizeName, size) in [('phone', _phone), ('tablet', _tablet)]) {
        final tag = '${brightness.name}-$lang-$sizeName';

        testWidgets('shot card hit $tag', (tester) async {
          await shoot(tester, 'card-hit-$tag', size, (_) => app(
            page(OpenInCard(
              prompt: sampleOpenInPrompt(hit: true, metadata: _blinding),
              onAccept: () {},
              onAcceptProfile: (_) {},
              onDismiss: () {},
            )),
            brightness: brightness,
            lang: lang,
          ));
        });

        testWidgets('shot card found $tag', (tester) async {
          await shoot(tester, 'card-found-$tag', size, (_) => app(
            page(OpenInCard(
              prompt: sampleOpenInPrompt(hit: false, metadata: _blinding),
              onAccept: () {},
              onAcceptProfile: (_) {},
              onDismiss: () {},
            )),
            brightness: brightness,
            lang: lang,
          ));
        });

        testWidgets('shot card found menu $tag', (tester) async {
          await shoot(
            tester,
            'card-found-menu-$tag',
            size,
            (_) => app(
              page(OpenInCard(
                prompt: sampleOpenInPrompt(hit: false, metadata: _blinding),
                onAccept: () {},
                onAcceptProfile: (_) {},
                onDismiss: () {},
              )),
              brightness: brightness,
              lang: lang,
            ),
            then: () => tester.tap(find.bySemanticsLabel(lang == 'zh' ? '更多账号选项' : 'More account options')),
          );
        });

        testWidgets('shot paste card $tag', (tester) async {
          final c = ProviderContainer(overrides: [openInHostProvider.overrideWithValue(_RecordingHost())]);
          addTearDown(c.dispose);
          await shoot(tester, 'paste-card-$tag', size, (_) => app(
            page(PasteOfferCard(offer: const PasteOffer(1), onDismiss: () {})),
            brightness: brightness,
            lang: lang,
            c: c,
          ));
        });

        testWidgets('shot settings $tag', (tester) async {
          await shoot(tester, 'settings-magic-links-$tag', size, (_) => app(
            const MusicLinksScreen(),
            brightness: brightness,
            lang: lang,
          ));
        });

        testWidgets('shot search unresolved $tag', (tester) async {
          final c = ProviderContainer(
            overrides: [
              keyValueStoreProvider.overrideWithValue(InMemoryStore()),
              activeSourceProvider.overrideWith((ref) async => LibraryFakeSource()),
            ],
          );
          addTearDown(c.dispose);
          await c.read(activeSourceProvider.future);
          c.read(librarySearchProvider.notifier).openWith('', unresolvedUrl: 'https://www.deezer.com/track/4034974241');
          await shoot(tester, 'search-unresolved-$tag', size, (_) => app(
            const LibrarySearchSurface(),
            brightness: brightness,
            lang: lang,
            c: c,
          ));
        });
      }
    }
  }
}
