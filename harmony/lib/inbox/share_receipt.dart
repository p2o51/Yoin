/// Share to Yoin's receipt (YOI-46; Android ui/inbox/share/ShareToInboxSheet.kt):
/// what sharing into the Inbox did — kept (its cover, title and "已存入收件箱",
/// or "已在收件箱"), still reading the link, kept to match later, no music
/// link found, or refused with a reason. HarmonyOS opens the app for a share
/// (no share extension of its own), so the receipt is a sheet over Yoin
/// rather than over the sharing app.
library;

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/inbox/inbox_audio_files.dart';
import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/inbox/share_to_inbox.dart';
import '../data/inbox/text_song_list.dart';
import '../data/openin/music_link_metadata.dart';
import '../data/openin/open_in_coordinator.dart';
import '../shell/bar_suppression.dart';
import '../shell/shell_state.dart';
import '../ui/component/media_artwork.dart';
import '../ui/component/surface_container_sheet.dart';
import 'inbox_strings.dart';
import 'inbox_text_list_page.dart';
import 'inbox_texts.dart';

/// Keeps [text] shared to Yoin in the Inbox and shows the receipt over the app. [known]: what its link names, when that
/// was read already.
Future<void> showShareToInboxSheet(
  BuildContext context,
  ProviderContainer container,
  String text, {
  MusicLinkMetadata? known,
}) {
  final state = container.read(shareToInboxProvider).share(text, known: known);
  return _show(context, state, text: text);
}

/// Keeps audio [files] shared to Yoin and shows the receipt.
Future<void> showShareFilesToInboxSheet(
  BuildContext context,
  ProviderContainer container,
  List<SharedAudio> files, {
  String? appName,
}) {
  final state = container.read(shareToInboxProvider).shareFiles(files, appName: appName);
  return _show(context, state);
}

Future<void> _show(BuildContext context, ValueListenable<ShareToInboxState> state, {String? text}) =>
    showSurfaceContainerSheet<void>(
      context: context,
      builder: (sheet) => ChromeBarSuppression(
        child: SafeArea(
          child: ShareReceipt(state: state, text: text, onDone: () => Navigator.of(sheet).maybePop()),
        ),
      ),
    );

class ShareReceipt extends ConsumerWidget {
  const ShareReceipt({super.key, required this.state, required this.onDone, this.text});

  final ValueListenable<ShareToInboxState> state;
  final VoidCallback onDone;

