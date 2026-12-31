/// How the listener's accounts are asked for a picture's songs, up to thirty of
/// them. The Dart port of :shared's AccountAsking.kt.
library;

import 'dart:async';
import 'dart:collection';

import 'song_candidates.dart';

/// What an account answered to one question.
sealed class AccountAnswer<T> {
  const AccountAnswer();
}

final class AnswerGiven<T> extends AccountAnswer<T> {
  const AnswerGiven(this.value);
  final T value;
}

/// No answer in time, or nothing there to ask.
final class AnswerSilent<T> extends AccountAnswer<T> {
  const AnswerSilent();
}

/// This question failed; another may not.
final class AnswerFailed<T> extends AccountAnswer<T> {
  const AnswerFailed();
}

/// Not asked: it is to be left alone for [wait] more, longer than a question waits here ([AccountAsking.patience]).
final class AnswerResting<T> extends AccountAnswer<T> {
  const AnswerResting(this.wait);
  final Duration wait;
}

class _Account {
  int asked = 0;
  final waiting = Queue<Completer<void>>();
  Duration restsUntil = Duration.zero;
}

/// An account is one server: [atOnce] questions go to it at a time, in the
/// order they came. When it answers that there were too many ([restOf]: how
/// long it wants to be left alone), it is, and is asked again. [now] is any clock.
class AccountAsking {
  AccountAsking({
    this.restOf = _noRest,
    this.atOnce = 3,
    this.patience = const Duration(seconds: 30),
    Duration Function()? now,
  }) : _now = now ?? _clock();

  final Duration? Function(Object error) restOf;
  final int atOnce;

  /// How long a question waits for an account to be ready again before it is left for later.
  final Duration patience;
  final Duration Function() _now;
  final _accounts = <Object, _Account>{};

  static Duration? _noRest(Object _) => null;

  static Duration Function() _clock() {
    final watch = Stopwatch()..start();
    return () => watch.elapsed;
  }

  /// How long the account [id] is still to be left alone; zero: it can be asked.
  Duration rest(Object id) => _left(_accounts[id]);

  Duration _left(_Account? account) {
    final left = (account?.restsUntil ?? Duration.zero) - _now();
    return left.isNegative ? Duration.zero : left;
  }

  /// Asks the account [id]; [timeout] is the question's own, without the wait for its turn or a rest.
  Future<AccountAnswer<T>> ask<T extends Object>(Object id, Duration timeout, Future<T?> Function() question) async {
    final account = _accounts.putIfAbsent(id, _Account.new);
    if (account.asked >= atOnce) {
      final turn = Completer<void>();
      account.waiting.add(turn);
      await turn.future;
    } else {
      account.asked++;
    }
    try {
      var left = patience;
      // Those behind keep their places: a rest is waited out where the question stands.
      while (true) {
        final rest = _left(account);
        if (rest > left) return AnswerResting(rest);
        if (rest > Duration.zero) {
          left -= rest;
          await Future<void>.delayed(rest);
          continue;
        }
        try {
          final value = await question().timeout(timeout);
          return value == null ? const AnswerSilent() : AnswerGiven(value);
        } on TimeoutException {
          return const AnswerSilent();
        } catch (e) {
          final wants = restOf(e);
          if (wants == null) return const AnswerFailed();
          final until = _now() + (wants < _least ? _least : wants);
          if (until > account.restsUntil) account.restsUntil = until;
        }
      }
    } finally {
      // The turn is handed on, or given back.
      if (account.waiting.isEmpty) {
        account.asked--;
      } else {
        account.waiting.removeFirst().complete();
      }
    }
  }

  static const _least = Duration(milliseconds: 1);
}

/// Where in a picture whose lines are [read] a song called [title] stands, named in [lines] (its artist's, too).
int placeOf(String title, List<int> lines, List<String> read) {
  final name = ImageNoise.fold(title);
  for (final l in lines) {
    if (ImageNoise.fold(l >= 0 && l < read.length ? read[l] : '').contains(name)) return l;
  }
  return lines.isEmpty ? 0x7fffffffffff : lines.reduce((a, b) => a < b ? a : b);
}
