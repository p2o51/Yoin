import 'package:flutter/gestures.dart' show kTouchSlop;
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../memories/copy/memory_copy.dart';
import '../nowplaying/devices/devices_pill.dart' show devicesShownFor;
import '../nowplaying/haptics.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/playhead_clock.dart';
import '../nowplaying/rating_and_heart.dart';
import '../nowplaying/transport.dart';
import '../playback/play_mode.dart';
import '../shell/bar_edit_pose.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/shapes/cookie_unit.dart';
import 'desktop_layout.dart';
import 'desktop_strings.dart';
import 'desktop_title_row.dart';

/// Which of the bar's tools are lit.
@immutable
final class DesktopBarTools {
  const DesktopBarTools({this.focusOpen = false, this.noteOpen = false, this.panelOpen = false});

  final bool focusOpen;
  final bool noteOpen;
  final bool panelOpen;
}

/// The bar's actions that leave the bar (the shell's).
@immutable
final class DesktopBarActions {
  const DesktopBarActions({
    required this.onOpenPanel,
    required this.onFocus,
    required this.onQueue,
    required this.onDevices,
    required this.onNote,
  });

  final VoidCallback onOpenPanel;
  final VoidCallback onFocus;
  final VoidCallback onQueue;
  final VoidCallback onDevices;
  final VoidCallback onNote;
}

/// The desktop shell's playback bar (owner 2026-12-03; Android DesktopPlayerBar):
///
/// - **Start**: the cover, title and artist (a click opens the Now Playing panel), the score in its
///   cookie, and the heart. Pressing and holding the heart raises a vertical rating bar above it;
///   dragging up or down sets the score and letting go writes it once, as Now Playing's bar does.
/// - **Centre**: Now Playing's own transport ([TransportControls]): the PAUSE pill and NEXT on top,
///   PREVIOUS and the wave with its times below (no play-mode key).
/// - **End**: Focus, Queue, Devices (where the service has them) and Note (write at this second).
///
/// While Home is being edited the bar is Home's [Undo | Add] [Done] instead ([editPose]).
class DesktopPlayerBar extends ConsumerWidget {
  const DesktopPlayerBar({super.key, required this.tools, required this.actions, this.editPose});

