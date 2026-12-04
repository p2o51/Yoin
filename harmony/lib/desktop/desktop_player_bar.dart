import 'package:flutter/gestures.dart' show kTouchSlop;
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../memories/copy/memory_copy.dart';
import '../nowplaying/devices/devices_pill.dart' show devicesShownFor;
import '../nowplaying/haptics.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/nowplaying_strings.dart';
import '../nowplaying/playhead_clock.dart';
import '../nowplaying/rating_and_heart.dart';
import '../nowplaying/transport.dart' show PlayModeButton, playModeNaturalWidth;
import '../nowplaying/wave_progress_bar.dart';
import '../playback/play_mode.dart';
import '../shell/bar_edit_pose.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/shapes/cookie_unit.dart';
import 'desktop_layout.dart';
import 'desktop_shell_frame.dart' show DesktopShellColors;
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

/// The bar's volume, 0–1 ([DesktopVolume]).
final desktopVolumeProvider = NotifierProvider<DesktopVolume, double>(DesktopVolume.new);

/// The bar's volume. Kept here, not in the player: HarmonyOS's player takes no output volume from Dart
/// (AVPlayer's own volume carries Volume leveling's gain, `replay_gain.dart`), so the slider and the mute
/// key move this value only, for the session, until the engine has a volume of its own to wire it to.
class DesktopVolume extends Notifier<double> {
  /// What unmuting returns to.
  double _beforeMute = 1;

  @override
  double build() => 1;

  void setLevel(double level) {
    state = level.clamp(0.0, 1.0);
    if (state > 0) _beforeMute = state;
  }

  void toggleMute() {
    if (state > 0) {
      _beforeMute = state;
      state = 0;
    } else {
      state = _beforeMute > 0 ? _beforeMute : 1;
    }
  }
}

