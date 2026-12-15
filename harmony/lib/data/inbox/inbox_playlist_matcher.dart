/// Background matching of a kept playlist's songs in each account (Android
/// data/inbox/InboxPlaylistMatcher.kt): one playlist and account at a time
/// (rate limits), up to [autoCap] songs per account when a playlist is kept or
/// an account has none matched yet; the rest on 继续匹配 ([continueMatching]).
/// Matching is the playlist restore's ([PlaylistTransfer.resolve]: ISRC where
/// there is one, then a title search scored by [TrackMatcher]). HarmonyOS has
/// no Live Update for it: the row's ring and the songs page follow [active].
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import '../transfer/playlist_transfer.dart';
import '../transfer/track_matcher.dart';
import 'inbox_matcher.dart';
import 'inbox_models.dart';
import 'inbox_repository.dart';

/// Live progress while one kept playlist is being matched against one account.
@immutable
final class InboxPlaylistMatchProgress {
  const InboxPlaylistMatchProgress({
    required this.entryId,
    required this.profileId,
    required this.done,
    required this.total,
  });

  final String entryId;
  final String profileId;
  final int done;
  final int total;
}

/// The provider of the placeholder ids songs of a kept playlist are matched under.
const inboxSharedProvider = 'inbox-shared';

extension InboxPlaylistTrackMatchTracks on InboxPlaylistTrackMatch {
  /// The account's song this names, when it plays.
  Track? toTrack() {
    if (!isPlayable) return null;
    final id = MediaId.tryParse(trackId);
    if (id == null) return null;
    return Track(
      id: id,
      title: title,
      artist: artist,
      album: album,
      albumId: MediaId.tryParse(albumId),
      coverArt: CoverRef.fromStorageKey(coverKey),
      durationSec: durationSec,
    );
  }
}

InboxPlaylistTrackMatch inboxTrackMatchOf(int position, Track track, String status) => InboxPlaylistTrackMatch(
  position: position,
  status: status,
  trackId: track.id.toString(),
  title: track.title,
  artist: track.artist,
  album: track.album,
  albumId: track.albumId?.toString(),
  coverKey: track.coverArt?.storageKey,
  durationSec: track.durationSec,
);

InboxPlaylistTrackMatch inboxTrackMatchFromResolution(int position, TrackResolution resolution) =>
    switch (resolution.decision) {
      MatchMatched(:final track) => inboxTrackMatchOf(position, track, InboxPlaylistTrackMatch.matched),
      MatchAmbiguous(:final candidates) when candidates.isNotEmpty => inboxTrackMatchOf(
        position,
        candidates.first,
        InboxPlaylistTrackMatch.uncertain,
      ),
      _ => InboxPlaylistTrackMatch(position: position, status: InboxPlaylistTrackMatch.notFound),
    };

