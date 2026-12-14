/// Continue playing's resume point on HarmonyOS (Android widget/WidgetResume.kt):
/// where the listener stopped — the album / playlist it played from, the song,
/// its place in the queue and how far in — so the card's Play carries on there
/// even after the process (and with it the native queue) is gone. Written by
/// [PlayCardPublisher] on the moments the card redraws anyway (play / pause, a
/// song change), never per progress tick; one point per account.
library;

import 'dart:convert';

import '../data/model/model.dart';
import '../data/release/release_marks.dart';
import '../platform/storage/stores.dart';
import '../playback/now_playing_state.dart';
import '../playback/playback_context.dart';

/// Under this much from a song's end, there is nothing left to hear: resume at the next one (Android END_GUARD_MS).
const widgetResumeEndGuardMs = 5000;

/// An Apple Music album's name without " - Single" / " - EP" (Android
/// `albumDisplayName`, the shared YoinReleaseMarks rule); other services' names as they are.
String cardAlbumName(String name, String provider) => provider == MediaId.providerAppleMusic
    ? ReleaseMarks.nameWithoutKindSuffix(name, ReleaseMarks.appleMusicReleaseType(name))
    : name;

/// Where the listener stopped (Android WidgetResumePoint).
final class WidgetResumePoint {
  const WidgetResumePoint({
    required this.provider,
    this.context = '',
    this.contextId = '',
    this.contextName = '',
    this.contextBy = '',
    this.contextCover,
    required this.trackId,
    this.trackTitle = '',
    this.artistName = '',
    this.albumName = '',
    this.albumId = '',
    this.trackCover,
    this.trackIndex = 0,
    this.positionMs = 0,
    this.durationMs = 0,
    this.savedAtMs = 0,
  });

  final String provider;

  /// `album`, `playlist`, `artist`, `favorites`, or '' (no context).
  final String context;

  /// The album / playlist / artist MediaId string; '' for none.
  final String contextId;
  final String contextName;

  /// The album's artist / the playlist's owner.
  final String contextBy;

  /// Covers as [CoverRef] storage keys (never a resolved URL: a Subsonic URL carries the sign-in).
  final String? contextCover;

  /// The song's MediaId string.
  final String trackId;
  final String trackTitle;
  final String artistName;
  final String albumName;

  /// The song's own album (MediaId string); '' when unknown.
  final String albumId;
  final String? trackCover;

  /// The song's place in the queue it played from: a hint when its id is no longer there.
  final int trackIndex;
  final int positionMs;
  final int durationMs;
  final int savedAtMs;

  /// What the card plays to carry on: the album / playlist it played from;
  /// otherwise (an artist, starred songs, no context) the song's own album.
  ({String entity, String id, String name, String by, String? cover})? get target {
    if ((context == 'album' || context == 'playlist') && contextId.isNotEmpty) {
      return (entity: context, id: contextId, name: contextName, by: contextBy, cover: contextCover);
    }
    if (albumId.isEmpty) return null;
    return (entity: 'album', id: albumId, name: albumName, by: artistName, cover: trackCover);
  }

  /// The idle card's 从「…」继续播放 name (Android displayTitle): the album or playlist, else the song's album.
  String get displayTitle {
    final t = target;
    final name = t == null || t.name.isEmpty ? albumName : t.name;
    if (name.isEmpty) return trackTitle;
    return t?.entity == 'playlist' ? name : cardAlbumName(name, provider);
  }

  Map<String, Object?> toJson() => {
        'provider': provider,
        'context': context,
        'contextId': contextId,
        'contextName': contextName,
        'contextBy': contextBy,
        'contextCover': contextCover,
        'trackId': trackId,
        'trackTitle': trackTitle,
        'artistName': artistName,
        'albumName': albumName,
        'albumId': albumId,
        'trackCover': trackCover,
        'trackIndex': trackIndex,
        'positionMs': positionMs,
        'durationMs': durationMs,
        'savedAtMs': savedAtMs,
      };

  static WidgetResumePoint? fromJson(Object? json) {
    if (json is! Map) return null;
    String s(String k) => json[k] is String ? json[k] as String : '';
    String? n(String k) => json[k] is String && (json[k] as String).isNotEmpty ? json[k] as String : null;
    int i(String k) => json[k] is num ? (json[k] as num).toInt() : 0;
    final provider = s('provider');
    final trackId = s('trackId');
    if (provider.isEmpty || trackId.isEmpty) return null;
    return WidgetResumePoint(
      provider: provider,
      context: s('context'),
      contextId: s('contextId'),
      contextName: s('contextName'),
      contextBy: s('contextBy'),
      contextCover: n('contextCover'),
      trackId: trackId,
      trackTitle: s('trackTitle'),
      artistName: s('artistName'),
      albumName: s('albumName'),
      albumId: s('albumId'),
      trackCover: n('trackCover'),
      trackIndex: i('trackIndex'),
      positionMs: i('positionMs'),
      durationMs: i('durationMs'),
      savedAtMs: i('savedAtMs'),
    );
  }

