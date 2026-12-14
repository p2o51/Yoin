/// Settings › Magic links & sharing (docs/open-in-yoin.md; Android
/// OpenInSettingsStore): whether the clipboard is checked for music links (on
/// by default) and the services whose links are left alone (none by default,
/// kept by their Kotlin enum name so a service added later starts on). Also
/// what the clipboard check remembers between returns: a hash of the last
/// link it offered, never the clip. Kept on this device only; not synced.
library;

import 'dart:convert';

import 'package:crypto/crypto.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../app/providers.dart';
import 'music_link.dart';

final class OpenInSettingsState {
  const OpenInSettingsState({this.clipboardEnabled = true, this.disabledServices = const {}, this.loaded = false});

  final bool clipboardEnabled;

  /// [MusicLinkService.wire] names turned off.
  final Set<String> disabledServices;

  /// Read from the store (until then the defaults stand).
  final bool loaded;

  bool isServiceEnabled(MusicLinkService service) => !disabledServices.contains(service.wire);

  /// How many of the services are on (Smart assist's row summary).
  int get enabledCount => MusicLinkService.values.where(isServiceEnabled).length;

  OpenInSettingsState copyWith({bool? clipboardEnabled, Set<String>? disabledServices, bool? loaded}) =>
      OpenInSettingsState(
        clipboardEnabled: clipboardEnabled ?? this.clipboardEnabled,
        disabledServices: disabledServices ?? this.disabledServices,
        loaded: loaded ?? this.loaded,
      );
}

class OpenInSettings extends Notifier<OpenInSettingsState> {
  static const clipboardKey = 'openIn.clipboardEnabled';
  static const disabledServicesKey = 'openIn.disabledLinkServices';
  static const lastHandledHashKey = 'openIn.lastHandledLinkHash';

  Future<void>? _load;

  @override
  OpenInSettingsState build() {
    _load = _read();
    return const OpenInSettingsState();
  }

  /// Settles once the stored values are in.
  Future<void> ready() => _load ?? Future.value();

  Future<void> _read() async {
    final store = ref.read(keyValueStoreProvider);
    String? clipboard;
    String? disabled;
    try {
      clipboard = await store.read(clipboardKey);
      disabled = await store.read(disabledServicesKey);
    } catch (_) {
      // Unreadable: the defaults stand.
    }
    if (!ref.mounted) return;
    Set<String> off = const {};
    if (disabled != null) {
      try {
        final list = jsonDecode(disabled);
        if (list is List) off = {for (final e in list) if (e is String) e};
      } on FormatException {
        off = const {};
      }
    }
    state = state.copyWith(clipboardEnabled: clipboard != 'false', disabledServices: off, loaded: true);
  }

  Future<void> setClipboardEnabled(bool value) async {
    // After the stored values: the read in flight would put the old one back.
    await ready();
    state = state.copyWith(clipboardEnabled: value);
    await ref.read(keyValueStoreProvider).write(clipboardKey, value ? null : 'false');
  }

  /// [service]'s links read (true) or left alone (false).
  Future<void> setServiceEnabled(MusicLinkService service, bool value) async {
    await ready();
    final next = {...state.disabledServices};
    value ? next.remove(service.wire) : next.add(service.wire);
    state = state.copyWith(disabledServices: next);
    final sorted = next.toList()..sort();
    await ref.read(keyValueStoreProvider).write(disabledServicesKey, next.isEmpty ? null : jsonEncode(sorted));
  }

  Future<String?> lastHandledLinkHash() async {
    try {
      return await ref.read(keyValueStoreProvider).read(lastHandledHashKey);
    } catch (_) {
      return null;
    }
  }

  Future<void> setLastHandledLinkHash(String hash) => ref.read(keyValueStoreProvider).write(lastHandledHashKey, hash);
}

final openInSettingsProvider = NotifierProvider<OpenInSettings, OpenInSettingsState>(OpenInSettings.new);

/// SHA-256 of [value] in hex: what is remembered of a handled link (ClipboardLinkGate.hash).
String openInLinkHash(String value) => sha256.convert(utf8.encode(value)).toString();
