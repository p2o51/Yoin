/// Share elsewhere's shared parts (Android ui/shareelsewhere/ShareElsewhereParts.kt):
/// what the controls do, the service's badge and name, the "same recording"
/// badge and "other version" note, a candidate's art and facts, the reference
/// at the top (a tap turns it into the search field), the skeleton, the
/// entry stagger and the sheet's own handle.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter/services.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/openin/music_link.dart';
import '../data/shareelsewhere/share_elsewhere_matcher.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../nowplaying/haptics.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/brand/service_logos.dart';
import '../ui/component/media_artwork.dart';
import '../ui/component/meta_line.dart';
import '../ui/component/yoin_dropdown_menu.dart';
import 'share_elsewhere_strings.dart';

/// What the panel's controls do; the sheet wires them to Share Kit, the clipboard and the browser.
final class ShareElsewhereActions {
  const ShareElsewhereActions({
    this.onShare = _candidateNoop,
    this.onShareAggregate = _stringNoop,
    this.onCopy = _stringNoop,
    this.onOpen = _stringNoop,
    this.onRetry = _serviceNoop,
    this.onSearch = _stringNoop,
    this.onShareTextOnly = _noop,
    this.onRepick = _serviceNoop,
    this.onSearchService = _serviceQueryNoop,
    this.onPick = _pickNoop,
  });

  final void Function(ShareCandidate candidate) onShare;
  final void Function(String url) onShareAggregate;
  final void Function(String url) onCopy;
  final void Function(String url) onOpen;
  final void Function(MusicLinkService service) onRetry;
  final void Function(String query) onSearch;
  final VoidCallback onShareTextOnly;

  /// A card's 搜索: open the re-pick for that service.
  final void Function(MusicLinkService service) onRepick;

  /// The re-pick's search, on one service.
  final void Function(MusicLinkService service, String query) onSearchService;

  /// Put a candidate on a service's card.
  final void Function(MusicLinkService service, ShareCandidate candidate) onPick;

  static void _noop() {}
  static void _stringNoop(String _) {}
  static void _candidateNoop(ShareCandidate _) {}
  static void _serviceNoop(MusicLinkService _) {}
  static void _serviceQueryNoop(MusicLinkService _, String _) {}
  static void _pickNoop(MusicLinkService _, ShareCandidate _) {}
}

/// A faint wash of [service]'s brand colour over [over].
Color serviceWash(BuildContext context, MusicLinkService service, Color over, [double alpha = 0.14]) =>
    Color.alphaBlend(serviceLogoInk(context, service).withValues(alpha: alpha), over);

/// m:ss, or h:mm:ss past an hour.
String formatShareDuration(int seconds) {
  final h = seconds ~/ 3600;
  final m = (seconds % 3600) ~/ 60;
  final s = seconds % 60;
  String two(int v) => v.toString().padLeft(2, '0');
  return h > 0 ? '$h:${two(m)}:${two(s)}' : '$m:${two(s)}';
}

const _tabular = [FontFeature.tabularFigures()];

/// "同版 / Same recording": the only emphasised badge, for an ISRC match.
class SameRecordingBadge extends StatelessWidget {
  const SameRecordingBadge({super.key});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Container(
      padding: const EdgeInsets.symmetric(
        horizontal: ShareElsewhereTokens.badgePadH,
        vertical: ShareElsewhereTokens.badgePadV,
      ),
      decoration: ShapeDecoration(color: scheme.primaryContainer, shape: const StadiumBorder()),
      child: Text(
        ShareElsewhereStrings.of(context).sameRecording,
        maxLines: 1,
        softWrap: false,
        style: Theme.of(
          context,
        ).textTheme.labelSmall!.copyWith(fontWeight: FontWeight.w600, color: scheme.onPrimaryContainer),
      ),
    );
  }
}

/// "不同版本 / Other version": the title names another version than the
/// reference's. Plain text in the muted accent (tertiary), like an off length.
class OtherVersionLabel extends StatelessWidget {
  const OtherVersionLabel({super.key});

  @override
  Widget build(BuildContext context) => Text(
    ShareElsewhereStrings.of(context).otherVersion,
    maxLines: 1,
    style: Theme.of(
      context,
    ).textTheme.labelSmall!.copyWith(fontWeight: FontWeight.w600, color: Theme.of(context).colorScheme.tertiary),
  );
}

