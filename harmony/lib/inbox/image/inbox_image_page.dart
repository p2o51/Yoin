/// An Inbox picture opened (YOI-97, YOI-226; Android InboxImageActivity.kt):
/// [InboxImageScreen] over everything else, and what it asks of the rest of the
/// app — the player, the accounts, the share sheet, the browser, the menus.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show ProviderListenable;
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../app/providers.dart';
import '../../data/inbox/image/inbox_image_models.dart';
import '../../data/inbox/image/inbox_images.dart';
import '../../data/inbox/inbox_models.dart';
import '../../data/inbox/inbox_providers.dart';
import '../../data/inbox/share_to_inbox.dart';
import '../../data/model/model.dart';
import '../../data/openin/music_link.dart';
import '../../data/openin/open_in_coordinator.dart';
import '../../data/openin/open_in_routing.dart';
import '../../data/profile/profile.dart';
import '../../data/source/music_source.dart';
import '../../detail/detail_routes.dart';
import '../../detail/detail_share.dart';
import '../../detail/detail_strings.dart';
import '../../library/playlist_picker_session.dart';
import '../../library/playlist_writes.dart';
import '../../openin/clipboard_links.dart';
import '../../platform/browser/url_opener.dart';
import '../../platform/inbox/inbox_host.dart';
import '../../platform/openin/open_in_host.dart';
import '../../platform/share/file_share.dart';
import '../../platform/share/text_share.dart';
import '../../playback/playback_controller.dart';
import '../../settings/account_reconnect.dart';
import '../../settings/account_switch.dart';
import '../../settings/apple_music_account_screen.dart';
import '../../settings/settings_screen.dart';
import '../../settings/subsonic_setup_screen.dart';
import '../../shell/bar_suppression.dart';
import '../../shell/chrome_back.dart';
import '../../ui/component/component_strings.dart';
import '../../ui/component/track_menu_sheet.dart';
import '../../ui/navigation/pushed_page_ground.dart';
import '../../ui/navigation/yoin_push_route.dart';
import '../inbox_actions.dart';
import '../inbox_menu.dart';
import '../inbox_pane.dart';
import '../inbox_strings.dart';
import '../inbox_text_lines.dart';
import 'image_player.dart';
import 'inbox_image_copied.dart';
import 'inbox_image_model.dart';
import 'inbox_image_panels.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_pictures.dart' show pictureName;
import 'inbox_image_screen.dart';
import 'inbox_image_state.dart';
import 'inbox_image_strings.dart';

/// Opens [entryId]'s pictures.
void openInboxImage(BuildContext context, String entryId) =>
    Navigator.of(context).push(YoinPushRoute<void>(builder: (_) => InboxImagePage(entryId: entryId)));

/// "微博截图", "截图", "照片".
String inboxImageName(InboxImageStrings s, InboxImage image) =>
    pictureName(s, screenshot: image.screenshot, appName: image.appName);

/// A song's cover as a URL: a public one as it is, an id only the account in use can draw through its source.
String? inboxImageCoverUrl(
  String? coverKey,
  String? profileId,
  String? activeProfileId,
  MusicSource? source, {
  int size = 256,
}) {
  final ref = CoverRef.fromStorageKey(coverKey);
  return switch (ref) {
    null => null,
    CoverUrl(:final url) => url,
    _ => profileId == activeProfileId ? source?.resolveCoverUrl(ref, size: size) : null,
  };
}

/// The app behind the page. It holds the container, not the page: what it starts goes on when that has closed.
class AppInboxImageDoors implements InboxImageDoors {
  AppInboxImageDoors(this._container, {required this.archives, required this.opensAccount});

  final ProviderContainer _container;
  final Future<void> Function() archives;
  final void Function(Profile? profile) opensAccount;

  @override
  Future<void> add(String profileId, InboxKind kind, MediaId id) =>
      _container.read(inboxLibraryWriterProvider)(profileId, kind, id);

  @override
  Future<bool> use(String profileId) async {
    final active = await _container.read(inboxAccountsProvider).activeProfileId();
    return active == profileId || await switchAccountFromShell(_container, profileId);
  }

  @override
  Future<bool> retryAccount() => retryActiveSource(_container);

  @override
  void openAccount(Profile? profile) => opensAccount(profile);

  @override
  Future<void> archive() => archives();

  @override
  void say(String text, {String? actionLabel, VoidCallback? onAction}) {
    try {
      _container
          .read(playbackControllerProvider.notifier)
          .showMessage(text, actionLabel: actionLabel, onAction: onAction, long: onAction != null);
    } catch (_) {
      // No shell (tests without a player).
    }
  }

