/// Long-press Share's panel (docs/share-elsewhere.md; Android
/// ShareElsewhereContent.kt, ShareElsewhereTiles.kt, ShareElsewhereRows.kt):
/// a short title, the pinned reference (a tap edits the search), song.link's
/// banner across the top, then a grid of compact app tiles, one per service,
/// in the listener's fixed order (their friends' apps first).
///
/// A tile: its logo top-left with its two icon buttons top-right (搜索
/// outlined: re-pick; 分享 filled: sends what the tile shows), its name, then
/// the match (a small cover beside its title and length) at the bottom, and
/// "其余 N 条" under it. One inset for everything.
///
/// Steady while it fills (owner 2026-12-16, YOI-99): every tile is there from
/// the first frame, in its place and at its final size, its skeleton holding
/// the room of the tallest match ([_TileSizer]). An answer cross-fades into the
/// tile in place ([MotionTokens.fillInPlaceMs]; a plain swap with animations
/// off); nothing moves, nothing grows, no tile overtakes another. A service
/// with nothing, or one Yoin can't search, keeps its tile, quietly.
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

/// song.link's banner, the tiles in rows, the nothing-found state and the
/// hold hint, in one scroll.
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
    final slots = state.tiles;
    // song.link's place is held while its page is read, so the grid doesn't drop when it lands.
    final bannerHeld = !state.queryEdited && state.aggregate is! AggregateUnavailable;
    return LayoutBuilder(
      builder: (context, constraints) {
        const gap = ShareElsewhereTokens.tileGap;
        final inner = constraints.maxWidth - 2 * ShareElsewhereTokens.inset;
        final columns = ((inner + gap) / (ShareElsewhereTokens.tileMinWidth + gap)).floor().clamp(2, 99);
        var order = 0;
        final children = <Widget>[
          if (bannerHeld)
            StaggerIn(
              key: const ValueKey('aggregate'),
              order: order++,
              child: Padding(
                padding: const EdgeInsets.only(bottom: ShareElsewhereTokens.bannerBottom),
                child: _AggregateBanner(card: state.aggregateCard, actions: actions),
              ),
            ),
          for (var start = 0; start < slots.length; start += columns)
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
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
          // The services Yoin can't search: rows under the grid, already final, so they never move (YOI-99).
          if (state.rows.isNotEmpty)
            StaggerIn(
              key: const ValueKey('web-rows'),
              order: order++,
              child: Padding(
                padding: const EdgeInsets.only(top: ShareElsewhereTokens.webTop),
                child: _WebSearchRows(slots: state.rows, actions: actions),
              ),
            ),
          // What can only come at the end goes last, under everything that was already there.
          if (state.nothingFound) _NothingFound(state: state, actions: actions),
          if (state.phase == SharePhase.done && state.tiles.any((s) => s.result is ServiceFound)) const _HoldHint(),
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

/// The answer's cross-fade, or none with animations off (a plain swap).
Duration _fillDuration(BuildContext context) =>
    MediaQuery.disableAnimationsOf(context) ? Duration.zero : const Duration(milliseconds: MotionTokens.fillInPlaceMs);

/// [child] cross-fading in place when its key changes, the old and the new
/// stacked at [alignment] in the room the parent gives.
Widget _fillInPlace(BuildContext context, {required AlignmentGeometry alignment, required Widget child}) =>
    AnimatedSwitcher(
      duration: _fillDuration(context),
      switchInCurve: Easing.standard,
      switchOutCurve: Easing.standard,
      layoutBuilder: (current, previous) => Stack(alignment: alignment, children: [...previous, ?current]),
      child: child,
    );

/// Laid out, never drawn nor read out: room held for what may come.
Widget _invisible(Widget child) => ExcludeSemantics(
  child: Visibility(visible: false, maintainSize: true, maintainAnimation: true, maintainState: true, child: child),
);

/// song.link's page for every app, across the top: the pick for a group chat.
/// 查看 (outlined) and 分享 (filled). [card] null: the page is still being
/// read; the banner stands at its size with its link line as a skeleton and
/// no buttons, and the link and buttons fade in when it lands.
class _AggregateBanner extends StatelessWidget {
  const _AggregateBanner({required this.card, required this.actions});

  final AggregateReady? card;
  final ShareElsewhereActions actions;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final card = this.card;
    final radius = BorderRadius.circular(ShareElsewhereTokens.tileRadius);
    return Material(
      color: scheme.secondaryContainer,
      borderRadius: radius,
      clipBehavior: Clip.antiAlias,
      child: ShareTarget(
        url: card?.url,
        actions: actions,
        onShare: card == null ? null : () => actions.onShareAggregate(card.url),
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
                child: Icon(
                  YoinSymbols.link,
                  size: ShareElsewhereTokens.bannerGlyph,
                  color: scheme.onSecondaryContainer,
                ),
              ),
              const SizedBox(width: ShareElsewhereTokens.bannerGap),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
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
                    // The link line's room, whatever fills it.
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: Stack(
                        children: [
                          _invisible(Text(' ', maxLines: 1, style: theme.textTheme.bodySmall)),
                          Positioned.fill(
                            child: _fillInPlace(
                              context,
                              alignment: AlignmentDirectional.centerStart,
                              child: card == null
                                  ? SkeletonBreath(
                                      key: const ValueKey('link-skeleton'),
                                      builder: (context, alpha) => Align(
                                        alignment: AlignmentDirectional.centerStart,
                                        child: SkeletonBlock(
                                          width: ShareElsewhereTokens.bannerSkeleton,
                                          height: ShareElsewhereTokens.skeletonLine2Height,
                                          alpha: alpha,
                                        ),
                                      ),
                                    )
                                  : Align(
                                      key: const ValueKey('link'),
                                      alignment: AlignmentDirectional.centerStart,
                                      child: MetaLine(
                                        groups: [
                                          MetaMuted(card.url.replaceFirst('https://', '').split('/').first),
                                          if (card.serviceCount != null)
                                            MetaStat('${card.serviceCount}', strings.aggregateUnit),
                                        ],
                                        style: theme.textTheme.bodySmall,
                                        color: scheme.onSecondaryContainer,
                                      ),
                                    ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: ShareElsewhereTokens.bannerGap),
              // The buttons' room is kept while there is nothing to press yet.
              SizedBox(
                width: ShareElsewhereTokens.button * 2 + ShareElsewhereTokens.buttonGap,
                height: ShareElsewhereTokens.button,
                child: _fillInPlace(
                  context,
                  alignment: AlignmentDirectional.centerEnd,
                  child: card == null
                      ? const SizedBox.shrink(key: ValueKey('no-buttons'))
                      : Row(
                          key: const ValueKey('buttons'),
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            ShareIconButton(
                              icon: YoinSymbols.launch,
                              label: strings.view,
                              style: ShareIconStyle.outlined,
                              onTap: () => actions.onOpen(card.url),
                            ),
                            const SizedBox(width: ShareElsewhereTokens.buttonGap),
                            ShareIconButton(
                              icon: YoinSymbols.share,
                              label: strings.shareOn('song.link'), // i18n-allow: the service's own name
                              style: ShareIconStyle.filled,
                              onTap: () => actions.onShareAggregate(card.url),
                            ),
                          ],
                        ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// What a tile shows. The tile stays; its face cross-fades from one to the next.
enum _FaceKind { searching, match, failed, notFound, onWeb }

class _TileFace {
  const _TileFace(this.kind, {this.candidate, this.more = 0, this.reason, this.url});

  final _FaceKind kind;

  /// [_FaceKind.match]: what it shares (the listener's pick, else the best) and how many others there are.
  final ShareCandidate? candidate;
  final int more;
  final ShareFailure? reason;

  /// [_FaceKind.onWeb]: the service's own search.
  final String? url;

  /// Its content's identity: a new pick fades too.
  Object get key => (kind, candidate?.url, more, reason, url);

  static _TileFace of(ServiceSlot slot, ShareElsewhereState state) {
    final shown = state.shown(slot.service);
    return switch (slot.result) {
      ServiceFound(:final candidates) when shown != null => _TileFace(
        _FaceKind.match,
        candidate: shown,
        more: candidates.length - 1,
      ),
      ServiceFailed(:final reason) => _TileFace(_FaceKind.failed, reason: reason),
      ServiceEmpty() => const _TileFace(_FaceKind.notFound),
      ServiceSearchOnWeb(:final url) => _TileFace(_FaceKind.onWeb, url: url),
      _ => const _TileFace(_FaceKind.searching),
    };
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
    final face = _TileFace.of(slot, state);
    final candidate = face.candidate;
    final url = face.url;
    final radius = BorderRadius.circular(ShareElsewhereTokens.tileRadius);
    final surface = Theme.of(context).colorScheme.surfaceContainerHigh;
    return TweenAnimationBuilder<Color?>(
      // A faint wash of the service's colour once it has a match, fading with the content.
      tween: ColorTween(
        end: face.kind == _FaceKind.match
            ? serviceWash(context, service, surface, ShareElsewhereTokens.tileWash)
            : surface,
      ),
      duration: _fillDuration(context),
      curve: Easing.standard,
      builder: (context, color, child) =>
          Material(color: color, borderRadius: radius, clipBehavior: Clip.antiAlias, child: child),
      child: ShareTarget(
        url: candidate?.url,
        actions: actions,
        onShare: candidate != null
            ? () => actions.onShare(candidate)
            : url != null
            ? () => actions.onOpen(url)
            : null,
        borderRadius: radius,
        child: _TileColumn(
          service: service,
          name: name,
          buttons: _fillInPlace(
            context,
            alignment: AlignmentDirectional.centerEnd,
            // A new pick changes what 分享 sends, not the buttons: no fade.
            child: KeyedSubtree(key: ValueKey(face.kind), child: _buttons(context, face, name)),
          ),
          bottom: Stack(
            children: [
              const _TileSizer(),
              Positioned.fill(
                child: _fillInPlace(
                  context,
                  alignment: AlignmentDirectional.bottomStart,
                  child: KeyedSubtree(
                    key: ValueKey(face.key),
                    // Laid out from the bottom edge; never pushing the tile taller.
                    child: OverflowBox(
                      alignment: AlignmentDirectional.bottomStart,
                      minHeight: 0,
                      maxHeight: double.infinity,
                      child: _lower(context, face),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buttons(BuildContext context, _TileFace face, String name) {
    final strings = ShareElsewhereStrings.of(context);
    final service = slot.service;
    final search = ShareIconButton(
      icon: YoinSymbols.search,
      label: strings.search,
      style: ShareIconStyle.outlined,
      onTap: () => actions.onRepick(service),
    );
    final buttons = switch (face.kind) {
      _FaceKind.searching => const <Widget>[],
      _FaceKind.match => [
        search,
        ShareIconButton(
          icon: YoinSymbols.share,
          label: strings.shareOn(name),
          style: ShareIconStyle.filled,
          onTap: () {
            final shown = state.shown(service);
            if (shown != null) actions.onShare(shown);
          },
        ),
      ],
      _FaceKind.failed => [
        search,
        ShareIconButton(
          icon: YoinSymbols.replay,
          label: strings.retry,
          style: ShareIconStyle.tonal,
          onTap: () => actions.onRetry(service),
        ),
      ],
      _FaceKind.notFound => [search],
      _FaceKind.onWeb => [
        ShareIconButton(
          icon: YoinSymbols.launch,
          label: strings.searchOn(name),
          style: ShareIconStyle.outlined,
          onTap: () => actions.onOpen(face.url!),
        ),
      ],
    };
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        for (var i = 0; i < buttons.length; i++) ...[
          if (i > 0) const SizedBox(width: ShareElsewhereTokens.buttonGap),
          buttons[i],
        ],
      ],
    );
  }

  /// The tile's lower part, laid out from its bottom edge in the room [_TileSizer] holds.
  Widget _lower(BuildContext context, _TileFace face) {
    final strings = ShareElsewhereStrings.of(context);
    final service = slot.service;
    switch (face.kind) {
      case _FaceKind.searching:
        return Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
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
            // "其余 N 条"'s line, so the bars sit where the match will.
            const SizedBox(height: ShareElsewhereTokens.moreTop + ShareElsewhereTokens.moreHeight),
          ],
        );
      case _FaceKind.match:
        final more = face.more;
        return Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _TileMatch(candidate: face.candidate!, subject: state.subject),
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
                            style: Theme.of(
                              context,
                            ).textTheme.labelMedium!.copyWith(color: Theme.of(context).colorScheme.primary),
                          ),
                        ),
                      )
                    : null,
              ),
            ),
          ],
        );
      case _FaceKind.failed:
        return _TileNote(face.reason == ShareFailure.rateLimited ? strings.rateLimited : strings.failed);
      case _FaceKind.notFound:
        return _TileNote(strings.noResults);
      case _FaceKind.onWeb:
        return _TileNote(strings.searchInApps);
    }
  }
}

/// The room of the tallest lower part a tile can show (a two-line title over a
/// meta line with its badge, and "其余 N 条" under them), measured in the
/// tile's own type and never drawn: every face lays out inside it, so a tile is
/// one height from its skeleton to its answer, at any text size.
class _TileSizer extends StatelessWidget {
  const _TileSizer();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return _invisible(
      Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const SizedBox.square(dimension: ShareElsewhereTokens.cover),
              const SizedBox(width: ShareElsewhereTokens.coverGap),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('\n', maxLines: 2, style: theme.textTheme.bodyMedium!.copyWith(fontWeight: FontWeight.w500)),
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: Row(
                        children: [
                          Text(' ', maxLines: 1, style: theme.textTheme.bodySmall),
                          // SameRecordingBadge's height, without its words.
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: ShareElsewhereTokens.badgePadV),
                            child: Text(
                              ' ',
                              maxLines: 1,
                              style: theme.textTheme.labelSmall!.copyWith(fontWeight: FontWeight.w600),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: ShareElsewhereTokens.moreTop + ShareElsewhereTokens.moreHeight),
        ],
      ),
    );
  }
}

/// Row 1: the logo and the buttons on its centre line; the name; then [bottom].
class _TileColumn extends StatelessWidget {
  const _TileColumn({required this.service, required this.name, required this.buttons, required this.bottom});

  final MusicLinkService service;
  final String name;
  final Widget buttons;
  final Widget bottom;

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
                Align(alignment: AlignmentDirectional.centerEnd, child: buttons),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.only(top: ShareElsewhereTokens.nameTop),
            child: Text(
              name,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.titleSmall!.copyWith(
                fontWeight: FontWeight.w600,
                color: theme.colorScheme.onSurface,
              ),
            ),
          ),
          const SizedBox(height: ShareElsewhereTokens.matchTop),
          bottom,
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

BorderRadius _segment(int index, int count) {
  const outer = Radius.circular(ShareElsewhereTokens.segmentOuter);
  const inner = Radius.circular(ShareElsewhereTokens.segmentInner);
  final top = index == 0 ? outer : inner;
  final bottom = index == count - 1 ? outer : inner;
  return BorderRadius.only(topLeft: top, topRight: top, bottomLeft: bottom, bottomRight: bottom);
}

/// The services Yoin can't search, as one group of full-width rows under the tiles (owner 2026-12-16, YOI-99): each
/// its mark, its name and 去平台里搜, opening the service's own search for the words. Final from the first frame
/// (Android WebSearchRows).
class _WebSearchRows extends StatelessWidget {
  const _WebSearchRows({required this.slots, required this.actions});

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
        for (final (i, slot) in slots.indexed) ...[
          if (i > 0) const SizedBox(height: ShareElsewhereTokens.segmentGap),
          Semantics(
            key: ValueKey('row-${slot.service.wire}'),
            button: true,
            label: strings.searchOn(strings.service(slot.service)),
            excludeSemantics: true,
            child: Material(
              color: scheme.surfaceContainerHigh,
              borderRadius: _segment(i, slots.length),
              clipBehavior: Clip.antiAlias,
              child: InkWell(
                onTap: switch (slot.result) {
                  ServiceSearchOnWeb(:final url) => () => actions.onOpen(url),
                  _ => null,
                },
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
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              strings.service(slot.service),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: theme.textTheme.titleSmall!.copyWith(
                                color: scheme.onSurface,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            Text(
                              strings.searchInApps,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: theme.textTheme.bodySmall!.copyWith(color: scheme.onSurfaceVariant),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(width: ShareElsewhereTokens.webGap),
                      Icon(YoinSymbols.launch, size: ShareElsewhereTokens.webLaunch, color: scheme.onSurfaceVariant),
                    ],
                  ),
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

/// Nothing anywhere (under the tiles, each saying so): a short line, the text-only share, and where to change the words.
class _NothingFound extends StatelessWidget {
  const _NothingFound({required this.state, required this.actions});

  final ShareElsewhereState state;
  final ShareElsewhereActions actions;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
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
        ],
      ),
    );
  }
}
