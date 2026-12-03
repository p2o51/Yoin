/// Long-press Share's panel (docs/share-elsewhere.md; Android
/// ShareElsewhereContent.kt, ShareElsewhereTiles.kt, ShareElsewhereRows.kt):
/// a short title, the pinned reference (a tap edits the search), song.link's
/// banner across the top, then a grid of compact app tiles, one per service:
/// the services that found something, the ones still searching, the failed
/// and the empty. Services Yoin can't search are rows below.
///
/// A tile: its logo top-left with its two icon buttons top-right (搜索
/// outlined: re-pick; 分享 filled: sends what the tile shows), its name, then
/// the match (a small cover beside its title and length) at the bottom, and
/// "其余 N 条" under it (its line kept even when empty). One inset for
/// everything; tiles in a row take the taller one's height, the slack between
/// the name and the match, so the matches of a row line up.
library;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/openin/music_link.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../theme/tokens.dart';
import '../ui/brand/service_logos.dart';
import '../ui/component/meta_line.dart';
import 'share_elsewhere_parts.dart';
import 'share_elsewhere_strings.dart';

/// The panel's content: title, reference, tiles. [bottomPadding]: the
/// navigation bar, padded inside the scroll. [tileKey] names a tile for the
/// tips' demo touch.
class ShareElsewhereContent extends StatelessWidget {
  const ShareElsewhereContent({
    super.key,
    required this.state,
    required this.actions,
    this.bottomPadding = 0,
    this.initiallyEditing = false,
    this.tileKey,
    this.scrollController,
  });

  final ShareElsewhereState state;
  final ShareElsewhereActions actions;
  final double bottomPadding;
  final bool initiallyEditing;
  final Key? Function(MusicLinkService service)? tileKey;
  final ScrollController? scrollController;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final strings = ShareElsewhereStrings.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(
            ShareElsewhereTokens.titleInset,
            0,
            ShareElsewhereTokens.titleInset,
            ShareElsewhereTokens.titleBottom,
          ),
          child: Semantics(
            header: true,
            child: Text(
              strings.title,
              style: theme.textTheme.titleMedium!.copyWith(
                fontWeight: FontWeight.w600,
                color: theme.colorScheme.onSurface,
              ),
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: ShareElsewhereTokens.inset),
          child: SourceReference(
            // A new search keeps the field's words; a new subject starts over.
            key: ValueKey(state.subject),
            subject: state.subject,
            query: state.query,
            onSearch: actions.onSearch,
            initiallyEditing: initiallyEditing,
          ),
        ),
        Expanded(
          child: ShareTilesLayout(
            state: state,
            actions: actions,
            bottomPadding: bottomPadding,
            tileKey: tileKey,
            controller: scrollController,
          ),
        ),
      ],
    );
  }
}

/// song.link's banner, the tiles in rows, the "Search in the app" rows, the
/// nothing-found state and the hold hint, in one scroll.
class ShareTilesLayout extends StatelessWidget {
  const ShareTilesLayout({
    super.key,
    required this.state,
    required this.actions,
    required this.bottomPadding,
    this.tileKey,
    this.controller,
  });

  final ShareElsewhereState state;
  final ShareElsewhereActions actions;
  final double bottomPadding;
  final Key? Function(MusicLinkService service)? tileKey;
  final ScrollController? controller;

