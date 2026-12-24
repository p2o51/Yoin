import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/openin/music_link.dart';
import '../data/openin/music_link_metadata.dart';
import '../data/openin/open_in_coordinator.dart';
import '../data/openin/open_in_matcher.dart';
import '../data/openin/open_in_routing.dart';
import '../data/source/music_source.dart';
import '../detail/detail_routes.dart';
import '../home/home_edit.dart';
import '../launch/launch_splash.dart';
import '../library/library_search.dart';
import '../memories/memories_reveal_scope.dart';
import '../nowplaying/overlay_controller.dart';
import '../platform/openin/open_in_host.dart';
import '../settings/account_switch.dart';
import '../shell/desktop_shortcuts.dart' show openLibrarySearchShortcut;
import '../shell/shell_state.dart';
import '../ui/adaptive/edge_split.dart';
import '../data/inbox/inbox_audio_files.dart';
import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../inbox/image/inbox_image_keep.dart';
import '../inbox/inbox_strings.dart';
import '../playback/playback_controller.dart';
import '../inbox/inbox_texts.dart';
import '../inbox/share_receipt.dart';
import 'clipboard_links.dart';
import 'open_in_card.dart';
import 'paste_offer_card.dart';

/// Open in Yoin over the whole window (main.dart), above the shell's bar like
/// the Continue On card (docs/open-in-yoin.md; Android YoinNavHost's open-in
/// block): the card and the Paste card, text shared to Yoin, the clipboard
/// check each time Yoin comes to the front, and what a tapped card asks for —
///
/// - a hit opens the album / artist / playlist on the link's account
///   (switching to it first), a song its album;
/// - a found link opens Search pre-filled, in the catalogue where the account
///   has one, ranking the results against what the link named;
/// - shared text without a link searches with it.
///
/// A full-window player, Home's edit mode and Memories give way first.
class OpenInCardHost extends ConsumerStatefulWidget {
  const OpenInCardHost({super.key});

  @override
  ConsumerState<OpenInCardHost> createState() => _OpenInCardHostState();
}

class _OpenInCardHostState extends ConsumerState<OpenInCardHost> {
  final _subscriptions = <StreamSubscription<Object?>>[];
  AppLifecycleListener? _lifecycle;

  @override
  void initState() {
    super.initState();
    final host = ref.read(openInHostProvider);
    final coordinator = ref.read(openInCoordinatorProvider.notifier);
    _subscriptions
      ..add(coordinator.requests.listen((r) => unawaited(_handle(r))))
      // Share to Yoin saves to the Inbox (YOI-46): the receipt offers Open in Yoin (the card) after.
      ..add(host.shared.listen((text) => unawaited(_shareToInbox(text))))
      ..add(host.sharedFiles.listen((files) => unawaited(_shareFilesToInbox(files))))
      ..add(host.pasted.listen((text) => unawaited(ref.read(clipboardLinksProvider.notifier).pasted(text))));
    unawaited(host.ready());
    _lifecycle = AppLifecycleListener(onResume: _checkClipboard);
    WidgetsBinding.instance.addPostFrameCallback((_) => _checkClipboard());
  }

  /// Text shared to Yoin kept in the Inbox, its receipt over the app (a cold start's waits for the navigator).
  Future<void> _shareToInbox(String text) async {
    LaunchSplash.onCovered();
    final navigator = await _navigatorContext();
    if (navigator == null || !navigator.mounted || !mounted) {
      // No window to show a receipt in: the card, as before.
      await ref.read(openInCoordinatorProvider.notifier).offerShared(text);
      return;
    }
    _clearCovering();
    await showShareToInboxSheet(navigator, ProviderScope.containerOf(context, listen: false), text);
  }

