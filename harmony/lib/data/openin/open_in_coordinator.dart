/// "Open in Yoin" (share target) and the clipboard prompt behind one router
/// (docs/open-in-yoin.md; Android OpenInCoordinator): by default a link
/// targets the account in use ([OpenInHit] on the link's service, else
/// [OpenInFound] there), and the card's Split Button menu switches to any
/// other account. Holds no clipboard text: [offerClipboard] gets the parsed
/// link only, and nothing here is written anywhere.
library;

import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:http/http.dart' as http;

import '../../app/providers.dart';
import '../applemusic/apple_music_source.dart' show AppleMusicApi, AppleMusicDeveloperTokenProvider;
import '../applemusic/yoin_token_service.dart';
import '../model/model.dart';
import '../profile/profile.dart';
import 'music_link.dart';
import 'music_link_metadata.dart';
import 'music_link_resolver.dart';
import 'open_in_matcher.dart';
import 'open_in_routing.dart';
import 'open_in_settings.dart';

/// One account offered in the card's Split Button menu.
final class OpenInAccountChoice {
  const OpenInAccountChoice({
    required this.profileId,
    required this.displayName,
    required this.provider,
    required this.isCurrent,
    required this.directOpen,
  });

  final String profileId;
  final String displayName;
  final String provider;
  final bool isCurrent;
  final bool directOpen;
}

/// The card (OpenInPrompt). [link] is the link as offered, then as followed
/// once a short link's target is known ([resolved]). [metadata] arrives a
/// beat later, or never: the card keeps its plain line until then.
final class OpenInPrompt {
  OpenInPrompt({
    required this.serial,
    required this.link,
    required this.target,
    this.metadata,
    bool? resolved,
    this.accounts = const [],
    this.fromShare = false,
  }) : resolved = resolved ?? link.kind != MusicLinkKind.shortLink;

  final int serial;
  final MusicLink link;
  final OpenInTarget target;
  final MusicLinkMetadata? metadata;
  final bool resolved;

  /// The target account first, then the rest.
  final List<OpenInAccountChoice> accounts;
  final bool fromShare;

  bool get hit => target is OpenInHit;

  OpenInPrompt copyWith({
    MusicLink? link,
    OpenInTarget? target,
    MusicLinkMetadata? metadata,
    bool? resolved,
    List<OpenInAccountChoice>? accounts,
  }) => OpenInPrompt(
    serial: serial,
    link: link ?? this.link,
    target: target ?? this.target,
    metadata: metadata ?? this.metadata,
    resolved: resolved ?? this.resolved,
    accounts: accounts ?? this.accounts,
    fromShare: fromShare,
  );
}

/// What the shell does next, from a share or a tapped card.
sealed class OpenInRequest {
  const OpenInRequest();
}

/// Open [link] on [target]'s account, switching to it first if another is in use.
final class OpenInOpenHit extends OpenInRequest {
  const OpenInOpenHit(this.link, this.target);

  final MusicLink link;
  final OpenInHit target;
}

/// Switch to [target]'s account if needed and open Search pre-filled with
/// [query] (the catalogue where the service has one). [metadata] ranks the
/// results and pins the original as the best one.
final class OpenInSearchTarget extends OpenInRequest {
  const OpenInSearchTarget(this.target, this.query, {this.metadata, this.unresolvedLink});

  final OpenInFound target;
  final String query;
  final MusicLinkMetadata? metadata;

  /// The link when nothing could be read off it: Search offers to open it in the browser.
  final MusicLink? unresolvedLink;
}

/// Shared text that holds no music link: Search with it.
final class OpenInSearchLibrary extends OpenInRequest {
  const OpenInSearchLibrary(this.query);

  final String query;
}

class _FillSession {
  _FillSession(this.serial);

  final int serial;
  final resolve = Completer<MusicLink?>();
  final metadata = Completer<MusicLinkMetadata?>();

  void finish() {
    if (!resolve.isCompleted) resolve.complete(null);
    if (!metadata.isCompleted) metadata.complete(null);
  }
}

