/// Clean search keywords and the ranking of Search results for a music link
/// (docs/open-in-yoin.md; Android OpenInMatcher): what a found link searches
/// for, and which result it pins as the best one so covers can't outrank the
/// original.
library;

import 'package:flutter/foundation.dart' show setEquals;

import '../model/model.dart';
import '../search/search_page.dart';
import '../transfer/track_matcher.dart';
import 'kotlin_text.dart';
import 'music_link.dart';
import 'music_link_metadata.dart';

/// [results] reordered for a link's search, with the All page's pinned best
/// result and the tiles kept in All (`song:`, `album:`, `artist:`, `playlist:` + provider:rawId).
final class OpenInSearchRanking {
  const OpenInSearchRanking(this.results, {this.pinnedBest, this.relevantKeys = const {}});

  final SearchResults results;
  final SearchPageBest? pinnedBest;
  final Set<String> relevantKeys;
}

abstract final class OpenInMatcher {
  static Track _sourceTrack(MusicLinkMetadata m) => Track(
    id: MediaId(_sourceProvider, 'link'),
    title: m.title,
    artist: m.artist,
    album: m.album,
    durationSec: m.durationSec,
  );

  static String? _clean(String? s) {
    if (s == null) return null;
    final t = ktTrim(s);
    return t.isEmpty ? null : t;
  }

  /// Readable keywords: a track's bare title and first artist, an album's
  /// title and artist, an artist's or playlist's bare title (a curator would
  /// only muddy the search).
  static String? searchKeyword(MusicLinkMetadata? metadata) {
    if (metadata == null) return null;
    final title = _clean(metadata.title);
    final artist = _clean(metadata.artist);
    return switch (metadata.kind) {
      MusicLinkKind.track => TrackMatcher.searchQuery(_sourceTrack(metadata)) ?? title,
      MusicLinkKind.album => _clean([?title, ?artist].join(' ')),
      MusicLinkKind.artist || MusicLinkKind.playlist || MusicLinkKind.shortLink => title,
    };
  }

  /// The title alone, the second search for a track whose "title artist"
  /// search only met covers (an artist named in another script on a localized storefront).
  static String? titleKeyword(MusicLinkMetadata? metadata) {
    if (metadata == null) return null;
    final title = _clean(metadata.title);
    if (title == null) return null;
    return metadata.kind == MusicLinkKind.track ? (TrackMatcher.titleQuery(_sourceTrack(metadata)) ?? title) : title;
  }

  /// The matching section of [results] ranked against [metadata] (ISRC,
  /// title, artist, length, version). [isrcOf]: a result track's ISRC where
  /// the service knows it (MusicSource.trackCodes).
  static OpenInSearchRanking rankResults(
    MusicLinkMetadata? metadata,
    SearchResults results, {
    String? Function(Track track)? isrcOf,
  }) {
    if (metadata == null) return OpenInSearchRanking(results);
    return switch (metadata.kind) {
      MusicLinkKind.track => _rankTracks(metadata, results, isrcOf),
      MusicLinkKind.album => _rankAlbums(metadata, results),
      MusicLinkKind.artist => _rankArtists(metadata, results),
      MusicLinkKind.playlist => _rankPlaylists(metadata, results),
      MusicLinkKind.shortLink => OpenInSearchRanking(results),
    };
  }

  static SearchResults _with(
    SearchResults r, {
    List<Track>? tracks,
    List<Album>? albums,
    List<Artist>? artists,
    List<Playlist>? playlists,
  }) => SearchResults(
    tracks: tracks ?? r.tracks,
    albums: albums ?? r.albums,
    artists: artists ?? r.artists,
    playlists: playlists ?? r.playlists,
  );

  static int _desc(bool a, bool b) => a == b ? 0 : (a ? -1 : 1);