  @override
  Widget build(BuildContext context) {
    // Nothing anywhere: no grid of empty tiles, one nothing-found line instead.
    final slots = state.nothingFound ? const <ServiceSlot>[] : state.cards;
    return LayoutBuilder(
      builder: (context, constraints) {
        const gap = ShareElsewhereTokens.tileGap;
        final inner = constraints.maxWidth - 2 * ShareElsewhereTokens.inset;
        final columns = ((inner + gap) / (ShareElsewhereTokens.tileMinWidth + gap)).floor().clamp(2, 99);
        var order = 0;
        final aggregate = state.aggregateCard;
        final children = <Widget>[
          if (aggregate != null)
            StaggerIn(
              key: const ValueKey('aggregate'),
              order: order++,
              child: Padding(
                padding: const EdgeInsets.only(bottom: ShareElsewhereTokens.bannerBottom),
                child: _AggregateBanner(url: aggregate.url, serviceCount: aggregate.serviceCount, actions: actions),
              ),
            ),
          for (var start = 0; start < slots.length; start += columns)
            IntrinsicHeight(
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (var i = 0; i < columns; i++) ...[
                    if (i > 0) const SizedBox(width: gap),
                    Expanded(
                      child: start + i < slots.length
                          ? StaggerIn(
                              key: ValueKey('tile-${slots[start + i].service.wire}'),
                              order: order++,
                              child: KeyedSubtree(
                                key: tileKey?.call(slots[start + i].service),
                                child: _ServiceTile(slot: slots[start + i], state: state, actions: actions),
                              ),
                            )
                          : const SizedBox.shrink(),
                    ),
                  ],
                ],
              ),
            ),
          if (state.nothingFound) _NothingFound(state: state, actions: actions),
          if (state.webOnly.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: ShareElsewhereTokens.webTop),
              child: _WebSearchGroup(slots: state.webOnly, actions: actions),
            ),
          if (state.phase == SharePhase.done && state.cards.any((s) => s.result is ServiceFound)) const _HoldHint(),
        ];
        return ListView.separated(
          controller: controller,
          padding: EdgeInsets.fromLTRB(
            ShareElsewhereTokens.inset,
            ShareElsewhereTokens.tilesTop,
            ShareElsewhereTokens.inset,
            ShareElsewhereTokens.tilesBottom + bottomPadding,
          ),
          itemCount: children.length,
          separatorBuilder: (_, _) => const SizedBox(height: gap),
          itemBuilder: (_, i) => children[i],
        );
      },
    );
  }
}

/// song.link's page for every app, across the top: the pick for a group chat. 查看 (outlined) and 分享 (filled).
class _AggregateBanner extends StatelessWidget {
  const _AggregateBanner({required this.url, required this.serviceCount, required this.actions});