  @override
  Future<Map<String, String>?> covers(String profileId, Set<String> keys) =>
      _container.read(inboxAccountsProvider).withSource(profileId, (source) async {
        final found = <String, String>{};
        for (final key in keys) {
          final ref = CoverRef.fromStorageKey(key);
          final url = ref == null ? null : source.resolveCoverUrl(ref, size: 256);
          if (url != null) found[key] = url;
        }
        return found;
      });

  @override
  Future<Map<String, List<String>>> segment(List<String> lines) =>
      _container.read(inboxHostProvider).segmentWords(lines);

  @override
  late final PlaylistPickerBackend playlists = SourcePlaylistPickerBackend(_container);
}

class InboxImagePage extends ConsumerStatefulWidget {
  const InboxImagePage({super.key, required this.entryId});

  final String entryId;

  @override
  ConsumerState<InboxImagePage> createState() => _InboxImagePageState();
}

class _InboxImagePageState extends ConsumerState<InboxImagePage> {
  final _screen = GlobalKey<InboxImageScreenPageState>();
  InboxImageModel? _made;
  InboxImageModel get _model => _made!;

  /// The model holds back what is open over the songs, and [InboxImageScreen] its panels.
  late final ChromeBackEntry _back = ChromeBackEntry(
    () => scheduleMicrotask(() => _screen.currentState?.takeBack()),
    owns: () => _screen.currentState?.holdsBack ?? false,
    priority: ChromeBackPriority.page,
  );

  late final AppLifecycleListener _lifecycle;
  late final void Function() _unhold;
  ModalRoute<Object?>? _route;

  /// The clipboard's change count as the page last knew it. Reading what is in it would need READ_PASTEBOARD, which Yoin
  /// doesn't ask for (docs/copied-text.md): that it is another is enough to offer the system's Paste key.
  int? _seen;
  bool _paste = false;
  bool _textOpen = false;
  bool _handing = false;

  ProviderContainer get _container => ProviderScope.containerOf(context, listen: false);
  OpenInHost get _host => ref.read(openInHostProvider);
  bool get _current => mounted && (_route?.isCurrent ?? true);

  @override
  void initState() {
    super.initState();
    _lifecycle = AppLifecycleListener(onResume: () => unawaited(_cameBack()));
    // Yoin's own card for a link in the clipboard keeps out of it: the page takes the link.
    _unhold = ref.read(clipboardLinksProvider.notifier).hold(() => _current && _host.supportsPaste);
    unawaited(_look());
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _route = ModalRoute.of(context);
    final wording = (
      image: InboxImageStrings.of(context),
      inbox: InboxStrings.of(context),
      component: ComponentStrings.of(context),
    );
    final made = _made;
    if (made != null) {
      made.wording = wording;
      return;
    }
    final container = _container;
    final doors = AppInboxImageDoors(
      container,
      archives: () => InboxActions.of(context, ref).archive(context, widget.entryId),
      opensAccount: _openAccount,
    );
    _made = InboxImageModel(
      entryId: widget.entryId,
      repository: ref.read(inboxRepositoryProvider),
      images: ref.read(inboxImagesProvider),
      player: AppImagePlayer(container, widget.entryId, useAccount: doors.use),
      doors: doors,
      wording: wording,
      accounts: _accounts(ref.read),
    )..addListener(_changed);
    _model.leave.addListener(_left);
  }

  @override
  void dispose() {
    _back.dispose();
    _lifecycle.dispose();
    _unhold();
    _made
      ?..removeListener(_changed)
      ..dispose();
    super.dispose();
  }

  ImageAccounts _accounts(T Function<T>(ProviderListenable<T>) read) {
    final (all, active) = read(inboxProfilesProvider).value ?? (const <Profile>[], null);
    final source = read(activeSourceProvider).value;
    return ImageAccounts(
      all: all,
      active: active,
      source: source,
      reconnect: read(activeNeedsReconnectProvider).value ?? false,
      addsToPlaylists: source == null || playlistAbilities(source).canAdd,
    );
  }

  void _left() {
    if (!mounted || !_model.leave.value) return;
    final route = _route;
    if (route != null && route.isActive) Navigator.of(context).removeRoute(route);
  }

  void _changed() {
    if (mounted && _model.state.split != null && !_textOpen) unawaited(_openText());
  }

  void _say(String text) => AppInboxImageDoors(_container, archives: () async {}, opensAccount: (_) {}).say(text);

  // ── the clipboard ─────────────────────────────────────────────────────────

  Future<void> _look() async {
    if (!_host.supportsPaste) return;
    _seen = (await _host.probe())?.changeCount;
  }

