/// What a name read off an Inbox picture comes to in the listener's accounts
/// (YOI-97): Android's verdicts and search order, a port of `:shared`
/// com.gpo.yoin.shared.inbox.image.ImageSongJudge.kt over the Dart
/// [TrackMatcher] (a port of the same matcher).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../../transfer/track_matcher.dart';
import 'account_asking.dart';
import 'image_text.dart';
import 'ocr_confusables.dart';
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

/// A song an account answered with for a name, and how it was judged.
typedef JudgedIn<A, T> = (A account, JudgedSong<T> judged);

/// Looks the candidates up in the listener's accounts, the one in use first,
/// with each service's own search, and judges each hit:
///
/// - [ImageVerdict.found]: the title matches and so does the artist: the one
///   the name carries when it carries one (a playlist's row), else one the
///   picture names anywhere.
/// - [ImageVerdict.review]: the title matches but not who sings it (a
///   same-title cover is likely), or the title only nearly matches.
/// - [ImageVerdict.notFound]: nothing near.
class ImageSongJudge {
  const ImageSongJudge([this._matching = const TrackMatcherImageMatching()]);

  final ImageSongMatching _matching;

  /// How many of a search's songs are weighed.
  static const searchDepth = 8;

  /// How many of a title-only search's songs are weighed (one page of a service's answer; no more searches).
  static const titleSearchDepth = 25;

  /// How long one account gets to answer for one name before it counts as not reached.
  static const accountTimeout = Duration(seconds: 15);

  /// How many readings of a listener's words are searched for on their own.
  static const _maxReadings = 3;

  static const _titleSure = 0.9;
  static const _titleNear = 0.75;
  static const _artistSure = 0.6;

  /// Each candidate's best answer across [accounts] (in order): the first
  /// found stops the search, a review beats a not found. [judgeIn] judges one
  /// candidate in one account (null, a throw, or no answer in [timeout]: that
  /// account couldn't be asked; after a null or a timeout it isn't asked about
  /// the rest of the list either). They are asked through [asking]: a few at a
  /// time, from the top of the picture ([readText]: its lines), an account
  /// that wants a rest ([idOf]: who it is) asked again after it.
  ///
  /// Null for a candidate no account answered; null for the whole list when no
  /// account answered at all (the check is left for later). [onAnswer] is told
  /// each candidate's as it comes, and how long an account that would have
  /// been asked for it still rests (null: none does).
  Future<List<JudgedIn<A, T>?>?> find<A extends Object, T>(
    List<SongCandidate> candidates,
    List<A> accounts,
    Future<JudgedSong<T>?> Function(A account, SongCandidate candidate) judgeIn, {
    Duration timeout = accountTimeout,
    AccountAsking? asking,
    Object Function(A account)? idOf,
    String readText = '',
    void Function(SongCandidate candidate, JudgedIn<A, T>? best, Duration? rest)? onAnswer,
  }) async {
    if (accounts.isEmpty) return null;
    final through = asking ?? AccountAsking();
    // An account that couldn't be asked (offline, signed out, too slow) isn't waited on again for each name.
    final down = <Object>{};
    Future<JudgedIn<A, T>?> look(SongCandidate candidate) async {
      JudgedIn<A, T>? best;
      Duration? rest;
      for (final account in accounts) {
        final id = idOf?.call(account) ?? account;
        if (down.contains(id)) continue;
        final answer = await through.ask<JudgedSong<T>>(
          id,
          timeout,
          () async => down.contains(id) ? null : await judgeIn(account, candidate),
        );
        final JudgedSong<T> judged;
        switch (answer) {
          case AnswerGiven(:final value):
            judged = value;
          case AnswerSilent():
            down.add(id);
            continue;
          // A search that failed (offline fails fast; one odd name may fail alone): this name only.
          case AnswerFailed():
            continue;
          case AnswerResting(:final wait):
            if (rest == null || wait < rest) rest = wait;
            continue;
        }
        final sofar = best?.$2.verdict;
        if (sofar == null ||
            judged.verdict == ImageVerdict.found ||
            sofar == ImageVerdict.notFound && judged.verdict == ImageVerdict.review) {
          best = (account, judged);
        }
        if (judged.verdict == ImageVerdict.found) break;
      }
      onAnswer?.call(candidate, best, rest);
      return best;
    }

    final read = readText.split('\n');
    final songs = List<JudgedIn<A, T>?>.filled(candidates.length, null);
    final places = [for (final c in candidates) placeOf(c.title, c.lines, read)];
    final order = [for (var i = 0; i < candidates.length; i++) i]
      ..sort((a, b) => places[a] != places[b] ? places[a].compareTo(places[b]) : a.compareTo(b));
    // Each is in its account's queue before the next one starts.
    await Future.wait([for (final i in order) look(candidates[i]).then((best) => songs[i] = best)]);
    return songs.any((s) => s != null) ? songs : null;
  }