  static OpenInSearchRanking _rankTracks(
    MusicLinkMetadata metadata,
    SearchResults results,
    String? Function(Track)? isrcOf,
  ) {
    if (results.tracks.isEmpty || !ktIsNotBlank(metadata.title)) return OpenInSearchRanking(results);
    final source = _sourceTrack(metadata);
    final sourceVersions = TrackMatcher.versionTags(metadata.title);
    final isrc = metadata.isrc == null ? null : _clean(metadata.isrc);
    final scored = [
      for (final (index, track) in results.tracks.indexed)
        () {
          final trackIsrc = isrcOf?.call(track);
          final isrcMatch = isrc != null && trackIsrc != null && isrc.toLowerCase() == trackIsrc.toLowerCase();
          final direct = TrackMatcher.score(source, track);
          final sameVersion = setEquals(sourceVersions, TrackMatcher.versionTags(track.title));
          final localized = direct == 0.0 ? _localizedTrackScore(metadata, track, sameVersion) : 0.0;
          final score = direct > localized ? direct : localized;
          return (
            track: track,
            index: index,
            isrcMatch: isrcMatch,
            directMatch: direct > 0.0,
            sameVersion: sameVersion,
            score: score,
          );
        }(),
    ];
    // Dart's sort isn't stable: the original index breaks the last tie, as Kotlin's stable sort keeps it.
    final ordered = [...scored]
      ..sort((a, b) {
        var c = _desc(a.isrcMatch, b.isrcMatch);
        if (c != 0) return c;
        c = _desc(a.score > 0, b.score > 0);
        if (c != 0) return c;
        c = _desc(a.directMatch, b.directMatch);
        if (c != 0) return c;
        c = _desc(a.score > 0 && a.sameVersion, b.score > 0 && b.sameVersion);
        if (c != 0) return c;
        c = b.score.compareTo(a.score);
        if (c != 0) return c;
        return a.index.compareTo(b.index);
      });
    final relevant = {
      for (final s in ordered)
        if (s.isrcMatch || s.score > 0) 'song:${s.track.id.provider}:${s.track.id.rawId}',
    };
    final top = ordered.firstOrNull;
    final pin = top != null && (top.isrcMatch || top.score >= TrackMatcher.ambiguousScore);
    return OpenInSearchRanking(
      _with(results, tracks: [for (final s in ordered) s.track]),
      pinnedBest: pin ? const SearchPageBest(SearchTileKind.song, 0) : null,
      relevantKeys: relevant,
    );
  }

  /// A track whose artist is written in another script than the link's ("The
  /// Weeknd" against "ザ・ウィークエンド"): the same title and version, a close length.
  static double _localizedTrackScore(MusicLinkMetadata metadata, Track track, bool sameVersion) {
    if (!sameVersion) return 0;
    if (!_areArtistsCrossScript(metadata.artist, track.artist)) return 0;
    if (TrackMatcher.titleSimilarity(metadata.title, track.title) < _localizedTitleFloor) return 0;
    final src = metadata.durationSec;
    final cand = track.durationSec;
    if (src != null && cand != null) {
      if ((src - cand).abs() > _localizedDurationToleranceSec) return 0;
      return _localizedConfirmedScore;
    }
    return _localizedUnconfirmedScore;
  }

  static bool _areArtistsCrossScript(String? left, String? right) {
    final a = ktTrim(left ?? '');
    final b = ktTrim(right ?? '');
    if (a.isEmpty || b.isEmpty) return false;
    return _hasNonLatinLetter(a) != _hasNonLatinLetter(b);
  }

  static final _letter = RegExp(r'\p{L}', unicode: true);

  /// Kotlin `any { it.isLetter() && it.code > 0x024F }`, per UTF-16 unit.
  static bool _hasNonLatinLetter(String s) {
    for (var i = 0; i < s.length; i++) {
      final c = s.codeUnitAt(i);
      if (c > _maxLatinCodePoint && _letter.hasMatch(s[i])) return true;
    }
    return false;
  }

