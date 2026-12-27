import 'dart:async';

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../continueon/continue_on_card.dart' show continueOnCardScheme;
import '../data/model/model.dart';
import '../data/openin/music_link.dart';
import '../data/openin/music_link_metadata.dart';
import '../data/openin/open_in_coordinator.dart';
import '../data/openin/open_in_routing.dart';
import '../nowplaying/haptics.dart';
import '../settings/account_identity.dart';
import '../shell/shell_state.dart' show navigatorContextFrom;
import '../theme/tokens.dart';
import '../ui/component/artwork_image.dart';
import '../ui/component/expressive/expressive_split_button.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/yoin_dropdown_menu.dart';
import 'open_in_strings.dart';
import 'rising_card.dart';

/// The card for [prompt] at the bottom centre; null = none. Non-modal, on the
/// inverse surface the Continue On card stands on. Two looks, kept visibly apart:
///
/// - a **hit** (the account is on the link's service): cover, the service's
///   name, title, artist;
/// - a **found** link (another service): text only, "title · artist".
///
/// Both end in an Expressive "Open in Yoin" Split Button whose menu lists the
/// account in use and every other one, each saying whether it opens or
/// searches there. Until the title is read the card says "`<service>` link in
/// clipboard" ("Shared `<service>` link"). It leaves after 12 s while its menu
/// is closed (twice that with a screen reader). It rises in on the Expressive
/// spatial spring (half its height, scale 0.92 → 1, fade in) and sinks out on
/// the Standard one.
class OpenInCard extends StatefulWidget {
  const OpenInCard({
    super.key,
    required this.prompt,
    required this.onAccept,
    required this.onAcceptProfile,
    required this.onDismiss,
    this.onAddToInbox,
  });

  final OpenInPrompt? prompt;

  /// 加入收件箱 (the Inbox, docs/design.md › Inbox): keeps a song or album link instead of opening it; null hides it.
  final void Function(OpenInPrompt prompt)? onAddToInbox;
  final VoidCallback onAccept;
  final void Function(String profileId) onAcceptProfile;
  final VoidCallback onDismiss;

  @override
  State<OpenInCard> createState() => _OpenInCardState();
}

class _OpenInCardState extends State<OpenInCard> {
  bool _menuOpen = false;
  Timer? _timeout;

  @override
  void initState() {
    super.initState();
    if (widget.prompt != null) WidgetsBinding.instance.addPostFrameCallback((_) => _armTimeout());
  }

  @override
  void didUpdateWidget(OpenInCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    final prompt = widget.prompt;
    if (prompt == null) {
      _timeout?.cancel();
    } else if (oldWidget.prompt?.serial != prompt.serial) {
      _menuOpen = false;
      _armTimeout();
    }
  }

  void _armTimeout() {
    _timeout?.cancel();
    if (!mounted || widget.prompt == null || _menuOpen) return;
    final reader = MediaQuery.maybeAccessibleNavigationOf(context) ?? false;
    _timeout = Timer(Duration(milliseconds: OpenInCardTokens.autoDismissMs * (reader ? 2 : 1)), () {
      if (mounted && widget.prompt != null && !_menuOpen) widget.onDismiss();
    });
  }

  void _setMenuOpen(bool open) {
    if (!mounted) return;
    setState(() => _menuOpen = open);
    open ? _timeout?.cancel() : _armTimeout();
  }

  @override
  void dispose() {
    _timeout?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final prompt = widget.prompt;
    return RisingCard(
      // While the menu is open a tap on the card only closes it, as one beside it does.
      child: prompt == null
          ? null
          : IgnorePointer(
              ignoring: _menuOpen,
              child: OpenInCardBody(
                prompt: prompt,
                menuOpen: _menuOpen,
                onMenuOpenChange: _setMenuOpen,
                onAccept: () {
                  YoinHaptics.confirm();
                  widget.onAccept();
                },
                onAcceptProfile: (id) {
                  YoinHaptics.confirm();
                  widget.onAcceptProfile(id);
                },
                onDismiss: () {
                  YoinHaptics.click();
                  widget.onDismiss();
                },
                onAddToInbox: widget.onAddToInbox == null || !openInCanAddToInbox(prompt)
                    ? null
                    : () {
                        YoinHaptics.confirm();
                        widget.onAddToInbox!(prompt);
                      },
              ),
            ),
    );
  }
}

