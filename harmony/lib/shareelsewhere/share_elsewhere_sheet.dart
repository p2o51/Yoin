/// Long-press Share (docs/share-elsewhere.md; Android ShareElsewhereLaunch.kt,
/// ShareElsewhereActivity.kt): opens the panel over whatever is on screen as a
/// modal sheet of the app's navigator, so it outlives the song sheet that
/// opened it. Plain Share stays as it was. Not offered for playlists (a
/// private list has no counterpart elsewhere) or the picture shares.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../data/openin/music_link.dart';
import '../data/openin/open_in_coordinator.dart';
import '../data/openin/open_in_settings.dart';
import '../data/shareelsewhere/aggregate_link_client.dart';
import '../data/shareelsewhere/friends_apps_store.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../data/shareelsewhere/share_elsewhere_searcher.dart';
import '../data/shareelsewhere/share_elsewhere_session.dart';
import '../nowplaying/haptics.dart';
import '../platform/browser/url_opener.dart';
import '../platform/share/text_share.dart';
import '../shell/bar_suppression.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import 'share_elsewhere_panel.dart';
import 'share_elsewhere_parts.dart';
import 'share_elsewhere_repick.dart';
import 'share_elsewhere_strings.dart';

/// song.link's client: one per app, so a retired API stays retired.
final aggregateLinkClientProvider = Provider<AggregateLinkClient>(
  (ref) => OdesliHttpClient(ref.watch(musicLinkHttpClientProvider)),
);

abstract final class ShareElsewhere {
  /// [provider]'s service when it is one of the link services (that service is not searched again).
  static MusicLinkService? sourceService(String? provider) => switch (provider) {
    MediaId.providerSpotify => MusicLinkService.spotify,
    MediaId.providerAppleMusic => MusicLinkService.appleMusic,
    _ => null,
  };

  /// "Apple Music", or the server's own name for a Subsonic library ("Lyra").
  static Future<String?> sourceName(ProviderContainer container, String? provider) async {
    switch (provider) {
      case MediaId.providerSpotify:
        return 'Spotify';
      case MediaId.providerAppleMusic:
        return 'Apple Music';
    }
    try {
      return (await container.read(profileRepositoryProvider).activeProfile())?.displayName;
    } catch (_) {
      return null;
    }
  }

  /// A song as the panel's subject: [coverUrl] as shown, [webLink] its Apple Music page when it has one.
  static Future<ShareSubject> trackSubject(
    ProviderContainer container,
    Track track, {
    String? coverUrl,
    String? webLink,
  }) async => ShareSubject(
    kind: ShareKind.track,
    title: track.title ?? '',
    artist: track.artist,
    album: track.album,
    durationSec: track.durationSec,
    year: track.year,
    coverUrl: coverUrl,
    sourceName: await sourceName(container, track.id.provider),
    sourceService: sourceService(track.id.provider),
    sourceUrl: webLink,
  );

  static Future<ShareSubject> albumSubject(
    ProviderContainer container, {
    required MediaId id,
    required String name,
    String? artist,
    int? year,
    int? trackCount,
    String? coverUrl,
    String? webLink,
  }) async => ShareSubject(
    kind: ShareKind.album,
    title: name,
    artist: artist,
    year: year,
    trackCount: trackCount,
    coverUrl: coverUrl,
    sourceName: await sourceName(container, id.provider),
    sourceService: sourceService(id.provider),
    sourceUrl: webLink,
  );

  static Future<ShareSubject> artistSubject(
    ProviderContainer container, {
    required MediaId id,
    required String name,
    String? coverUrl,
    String? webLink,
  }) async => ShareSubject(
    kind: ShareKind.artist,
    title: name,
    coverUrl: coverUrl,
    sourceName: await sourceName(container, id.provider),
    sourceService: sourceService(id.provider),
    sourceUrl: webLink,
  );

  /// Builds the session for [subject] (the services on in Magic links &
  /// sharing, the friends' apps first) and raises the panel over [navigator].
  /// A subject without a title opens nothing.
  static Future<void> open(NavigatorState navigator, ProviderContainer container, ShareSubject subject) async {
    if (subject.title.trim().isEmpty) return;
    YoinHaptics.longPress();
    final session = await createSession(container, subject);
    if (!navigator.mounted) {
      session.close();
      return;
    }
    await showModalBottomSheet<void>(
      context: navigator.context,
      isScrollControlled: true,
      useSafeArea: false,
      showDragHandle: false,
      backgroundColor: Theme.of(navigator.context).colorScheme.surfaceContainerLow,
      builder: (_) => ChromeBarSuppression(child: ShareElsewhereSheet(session: session)),
    );
  }

  /// The session [open] raises: the enabled services less the subject's own,
  /// friends first; Apple Music searched when an Apple Music account names a
  /// token service; song.link for everything else.
  static Future<ShareElsewhereSession> createSession(ProviderContainer container, ShareSubject subject) async {
    await container.read(openInSettingsProvider.notifier).ready();
    await container.read(friendsAppsProvider.notifier).ready();
    final settings = container.read(openInSettingsProvider);
    final friends = container.read(friendsAppsProvider).apps;
    final catalog = container.read(appleMusicCatalogReaderProvider);
    final appleAvailable = await catalog.available();
    final storefront = shareRegionStorefront();
    final searcher = NetworkShareElsewhereSearcher(
      client: container.read(musicLinkHttpClientProvider),
      lookup: container.read(musicLinkLookupProvider),
      storefront: storefront,
      appleCatalog: appleAvailable ? (segments, query) => catalog.read(segments, query: query) : null,
    );
    final enabled = {
      for (final s in MusicLinkService.values)
        if (settings.isServiceEnabled(s)) s,
    };
    return ShareElsewhereSession(
      subject: subject,
      services: ShareElsewhereServices.forSubject(subject, enabled, friends),
      friends: friends.toSet(),
      searcher: searcher,
      aggregate: container.read(aggregateLinkClientProvider),
      region: shareRegion(),
      storefront: storefront,
    )..start();
  }
}

