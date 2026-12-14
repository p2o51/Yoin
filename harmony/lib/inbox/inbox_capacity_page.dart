/// 收件箱容量 (Android ui/inbox/InboxCapacityPage.kt): what the free Inbox
/// holds and how it makes room. No purchase yet ([InboxRelease.showsPurchase]
/// is off): the page only explains. A debug build can switch the unlimited
/// Inbox on to try it.
library;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../settings/settings_page.dart';
import 'inbox_strings.dart';

class InboxCapacityPage extends ConsumerWidget {
  const InboxCapacityPage({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    ref.watch(inboxRevisionProvider);
    final strings = InboxStrings.of(context);
    final repository = ref.watch(inboxRepositoryProvider);
    final text = Theme.of(context).textTheme;
    final colors = Theme.of(context).colorScheme;
    return SettingsSubPage(
      title: strings.fullTitle,
      children: [
        Text(strings.fullBody(InboxCapacity.freeLimit), style: text.bodyLarge),
        const SizedBox(height: 12),
        Text(strings.fullOption, style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant)),
        if (InboxRelease.showsPurchase) ...[
          const SizedBox(height: 24),
          FilledButton(onPressed: null, child: Text(strings.fullUnlock)),
        ],
        const SizedBox(height: 24),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton.tonal(onPressed: () => Navigator.of(context).maybePop(), child: Text(strings.fullOk)),
        ),
        if (kDebugMode && repository.debug) ...[
          const SizedBox(height: 24),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            title: Text(strings.debugUnlimited),
            value: repository.unlimited,
            onChanged: (on) => repository.setDebugUnlimited(on),
          ),
        ],
      ],
    );
  }
}
