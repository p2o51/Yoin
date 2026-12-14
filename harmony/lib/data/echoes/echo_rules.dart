// The rules behind 回响 / Echoes: Dart port of :shared `echoes/EchoRules.kt`,
// rule for rule; golden echoes.json pins every one. Reached through
// [YoinEchoes].
//
// - Month-day matching: a date echoes on today when it has today's month and
//   day in an earlier year. February 29 echoes on February 29 in a leap year
//   and on February 28 in a common year; February 28 echoes only on
//   February 28.
// - Anniversaries: today's year minus the release's, every year from 1.
// - Writings: a song's score merges into a note on that song written the
//   same day, an album's score into the same day's review or album note;
//   within a year the kinds rank review, album note, song note, album score,
//   song score, and the later writing of one kind comes first.
// - A past year with nothing written shows what was played that day instead:
//   the album played most (then the one played last).
// - Releases are one per album name and artist (the first given wins). Round
//   anniversaries rank first: tens, then fives, then the rest; then the
//   older, then by name.
// - Showing order: the newest two years' best writings, then the top
//   anniversary, then the other years' best writings and the other
//   anniversaries in turn, then the listened days, then each year's other
//   writings.
// - A day with nothing at all looks ahead: the next anniversary.
// - Home: every note and review with words is a big card (up to a cap); the
//   rest of the day is the row. Nothing written: up to three picks as cards.
//   Nothing at all: Rediscover's picks fill the row, without those it hides.
//
// Kotlin's sorts are stable and Dart's List.sort is not: every sort here goes
// through [_sorted], which breaks ties by the original order.
import 'echoes_models.dart';

