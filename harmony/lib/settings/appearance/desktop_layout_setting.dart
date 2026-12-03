import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../desktop/desktop_layout.dart';
import '../../desktop/desktop_strings.dart';
import '../../nowplaying/haptics.dart';
import '../../ui/component/seam/seam.dart';
import '../backup/playlist_backup_metrics.dart';
import '../backup/playlist_restore_sheet.dart' show ConnectedToggle;
import '../settings_components.dart';
import '../settings_metrics.dart';

/// Settings › Appearance › Desktop layout (Android DesktopLayoutSection): Auto (desktop windows only),
/// On (any window of 960 × 600 or more, a tablet's full screen too) or Off, as connected toggles, with
/// the summary under them. The shell follows the choice at once.
class DesktopLayoutSection extends ConsumerWidget {
  const DesktopLayoutSection({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = DesktopStrings.of(context);
    final theme = Theme.of(context);
    final mode = ref.watch(desktopLayoutModeProvider);
    final foot = theme.textTheme.bodyMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant);
    String label(DesktopLayoutMode m) => switch (m) {
      DesktopLayoutMode.auto => strings.layoutAuto,
      DesktopLayoutMode.on => strings.layoutOn,
      DesktopLayoutMode.off => strings.layoutOff,
    };
    const modes = DesktopLayoutMode.values;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SettingsGroupLabel(title: strings.layoutTitle),
        const SizedBox(height: SettingsMetrics.groupLabelGap),
        Row(
          children: [
            for (final (i, option) in modes.indexed) ...[
              if (i > 0) const SizedBox(width: PlaylistBackupMetrics.actionGap),
              Expanded(
                child: Semantics(
                  inMutuallyExclusiveGroup: true,
                  checked: option == mode,
                  child: ConnectedToggle(
                    key: ValueKey('desktop_layout_${option.key}'),
                    label: label(option),
                    checked: option == mode,
                    index: i,
                    count: modes.length,
                    onTap: () {
                      if (option == mode) return;
                      YoinHaptics.tick();
                      ref.read(desktopLayoutModeProvider.notifier).select(option);
                    },
                  ),
                ),
              ),
            ],
          ],
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(
            SettingsMetrics.labelInset,
            SettingsMetrics.groupLabelGap,
            SettingsMetrics.labelInset,
            0,
          ),
          child: SeamFade(fontSize: foot.fontSize ?? 14, child: Text(strings.layoutSummary, style: foot)),
        ),
      ],
    );
  }
}