/// The card itself, without its place in the window and its time out.
class OpenInCardBody extends StatelessWidget {
  const OpenInCardBody({
    super.key,
    required this.prompt,
    required this.onAccept,
    required this.onAcceptProfile,
    required this.onDismiss,
    this.menuOpen = false,
    this.onMenuOpenChange,
    this.onAddToInbox,
  });

  final OpenInPrompt prompt;

  /// The card's 加入收件箱; null when the link can't be kept (a playlist, an artist, a title not read yet).
  final VoidCallback? onAddToInbox;
  final VoidCallback onAccept;
  final void Function(String profileId) onAcceptProfile;
  final VoidCallback onDismiss;
  final bool menuOpen;
  final ValueChanged<bool>? onMenuOpenChange;

  @override
  Widget build(BuildContext context) {
    final page = Theme.of(context);
    final theme = page.copyWith(colorScheme: continueOnCardScheme(page.colorScheme));
    final scheme = theme.colorScheme;
    final strings = OpenInStrings.of(context);
    final hit = prompt.hit;
    final serviceName = strings.service(prompt.link.service);
    final current =
        prompt.accounts.where((a) => a.isCurrent).firstOrNull ??
        OpenInAccountChoice(
          profileId: prompt.target.profileId,
          displayName: prompt.target.profileName,
          provider: prompt.target.provider,
          isCurrent: true,
          directOpen: hit,
        );
    final others = prompt.accounts.where((a) => a.profileId != current.profileId).toList();
    final summary = [
      current.displayName.trim().isEmpty ? strings.provider(current.provider) : current.displayName,
      hit ? strings.open : strings.search,
    ].join(' · ');
    return Theme(
      data: theme,
      child: Material(
        color: scheme.surface,
        surfaceTintColor: Colors.transparent,
        textStyle: TextStyle(color: scheme.onSurface),
        shape: const RoundedRectangleBorder(borderRadius: BorderRadius.all(Radius.circular(OpenInCardTokens.corner))),
        child: Padding(
          padding: const EdgeInsetsDirectional.fromSTEB(
            OpenInCardTokens.paddingStart,
            OpenInCardTokens.paddingTop,
            OpenInCardTokens.paddingEnd,
            OpenInCardTokens.paddingBottom,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  if (hit) _Cover(url: prompt.metadata?.artworkUrl, kind: prompt.link.kind) else const _FoundMark(),
                  const SizedBox(width: OpenInCardTokens.itemGap),
                  Expanded(
                    child: SpringCrossFade(
                      childKey: prompt.metadata != null,
                      fit: StackFit.loose,
                      child: _Lines(
                        hit: hit,
                        fromShare: prompt.fromShare,
                        metadata: prompt.metadata,
                        serviceName: serviceName,
                      ),
                    ),
                  ),
                  const SizedBox(width: OpenInCardTokens.itemGap),
                  IconButton(
                    tooltip: strings.dismiss,
                    onPressed: onDismiss,
                    icon: Icon(YoinSymbols.close, color: scheme.onSurfaceVariant),
                  ),
                ],
              ),
              const SizedBox(height: OpenInCardTokens.rowGap),
              Row(
                children: [
                  Expanded(
                    child: Row(
                      children: [
                        ServiceGlyphIcon(
                          ServiceIdentity.forProvider(current.provider).glyph,
                          size: OpenInCardTokens.accountGlyph,
                          color: scheme.onSurfaceVariant,
                        ),
                        const SizedBox(width: OpenInCardTokens.accountGap),
                        Flexible(
                          child: Text(
                            summary,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.labelMedium!.copyWith(color: scheme.onSurfaceVariant),
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(width: OpenInCardTokens.rowGap),
                  if (onAddToInbox != null)
                    IconButton(
                      tooltip: strings.addToInbox,
                      onPressed: onAddToInbox,
                      icon: Icon(YoinSymbols.watchLater, color: scheme.onSurfaceVariant),
                    ),
                  _OpenSplitButton(
                    hit: hit,
                    searchLabel: hit ? null : strings.searchOn(strings.provider(current.provider)),
                    current: current,
                    others: others,
                    menuOpen: menuOpen,
                    onMenuOpenChange: onMenuOpenChange,
                    onOpen: onAccept,
                    onPick: onAcceptProfile,
                    menuContext: context,
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _OpenSplitButton extends StatelessWidget {
  const _OpenSplitButton({
    required this.hit,
    required this.searchLabel,
    required this.current,
    required this.others,
    required this.menuOpen,
    required this.onMenuOpenChange,
    required this.onOpen,
    required this.onPick,
    required this.menuContext,
  });

  final bool hit;
  final String? searchLabel;
  final OpenInAccountChoice current;
  final List<OpenInAccountChoice> others;
  final bool menuOpen;
  final ValueChanged<bool>? onMenuOpenChange;
  final VoidCallback onOpen;
  final void Function(String profileId) onPick;

  /// Outside the card's inverse colours: the menu stands on the page's (Android's DropdownMenu).
  final BuildContext menuContext;

  Future<void> _openMenu(BuildContext buttonContext) async {
    final strings = OpenInStrings.of(buttonContext);
    // Over the app the card stands above its Navigator, and the menu's route opens under the card: from the card's
    // top, so none of it is hidden.
    final navigator = navigatorContextFrom(menuContext);
    if (navigator == null) return;
    final button = globalRectOf(buttonContext);
    final card = globalRectOf(menuContext);
    final anchor = Rect.fromLTRB(button.left, card.top, button.right, card.bottom);
    YoinMenuItem<String> item(OpenInAccountChoice a, {String? heading}) => YoinMenuItem(
      value: a.profileId,
      label: a.displayName.trim().isEmpty ? strings.provider(a.provider) : a.displayName,
      leading: Semantics(
        label: strings.provider(a.provider),
        child: ServiceGlyphIcon(ServiceIdentity.forProvider(a.provider).glyph),
      ),
      trailingText: a.directOpen ? strings.open : strings.search,
      trailingAccent: a.directOpen,
      heading: heading,
    );
    onMenuOpenChange?.call(true);
    final picked = await showYoinDropdownMenu<String>(
      context: navigator,
      anchor: anchor,
      items: [
        item(current, heading: strings.currentAccount),
        for (final (i, a) in others.indexed) item(a, heading: i == 0 ? strings.otherAccounts : null),
      ],
    );
    onMenuOpenChange?.call(false);
    if (picked != null) onPick(picked);
  }

  @override
  Widget build(BuildContext context) {
    final strings = OpenInStrings.of(context);
    final scheme = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return Builder(
      builder: (buttonContext) => ExpressiveSplitButton(
        height: OpenInCardTokens.splitHeight,
        containerColor: scheme.primary,
        contentColor: scheme.onPrimary,
        fillLeading: false,
        leadingPadding: OpenInCardTokens.splitLeadingPadding,
        trailingPadding: OpenInCardTokens.splitTrailingPadding,
        // "Open in Yoin" stays the accessible name (WCAG 2.5.3); a found link's tap says where it searches.
        leading: Semantics(
          onTapHint: searchLabel,
          child: Text(strings.shareLabel, maxLines: 1, softWrap: false, style: text.labelLarge),
        ),
        onLeadingTap: onOpen,
        trailing: ExpandChevron(expanded: menuOpen, size: OpenInCardTokens.splitChevron),
        trailingChecked: menuOpen,
        trailingSemanticLabel: strings.cdMoreAccounts,
        onTrailingTap: () => _openMenu(buttonContext),
      ),
    );
  }
}

class _Lines extends StatelessWidget {
  const _Lines({required this.hit, required this.fromShare, required this.metadata, required this.serviceName});

  final bool hit;
  final bool fromShare;
  final MusicLinkMetadata? metadata;
  final String serviceName;

  @override
  Widget build(BuildContext context) {
    final strings = OpenInStrings.of(context);
    final scheme = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final fallback = fromShare ? strings.linkShared(serviceName) : strings.linkInClipboard(serviceName);
    final title = (metadata?.title?.trim().isNotEmpty ?? false) ? metadata!.title! : null;
    final artist = (metadata?.artist?.trim().isNotEmpty ?? false) ? metadata!.artist! : null;
    if (!hit) {
      // Found: text only, "title · artist".
      return Text(
        title != null && artist != null ? '$title · $artist' : (title ?? fallback),
        maxLines: 2,
        overflow: TextOverflow.ellipsis,
        style: text.bodyLarge!.copyWith(color: scheme.onSurface),
      );
    }
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          serviceName,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: text.labelMedium!.copyWith(color: scheme.primary),
        ),
        const SizedBox(height: OpenInCardTokens.lineGap),
        Text(
          title ?? fallback,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: text.titleMedium!.copyWith(color: scheme.onSurface),
        ),
        if (title != null && artist != null) ...[
          const SizedBox(height: OpenInCardTokens.lineGap),
          Text(
            artist,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: text.bodyMedium!.copyWith(color: scheme.onSurfaceVariant),
          ),
        ],
      ],
    );
  }
}

class _Cover extends StatelessWidget {
  const _Cover({required this.url, required this.kind});

  final String? url;
  final MusicLinkKind kind;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final px = (OpenInCardTokens.cover * MediaQuery.devicePixelRatioOf(context)).round();
    final image = url;
    final artist = kind == MusicLinkKind.artist;
    return SizedBox.square(
      dimension: OpenInCardTokens.cover,
      child: ClipRSuperellipse(
        borderRadius: BorderRadius.circular(artist ? OpenInCardTokens.cover / 2 : ShapeTokens.thumb),
        child: ColoredBox(
          color: scheme.surfaceContainerHighest,
          child: Stack(
            fit: StackFit.expand,
            children: [
              Center(
                child: Icon(switch (kind) {
                  MusicLinkKind.artist => YoinSymbols.artist,
                  MusicLinkKind.playlist => YoinSymbols.playlist,
                  MusicLinkKind.track => YoinSymbols.musicNote,
                  _ => YoinSymbols.album,
                }, color: scheme.onSurfaceVariant),
              ),
              if (image != null)
                Image(
                  image: artworkImageProvider(image, cacheWidth: px),
                  fit: BoxFit.cover,
                  errorBuilder: (_, _, _) => const SizedBox.shrink(),
                  frameBuilder: (context, child, frame, sync) => sync || frame != null ? child : const SizedBox.shrink(),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A found link's lead: the link glyph, no cover (it isn't on the user's service).
class _FoundMark extends StatelessWidget {
  const _FoundMark();

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Container(
      width: OpenInCardTokens.foundMark,
      height: OpenInCardTokens.foundMark,
      decoration: BoxDecoration(color: scheme.surfaceContainerHighest, shape: BoxShape.circle),
      alignment: Alignment.center,
      child: Icon(YoinSymbols.link, size: OpenInCardTokens.foundGlyph, color: scheme.onSurfaceVariant),
    );
  }
}

/// A card for a link that never came (tests, the screenshots, a future Tips demo).
OpenInPrompt sampleOpenInPrompt({
  required bool hit,
  MusicLinkMetadata? metadata,
  bool fromShare = false,
  MusicLink? link,
}) {
  final shown =
      link ??
      (hit
          ? const MusicLink(
              MusicLinkService.appleMusic,
              MusicLinkKind.track,
              '1488408568',
              'us',
              'https://music.apple.com/us/song/blinding-lights/1488408568',
            )
          : const MusicLink(
              MusicLinkService.spotify,
              MusicLinkKind.track,
              '0VjIjW4GlUZAMYd2vXMi3b',
              null,
              'https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b',
            ));
  const am = OpenInAccountChoice(
    profileId: 'am',
    displayName: 'Apple Music',
    provider: MediaId.providerAppleMusic,
    isCurrent: true,
    directOpen: true,
  );
  const nav = OpenInAccountChoice(
    profileId: 'nav',
    displayName: 'Navidrome',
    provider: MediaId.providerSubsonic,
    isCurrent: true,
    directOpen: false,
  );
  return OpenInPrompt(
    serial: 1,
    link: shown,
    target: hit
        ? const OpenInHit('am', 'Apple Music', MediaId.providerAppleMusic)
        : const OpenInFound('nav', 'Navidrome', MediaId.providerSubsonic),
    metadata: metadata,
    fromShare: fromShare,
    accounts: hit
        ? [
            am,
            const OpenInAccountChoice(
              profileId: 'nav',
              displayName: 'Navidrome',
              provider: MediaId.providerSubsonic,
              isCurrent: false,
              directOpen: false,
            ),
          ]
        : [
            nav,
            const OpenInAccountChoice(
              profileId: 'am',
              displayName: 'Apple Music',
              provider: MediaId.providerAppleMusic,
              isCurrent: false,
              directOpen: false,
            ),
          ],
  );
}

/// Whether [prompt] can go into the Inbox: a song or album whose title is known (Android OpenInInbox.canAdd).
bool openInCanAddToInbox(OpenInPrompt prompt) {
  final title = prompt.metadata?.title?.trim();
  return title != null &&
      title.isNotEmpty &&
      (prompt.link.kind == MusicLinkKind.track || prompt.link.kind == MusicLinkKind.album);
}