  /// Audio files and pictures shared to Yoin (already copied in by the platform) kept in the Inbox.
  Future<void> _shareFilesToInbox(SharedFiles shared) async {
    LaunchSplash.onCovered();
    final navigator = await _navigatorContext();
    if (navigator == null || !navigator.mounted || !mounted) return;
    final zh = Localizations.maybeLocaleOf(navigator)?.languageCode == 'zh';
    // Pictures (YOI-97): kept at once, each an image entry whose songs are found in the background.
    final pictures = [for (final f in shared.files) if (isSharedImage(f)) f];
    if (pictures.isNotEmpty) {
      final result = await keepInboxImages(
        ref.read(inboxImagesProvider),
        pictures,
        origin: InboxOrigin.shared,
        appName: inboxAppName(shared.appBundle, zh: zh),
      );
      if (mounted && navigator.mounted) showImagesKept(ref, navigator, result);
    }
    final files = [for (final f in shared.files) if (!isSharedImage(f)) ?SharedAudio.fromMap(f)];
    if (files.isEmpty || !navigator.mounted || !mounted) return;
    _clearCovering();
    await showShareFilesToInboxSheet(
      navigator,
      ProviderScope.containerOf(context, listen: false),
      files,
      appName: inboxAppName(shared.appBundle, zh: zh),
    );
  }

  /// The card's 加入收件箱: the song or album kept instead of opened, the card gone, Undo in the snackbar.
  Future<void> _addToInbox(OpenInPrompt prompt) async {
    final meta = prompt.metadata;
    if (meta == null || !openInCanAddToInbox(prompt)) return;
    final strings = InboxStrings.of(context);
    final kind = prompt.link.kind == MusicLinkKind.album ? InboxKind.album : InboxKind.song;
    ref.read(openInCoordinatorProvider.notifier).dismiss();
    final coordinator = ref.read(inboxCoordinatorProvider);
    final result = await coordinator.add(
      InboxDraft(
        kind: kind,
        title: meta.title!.trim(),
        artist: meta.artist?.trim() ?? '',
        album: kind == InboxKind.song ? meta.album : null,
        artworkUrl: meta.artworkUrl,
        isrc: meta.isrc,
        durationSec: meta.durationSec,
        origin: prompt.fromShare ? InboxOrigin.shared : InboxOrigin.link,
        originService: prompt.link.service.wire,
        linkUrl: prompt.link.canonicalUrl,
      ),
    );
    if (!mounted) return;
    ref
        .read(playbackControllerProvider.notifier)
        .showMessage(
          result.wasListed ? strings.quickAddMoved : strings.cardAdded,
          actionLabel: strings.undo,
          onAction: () => unawaited(coordinator.undo(result)),
        );
  }

  void _checkClipboard() {
    if (mounted) unawaited(ref.read(clipboardLinksProvider.notifier).check());
  }

  @override
  void dispose() {
    for (final s in _subscriptions) {
      unawaited(s.cancel());
    }
    _lifecycle?.dispose();
    super.dispose();
  }

  // ---------------------------------------------------------------- requests

  Future<void> _handle(OpenInRequest request) async {
    switch (request) {
      case OpenInOpenHit(:final link, :final target):
        final action = OpenInRouting.hitAction(link);
        if (action == null || !await _onAccount(target.profileId)) return;
        _clearCovering();
        final navigator = await _navigatorContext();
        if (navigator == null || !navigator.mounted) return;
        switch (action.kind) {
          case OpenInHitKind.album:
            unawaited(DetailRoutes.openAlbum(navigator, action.id));
          case OpenInHitKind.artist:
            unawaited(DetailRoutes.openArtist(navigator, action.id));
          case OpenInHitKind.playlist:
            unawaited(DetailRoutes.openPlaylist(navigator, action.id));
          case OpenInHitKind.track:
            await _openTrack(action);
        }
      case OpenInSearchTarget(:final target, :final query, :final metadata, :final unresolvedLink):
        if (!await _onAccount(target.profileId)) return;
        await _openSearch(query, hint: metadata, unresolvedUrl: unresolvedLink?.url);
      case OpenInSearchLibrary(:final query):
        await _openSearch(query);
    }
  }

