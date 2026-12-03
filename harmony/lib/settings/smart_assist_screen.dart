import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/ai/ai_settings.dart';
import '../home/widgets/seam.dart' show SeamFade;
import '../openin/music_links_screen.dart';
import '../ui/component/doodle/doodle.dart';
import '../ui/navigation/yoin_push_route.dart';
import 'ai_settings_screen.dart';
import 'settings_metrics.dart';
import 'settings_page.dart';
import 'settings_pane.dart';
import 'settings_rows.dart';
import 'settings_strings.dart';

/*
 * Settings › Smart assist (智慧辅助; Android SmartAssistPage.kt, owner 2026-12-02): what used to be AI features, plus Magic links.
 * The page opens on an illustration (SmartAssistHeader), then the assists as rows, each into its own page:
 *
 *   While you listen — Lyrics (translation) · About and Ask (About, Ask) · Home and Memories (Memories titles) ·
 *   Magic links & sharing (clipboard, each app's switch; MusicLinksScreen)
 *   Models and services — Online AI (the old AI page: service, tier, key, language, Try a song)
 *
 * A feature sits where the user meets it (lyrics page, About, Home), not by which model runs it. HarmonyOS has
 * what Android's online AI service does here; what Android runs on Gemini Nano or Lyra Sing (finding lyrics by
 * the original release name, Sing, suggested questions, the Home greeting, Lyric Cards) and so the On-device
 * models row are not on HarmonyOS.
 */

/// Settings › Features and appearance › Smart assist (Android SmartAssistItem): the service in use (only the
/// service: Online AI names the tier), or that no key is set; opens [SmartAssistScreen] (in the right pane on a
/// wide window).
class SmartAssistRow extends ConsumerWidget {
  const SmartAssistRow({super.key, this.trailing, this.onOpen});

  final Widget? trailing;

  /// The list-detail's opener; null pushes the page.
  final VoidCallback? onOpen;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = SettingsStrings.of(context);
    final ai = ref.watch(aiSettingsProvider).value ?? const AiSettings();
    return SettingsItem(
      icon: YoinSymbols.sparkle,
      title: strings.assistTitle,
      // Without a key the row says what is inside (Magic links works without one).
      summary: ai.isReady ? strings.aiProvider(ai.provider) : strings.assistSummaryEmpty,
      trailing: trailing,
      onTap: onOpen ?? () => openSmartAssistPage(context, const SmartAssistPane()),
    );
  }
}

/// Smart assist, its own page.
class SmartAssistScreen extends ConsumerWidget {
  const SmartAssistScreen({super.key, this.inPane = false});

  final bool inPane;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = SettingsStrings.of(context);
    final ai = ref.watch(aiSettingsProvider).value ?? const AiSettings();
    void open(SettingsPane pane) => openSmartAssistPage(context, pane);
    return SettingsSubPage(
      title: strings.assistTitle,
      inPane: inPane,
      children: [
        const SmartAssistHeader(),
        const SizedBox(height: SettingsMetrics.sectionGap),
        SettingsGroup(
          title: strings.assistGroupListening,
          children: [
            SettingsItem(
              key: const ValueKey('assist-lyrics'),
              icon: YoinSymbols.lyrics,
              title: strings.assistLyricsTitle,
              summary: ai.isReady ? strings.assistTranslationBy(ai.provider) : strings.assistAiNoKey,
              onTap: () => open(const AssistLyricsPane()),
            ),
            SettingsItem(
              key: const ValueKey('assist-about'),
              icon: YoinSymbols.dialogue,
              title: strings.assistAboutTitle,
              summary: ai.isReady ? strings.assistAsk(ai.provider) : strings.assistAiNoKey,
              onTap: () => open(const AssistAboutPane()),
            ),
            SettingsItem(
              key: const ValueKey('assist-home'),
              icon: YoinSymbols.home,
              title: strings.assistHomeTitle,
              // Android leads with the Home greeting (Gemini Nano); here the page holds Memories titles alone.
              summary: ai.isReady ? strings.assistMemoriesTitle : strings.assistAiNoKey,
              onTap: () => open(const AssistHomePane()),
            ),
            MusicLinksEntryRow(onOpen: () => open(const MusicLinksPane())),
          ],
        ),
        const SizedBox(height: SettingsMetrics.sectionGap),
        SettingsGroup(
          title: strings.assistGroupModels,
          children: [
            SettingsItem(
              key: const ValueKey('assist-online-ai'),
              icon: YoinSymbols.sparkle,
              title: strings.assistOnlineAiTitle,
              summary: ai.isReady ? onlineAiSummary(strings, ai) : strings.assistAiNoKey,
              onTap: () => open(const AiPane()),
            ),
          ],
        ),
      ],
    );
  }
}

