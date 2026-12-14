/// Home's 回响 / Echoes, read (Android EchoesViewModel + EchoesRepository, iOS
/// EchoesSource): today's day from this device only — every account's
/// writings (the memory ledger, plus the album notes the HarmonyOS ledger has
/// no rows for), the library albums released on this month-day (the release
/// dates kept per account, [EchoesReleaseDates]) and no listens (HarmonyOS
/// keeps no per-day play history). Read again when the ledger changes, when
/// the kept release dates do, and a minute past local midnight. The rules are
/// the shared core's ([YoinEchoes]).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/echoes/echoes.dart';
import '../data/echoes/echoes_inputs.dart';
import '../data/echoes/echoes_release_dates.dart';
import '../data/memory/memory_store.dart';
import '../data/model/model.dart';
import '../data/source/music_source.dart';
import '../memories/ledger/memory_ledger_view_model.dart';
import 'home_view_model.dart' show homeClockProvider;

/// Home's 回响 for one day, before wording: the day and the account in use (what opens).
@immutable
final class HomeEchoes {
  const HomeEchoes({required this.day, this.activeProfileId});

  final EchoesDay day;
  final String? activeProfileId;
}

final echoesReleaseDatesProvider = Provider<EchoesReleaseDates>(
  (ref) => EchoesReleaseDates(ref.watch(keyValueStoreProvider)),
);

/// Bumped when an account's release dates were read again: the day is read again.
class EchoesReleaseRevision extends Notifier<int> {
  @override
  int build() => 0;

  void bump() => state++;
}

final echoesReleaseRevisionProvider = NotifierProvider<EchoesReleaseRevision, int>(EchoesReleaseRevision.new);

/// Today on Home's clock, moving on a minute past local midnight (Android EchoesMidnightWorker).
class EchoesToday extends Notifier<EchoDate> {
  Timer? _timer;

  @override
  EchoDate build() {
    ref.onDispose(() => _timer?.cancel());
    return _schedule();
  }

  EchoDate _schedule() {
    _timer?.cancel();
    // The device's own calendar day, whatever zone the clock's instant is written in.
    final now = ref.read(homeClockProvider)().toLocal();
    final next = DateTime(now.year, now.month, now.day + 1, 0, 1);
    _timer = Timer(next.difference(now), () {
      if (ref.mounted) state = _schedule();
    });
    return EchoDate.of(now);
  }
}

final echoesTodayProvider = NotifierProvider<EchoesToday, EchoDate>(EchoesToday.new);

/// Albums read per request when the account in use's release dates are read again.
const int echoesReleasePage = 500;

/// The most albums read for them (a very large library keeps its newest).
const int echoesReleaseMax = 5000;

/// How long an account's kept release dates stand before Home reads its album list again.
const Duration echoesReleaseRefresh = Duration(days: 1);

/// Reads the account in use's album list again for its release dates, at most once a day (Android
/// LibraryAlbumDateWorker, iOS fillReleaseDatesIfDue), and bumps [echoesReleaseRevisionProvider] when it did.
class EchoesReleaseFiller {
  EchoesReleaseFiller(this._ref);

  final Ref _ref;
  bool _filling = false;

  Future<void> fillIfDue(String profileId) async {
    if (_filling) return;
    _filling = true;
    try {
      final dates = _ref.read(echoesReleaseDatesProvider);
      final now = _ref.read(homeClockProvider)().millisecondsSinceEpoch;
      final kept = await dates.read(profileId);
      if (kept != null && now - kept.updatedAt < echoesReleaseRefresh.inMilliseconds) return;
      final source = await _ref.read(activeSourceProvider.future);
      if (source == null) return;
      final albums = <Album>[];
      while (albums.length < echoesReleaseMax) {
        final page = await source.library.getAlbumList(
          AlbumListType.newest,
          size: echoesReleasePage,
          offset: albums.length,
        );
        albums.addAll(page);
        if (page.length < echoesReleasePage) break;
      }
      final active = await _ref.read(profileRepositoryProvider).activeProfile();
      // Another account came into use meanwhile: this list isn't its.
      if (active?.id != profileId) return;
      await dates.record(profileId, source.provider, albums, nowMs: now);
      _ref.read(echoesReleaseRevisionProvider.notifier).bump();
    } catch (_) {
      // Offline or refused: the kept dates stand, and the next Home asks again.
    } finally {
      _filling = false;
    }
  }
}

final echoesReleaseFillerProvider = Provider<EchoesReleaseFiller>(EchoesReleaseFiller.new);

/// Today's 回响 (null: no account, or the ledger can't be read yet).
final homeEchoesProvider = FutureProvider<HomeEchoes?>((ref) async {
  final today = ref.watch(echoesTodayProvider);
  ref.watch(echoesReleaseRevisionProvider);
  final ledger = await ref.watch(memoryLedgerProvider.future);
  final profiles = ref.read(profileRepositoryProvider);
  final active = ledger.activeProfileId ?? (await profiles.activeProfile())?.id;
  if (active == null) return null;
  final all = await profiles.profiles();
  // The account in use first: its copy of an album saved in two accounts wins.
  final order = [
    active,
    for (final p in all)
      if (p.id != active) p.id,
  ];
  final kv = ref.read(keyValueStoreProvider);
  final notes = <(String, AlbumNote)>[];
  for (final id in order) {
    try {
      for (final note in await MemoryStore.shared(kv, id).allAlbumNotes()) {
        notes.add((id, note));
      }
    } catch (_) {
      // That account's notes unreadable: the rest still echo.
    }
  }
  final writings = echoWritingsOn(today, entries: ledger.entries, albumNotes: notes);
  final dates = ref.read(echoesReleaseDatesProvider);
  final monthDays = {for (final d in YoinEchoes.queryDays(today)) d.month * 100 + d.day};
  final releases = await dates.releases(order, monthDays: monthDays);
  var day = YoinEchoes.day(today, writings, releases, const []);
  if (day.isEmpty) day = day.withUpcoming(YoinEchoes.upcoming(today, await dates.releases(order)));
  unawaited(ref.read(echoesReleaseFillerProvider).fillIfDue(active));
  return HomeEchoes(day: day, activeProfileId: active);
});