  static OpenInSearchRanking _rankAlbums(MusicLinkMetadata metadata, SearchResults results) {
    final title = metadata.title;
    if (!ktIsNotBlank(title) || results.albums.isEmpty) return OpenInSearchRanking(results);
    final sourceVersions = TrackMatcher.versionTags(title);
    final scored = [
      for (final (index, album) in results.albums.indexed)
        () {
          final t = TrackMatcher.titleSimilarity(title, album.name);
          final a = ktIsNotBlank(metadata.artist) ? TrackMatcher.artistSimilarity(metadata.artist, album.artist) : 0.5;
          final sameVersion = setEquals(sourceVersions, TrackMatcher.versionTags(album.name));
          final crossScript =
              a < _artistFloor &&
              sameVersion &&
              t >= _localizedTitleFloor &&
              _areArtistsCrossScript(metadata.artist, album.artist);
          final direct = t >= _albumTitleFloor && a >= _artistFloor;
          final score = direct ? t * 0.65 + a * 0.35 : (crossScript ? t * 0.65 + 0.20 : 0.0);
          return (item: album, index: index, matched: direct || crossScript, sameVersion: sameVersion, t: t, score: score);
        }(),
    ];
    final ordered = [...scored]
      ..sort((x, y) {
        var c = _desc(x.matched, y.matched);
        if (c != 0) return c;
        c = _desc(x.matched && x.sameVersion, y.matched && y.sameVersion);
        if (c != 0) return c;
        c = y.score.compareTo(x.score);
        if (c != 0) return c;
        return x.index.compareTo(y.index);
      });
    final top = ordered.firstOrNull;
    final pin = top != null && top.matched && top.t >= _pinTitleFloor;
    return OpenInSearchRanking(
      _with(results, albums: [for (final s in ordered) s.item]),
      pinnedBest: pin ? const SearchPageBest(SearchTileKind.album, 0) : null,
      relevantKeys: {
        for (final s in ordered)
          if (s.matched) 'album:${s.item.id.provider}:${s.item.id.rawId}',
      },
    );
  }

  static OpenInSearchRanking _rankArtists(MusicLinkMetadata metadata, SearchResults results) {
    final name = metadata.title;
    if (!ktIsNotBlank(name) || results.artists.isEmpty) return OpenInSearchRanking(results);
    final scored = [
      for (final (index, artist) in results.artists.indexed)
        () {
          final s = TrackMatcher.artistSimilarity(name, artist.name);
          return (item: artist, index: index, score: s >= _artistMatchFloor ? s : 0.0);
        }(),
    ];
    final ordered = [...scored]
      ..sort((x, y) {
        final c = y.score.compareTo(x.score);
        return c != 0 ? c : x.index.compareTo(y.index);
      });
    final top = ordered.firstOrNull;
    final pin = top != null && top.score >= _pinNameFloor;
    return OpenInSearchRanking(
      _with(results, artists: [for (final s in ordered) s.item]),
      pinnedBest: pin ? const SearchPageBest(SearchTileKind.artist, 0) : null,
      relevantKeys: {
        for (final s in ordered)
          if (s.score > 0) 'artist:${s.item.id.provider}:${s.item.id.rawId}',
      },
    );
  }

  static OpenInSearchRanking _rankPlaylists(MusicLinkMetadata metadata, SearchResults results) {
    final name = metadata.title;
    if (!ktIsNotBlank(name) || results.playlists.isEmpty) return OpenInSearchRanking(results);
    final scored = [
      for (final (index, playlist) in results.playlists.indexed)
        () {
          final t = TrackMatcher.titleSimilarity(name, playlist.name);
          final o = ktIsNotBlank(metadata.artist)
              ? TrackMatcher.artistSimilarity(metadata.artist, playlist.owner)
              : 0.5;
          final matched = t >= _artistMatchFloor;
          return (item: playlist, index: index, matched: matched, score: matched ? t * 0.75 + o * 0.25 : 0.0);
        }(),
    ];
    final ordered = [...scored]
      ..sort((x, y) {
        var c = _desc(x.matched, y.matched);
        if (c != 0) return c;
        c = y.score.compareTo(x.score);
        return c != 0 ? c : x.index.compareTo(y.index);
      });
    final top = ordered.firstOrNull;
    final pin = top != null && top.matched && top.score >= _pinNameFloor;
    return OpenInSearchRanking(
      _with(results, playlists: [for (final s in ordered) s.item]),
      pinnedBest: pin ? const SearchPageBest(SearchTileKind.playlist, 0) : null,
      relevantKeys: {
        for (final s in ordered)
          if (s.matched) 'playlist:${s.item.id.provider}:${s.item.id.rawId}',
      },
    );
  }