IconData _kindIcon(ShareKind kind) => switch (kind) {
  ShareKind.track => YoinSymbols.musicNote,
  ShareKind.album => YoinSymbols.album,
  ShareKind.artist => YoinSymbols.artist,
};

/// A candidate's cover (round for an artist).
class CandidateArt extends StatelessWidget {
  const CandidateArt(this.candidate, {super.key, required this.size});

  final ShareCandidate candidate;
  final double size;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: size,
    child: MediaArtwork(
      url: candidate.artworkUrl,
      fallbackIcon: _kindIcon(candidate.kind),
      radius: ShapeTokens.thumb,
      circle: candidate.kind == ShareKind.artist,
      decodeWidth: (size * 3).round(),
      fallbackIconSize: size * 0.5,
    ),
  );
}

/// A candidate's length in tabular figures, in the tertiary colour when it is
/// off the reference's by more than a few seconds (or another version).
class CandidateLength extends StatelessWidget {
  const CandidateLength(this.candidate, this.subject, {super.key, this.weight});

  final ShareCandidate candidate;
  final ShareSubject subject;
  final FontWeight? weight;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final off = candidate.otherVersion || ShareElsewhereMatcher.durationOff(subject, candidate);
    return Text(
      formatShareDuration(candidate.durationSec!),
      maxLines: 1,
      style: Theme.of(context).textTheme.bodySmall!.copyWith(
        fontFeatures: _tabular,
        fontWeight: weight,
        color: off ? scheme.tertiary : scheme.onSurfaceVariant,
      ),
    );
  }
}

/// A candidate's verification line (CandidateMeta): the badge when it is the
/// same recording, then its quiet MetaLine (artist when [withArtist], album,
/// year / tracks), and its length at the end.
class CandidateMeta extends StatelessWidget {
  const CandidateMeta({super.key, required this.candidate, required this.subject, required this.withArtist});

  final ShareCandidate candidate;
  final ShareSubject subject;
  final bool withArtist;

  @override
  Widget build(BuildContext context) {
    final strings = ShareElsewhereStrings.of(context);
    final theme = Theme.of(context);
    final groups = <MetaGroup>[
      if (withArtist && (candidate.artist?.trim().isNotEmpty ?? false)) MetaPlain(candidate.artist!),
      if (candidate.album?.trim().isNotEmpty ?? false) MetaMuted(candidate.album!),
      if (candidate.year != null) MetaMuted('${candidate.year}'),
      if (candidate.trackCount != null) MetaMuted(strings.tracks(candidate.trackCount!)),
      if (candidate.viaAggregate && candidate.match != ShareMatch.sameRecording) MetaMuted(strings.viaAggregate),
    ];
    final seconds = candidate.durationSec;
    return Row(
      children: [
        if (candidate.match == ShareMatch.sameRecording) ...[
          const SameRecordingBadge(),
          const SizedBox(width: 8),
        ] else if (candidate.otherVersion) ...[
          const OtherVersionLabel(),
          const SizedBox(width: 10),
        ],
        if (groups.isNotEmpty)
          Flexible(
            child: MetaLine(
              groups: groups,
              style: theme.textTheme.bodySmall,
              color: theme.colorScheme.onSurfaceVariant,
              overflow: MetaOverflow.share,
            ),
          ),
        if (seconds != null && seconds > 0) ...[
          const SizedBox(width: 12),
          CandidateLength(candidate, subject, weight: FontWeight.w500),
        ],
      ],
    );
  }
}

/// Copy link / Open in browser for [url], from the press ([anchor]): the
/// secondary actions on anything shareable, behind a hold.
Future<void> showShareTargetMenu(
  BuildContext context, {
  required Rect anchor,
  required String url,
  required ShareElsewhereActions actions,
}) async {
  final strings = ShareElsewhereStrings.of(context);
  YoinHaptics.longPress();
  final choice = await showYoinDropdownMenu<String>(
    context: context,
    anchor: anchor,
    items: [
      YoinMenuItem(value: 'copy', label: strings.copyLink, icon: YoinSymbols.copy),
      YoinMenuItem(value: 'open', label: strings.openWeb, icon: YoinSymbols.launch),
    ],
  );
  switch (choice) {
    case 'copy':
      actions.onCopy(url);
    case 'open':
      actions.onOpen(url);
  }
}