  /// Back in Yoin: something copied meanwhile is offered to the page, by the system's own key.
  Future<void> _cameBack() async {
    if (!_host.supportsPaste || !_current) return;
    final probe = await _host.probe();
    if (probe == null || !mounted) return;
    final before = _seen;
    _seen = probe.changeCount;
    final came = probe.changeCount < 0 || before == null || before < 0 ? probe.hasUrl : probe.changeCount != before;
    if (came) setState(() => _paste = true);
  }

  Future<void> _pasted(InboxPaste paste) async {
    // The system said no: nothing was read, and the key stays.
    if (paste.denied) return;
    setState(() => _paste = false);
    unawaited(ref.read(clipboardLinksProvider.notifier).took());
    if (paste.images.isNotEmpty) {
      await _model.addPictures([
        for (final file in paste.images.take(InboxImages.maxPerShare)) ImageIntake.fromMap(file),
      ], origin: InboxOrigin.pasted);
    } else {
      await _model.onClipboard(paste.text);
    }
  }

  Future<void> _copy(String text) async {
    await Clipboard.setData(ClipboardData(text: text));
    // Yoin's own copy is nothing that came back.
    await _look();
  }

  // ── out of the page ───────────────────────────────────────────────────────

  void _openAccount(Profile? profile) {
    if (!mounted) return;
    unawaited(switch (profile?.provider) {
      null => openAddAccount(context),
      MediaId.providerAppleMusic => openAppleMusicManage(context, profile!.id),
      MediaId.providerSubsonic => openSubsonicManage(context, profile!.id),
      _ => openSettings(context),
    });
  }

  /// The picture on its way to another app: one tap, one sheet. HarmonyOS has no Google Lens; an app that looks at
  /// pictures takes it from the system's share sheet, which saves it to the photos too.
  Future<void> _handOver(String title) async {
    final path = _model.state.picture?.filePath;
    if (path == null || _handing) return;
    _handing = true;
    final failed = InboxImageStrings.of(context).lensFailed;
    try {
      final ok = await ref.read(fileShareProvider).shareFile(path, kind: SharedFileKind.image, title: title);
      if (!ok && mounted) _say(failed);
    } finally {
      _handing = false;
    }
  }

  /// The words chosen, as a web search in the browser.
  Future<void> _google(String words) async {
    final failed = InboxImageStrings.of(context).googleFailed;
    final ok = await ref.read(urlOpenerProvider).open(Uri.https('www.google.com', '/search', {'q': words}));
    if (!ok && mounted) _say(failed);
  }

  Future<void> _addPictures() async {
    final picked = await ref.read(inboxHostProvider).pickImages(max: InboxImages.maxPerShare);
    if (picked.isEmpty || !mounted) return;
    await _model.addPictures([for (final file in picked.take(InboxImages.maxPerShare)) ImageIntake.fromMap(file)]);
  }

  // ── what came back ────────────────────────────────────────────────────────

  /// What a copied link leads to (YOI-226). An album or an artist of the account in use opens over this page; else it goes
  /// the way every kept link does; and what nothing in Yoin opens, outside.
  Future<void> _openCopied(ImageCopiedUi thing) async {
    final url = thing.url;
    if (url == null) return;
    final link = MusicLinkParser.parse(url);
    if (link == null) {
      await ref.read(urlOpenerProvider).open(Uri.parse(url));
      return;
    }
    final own = ref.read(activeSourceProvider).value?.provider;
    if (own != null && own == OpenInRouting.providerOf(link.service) && !link.needsRedirectResolution) {
      final id = MediaId(own, link.id);
      if (thing.kind == ImageCopiedKind.album) return DetailRoutes.openAlbum(context, id);
      if (thing.kind == ImageCopiedKind.artist) return DetailRoutes.openArtist(context, id);
    }
    await ref.read(openInCoordinatorProvider.notifier).offerShared(url);
  }

  /// The menu of a text or a link beside the songs, in the shape every long press has.
  void _copiedMenu(ImageCopiedUi thing) {
    final s = InboxImageStrings.of(context);
    final inbox = InboxStrings.of(context);
    final text = thing.kind == ImageCopiedKind.text;
    final url = thing.url;
    final openIn = openInLabel(url, DetailStrings.of(context));
    unawaited(
      showInboxMenu(
        context,
        title: text ? s.copiedText : thing.name,
        subtitle: text ? s.songs(thing.songs) : thing.artist ?? s.copiedKind(thing.kind),
        cover: CopiedCover(thing),
        groups: [
          [
            if (thing.saveIn != null)
              InboxMenuAction(
                label: s.save,
                icon: YoinSymbols.libraryAdd,
                onTap: () => unawaited(_model.saveAlbum(thing.id)),
              ),
            if (url != null && thing.kind != ImageCopiedKind.other)
              InboxMenuAction(
                label: inbox.sheetAdd,
                icon: YoinSymbols.watchLater,
                onTap: () => _keepLink(url),
              ),
            if (url != null)
              InboxMenuAction(
                label: ComponentStrings.of(context).share,
                icon: YoinSymbols.share,
                onTap: () => unawaited(ref.read(textShareProvider).shareText('${thing.name}\n$url', title: thing.name)),
              ),
            if (url != null && openIn != null)
              InboxMenuAction(
                label: openIn,
                icon: YoinSymbols.launch,
                onTap: () => unawaited(ref.read(urlOpenerProvider).open(Uri.parse(url))),
              ),
          ],
          [
            InboxMenuAction(
              label: s.remove,
              icon: YoinSymbols.delete,
              onTap: () => unawaited(_model.removeCopied(thing.id)),
            ),
          ],
        ],
      ),
    );
  }