  /// Keywords from the link's own URL slug when nothing could be read about it
  /// (Apple Music, TIDAL, Qobuz, Amazon Music).
  static String? offlineKeywordFromLink(MusicLink link) {
    final segments = _pathSegments(link.url);
    String? rawSlug;
    switch (link.service) {
      case MusicLinkService.appleMusic:
        final kindIndex = segments.indexWhere((s) => _appleKindSegments.contains(s.toLowerCase()));
        final rest = kindIndex >= 0 ? segments.sublist(kindIndex + 1) : const <String>[];
        if (rest.length >= 2 && rest[rest.length - 2] != '_') rawSlug = rest[rest.length - 2];
      case MusicLinkService.tidal:
        final cleaned = [...segments];
        if (ktEqualsIgnoreCase(cleaned.firstOrNull, 'browse')) cleaned.removeAt(0);
        if (ktEqualsIgnoreCase(cleaned.lastOrNull, 'u') && cleaned.length >= 3) cleaned.removeLast();
        if (cleaned.length == 3 && _tidalKindSegments.contains(cleaned[0].toLowerCase()) && cleaned[2] == link.id) {
          rawSlug = cleaned[1];
        }
      case MusicLinkService.qobuz:
        final cleaned = [...segments];
        if (cleaned.isNotEmpty && _localeSegment.hasMatch(cleaned.first)) cleaned.removeAt(0);
        if (cleaned.length == 3 &&
            _qobuzKindSegments.contains(cleaned[0].toLowerCase()) &&
            ktEqualsIgnoreCase(cleaned[2], link.id)) {
          rawSlug = cleaned[1];
        }
      case MusicLinkService.amazonMusic:
        if (segments.length >= 3 &&
            _amazonKindSegments.contains(segments[0].toLowerCase()) &&
            ktEqualsIgnoreCase(segments[1], link.id)) {
          rawSlug = segments[2];
        }
      default:
        rawSlug = null;
    }
    if (rawSlug == null) return null;
    String decoded;
    try {
      // URLDecoder.decode: '+' is a space too.
      decoded = Uri.decodeQueryComponent(rawSlug);
    } on ArgumentError {
      decoded = rawSlug;
    } on FormatException {
      decoded = rawSlug;
    }
    final out = ktTrim(decoded.replaceAll('-', ' '));
    return out.isEmpty ? null : out;
  }

  static List<String> _pathSegments(String url) {
    final withoutQuery = ktSubstringBefore(ktSubstringBefore(url, '?'), '#');
    final afterScheme = ktSubstringAfter(withoutQuery, '://');
    final slash = afterScheme.indexOf('/');
    if (slash < 0) return const [];
    return afterScheme.substring(slash + 1).split('/').where((s) => s.isNotEmpty).toList();
  }

  static const _sourceProvider = 'openin';
  static const _albumTitleFloor = 0.6;
  static const _artistFloor = 0.5;
  static const _artistMatchFloor = 0.7;
  static const _pinTitleFloor = 0.75;
  static const _pinNameFloor = 0.8;
  static const _localizedTitleFloor = 0.90;
  static const _localizedDurationToleranceSec = 5;
  static const _localizedConfirmedScore = 0.85;
  static const _localizedUnconfirmedScore = 0.72;
  static const _maxLatinCodePoint = 0x024F;
  static final _localeSegment = RegExp(r'^[a-z]{2}-[a-z]{2}$', caseSensitive: false);
  static const _appleKindSegments = {'song', 'album', 'playlist', 'artist'};
  static const _tidalKindSegments = {'track', 'song', 'album', 'playlist', 'artist'};
  static const _qobuzKindSegments = {'track', 'album', 'playlist', 'interpreter', 'artist'};
  static const _amazonKindSegments = {'tracks', 'albums', 'artists', 'playlists', 'user-playlists'};
}
