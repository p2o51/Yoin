/// The clipboard check (docs/open-in-yoin.md, HarmonyOS): reading the
/// pasteboard needs the restricted READ_PASTEBOARD, so Yoin never reads it on
/// its own (owner 2026-12-03). Each time Yoin comes to the front it asks only
/// what needs no permission — the pasteboard's change count and whether it
/// holds a URL — and, for a new clip with a link in it, offers the Paste card:
/// the system's PasteButton reads the clip on the user's tap, as iOS's
/// PasteButton does. A music link then becomes the Open in Yoin card; any
/// other text says "No music link found" for a moment.
///
/// Never under the first-run landing, never before the first account, never
/// with the setting off or every service off. Only the change count is kept
/// (and the setting), never the clip.
library;

import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/openin/music_link.dart';
import '../data/openin/open_in_coordinator.dart';
import '../data/openin/open_in_settings.dart';
import '../landing/landing_store.dart';
import '../platform/openin/open_in_host.dart';

/// The Paste card: asking for the paste, or saying the clip held no music link.
final class PasteOffer {
  const PasteOffer(this.serial, {this.noLink = false});

  final int serial;
  final bool noLink;
}

class ClipboardLinks extends Notifier<PasteOffer?> {
  static const lastSeenChangeCountKey = 'openIn.lastSeenChangeCount';

  /// How long "No music link found" stays (iOS's 2.5 s).
  static const noLinkHold = Duration(milliseconds: 2500);

  int _serial = 0;
  bool _checking = false;
  final _holds = <bool Function()>{};

  /// While [held] says so the card stays away, and a new clip isn't taken for
  /// seen: a page with a Paste key of its own (an opened Inbox picture) is in front. Returns what ends it.
  void Function() hold(bool Function() held) {
    _holds.add(held);
    return () => _holds.remove(held);
  }

  /// The clip as it is now was pasted elsewhere in Yoin: nothing to offer for it.
  Future<void> took() async {
    final host = ref.read(openInHostProvider);
    final store = ref.read(keyValueStoreProvider);
    final probe = await host.probe();
    if (probe == null || probe.changeCount < 0) return;
    await store.write(lastSeenChangeCountKey, '${probe.changeCount}');
  }

  @override
  PasteOffer? build() => null;

  /// Yoin came to the front (or started): offer the Paste card for a new clip holding a link.
  Future<void> check() async {
    if (_checking || _holds.any((held) => held())) return;
    _checking = true;
    try {
      final host = ref.read(openInHostProvider);
      if (!host.supportsPaste) return;
      final settings = ref.read(openInSettingsProvider.notifier);
      await settings.ready();
      final prefs = ref.read(openInSettingsProvider);
      if (!prefs.clipboardEnabled || prefs.enabledCount == 0) return;
      if (!await ref.read(landingStoreProvider).isDone()) return;
      if ((await ref.read(profileRepositoryProvider).profiles()).isEmpty) return;
      if (ref.read(openInCoordinatorProvider) != null) return;
      final probe = await host.probe();
      if (probe == null || !ref.mounted) return;
      final store = ref.read(keyValueStoreProvider);
      if (probe.changeCount >= 0) {
        final seen = int.tryParse(await store.read(lastSeenChangeCountKey) ?? '');
        if (seen == probe.changeCount) return;
        await store.write(lastSeenChangeCountKey, '${probe.changeCount}');
      }
      if (!probe.hasUrl || !ref.mounted) return;
      state = PasteOffer(++_serial);
    } catch (_) {
      // A check that fails offers nothing.
    } finally {
      _checking = false;
    }
  }

  /// The Paste button's text: a music link from a service that is on becomes
  /// the Open in Yoin card; anything else says so, then goes.
  Future<void> pasted(String text) async {
    final offer = state;
    if (offer == null) return;
    final link = MusicLinkParser.findFirst(text);
    if (link != null) {
      state = null;
      if (await ref.read(openInCoordinatorProvider.notifier).offerClipboard(link)) {
        unawaited(ref.read(openInSettingsProvider.notifier).setLastHandledLinkHash(openInLinkHash(link.key)));
        return;
      }
    }
    if (!ref.mounted) return;
    final shown = PasteOffer(++_serial, noLink: true);
    state = shown;
    await Future<void>.delayed(noLinkHold);
    if (ref.mounted && identical(state, shown)) state = null;
  }

  void dismiss() => state = null;
}

final clipboardLinksProvider = NotifierProvider<ClipboardLinks, PasteOffer?>(ClipboardLinks.new);
