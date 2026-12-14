import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/openin/music_link.dart';
import '../data/openin/open_in_settings.dart';
import '../data/shareelsewhere/friends_apps_store.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../nowplaying/haptics.dart';
import '../settings/settings_metrics.dart';
import '../shareelsewhere/share_elsewhere_strings.dart';
import '../settings/settings_page.dart';
import '../settings/settings_rows.dart';
import '../theme/tokens.dart';
import '../ui/brand/service_logos.dart';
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
/// Yoin), the friends' music apps holding Share puts first (Magic sharing,
/// 0.6.4), then how links reach Yoin.
class MusicLinksScreen extends ConsumerWidget {
  const MusicLinksScreen({super.key, this.inPane = false});

  final bool inPane;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(openInSettingsProvider);
    final settings = ref.read(openInSettingsProvider.notifier);
    return SettingsSubPage(
      title: OpenInStrings.of(context).musicLinksTitle,
      inPane: inPane,
      // Opened from Smart assist: back returns there.
      paneBack: inPane,
      children: musicLinksPageBody(
        context,
        clipboardEnabled: state.clipboardEnabled,
        onClipboardChanged: settings.setClipboardEnabled,
        isServiceEnabled: state.isServiceEnabled,
        onServiceChanged: settings.setServiceEnabled,
        friends: ref.watch(friendsAppsProvider).apps,
        onToggleFriend: ref.read(friendsAppsProvider.notifier).toggle,
      ),
    );
  }
}

/// The page's rows, stateless (Android MusicLinksPageBody), for the page and the Magic sharing tip's phone.
List<Widget> musicLinksPageBody(
  BuildContext context, {
  required bool clipboardEnabled,
  required ValueChanged<bool> onClipboardChanged,
  required bool Function(MusicLinkService service) isServiceEnabled,
  required void Function(MusicLinkService service, bool on) onServiceChanged,
  required List<MusicLinkService> friends,
  required ValueChanged<MusicLinkService> onToggleFriend,
}) {
  final strings = OpenInStrings.of(context);
  final shareStrings = ShareElsewhereStrings.of(context);
  final theme = Theme.of(context);
  final note = theme.textTheme.bodyMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant);
  return [
    SettingsSegments(
      children: [
        _SwitchRow(
          key: const ValueKey('clipboard-links'),
          lead: const SettingsRowIcon(icon: YoinSymbols.link),
          title: strings.clipboardLinksTitle,
          summary: strings.clipboardLinksSummary,
          on: clipboardEnabled,
          onChanged: onClipboardChanged,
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
            on: isServiceEnabled(service),
            onChanged: (on) => onServiceChanged(service, on),
          ),
      ],
    ),
    const SizedBox(height: SettingsMetrics.groupLabelGap),
    Padding(
      padding: const EdgeInsets.symmetric(horizontal: SettingsMetrics.labelInset),
      child: Text(strings.linkServicesNote, style: note),
    ),
    const SizedBox(height: SettingsMetrics.sectionGap),
    // Magic sharing (0.6.4): the apps holding Share puts first (docs/share-elsewhere.md).
    SettingsGroup(
      title: shareStrings.friendsSettingsLabel,
      children: [
        for (final service in ShareElsewhereServices.order)
          _FriendAppRow(
            key: friendAppRowKey(service),
            service: service,
            title: strings.service(service),
            rank: friends.indexOf(service),
            onToggle: () => onToggleFriend(service),
          ),
      ],
    ),
    const SizedBox(height: SettingsMetrics.groupLabelGap),
    Padding(
      padding: const EdgeInsets.symmetric(horizontal: SettingsMetrics.labelInset),
      child: Text(shareStrings.friendsSettingsNote, style: note),
    ),
    const SizedBox(height: SettingsMetrics.sectionGap),
    SettingsSegments(
      children: [
        SettingsItem(icon: YoinSymbols.share, title: strings.shareTitle, summary: strings.shareBody),
        SettingsItem(icon: YoinSymbols.search, title: strings.crossTitle, summary: strings.crossBody),
      ],
    ),
  ];
}

/// A friends' app row's key (tests and the tips' demo touch find it by it).
Key friendAppRowKey(MusicLinkService service) => ValueKey('friend-app-${service.wire}');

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

/// A friends' app row (MusicLinksPage FriendAppRow): its badge, its name, and
/// its place in the order (1, 2, …) once picked; the whole row picks it or
/// lets it go. A screen reader hears a selectable row with its place.
class _FriendAppRow extends StatelessWidget {
  const _FriendAppRow({
    super.key,
    required this.service,
    required this.title,
    required this.rank,
    required this.onToggle,
  });

  final MusicLinkService service;
  final String title;
  final int rank;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final picked = rank >= 0;
    return MergeSemantics(
      child: Semantics(
        selected: picked,
        value: picked ? '${rank + 1}' : null,
        child: SettingsItem(
          leading: LinkServiceBadge(service),
          title: title,
          onTap: () {
            YoinHaptics.tick();
            onToggle();
          },
          trailing: ExcludeSemantics(
            child: Container(
              width: OpenInCardTokens.friendRank,
              height: OpenInCardTokens.friendRank,
              alignment: Alignment.center,
              decoration: picked
                  ? BoxDecoration(color: scheme.primary, shape: BoxShape.circle)
                  : BoxDecoration(
                      shape: BoxShape.circle,
                      border: Border.all(color: scheme.outline, width: OpenInCardTokens.friendRankStroke),
                    ),
              child: picked
                  ? Text(
                      '${rank + 1}',
                      style: theme.textTheme.labelMedium!.copyWith(fontWeight: FontWeight.w700, color: scheme.onPrimary),
                    )
                  : null,
            ),
          ),
        ),
      ),
    );
  }
}

/// A link service's badge (Android LinkServiceBadge): its logo (Simple Icons,
/// [ServiceLogo]; a monogram where Yoin has none) on a neutral circle, the
/// same badge for every app, no brand colour.
class LinkServiceBadge extends StatelessWidget {
  const LinkServiceBadge(this.service, {super.key});

  final MusicLinkService service;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      width: OpenInCardTokens.badge,
      height: OpenInCardTokens.badge,
      decoration: BoxDecoration(color: colors.surfaceContainerHighest, shape: BoxShape.circle),
      alignment: Alignment.center,
      child: ServiceLogo(service, size: OpenInCardTokens.badgeMark, ink: colors.onSurfaceVariant),
    );
  }
}
