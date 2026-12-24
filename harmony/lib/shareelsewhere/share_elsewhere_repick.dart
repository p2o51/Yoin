/// A card's 搜索: re-pick that service's link (Android ShareElsewhereRepick.kt).
/// The search field holds the words the service was searched with (the title
/// and artist to begin with); a search runs on that service alone; a tap on a
/// result puts it on the card, whose 分享 then sends it.
library;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/openin/music_link.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../nowplaying/haptics.dart';
import '../settings/ai_settings_screen.dart' show AiSpringSwap;
import '../theme/tokens.dart';
import '../ui/brand/service_logos.dart';
import '../ui/component/search_clear_button.dart';
import 'share_elsewhere_parts.dart';
import 'share_elsewhere_strings.dart';

class RepickContent extends StatefulWidget {
  const RepickContent({
    super.key,
    required this.service,
    required this.state,
    required this.onSearch,
    required this.onPick,
    required this.onRetry,
    this.bottomPadding = 0,
    this.rowKey,
  });

  final MusicLinkService service;
  final ShareElsewhereState state;
  final ValueChanged<String> onSearch;
  final ValueChanged<ShareCandidate> onPick;
  final VoidCallback onRetry;
  final double bottomPadding;

  /// Names a result row for the tips' demo touch.
  final Key? Function(int index)? rowKey;

  @override
  State<RepickContent> createState() => _RepickContentState();
}

class _RepickContentState extends State<RepickContent> {
  late final TextEditingController _query = TextEditingController(text: widget.state.queryFor(widget.service));

  /// Each phase keeps its State (the list's scroll) while it fades out.
  final _phases = <Object, GlobalKey>{};

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final result = widget.state.repickOf(widget.service);
    if (result == null) return const SizedBox.shrink();
    final shown = widget.state.shown(widget.service);
    final bottom = widget.bottomPadding;
    // A new search's results are a list of their own, even when they come while the old ones still fade.
    final phase = switch (result) {
      ServiceFound() => (ServiceFound, widget.state.queryFor(widget.service)),
      final other => (other.runtimeType, ''),
    };
    final body = switch (result) {
      ServiceLoading() => Padding(
        padding: const EdgeInsets.all(ShareElsewhereTokens.inset),
        child: SkeletonBreath(
          builder: (context, alpha) => Column(
            children: [
              for (var i = 0; i < 3; i++) ...[
                if (i > 0) const SizedBox(height: ShareElsewhereTokens.segmentGap),
                Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(color: scheme.surfaceContainerHigh, borderRadius: _segment(i, 3)),
                  child: Row(
                    children: [
                      SkeletonBlock(
                        width: ShareElsewhereTokens.repickCover,
                        height: ShareElsewhereTokens.repickCover,
                        alpha: alpha,
                        radius: ShapeTokens.thumb,
                      ),
                      const SizedBox(width: 14),
                      Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          SkeletonBlock(width: 140, height: 14, alpha: alpha),
                          const SizedBox(height: 6),
                          SkeletonBlock(width: 96, height: 10, alpha: alpha),
                        ],
                      ),
                    ],
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
      ServiceFound(:final candidates) => ConstrainedBox(
        constraints: const BoxConstraints(maxHeight: ShareElsewhereTokens.repickListMax),
        child: ListView.separated(
          shrinkWrap: true,
          padding: EdgeInsets.fromLTRB(
            ShareElsewhereTokens.inset,
            ShareElsewhereTokens.inset,
            ShareElsewhereTokens.inset,
            ShareElsewhereTokens.inset + bottom,
          ),
          itemCount: candidates.length,
          separatorBuilder: (_, _) => const SizedBox(height: ShareElsewhereTokens.segmentGap),
          itemBuilder: (context, i) => KeyedSubtree(
            key: widget.rowKey?.call(i),
            child: PickRow(
              candidate: candidates[i],
              subject: widget.state.subject,
              radius: _segment(i, candidates.length),
              selected: candidates[i].url == shown?.url,
              onTap: () => widget.onPick(candidates[i]),
            ),
          ),
        ),
      ),
      ServiceFailed(:final reason) => Padding(
        padding: EdgeInsets.fromLTRB(ShareElsewhereTokens.titleInset, 20, ShareElsewhereTokens.inset, 24 + bottom),
        child: Row(
          children: [
            Expanded(
              child: Text(
                reason == ShareFailure.rateLimited ? strings.rateLimited : strings.failed,
                style: theme.textTheme.bodyMedium!.copyWith(color: scheme.onSurfaceVariant),
              ),
            ),
            TextButton(onPressed: widget.onRetry, child: Text(strings.retry)),
          ],
        ),
      ),
      _ => Padding(
        padding: EdgeInsets.fromLTRB(ShareElsewhereTokens.titleInset, 20, ShareElsewhereTokens.titleInset, 24 + bottom),
        child: Text(strings.noResults, style: theme.textTheme.bodyMedium!.copyWith(color: scheme.onSurfaceVariant)),
      ),
    };
    final fieldStyle = theme.textTheme.bodyLarge!.copyWith(color: scheme.onSurface);
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(ShareElsewhereTokens.titleInset, 0, ShareElsewhereTokens.titleInset, 12),
          child: Row(
            children: [
              ServiceBadge(widget.service, size: ShareElsewhereTokens.repickBadge),
              const SizedBox(width: 12),
              Expanded(
                child: Semantics(
                  header: true,
                  child: Text(
                    strings.repickTitle(strings.service(widget.service)),
                    style: theme.textTheme.titleMedium!.copyWith(fontWeight: FontWeight.w600, color: scheme.onSurface),
                  ),
                ),
              ),
            ],
          ),
        ),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: ShareElsewhereTokens.inset),
          child: Container(
            height: ShareElsewhereTokens.repickField,
            padding: const EdgeInsets.only(left: 18, right: 6),
            decoration: ShapeDecoration(color: scheme.surfaceContainerHighest, shape: const StadiumBorder()),
            child: Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _query,
                    maxLines: 1,
                    textInputAction: TextInputAction.search,
                    onSubmitted: (_) => widget.onSearch(_query.text),
                    style: fieldStyle,
                    cursorColor: scheme.primary,
                    decoration: InputDecoration.collapsed(
                      hintText: strings.searchHint,
                      hintStyle: fieldStyle.copyWith(color: scheme.onSurfaceVariant),
                    ),
                  ),
                ),
                SearchClearButton(controller: _query),
                const SizedBox(width: 4),
                SizedBox.square(
                  dimension: ShareElsewhereTokens.repickFieldButton,
                  child: IconButton.filledTonal(
                    padding: EdgeInsets.zero,
                    tooltip: strings.search,
                    onPressed: () {
                      YoinHaptics.contextClick();
                      widget.onSearch(_query.text);
                    },
                    icon: const Icon(YoinSymbols.search, size: 20),
                  ),
                ),
              ],
            ),
          ),
        ),
        AiSpringSwap(
          childKey: phase,
          child: KeyedSubtree(key: _phases.putIfAbsent(phase, GlobalKey.new), child: body),
        ),
        const SizedBox(height: 4),
      ],
    );
  }
}