class InboxPlaylistMatcher {
  InboxPlaylistMatcher({
    required InboxRepository repository,
    required InboxAccounts accounts,
    PlaylistTransfer transfer = const PlaylistTransfer(),
    int Function()? clock,
    this.autoCap = defaultAutoCap,
  }) : _repository = repository,
       _accounts = accounts,
       _transfer = transfer,
       _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch);

  final InboxRepository _repository;
  final InboxAccounts _accounts;
  final PlaylistTransfer _transfer;
  final int Function() _clock;
  final int autoCap;

  static const defaultAutoCap = 300;

  /// The playlist and account being matched now.
  final active = ValueNotifier<InboxPlaylistMatchProgress?>(null);

  /// Playlists waiting for (or in) a match.
  final pending = ValueNotifier<Set<String>>(const {});

  Future<void> _queue = Future.value();

  /// Waits for every match asked for so far (tests).
  @visibleForTesting
  Future<void> idle() => _queue;

  /// Matches [entryId] in every account (up to [autoCap] songs each).
  void enqueue(String entryId) => _enqueue(entryId, () => _runAuto(entryId));

  /// Matches the rest of [entryId]'s songs in [profileId].
  void continueMatching(String entryId, String profileId) => _enqueue(entryId, () => _runContinue(entryId, profileId));

  /// Every listed playlist with songs, in accounts that have none matched yet (the Inbox opening).
  Future<void> enqueueMissing() async {
    await _repository.ready();
    final profiles = await _accounts.profiles();
    for (final item in _repository.items) {
      final playlist = _repository.playlist(item.entry.id);
      if (playlist == null || playlist.tracks.isEmpty) continue;
      final target = playlist.tracks.length < autoCap ? playlist.tracks.length : autoCap;
      final missing = profiles.any((p) => (_repository.playlistMatch(item.entry.id, p.id)?.checkedCount ?? 0) < target);
      if (missing && !pending.value.contains(item.entry.id)) enqueue(item.entry.id);
    }
  }

  void _enqueue(String entryId, Future<void> Function() run) {
    pending.value = {...pending.value, entryId};
    _queue = _queue.then((_) async {
      try {
        await run();
      } catch (e) {
        debugPrint('inbox: playlist match failed (${e.runtimeType})');
      } finally {
        pending.value = {...pending.value}..remove(entryId);
      }
    });
  }

  Future<void> _runAuto(String entryId) async {
    await _repository.ready();
    final entry = _repository.entry(entryId);
    final playlist = _repository.playlist(entryId);
    if (entry == null || playlist == null || playlist.tracks.isEmpty) return;
    final upTo = playlist.tracks.length < autoCap ? playlist.tracks.length : autoCap;
    for (final profile in await _accounts.profiles()) {
      final existing = _repository.playlistMatch(entryId, profile.id);
      if (existing != null && existing.checkedCount >= upTo) continue;
      await _matchSlice(entry, playlist, profile.id, profile.provider, existing, upTo);
    }
  }

  Future<void> _runContinue(String entryId, String profileId) async {
    await _repository.ready();
    final entry = _repository.entry(entryId);
    final playlist = _repository.playlist(entryId);
    if (entry == null || playlist == null || playlist.tracks.isEmpty) return;
    final profile = (await _accounts.profiles()).where((p) => p.id == profileId).firstOrNull;
    if (profile == null) return;
    final existing = _repository.playlistMatch(entryId, profileId);
    if (existing != null && existing.checkedCount >= playlist.tracks.length) return;
    await _matchSlice(entry, playlist, profile.id, profile.provider, existing, playlist.tracks.length);
  }

  Future<void> _matchSlice(
    InboxEntry entry,
    InboxPlaylist playlist,
    String profileId,
    String provider,
    InboxPlaylistMatch? existing,
    int upTo,
  ) async {
    final total = playlist.tracks.length;
    final start = (existing?.checkedCount ?? 0).clamp(0, upTo);
    if (start >= upTo) return;
    final accumulated = <int, InboxPlaylistTrackMatch>{...?existing?.byPosition};
    final slice = [
      for (var i = start; i < upTo; i++)
        MatchableTrack(
          Track(
            id: MediaId(inboxSharedProvider, '${entry.id}:$i'),
            title: playlist.tracks[i].title,
            artist: playlist.tracks[i].artist,
            album: playlist.tracks[i].album,
            durationSec: playlist.tracks[i].durationSec,
          ),
        ),
    ];
    active.value = InboxPlaylistMatchProgress(entryId: entry.id, profileId: profileId, done: start, total: upTo);
    var done = start;
    try {
      final matched = await _accounts.withSource(profileId, (source) async {
        await _transfer.resolve(
          slice,
          source,
          onResolved: (resolution) {
            final pos = start + resolution.position;
            final current = accumulated[pos];
            // A manual pick or removal made while matching stands.
            if (current == null || (!current.isRemoved && current.status != InboxPlaylistTrackMatch.picked)) {
              accumulated[pos] = inboxTrackMatchFromResolution(pos, resolution);
            }
          },
          onProgress: (doneInSlice, _) {
            done = start + doneInSlice;
            active.value = InboxPlaylistMatchProgress(entryId: entry.id, profileId: profileId, done: done, total: upTo);
          },
        );
        return true;
      });
      if (matched != true) return;
      // Merge with any edits (replace / remove) written during the run.
      final latest = _repository.playlistMatch(entry.id, profileId)?.byPosition ?? const {};
      for (final MapEntry(:key, :value) in latest.entries) {
        if (value.isRemoved || value.status == InboxPlaylistTrackMatch.picked) accumulated[key] = value;
      }
      await _repository.savePlaylistMatch(
        InboxPlaylistMatch(
          entryId: entry.id,
          profileId: profileId,
          provider: provider,
          checkedCount: upTo,
          totalTracks: total,
          tracks: accumulated.values.toList()..sort((a, b) => a.position.compareTo(b.position)),
          completed: upTo >= total,
          updatedAt: _clock(),
        ),
      );
    } catch (_) {
      // Partial progress is kept when some songs were looked at before the failure.
      if (done > start) {
        await _repository.savePlaylistMatch(
          InboxPlaylistMatch(
            entryId: entry.id,
            profileId: profileId,
            provider: provider,
            checkedCount: done,
            totalTracks: total,
            tracks: accumulated.values.toList()..sort((a, b) => a.position.compareTo(b.position)),
            completed: false,
            updatedAt: _clock(),
          ),
        );
      }
    } finally {
      active.value = null;
    }
  }

  void dispose() {
    active.dispose();
    pending.dispose();
  }
}