  final DesktopBarTools tools;
  final DesktopBarActions actions;
  final BarEditPose? editPose;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final pose = editPose;
    if (pose != null && pose.editing) return _EditActions(pose: pose);
    final state = ref.watch(nowPlayingViewModelProvider);
    final playing = state is NowPlayingContent ? state : null;
    return LayoutBuilder(
      builder: (context, constraints) {
        final centre = desktopBarCentreWidth(constraints.maxWidth);
        return Padding(
          padding: const EdgeInsetsDirectional.only(
            start: DesktopShellTokens.barStartPadding,
            end: DesktopShellTokens.barEndPadding,
          ),
          child: Row(
            children: [
              Expanded(
                child: Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: playing == null ? null : _Identity(state: playing, onOpenPanel: actions.onOpenPanel),
                ),
              ),
              SizedBox(
                width: centre,
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: DesktopShellTokens.barVerticalPadding),
                  child: _Transport(state: playing),
                ),
              ),
              Expanded(
                child: Align(
                  alignment: AlignmentDirectional.centerEnd,
                  child: _Tools(tools: tools, actions: actions, enabled: playing != null),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}

class _Identity extends StatelessWidget {
  const _Identity({required this.state, required this.onOpenPanel});

  final NowPlayingContent state;
  final VoidCallback onOpenPanel;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final strings = DesktopStrings.of(context);
    final track = state.track;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Flexible(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: DesktopShellTokens.barIdentityMaxWidth),
            child: Material(
              type: MaterialType.transparency,
              child: InkWell(
                onTap: onOpenPanel,
                borderRadius: BorderRadius.circular(DesktopShellTokens.barIdentityRadius),
                child: Semantics(
                  button: true,
                  label: '${track.title ?? ''}, ${track.artist ?? ''}, ${strings.nowPlaying}',
                  excludeSemantics: true,
                  child: Padding(
                    padding: const EdgeInsets.all(DesktopShellTokens.barIdentityPadding),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        CoverArt(
                          cover: track.coverArt,
                          size: DesktopShellTokens.barCover,
                          radius: DesktopShellTokens.barCoverRadius,
                        ),
                        const SizedBox(width: DesktopShellTokens.barCoverGap),
                        Flexible(
                          child: Column(
                            mainAxisSize: MainAxisSize.min,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                track.title ?? '',
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: theme.textTheme.titleSmall!.copyWith(
                                  color: colors.onSurface,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                              Text(
                                track.artist ?? '',
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: theme.textTheme.bodySmall!.copyWith(color: colors.onSurfaceVariant),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
        const SizedBox(width: DesktopShellTokens.barScoreGap),
        DesktopScoreCookie(rating: state.rating),
        const SizedBox(width: DesktopShellTokens.barHeartGap),
        DesktopHeldHeart(
          songKey: state.songKey,
          rating: state.rating,
          starred: state.isStarred,
          canFavorite: state.canFavorite,
          canRate: state.canRate,
        ),
      ],
    );
  }
}

/// The score in its 12-sided cookie (the Memories seal's shape); an outline where the song isn't rated.
class DesktopScoreCookie extends StatelessWidget {
  const DesktopScoreCookie({super.key, required this.rating});

  final double? rating;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final strings = DesktopStrings.of(context);
    final rating = this.rating;
    final label = rating == null ? null : MemoryScores.text(rating);
    return Semantics(
      label: label == null ? strings.unrated : strings.rated(label),
      excludeSemantics: true,
      child: SizedBox.square(
        dimension: DesktopShellTokens.scoreCookie,
        child: CustomPaint(
          painter: _CookiePainter(
            fill: label == null ? null : colors.tertiaryContainer,
            outline: label == null ? colors.outlineVariant : null,
          ),
          child: label == null
              ? null
              : Center(
                  child: Text(
                    label,
                    style: theme.textTheme.labelMedium!.copyWith(
                      color: colors.onTertiaryContainer,
                      fontWeight: FontWeight.w700,
                      fontFeatures: const [FontFeature.tabularFigures()],
                    ),
                  ),
                ),
        ),
      ),
    );
  }
}

class _CookiePainter extends CustomPainter {
  const _CookiePainter({this.fill, this.outline});

  final Color? fill;
  final Color? outline;

  @override
  void paint(Canvas canvas, Size size) {
    final path = CookieUnit.at(size.center(Offset.zero), size.shortestSide / 2);
    if (fill case final fill?) canvas.drawPath(path, Paint()..color = fill);
    if (outline case final outline?) {
      canvas.drawPath(
        path,
        Paint()
          ..color = outline
          ..style = PaintingStyle.stroke
          ..strokeWidth = DesktopShellTokens.scoreCookieStroke,
      );
    }
  }

  @override
  bool shouldRepaint(_CookiePainter oldDelegate) => oldDelegate.fill != fill || oldDelegate.outline != outline;
}

/// The heart: a click likes, a press and hold rates. While held, a vertical rating bar stands above the
/// heart and follows the pointer up and down ([DesktopShellTokens.ratingDragPerPoint] per point); the
/// value is written once, on release, and only after a drag — a hold let go where it started writes
/// nothing (an unrated song stays unrated).
class DesktopHeldHeart extends ConsumerStatefulWidget {
  const DesktopHeldHeart({
    super.key,
    required this.songKey,
    required this.rating,
    required this.starred,
    required this.canFavorite,
    required this.canRate,
  });

  final String songKey;
  final double? rating;
  final bool starred;
  final bool canFavorite;
  final bool canRate;

  @override
  ConsumerState<DesktopHeldHeart> createState() => _DesktopHeldHeartState();
}

class _DesktopHeldHeartState extends ConsumerState<DesktopHeldHeart> with TickerProviderStateMixin {
  final OverlayPortalController _popup = OverlayPortalController();
  final LayerLink _link = LayerLink();
  late final SpringValue _scale = SpringValue(vsync: this, initial: 1, spring: YoinSprings.defaultSpatial);

  bool _held = false;
  bool _moved = false;
  double _start = 0;
  double _draft = 0;
  double? _stored;

  @override
  void didUpdateWidget(DesktopHeldHeart oldWidget) {
    super.didUpdateWidget(oldWidget);
    // A new song cancels a hold without writing.
    if (oldWidget.songKey != widget.songKey && _held) _end(commit: false);
  }

  @override
  void dispose() {
    _scale.dispose();
    super.dispose();
  }

  void _drive(double target) =>
      MediaQuery.disableAnimationsOf(context) ? _scale.snapTo(target) : _scale.animateTo(target);

  void _begin() {
    if (!widget.canRate) return;
    YoinHaptics.longPress();
    _stored = widget.rating;
    _start = widget.rating ?? 0;
    _draft = _start;
    _moved = false;
    setState(() => _held = true);
    _drive(DesktopShellTokens.heartHoldScale);
    _popup.show();
  }

  void _move(double dy) {
    if (!_held) return;
    if (!_moved && dy.abs() < kTouchSlop) return;
    _moved = true;
    final next = heldRatingAt(_start, dy);
    if (next != _draft) {
      YoinHaptics.segmentTick();
      setState(() => _draft = next);
    }
  }

  void _end({required bool commit}) {
    if (!_held) return;
    final write = shouldCommitHeldRating(lifted: commit, moved: _moved, stored: _stored, draft: _draft);
    setState(() => _held = false);
    _popup.hide();
    _drive(1);
    if (write) ref.read(nowPlayingViewModelProvider.notifier).commitRating(_draft);
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = DesktopStrings.of(context);
    final starred = widget.starred;
    return CompositedTransformTarget(
      link: _link,
      child: OverlayPortal(
        controller: _popup,
        overlayChildBuilder: (context) => CompositedTransformFollower(
          link: _link,
          targetAnchor: Alignment.topCenter,
          followerAnchor: Alignment.bottomCenter,
          offset: const Offset(0, -DesktopShellTokens.ratingBarLift + DesktopShellTokens.heart),
          child: Align(
            alignment: Alignment.bottomCenter,
            widthFactor: 1,
            heightFactor: 1,
            child: IgnorePointer(
              child: Material(
                key: const ValueKey('desktop-held-rating'),
                color: colors.surfaceContainerHigh,
                elevation: DesktopShellTokens.ratingPopupElevation,
                borderRadius: BorderRadius.circular(DesktopShellTokens.ratingPopupRadius),
                child: Padding(
                  padding: const EdgeInsets.all(DesktopShellTokens.ratingPopupPadding),
                  child: SizedBox(
                    width: DesktopShellTokens.ratingBarWidth,
                    height: DesktopShellTokens.ratingBarHeight,
                    child: RatingSlider(rating: _draft, onCommit: (_) {}, songKey: widget.songKey),
                  ),
                ),
              ),
            ),
          ),
        ),
        child: Semantics(
          button: true,
          label: strings.like,
          hint: widget.canRate ? strings.holdToRate : null,
          toggled: widget.canFavorite ? starred : null,
          onTap: widget.canFavorite ? ref.read(nowPlayingViewModelProvider.notifier).toggleFavorite : null,
          excludeSemantics: true,
          child: MouseRegion(
            cursor: SystemMouseCursors.click,
            child: GestureDetector(
              key: const ValueKey('desktop-heart'),
              behavior: HitTestBehavior.opaque,
              onTap: widget.canFavorite
                  ? () {
                      YoinHaptics.click();
                      ref.read(nowPlayingViewModelProvider.notifier).toggleFavorite();
                    }
                  : null,
              onLongPressStart: (_) => _begin(),
              onLongPressMoveUpdate: (d) => _move(d.offsetFromOrigin.dy),
              onLongPressEnd: (_) => _end(commit: true),
              onLongPressCancel: () => _end(commit: false),
              child: AnimatedBuilder(
                animation: _scale.animation,
                builder: (context, child) => Transform.scale(scale: _scale.value, child: child),
                child: Container(
                  width: DesktopShellTokens.heart,
                  height: DesktopShellTokens.heart,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    color: starred ? colors.tertiary : Colors.transparent,
                  ),
                  child: Icon(
                    starred ? YoinSymbols.favoriteFilled : YoinSymbols.favorite,
                    size: DesktopShellTokens.toolIconSize,
                    color: starred ? colors.onTertiary : colors.onSurfaceVariant,
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Now Playing's own transport at the bar's size: PAUSE + NEXT over PREVIOUS + the wave, times beside it.
class _Transport extends ConsumerStatefulWidget {
  const _Transport({required this.state});

  final NowPlayingContent? state;

  @override
  ConsumerState<_Transport> createState() => _TransportState();
}

class _TransportState extends ConsumerState<_Transport> {
  final ValueNotifier<TransportKey> _pressed = ValueNotifier(TransportKey.none);

  @override
  void dispose() {
    _pressed.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final state = widget.state;
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    return IgnorePointer(
      ignoring: state == null,
      child: Opacity(
        opacity: state == null ? DesktopShellTokens.disabledAlpha : 1,
        child: LayoutBuilder(
          // The transport pads itself by Now Playing's column padding: let it overhang the centre by that.
          builder: (context, constraints) => OverflowBox(
            minWidth: constraints.maxWidth + 2 * NowPlayingTokens.columnPadding,
            maxWidth: constraints.maxWidth + 2 * NowPlayingTokens.columnPadding,
            child: TransportControls(
              isPlaying: state?.isPlaying ?? false,
              isWavePlaying: state?.isWavePlaying ?? false,
              playMode: state?.playMode ?? PlayMode.repeatAll,
              clock: clock,
              durationMs: state?.durationMs,
              labelsUnder: false,
              waveVisible: true,
              controlSize: DesktopShellTokens.barControlSize,
              showPlayMode: false,
              onPlayPause: vm.togglePlayPause,
              onNext: vm.next,
              onPrevious: vm.previous,
              onSetPlayMode: vm.setPlayMode,
              onSeek: vm.seekToFraction,
              pressed: _pressed,
            ),
          ),
        ),
      ),
    );
  }
}

class _Tools extends ConsumerWidget {
  const _Tools({required this.tools, required this.actions, required this.enabled});

  final DesktopBarTools tools;
  final DesktopBarActions actions;
  final bool enabled;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = DesktopStrings.of(context);
    final provider = ref.watch(
      nowPlayingViewModelProvider.select((s) => s is NowPlayingContent ? s.track.id.provider : null),
    );
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        DesktopRoundKey(
          icon: tools.focusOpen ? YoinSymbols.fullscreenExit : YoinSymbols.fullscreen,
          label: strings.focus,
          shortcut: 'Ctrl L',
          selected: tools.focusOpen,
          enabled: enabled,
          quiet: true,
          onTap: actions.onFocus,
        ),
        const SizedBox(width: DesktopShellTokens.toolGap),
        DesktopRoundKey(
          icon: YoinSymbols.queue,
          label: strings.queue,
          enabled: enabled,
          quiet: true,
          onTap: actions.onQueue,
        ),
        if (devicesShownFor(provider)) ...[
          const SizedBox(width: DesktopShellTokens.toolGap),
          DesktopRoundKey(
            icon: YoinSymbols.devices,
            label: strings.devices,
            enabled: enabled,
            quiet: true,
            onTap: actions.onDevices,
          ),
        ],
        const SizedBox(width: DesktopShellTokens.toolGap),
        DesktopRoundKey(
          icon: YoinSymbols.editNote,
          label: strings.writeNote,
          shortcut: 'Ctrl N',
          selected: tools.noteOpen,
          enabled: enabled,
          quiet: true,
          onTap: actions.onNote,
        ),
      ],
    );
  }
}

/// Home edit mode's [Undo | Add] [Done], in the bar's place while Home is being edited.
class _EditActions extends StatelessWidget {
  const _EditActions({required this.pose});

  final BarEditPose pose;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    final slot = pose.leftSlot;
    final add = slot == BarEditLeftSlot.add;
    return Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        FilledButton.tonalIcon(
          onPressed: slot == BarEditLeftSlot.undoDisabled ? null : pose.onLeftSlot,
          icon: Icon(add ? YoinSymbols.add : YoinSymbols.undo, size: DesktopShellTokens.editIcon),
          label: Text(add ? strings.add : strings.undo),
        ),
        const SizedBox(width: DesktopShellTokens.editGap),
        FilledButton.icon(
          onPressed: pose.onDone,
          icon: const Icon(YoinSymbols.check, size: DesktopShellTokens.editIcon),
          label: Text(strings.done),
        ),
      ],
    );
  }
}