  /// A song link on its own account: its album (Android openOpenInTrack); a
  /// song without one is searched by its title and artist instead.
  Future<void> _openTrack(OpenInHitAction action) async {
    final source = await ref.read(activeSourceProvider.future);
    final track = await source?.trackLookup?.getTrack(action.id).catchError((Object _) => null);
    final album = track?.albumId;
    final navigator = await _navigatorContext();
    if (navigator == null || !navigator.mounted) return;
    if (album != null) {
      unawaited(DetailRoutes.openAlbum(navigator, album));
      return;
    }
    final metadata = track == null
        ? null
        : MusicLinkMetadata(
            kind: MusicLinkKind.track,
            title: track.title,
            artist: track.artist,
            album: track.album,
            durationSec: track.durationSec,
          );
    await _openSearch(OpenInMatcher.searchKeyword(metadata) ?? '', hint: metadata);
  }

  /// [profileId] in use, switching to it if needed (Home's switcher; a failure says so in the snackbar).
  Future<bool> _onAccount(String profileId) async {
    final active = await ref.read(profileRepositoryProvider).activeProfile();
    if (active?.id == profileId) return true;
    if (!mounted) return false;
    return switchAccountFromShell(ProviderScope.containerOf(context, listen: false), profileId);
  }

  /// A full-window player, Home's edit mode and Memories give way (Android closeCoveringNowPlaying).
  void _clearCovering() {
    final navigator = appNavigatorKey.currentContext;
    final player = navigator == null ? null : NowPlayingOverlayScope.read(navigator);
    if (player != null && player.expanded && !player.panelOpen) player.close();
    ref.read(homeEditProvider.notifier).exit();
    final reveal = ref.read(memoriesRevealHandleProvider).controller;
    if (reveal != null && reveal.ownsBack) reveal.close();
  }

  /// Search, opened from Library's pill already holding [query] (Android openSearchShortcut).
  Future<void> _openSearch(String query, {MusicLinkMetadata? hint, String? unresolvedUrl}) async {
    _clearCovering();
    // The pages over the shell give way, a search open before among them; its own clear runs first.
    appNavigatorKey.currentState?.popUntil((route) => route.isFirst);
    await WidgetsBinding.instance.endOfFrame;
    await Future<void>.delayed(Duration.zero);
    if (!mounted) return;
    final container = ProviderScope.containerOf(context, listen: false);
    // After an account switch the search starts from the new account's capabilities.
    await container.read(activeSourceProvider.future);
    container.read(librarySearchProvider);
    container.read(librarySearchProvider.notifier).openWith(query, hint: hint, unresolvedUrl: unresolvedUrl);
    openLibrarySearchShortcut(container);
  }

  /// The app navigator's context; on a cold start from a share it appears a few frames late.
  Future<BuildContext?> _navigatorContext() async {
    for (var i = 0; i < 40; i++) {
      final context = appNavigatorKey.currentContext;
      if (context != null) return context;
      await Future<void>.delayed(const Duration(milliseconds: 100));
    }
    return null;
  }

  // ---------------------------------------------------------------- the cards

  @override
  Widget build(BuildContext context) {
    final prompt = ref.watch(openInCoordinatorProvider);
    final coordinator = ref.read(openInCoordinatorProvider.notifier);
    final offer = ref.watch(clipboardLinksProvider);
    if (prompt != null) LaunchSplash.onCovered();
    // This stands above the app's Navigator, so the cards bring the Overlay their keys' tooltips open in: without
    // one, a mouse over a key turns it into a grey error box the width of the window.
    return Overlay.wrap(
      child: Padding(
        padding: shellChromeInsetsOf(context),
        child: Stack(
          fit: StackFit.expand,
          children: [
            PasteOfferCard(
              offer: prompt == null ? offer : null,
              onDismiss: ref.read(clipboardLinksProvider.notifier).dismiss,
            ),
            OpenInCard(
              prompt: prompt,
              onAccept: coordinator.accept,
              onAcceptProfile: coordinator.acceptProfile,
              onDismiss: coordinator.dismiss,
              onAddToInbox: _addToInbox,
            ),
          ],
        ),
      ),
    );
  }
}