/// The open panel: owns [session] (closed with the sheet), wires the actions
/// to Share Kit, the clipboard and the browser, and raises the re-pick sheet.
class ShareElsewhereSheet extends ConsumerStatefulWidget {
  const ShareElsewhereSheet({super.key, required this.session});

  final ShareElsewhereSession session;

  @override
  ConsumerState<ShareElsewhereSheet> createState() => _ShareElsewhereSheetState();
}

class _ShareElsewhereSheetState extends ConsumerState<ShareElsewhereSheet> {
  late final ShareElsewhereActions _actions;
  bool _copied = false;
  Timer? _copiedTimer;

  ShareElsewhereSession get _session => widget.session;

  @override
  void initState() {
    super.initState();
    final subject = _session.subject;
    _actions = ShareElsewhereActions(
      onShare: (c) => _send(ShareElsewhereServices.shareText(c.title, c.artist, c.url), c.title),
      onShareAggregate: (url) => _send(ShareElsewhereServices.shareText(subject.title, subject.artist, url), subject.title),
      onCopy: _copy,
      onOpen: (url) {
        final uri = Uri.tryParse(url);
        if (uri != null) unawaited(ref.read(urlOpenerProvider).open(uri));
      },
      onRetry: _session.retry,
      onSearch: _session.search,
      onShareTextOnly: () => _send(ShareElsewhereServices.shareText(subject.title, subject.artist, null), subject.title),
      onRepick: _repick,
      onSearchService: _session.searchService,
      onPick: _session.pick,
    );
  }

  @override
  void dispose() {
    _copiedTimer?.cancel();
    _session.close();
    _session.state.dispose();
    super.dispose();
  }

  void _send(String text, String title) => unawaited(ref.read(textShareProvider).shareText(text, title: title));

  Future<void> _copy(String url) async {
    await copyShareLink(url);
    if (!mounted) return;
    YoinHaptics.confirm();
    setState(() => _copied = true);
    _copiedTimer?.cancel();
    _copiedTimer = Timer(const Duration(milliseconds: ShareElsewhereTokens.copiedMs), () {
      if (mounted) setState(() => _copied = false);
    });
  }

  /// A card's 搜索: a second sheet over the panel, for that service alone.
  Future<void> _repick(MusicLinkService service) async {
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      showDragHandle: false,
      backgroundColor: Theme.of(context).colorScheme.surfaceContainerLow,
      builder: (sheetContext) => ValueListenableBuilder(
        valueListenable: _session.state,
        builder: (sheetContext, state, _) => Padding(
          padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(sheetContext).bottom),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const ShareSheetHandle(),
              Flexible(
                child: RepickContent(
                  service: service,
                  state: state,
                  onSearch: (q) => _session.searchService(service, q),
                  onPick: (c) {
                    _session.pick(service, c);
                    Navigator.of(sheetContext).pop();
                  },
                  onRetry: () => _session.retry(service),
                  bottomPadding: MediaQuery.paddingOf(sheetContext).bottom,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final media = MediaQuery.of(context);
    final height = media.size.height * ShareElsewhereTokens.sheetHeightFraction;
    // Clear the status bar only where the sheet's top has slid under it.
    final clearance = (media.padding.top - (media.size.height - height)).clamp(0.0, media.padding.top);
    final strings = ShareElsewhereStrings.of(context);
    final scheme = Theme.of(context).colorScheme;
    return SizedBox(
      height: height,
      child: Padding(
        padding: EdgeInsets.only(top: clearance, bottom: media.viewInsets.bottom),
        child: Stack(
          children: [
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const ShareSheetHandle(),
                Expanded(
                  child: ValueListenableBuilder(
                    valueListenable: _session.state,
                    builder: (context, state, _) =>
                        ShareElsewhereContent(state: state, actions: _actions, bottomPadding: media.padding.bottom),
                  ),
                ),
              ],
            ),
            // HarmonyOS confirms no copy itself: the panel says it (as Android does below 13).
            Positioned(
              left: 0,
              right: 0,
              bottom: media.padding.bottom + ShareElsewhereTokens.inset,
              child: IgnorePointer(
                child: Center(
                  child: _CopiedPill(visible: _copied, text: strings.copied, scheme: scheme),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _CopiedPill extends StatefulWidget {
  const _CopiedPill({required this.visible, required this.text, required this.scheme});

  final bool visible;
  final String text;
  final ColorScheme scheme;

  @override
  State<_CopiedPill> createState() => _CopiedPillState();
}

class _CopiedPillState extends State<_CopiedPill> with SingleTickerProviderStateMixin {
  late final SpringValue _alpha = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_CopiedPill old) {
    super.didUpdateWidget(old);
    _alpha.animateTo(widget.visible ? 1 : 0);
  }

  @override
  void dispose() {
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Semantics(
    liveRegion: true,
    child: AnimatedBuilder(
      animation: _alpha.animation,
      builder: (context, child) => Opacity(opacity: _alpha.value.clamp(0.0, 1.0), child: child),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
        decoration: ShapeDecoration(color: widget.scheme.inverseSurface, shape: const StadiumBorder()),
        child: Text(
          widget.text,
          style: Theme.of(context).textTheme.labelLarge!.copyWith(color: widget.scheme.onInverseSurface),
        ),
      ),
    ),
  );
}
