// What each of the user's playlists holds, for Add to playlist's Saved in
// group and its Recent sort (YOI-49). Dart port of Android
// data/playlist/PlaylistMembershipIndex.kt, kept for the app's life so the
// sheet opens with its checks.
import '../model/model.dart';

/// A playlist's songs as Saved in needs them (Android PlaylistContents): the
/// raw ids of its songs and, where the service dates its entries, when the
/// newest went in. HarmonyOS's services date none, so [latestAddedAt] is only
/// ever set by [PlaylistMembershipIndex.recordWrite].
class PlaylistContents {
  const PlaylistContents(this.trackIds, {this.latestAddedAt, this.complete = true});

  final Set<String> trackIds;

  /// ISO-8601.
  final String? latestAddedAt;
  final bool complete;

  PlaylistContents copyWith({Set<String>? trackIds, String? latestAddedAt}) =>
      PlaylistContents(trackIds ?? this.trackIds, latestAddedAt: latestAddedAt ?? this.latestAddedAt, complete: complete);
}

/// A cached answer: [fresh] when it is for the playlist's current version.
class CachedPlaylistContents {
  const CachedPlaylistContents(this.contents, {required this.fresh});
  final PlaylistContents contents;
  final bool fresh;
}

/// No service says which playlists hold a song, so the sheet reads the
/// playlists: lazily (only when the sheet opens), bounded ([maxConcurrent] at
/// a time, at most [maxPlaylists] per open), and cached per account and
/// playlist under the playlist's version — Subsonic's `changed` time with its
/// song count, Apple Music's `lastModifiedDate` likewise. An entry whose
/// version still matches is trusted and not read again; one that doesn't is
/// shown while it is read again. A playlist with no version is read on every
/// open.
///
/// Writes made through the sheet are laid over the entry at once
/// ([recordWrite]); the playlist's new version is unknown until the next
/// read, so the next open reads it again.
class PlaylistMembershipIndex {
  PlaylistMembershipIndex({
    this.maxConcurrent = defaultMaxConcurrent,
    this.maxPlaylists = defaultMaxPlaylists,
    DateTime Function()? clock,
  }) : _clock = clock ?? DateTime.now;

  static const defaultMaxConcurrent = 4;
  static const defaultMaxPlaylists = 200;

  final int maxConcurrent;
  final int maxPlaylists;
  final DateTime Function() _clock;

  final Map<(String, MediaId), ({String? version, PlaylistContents contents})> _entries = {};

  /// The version a cached answer is kept under: the service's change time with the song count.
  static String? versionOf(Playlist playlist) {
    final at = playlist.updatedAt;
    if (at == null || at.trim().isEmpty) return null;
    return '$at#${playlist.songCount}';
  }

  CachedPlaylistContents? peek(String account, Playlist playlist) {
    final entry = _entries[(account, playlist.id)];
    if (entry == null) return null;
    final version = versionOf(playlist);
    return CachedPlaylistContents(entry.contents, fresh: version != null && entry.version == version);
  }

  /// The playlists among [playlists] whose answer has to be read again, in their order, at most [maxPlaylists].
  List<Playlist> stale(String account, List<Playlist> playlists) =>
      playlists.where((p) => peek(account, p)?.fresh != true).take(maxPlaylists).toList();

  /// Reads every stale playlist among [playlists] (in their order, so the rows
  /// on screen come first), [maxConcurrent] at a time, and reports each answer
  /// through [onAnswer] as it lands (null: unreadable). A failed read is
  /// reported as null and leaves the old entry in place.
  Future<void> refresh(
    String account,
    List<Playlist> playlists, {
    required Future<PlaylistContents?> Function(Playlist) read,
    required void Function(Playlist, PlaylistContents?) onAnswer,
  }) async {
    final due = stale(account, playlists);
    if (due.isEmpty) return;
    var next = 0;
    Future<void> worker() async {
      while (next < due.length) {
        final playlist = due[next++];
        PlaylistContents? answer;
        try {
          answer = await read(playlist);
        } catch (_) {
          answer = null;
        }
        if (answer != null) _entries[(account, playlist.id)] = (version: versionOf(playlist), contents: answer);
        onAnswer(playlist, answer);
      }
    }

    await Future.wait([for (var i = 0; i < maxConcurrent && i < due.length; i++) worker()]);
  }

  /// Lays a write over the cached entry: [added] raw song ids went in (now —
  /// the playlist moves to the top of Recent), [removed] came out. The entry
  /// loses its version, so the next open reads the playlist again but shows
  /// this meanwhile.
  void recordWrite(
    String account,
    MediaId playlistId, {
    Iterable<String> added = const [],
    Iterable<String> removed = const [],
  }) {
    final key = (account, playlistId);
    final old = _entries[key]?.contents ?? const PlaylistContents({}, complete: false);
    final ids = {...old.trackIds}
      ..removeAll(removed)
      ..addAll(added);
    final latest = added.isNotEmpty ? _clock().toUtc().toIso8601String() : old.latestAddedAt;
    _entries[key] = (
      version: null,
      contents: PlaylistContents(ids, latestAddedAt: latest, complete: old.complete),
    );
  }

  /// Forgets [playlistId] (a playlist the sheet made, then undone).
  void forget(String account, MediaId playlistId) => _entries.remove((account, playlistId));
}