/// A shareable surface: a tap shares, a hold opens Copy link / Open in browser
/// at the press (Android Modifier.shareTarget); screen readers get the two as
/// custom actions. [url] null: no menu (nothing to copy yet); [onShare] null:
/// no tap. The widget stays the same either way, so what it wraps keeps its
/// state as a tile fills in.
class ShareTarget extends StatelessWidget {
  const ShareTarget({
    super.key,
    required this.url,
    required this.actions,
    required this.onShare,
    required this.borderRadius,
    required this.child,
  });

  final String? url;
  final ShareElsewhereActions actions;
  final VoidCallback? onShare;
  final BorderRadius borderRadius;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final strings = ShareElsewhereStrings.of(context);
    final url = this.url;
    final onShare = this.onShare;
    return Semantics(
      customSemanticsActions: url == null
          ? null
          : {
              CustomSemanticsAction(label: strings.copyLink): () => actions.onCopy(url),
              CustomSemanticsAction(label: strings.openWeb): () => actions.onOpen(url),
            },
      child: Material(
        type: MaterialType.transparency,
        child: InkWell(
          borderRadius: borderRadius,
          onTap: onShare == null
              ? null
              : () {
                  YoinHaptics.contextClick();
                  onShare();
                },
          onLongPress: url == null
              ? null
              : () => showShareTargetMenu(context, anchor: globalRectOf(context), url: url, actions: actions),
          onSecondaryTap: url == null
              ? null
              : () => showShareTargetMenu(context, anchor: globalRectOf(context), url: url, actions: actions),
          child: child,
        ),
      ),
    );
  }
}

/// The item being shared, pinned at the top as the ruler every candidate is
/// read against: its cover, title, artist / album and length. Quieter than
/// the candidates. A tap turns its lines into the search field.
class SourceReference extends StatefulWidget {
  const SourceReference({
    super.key,
    required this.subject,
    required this.query,
    required this.onSearch,
    this.initiallyEditing = false,
  });

  final ShareSubject subject;
  final String query;
  final ValueChanged<String> onSearch;
  final bool initiallyEditing;

  @override
  State<SourceReference> createState() => _SourceReferenceState();
}

class _SourceReferenceState extends State<SourceReference> {
  late bool _editing = widget.initiallyEditing;
  late final TextEditingController _field = TextEditingController(text: widget.query)
    ..selection = TextSelection(baseOffset: 0, extentOffset: widget.query.length);

  @override
  void dispose() {
    _field.dispose();
    super.dispose();
  }

  void _edit() {
    YoinHaptics.tick();
    _field
      ..text = widget.query
      ..selection = TextSelection(baseOffset: 0, extentOffset: widget.query.length);
    setState(() => _editing = true);
  }

  void _submit(String value) {
    setState(() => _editing = false);
    widget.onSearch(value);
  }

