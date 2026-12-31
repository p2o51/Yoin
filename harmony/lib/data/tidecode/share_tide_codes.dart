/// Where a share card's tide code comes from (Android data/tidecode/ShareTideCodes.kt, YOI-246;
/// docs/tidecode-prototype.md).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../applemusic/apple_music_api.dart';
import '../applemusic/apple_music_mappers.dart';
import '../model/model.dart';
import '../share/share_card_models.dart';
import '../transfer/track_matcher.dart';
import 'tide_code_content.dart';
import 'tide_song_matcher.dart';

abstract interface class ShareCodeSource {
  /// [song]'s code when no look-up is needed.
  int? known(ShareSong song);

  /// [song]'s code, looked up at most once; null for none.
  Future<int?> codeFor(ShareSong song);
}

/// The song as its service has it, with the ISRC when the service says it.
typedef TideTrack = ({Track track, String? isrc});

/// The tide code a share card prints for its song: Apple Music's own songs carry their number; any other is looked for
/// in the public catalogue by its ISRC, then by title and artist, and nothing else about it is sent. Null for a song not
/// surely found ([TideSongMatcher]), offline, refused or too slow: the card has no code then.
final class ShareTideCodes implements ShareCodeSource {
  ShareTideCodes({
    required this.catalog,
    required this.storefront,
    required this.enabled,
    this.track,
    this.timeout = const Duration(seconds: 8),
  });

  /// The public catalogue: a reader without a listener's token.
  final AppleMusicApi catalog;

  /// The device's region, as a storefront.
  final String Function() storefront;

  /// Settings › Smart assist › Magic links › Apple Music: off, nothing is looked up.
  final FutureOr<bool> Function() enabled;

  /// Null when the song can't be had.
  final Future<TideTrack?> Function(MediaId id)? track;
  final Duration timeout;

  /// No code is 0 ([TideCodeContent]).
  static const _none = 0;

  /// An ISRC reads the same in every store: the listener's own and one more.
  static const _isrcStores = 2;
  static final _isrc = RegExp(r'^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$');

  /// The song as [TrackMatcher] is asked about it: only its names count there.
  static final _asked = MediaId('any', 'any');

  /// The answers so far, "none" too ([_none]), while the app runs. A look-up that didn't go through isn't one.
  final _answers = <String, int>{};

  @override
  int? known(ShareSong song) {
    final own = _ownNumber(MediaId.tryParse(song.songId));
    if (own != null) return own;
    final answer = _answers[song.songId];
    return answer == _none ? null : answer;
  }

  @override
  Future<int?> codeFor(ShareSong song) async {
    final here = known(song);
    if (here != null) return here;
    if (song.songId.trim().isEmpty || _answers[song.songId] == _none) return null;
    final int? answer;
    try {
      answer = await _find(song).timeout(timeout);
    } catch (e) {
      debugPrint('tide code: not looked up (${e.runtimeType})');
      return null;
    }
    if (answer == null) return null;
    _answers[song.songId] = answer;
    return answer == _none ? null : answer;
  }

  /// The code, [_none] when the catalogue has no such song, null when nothing could be asked.
  Future<int?> _find(ShareSong song) async {
    final id = MediaId.tryParse(song.songId);
    final read = id == null ? null : await _read(id);
    final known = read?.track;
    final own = _ownNumber(known?.id);
    if (own != null) return own;
    if (!await enabled()) return null;
    final seconds = song.durationMs ~/ 1000;
    final length = known?.durationSec ?? 0;
    final wanted = TideSong(
      title: _named(known?.title) ?? song.title,
      artist: _named(known?.artist) ?? song.artist,
      album: _named(known?.album) ?? _named(song.albumName),
      durationSec: length > 0 ? length : (seconds > 0 ? seconds : null),
      isrc: read?.isrc?.trim().toUpperCase(),
      explicit: switch (known?.contentRating) {
        null => null,
        final rating => rating == ContentRating.explicit,
      },
    );
    if (!TideSongMatcher.askable(wanted)) return null;
    final stores = TideSongMatcher.stores(wanted, storefront());
    final isrc = wanted.isrc;
    if (isrc != null && _isrc.hasMatch(isrc)) {
      final byIsrc = await _number(
        wanted,
        stores.take(_isrcStores),
        (store) async => resources(
          await catalog.resourcePage(['v1', 'catalog', store, 'songs'], personal: false, query: {'filter[isrc]': isrc}),
        ),
      );
      if (byIsrc != null) return byIsrc;
    }
    final term = TrackMatcher.searchQuery(Track(id: _asked, title: wanted.title, artist: wanted.artist));
    if (term == null) return null;
    return await _number(wanted, stores, (store) async {
          final page = await catalog.resourcePage(
            ['v1', 'catalog', store, 'search'],
            personal: false,
            query: {'term': term, 'types': 'songs', 'limit': '25'},
          );
          return resources(obj(obj(page['results'])?['songs']) ?? const {});
        }) ??
        _none;
  }

  /// The first of [stores] whose [songs] have [wanted]. Throws at the first that can't be reached.
  Future<int?> _number(
    TideSong wanted,
    Iterable<String> stores,
    Future<List<AppleMusicJson>> Function(String store) songs,
  ) async {
    for (final store in stores) {
      final found = await orNullWithoutStore(() => songs(store)) ?? const [];
      final chosen = TideSongMatcher.choose(wanted, [for (final song in found) ?_candidate(song)]);
      final code = chosen == null ? null : _code(chosen.number);
      if (code != null) return code;
    }
    return null;
  }

  Future<TideTrack?> _read(MediaId id) async {
    try {
      return await track?.call(id);
    } catch (_) {
      return null;
    }
  }

  static String? _named(String? text) => text == null || text.trim().isEmpty ? null : text;

  static int? _ownNumber(MediaId? id) =>
      id == null || id.provider != MediaId.providerAppleMusic ? null : _code(id.rawId);

  static int? _code(String number) => TideCodeContent.of(TideCodeKind.song, number)?.id;

  static TideCandidate? _candidate(AppleMusicJson resource) {
    final song = songFrom(resource);
    final number = song?.facts.catalogId;
    final title = song?.track.title;
    if (song == null || number == null || title == null || song.facts.catalogUnavailable) return null;
    return TideCandidate(
      number: number,
      title: title,
      artist: song.track.artist,
      album: song.track.album,
      durationSec: song.track.durationSec,
      isrc: song.facts.isrc,
      released: text(obj(resource['attributes']), 'releaseDate'),
      explicit: song.track.contentRating == ContentRating.explicit,
    );
  }
}

/// [read], or null where Apple has no such store (400) or item (404). Being offline or refused still throws.
Future<T?> orNullWithoutStore<T>(Future<T> Function() read) async {
  try {
    return await read();
  } on AppleMusicApiException catch (e) {
    if (e.failure != AppleMusicFailure.http || (e.status != 400 && e.status != 404)) rethrow;
    return null;
  }
}
