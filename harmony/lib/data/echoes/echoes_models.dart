// 回响 / Echoes (owner 2026-11-29, proposal 1128 ①): on this month-day, what
// the listener wrote in every past year (notes, reviews, scores), the albums
// in their library released on this day (an anniversary every year, not only
// round ones), and — for a past year with nothing written — what they
// listened to that day. Dart port of :shared `echoes/EchoesModels.kt`, field
// for field; pinned by shared/src/commonTest/resources/golden/echoes.json.
//
// Every input is local: HarmonyOS turns its own rows (the memory ledger, the
// release dates it keeps per account) into these plain values, each timestamp
// already a date in the device's time zone. The rules ([YoinEchoes]) are the
// same on every platform.
//
// [toJson] / [fromJson] are the Kotlin classes' JSON (kotlinx.serialization,
// defaults and nulls written, enums by their Kotlin names): what the golden
// replay compares.
import 'package:flutter/foundation.dart';

typedef EchoJson = Map<String, dynamic>;

/// A calendar date in the device's own time zone. [month] 1–12, [day] 1–31.
@immutable
final class EchoDate {
  const EchoDate(this.year, this.month, this.day);

  final int year;
  final int month;
  final int day;

  /// [at]'s calendar date where it is (a local [DateTime] is the device's zone).
  factory EchoDate.of(DateTime at) => EchoDate(at.year, at.month, at.day);

  EchoJson toJson() => {'year': year, 'month': month, 'day': day};

  static EchoDate fromJson(EchoJson j) => EchoDate(j['year'] as int, j['month'] as int, j['day'] as int);

  @override
  bool operator ==(Object other) => other is EchoDate && other.year == year && other.month == month && other.day == day;

  @override
  int get hashCode => Object.hash(year, month, day);

  @override
  String toString() => 'EchoDate($year-$month-$day)';
}

/// What kind of writing an [EchoWriting] is; the declaration order is the
/// rank within one year (first wins).
enum EchoWritingKind {
  /// An album review: the longest and most considered thing the listener writes.
  review('Review'),
  albumNote('AlbumNote'),
  songNote('SongNote'),
  albumRating('AlbumRating'),
  trackRating('TrackRating');

  const EchoWritingKind(this.kotlinName);

  /// The Kotlin enum's name (the golden JSON's).
  final String kotlinName;

  static EchoWritingKind fromKotlin(String name) => values.firstWhere((k) => k.kotlinName == name);
}

/// One thing the listener wrote or scored, on [date].
@immutable
final class EchoWriting {
  const EchoWriting({
    required this.id,
    required this.kind,
    required this.date,
    required this.at,
    this.albumKey,
    this.albumName,
    this.artist,
    this.coverKey,
    this.songKey,
    this.trackTitle,
    this.text,
    this.score,
    this.positionMs,
  });

  /// Stable across reloads (the ledger's entry id).
  final String id;
  final EchoWritingKind kind;
  final EchoDate date;

  /// When, in epoch ms: orders two writings of one kind on one day (the later first).
  final int at;

  /// The album it is about (the ledger's `profileId|provider|albumId`); null when Yoin never learned it.
  final String? albumKey;
  final String? albumName;
  final String? artist;

  /// The cover's storage key, when known.
  final String? coverKey;

  /// A song note's or song score's song (`profileId|provider|songId`): what merges a song's score into its note.
  final String? songKey;
  final String? trackTitle;

  /// A note's or review's words.
  final String? text;

  /// A score, 0–10: a rating's own, or — merged — the same day's score of what a note or review is about.
  final double? score;

  /// Where in the song a note was written (ms).
  final int? positionMs;

  /// This writing with [score] (Kotlin `copy(score = …)`).
  EchoWriting withScore(double? score) => EchoWriting(
    id: id,
    kind: kind,
    date: date,
    at: at,
    albumKey: albumKey,
    albumName: albumName,
    artist: artist,
    coverKey: coverKey,
    songKey: songKey,
    trackTitle: trackTitle,
    text: text,
    score: score,
    positionMs: positionMs,
  );

  EchoJson toJson() => {
    'id': id,
    'kind': kind.kotlinName,
    'date': date.toJson(),
    'at': at,
    'albumKey': albumKey,
    'albumName': albumName,
    'artist': artist,
    'coverKey': coverKey,
    'songKey': songKey,
    'trackTitle': trackTitle,
    'text': text,
    'score': score,
    'positionMs': positionMs,
  };