/// The card's state is this notifier's: null = no card.
class OpenInCoordinator extends Notifier<OpenInPrompt?> {
  static const tapResolveWait = Duration(milliseconds: 2500);
  static const tapMetadataWait = Duration(milliseconds: 1500);
  static const maxQueryLength = 200;

  // A share that arrives before the shell listens (a cold start, the landing) waits for it in [_waiting]. Broadcast,
  // not single-subscription: the shell's host can be built again (a HarmonyOS PC window's caption turning on
  // rebuilds the app's chrome), and a single-subscription stream can't be listened to a second time ("Bad state:
  // Stream has already been listened to" grey-screened the app on the MateBook, 12-15).
  late final _requests = StreamController<OpenInRequest>.broadcast(onListen: _flushWaiting);
  final _waiting = <OpenInRequest>[];
  int _serial = 0;
  _FillSession? _fill;

  @override
  OpenInPrompt? build() {
    ref.onDispose(() {
      _fill?.finish();
      unawaited(_requests.close());
    });
    return null;
  }

  /// What the shell does next, for the shell's host (one at a time; a rebuilt host listens again).
  Stream<OpenInRequest> get requests => _requests.stream;

  void _request(OpenInRequest request) {
    if (_requests.hasListener) {
      _requests.add(request);
    } else {
      _waiting.add(request);
    }
  }

  void _flushWaiting() {
    final waiting = List.of(_waiting);
    _waiting.clear();
    waiting.forEach(_requests.add);
  }

  MusicLinkLookup get _lookup => ref.read(musicLinkLookupProvider);

  Future<List<Profile>> _profiles() => ref.read(profileRepositoryProvider).profiles();

  Future<String?> _activeProfileId() async => (await ref.read(profileRepositoryProvider).activeProfile())?.id;

  Future<bool> _serviceEnabled(MusicLinkService service) async {
    final settings = ref.read(openInSettingsProvider.notifier);
    await settings.ready();
    return ref.read(openInSettingsProvider).isServiceEnabled(service);
  }

  /// Show the card for [link] (read off the clipboard). False when there is no
  /// account to open or search it in, or when its service is turned off:
  /// nothing is shown, and the caller doesn't count it as offered.
  Future<bool> offerClipboard(MusicLink link) async {
    if (!await _serviceEnabled(link.service)) return false;
    return _showPrompt(link, fromShare: false);
  }

  Future<bool> _showPrompt(MusicLink link, {required bool fromShare}) async {
    final accounts = await _profiles();
    final activeId = await _activeProfileId();
    if (!ref.mounted) return false;
    final target = OpenInRouting.route(link, accounts, activeId);
    if (target == null) return false;
    final prompt = OpenInPrompt(
      serial: ++_serial,
      link: link,
      target: target,
      accounts: _accountChoices(link, accounts, target.profileId),
      fromShare: fromShare,
    );
    _fill?.finish();
    final session = _fill = _FillSession(prompt.serial);
    state = prompt;
    unawaited(_fillPrompt(prompt, accounts, session));
    return true;
  }

  /// The card's way to its link's target and title: the short link followed, then what it names.
  Future<void> _fillPrompt(OpenInPrompt prompt, List<Profile> initialProfiles, _FillSession session) async {
    try {
      final resolved = await _lookup.resolve(prompt.link);
      if (!session.resolve.isCompleted) session.resolve.complete(resolved);
      final effective = resolved ?? prompt.link;
      List<Profile> profiles;
      try {
        profiles = await _profiles();
      } catch (_) {
        profiles = initialProfiles;
      }
      if (!ref.mounted) return;
      _update(prompt.serial, (current) {
        final target = OpenInRouting.route(effective, profiles, current.target.profileId) ?? current.target;
        return current.copyWith(
          link: effective,
          resolved: true,
          target: target,
          accounts: _accountChoices(effective, profiles, target.profileId),
        );
      });
      final metadata = resolved == null ? null : await _lookup.metadata(resolved);
      if (!session.metadata.isCompleted) session.metadata.complete(metadata);
      if (metadata == null || !ref.mounted) return;
      _update(prompt.serial, (current) => current.copyWith(metadata: metadata));
    } catch (_) {
      // A failed read leaves the plain line.
    } finally {
      session.finish();
    }
  }