  @override
  Widget build(BuildContext context) {
    final strings = ShareElsewhereStrings.of(context);
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final subject = widget.subject;
    final groups = <MetaGroup>[
      if (subject.kind != ShareKind.artist && (subject.artist?.trim().isNotEmpty ?? false)) MetaPlain(subject.artist!),
      if (subject.album?.trim().isNotEmpty ?? false) MetaMuted(subject.album!),
      if (subject.year != null) MetaMuted('${subject.year}'),
      if (subject.trackCount != null) MetaMuted(strings.tracks(subject.trackCount!)),
    ];
    final seconds = subject.kind == ShareKind.track ? subject.durationSec : null;
    final titleStyle = theme.textTheme.bodyLarge!.copyWith(fontWeight: FontWeight.w600, color: scheme.onSurface);
    final content = Padding(
      padding: const EdgeInsets.symmetric(
        horizontal: ShareElsewhereTokens.sourcePadH,
        vertical: ShareElsewhereTokens.sourcePadV,
      ),
      child: Row(
        children: [
          SizedBox.square(
            dimension: ShareElsewhereTokens.sourceCover,
            child: MediaArtwork(
              url: subject.coverUrl,
              fallbackIcon: _kindIcon(subject.kind),
              radius: ShapeTokens.thumb,
              circle: subject.kind == ShareKind.artist,
              decodeWidth: 144,
            ),
          ),
          const SizedBox(width: ShareElsewhereTokens.sourceCoverGap),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                if (subject.sourceName case final source?)
                  Text(
                    strings.sourceOn(source),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.labelMedium!.copyWith(color: scheme.onSurfaceVariant),
                  ),
                if (_editing)
                  Container(
                    margin: const EdgeInsets.only(top: 2),
                    padding: const EdgeInsets.symmetric(
                      horizontal: ShareElsewhereTokens.fieldPadH,
                      vertical: ShareElsewhereTokens.fieldPadV,
                    ),
                    decoration: BoxDecoration(
                      color: scheme.surfaceContainerHighest,
                      borderRadius: BorderRadius.circular(ShareElsewhereTokens.fieldRadius),
                    ),
                    child: TextField(
                      controller: _field,
                      autofocus: true,
                      maxLines: 1,
                      textInputAction: TextInputAction.search,
                      onSubmitted: _submit,
                      style: titleStyle,
                      cursorColor: scheme.primary,
                      decoration: InputDecoration.collapsed(
                        hintText: strings.searchHint,
                        hintStyle: titleStyle.copyWith(fontWeight: FontWeight.w400, color: scheme.onSurfaceVariant),
                      ),
                    ),
                  )
                else ...[
                  Text(subject.title, maxLines: 1, overflow: TextOverflow.ellipsis, style: titleStyle),
                  Row(
                    children: [
                      if (groups.isNotEmpty)
                        Flexible(
                          child: MetaLine(
                            groups: groups,
                            style: theme.textTheme.bodySmall,
                            color: scheme.onSurfaceVariant,
                            overflow: MetaOverflow.share,
                          ),
                        ),
                      if (seconds != null && seconds > 0) ...[
                        const SizedBox(width: 12),
                        Text(
                          formatShareDuration(seconds),
                          maxLines: 1,
                          style: theme.textTheme.bodySmall!.copyWith(
                            fontFeatures: _tabular,
                            fontWeight: FontWeight.w500,
                            color: scheme.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ],
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
    if (_editing) return content;
    return Semantics(
      button: true,
      onTapHint: strings.editSearch,
      child: Material(
        type: MaterialType.transparency,
        child: InkWell(
          borderRadius: BorderRadius.circular(ShareElsewhereTokens.sourceRadius),
          onTap: _edit,
          child: content,
        ),
      ),
    );
  }
}

/// The skeleton's breathing alpha, shared so every placeholder below it pulses together.
class SkeletonBreath extends StatefulWidget {
  const SkeletonBreath({super.key, required this.builder});

  final Widget Function(BuildContext context, double alpha) builder;

  @override
  State<SkeletonBreath> createState() => _SkeletonBreathState();
}

class _SkeletonBreathState extends State<SkeletonBreath> with SingleTickerProviderStateMixin {
  late final AnimationController _breath = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: ShareElsewhereTokens.skeletonBreathMs),
  );

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // Reduced motion: the placeholders hold still.
    if (MediaQuery.disableAnimationsOf(context)) {
      _breath.stop();
      _breath.value = 1;
    } else if (!_breath.isAnimating) {
      _breath.repeat(reverse: true);
    }
  }

  @override
  void dispose() {
    _breath.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _breath,
    builder: (context, _) => widget.builder(
      context,
      ShareElsewhereTokens.skeletonLow +
          (ShareElsewhereTokens.skeletonHigh - ShareElsewhereTokens.skeletonLow) * _breath.value,
    ),
  );
}

/// One placeholder block.
class SkeletonBlock extends StatelessWidget {
  const SkeletonBlock({super.key, this.width, required this.height, required this.alpha, this.radius = 6});

  final double? width;
  final double height;
  final double alpha;
  final double radius;

  @override
  Widget build(BuildContext context) => Opacity(
    opacity: alpha,
    child: Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        color: Theme.of(context).colorScheme.onSurface.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(radius),
      ),
    ),
  );
}

/// Whether the panel's rows rise in one after another (off in renders and the tips' demo).
class ShareStaggerScope extends InheritedWidget {
  const ShareStaggerScope({super.key, required this.enabled, required super.child});

  final bool enabled;

  static bool of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<ShareStaggerScope>()?.enabled ?? true;

  @override
  bool updateShouldNotify(ShareStaggerScope old) => old.enabled != enabled;
}

/// Rows rise into place one after another as the sheet opens ([order] × a
/// step); a row that arrives later (a service answering) rises on its own as
/// it appears. Spatial spring for the travel, effects spring for the fade;
/// reduced motion fades in place.
class StaggerIn extends StatefulWidget {
  const StaggerIn({super.key, required this.order, required this.child});

  final int order;
  final Widget child;

  @override
  State<StaggerIn> createState() => _StaggerInState();
}

class _StaggerInState extends State<StaggerIn> with TickerProviderStateMixin {
  SpringValue? _rise;
  SpringValue? _fade;
  Timer? _delay;
  bool _enabled = true;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_rise != null || _fade != null) return;
    _enabled = ShareStaggerScope.of(context);
    if (!_enabled) return;
    final reduce = MediaQuery.disableAnimationsOf(context);
    _rise = SpringValue(vsync: this, initial: reduce ? 1 : 0, spring: YoinSprings.standardDefaultSpatial);
    _fade = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
    final steps = widget.order.clamp(0, ShareElsewhereTokens.staggerMaxSteps);
    _delay = Timer(Duration(milliseconds: steps * ShareElsewhereTokens.staggerStepMs), () {
      if (!mounted) return;
      _fade!.animateTo(1);
      _rise!.animateTo(1);
    });
  }

  @override
  void dispose() {
    _delay?.cancel();
    _rise?.dispose();
    _fade?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final rise = _rise, fade = _fade;
    if (!_enabled || rise == null || fade == null) return widget.child;
    return AnimatedBuilder(
      animation: Listenable.merge([rise.animation, fade.animation]),
      builder: (context, child) => Opacity(
        opacity: fade.value.clamp(0.0, 1.0),
        child: Transform.translate(
          offset: Offset(0, (1 - rise.value) * ShareElsewhereTokens.staggerRise),
          child: child,
        ),
      ),
      child: widget.child,
    );
  }
}

/// The sheet's handle, drawn inside its content (M3's size and colour) so it
/// stays visible at full height (ShareSheetTop).
class ShareSheetHandle extends StatelessWidget {
  const ShareSheetHandle({super.key});

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(vertical: ShareElsewhereTokens.handleAir),
    child: Center(
      child: Container(
        width: ShareElsewhereTokens.handleWidth,
        height: ShareElsewhereTokens.handleHeight,
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.onSurfaceVariant.withValues(alpha: 0.4),
          borderRadius: BorderRadius.circular(ShareElsewhereTokens.handleRadius),
        ),
      ),
    ),
  );
}