  static EchoWriting fromJson(EchoJson j) => EchoWriting(
    id: j['id'] as String,
    kind: EchoWritingKind.fromKotlin(j['kind'] as String),
    date: EchoDate.fromJson(j['date'] as EchoJson),
    at: j['at'] as int,
    albumKey: j['albumKey'] as String?,
    albumName: j['albumName'] as String?,
    artist: j['artist'] as String?,
    coverKey: j['coverKey'] as String?,
    songKey: j['songKey'] as String?,
    trackTitle: j['trackTitle'] as String?,
    text: j['text'] as String?,
    score: (j['score'] as num?)?.toDouble(),
    positionMs: j['positionMs'] as int?,
  );

  @override
  bool operator ==(Object other) =>
      other is EchoWriting &&
      other.id == id &&
      other.kind == kind &&
      other.date == date &&
      other.at == at &&
      other.albumKey == albumKey &&
      other.albumName == albumName &&
      other.artist == artist &&
      other.coverKey == coverKey &&
      other.songKey == songKey &&
      other.trackTitle == trackTitle &&
      other.text == text &&
      other.score == score &&
      other.positionMs == positionMs;

  @override
  int get hashCode => Object.hash(
    id,
    kind,
    date,
    at,
    albumKey,
    albumName,
    artist,
    coverKey,
    songKey,
    trackTitle,
    text,
    score,
    positionMs,
  );
}

/// An album in the listener's library and the day it was released (only day-precise dates take part).
@immutable
final class EchoRelease {
  const EchoRelease({
    required this.albumKey,
    required this.albumName,
    required this.artist,
    this.coverKey,
    required this.released,
  });

  /// `profileId|provider|albumId`.
  final String albumKey;
  final String albumName;
  final String artist;
  final String? coverKey;
  final EchoDate released;

  EchoJson toJson() => {
    'albumKey': albumKey,
    'albumName': albumName,
    'artist': artist,
    'coverKey': coverKey,
    'released': released.toJson(),
  };

  static EchoRelease fromJson(EchoJson j) => EchoRelease(
    albumKey: j['albumKey'] as String,
    albumName: j['albumName'] as String,
    artist: j['artist'] as String,
    coverKey: j['coverKey'] as String?,
    released: EchoDate.fromJson(j['released'] as EchoJson),
  );

  @override
  bool operator ==(Object other) =>
      other is EchoRelease &&
      other.albumKey == albumKey &&
      other.albumName == albumName &&
      other.artist == artist &&
      other.coverKey == coverKey &&
      other.released == released;

  @override
  int get hashCode => Object.hash(albumKey, albumName, artist, coverKey, released);
}

/// What the listener played on [date]: one album's plays that day (the platform sums its play history).
@immutable
final class EchoListen {
  const EchoListen({
    required this.date,
    required this.albumKey,
    required this.albumName,
    required this.artist,
    this.coverKey,
    required this.plays,
    required this.lastAt,
  });

  final EchoDate date;
  final String albumKey;
  final String albumName;
  final String artist;
  final String? coverKey;

  /// Plays of the album's songs that day.
  final int plays;

  /// The day's last play of it (epoch ms).
  final int lastAt;

  EchoJson toJson() => {
    'date': date.toJson(),
    'albumKey': albumKey,
    'albumName': albumName,
    'artist': artist,
    'coverKey': coverKey,
    'plays': plays,
    'lastAt': lastAt,
  };

  static EchoListen fromJson(EchoJson j) => EchoListen(
    date: EchoDate.fromJson(j['date'] as EchoJson),
    albumKey: j['albumKey'] as String,
    albumName: j['albumName'] as String,
    artist: j['artist'] as String,
    coverKey: j['coverKey'] as String?,
    plays: j['plays'] as int,
    lastAt: j['lastAt'] as int,
  );

  @override
  bool operator ==(Object other) =>
      other is EchoListen &&
      other.date == date &&
      other.albumKey == albumKey &&
      other.albumName == albumName &&
      other.artist == artist &&
      other.coverKey == coverKey &&
      other.plays == plays &&
      other.lastAt == lastAt;

  @override
  int get hashCode => Object.hash(date, albumKey, albumName, artist, coverKey, plays, lastAt);
}

/// One past year on this month-day: its writings (best first), or — with none — what was played that day.
@immutable
final class EchoYear {
  const EchoYear({required this.year, required this.yearsAgo, required this.writings, this.listen});

  final int year;
  final int yearsAgo;
  final List<EchoWriting> writings;

  /// Only when [writings] is empty: the day's most played album.
  final EchoListen? listen;

  EchoJson toJson() => {
    'year': year,
    'yearsAgo': yearsAgo,
    'writings': [for (final w in writings) w.toJson()],
    'listen': listen?.toJson(),
  };
}

/// An album released on this month-day, [years] years ago (1 and up).
@immutable
final class EchoAnniversary {
  const EchoAnniversary(this.release, this.years);