  List<OpenInAccountChoice> _accountChoices(MusicLink link, List<Profile> profiles, String currentProfileId) {
    final ordered = [
      ...profiles.where((p) => p.id == currentProfileId),
      ...profiles.where((p) => p.id != currentProfileId),
    ];
    return [
      for (final p in ordered)
        OpenInAccountChoice(
          profileId: p.id,
          displayName: p.displayName,
          provider: p.provider,
          isCurrent: p.id == currentProfileId,
          directOpen: OpenInRouting.routeToProfile(link, p) is OpenInHit,
        ),
    ];
  }

  void _update(int serial, OpenInPrompt Function(OpenInPrompt) change) {
    final current = state;
    if (current != null && current.serial == serial) state = change(current);
  }

  /// The Split Button's main action: the card's default account. The card goes either way.
  Future<void> accept() async {
    final prompt = state;
    if (prompt != null) await _execute(prompt, null);
  }

  /// The Split Button menu's account [profileId].
  Future<void> acceptProfile(String profileId) async {
    final prompt = state;
    if (prompt != null) await _execute(prompt, profileId);
  }

  Future<void> _execute(OpenInPrompt prompt, String? expectedProfileId) async {
    state = null;
    final session = _fill?.serial == prompt.serial ? _fill : null;
    _fill = null;
    MusicLink? link;
    if (prompt.resolved) {
      link = prompt.link;
    } else {
      final pending = session?.resolve.future ?? _lookup.resolve(prompt.link);
      link = await pending.timeout(tapResolveWait, onTimeout: () => null);
    }
    final available = await _profiles();
    if (!ref.mounted) return;
    if (link == null) {
      // A short link that led nowhere: Search, empty, offering the link in the browser.
      OpenInTarget? fallback;
      if (expectedProfileId != null) {
        final chosen = available.where((p) => p.id == expectedProfileId).firstOrNull;
        fallback = chosen == null ? null : OpenInRouting.routeToProfile(prompt.link, chosen);
      } else {
        fallback =
            OpenInRouting.route(prompt.link, available, prompt.target.profileId) ??
            OpenInRouting.route(prompt.link, available, await _activeProfileId());
      }
      final target = prompt.target;
      if (fallback is OpenInFound) {
        _request(OpenInSearchTarget(fallback, '', unresolvedLink: prompt.link));
      } else if (fallback == null && target is OpenInFound && available.any((p) => p.id == target.profileId)) {
        _request(OpenInSearchTarget(target, '', unresolvedLink: prompt.link));
      }
      return;
    }
    OpenInTarget? target;
    if (expectedProfileId != null) {
      final chosen = available.where((p) => p.id == expectedProfileId).firstOrNull;
      if (chosen == null) return;
      target = OpenInRouting.routeToProfile(link, chosen);
    } else {
      target =
          OpenInRouting.route(link, available, prompt.target.profileId) ??
          OpenInRouting.route(link, available, await _activeProfileId());
      if (target == null) return;
    }
    switch (target) {
      case OpenInHit():
        _request(OpenInOpenHit(link, target));
      case OpenInFound():
        final metadata =
            prompt.metadata ??
            await (session?.metadata.future ?? _lookup.metadata(link)).timeout(
              tapMetadataWait,
              onTimeout: () => null,
            );
        if (!ref.mounted) return;
        final query = OpenInMatcher.searchKeyword(metadata) ?? OpenInMatcher.offlineKeywordFromLink(link) ?? '';
        _request(
          OpenInSearchTarget(target, query, metadata: metadata, unresolvedLink: query.isEmpty ? link : null),
        );
    }
  }

  /// The card's ✕, or its time running out.
  void dismiss() {
    _fill?.finish();
    _fill = null;
    state = null;
  }

