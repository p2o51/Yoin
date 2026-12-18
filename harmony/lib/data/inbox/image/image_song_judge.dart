/// What a name read off an Inbox picture comes to in the listener's accounts
/// (YOI-97): Android's verdicts and search order, a port of `:shared`
/// com.gpo.yoin.shared.inbox.image.ImageSongJudge.kt over the Dart
/// [TrackMatcher] (a port of the same matcher).
library;

import 'package:flutter/foundation.dart';

import '../../transfer/track_matcher.dart';
import 'song_candidates.dart';

/// A name's verdict: [found] (one confident match: a sticker on the wall),
/// [review] (a likely song, not sure enough: the same title by someone the
/// picture doesn't name, say) and [notFound]. [code] is how it is stored.
enum ImageVerdict {
  found('found'),
  review('review'),
  notFound('not_found');

  const ImageVerdict(this.code);
  final String code;

  static ImageVerdict? of(String? code) => values.where((v) => v.code == code).firstOrNull;
}

/// The title and artist comparisons a verdict is made with.
abstract interface class ImageSongMatching {
  double titleSimilarity(String? a, String? b);

  double artistSimilarity(String? a, String? b);

  List<String> splitArtists(String artist);
}

/// The app's [TrackMatcher] comparisons.
final class TrackMatcherImageMatching implements ImageSongMatching {
  const TrackMatcherImageMatching();

  @override
  double titleSimilarity(String? a, String? b) => TrackMatcher.titleSimilarity(a, b);

  @override
  double artistSimilarity(String? a, String? b) => TrackMatcher.artistSimilarity(a, b);

  @override
  List<String> splitArtists(String artist) => TrackMatcher.splitArtists(artist);
}

/// A candidate judged in one account: its [verdict], the [hit] it is (none
/// when not found), and the [title] and [artist] the search that found it was
/// made with (a swapped "A - B" the other way round).
@immutable
final class JudgedSong<T> {
  const JudgedSong(this.verdict, this.hit, this.title, this.artist);

  final ImageVerdict verdict;
  final T? hit;
  final String title;
  final String? artist;
}

/// Looks the candidates up in the listener's accounts, the one in use first,
/// with each service's own search, and judges each hit:
///
/// - [ImageVerdict.found]: the title matches and so does the artist, either
///   the one the text gives or one the picture names anywhere.
/// - [ImageVerdict.review]: the title matches but nothing in the picture says
///   who sings it (a same-title cover is likely), or the title only nearly matches.
/// - [ImageVerdict.notFound]: nothing near.
class ImageSongJudge {
  const ImageSongJudge([this._matching = const TrackMatcherImageMatching()]);

  final ImageSongMatching _matching;

  /// How many of a search's songs are weighed.
  static const searchDepth = 8;

  static const _titleSure = 0.9;
  static const _titleNear = 0.75;
  static const _artistSure = 0.6;

  /// Each candidate's best answer across [accounts] (in order): the first
  /// found stops the search, a review beats a not found. [judgeIn] judges one
  /// candidate in one account (null, or a throw: that account couldn't be
  /// asked). Null for a candidate no account answered; null for the whole list
  /// when no account answered at all (the check is left for later).
  Future<List<(A, JudgedSong<T>)?>?> find<A, T>(
    List<SongCandidate> candidates,
    List<A> accounts,
    Future<JudgedSong<T>?> Function(A account, SongCandidate candidate) judgeIn,
  ) async {
    if (accounts.isEmpty) return null;
    var answered = false;
    final songs = <(A, JudgedSong<T>)?>[];
    for (final candidate in candidates) {
      (A, JudgedSong<T>)? best;
      for (final account in accounts) {
        JudgedSong<T>? judged;
        try {
          judged = await judgeIn(account, candidate);
        } catch (_) {
          judged = null;
        }
        if (judged == null) continue;
        answered = true;
        if (judged.verdict == ImageVerdict.found) {
          best = (account, judged);
          break;
        }
        final sofar = best?.$2.verdict;
        if (sofar == null || (sofar == ImageVerdict.notFound && judged.verdict == ImageVerdict.review)) {
          best = (account, judged);
        }
      }
      songs.add(best);
    }
    return answered ? songs : null;
  }

  /// [candidate] in one account: a search for title and artist (the other way
  /// round too when the text doesn't say which is which), else for the title
  /// alone; the first found of the first [searchDepth] songs, else the first
  /// review. [readText] is the picture's whole text.
  Future<JudgedSong<T>> judge<T>({
    required SongCandidate candidate,
    required String readText,
    required Future<List<T>> Function(String query) search,
    required String? Function(T) titleOf,
    required String? Function(T) artistOf,
  }) async {
    final orders = <(String, String?)>[
      (candidate.title, candidate.artist),
      if (candidate.swappable && candidate.artist != null) (candidate.artist!, candidate.title),
    ];
    JudgedSong<T>? review;
    for (final (title, artist) in orders) {
      final query = [title, ?artist].join(' ');
      var hits = (await search(query)).take(searchDepth).toList();
      if (hits.isEmpty && artist != null) hits = (await search(title)).take(searchDepth).toList();
      for (final hit in hits) {
        switch (verdict(title, artist, readText, titleOf(hit), artistOf(hit))) {
          case ImageVerdict.found:
            return JudgedSong(ImageVerdict.found, hit, title, artist);
          case ImageVerdict.review:
            review ??= JudgedSong(ImageVerdict.review, hit, title, artist);
          case ImageVerdict.notFound:
            break;
        }
      }
    }
    return review ?? JudgedSong<T>(ImageVerdict.notFound, null, candidate.title, candidate.artist);
  }

  /// The verdict on a song ([trackTitle] by [trackArtist]) for a candidate [title] by [artist] read off a picture.
  ImageVerdict verdict(String title, String? artist, String readText, String? trackTitle, String? trackArtist) {
    final titleScore = _matching.titleSimilarity(title, trackTitle);
    if (titleScore < _titleNear) return ImageVerdict.notFound;
    final artistSaid = artist != null && _matching.artistSimilarity(artist, trackArtist) >= _artistSure;
    final artistInPicture = artistNamedIn(readText, trackArtist);
    return titleScore >= _titleSure && (artistSaid || artistInPicture) ? ImageVerdict.found : ImageVerdict.review;
  }

  /// Whether one of [artist]'s names (a "A & B" line split) is written in [text], however it was cased.
  bool artistNamedIn(String text, String? artist) {
    if (artist == null || artist.trim().isEmpty) return false;
    final haystack = ImageNoise.fold(text).replaceAll(' ', '');
    return _matching
        .splitArtists(artist)
        .map((a) => ImageNoise.fold(a).replaceAll(' ', ''))
        .any((a) => a.length >= 2 && haystack.contains(a));
  }
}