abstract final class EchoRules {
  static bool isLeapYear(int year) => (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;

  static int daysInMonth(int year, int month) => switch (month) {
    2 => isLeapYear(year) ? 29 : 28,
    4 || 6 || 9 || 11 => 30,
    _ => 31,
  };

  /// The day [month]-[day] falls on in [year]: February 29 is February 28 in a common year.
  static EchoDate observedOn(int month, int day, int year) =>
      month == 2 && day == 29 && !isLeapYear(year) ? EchoDate(year, 2, 28) : EchoDate(year, month, day);

  /// [date] is on today's month-day ([observedOn]) in an earlier year.
  static bool onThisDay(EchoDate date, EchoDate today) {
    if (date.year >= today.year) return false;
    final observed = observedOn(date.month, date.day, today.year);
    return observed.month == today.month && observed.day == today.day;
  }

  /// The month-days whose dates echo on [today] (year = today's): today's own, and Feb 29 on a common Feb 28.
  static List<EchoDate> queryDays(EchoDate today) => [
    EchoDate(today.year, today.month, today.day),
    if (today.month == 2 && today.day == 28 && !isLeapYear(today.year)) EchoDate(today.year, 2, 29),
  ];

  static int anniversaryYears(EchoDate released, EchoDate today) => today.year - released.year;

  /// Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's days_from_civil).
  static int epochDay(EchoDate date) {
    final y = date.month <= 2 ? date.year - 1 : date.year;
    final era = (y >= 0 ? y : y - 399) ~/ 400;
    final yoe = y - era * 400;
    final m = date.month;
    final doy = (153 * (m > 2 ? m - 3 : m + 9) + 2) ~/ 5 + date.day - 1;
    final doe = yoe * 365 + yoe ~/ 4 - yoe ~/ 100 + doy;
    return era * 146097 + doe - 719468;
  }

  static int daysBetween(EchoDate from, EchoDate to) => epochDay(to) - epochDay(from);

  /// Round anniversaries first: 0 for tens, 1 for fives, 2 for the rest.
  static int tier(int years) => years % 10 == 0
      ? 0
      : years % 5 == 0
      ? 1
      : 2;

  static int _anniversaryOrder(EchoAnniversary a, EchoAnniversary b) => _chain([
    () => tier(a.years).compareTo(tier(b.years)),
    () => b.years.compareTo(a.years),
    () => a.release.albumName.toLowerCase().compareTo(b.release.albumName.toLowerCase()),
    () => a.release.albumKey.compareTo(b.release.albumKey),
  ]);

  static int _writingOrder(EchoWriting a, EchoWriting b) =>
      _chain([() => a.kind.index.compareTo(b.kind.index), () => b.at.compareTo(a.at), () => a.id.compareTo(b.id)]);

  static String _albumIdentity(EchoRelease release) =>
      '${release.albumName.trim().toLowerCase()}\u0000${release.artist.trim().toLowerCase()}';

  /// Today's anniversaries from [releases] (only today's take part), one per album, ranked.
  static List<EchoAnniversary> anniversaries(EchoDate today, List<EchoRelease> releases) {
    final seen = <String>{};
    return _sorted([
      for (final r in releases)
        if (onThisDay(r.released, today) && seen.add(_albumIdentity(r)))
          EchoAnniversary(r, anniversaryYears(r.released, today)),
    ], _anniversaryOrder);
  }

  /// One year's writings with scores merged into the words they go with, ranked.
  static List<EchoWriting> mergeYear(List<EchoWriting> writings) {
    final out = [...writings];
    void absorb(EchoWritingKind rating, Set<EchoWritingKind> into, String? Function(EchoWriting) key) {
      for (final score in writings.where((w) => w.kind == rating)) {
        final k = key(score);
        if (k == null) continue;
        final target = _minWith(
          out.where((w) => into.contains(w.kind) && key(w) == k && w.score == null),
          _writingOrder,
        );
        if (target == null) continue;
        out[out.indexOf(target)] = target.withScore(score.score);
        out.remove(score);
      }
    }

    absorb(EchoWritingKind.trackRating, {EchoWritingKind.songNote}, (w) => w.songKey);
    absorb(EchoWritingKind.albumRating, {EchoWritingKind.review, EchoWritingKind.albumNote}, (w) => w.albumKey);
    return _sorted(out, _writingOrder);
  }

  static int _listenOrder(EchoListen a, EchoListen b) => _chain([
    () => b.plays.compareTo(a.plays),
    () => b.lastAt.compareTo(a.lastAt),
    () => a.albumKey.compareTo(b.albumKey),
  ]);

  static EchoesDay day(
    EchoDate today,
    List<EchoWriting> writings,
    List<EchoRelease> releases,
    List<EchoListen> listens,
  ) {
    final written = <int, List<EchoWriting>>{};
    for (final w in writings) {
      if (onThisDay(w.date, today)) (written[w.date.year] ??= []).add(w);
    }
    final played = <int, List<EchoListen>>{};
    for (final l in listens) {
      if (onThisDay(l.date, today) && l.plays > 0) (played[l.date.year] ??= []).add(l);
    }
    final yearKeys = {...written.keys, ...played.keys}.toList()..sort((a, b) => b.compareTo(a));
    final years = [
      for (final year in yearKeys)
        () {
          final mine = written[year] == null ? const <EchoWriting>[] : mergeYear(written[year]!);
          return EchoYear(
            year: year,
            yearsAgo: today.year - year,
            writings: mine,
            listen: mine.isEmpty && played[year] != null ? _minWith(played[year]!, _listenOrder) : null,
          );
        }(),
    ];
    final anniversaries = EchoRules.anniversaries(today, releases);
    final picks = EchoRules.picks(years, anniversaries);
    return EchoesDay(
      today: today,
      years: years,
      anniversaries: anniversaries,
      picks: picks,
      upcoming: picks.isEmpty ? upcoming(today, releases) : null,
    );
  }

  static List<EchoPick> picks(List<EchoYear> years, List<EchoAnniversary> anniversaries) {
    final writingYears = years.where((y) => y.writings.isNotEmpty).toList();
    final tops = [for (final y in writingYears) EchoPick(EchoPickKind.writing, y.yearsAgo, writing: y.writings.first)];
    final dates = [for (final a in anniversaries) EchoPick(EchoPickKind.anniversary, a.years, anniversary: a)];
    final out = <EchoPick>[...tops.take(2)];
    final restTops = tops.skip(2).iterator;
    final restDates = dates.iterator;
    var topsLeft = restTops.moveNext();
    var datesLeft = restDates.moveNext();
    while (topsLeft || datesLeft) {
      if (datesLeft) {
        out.add(restDates.current);
        datesLeft = restDates.moveNext();
      }
      if (topsLeft) {
        out.add(restTops.current);
        topsLeft = restTops.moveNext();
      }
    }
    for (final year in years) {
      if (year.listen case final listen?) out.add(EchoPick(EchoPickKind.listen, year.yearsAgo, listen: listen));
    }
    for (final year in writingYears) {
      for (final w in year.writings.skip(1)) {
        out.add(EchoPick(EchoPickKind.writing, year.yearsAgo, writing: w));
      }
    }
    return out;
  }

  /// The soonest anniversary after [today] among [releases] (each at least a year old by then).
  static EchoUpcoming? upcoming(EchoDate today, List<EchoRelease> releases) {
    final seen = <String>{};
    final candidates = <EchoUpcoming>[];
    for (final release in releases) {
      if (release.released.year > today.year || !seen.add(_albumIdentity(release))) continue;
      var year = today.year;
      var on = observedOn(release.released.month, release.released.day, year);
      while (daysBetween(today, on) <= 0 || year - release.released.year < 1) {
        year += 1;
        on = observedOn(release.released.month, release.released.day, year);
      }
      candidates.add(
        EchoUpcoming(release: release, on: on, years: year - release.released.year, daysAway: daysBetween(today, on)),
      );
    }
    return _minWith(
      candidates,
      (a, b) => _chain([
        () => a.daysAway.compareTo(b.daysAway),
        () => tier(a.years).compareTo(tier(b.years)),
        () => b.years.compareTo(a.years),
        () => a.release.albumName.toLowerCase().compareTo(b.release.albumName.toLowerCase()),
        () => a.release.albumKey.compareTo(b.release.albumKey),
      ]),
    );
  }

  /// A writing that gets a big card: a review or a note, with words. Scores alone stay in the row.
  static bool isWritten(EchoPick pick) {
    final w = pick.writing;
    if (w == null || pick.kind != EchoPickKind.writing) return false;
    final worded =
        w.kind == EchoWritingKind.review || w.kind == EchoWritingKind.albumNote || w.kind == EchoWritingKind.songNote;
    return worded && (w.text?.trim().isNotEmpty ?? false);
  }

  /// Cap on big cards when a day has no written notes/reviews (1–3 carousel; 4+ splits 3 cards + row).
  static const int unwrittenMaxCards = 3;

  static EchoesHome home(EchoesDay day, int maxCards, int fallbackCount) {
    final cap = maxCards < 0 ? 0 : maxCards;
    final writtenIndices = [
      for (var i = 0; i < day.picks.length; i++)
        if (isWritten(day.picks[i])) i,
    ];
    final List<int> carded;
    if (writtenIndices.isNotEmpty) {
      carded = writtenIndices.take(cap).toList();
    } else {
      final unwrittenCap = cap < unwrittenMaxCards ? cap : unwrittenMaxCards;
      carded = [for (var i = 0; i < day.picks.length && i < unwrittenCap; i++) i];
    }
    final cardSet = carded.toSet();
    final cards = [for (final i in carded) day.picks[i]];
    final row = [
      for (var i = 0; i < day.picks.length; i++)
        if (!cardSet.contains(i)) day.picks[i],
    ];
    final mode = cards.isNotEmpty
        ? EchoesHomeMode.cards
        : row.isNotEmpty
        ? EchoesHomeMode.row
        : fallbackCount > 0
        ? EchoesHomeMode.fallback
        : EchoesHomeMode.hidden;
    return EchoesHome(mode, cards, row);
  }
}

/// The first comparison that isn't a tie (Kotlin `compareBy … thenBy`).
int _chain(List<int Function()> comparisons) {
  for (final c in comparisons) {
    final r = c();
    if (r != 0) return r;
  }
  return 0;
}

/// [items] sorted by [compare], ties kept in their order (Kotlin's stable `sortedWith`).
List<T> _sorted<T>(List<T> items, int Function(T, T) compare) {
  final indexed = [for (var i = 0; i < items.length; i++) (i, items[i])];
  indexed.sort((a, b) {
    final c = compare(a.$2, b.$2);
    return c != 0 ? c : a.$1.compareTo(b.$1);
  });
  return [for (final e in indexed) e.$2];
}

/// The first least of [items] by [compare] (Kotlin `minWithOrNull`); null when empty.
T? _minWith<T>(Iterable<T> items, int Function(T, T) compare) {
  T? min;
  var first = true;
  for (final e in items) {
    if (first || compare(min as T, e) > 0) min = e;
    first = false;
  }
  return min;
}
