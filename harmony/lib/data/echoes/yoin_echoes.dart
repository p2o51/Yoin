// The facade over 回响 / Echoes (Dart port of :shared `echoes/YoinEchoes.kt`):
// which dates echo on today (February 29 included), the anniversary count,
// how a day's writings, anniversaries and listened days are merged, ranked
// and put in showing order, and what an empty day looks ahead to. Answers
// exactly as shared/src/commonTest/resources/golden/echoes.json says
// (test/data/echoes/echoes_golden_test.dart). HarmonyOS keeps the reading
// (its rows → [EchoWriting] / [EchoRelease] / [EchoListen]), the strings and
// the drawing.
import 'echo_rules.dart';
import 'echoes_models.dart';

abstract final class YoinEchoes {
  static bool isLeapYear(int year) => EchoRules.isLeapYear(year);

  /// The day [month]-[day] falls on in [year]: February 29 falls on February 28 in a common year.
  static EchoDate observedOn(int month, int day, int year) => EchoRules.observedOn(month, day, year);

  /// Whether [date] echoes on [today]: today's month-day ([observedOn]) in an earlier year.
  static bool onThisDay(EchoDate date, EchoDate today) => EchoRules.onThisDay(date, today);

  /// The month-days a platform reads its (month, day) index at for [today]: today's own, plus February 29 on a
  /// common year's February 28. Each comes back with today's year.
  static List<EchoDate> queryDays(EchoDate today) => EchoRules.queryDays(today);

  /// The anniversary an album released on [released] has on [today]: the difference in years.
  static int anniversaryYears(EchoDate released, EchoDate today) => EchoRules.anniversaryYears(released, today);

  /// Whole days from [from] to [to] (negative when [to] is earlier).
  static int daysBetween(EchoDate from, EchoDate to) => EchoRules.daysBetween(from, to);

  /// Everything for [today] from the listener's [writings], library [releases] (give the account in use first)
  /// and [listens] (one per album per day). Anything not on today's month-day is ignored.
  static EchoesDay day(
    EchoDate today,
    List<EchoWriting> writings,
    List<EchoRelease> releases,
    List<EchoListen> listens,
  ) => EchoRules.day(today, writings, releases, listens);

  /// The next anniversary after [today] in [releases]: the soonest, then the roundest, the oldest, by name.
  static EchoUpcoming? upcoming(EchoDate today, List<EchoRelease> releases) => EchoRules.upcoming(today, releases);

  /// The most big cards Home's 回响 pages through ([home]'s cap); the day's other writings join the row.
  static const int homeMaxCards = 5;

  /// Home's 回响 for [day]: the notes and reviews with words as big cards (at most [maxCards], in showing order),
  /// the rest of the day as the row, and the [EchoesHomeMode]. [fallbackCount] is how many Rediscover picks
  /// HarmonyOS has for an empty day.
  static EchoesHome home(EchoesDay day, int maxCards, int fallbackCount) =>
      EchoRules.home(day, maxCards, fallbackCount);
}
