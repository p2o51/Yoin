/// The Inbox's app-wide work (Android data/inbox/InboxCoordinator.kt):
/// adding (and then finding the new entry in every account, in the
/// background, so the row's per-account lines fill in on their own),
/// searching an account again on a tap, searching accounts an entry has no
/// answer from yet (one added since), and 加入资料库. Lives as long as the
/// app: a search or a library write started from a row outlives the page.
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import 'inbox_matcher.dart';
import 'inbox_models.dart';
import 'inbox_repository.dart';

/// One account's search for one entry, while it runs.
typedef InboxSearchKey = ({String entryId, String profileId});

/// Puts a found entry into one account's library; throws when it didn't land.
typedef InboxLibraryWriter = Future<void> Function(String profileId, InboxKind kind, MediaId id);

class InboxCoordinator {
  InboxCoordinator({
    required this.repository,
    required InboxAccounts accounts,
    required InboxLibraryWriter writer,
    InboxMatcher matcher = const InboxMatcher(),
  }) : _accounts = accounts,
       _writer = writer,
       _matcher = matcher;

  final InboxRepository repository;
  final InboxAccounts _accounts;
  final InboxLibraryWriter _writer;
  final InboxMatcher _matcher;

  /// The (entry, account) searches running now: those rows read "正在搜索…".
  final searching = ValueNotifier<Set<InboxSearchKey>>(const {});

  /// Entries whose library write is under way (already out of the list).
  final adding = ValueNotifier<Set<String>>(const {});

  /// Every search started, for tests and the app going away.
  final _running = <Future<void>>{};

  /// Waits for the searches running now (tests).
  @visibleForTesting
  Future<void> idle() async {
    while (_running.isNotEmpty) {
      await Future.wait(List.of(_running));
    }
  }

  void _track(Future<void> work) {
    _running.add(work);
    unawaited(work.whenComplete(() => _running.remove(work)));
  }

  Future<InboxAddResult> add(InboxDraft draft) async {
    final result = await repository.add(draft);
    matchMissing(result.entryId);
    return result;
  }

  Future<void> undo(InboxAddResult result) => repository.undo(result);

  /// Searches every account [entryId] has no answer from yet. Not for an entry
  /// that isn't looked for per account (a playlist, an artist, a link not read yet).
  void matchMissing(String entryId) => _track(() async {
    await repository.ready();
    if (repository.entry(entryId)?.matchable != true) return;
    final known = repository.matches(entryId).keys.toSet();
    for (final p in await _accounts.profiles()) {
      if (!known.contains(p.id)) _search(entryId, p.id);
    }
  }());

  /// Searches the accounts each listed entry has no answer from yet and isn't already being searched in.
  void matchAllMissing() => _track(() async {
    await repository.ready();
    final profiles = await _accounts.profiles();
    for (final item in repository.items) {
      if (!item.entry.matchable) continue;
      for (final p in profiles) {
        if (!item.matches.containsKey(p.id)) _search(item.entry.id, p.id);
      }
    }
  }());

  /// Searches [profileId] for [entryId] again (a tap on its "not found" line).
  void research(String entryId, String profileId) => _search(entryId, profileId, force: true);

  void _search(String entryId, String profileId, {bool force = false}) {
    final key = (entryId: entryId, profileId: profileId);
    if (searching.value.contains(key)) return;
    searching.value = {...searching.value, key};
    _track(() async {
      try {
        final entry = repository.entry(entryId);
        if (entry == null || !entry.matchable) return;
        if (!force && repository.matches(entryId).containsKey(profileId)) return;
        InboxFound? found;
        try {
          found = await _accounts.withSource(profileId, (source) => _matcher.find(entry, source));
        } catch (_) {
          // Unreachable for now: say not found, so a tap searches again.
          found = null;
        }
        final provider = (await _accounts.profiles()).where((p) => p.id == profileId).firstOrNull?.provider;
        if (provider == null) return;
        // An answer that landed meanwhile (a known match, a tap's search) stands.
        if (!force && repository.matches(entryId).containsKey(profileId)) return;
        await repository.saveMatch(entryId, profileId, found?.match ?? InboxMatch.notFound(provider));
        final artwork = found?.artworkUrl;
        if (artwork != null) await repository.fillArtwork(entryId, artwork);
      } finally {
        searching.value = {...searching.value}..remove(key);
      }
    }());
  }

  /// 加入资料库 in [profileId] (the account in use when null). In the account in
  /// use the entry leaves the list at once and comes back if the write fails;
  /// in another account it stays, that account's line reading 已在资料库.
  /// Throws when it didn't land.
  Future<void> addToLibrary(String entryId, {String? profileId}) async {
    final active = await _accounts.activeProfileId();
    final target = profileId ?? active;
    if (target == null) throw StateError('No music account selected');
    await repository.ready();
    final entry = repository.entry(entryId);
    if (entry == null) throw StateError('Not in the Inbox');
    final match = repository.matches(entryId)[target];
    if (match == null || !match.found) throw StateError('Not found in this account');
    final leaves = target == active;
    if (leaves) {
      await repository.markInLibrary(entryId);
      adding.value = {...adding.value, entryId};
    }
    try {
      await _writer(target, entry.kind, MediaId(match.provider, match.mediaId!));
    } catch (_) {
      if (leaves) await repository.restore(entryId);
      rethrow;
    } finally {
      adding.value = {...adding.value}..remove(entryId);
    }
    await repository.saveMatch(entryId, target, match.withInLibrary());
  }

  /// Takes [entryId] out of the list by hand; null when it wasn't listed.
  Future<InboxArchiveResult?> archive(String entryId) => repository.archive(entryId);

  Future<void> undoArchive(InboxArchiveResult result) async {
    await repository.undoArchive(result);
    if (!result.kept) matchMissing(result.entryId);
  }

  Future<void> unarchive(String entryId) async {
    await repository.unarchive(entryId);
    matchMissing(entryId);
  }

  /// 改名, then looked for again in every account under the new name.
  Future<bool> rename(String entryId, String title, String artist) async {
    final renamed = await repository.rename(entryId, title, artist);
    if (renamed) matchMissing(entryId);
    return renamed;
  }

  /// Forgets what removed accounts had matched.
  Future<void> pruneProfiles() async {
    final profiles = await _accounts.profiles();
    await repository.forgetProfilesExcept([for (final p in profiles) p.id]);
  }

  void dispose() {
    searching.dispose();
    adding.dispose();
  }
}
