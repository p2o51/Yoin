/// The music apps the listener's friends use (Settings › Smart assist › Magic
/// links & sharing, the landing's "What do your friends listen on?"; Android
/// FriendsAppsStore.kt). Share elsewhere puts these first, in the order they
/// were picked. Kept on this device only, beside the Magic links switches.
///
/// [FriendsAppsState.promptSeen]: the question was put to the listener — in
/// the landing, or once as a new-feature page after the update — whether they
/// answered or skipped; it is never asked again on its own.
library;

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../app/providers.dart';
import '../openin/music_link.dart';

@immutable
final class FriendsAppsState {
  const FriendsAppsState({this.apps = const [], this.promptSeen = false, this.loaded = false});

  final List<MusicLinkService> apps;
  final bool promptSeen;

  /// Read from the store (until then the defaults stand).
  final bool loaded;

  FriendsAppsState copyWith({List<MusicLinkService>? apps, bool? promptSeen, bool? loaded}) => FriendsAppsState(
    apps: apps ?? this.apps,
    promptSeen: promptSeen ?? this.promptSeen,
    loaded: loaded ?? this.loaded,
  );
}

class FriendsAppsStore extends Notifier<FriendsAppsState> {
  static const appsKey = 'openIn.friendsMusicApps';
  static const promptSeenKey = 'openIn.friendsAppsPromptSeen';

  Future<void>? _load;

  @override
  FriendsAppsState build() {
    _load = _read();
    return const FriendsAppsState();
  }

  /// Settles once the stored values are in.
  Future<void> ready() => _load ?? Future.value();

  Future<void> _read() async {
    final store = ref.read(keyValueStoreProvider);
    String? apps;
    String? seen;
    try {
      apps = await store.read(appsKey);
      seen = await store.read(promptSeenKey);
    } catch (_) {
      // Unreadable: nothing picked, never asked.
    }
    if (!ref.mounted) return;
    state = state.copyWith(apps: decode(apps), promptSeen: seen == 'true', loaded: true);
  }

  /// Kotlin enum names, comma-separated (Android's `friends_music_apps`); unknown names are dropped.
  static List<MusicLinkService> decode(String? raw) => [
    for (final name in (raw ?? '').split(','))
      ?MusicLinkService.values.where((s) => s.wire == name).firstOrNull,
  ];

  Future<void> setFriendsApps(List<MusicLinkService> apps) async {
    await ready();
    final list = <MusicLinkService>[];
    for (final a in apps) {
      if (!list.contains(a)) list.add(a);
    }
    state = state.copyWith(apps: list);
    await ref.read(keyValueStoreProvider).write(appsKey, list.isEmpty ? null : list.map((s) => s.wire).join(','));
  }

  /// Picks [service] (at the end of the order) or lets it go.
  Future<void> toggle(MusicLinkService service) async {
    await ready();
    final apps = state.apps;
    await setFriendsApps(apps.contains(service) ? [...apps.where((a) => a != service)] : [...apps, service]);
  }

  Future<void> markPromptSeen() async {
    await ready();
    if (state.promptSeen) return;
    state = state.copyWith(promptSeen: true);
    await ref.read(keyValueStoreProvider).write(promptSeenKey, 'true');
  }
}

final friendsAppsProvider = NotifierProvider<FriendsAppsStore, FriendsAppsState>(FriendsAppsStore.new);

/// Whether the new-feature page asks now: an install that has been through
/// the landing (or skipped it as an existing user), with no friends' apps
/// chosen and the question never put, and no landing on screen.
bool shouldAskFriendsApps({required bool landingDone, required bool landingShowing, required FriendsAppsState store}) =>
    landingDone && !landingShowing && !store.promptSeen && store.apps.isEmpty;
