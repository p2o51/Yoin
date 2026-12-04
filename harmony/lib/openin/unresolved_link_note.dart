import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../platform/browser/url_opener.dart';
import '../theme/tokens.dart';
import 'open_in_strings.dart';

/// Search opened by Open in Yoin with a link nothing could be read off
/// (Android UnresolvedLinkSearchNote): "Couldn't read details from this link"
/// and Open in browser (http(s) only).
class UnresolvedLinkNote extends ConsumerWidget {
  const UnresolvedLinkNote({super.key, required this.url});

  final String url;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = OpenInStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final uri = Uri.tryParse(url.trim());
    final openable = uri != null && (uri.isScheme('https') || uri.isScheme('http'));
    return Padding(
      padding: const EdgeInsets.symmetric(
        horizontal: OpenInCardTokens.noteMarginH,
        vertical: OpenInCardTokens.noteMarginV,
      ),
      child: Material(
        color: colors.surfaceContainerHighest,
        shape: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(OpenInCardTokens.noteCorner)),
        child: Padding(
          padding: const EdgeInsetsDirectional.fromSTEB(
            OpenInCardTokens.notePaddingStart,
            OpenInCardTokens.notePaddingV,
            OpenInCardTokens.notePaddingEnd,
            OpenInCardTokens.notePaddingV,
          ),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  strings.unresolvedLinkNote,
                  style: Theme.of(context).textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
              const SizedBox(width: OpenInCardTokens.noteGap),
              if (openable)
                TextButton(
                  onPressed: () => ref.read(urlOpenerProvider).open(uri),
                  child: Text(strings.openInBrowser),
                ),
            ],
          ),
        ),
      ),
    );
  }
}
