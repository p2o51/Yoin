/// What the Inbox's rows, sheets and pages do, in one place (Android
/// ui/inbox/InboxViewModel.kt's actions): play an entry's own audio, 加入资料库,
/// 归档 with Undo, open a link kept, 改名.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/inbox/inbox_temporary.dart';
import '../data/openin/open_in_coordinator.dart';
import '../playback/playback_controller.dart';
import '../ui/component/yoin_dialog.dart';
import 'inbox_strings.dart';

class InboxActions {
  const InboxActions(this._container, this._strings);

  factory InboxActions.of(BuildContext context, WidgetRef ref) =>
      InboxActions(ProviderScope.containerOf(context, listen: false), InboxStrings.of(context));

  final ProviderContainer _container;
  final InboxStrings _strings;

  void _say(String text, {String? actionLabel, VoidCallback? onAction}) {
    try {
      _container
          .read(playbackControllerProvider.notifier)
          .showMessage(text, actionLabel: actionLabel, onAction: onAction, long: onAction != null);
    } catch (_) {
      // No shell (tests without a player).
    }
  }

  /// 加入资料库 in [profileId] (the account in use when null); a failure says so.
  Future<bool> addToLibrary(String entryId, {String? profileId}) async {
    try {
      await _container.read(inboxCoordinatorProvider).addToLibrary(entryId, profileId: profileId);
      return true;
    } catch (_) {
      _say(_strings.addFailed);
      return false;
    }
  }

  /// 归档 with Undo. The free Inbox's first archive also explains, once, that archived items aren't kept.
  Future<void> archive(BuildContext context, String entryId) async {
    final coordinator = _container.read(inboxCoordinatorProvider);
    final result = await coordinator.archive(entryId);
    if (result == null) return;
    _say(_strings.archived, actionLabel: _strings.undo, onAction: () => unawaited(coordinator.undoArchive(result)));
    final repository = _container.read(inboxRepositoryProvider);
    if (!result.kept && !repository.archiveNoteSeen && context.mounted) {
      await repository.markArchiveNoteSeen();
      if (!context.mounted) return;
      await showYoinDialog<void>(
        context: context,
        builder: (dialog) => AlertDialog(
          content: Text(_strings.archiveNote),
          actions: [TextButton(onPressed: () => Navigator.of(dialog).pop(), child: Text(_strings.archiveNoteOk))],
        ),
      );
    }
  }

  /// Plays [entryId]'s own audio from [index]: a share read again first (its
  /// tokens may have changed; one gone says 分享链接已失效), a file only while its copy is there.
  Future<void> playOriginal(String entryId, {int index = 0}) async {
    final repository = _container.read(inboxRepositoryProvider);
    await repository.ready();
    var original = repository.original(entryId);
    final entry = repository.entry(entryId);
    if (original == null || entry == null) return;
    if (original.type == InboxOriginalType.navidromeShare) {
      final ok = await _container.read(shareToInboxProvider).refreshShare(entryId);
      original = repository.original(entryId);
      if (!ok || original == null || original.expired) {
        _say(_strings.shareExpired);
        return;
      }
    } else if (!InboxTemporaryTracks.playable(original)) {
      _say(_strings.fileMissing);
      return;
    }
    final tracks = InboxTemporaryTracks.of(entry, original);
    if (tracks.isEmpty) {
      _say(_strings.originalPlayFailed);
      return;
    }
    await _container
        .read(playbackControllerProvider.notifier)
        .playTracks(tracks, startIndex: index.clamp(0, tracks.length - 1));
  }

  /// A playlist or artist kept from a link: opened as Open in Yoin opens a link (the card, its account switcher).
  Future<void> openLink(InboxEntry entry) async {
    final url = entry.linkUrl;
    if (url == null) return;
    await _container.read(openInCoordinatorProvider.notifier).offerShared(url);
  }

  /// 改名: a file shared in with no tags, or wrong ones.
  Future<void> rename(BuildContext context, InboxEntry entry) async {
    final title = TextEditingController(text: entry.title);
    final artist = TextEditingController(text: entry.artist);
    final saved = await showYoinDialog<bool>(
      context: context,
      builder: (dialog) => AlertDialog(
        title: Text(_strings.renameTitle),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: title,
              decoration: InputDecoration(labelText: _strings.renameSong),
              autofocus: true,
            ),
            const SizedBox(height: 8),
            TextField(
              controller: artist,
              decoration: InputDecoration(labelText: _strings.renameArtist),
            ),
          ],
        ),
        actions: [
          TextButton(onPressed: () => Navigator.of(dialog).pop(false), child: Text(_strings.renameCancel)),
          TextButton(onPressed: () => Navigator.of(dialog).pop(true), child: Text(_strings.renameSave)),
        ],
      ),
    );
    if (saved == true) await _container.read(inboxCoordinatorProvider).rename(entry.id, title.text, artist.text);
    title.dispose();
    artist.dispose();
  }
}
