import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/openin/music_link.dart';
import '../data/openin/open_in_settings.dart';
import '../nowplaying/haptics.dart';
import '../settings/service_marks.dart';
import '../settings/settings_metrics.dart';
import '../settings/settings_page.dart';
import '../settings/settings_rows.dart';
import '../theme/tokens.dart';
import '../ui/component/meta_line.dart';
import 'open_in_strings.dart';

/// Settings › Smart assist › Magic links & sharing (Android SmartAssistPage's
/// MusicLinks row): whether the clipboard is checked, then how many apps'
/// links Yoin reads, quieter (a MetaLine).
class MusicLinksEntryRow extends ConsumerWidget {
  const MusicLinksEntryRow({super.key, required this.onOpen, this.trailing});

  final VoidCallback onOpen;
  final Widget? trailing;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = OpenInStrings.of(context);
    final state = ref.watch(openInSettingsProvider);
    final theme = Theme.of(context);
    return SettingsItem(
      icon: YoinSymbols.link,
      title: strings.musicLinksTitle,
      summaryContent: MetaLine(
        groups: [
          MetaPlain(state.clipboardEnabled ? strings.musicLinksSummaryOn : strings.musicLinksSummaryOff),
          MetaMuted(strings.linkServicesSummary(state.enabledCount, MusicLinkService.values.length)),
        ],
        style: theme.textTheme.bodyMedium,
        color: theme.colorScheme.onSurfaceVariant,
      ),
      trailing: trailing,
      onTap: onOpen,
    );
  }
}

/// Settings › Magic links & sharing (Android MusicLinksPage): the clipboard
/// switch, each app whose links Yoin reads with its own switch (all on by
/// default; one turned off is left alone by the clipboard and by Open in
/// Yoin), then how links reach Yoin. Android's "Friends' music apps" group
/// comes with Share elsewhere.
class MusicLinksScreen extends ConsumerWidget {
  const MusicLinksScreen({super.key, this.inPane = false});

  final bool inPane;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = OpenInStrings.of(context);
    final state = ref.watch(openInSettingsProvider);
    final settings = ref.read(openInSettingsProvider.notifier);
    final theme = Theme.of(context);
    final note = theme.textTheme.bodyMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant);
    return SettingsSubPage(
      title: strings.musicLinksTitle,
      inPane: inPane,
      // Opened from Smart assist: back returns there.
      paneBack: inPane,
      children: [
        SettingsSegments(
          children: [
            _SwitchRow(
              key: const ValueKey('clipboard-links'),
              lead: const SettingsRowIcon(icon: YoinSymbols.link),
              title: strings.clipboardLinksTitle,
              summary: strings.clipboardLinksSummary,
              on: state.clipboardEnabled,
              onChanged: settings.setClipboardEnabled,
            ),
          ],
        ),
        const SizedBox(height: SettingsMetrics.sectionGap),
        SettingsGroup(
          title: strings.linkServicesLabel,
          children: [
            for (final service in MusicLinkService.values)
              _SwitchRow(
                key: ValueKey('link-service-${service.wire}'),
                lead: LinkServiceBadge(service),
                title: strings.service(service),
                on: state.isServiceEnabled(service),
                onChanged: (on) => settings.setServiceEnabled(service, on),
              ),
          ],
        ),
        const SizedBox(height: SettingsMetrics.groupLabelGap),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: SettingsMetrics.labelInset),
          child: Text(strings.linkServicesNote, style: note),
        ),
        const SizedBox(height: SettingsMetrics.sectionGap),
        SettingsSegments(
          children: [
            SettingsItem(icon: YoinSymbols.share, title: strings.shareTitle, summary: strings.shareBody),
            SettingsItem(icon: YoinSymbols.search, title: strings.crossTitle, summary: strings.crossBody),
          ],
        ),
      ],
    );
  }
}

/// A row that is one switch to a screen reader: its tap, its words and the switch's state.
class _SwitchRow extends StatelessWidget {
  const _SwitchRow({
    super.key,
    required this.lead,
    required this.title,
    required this.on,
    required this.onChanged,
    this.summary,
  });

  final Widget lead;
  final String title;
  final String? summary;
  final bool on;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) {
    void toggle() {
      YoinHaptics.contextClick();
      onChanged(!on);
    }

    return MergeSemantics(
      child: Semantics(
        toggled: on,
        child: SettingsItem(
          leading: lead,
          title: title,
          summary: summary,
          onTap: toggle,
          trailing: ExcludeSemantics(
            child: Switch(value: on, onChanged: (_) => toggle()),
          ),
        ),
      ),
    );
  }
}

/// A link service's badge (Android LinkServiceBadge): its mark where Yoin has
/// one in the Yoin Symbols hand, else its monogram, on a neutral circle.
class LinkServiceBadge extends StatelessWidget {
  const LinkServiceBadge(this.service, {super.key});

  final MusicLinkService service;

  /// Android MusicLinkServices' monograms.
  static String monogram(MusicLinkService service) => switch (service) {
    MusicLinkService.spotify || MusicLinkService.appleMusic => '',
    MusicLinkService.tidal => 'T',
    MusicLinkService.qobuz => 'Q',
    MusicLinkService.qqMusic => 'QQ',
    MusicLinkService.netEaseMusic => '网', // i18n-allow: the app's own mark
    MusicLinkService.amazonMusic => 'a',
    MusicLinkService.lineMusic => 'L',
    MusicLinkService.deezer => 'D',
  };

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final ink = colors.onSurfaceVariant;
    final mark = switch (service) {
      MusicLinkService.spotify => ServiceMark.spotify,
      MusicLinkService.appleMusic => ServiceMark.appleMusic,
      _ => null,
    };
    return Container(
      width: OpenInCardTokens.badge,
      height: OpenInCardTokens.badge,
      decoration: BoxDecoration(color: colors.surfaceContainerHighest, shape: BoxShape.circle),
      alignment: Alignment.center,
      child: mark != null
          ? ServiceMarkIcon(mark, size: OpenInCardTokens.badgeMark, color: ink)
          : Text(
              monogram(service),
              maxLines: 1,
              style: Theme.of(context).textTheme.labelLarge!.copyWith(color: ink, fontWeight: FontWeight.w700),
            ),
    );
  }
}