  final EchoRelease release;
  final int years;

  EchoJson toJson() => {'release': release.toJson(), 'years': years};

  @override
  bool operator ==(Object other) => other is EchoAnniversary && other.release == release && other.years == years;

  @override
  int get hashCode => Object.hash(release, years);
}

/// The next anniversary after a day with nothing (the empty state's "next up").
@immutable
final class EchoUpcoming {
  const EchoUpcoming({required this.release, required this.on, required this.years, required this.daysAway});

  final EchoRelease release;

  /// The day it falls on (Feb 29 releases fall on Feb 28 in a common year).
  final EchoDate on;
  final int years;

  /// Days from today, 1 and up.
  final int daysAway;

  EchoJson toJson() => {'release': release.toJson(), 'on': on.toJson(), 'years': years, 'daysAway': daysAway};
}

/// Which of a day's things an [EchoPick] is.
enum EchoPickKind {
  writing('Writing'),
  anniversary('Anniversary'),
  listen('Listen');

  const EchoPickKind(this.kotlinName);
  final String kotlinName;
}

/// One of the day's things, in the order every surface shows them
/// ([EchoesDay.picks]). Exactly one of [writing], [anniversary], [listen] is
/// set, as [kind] says.
@immutable
final class EchoPick {
  const EchoPick(this.kind, this.years, {this.writing, this.anniversary, this.listen});

  final EchoPickKind kind;

  /// Years back (writings and listens) or the anniversary (releases): the number every label shows.
  final int years;
  final EchoWriting? writing;
  final EchoAnniversary? anniversary;
  final EchoListen? listen;

  /// The album it opens; null for a writing whose album is unknown.
  String? get albumKey => writing?.albumKey ?? anniversary?.release.albumKey ?? listen?.albumKey;

  EchoJson toJson() => {
    'kind': kind.kotlinName,
    'years': years,
    'writing': writing?.toJson(),
    'anniversary': anniversary?.toJson(),
    'listen': listen?.toJson(),
  };

  @override
  bool operator ==(Object other) =>
      other is EchoPick &&
      other.kind == kind &&
      other.years == years &&
      other.writing == writing &&
      other.anniversary == anniversary &&
      other.listen == listen;

  @override
  int get hashCode => Object.hash(kind, years, writing, anniversary, listen);
}

/// Everything 回响 shows for [today].
@immutable
final class EchoesDay {
  const EchoesDay({
    required this.today,
    required this.years,
    required this.anniversaries,
    required this.picks,
    this.upcoming,
  });

  final EchoDate today;

  /// Past years with something on this day, the most recent first.
  final List<EchoYear> years;

  /// Albums released on this day, ranked (round anniversaries first).
  final List<EchoAnniversary> anniversaries;

  /// The day's things in showing order.
  final List<EchoPick> picks;

  /// Only when [picks] is empty: the next anniversary to look forward to, if the library has any.
  final EchoUpcoming? upcoming;

  bool get isEmpty => picks.isEmpty;

  /// This day with [upcoming] (Kotlin `copy(upcoming = …)`).
  EchoesDay withUpcoming(EchoUpcoming? upcoming) =>
      EchoesDay(today: today, years: years, anniversaries: anniversaries, picks: picks, upcoming: upcoming);

  EchoJson toJson() => {
    'today': today.toJson(),
    'years': [for (final y in years) y.toJson()],
    'anniversaries': [for (final a in anniversaries) a.toJson()],
    'picks': [for (final p in picks) p.toJson()],
    'upcoming': upcoming?.toJson(),
  };
}

/// Which of its layouts Home's 回响 takes on a day (owner 2026-11-30,
/// direction A; [EchoesHome]): [cards] a big card for each written echo (a
/// pager when there are several) over a row of the rest; [row] only the row;
/// [fallback] nothing on this day at all, so the row shows the platform's
/// Rediscover picks under 回响's title; [hidden] the section stays out of the feed.
enum EchoesHomeMode {
  cards('Cards'),
  row('Row'),
  fallback('Fallback'),
  hidden('Hidden');

  const EchoesHomeMode(this.kotlinName);
  final String kotlinName;
}

/// Home's 回响 for one day: its [mode], the big cards' picks and the row's, each in showing order.
@immutable
final class EchoesHome {
  const EchoesHome(this.mode, this.cards, this.row);

  final EchoesHomeMode mode;

  /// The big cards (the pager's pages).
  final List<EchoPick> cards;

  /// Everything else of the day.
  final List<EchoPick> row;

  EchoJson toJson() => {
    'mode': mode.kotlinName,
    'cards': [for (final p in cards) p.toJson()],
    'row': [for (final p in row) p.toJson()],
  };
}