/// A round icon button of a tile (44 across, touch target included): outlined
/// (搜索, 查看), filled in the primary colour (分享) or tonal (重试).
enum ShareIconStyle { outlined, filled, tonal }

class ShareIconButton extends StatelessWidget {
  const ShareIconButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
    required this.style,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final ShareIconStyle style;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final (Color fill, Color ink, BorderSide side) = switch (style) {
      ShareIconStyle.outlined => (
        Colors.transparent,
        scheme.onSurfaceVariant,
        BorderSide(color: scheme.outline.withValues(alpha: 0.5)),
      ),
      ShareIconStyle.filled => (scheme.primary, scheme.onPrimary, BorderSide.none),
      ShareIconStyle.tonal => (scheme.secondaryContainer, scheme.onSecondaryContainer, BorderSide.none),
    };
    return Semantics(
      button: true,
      label: label,
      excludeSemantics: true,
      child: Tooltip(
        message: label,
        child: SizedBox.square(
          dimension: ShareElsewhereTokens.button,
          child: Material(
            color: fill,
            shape: CircleBorder(side: side),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              onTap: () {
                YoinHaptics.contextClick();
                onTap();
              },
              child: Icon(icon, size: ShareElsewhereTokens.buttonIcon, color: ink),
            ),
          ),
        ),
      ),
    );
  }
}

/// Copies [url] (HarmonyOS confirms nothing itself: the caller says "Link copied").
Future<void> copyShareLink(String url) => Clipboard.setData(ClipboardData(text: url));