  /// What was shared, for Open in Yoin and the text list.
  final String? text;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = InboxStrings.of(context);
    return ValueListenableBuilder<ShareToInboxState>(
      valueListenable: state,
      builder: (context, s, _) => Padding(
        padding: const EdgeInsets.fromLTRB(24, 0, 24, 16),
        child: switch (s) {
          ShareToInboxSaving() => _Line(title: strings.shareSaving, busy: true),
          ShareToInboxNoLink(:final text) => _noLink(context, ref, strings, text),
          ShareToInboxRefused(:final reason) => _refused(strings, reason),
          final ShareToInboxKept kept => _kept(context, ref, strings, kept),
        },
      ),
    );
  }

  Widget _buttons(List<Widget> children) => Padding(
    padding: const EdgeInsets.only(top: 16),
    child: Wrap(spacing: 8, runSpacing: 8, alignment: WrapAlignment.end, children: children),
  );

  Widget _noLink(BuildContext context, WidgetRef ref, InboxStrings strings, String shared) {
    final list = TextSongListParser.parse(shared);
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _Line(title: strings.shareNoLink, body: strings.shareNoLinkBody, icon: YoinSymbols.link),
        _buttons([
          if (list.isList)
            FilledButton.tonal(
              onPressed: () {
                onDone();
                final navigator = appNavigatorKey.currentContext;
                if (navigator != null) unawaited(openInboxTextList(navigator, shared));
              },
              child: Text('${strings.textListTitle} · ${strings.matchTracks(list.songs.length)}'),
            ),
          TextButton(
            onPressed: () {
              onDone();
              unawaited(ref.read(openInCoordinatorProvider.notifier).offerShared(shared));
            },
            child: Text(strings.shareSearch),
          ),
          FilledButton(onPressed: onDone, child: Text(strings.shareDone)),
        ]),
      ],
    );
  }

  Widget _refused(InboxStrings strings, ShareRefusal reason) {
    final (title, body) = switch (reason) {
      ShareRefusal.ownServer => (strings.shareOwnServer, strings.shareOwnServerBody),
      ShareRefusal.needsPublicShare => (strings.shareNeedsPublic, strings.shareNeedsPublicBody),
      ShareRefusal.shareExpired => (strings.shareShareExpired, strings.shareShareExpiredBody),
      ShareRefusal.notAudio => (strings.shareNotAudio, strings.shareNotAudioBody),
      ShareRefusal.fileUnreadable => (strings.shareFileFailed, strings.shareFileFailedBody),
    };
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _Line(title: title, body: body, icon: YoinSymbols.info),
        _buttons([FilledButton(onPressed: onDone, child: Text(strings.shareDone))]),
      ],
    );
  }

  Widget _kept(BuildContext context, WidgetRef ref, InboxStrings strings, ShareToInboxKept kept) {
    final colors = Theme.of(context).colorScheme;
    final textTheme = Theme.of(context).textTheme;
    final title = kept.title ?? (kept.resolving ? strings.shareReading : inboxKindLabel(strings, kept.kind));
    final sub = [?kept.artist, if (kept.willMatchLater) strings.shareMatchLater].join(' · ');
    final link = kept.link;
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(kept.alreadyListed ? strings.shareAlready : strings.shareSaved, style: textTheme.titleLarge),
        const SizedBox(height: 4),
        Text(strings.shareWhere, style: textTheme.bodyMedium?.copyWith(color: colors.onSurfaceVariant)),
        const SizedBox(height: 16),
        Row(
          children: [
            SizedBox.square(
              dimension: 56,
              child: MediaArtwork(
                url: kept.artworkUrl,
                fallbackIcon: switch (kept.kind) {
                  InboxKind.album => YoinSymbols.album,
                  InboxKind.playlist => YoinSymbols.playlist,
                  _ => YoinSymbols.musicNote,
                },
                letterName: kept.kind == InboxKind.playlist ? kept.title ?? '' : null,
                circle: kept.kind == InboxKind.song,
                radius: 12,
              ),
            ),
            const SizedBox(width: 16),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(title, maxLines: 2, overflow: TextOverflow.ellipsis, style: textTheme.titleMedium),
                  if (sub.isNotEmpty)
                    Text(
                      sub,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                    ),
                ],
              ),
            ),
            if (kept.resolving) const SizedBox.square(dimension: 20, child: CircularProgressIndicator(strokeWidth: 2)),
          ],
        ),
        _buttons([
          if (link != null)
            TextButton(
              onPressed: () {
                onDone();
                unawaited(ref.read(openInCoordinatorProvider.notifier).offerShared(link.canonicalUrl));
              },
              child: Text(strings.shareOpen),
            ),
          FilledButton(onPressed: onDone, child: Text(strings.shareDone)),
        ]),
      ],
    );
  }
}

class _Line extends StatelessWidget {
  const _Line({required this.title, this.body, this.icon, this.busy = false});

  final String title;
  final String? body;
  final IconData? icon;
  final bool busy;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (busy)
          const Padding(
            padding: EdgeInsets.only(top: 4, right: 16),
            child: SizedBox.square(dimension: 20, child: CircularProgressIndicator(strokeWidth: 2)),
          )
        else if (icon != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: 2, end: 16),
            child: Icon(icon, color: colors.onSurfaceVariant),
          ),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title, style: text.titleLarge),
              if (body != null) ...[
                const SizedBox(height: 4),
                Text(body!, style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant)),
              ],
            ],
          ),
        ),
      ],
    );
  }
}