BorderRadius _segment(int index, int count) {
  const outer = Radius.circular(ShareElsewhereTokens.segmentOuter);
  const inner = Radius.circular(ShareElsewhereTokens.segmentInner);
  final top = index == 0 ? outer : inner;
  final bottom = index == count - 1 ? outer : inner;
  return BorderRadius.only(topLeft: top, topRight: top, bottomLeft: bottom, bottomRight: bottom);
}

/// A candidate in the re-pick list: its cover, title, artist and facts; 换成这个 / Use, or a check when it's on the card.
class PickRow extends StatelessWidget {
  const PickRow({
    super.key,
    required this.candidate,
    required this.subject,
    required this.radius,
    required this.selected,
    required this.onTap,
  });

  final ShareCandidate candidate;
  final ShareSubject subject;
  final BorderRadius radius;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    return Material(
      color: selected ? scheme.secondaryContainer : scheme.surfaceContainerHigh,
      borderRadius: radius,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: () {
          YoinHaptics.contextClick();
          onTap();
        },
        child: Padding(
          padding: const EdgeInsets.symmetric(
            horizontal: ShareElsewhereTokens.repickRowPadH,
            vertical: ShareElsewhereTokens.repickRowPadV,
          ),
          child: Row(
            children: [
              CandidateArt(candidate, size: ShareElsewhereTokens.repickCover),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      candidate.title,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.bodyLarge!.copyWith(color: scheme.onSurface),
                    ),
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: CandidateMeta(
                        candidate: candidate,
                        subject: subject,
                        withArtist: candidate.kind != ShareKind.artist,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 8),
              if (selected)
                Icon(YoinSymbols.check, size: 20, color: scheme.primary)
              else
                TextButton(onPressed: onTap, child: Text(strings.use, style: theme.textTheme.labelLarge)),
            ],
          ),
        ),
      ),
    );
  }
}