  void _keepLink(String url) {
    final inbox = InboxStrings.of(context);
    final receipt = ref.read(shareToInboxProvider).share(url);
    late final VoidCallback told;
    told = () {
      final now = receipt.value;
      if (now is ShareToInboxSaving) return;
      receipt.removeListener(told);
      if (now is ShareToInboxKept && mounted) _say(now.alreadyListed ? inbox.quickAddMoved : inbox.quickAddAdded);
    };
    receipt.addListener(told);
    told();
  }

  /// A text that came back, line by line: the page pasted text has, over this one.
  Future<void> _openText() async {
    _textOpen = true;
    final model = _model;
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      showDragHandle: true,
      builder: (sheet) => ChromeBarSuppression(
        child: ListenableBuilder(
          listenable: model,
          builder: (sheet, _) {
            final split = model.state.split ?? _split;
            _split = split;
            if (split == null) return const SizedBox.shrink();
            final s = InboxImageStrings.of(sheet);
            final n = split.text.picked;
            return InboxTextSheet(
              title: s.copiedText,
              saveLabel: n > 0 ? s.doneWith(n) : s.done,
              text: split.text,
              onChange: model.changeText,
              onSave: () {
                unawaited(model.saveText());
                Navigator.of(sheet).pop();
              },
            );
          },
        ),
      ),
    );
    _split = null;
    _textOpen = false;
    if (mounted) model.closeText();
  }

  /// As the sheet goes it is still what it was.
  ImageSplit? _split;

  /// A found song's menu, the app's own, with what this page adds to it: another song for it, or none.
  void _songMenu(String key) {
    final track = _model.trackOf(key);
    if (track == null) return;
    final state = _model.state;
    final s = InboxImageStrings.of(context);
    unawaited(
      showTrackMenuSheet(
        context,
        track: track,
        otherAccount: state.source != _model.accounts.active,
        onAddToPlaylist: state.canAddAll ? (_) => unawaited(_model.openPlaylists(key)) : null,
        onGoToAlbum: (id) => unawaited(DetailRoutes.openAlbum(context, id)),
        onGoToArtist: (id) => unawaited(DetailRoutes.openArtist(context, id)),
        beforeOpenIn: [
          TrackMenuRow(
            s.swap,
            YoinSymbols.refresh,
            () => _model.openWords(key),
            mark: ImageMarkView(ImageMark.swap, color: Theme.of(context).colorScheme.onSurfaceVariant),
          ),
        ],
        lastRows: [TrackMenuRow(s.remove, YoinSymbols.delete, () => unawaited(_model.remove(key)))],
        onMessage: _say,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(inboxProfilesProvider, (_, _) => _model.accounts = _accounts(ref.read));
    ref.listen(activeSourceProvider, (_, _) => _model.accounts = _accounts(ref.read));
    ref.listen(activeNeedsReconnectProvider, (_, _) => _model.accounts = _accounts(ref.read));
    final s = InboxImageStrings.of(context);
    return ChromeBarSuppression(
      child: PushedPageGround(
        color: Theme.of(context).colorScheme.surfaceContainerLow,
        child: InboxImageScreen(
          key: _screen,
          model: _model,
          does: ImageMenuDoes(
            copy: (text) => unawaited(_copy(text)),
            google: (words) => unawaited(_google(words)),
            sharePicture: () => unawaited(_handOver(s.sharePicture)),
            addPictures: () => unawaited(_addPictures()),
          ),
          onBack: () => unawaited(Navigator.of(context).maybePop()),
          onHolds: (held) {
            if (_route case final route? when held) return _back.attachTo(route);
            _back.detach();
          },
          onElsewhere: () => unawaited(_handOver(s.toolsLens)),
          onSongMenu: _songMenu,
          onLink: (thing) => unawaited(_openCopied(thing)),
          onCopiedMenu: _copiedMenu,
          paste: _paste,
          onPasted: (paste) => unawaited(_pasted(paste)),
        ),
      ),
    );
  }
}