  final String url;
  final int? serviceCount;
  final ShareElsewhereActions actions;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final host = url.replaceFirst('https://', '').split('/').first;
    final radius = BorderRadius.circular(ShareElsewhereTokens.tileRadius);
    return Material(
      color: scheme.secondaryContainer,
      borderRadius: radius,
      clipBehavior: Clip.antiAlias,
      child: ShareTarget(
        url: url,
        actions: actions,
        onShare: () => actions.onShareAggregate(url),
        borderRadius: radius,
        child: Padding(
          padding: const EdgeInsets.all(ShareElsewhereTokens.tileInset),
          child: Row(
            children: [
              Container(
                width: ShareElsewhereTokens.badge,
                height: ShareElsewhereTokens.badge,
                decoration: BoxDecoration(
                  color: scheme.onSecondaryContainer.withValues(alpha: ShareElsewhereTokens.bannerWash),
                  shape: BoxShape.circle,
                ),
                child: Icon(YoinSymbols.link, size: ShareElsewhereTokens.bannerGlyph, color: scheme.onSecondaryContainer),
              ),
              const SizedBox(width: ShareElsewhereTokens.bannerGap),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    // Never cut: two lines if it needs them.
                    Text(
                      strings.aggregateTitle,
                      maxLines: 2,
                      style: theme.textTheme.titleMedium!.copyWith(
                        fontWeight: FontWeight.w600,
                        color: scheme.onSecondaryContainer,
                      ),
                    ),
                    Text(
                      strings.aggregateBody,
                      maxLines: 2,
                      style: theme.textTheme.bodySmall!.copyWith(
                        color: scheme.onSecondaryContainer.withValues(alpha: 0.8),
                      ),
                    ),
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: MetaLine(
                        groups: [
                          MetaMuted(host),
                          if (serviceCount != null) MetaStat('$serviceCount', strings.aggregateUnit),
                        ],
                        style: theme.textTheme.bodySmall,
                        color: scheme.onSecondaryContainer,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: ShareElsewhereTokens.bannerGap),
              ShareIconButton(
                icon: YoinSymbols.launch,
                label: strings.view,
                style: ShareIconStyle.outlined,
                onTap: () => actions.onOpen(url),
              ),
              const SizedBox(width: ShareElsewhereTokens.buttonGap),
              ShareIconButton(
                icon: YoinSymbols.share,
                label: strings.shareOn('song.link'), // i18n-allow: the service's own name
                style: ShareIconStyle.filled,
                onTap: () => actions.onShareAggregate(url),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _ServiceTile extends StatelessWidget {
  const _ServiceTile({required this.slot, required this.state, required this.actions});

  final ServiceSlot slot;
  final ShareElsewhereState state;
  final ShareElsewhereActions actions;

  @override
  Widget build(BuildContext context) {
    final strings = ShareElsewhereStrings.of(context);
    final service = slot.service;
    final name = strings.service(service);
    final shown = state.shown(service);
    final result = slot.result;
    final search = ShareIconButton(
      icon: YoinSymbols.search,
      label: strings.search,
      style: ShareIconStyle.outlined,
      onTap: () => actions.onRepick(service),
    );
    switch (result) {
      case ServiceFound(:final candidates) when shown != null:
        final more = candidates.length - 1;
        final radius = BorderRadius.circular(ShareElsewhereTokens.tileRadius);
        return _TileFrame(
          wash: true,
          service: service,
          child: ShareTarget(
            url: shown.url,
            actions: actions,
            onShare: () => actions.onShare(shown),
            borderRadius: radius,
            child: _TileColumn(
              service: service,
              name: name,
              buttons: [
                search,
                ShareIconButton(
                  icon: YoinSymbols.share,
                  label: strings.shareOn(name),
                  style: ShareIconStyle.filled,
                  onTap: () => actions.onShare(shown),
                ),
              ],
              bottom: [
                _TileMatch(candidate: shown, subject: state.subject),
                // Always this one line's room, so the matches of a row sit at one height.
                Padding(
                  padding: const EdgeInsets.only(top: ShareElsewhereTokens.moreTop),
                  child: SizedBox(
                    height: ShareElsewhereTokens.moreHeight,
                    child: more > 0
                        ? Align(
                            alignment: AlignmentDirectional.centerStart,
                            child: GestureDetector(
                              behavior: HitTestBehavior.opaque,
                              onTap: () => actions.onRepick(service),
                              child: Text(
                                strings.more(more),
                                maxLines: 1,
                                style: Theme.of(context).textTheme.labelMedium!.copyWith(
                                  color: Theme.of(context).colorScheme.primary,
                                ),
                              ),
                            ),
                          )
                        : null,
                  ),
                ),
              ],
            ),
          ),
        );
      case ServiceFailed(:final reason):
        return _TileFrame(
          wash: false,
          service: service,
          child: _TileColumn(
            service: service,
            name: name,
            buttons: [
              search,
              ShareIconButton(
                icon: YoinSymbols.replay,
                label: strings.retry,
                style: ShareIconStyle.tonal,
                onTap: () => actions.onRetry(service),
              ),
            ],
            bottom: [_TileNote(reason == ShareFailure.rateLimited ? strings.rateLimited : strings.failed)],
          ),
        );
      case ServiceEmpty():
        return _TileFrame(
          wash: false,
          service: service,
          child: _TileColumn(service: service, name: name, buttons: [search], bottom: [_TileNote(strings.noResults)]),
        );
      default:
        return _TileFrame(
          wash: false,
          service: service,
          child: _TileColumn(
            service: service,
            name: name,
            buttons: const [],
            bottom: [
              SkeletonBreath(
                builder: (context, alpha) => Row(
                  children: [
                    SkeletonBlock(
                      width: ShareElsewhereTokens.cover,
                      height: ShareElsewhereTokens.cover,
                      alpha: alpha,
                      radius: ShapeTokens.thumb,
                    ),
                    const SizedBox(width: ShareElsewhereTokens.coverGap),
                    Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        SkeletonBlock(
                          width: ShareElsewhereTokens.skeletonLine1,
                          height: ShareElsewhereTokens.skeletonLine1Height,
                          alpha: alpha,
                        ),
                        const SizedBox(height: 6),
                        SkeletonBlock(
                          width: ShareElsewhereTokens.skeletonLine2,
                          height: ShareElsewhereTokens.skeletonLine2Height,
                          alpha: alpha,
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ),
        );
    }
  }
}

/// The tile's surface (a faint wash of the service's colour once it has a match).
class _TileFrame extends StatelessWidget {
  const _TileFrame({required this.wash, required this.service, required this.child});

  final bool wash;
  final MusicLinkService service;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final surface = Theme.of(context).colorScheme.surfaceContainerHigh;
    return Material(
      color: wash ? serviceWash(context, service, surface, ShareElsewhereTokens.tileWash) : surface,
      borderRadius: BorderRadius.circular(ShareElsewhereTokens.tileRadius),
      clipBehavior: Clip.antiAlias,
      child: child,
    );
  }
}

/// Row 1: the logo and the buttons on its centre line; the name; the slack; then [bottom].
class _TileColumn extends StatelessWidget {
  const _TileColumn({required this.service, required this.name, required this.buttons, required this.bottom});

  final MusicLinkService service;
  final String name;
  final List<Widget> buttons;
  final List<Widget> bottom;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.all(ShareElsewhereTokens.tileInset),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // The logo at the start, the buttons at the end on its centre line; on the narrowest tiles the buttons
          // sit over the logo's edge rather than overflow.
          SizedBox(
            height: ShareElsewhereTokens.button,
            child: Stack(
              children: [
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: ServiceBadge(service, size: ShareElsewhereTokens.badge),
                ),
                Align(
                  alignment: AlignmentDirectional.centerEnd,
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      for (var i = 0; i < buttons.length; i++) ...[
                        if (i > 0) const SizedBox(width: ShareElsewhereTokens.buttonGap),
                        buttons[i],
                      ],
                    ],
                  ),
                ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.only(top: ShareElsewhereTokens.nameTop),
            child: Text(
              name,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.titleSmall!.copyWith(fontWeight: FontWeight.w600, color: theme.colorScheme.onSurface),
            ),
          ),
          const Spacer(),
          const SizedBox(height: ShareElsewhereTokens.matchTop),
          ...bottom,
        ],
      ),
    );
  }
}

/// The match: a small cover beside its title (up to two lines) and its meta
/// line (length, 同版 / 不同版本).
class _TileMatch extends StatelessWidget {
  const _TileMatch({required this.candidate, required this.subject});

  final ShareCandidate candidate;
  final ShareSubject subject;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final quiet = theme.textTheme.bodySmall!.copyWith(color: scheme.onSurfaceVariant);
    final seconds = candidate.durationSec;
    final facts = <Widget>[
      ...switch (candidate.kind) {
        ShareKind.track => [if (seconds != null && seconds > 0) CandidateLength(candidate, subject)],
        ShareKind.album => [
          if (candidate.year != null) Text('${candidate.year}', maxLines: 1, style: quiet),
          if (candidate.trackCount != null) Text(strings.tracks(candidate.trackCount!), maxLines: 1, style: quiet),
        ],
        ShareKind.artist => [if (candidate.artist != null) Text(candidate.artist!, maxLines: 1, style: quiet)],
      },
      if (candidate.match == ShareMatch.sameRecording)
        // Whole, a little smaller where the tile is narrow, never cut.
        const FittedBox(
          fit: BoxFit.scaleDown,
          alignment: AlignmentDirectional.centerStart,
          child: SameRecordingBadge(),
        )
      else if (candidate.otherVersion)
        const OtherVersionLabel(),
    ];
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        CandidateArt(candidate, size: ShareElsewhereTokens.cover),
        const SizedBox(width: ShareElsewhereTokens.coverGap),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                candidate.title,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.bodyMedium!.copyWith(fontWeight: FontWeight.w500, color: scheme.onSurface),
              ),
              if (facts.isNotEmpty)
                Padding(
                  padding: const EdgeInsets.only(top: 2),
                  child: Wrap(
                    spacing: ShareElsewhereTokens.metaGap,
                    runSpacing: 2,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: facts,
                  ),
                ),
            ],
          ),
        ),
      ],
    );
  }
}