  /// The point for what [s] holds (its song, place, position at [nowMs] and
  /// where it plays from); null when nothing is loaded.
  static WidgetResumePoint? of(NowPlayingState s, int nowMs) {
    final track = s.current;
    if (track == null) return null;
    final (context, id, name, by, cover) = switch (s.context) {
      AlbumPlaybackContext(:final albumId, :final name, :final artist, :final cover) =>
        ('album', albumId.toString(), name, artist ?? '', cover),
      PlaylistPlaybackContext(:final playlistId, :final name, :final owner, :final cover) =>
        ('playlist', playlistId.toString(), name, owner ?? '', cover),
      ArtistPlaybackContext(:final artistId, :final name, :final cover) => ('artist', artistId.toString(), name, '', cover),
      FavoritesPlaybackContext() => ('favorites', '', '', '', null),
      NoPlaybackContext() => ('', '', '', '', null),
    };
    return WidgetResumePoint(
      provider: track.id.provider,
      context: context,
      contextId: id,
      contextName: name,
      contextBy: by,
      contextCover: cover?.storageKey,
      trackId: track.id.toString(),
      trackTitle: track.title ?? '',
      artistName: track.artist ?? '',
      albumName: track.album ?? '',
      albumId: track.albumId?.toString() ?? '',
      trackCover: track.coverArt?.storageKey,
      trackIndex: s.index < 0 ? 0 : s.index,
      positionMs: s.positionAt(nowMs),
      durationMs: s.effectiveDurationMs ?? 0,
      savedAtMs: nowMs,
    );
  }
}

/// Where a resume starts in the songs read back (Android WidgetResumeStart).
typedef WidgetResumeStart = ({int index, int positionMs});

/// The song and spot to resume [point] at in [tracks] (its album / playlist
/// read again; Android `widgetResumeStart`): the song by id (a playlist may
/// have moved it); a song that is gone resumes at its old place from the top,
/// clamped to the list. Stopped within [widgetResumeEndGuardMs] of its end it
/// resumes at the next song (nothing left to hear), or at the top of the last
/// one. Null when there is nothing to play.
WidgetResumeStart? widgetResumeStart(
  ({String trackId, int trackIndex, int positionMs, int durationMs}) point,
  List<Track> tracks,
) {
  if (tracks.isEmpty) return null;
  final byId = tracks.indexWhere((t) => t.id.toString() == point.trackId);
  if (byId < 0) return (index: point.trackIndex.clamp(0, tracks.length - 1), positionMs: 0);
  final seconds = tracks[byId].durationSec;
  final durationMs = seconds != null && seconds > 0 ? seconds * 1000 : point.durationMs;
  final nearEnd = widgetResumeNearEnd(positionMs: point.positionMs, durationMs: durationMs);
  if (nearEnd && byId < tracks.length - 1) return (index: byId + 1, positionMs: 0);
  if (nearEnd) return (index: byId, positionMs: 0);
  return (index: byId, positionMs: point.positionMs < 0 ? 0 : point.positionMs);
}

/// Whether [positionMs] is within [widgetResumeEndGuardMs] of the song's end (nothing left to hear).
bool widgetResumeNearEnd({required int positionMs, required int durationMs}) =>
    durationMs > 0 && positionMs >= durationMs - widgetResumeEndGuardMs;

/// [widgetResumeStart] for a stored point.
WidgetResumeStart? widgetResumeStartOf(WidgetResumePoint point, List<Track> tracks) => widgetResumeStart(
  (trackId: point.trackId, trackIndex: point.trackIndex, positionMs: point.positionMs, durationMs: point.durationMs),
  tracks,
);

/// One [WidgetResumePoint] per account in the app's key-value store.
final class WidgetResumeStore {
  const WidgetResumeStore(this._store);

  final KeyValueStore _store;

  static String keyFor(String account) => 'cards.resume.$account';

  Future<WidgetResumePoint?> read(String account) async {
    try {
      final raw = await _store.read(keyFor(account));
      return raw == null ? null : WidgetResumePoint.fromJson(jsonDecode(raw));
    } catch (_) {
      return null;
    }
  }

  Future<void> write(String account, WidgetResumePoint point) async {
    try {
      await _store.write(keyFor(account), jsonEncode(point.toJson()));
    } catch (_) {
      // The card falls back to the restored queue / newest play.
    }
  }
}