/// Online AI's row: "Gemini (Good)", Custom with its model, or a one-tier service alone (Android
/// assist_service_with_tier; Rebecca: the tier beside the service, not as a word of its own).
String onlineAiSummary(SettingsStrings strings, AiSettings ai) {
  final service = strings.aiProvider(ai.provider);
  final detail = switch (ai.provider) {
    AiProvider.custom => ai.modelId,
    final p when p.tiers.length > 1 => strings.aiTier(ai.activeTier),
    _ => null,
  };
  return detail == null || detail.isEmpty ? service : strings.assistServiceWithTier(service, detail);
}

/// Smart assist › Lyrics: translation by the AI service, into the answer language.
class AssistLyricsScreen extends ConsumerWidget {
  const AssistLyricsScreen({super.key, this.inPane = false});

  final bool inPane;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = SettingsStrings.of(context);
    final ai = ref.watch(aiSettingsProvider).value ?? const AiSettings();
    return SettingsSubPage(
      title: strings.assistLyricsTitle,
      inPane: inPane,
      paneBack: inPane,
      children: [
        SettingsSegments(
          children: [
            SettingsItem(
              key: const ValueKey('assist-translation'),
              icon: YoinSymbols.translate,
              title: strings.assistLyricsTranslationTitle,
              summary: strings.assistLyricsTranslationBody(ai.provider, ai.targetLanguage),
              onTap: () => openSmartAssistPage(context, const AiPane(from: AssistLyricsPane())),
            ),
          ],
        ),
      ],
    );
  }
}

/// Smart assist › About and Ask: About and Ask, both by the AI service.
class AssistAboutScreen extends ConsumerWidget {
  const AssistAboutScreen({super.key, this.inPane = false});

  final bool inPane;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = SettingsStrings.of(context);
    final ai = ref.watch(aiSettingsProvider).value ?? const AiSettings();
    return SettingsSubPage(
      title: strings.assistAboutTitle,
      inPane: inPane,
      paneBack: inPane,
      children: [
        SettingsSegments(
          children: [
            SettingsItem(
              key: const ValueKey('assist-about-info'),
              icon: YoinSymbols.article,
              title: strings.assistAboutInfoTitle,
              summary: strings.assistAboutInfoBody(ai.provider),
              onTap: () => openSmartAssistPage(context, const AiPane(from: AssistAboutPane())),
            ),
            SettingsItem(
              key: const ValueKey('assist-ask'),
              icon: YoinSymbols.dialogue,
              title: strings.assistAsk(ai.provider),
              summary: strings.assistAboutAskBody,
            ),
          ],
        ),
      ],
    );
  }
}

/// Smart assist › Home and Memories: Memories titles by the AI service.
class AssistHomeScreen extends ConsumerWidget {
  const AssistHomeScreen({super.key, this.inPane = false});

  final bool inPane;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = SettingsStrings.of(context);
    final ai = ref.watch(aiSettingsProvider).value ?? const AiSettings();
    return SettingsSubPage(
      title: strings.assistHomeTitle,
      inPane: inPane,
      paneBack: inPane,
      children: [
        SettingsSegments(
          children: [
            SettingsItem(
              key: const ValueKey('assist-memories'),
              icon: YoinSymbols.memory,
              title: strings.assistMemoriesTitle,
              summary: strings.assistMemoriesBody(ai.provider),
              onTap: () => openSmartAssistPage(context, const AiPane(from: AssistHomePane())),
            ),
          ],
        ),
      ],
    );
  }
}

/// Opens a Smart assist page: in the wide window's right pane (back returns to the page it came from), else
/// pushed.
void openSmartAssistPage(BuildContext context, SettingsPane pane) {
  final openInPane = SettingsPaneScope.maybeOf(context);
  if (openInPane != null) {
    openInPane(pane);
    return;
  }
  final page = switch (pane) {
    AssistLyricsPane() => const AssistLyricsScreen(),
    AssistAboutPane() => const AssistAboutScreen(),
    AssistHomePane() => const AssistHomeScreen(),
    AiPane() => const AiSettingsScreen(),
    MusicLinksPane() => const MusicLinksScreen(),
    _ => const SmartAssistScreen(),
  };
  Navigator.of(context).push(YoinPushRoute<void>(builder: (_) => page));
}