class _TileNote extends StatelessWidget {
  const _TileNote(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Text(
    text,
    maxLines: 2,
    style: Theme.of(context).textTheme.bodyMedium!.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant),
  );
}

/// A segment of a group: outer corners round, inner corners tight (settingsSegmentShape).
BorderRadius _segment(int index, int count) {
  const outer = Radius.circular(ShareElsewhereTokens.segmentOuter);
  const inner = Radius.circular(ShareElsewhereTokens.segmentInner);
  final top = index == 0 ? outer : inner;
  final bottom = index == count - 1 ? outer : inner;
  return BorderRadius.only(topLeft: top, topRight: top, bottomLeft: bottom, bottomRight: bottom);
}

/// Services Yoin can't search: one quiet group of "Search on …" rows that open the service's own search.
class _WebSearchGroup extends StatelessWidget {
  const _WebSearchGroup({required this.slots, required this.actions});

  final List<ServiceSlot> slots;
  final ShareElsewhereActions actions;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.only(left: 4, bottom: ShareElsewhereTokens.webLabelBottom),
          child: Semantics(
            header: true,
            child: Text(strings.searchInApps, style: theme.textTheme.labelLarge!.copyWith(color: scheme.onSurfaceVariant)),
          ),
        ),
        for (final (i, slot) in slots.indexed) ...[
          if (i > 0) const SizedBox(height: ShareElsewhereTokens.segmentGap),
          Material(
            color: scheme.surfaceContainer,
            borderRadius: _segment(i, slots.length),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              onTap: () => actions.onOpen((slot.result as ServiceSearchOnWeb).url),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: ShareElsewhereTokens.webRowPadH,
                  vertical: ShareElsewhereTokens.webRowPadV,
                ),
                child: Row(
                  children: [
                    ServiceBadge(slot.service, size: ShareElsewhereTokens.webBadge),
                    const SizedBox(width: ShareElsewhereTokens.webGap),
                    Expanded(
                      child: Text(
                        strings.searchOn(strings.service(slot.service)),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.bodyMedium!.copyWith(color: scheme.onSurface),
                      ),
                    ),
                    Icon(YoinSymbols.launch, size: ShareElsewhereTokens.webLaunch, color: scheme.onSurfaceVariant),
                  ],
                ),
              ),
            ),
          ),
        ],
      ],
    );
  }
}

