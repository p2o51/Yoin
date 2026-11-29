part of 'now_playing_screen.dart';

typedef _TT = TabletopTokens;

/// Where the kickstand layout splits a [height] tall page: the display ends
/// at the hinge's top (the hinge in this page's coordinates), the fold gap
/// stays empty, the deck takes the rest. No hinge reading: a centred 50 / 50 split.
({double display, double gap}) tabletopSplit(double height, Rect? hinge) {
  if (hinge == null) return (display: height / 2, gap: 0);
  final display = hinge.top.clamp(0.0, height);
  final gap = math.max(0.0, math.min(hinge.bottom, height) - display);
  return (display: display, gap: gap);
}

/// The kickstand display's cover: min(width × 0.42 − 32, display − 104), at least 96. Kept for the
/// Tabletop tip's demo; the player itself is the two columns' hinge form (_HingePane).
double tabletopCoverSize(double paneWidth, double displayHeight) => math.max(
  _TT.coverMin,
  math.min(paneWidth * _TT.coverWidthShare - _TT.coverWidthInset, displayHeight - _TT.coverHeightInset),
);

/// The eyebrow's words (the Tabletop tip's demo): the kind of place over its name (none: the kind alone, a little stronger).
class TabletopEyebrow extends StatelessWidget {
  const TabletopEyebrow({super.key, required this.kind, this.name});

  final String kind;
  final String? name;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final name = this.name;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          kind,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: text.labelSmall!.copyWith(
            color: colors.onSurfaceVariant.withValues(alpha: name == null ? 0.72 : 0.55),
          ),
        ),
        if (name != null)
          Text(
            name,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: text.labelMedium!.copyWith(color: colors.onSurface),
          ),
      ],
    );
  }
}

/// The old deck's expand-lyrics key, kept for the Tabletop tip's demo (PlaybackControls onExpandLyrics): a round
/// filled key, tertiaryContainer at rest and primary while the lyrics lead,
/// its colours on the effects spring; UnfoldMore / UnfoldLess.
class TabletopExpandLyricsKey extends StatefulWidget {
  const TabletopExpandLyricsKey({
    super.key,
    required this.expanded,
    required this.size,
    required this.label,
    required this.onTap,
  });

  final bool expanded;
  final double size;
  final String label;
  final VoidCallback onTap;

  @override
  State<TabletopExpandLyricsKey> createState() => _TabletopExpandLyricsKeyState();
}

class _TabletopExpandLyricsKeyState extends State<TabletopExpandLyricsKey> with TickerProviderStateMixin {
  late final SpringValue _on = SpringValue(
    vsync: this,
    initial: widget.expanded ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(TabletopExpandLyricsKey oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (MediaQuery.disableAnimationsOf(context)) {
      _on.snapTo(widget.expanded ? 1 : 0);
    } else {
      _on.animateTo(widget.expanded ? 1 : 0);
    }
  }

  @override
  void dispose() {
    _on.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return AnimatedBuilder(
      animation: _on.animation,
      builder: (context, _) {
        final t = _on.value.clamp(0.0, 1.0);
        final container = Color.lerp(colors.tertiaryContainer, colors.primary, t)!;
        final content = Color.lerp(colors.onTertiaryContainer, colors.onPrimary, t)!;
        return SizedBox.square(
          key: const ValueKey('np-tabletop-expand-lyrics'),
          dimension: widget.size,
          child: ExpressiveSurfaceButton(
            shapes: const InteractionShapes.fixed(CornerRadii.full),
            height: widget.size,
            color: container,
            contentColor: content,
            semanticLabel: widget.label,
            onTap: widget.onTap,
            child: Icon(
              widget.expanded ? YoinSymbols.unfoldLess : YoinSymbols.unfoldMore,
              size: widget.size * 0.5,
              color: content,
            ),
          ),
        );
      },
    );
  }
}

/// A posture swap into or out of the hinge layout (fold ⇄ half fold): the
/// bodies cross-fade on the fast effects spring while the incoming one
/// scales up from 0.88 and the outgoing one down to it on the Expressive
/// spring (AnimatedContent "nowPlayingPosture"; no shared elements — the
/// hinge resizes the window mid-measure). Other swaps are left to their bodies.
class NowPlayingPostureSwap extends StatefulWidget {
  const NowPlayingPostureSwap({super.key, required this.tabletop, required this.child});

  final bool tabletop;
  final Widget child;

  @override
  State<NowPlayingPostureSwap> createState() => _NowPlayingPostureSwapState();
}

class _NowPlayingPostureSwapState extends State<NowPlayingPostureSwap> with TickerProviderStateMixin {
  /// 0 → 1 as the incoming body arrives.
  late final SpringValue _fade = SpringValue(vsync: this, initial: 1, spring: YoinSprings.fastEffects);
  late final SpringValue _scale = SpringValue(vsync: this, initial: 1, spring: YoinSprings.defaultSpatial);
  Widget? _outgoing;
  bool _outgoingTabletop = false;

  @override
  void initState() {
    super.initState();
    _fade.animation.addStatusListener(_onStatus);
  }

  @override
  void didUpdateWidget(NowPlayingPostureSwap oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.tabletop == widget.tabletop) return;
    if (MediaQuery.disableAnimationsOf(context)) {
      _outgoing = null;
      return;
    }
    _outgoing = oldWidget.child;
    _outgoingTabletop = oldWidget.tabletop;
    _fade.snapTo(0);
    _fade.animateTo(1);
    _scale.snapTo(0);
    _scale.animateTo(1);
  }

  void _onStatus(AnimationStatus status) {
    if (status == AnimationStatus.completed && _outgoing != null && _fade.value >= 0.999) {
      setState(() => _outgoing = null);
    }
  }

  @override
  void dispose() {
    _fade.animation.removeStatusListener(_onStatus);
    _fade.dispose();
    _scale.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final outgoing = _outgoing;
    return AnimatedBuilder(
      animation: Listenable.merge([_fade.animation, _scale.animation]),
      builder: (context, _) {
        final f = _fade.value.clamp(0.0, 1.0);
        final s = _scale.value;
        const from = _TT.postureSwapScale;
        // The same wrapper either way, keyed by posture: a body keeps its state from incoming to outgoing.
        Widget body(
          bool tabletop,
          Widget child, {
          required double opacity,
          required double scale,
          bool outgoing = false,
        }) => KeyedSubtree(
          key: ValueKey(tabletop),
          child: IgnorePointer(
            ignoring: outgoing,
            child: Opacity(
              opacity: opacity,
              child: Transform.scale(scale: scale, child: child),
            ),
          ),
        );
        return Stack(
          fit: StackFit.expand,
          children: [
            if (outgoing != null && f < 0.999)
              body(_outgoingTabletop, outgoing, opacity: 1 - f, scale: 1 + (from - 1) * s, outgoing: true),
            body(
              widget.tabletop,
              widget.child,
              opacity: outgoing == null ? 1 : f,
              scale: outgoing == null ? 1 : from + (1 - from) * s,
            ),
          ],
        );
      },
    );
  }
}