// ── Header ─────────────────────────────────────────────────────────────

/// A translation line under a lyric, a hair lighter than the lyric's (Android TranslationWeight).
const double _translationWeight = 2.2;

/// The doodle at the top of Smart assist (Android SmartAssistHeader's mother form), in the shared doodle hand: a
/// tilted lyric sheet with a translation under each line, a sparkle at its corner, and a ribbon pulled out of the
/// sheet that loops once and lands as a note. Android's marks, order, inks and delays; the sheet's corners are
/// its resting ones.
final List<DoodleMark> smartAssistDoodleMarks = [
  DoodleFill('M30 34 L142 24 L150 138 L40 148 Z', DoodleInk.paper, delayMs: 0),
  DoodleLine('M30 34 L142 24 L150 138 L40 148 Z', DoodleInk.secondary, width: DoodleWeight.outline, delayMs: 100, long: true),
  DoodleLine('M128 140 C130 130 134 124 149 121', DoodleInk.secondary, width: DoodleWeight.outline, delayMs: 850),
  DoodleLine('M48 58 C72 54 100 57 126 51', DoodleInk.primary, width: DoodleWeight.line, delayMs: 1000),
  DoodleLine('M50 71 C64 69 80 71 98 68', DoodleInk.tertiary, width: _translationWeight, delayMs: 1250),
  DoodleLine('M50 94 C76 90 102 93 130 87', DoodleInk.primary, width: DoodleWeight.line, delayMs: 1450),
  DoodleLine('M52 107 C66 105 84 107 104 104', DoodleInk.tertiary, width: _translationWeight, delayMs: 1700),
  DoodleFill.path(doodleSparkle(const Offset(156, 20), 12), DoodleInk.tertiary, delayMs: 1900, rotationDegrees: 12),
  DoodleFill(doodleDot(177.5, 38, 3.5), DoodleInk.primary, delayMs: 2050),
  DoodleLine(
    'M150 98 C164 100 170 80 182 76 C196 72 202 90 192 98 C182 106 174 88 186 78 '
    'C198 68 214 76 214 92 C214 96 214 100 214 104',
    DoodleInk.primary,
    width: DoodleWeight.ribbon,
    delayMs: 2100,
    long: true,
  ),
  DoodleFill('M196 122 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z', DoodleInk.secondary, delayMs: 3000, rotationDegrees: -22),
  DoodleLine('M215 119 C214.7 114 214.3 109 214 104', DoodleInk.secondary, width: DoodleWeight.line, delayMs: 3050),
  DoodleLine('M232 70 C234.7 67.3 237.3 64.7 240 62', DoodleInk.tertiary, width: DoodleWeight.outline, delayMs: 3250),
  DoodleLine('M238 86 C241.3 85.3 244.7 84.7 248 84', DoodleInk.tertiary, width: DoodleWeight.outline, delayMs: 3350),
];

/// The top of Smart assist: the doodle draws itself in and rests, the caption under it. Android's header then
/// turns the doodle into each assist's own UI and back (the clipboard card, bilingual lyrics, an Ask bubble,
/// Home's greeting); here it shows its resting frame. Reduced motion: drawn, still. Decorative: the rows below
/// say the same.
class SmartAssistHeader extends StatelessWidget {
  const SmartAssistHeader({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final caption = theme.textTheme.bodyMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant);
    return ExcludeSemantics(
      child: Column(
        key: const ValueKey('assist-header'),
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          LayoutBuilder(
            builder: (context, constraints) {
              final width = constraints.maxWidth.clamp(0.0, SettingsMetrics.assistHeaderMaxWidth);
              return Center(
                child: SizedBox(
                  width: width,
                  height: width * doodleViewBoxHeight / doodleViewBoxWidth,
                  child: Doodle(marks: smartAssistDoodleMarks),
                ),
              );
            },
          ),
          const SizedBox(height: SettingsMetrics.assistHeaderGap),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: SettingsMetrics.labelInset),
            child: SeamFade(
              fontSize: caption.fontSize ?? 14,
              child: Text(
                SettingsStrings.of(context).assistCaption,
                style: caption,
                textAlign: TextAlign.center,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