class _HoldHint extends StatelessWidget {
  const _HoldHint();

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 4),
    child: Text(
      ShareElsewhereStrings.of(context).holdHint,
      textAlign: TextAlign.center,
      style: Theme.of(context).textTheme.labelMedium!.copyWith(
        color: Theme.of(context).colorScheme.onSurfaceVariant.withValues(alpha: 0.7),
      ),
    ),
  );
}

/// Nothing anywhere: a short line, the text-only share, and where to change the words.
class _NothingFound extends StatelessWidget {
  const _NothingFound({required this.state, required this.actions});

  final ShareElsewhereState state;
  final ShareElsewhereActions actions;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final empty = state.empty;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: ShareElsewhereTokens.nothingPadV),
      child: Column(
        children: [
          Text(
            switch (state.subject.kind) {
              ShareKind.track => strings.nothingTrack,
              ShareKind.album => strings.nothingAlbum,
              ShareKind.artist => strings.nothingArtist,
            },
            textAlign: TextAlign.center,
            style: theme.textTheme.titleMedium!.copyWith(color: scheme.onSurface),
          ),
          const SizedBox(height: ShareElsewhereTokens.nothingGap),
          FilledButton.tonalIcon(
            onPressed: actions.onShareTextOnly,
            icon: const Icon(YoinSymbols.share, size: 18),
            label: Text(strings.shareTextOnly),
          ),
          const SizedBox(height: ShareElsewhereTokens.nothingGap),
          Text(
            strings.editHint,
            textAlign: TextAlign.center,
            style: theme.textTheme.bodySmall!.copyWith(color: scheme.onSurfaceVariant),
          ),
          if (empty.isNotEmpty) ...[
            const SizedBox(height: ShareElsewhereTokens.nothingGap + 8),
            FractionallySizedBox(
              widthFactor: 0.9,
              child: Row(
                children: [
                  Text(strings.noResults, style: theme.textTheme.labelMedium!.copyWith(color: scheme.onSurfaceVariant)),
                  const SizedBox(width: 12),
                  Flexible(
                    child: MetaLine(
                      groups: [for (final s in empty) MetaMuted(strings.service(s))],
                      style: theme.textTheme.labelMedium,
                      color: scheme.onSurfaceVariant,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }
}