/// The desktop shell's playback bar (owner 2026-12-03, reshaped 2026-12-04 after Spotify macOS): one
/// band only a little taller than its cover ([DesktopShellTokens.barHeight]).
///
/// - **Start**: the cover, title and artist (a click opens the Now Playing panel), the score in its
///   cookie, and the heart. Pressing and holding the heart raises a vertical rating bar above it;
///   dragging up or down sets the score and letting go writes it once, as Now Playing's bar does.
/// - **Centre**: PREVIOUS (a bare glyph) · PLAY | PAUSE (a short pill) · NEXT (a bare glyph), over
///   Now Playing's wave with the elapsed time before it and the song's length after it.
/// - **End**: Now Playing's play-mode key in its plain form (a bare glyph, primary with a dot under it
///   when not list loop; list loop → shuffle → repeat one; hold to split), the volume
///   (speaker key + slim slider; the slider steps out first when the end runs short), then Note (write at
///   this second), Queue, Devices (where the service has them) and Focus.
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
                child: _Transport(state: playing),
              ),
              Expanded(
                child: Align(
                  alignment: AlignmentDirectional.centerEnd,
                  child: _Tools(tools: tools, actions: actions, state: playing),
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

/// The centre: PREVIOUS · PLAY | PAUSE · NEXT over the wave with its times. Greyed and inert with nothing
/// playing.
class _Transport extends ConsumerWidget {
  const _Transport({required this.state});

  final NowPlayingContent? state;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = this.state;
    final strings = NowPlayingStrings.of(context);
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    final playing = state?.isPlaying ?? false;
    return IgnorePointer(
      ignoring: state == null,
      child: Opacity(
        opacity: state == null ? DesktopShellTokens.disabledAlpha : 1,
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            SizedBox(
              height: DesktopShellTokens.barKeyRow,
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  _BareKey(
                    key: const ValueKey('desktop-bar-previous'),
                    icon: YoinSymbols.skipPreviousFilled,
                    label: strings.cdSkipPrevious,
                    onTap: () {
                      YoinHaptics.tick();
                      vm.previous();
                    },
                  ),
                  const SizedBox(width: DesktopShellTokens.barKeyGap),
                  _PlayPill(
                    playing: playing,
                    label: playing ? strings.cdPause : strings.cdPlay,
                    onTap: () {
                      YoinHaptics.click();
                      vm.togglePlayPause();
                    },
                  ),
                  const SizedBox(width: DesktopShellTokens.barKeyGap),
                  _BareKey(
                    key: const ValueKey('desktop-bar-next'),
                    icon: YoinSymbols.skipNextFilled,
                    label: strings.cdSkipNext,
                    onTap: () {
                      YoinHaptics.tick();
                      vm.next();
                    },
                  ),
                ],
              ),
            ),
            SizedBox(
              height: DesktopShellTokens.barProgressRow,
              child: Row(
                children: [
                  _ElapsedTime(clock: clock),
                  const SizedBox(width: DesktopShellTokens.barTimeGap),
                  Expanded(
                    child: _BarWave(
                      clock: clock,
                      isPlaying: state?.isWavePlaying ?? false,
                      durationMs: state?.durationMs,
                      onSeek: vm.seekToFraction,
                    ),
                  ),
                  const SizedBox(width: DesktopShellTokens.barTimeGap),
                  _TimeText(formatPlaybackTime(state?.durationMs ?? 0), alignEnd: false),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// PREVIOUS / NEXT: the glyph alone, onSurface, with only a round hover / press wash.
class _BareKey extends StatelessWidget {
  const _BareKey({super.key, required this.icon, required this.label, required this.onTap});

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return IconButton(
      onPressed: onTap,
      tooltip: label,
      iconSize: DesktopShellTokens.barKeyIcon,
      constraints: const BoxConstraints.tightFor(width: DesktopShellTokens.barKey, height: DesktopShellTokens.barKey),
      padding: EdgeInsets.zero,
      style: IconButton.styleFrom(
        foregroundColor: colors.onSurface,
        backgroundColor: Colors.transparent,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
      ),
      icon: Icon(icon, color: colors.onSurface),
    );
  }
}

/// PLAY | PAUSE: a short primary pill (Now Playing's long PAUSE word pill, cut down to its glyph); the
/// glyphs cross-fade and the pill gives a little under the pointer.
class _PlayPill extends StatefulWidget {
  const _PlayPill({required this.playing, required this.label, required this.onTap});

  final bool playing;
  final String label;
  final VoidCallback onTap;

  @override
  State<_PlayPill> createState() => _PlayPillState();
}

class _PlayPillState extends State<_PlayPill> with TickerProviderStateMixin {
  late final SpringValue _scale = SpringValue(vsync: this, initial: 1, spring: YoinSprings.standardFastSpatial);
  late final SpringValue _glyph = SpringValue(
    vsync: this,
    initial: widget.playing ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_PlayPill oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.playing != widget.playing) _drive(_glyph, widget.playing ? 1 : 0);
  }

  @override
  void dispose() {
    _scale.dispose();
    _glyph.dispose();
    super.dispose();
  }

  void _drive(SpringValue v, double target) =>
      MediaQuery.disableAnimationsOf(context) ? v.snapTo(target) : v.animateTo(target);

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Tooltip(
      message: widget.label,
      child: Semantics(
        button: true,
        label: widget.label,
        excludeSemantics: true,
        child: AnimatedBuilder(
          animation: Listenable.merge([_scale.animation, _glyph.animation]),
          builder: (context, _) {
            final g = _glyph.value.clamp(0.0, 1.0);
            return Transform.scale(
              scale: _scale.value,
              child: Material(
                key: const ValueKey('desktop-bar-play'),
                color: colors.primary,
                shape: const StadiumBorder(),
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                  onTap: widget.onTap,
                  onHighlightChanged: (down) => _drive(_scale, down ? DesktopShellTokens.barPlayPressScale : 1),
                  child: SizedBox(
                    width: DesktopShellTokens.barPlayWidth,
                    height: DesktopShellTokens.barKey,
                    child: Stack(
                      alignment: Alignment.center,
                      children: [
                        Opacity(
                          opacity: 1 - g,
                          child: Icon(
                            YoinSymbols.playFilled,
                            size: DesktopShellTokens.barPlayIcon,
                            color: colors.onPrimary,
                          ),
                        ),
                        Opacity(
                          opacity: g,
                          child: Icon(
                            YoinSymbols.pauseFilled,
                            size: DesktopShellTokens.barPlayIcon,
                            color: colors.onPrimary,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

/// Now Playing's wave in the progress row: its 40 touch box is laid so the 18 indicator at the box's foot
/// sits on the row's centre line (the box hangs above the row; only the row takes the pointer).
class _BarWave extends StatelessWidget {
  const _BarWave({required this.clock, required this.isPlaying, required this.durationMs, required this.onSeek});

  final PlayheadClock clock;
  final bool isPlaying;
  final int? durationMs;
  final ValueChanged<double> onSeek;

  @override
  Widget build(BuildContext context) => Stack(
    clipBehavior: Clip.none,
    children: [
      Positioned(
        left: 0,
        right: 0,
        top: DesktopShellTokens.barProgressRow / 2 - (WaveBarMetrics.touchHeight - WaveBarMetrics.indicatorHeight / 2),
        height: WaveBarMetrics.touchHeight,
        child: WaveProgressBar(
          clock: clock,
          isPlaying: isPlaying,
          durationMs: durationMs,
          visible: true,
          onSeek: onSeek,
        ),
      ),
    ],
  );
}

/// The elapsed time, rebuilt only when the shown second changes.
class _ElapsedTime extends StatefulWidget {
  const _ElapsedTime({required this.clock});

  final PlayheadClock clock;

  @override
  State<_ElapsedTime> createState() => _ElapsedTimeState();
}

class _ElapsedTimeState extends State<_ElapsedTime> {
  late String _text = formatPlaybackTime(widget.clock.positionMs());

  @override
  void initState() {
    super.initState();
    widget.clock.addListener(_onTick);
  }

  @override
  void didUpdateWidget(_ElapsedTime oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.clock != widget.clock) {
      oldWidget.clock.removeListener(_onTick);
      widget.clock.addListener(_onTick);
      _onTick();
    }
  }

  @override
  void dispose() {
    widget.clock.removeListener(_onTick);
    super.dispose();
  }

  void _onTick() {
    final next = formatPlaybackTime(widget.clock.positionMs());
    if (next != _text && mounted) setState(() => _text = next);
  }

  @override
  Widget build(BuildContext context) => _TimeText(_text, alignEnd: true);
}

/// A time beside the wave: labelMedium, tabular, quiet; set toward the wave.
class _TimeText extends StatelessWidget {
  const _TimeText(this.text, {required this.alignEnd});

  final String text;
  final bool alignEnd;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ConstrainedBox(
      constraints: const BoxConstraints(minWidth: DesktopShellTokens.barTimeMinWidth),
      child: Text(
        text,
        textAlign: alignEnd ? TextAlign.end : TextAlign.start,
        maxLines: 1,
        softWrap: false,
        style: theme.textTheme.labelMedium!.copyWith(
          color: theme.colorScheme.onSurfaceVariant,
          fontFeatures: const [FontFeature.tabularFigures()],
        ),
      ),
    );
  }
}

/// The end group: play mode, volume, then Note, Queue, Devices, Focus. The volume's slider steps out when
/// the group would not fit beside the centre.
class _Tools extends ConsumerWidget {
  const _Tools({required this.tools, required this.actions, required this.state});

  final DesktopBarTools tools;
  final DesktopBarActions actions;
  final NowPlayingContent? state;

  /// The group's width with the slider (four or five tools).
  static double fullWidth({required bool devices}) {
    final keys = devices ? 4 : 3;
    return DesktopShellTokens.barPlayMode +
        DesktopShellTokens.barGroupGap +
        DesktopShellTokens.barKey +
        DesktopShellTokens.barVolumeSlider +
        DesktopShellTokens.barGroupGap +
        keys * DesktopShellTokens.toolSize +
        (keys - 1) * DesktopShellTokens.toolGap;
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = DesktopStrings.of(context);
    final state = this.state;
    final enabled = state != null;
    final devices = devicesShownFor(state?.track.id.provider);
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    return LayoutBuilder(
      builder: (context, constraints) {
        final slider = constraints.maxWidth >= fullWidth(devices: devices);
        return Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            IgnorePointer(
              ignoring: !enabled,
              child: Opacity(
                opacity: enabled ? 1 : DesktopShellTokens.disabledAlpha,
                child: PlayModeButton(
                  key: const ValueKey('desktop-bar-play-mode'),
                  height: DesktopShellTokens.barPlayMode,
                  splitWidth: playModeNaturalWidth(DesktopShellTokens.barPlayMode),
                  iconSize: DesktopShellTokens.barPlayModeIcon,
                  mode: state?.playMode ?? PlayMode.defaultMode,
                  onSetPlayMode: vm.setPlayMode,
                  plain: true,
                  plainGround: DesktopShellColors.of(Theme.of(context).colorScheme).room,
                ),
              ),
            ),
            const SizedBox(width: DesktopShellTokens.barGroupGap),
            _Volume(slider: slider),
            const SizedBox(width: DesktopShellTokens.barGroupGap),
            DesktopRoundKey(
              icon: YoinSymbols.editNote,
              label: strings.writeNote,
              shortcut: 'Ctrl N',
              selected: tools.noteOpen,
              enabled: enabled,
              quiet: true,
              dense: true,
              onTap: actions.onNote,
            ),
            const SizedBox(width: DesktopShellTokens.toolGap),
            DesktopRoundKey(
              icon: YoinSymbols.queue,
              label: strings.queue,
              enabled: enabled,
              quiet: true,
              dense: true,
              onTap: actions.onQueue,
            ),
            if (devices) ...[
              const SizedBox(width: DesktopShellTokens.toolGap),
              DesktopRoundKey(
                icon: YoinSymbols.devices,
                label: strings.devices,
                enabled: enabled,
                quiet: true,
                dense: true,
                onTap: actions.onDevices,
              ),
            ],
            const SizedBox(width: DesktopShellTokens.toolGap),
            DesktopRoundKey(
              icon: tools.focusOpen ? YoinSymbols.fullscreenExit : YoinSymbols.fullscreen,
              label: strings.focus,
              shortcut: 'Ctrl L',
              selected: tools.focusOpen,
              enabled: enabled,
              quiet: true,
              dense: true,
              onTap: actions.onFocus,
            ),
          ],
        );
      },
    );
  }
}

/// The speaker key (mute / unmute) and, with room, a slim slider ([desktopVolumeProvider]).
class _Volume extends ConsumerWidget {
  const _Volume({required this.slider});

  final bool slider;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final colors = Theme.of(context).colorScheme;
    final strings = DesktopStrings.of(context);
    final level = ref.watch(desktopVolumeProvider);
    final volume = ref.read(desktopVolumeProvider.notifier);
    final muted = level <= 0;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        IconButton(
          key: const ValueKey('desktop-bar-mute'),
          onPressed: volume.toggleMute,
          tooltip: muted ? strings.unmute : strings.mute,
          iconSize: DesktopShellTokens.toolIconSize,
          constraints: const BoxConstraints.tightFor(
            width: DesktopShellTokens.barKey,
            height: DesktopShellTokens.barKey,
          ),
          padding: EdgeInsets.zero,
          style: IconButton.styleFrom(
            foregroundColor: colors.onSurfaceVariant,
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
          ),
          icon: Icon(muted ? YoinSymbols.volumeMute : YoinSymbols.volumeUp, color: colors.onSurfaceVariant),
        ),
        if (slider)
          SizedBox(
            width: DesktopShellTokens.barVolumeSlider,
            child: SliderTheme(
              data: SliderTheme.of(context).copyWith(
                trackHeight: DesktopShellTokens.barVolumeTrack,
                activeTrackColor: colors.primary,
                inactiveTrackColor: waveTrackColor(colors),
                thumbColor: colors.primary,
                overlayColor: colors.primary.withValues(alpha: 0.12),
                thumbShape: const RoundSliderThumbShape(enabledThumbRadius: DesktopShellTokens.barVolumeThumb),
                overlayShape: const RoundSliderOverlayShape(overlayRadius: DesktopShellTokens.barVolumeOverlay),
                trackShape: const RoundedRectSliderTrackShape(),
                tickMarkShape: SliderTickMarkShape.noTickMark,
                showValueIndicator: ShowValueIndicator.never,
              ),
              child: Slider(
                key: const ValueKey('desktop-bar-volume'),
                value: level,
                onChanged: volume.setLevel,
                label: strings.volume,
                semanticFormatterCallback: (v) => '${strings.volume} ${(v * 100).round()}%',
              ),
            ),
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