  /// [candidate] in one account: a search for title and artist (the other way
  /// round too when the text doesn't say which is which), and when that finds
  /// it for no one sure, for the title alone (a service that matches every word
  /// finds nothing for "微光 周杰伦"), then, with nothing near yet, for the
  /// artist alone (a misread title finds nothing however it is searched; the
  /// artist's songs hold it), and last, when the title has characters a reader
  /// mixes up ([OcrConfusables]), for the title as it likely was (to check at
  /// best). The first found of the first [searchDepth] songs
  /// ([titleSearchDepth] of a search for one side alone), else the first
  /// review. [readText] is the picture's whole text. [searchSongs] is the
  /// artist-alone search, asking the service for that many songs.
  Future<JudgedSong<T>> judge<T>({
    required SongCandidate candidate,
    required String readText,
    required Future<List<T>> Function(String query) search,
    required String? Function(T) titleOf,
    required String? Function(T) artistOf,
    Future<List<T>> Function(String query, int count)? searchSongs,
  }) async {
    final orders = <(String, String?)>[
      (candidate.title, candidate.artist),
      if (candidate.swappable && candidate.artist != null) (candidate.artist!, candidate.title),
    ];
    // One search per words: the other order's title is this order's artist.
    final searched = <String, List<T>>{};
    Future<List<T>> hits(String query, int depth) async =>
        (searched[query] ??= await search(query)).take(depth).toList();
    Future<List<T>> songsOf(String artist) async =>
        (searched['\u0000$artist'] ??= await (searchSongs?.call(artist, titleSearchDepth) ?? search(artist)))
            .take(titleSearchDepth)
            .toList();
    JudgedSong<T>? review;
    for (final (title, artist) in orders) {
      final query = [title, ?artist].join(' ');
      final depth = artist == null ? titleSearchDepth : searchDepth;
      final mended = OcrConfusables.fold(title);
      // Each search, and whether what it turns up is only ever to check.
      final searches = <(bool, Future<List<T>> Function())>[
        (false, () => hits(query, depth)),
        if (artist != null) (false, () => hits(title, titleSearchDepth)),
        // A swappable name's other order searches its artist alone already.
        if (artist != null && !candidate.swappable)
          (false, () async => review == null ? await songsOf(artist) : const []),
        // A title with characters a reader mixes up, searched as it likely was (藩多粒 → 潘多拉): an artist's songs can
        // run far past any page. A guess, so a song it finds is to check, never found.
        if (mended != title)
          (true, () async => review == null ? await hits([mended, ?artist].join(' '), depth) : const []),
      ];
      for (final (guessed, found) in searches) {
        for (final hit in await found()) {
          switch (verdict(title, artist, readText, titleOf(hit), artistOf(hit))) {
            case ImageVerdict.found when !guessed:
              return JudgedSong(ImageVerdict.found, hit, title, artist);
            case ImageVerdict.found || ImageVerdict.review:
              review ??= JudgedSong(ImageVerdict.review, hit, title, artist);
            case ImageVerdict.notFound:
              break;
          }
        }
      }
    }
    return review ?? JudgedSong<T>(ImageVerdict.notFound, null, candidate.title, candidate.artist);
  }

  /// The words a listener picked (or typed) for one song, in one account: a
  /// title, or a title and who sings it, in either order and with nothing to
  /// say where the one ends ("微光 周杰伦"). They are searched as they are, each
  /// hit weighed against every way to read them; when none is it for sure, the
  /// likeliest readings are looked for as a name read off the picture is
  /// ([judge]). [lineBreaks]: how many words each picked line holds, where one
  /// line is the title and the next the artist.
  Future<JudgedSong<T>> judgeWords<T>({
    required String words,
    required List<int> lineBreaks,
    required String readText,
    required Future<List<T>> Function(String query) search,
    required String? Function(T) titleOf,
    required String? Function(T) artistOf,
    Future<List<T>> Function(String query, int count)? searchSongs,
  }) async {
    final asked = words.trim();
    final readings = _readingsOf(asked, lineBreaks);
    final searched = <String, List<T>>{};
    Future<List<T>> once(String query) async => searched[query] ??= await search(query);
    // Who sings it may be among the words themselves: they needn't be the picture's.
    final text = '$asked\n$readText';
    for (final hit in (await once(asked)).take(searchDepth)) {
      for (final (title, artist) in readings) {
        if (verdict(title, artist, text, titleOf(hit), artistOf(hit)) == ImageVerdict.found) {
          return JudgedSong(ImageVerdict.found, hit, title, artist);
        }
      }
    }
    JudgedSong<T>? review;
    for (final (title, artist) in readings.take(_maxReadings)) {
      final judged = await judge<T>(
        candidate: SongCandidate(title, artist, CandidateRule.labeled),
        readText: text,
        search: once,
        titleOf: titleOf,
        artistOf: artistOf,
        searchSongs: searchSongs,
      );
      if (judged.verdict == ImageVerdict.found) return judged;
      if (judged.verdict == ImageVerdict.review) review ??= judged;
    }
    return review ?? JudgedSong<T>(ImageVerdict.notFound, null, asked, null);
  }

