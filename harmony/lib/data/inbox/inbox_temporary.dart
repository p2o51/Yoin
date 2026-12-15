/// Inbox phase 2, the "temporary source" (Android data/inbox/
/// InboxTemporarySource.kt, InboxOriginal.kt's InboxTemporaryTracks): an
/// entry's own audio (a friend's Navidrome share, an audio file shared in)
/// plays before it is kept anywhere, as temporary tracks of provider
/// [inboxTemporaryProvider]: in the queue beside any other song, on the lock
/// screen and 播控中心, but never in listening history, stats, recently played
/// or taste, never scrobbled, and never rated, hearted or noted until it is
/// kept in a library. Not an account: never a profile, no capabilities.
library;

import 'dart:io';

import '../model/model.dart';
import 'inbox_models.dart';
import 'inbox_repository.dart';

/// The provider token of temporary tracks (Android MediaId.PROVIDER_INBOX).
const inboxTemporaryProvider = 'inbox';

abstract final class InboxTemporaryTracks {
  /// Whether [track] plays an Inbox entry's own audio.
  static bool isTemporary(Track? track) => track?.id.provider == inboxTemporaryProvider;

  /// The Inbox entry a temporary track plays from; null for any other track.
  static String? entryIdOf(Track? track) {
    if (!isTemporary(track)) return null;
    final raw = track!.id.rawId;
    final colon = raw.lastIndexOf(':');
    return colon <= 0 ? null : raw.substring(0, colon);
  }

  static int? indexOf(Track track) {
    final raw = track.id.rawId;
    return int.tryParse(raw.substring(raw.lastIndexOf(':') + 1));
  }

  /// Whether [original] can play now: a share not known to be gone, a file still in the Inbox folder.
  static bool playable(InboxOriginal original) {
    if (original.tracks.isEmpty) return false;
    return switch (original.type) {
      InboxOriginalType.navidromeShare => !original.expired && original.share != null,
      InboxOriginalType.file => original.filePath != null && File(original.filePath!).existsSync(),
    };
  }

  /// [original]'s tracks as the player takes them, in order. A single song
  /// takes [entry]'s title and artist (a file renamed in the Inbox plays under
  /// its new name); a share of several keeps each track's own.
  static List<Track> of(InboxEntry entry, InboxOriginal original) {
    final single = original.tracks.length == 1;
    return [
      for (final (index, t) in original.tracks.indexed)
        if (original.streamOf(index) != null)
          Track(
            id: MediaId(inboxTemporaryProvider, '${entry.id}:$index'),
            title: single && entry.title.trim().isNotEmpty ? entry.title : t.title,
            artist: single && entry.artist.trim().isNotEmpty ? entry.artist : t.artist,
            album: t.album ?? entry.album,
            coverArt: switch (original.coverOf(index) ?? entry.artworkUrl) {
              final String url => CoverUrl(url),
              null => null,
            },
            durationSec: t.durationSec,
          ),
    ];
  }

  /// How [track] plays: a share's stream, or a file's `file://` address
  /// (opened in place, as a download is). Null when the entry or its audio is gone.
  static ({String uri, String? localUri})? streamOf(Track track, InboxRepository repository) {
    final entryId = entryIdOf(track);
    final index = indexOf(track);
    if (entryId == null || index == null) return null;
    final original = repository.original(entryId);
    final stream = original?.streamOf(index);
    if (original == null || stream == null) return null;
    return switch (original.type) {
      InboxOriginalType.navidromeShare => (uri: stream, localUri: null),
      InboxOriginalType.file => (uri: stream, localUri: stream),
    };
  }
}