  /// Text shared to Yoin. A music link shows the card with its account
  /// switcher; other text (or a dead short link with text around it) goes into Search.
  Future<void> offerShared(String text) async {
    final trimmed = text.trim();
    if (trimmed.isEmpty) return;
    final found = MusicLinkParser.findFirst(trimmed);
    // A service turned off: its link is left alone, as one that led nowhere (the rest is searched).
    if (found != null && !await _serviceEnabled(found.service)) {
      _searchRequest(trimmed, found);
      return;
    }
    if (found != null) {
      final resolved = found.needsRedirectResolution ? await _lookup.resolve(found) : found;
      if (!ref.mounted) return;
      if (resolved != null) {
        await _showPrompt(resolved, fromShare: true);
        return;
      }
    }
    _searchRequest(trimmed, found);
  }

  /// Search with [text] minus a link that led nowhere; nothing when only that link was shared.
  void _searchRequest(String text, MusicLink? deadLink) {
    var query = deadLink == null ? text : text.replaceAll(deadLink.url, ' ');
    query = query.replaceAll(RegExp(r'\s+'), ' ').trim();
    if (query.length > maxQueryLength) query = query.substring(0, maxQueryLength);
    if (query.isNotEmpty) _request(OpenInSearchLibrary(query));
  }
}

final openInCoordinatorProvider = NotifierProvider<OpenInCoordinator, OpenInPrompt?>(OpenInCoordinator.new);

/// The HTTP client music links are read with: its own, so no account's
/// headers ride along; tests override it with a mock.
final musicLinkHttpClientProvider = Provider<http.Client>((ref) {
  final client = http.Client();
  ref.onDispose(client.close);
  return client;
});

/// Apple Music's public catalog read with Yoin's developer token alone (no
/// Music User Token), whose service an Apple Music account names
/// (docs/applemusic.md): the account in use if it is one, else the first.
/// Open in Yoin reads links with it; Share elsewhere searches with it.
final class AppleMusicCatalogReader {
  AppleMusicCatalogReader(this._ref, this._client);

  final Ref _ref;
  final http.Client _client;
  AppleMusicApi? _api;
  String? _apiEndpoint;

  Future<AppleMusicCredentials?> _credentials() async {
    final repo = _ref.read(profileRepositoryProvider);
    final profiles = await repo.profiles();
    final active = (await repo.activeProfile())?.id;
    final apple = [
      ...profiles.where((p) => p.id == active && p.provider == MediaId.providerAppleMusic),
      ...profiles.where((p) => p.id != active && p.provider == MediaId.providerAppleMusic),
    ];
    for (final profile in apple) {
      final credentials = await repo.credentials(profile.id);
      if (credentials is AppleMusicCredentials) return credentials;
    }
    return null;
  }

  /// Whether an Apple Music account on this device names a token service.
  Future<bool> available() async {
    try {
      return await _credentials() != null;
    } catch (_) {
      return false;
    }
  }

  /// One catalog request (`/v1/catalog/…`), or null when there is no token service.
  Future<Map<String, dynamic>?> read(List<String> segments, {Map<String, String> query = const {}}) async {
    final credentials = await _credentials();
    if (credentials == null) return null;
    if (_api == null || _apiEndpoint != credentials.endpoint) {
      final tokens = isYoinAppleMusicTokenService(credentials.endpoint)
          ? _ref.read(yoinAppleMusicTokensProvider)
          : AppleMusicDeveloperTokenProvider(credentials.endpoint, client: _client);
      _apiEndpoint = credentials.endpoint;
      _api = AppleMusicApi(
        developerToken: tokens.token,
        // A catalog read never sends the user's token.
        musicUserToken: () => null,
        client: _client,
        timeout: MusicLinkResolver.defaultTimeout,
        onDeveloperTokenRejected: tokens.reject,
      );
    }
    return _api!.resourcePage(segments, personal: false, query: query);
  }
}

final appleMusicCatalogReaderProvider = Provider<AppleMusicCatalogReader>(
  (ref) => AppleMusicCatalogReader(ref, ref.watch(musicLinkHttpClientProvider)),
);

/// Reads music links without login; Apple Music's catalog through [appleMusicCatalogReaderProvider].
final musicLinkLookupProvider = Provider<MusicLinkLookup>((ref) {
  final client = ref.watch(musicLinkHttpClientProvider);
  final catalog = ref.watch(appleMusicCatalogReaderProvider);
  return MusicLinkResolver(client: client, appleMusicCatalog: (segments) => catalog.read(segments));
});
