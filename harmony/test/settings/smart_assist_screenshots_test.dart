// Screenshots of Settings › Smart assist (parity of Android #438's SmartAssistPage): the Settings list with its
// row, the page with its doodle header (with and without a key), its Lyrics / About and Ask / Home and Memories
// pages, Magic links & sharing and Online AI, on a phone held portrait (412 × 915) and in the list-detail of a wide window (1280 × 800),
// light and dark, English and Chinese, with the app's fonts (Google Sans Flex, HarmonyOS Sans SC, Yoin
// Symbols); the doodle drawn in and resting. Off by default:
//
//   flutter test test/settings/smart_assist_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// Writes PNGs into YOIN_SCREENSHOT_DIR; HarmonyOS Sans SC is read from YOIN_CJK_FONT_DIR, else ~/Library/Fonts.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/ai/ai_client.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/openin/music_links_screen.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/platform/window/display_corners.dart';
import 'package:yoin/settings/ai_settings_screen.dart';
import 'package:yoin/settings/ai_settings_view_model.dart';
import 'package:yoin/settings/settings_screen.dart';
import 'package:yoin/settings/smart_assist_screen.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/fake_ai_client.dart';
import '../support/fake_music_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _phone = Size(412, 915);
const _wide = Size(1280, 800);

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
  final cjk = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [
    for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf',
  ]);
}

class _Display implements DisplayCorners {
  const _Display();

  @override
  Future<double?> cornerRadius() async => null;
}

void main() {
  setUpAll(_loadFonts);

  Future<void> settle(WidgetTester tester, [int frames = 50]) async {
    for (var i = 0; i < frames; i++) {
      await tester.runAsync(() => Future<void>.delayed(Duration.zero));
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  Future<void> shoot(
    WidgetTester tester, {
    required String name,
    required Widget home,
    required Brightness brightness,
    required String lang,
    Size size = _phone,
    bool withKey = true,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    addTearDown(tester.view.reset);
    final secrets = InMemoryStore();
    if (withKey) secrets.values[AiSettingsStore.geminiKeyKey] = 'demo-key';
    final boundary = GlobalKey();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: ProviderScope(
          overrides: [
            keyValueStoreProvider.overrideWithValue(InMemoryStore()),
            secretStoreProvider.overrideWithValue(secrets),
            musicSourceFactoryProvider.overrideWithValue((_) => FakeMusicSource()),
            displayCornersProvider.overrideWithValue(const _Display()),
            aiClientProvider.overrideWithValue(FakeAiClient()),
            aiRecentSongsProvider.overrideWith((ref) => Future.value(const <AiRecentSong>[])),
            aiLinkOpenerProvider.overrideWithValue((url) async => true),
          ],
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            // No InkSparkle: this toolchain can't load its shader.
            theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
            locale: Locale(lang),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            builder: (context, child) => YoinWindowScope.measured(child: child!),
            home: home,
          ),
        ),
      ),
    );
    await settle(tester);
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 1));
  }

  for (final brightness in Brightness.values) {
    for (final lang in ['en', 'zh']) {
      final tag = '${brightness.name}-$lang';
      Future<void> phone(WidgetTester tester, String name, Widget home, {bool withKey = true}) => shoot(
        tester,
        name: 'phone-$name-$tag',
        home: home,
        brightness: brightness,
        lang: lang,
        withKey: withKey,
      );
      Future<void> wide(WidgetTester tester, String name, SettingsPane pane) => shoot(
        tester,
        name: 'wide-$name-$tag',
        home: SettingsScreen(initialPane: pane),
        brightness: brightness,
        lang: lang,
        size: _wide,
      );

      testWidgets('settings $tag', (t) => phone(t, 'settings', const SettingsScreen()), skip: _dir.isEmpty);
      testWidgets('smart assist $tag', (t) => phone(t, 'smart-assist', const SmartAssistScreen()), skip: _dir.isEmpty);
      testWidgets(
        'smart assist no key $tag',
        (t) => phone(t, 'smart-assist-nokey', const SmartAssistScreen(), withKey: false),
        skip: _dir.isEmpty,
      );
      testWidgets('lyrics $tag', (t) => phone(t, 'assist-lyrics', const AssistLyricsScreen()), skip: _dir.isEmpty);
      testWidgets('about $tag', (t) => phone(t, 'assist-about', const AssistAboutScreen()), skip: _dir.isEmpty);
      testWidgets('home $tag', (t) => phone(t, 'assist-home', const AssistHomeScreen()), skip: _dir.isEmpty);
      testWidgets('online ai $tag', (t) => phone(t, 'online-ai', const AiSettingsScreen()), skip: _dir.isEmpty);
      testWidgets('magic links $tag', (t) => phone(t, 'magic-links', const MusicLinksScreen()), skip: _dir.isEmpty);
      testWidgets('wide smart assist $tag', (t) => wide(t, 'smart-assist', const SmartAssistPane()), skip: _dir.isEmpty);
      testWidgets('wide about $tag', (t) => wide(t, 'assist-about', const AssistAboutPane()), skip: _dir.isEmpty);
      testWidgets('wide magic links $tag', (t) => wide(t, 'magic-links', const MusicLinksPane()), skip: _dir.isEmpty);
    }
  }
}
