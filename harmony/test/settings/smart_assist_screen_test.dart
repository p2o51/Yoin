import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/ai/ai_client.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/detail/detail_page.dart' show DetailBackButton;
import 'package:yoin/openin/music_links_screen.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/platform/window/display_corners.dart';
import 'package:yoin/settings/ai_settings_screen.dart';
import 'package:yoin/settings/ai_settings_view_model.dart';
import 'package:yoin/settings/settings_rows.dart';
import 'package:yoin/settings/settings_screen.dart';
import 'package:yoin/settings/smart_assist_screen.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/doodle/doodle.dart';
import 'package:yoin/ui/component/meta_line.dart';

import '../support/fake_ai_client.dart';
import '../support/fake_music_source.dart';

class _Display implements DisplayCorners {
  const _Display();

  @override
  Future<double?> cornerRadius() async => null;
}

/// Settings › Smart assist (Android SmartAssistPage): the root row, the page's rows and their summaries, its
/// pages and where they lead, pushed on a phone and in the right pane on a wide window.
void main() {
  late InMemoryStore plain;
  late InMemoryStore secrets;

  setUp(() {
    plain = InMemoryStore();
    secrets = InMemoryStore();
  });

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 6; i++) {
      await tester.runAsync(() => Future<void>.delayed(Duration.zero));
      await tester.pump();
    }
    await tester.pumpAndSettle();
  }

  Future<ProviderContainer> pump(
    WidgetTester tester,
    Widget home, {
    Size size = const Size(420, 2400),
    Locale? locale,
  }) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          keyValueStoreProvider.overrideWithValue(plain),
          secretStoreProvider.overrideWithValue(secrets),
          musicSourceFactoryProvider.overrideWithValue((_) => FakeMusicSource()),
          displayCornersProvider.overrideWithValue(const _Display()),
          aiClientProvider.overrideWithValue(FakeAiClient()),
          aiRecentSongsProvider.overrideWith((ref) => Future.value(const <AiRecentSong>[])),
          aiLinkOpenerProvider.overrideWithValue((url) async => true),
        ],
        child: MaterialApp(
          locale: locale,
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          // Reduced motion: the doodle is drawn at once and the page settles.
          builder: (context, child) => MediaQuery(
            data: MediaQuery.of(context).copyWith(disableAnimations: true),
            child: YoinWindowScope.measured(child: child!),
          ),
          home: home,
        ),
      ),
    );
    await settle(tester);
    return ProviderScope.containerOf(tester.element(find.byWidget(home)));
  }

  /// The Magic links row's MetaLine: the lead, then the muted apps count (dropped on screen when it doesn't fit).
  List<String> linksSummary(WidgetTester tester) => [
    for (final g in tester
        .widget<MetaLine>(find.descendant(of: find.byType(MusicLinksEntryRow), matching: find.byType(MetaLine)))
        .groups)
      switch (g) {
        MetaPlain(:final text) || MetaMuted(:final text) => text,
        _ => '?',
      },
  ];

  Future<void> tapText(WidgetTester tester, String text) async {
    await tester.ensureVisible(find.text(text).last);
    await tester.pumpAndSettle();
    await tester.tap(find.text(text).last);
    await settle(tester);
  }

  testWidgets('should_nameOnlyTheService_when_rootRowHasAKey', (tester) async {
    final container = await pump(tester, const Material(child: SmartAssistRow()));
    expect(find.text('Smart assist'), findsOneWidget);
    // Without a key it says what is inside (Magic links works without one).
    expect(find.text('Translation, About, Magic links and more'), findsOneWidget);

    final notifier = container.read(aiSettingsProvider.notifier);
    await notifier.setGeminiKey('k');
    await notifier.setTier(AiTier.best);
    await tester.pumpAndSettle();
    expect(find.text('Gemini'), findsOneWidget);
    expect(find.textContaining('Best'), findsNothing, reason: 'Online AI names the tier, not the root row');
  });

  testWidgets('should_summariseEachAssist_when_theServiceChanges', (tester) async {
    final container = await pump(tester, const SmartAssistScreen());
    expect(find.text('While you listen'), findsOneWidget);
    expect(find.text('Models and services'), findsOneWidget);
    for (final title in ['Lyrics', 'About and Ask', 'Home and Memories', 'Online AI']) {
      expect(find.text(title), findsOneWidget);
    }
    expect(find.text('No API key'), findsNWidgets(4));
    // Magic links & sharing works without a key: the clipboard, then the apps.
    expect(find.text('Magic links & sharing'), findsOneWidget);
    expect(linksSummary(tester), ['Clipboard detection on', 'All 9 apps']);
    // Not on HarmonyOS: Android's on-device row.
    expect(find.text('On-device models'), findsNothing);

    final notifier = container.read(aiSettingsProvider.notifier);
    await notifier.setGeminiKey('k');
    await notifier.setTier(AiTier.best);
    await tester.pumpAndSettle();
    expect(find.text('Translation by Gemini'), findsOneWidget);
    expect(find.text('Ask Gemini'), findsOneWidget);
    expect(find.text('Memories titles'), findsOneWidget);
    expect(find.text('Gemini (Best)'), findsOneWidget);

    // One tier: the service alone.
    await notifier.setProvider(AiProvider.qwen);
    await notifier.setKey(AiProvider.qwen, 'q');
    await tester.pumpAndSettle();
    expect(find.text('Qwen'), findsOneWidget);
    expect(find.text('Ask Qwen'), findsOneWidget);

    // Custom names its model; copy calls the service "AI", the rows "Custom".
    await notifier.setProvider(AiProvider.custom);
    await notifier.setKey(AiProvider.custom, 'c');
    await notifier.setCustomBaseUrl('https://x');
    await notifier.setCustomModel('my-model');
    await tester.pumpAndSettle();
    expect(find.text('Custom (my-model)'), findsOneWidget);
    expect(find.text('Translation by Custom'), findsOneWidget);
    expect(find.text('Ask AI'), findsOneWidget);
  });

  testWidgets('should_useAndroidsChineseCopy_when_theAppIsInChinese', (tester) async {
    final container = await pump(tester, const SmartAssistScreen(), locale: const Locale('zh'));
    expect(find.text('智慧辅助'), findsWidgets);
    expect(find.text('听歌时，帮你一点小忙'), findsOneWidget);
    expect(find.text('听歌时'), findsOneWidget);
    expect(find.text('模型与服务'), findsOneWidget);
    expect(find.text('首页与 Memories'), findsOneWidget);
    expect(find.text('未填写密钥'), findsNWidgets(4));
    expect(find.text('魔法链接与魔法分享'), findsOneWidget);
    expect(linksSummary(tester), ['剪贴板识别已开启', '全部 9 个应用']);

    final notifier = container.read(aiSettingsProvider.notifier);
    await notifier.setProvider(AiProvider.qwen);
    await notifier.setKey(AiProvider.qwen, 'q');
    await tester.pumpAndSettle();
    expect(find.text('千问翻译'), findsOneWidget);
    expect(find.text('问千问'), findsOneWidget);
    expect(find.text('在线 AI'), findsOneWidget);
  });

  testWidgets('should_drawTheDoodleStillAndSilent_when_reducedMotion', (tester) async {
    await pump(tester, const SmartAssistScreen());
    final header = find.byType(SmartAssistHeader);
    expect(header, findsOneWidget);
    expect(find.text('A little help while you listen'), findsOneWidget);
    final doodle = tester.widget<Doodle>(find.descendant(of: header, matching: find.byType(Doodle)));
    expect(doodle.marks, same(smartAssistDoodleMarks));
    expect(smartAssistDoodleMarks, hasLength(14));
    final painter = tester
        .widgetList<CustomPaint>(find.descendant(of: header, matching: find.byType(CustomPaint)))
        .map((p) => p.painter)
        .whereType<DoodlePainter>()
        .single;
    expect(painter.progress, everyElement(1.0), reason: 'drawn at once under reduced motion');
    // Decorative: the rows say the same.
    final semantics = tester.ensureSemantics();
    expect(find.bySemanticsLabel('A little help while you listen'), findsNothing);
    semantics.dispose();
    // The doodle is never wider than Android's header.
    expect(tester.getSize(find.descendant(of: header, matching: find.byType(Doodle))).width, lessThanOrEqualTo(340));
  });

  testWidgets('should_pushEachPageAndBackToWhereItCameFrom_when_phone', (tester) async {
    await pump(tester, const SettingsScreen(), size: const Size(420, 2400));
    await tapText(tester, 'Smart assist');
    expect(find.byType(SmartAssistScreen), findsOneWidget);

    await tapText(tester, 'Lyrics');
    expect(find.byType(AssistLyricsScreen), findsOneWidget);
    expect(find.text('Lyrics translation'), findsOneWidget);
    expect(find.text('Tap Translate on the lyrics page. Gemini translates into English'), findsOneWidget);
    await tapText(tester, 'Lyrics translation');
    expect(find.byType(AiSettingsScreen), findsOneWidget);
    expect(find.text('Online AI'), findsWidgets);

    await tester.pageBack();
    await settle(tester);
    expect(find.byType(AiSettingsScreen), findsNothing);
    expect(find.byType(AssistLyricsScreen), findsOneWidget);
    await tester.pageBack();
    await settle(tester);

    await tapText(tester, 'About and Ask');
    expect(find.text('Song and album About'), findsOneWidget);
    expect(find.text('Gemini writes song and album background'), findsOneWidget);
    expect(find.text("Ask about the song you're playing"), findsOneWidget);
    await tester.pageBack();
    await settle(tester);

    await tapText(tester, 'Home and Memories');
    expect(find.text('Gemini writes titles and lines for your album Memories'), findsOneWidget);
    await tester.pageBack();
    await settle(tester);

    await tapText(tester, 'Magic links & sharing');
    expect(find.byType(MusicLinksScreen), findsOneWidget);
    expect(find.text('Supported apps'), findsOneWidget);
  });

  testWidgets('should_listMagicLinksUnderSmartAssistOnly_when_settingsOpen', (tester) async {
    await pump(tester, const SettingsScreen(), size: const Size(420, 2400));
    expect(find.text('Smart assist'), findsOneWidget);
    expect(find.text('Magic links & sharing'), findsNothing, reason: 'moved from Features and appearance');
  });

  testWidgets('should_keepTheRowPickedAndGoBackInThePane_when_wideWindow', (tester) async {
    await pump(tester, const SettingsScreen(), size: const Size(1280, 1600));
    await tapText(tester, 'Smart assist');
    expect(find.byType(SmartAssistScreen), findsOneWidget);
    expect(find.byType(SettingsScreen), findsOneWidget, reason: 'beside the list');

    Set<int> picked() => tester
        .widget<SettingsGroup>(find.ancestor(of: find.byType(SmartAssistRow), matching: find.byType(SettingsGroup)))
        .selected;
    expect(picked(), {0});

    await tapText(tester, 'About and Ask');
    expect(find.byType(AssistAboutScreen), findsOneWidget);
    expect(picked(), {0}, reason: 'every page under Smart assist keeps its row the open one');

    await tester.tap(find.byType(DetailBackButton).last);
    await settle(tester);
    await tapText(tester, 'Magic links & sharing');
    expect(find.byType(MusicLinksScreen), findsOneWidget);
    expect(picked(), {0}, reason: 'Magic links is a Smart assist page');
    await tester.tap(find.byType(DetailBackButton).last);
    await settle(tester);
    expect(find.byType(SmartAssistScreen), findsOneWidget);

    await tapText(tester, 'About and Ask');
    await tapText(tester, 'Song and album About');
    expect(find.byType(AiSettingsScreen), findsOneWidget);
    expect(picked(), {0});

    // Back in the pane: to the page Online AI was opened from, then to Smart assist.
    await tester.tap(find.byType(DetailBackButton).last);
    await settle(tester);
    expect(find.byType(AssistAboutScreen), findsOneWidget);
    await tester.tap(find.byType(DetailBackButton).last);
    await settle(tester);
    expect(find.byType(SmartAssistScreen), findsOneWidget);
    expect(find.byType(AssistAboutScreen), findsNothing);
  });

  test('should_returnToThePageItCameFrom_when_onlineAiGoesBack', () {
    expect(const AiPane().parent, const SmartAssistPane());
    expect(const AiPane(from: AssistLyricsPane()).parent, const AssistLyricsPane());
    expect(const AssistHomePane().parent, const SmartAssistPane());
    expect(const SmartAssistPane().parent, isNull);
    expect(const MusicLinksPane().parent, const SmartAssistPane());
    expect(const AiPane(from: AssistAboutPane()), isNot(const AiPane()));
  });
}