  static final _spaces = RegExp(r'\s+');

  /// How [words] can be read, likeliest first: a title and its artist where a
  /// line ends, the same the other way round, all of it one title, then every
  /// other place to part them.
  static List<(String, String?)> _readingsOf(String words, List<int> lineBreaks) {
    final parts = words.split(_spaces).where((p) => p.isNotEmpty).toList();
    List<(String, String?)> parted(int at) {
      final a = parts.take(at).join(' ');
      final b = parts.skip(at).join(' ');
      return [(a, b), (b, a)];
    }

    final all = [for (var i = 1; i < parts.length; i++) i];
    var sum = 0;
    final ends = [for (final n in lineBreaks) sum += n];
    final byLine = [
      for (final at in ends.take(ends.isEmpty ? 0 : ends.length - 1))
        if (all.contains(at)) at,
    ];
    final likely = byLine.isNotEmpty ? byLine : [if (parts.length == 2) 1];
    return [
      for (final at in likely) ...parted(at),
      (words, null),
      for (final at in all)
        if (!likely.contains(at)) ...parted(at),
    ];
  }

  /// The verdict on a song ([trackTitle] by [trackArtist]) for a candidate
  /// [title] by [artist] read off a picture. A name that says who sings it is
  /// found only by that artist: the picture naming another one elsewhere says
  /// nothing about this row. A name without one is found by an artist the
  /// picture names anywhere. A title that is the song's only without its
  /// subtitle or only with a misread character put right ([nearlyTheTitle]) is
  /// never more than review.
  ImageVerdict verdict(String title, String? artist, String readText, String? trackTitle, String? trackArtist) {
    final titleScore = _matching.titleSimilarity(title, trackTitle);
    if (titleScore < _titleNear) return nearlyTheTitle(title, trackTitle) ? ImageVerdict.review : ImageVerdict.notFound;
    final artistAgrees = artist == null || artist.trim().isEmpty
        ? artistNamedIn(readText, trackArtist)
        : _matching.artistSimilarity(artist, trackArtist) >= _artistSure;
    return titleScore >= _titleSure && artistAgrees ? ImageVerdict.found : ImageVerdict.review;
  }

  /// Whether [title] is [trackTitle] once a subtitle in brackets or after a
  /// dash is left off either one ("Cherish" and "Cherish (My Love)"), or once
  /// characters a reader mixes up are taken as one ([OcrConfusables]). Two
  /// letters at least: one character is anything's near miss.
  bool nearlyTheTitle(String title, String? trackTitle) {
    if (trackTitle == null || trackTitle.trim().isEmpty) return false;
    final bare = _withoutSubtitle(title);
    final trackBare = _withoutSubtitle(trackTitle);
    if (_lettersIn(bare) < 2 || _lettersIn(trackBare) < 2) return false;
    if ((bare != title.trim() || trackBare != trackTitle.trim()) &&
        _matching.titleSimilarity(bare, trackBare) >= _titleSure) {
      return true;
    }
    final a = OcrConfusables.fold(bare);
    final b = OcrConfusables.fold(trackBare);
    return (a != bare || b != trackBare) && _matching.titleSimilarity(a, b) >= _titleNear;
  }

  /// Whether a candidate's answer is shown: a weak one ([SongCandidate.weak])
  /// only when a search found it (found or to check); a not-found weak one
  /// ("qhe" off a keyboard) is left out quietly.
  bool keeps(SongCandidate candidate, ImageVerdict? verdict) =>
      !candidate.weak || (verdict != null && verdict != ImageVerdict.notFound);

  /// Whether one of [artist]'s names (a "A & B" line split) is written in [text], however it was cased.
  bool artistNamedIn(String text, String? artist) {
    if (artist == null || artist.trim().isEmpty) return false;
    final haystack = ImageNoise.fold(text).replaceAll(' ', '');
    return _matching
        .splitArtists(artist)
        .map((a) => ImageNoise.fold(a).replaceAll(' ', ''))
        .any((a) => a.length >= 2 && haystack.contains(a));
  }

  static int _lettersIn(String text) => text.codeUnits.where(isLetterOrDigitUnit).length;

  static final _closedPart = RegExp(r'[(\[（【〔][^)\]）】〕]*[)\]）】〕]');
  static final _openPart = RegExp(r'\s*[(\[（【〔][^)\]）】〕]*$');
  static final _dashPart = RegExp(r'\s+[-–—~～]\s+.*$');

  /// [title] without a subtitle: in brackets (closed or cut off at the end), or after a spaced dash.
  static String _withoutSubtitle(String title) =>
      title.replaceAll(_closedPart, ' ').replaceAll(_openPart, ' ').replaceAll(_dashPart, '').trim();
}
