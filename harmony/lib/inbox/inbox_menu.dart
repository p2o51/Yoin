/// The menu of a thing in the Inbox (Android ui/inbox/InboxPieceMenu.kt's sheet): what it is, then what can be done
/// with it. A sheet by touch; at the pointer in the desktop shell.
library;

import 'package:flutter/material.dart';

import '../shell/bar_suppression.dart';
import '../theme/tokens.dart';
import '../ui/component/desktop_context_menu.dart';

/// One row of [showInboxMenu].
@immutable
final class InboxMenuAction {
  const InboxMenuAction({required this.label, required this.icon, required this.onTap, this.key});

  final String label;
  final IconData icon;
  final VoidCallback onTap;
  final Key? key;
}

/// Opens the menu of [title] ([subtitle] under it, [cover] before it): [groups] with a line between them. A row's own
/// doing comes after the sheet has gone: what the sheet is about may be gone after.
Future<void> showInboxMenu(
  BuildContext context, {
  required String title,
  required Widget cover,
  required List<List<InboxMenuAction>> groups,
  String? subtitle,
}) async {
  final shown = [
    for (final group in groups)
      if (group.isNotEmpty) group,
  ];
  final at = desktopContextMenuAnchor(context);
  if (at != null) {
    return showDesktopContextMenu(
      context,
      position: at,
      builder: (_) => DesktopMenu(
        header: DesktopMenuHeader(title: title, subtitle: subtitle),
        groups: [
          for (final group in shown)
            [for (final row in group) DesktopMenuAction(label: row.label, icon: row.icon, onTap: row.onTap)],
        ],
      ),
    );
  }
  final chosen = await showModalBottomSheet<InboxMenuAction>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (_) => ChromeBarSuppression(
      child: _InboxMenuBody(title: title, subtitle: subtitle, cover: cover, groups: shown),
    ),
  );
  chosen?.onTap();
}

class _InboxMenuBody extends StatelessWidget {
  const _InboxMenuBody({required this.title, required this.subtitle, required this.cover, required this.groups});

  final String title;
  final String? subtitle;
  final Widget cover;
  final List<List<InboxMenuAction>> groups;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final under = subtitle?.trim() ?? '';
    return SafeArea(
      top: false,
      child: SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(8, 0, 8, 12),
              child: Row(
                children: [
                  SizedBox.square(dimension: SheetTokens.trackMenuCover, child: cover),
                  const SizedBox(width: 16),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(title, maxLines: 1, overflow: TextOverflow.ellipsis, style: text.titleMedium),
                        if (under.isNotEmpty)
                          Text(
                            under,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                          ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            for (final (i, group) in groups.indexed) ...[
              if (i > 0) Divider(height: 17, indent: 8, endIndent: 8, color: colors.outlineVariant),
              for (final row in group)
                InkWell(
                  key: row.key,
                  borderRadius: BorderRadius.circular(16),
                  onTap: () => Navigator.of(context).pop(row),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: 56),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
                      child: Row(
                        children: [
                          Icon(row.icon, color: colors.onSurfaceVariant),
                          const SizedBox(width: 16),
                          Expanded(child: Text(row.label, style: text.bodyLarge)),
                        ],
                      ),
                    ),
                  ),
                ),
            ],
          ],
        ),
      ),
    );
  }
}
