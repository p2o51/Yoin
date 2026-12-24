import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/gestures.dart' show kPrimaryButton, kTouchSlop, PointerDeviceKind;
import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart' show CustomSemanticsAction;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart' show activeSourceProvider, playbackEngineProvider;
import '../library/playlist_writes.dart' show playlistAbilities;
import '../nowplaying/devices/devices_pill.dart' show devicesShownFor;
import '../nowplaying/haptics.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/nowplaying_strings.dart';
import '../nowplaying/playhead_clock.dart';
import '../nowplaying/rating_and_heart.dart' show formatRating, ratingVerticalFillPath;
import '../nowplaying/repeat_off_slash.dart';
import '../nowplaying/wave_progress_bar.dart';
import '../platform/playback/playback_engine.dart' show OutputVolume;
import '../playback/play_mode.dart';
import '../playback/playback_controller.dart';
import '../shell/bar_edit_pose.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/shapes/shape_path.dart';
import 'desktop_layout.dart';
import 'desktop_rate_hold.dart';
import 'desktop_strings.dart';
import 'desktop_tip.dart';
import 'desktop_title_row.dart';

/// Which of the bar's tools are lit.
@immutable
final class DesktopBarTools {
  const DesktopBarTools({this.focusOpen = false, this.noteOpen = false, this.panelOpen = false});

  final bool focusOpen;
  final bool noteOpen;

  /// The Now Playing panel is open: the cover's arrow turns to point right.
  final bool panelOpen;
}

/// The bar's actions that leave the bar (the shell's).
@immutable
final class DesktopBarActions {
  const DesktopBarActions({
    required this.onTogglePanel,
    required this.onFocus,
    required this.onQueue,
    required this.onDevices,
    required this.onNote,
    this.onOpenAlbum,
    this.onAddToPlaylist,
  });

  /// The cover and its arrow: opens or closes the Now Playing panel.
  final VoidCallback onTogglePanel;
  final VoidCallback onFocus;
  final VoidCallback onQueue;
  final VoidCallback onDevices;
  final VoidCallback onNote;

  /// The title and artist: the song's album (null: not openable).
  final ValueChanged<NowPlayingContent>? onOpenAlbum;

  /// The heart held: Add to playlist for the song (null: none).
  final ValueChanged<NowPlayingContent>? onAddToPlaylist;
}

/// The bar's volume, 0–1 ([DesktopVolume]).
final desktopVolumeProvider = NotifierProvider<DesktopVolume, double>(DesktopVolume.new);

/// The bar's volume, for the session: Yoin's own output ([OutputVolume]), on top of Volume leveling's gain. The
/// system's media volume is not an app's to set on HarmonyOS (Android's bar moves that one).
class DesktopVolume extends Notifier<double> {
  /// What unmuting returns to.
  double _beforeMute = 1;

  @override
  double build() => 1;

  /// The bar comes or goes with the desktop shell. The touch shell has no volume of its own, so nothing there could
  /// bring a muted player back: it plays at full volume, and the bar's level returns with the bar.
  void barShown(bool shown) {
    if (state != 1) _send(shown ? state : 1);
  }

  void setLevel(double level) {
    _apply(level.clamp(0.0, 1.0));
    if (state > 0) _beforeMute = state;
  }

  void _apply(double level) {
    if (level == state) return;
    state = level;
    _send(level);
  }

  void _send(double level) {
    final engine = ref.read(playbackEngineProvider);
    if (engine is OutputVolume) {
      unawaited(
        (engine as OutputVolume)
            .setOutputVolume(level)
            .catchError((Object e) => debugPrint('desktop: volume not set: ${e.runtimeType}')),
      );
    }
  }

  void toggleMute() {
    if (state > 0) {
      _beforeMute = state;
      _apply(0);
    } else {
      _apply(_beforeMute > 0 ? _beforeMute : 1);
    }
  }
}

/// The desktop shell's playback bar, bar v3e/v3f (owner 2026-12-04, YOI-18; 2026-12-05, YOI-43; the prototype's dkBar3, as the Mac
/// and Android apps): a [DesktopShellTokens.barHeight] room framed [DesktopShellTokens.gap] in from the window.
///
/// - **Left**: Now Playing's two rows — the play key (a pill while playing, a circle while paused; the
///   width springs) and plain NEXT, shuffle and repeat at the row's end; under them plain PREVIOUS, the
///   elapsed time, the wave (20 % of the window, 200–340) and the length — then the speaker and its slim
///   slider (Yoin's own output volume; the slider gives way first).
/// - **Right**, from the window's edge in: the arrow and the cover (a click opens or closes the Now Playing
///   panel; the arrow turns to point right once it is open), the title and artist right-aligned (a click
///   opens the album), the score ring stacked above a round-backed heart, then Note, Devices, Queue, Focus.
/// - **The ring and the heart never move** (bar v3f, owner 2026-12-05, YOI-43). The ring held
///   [DesktopShellTokens.rateHoldMs] (touch or mouse) raises the rating bar above it and, for a rated song,
///   morphs in place into the clear button; see [DesktopRateHold] for what a release does. The heart likes
///   on a click and, held as long, opens Add to playlist for the song.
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
    final strings = DesktopStrings.of(context);
    final enabled = playing != null;
    final devices = devicesShownFor(playing?.track.id.provider);
    // The heart's hold, where the account can file songs into playlists (the song menu's own gate).
    final canAddToPlaylist = playlistAbilities(ref.watch(activeSourceProvider).value).canAdd;
    return LayoutBuilder(
      builder: (context, constraints) {
        final layout = desktopBarLayout(constraints.maxWidth + DesktopShellTokens.gap * 2, tools: devices ? 4 : 3);
        return Padding(
          padding: const EdgeInsetsDirectional.only(
            start: DesktopShellTokens.barStartPadding,
            end: DesktopShellTokens.barEndPadding,
          ),
          child: Row(
            children: [
              _Transport(state: playing, waveWidth: layout.waveWidth),
              _Volume(slider: layout.volumeSlider),
              const SizedBox(width: DesktopShellTokens.barSpacerMin),
              const Spacer(),
              DesktopRoundKey(
                icon: tools.focusOpen ? YoinSymbols.closeFullscreen : YoinSymbols.openInFull,
                label: strings.focus,
                shortcut: 'Ctrl L',
                selected: tools.focusOpen,
                enabled: enabled,
                quiet: true,
                dense: true,
                iconSize: DesktopShellTokens.barFocusIcon,
                onTap: actions.onFocus,
              ),
              DesktopRoundKey(
                icon: YoinSymbols.queue,
                label: strings.queue,
                enabled: enabled,
                quiet: true,
                dense: true,
                onTap: actions.onQueue,
              ),
              if (devices)
                DesktopRoundKey(
                  icon: YoinSymbols.devices,
                  label: strings.devices,
                  enabled: enabled,
                  quiet: true,
                  dense: true,
                  onTap: actions.onDevices,
                ),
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
              const SizedBox(width: DesktopShellTokens.barRateLead),
              if (playing != null)
                DesktopRateStack(
                  key: const ValueKey('desktop-rate-stack'),
                  songKey: playing.songKey,
                  score: playing.rating,
                  liked: playing.isStarred,
                  canLike: playing.canFavorite,
                  canRate: playing.canRate,
                  onToggleLike: ref.read(nowPlayingViewModelProvider.notifier).toggleFavorite,
                  onRelease: (outcome) => _onRateRelease(context, ref, playing, outcome),
                  onRingTap: () => ref.read(playbackControllerProvider.notifier).showMessage(strings.ringHint),
                  onAddToPlaylist: actions.onAddToPlaylist != null && canAddToPlaylist
                      ? () => actions.onAddToPlaylist!(playing)
                      : null,
                )
              else
                const SizedBox(width: DesktopShellTokens.heart),
              _Title(
                state: playing,
                maxWidth: layout.titleWidth,
                onOpenAlbum: playing != null && playing.track.albumId != null && actions.onOpenAlbum != null
                    ? () => actions.onOpenAlbum!(playing)
                    : null,
              ),
              _CoverKey(state: playing, panelOpen: tools.panelOpen, onTap: actions.onTogglePanel),
            ],
          ),
        );
      },
    );
  }

  /// A release in the rising bar rates (score badge + title, D8); on the clear button it clears, with Undo for
  /// [DesktopShellTokens.undoSnackbarMs]; anywhere else nothing happens. Now Playing's own rating paths.
  static Future<void> _onRateRelease(
    BuildContext context,
    WidgetRef ref,
    NowPlayingContent playing,
    DesktopRateOutcome outcome,
  ) async {
    final strings = DesktopStrings.of(context);
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final say = ref.read(playbackControllerProvider.notifier).showMessage;
    switch (outcome) {
      case DesktopRated(:final score):
        unawaited(vm.commitRating(score));
        say(
          playing.track.title ?? '',
          scoreBadge: SnackbarScoreBadge(
            score: score,
            semanticsLabel: strings.snackRatedBadge(formatRating(score)),
          ),
        );
      case DesktopRateCleared():
        final cleared = await vm.clearRating();
        if (cleared == null) return;
        say(
          strings.ratingCleared,
          actionLabel: strings.undo,
          duration: const Duration(milliseconds: DesktopShellTokens.undoSnackbarMs),
          onAction: () => unawaited(vm.restoreRating(cleared.trackId, cleared.previous)),
        );
      case DesktopRateCancelled():
        break;
    }
  }
}

// ──────────────────────────────────────────────────────────────────────────────────────────── left

/// Now Playing's two rows (prototype .b3-ctl): the play key and NEXT, shuffle and repeat at the row's end (YOI-153);
/// below, PREVIOUS, the position, the wave and the length. Greyed and inert with nothing playing.
class _Transport extends ConsumerWidget {
  const _Transport({required this.state, required this.waveWidth});

  final NowPlayingContent? state;
  final double waveWidth;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = this.state;
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    final playing = state?.isPlaying ?? false;
    final mode = state?.playMode ?? PlayMode.defaultMode;
    final repeatState = mode.isRepeatOne
        ? strings.repeatOne
        : mode.isRepeatOff
        ? strings.repeatOff
        : strings.repeatAll;
    return IgnorePointer(
      ignoring: state == null,
      child: Opacity(
        opacity: state == null ? DesktopShellTokens.disabledAlpha : 1,
        child: SizedBox(
          width: waveWidth + DesktopShellTokens.barTransportExtra,
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              SizedBox(
                height: DesktopShellTokens.barRow1,
                child: Row(
                  children: [
                    _PlayKey(
                      playing: playing,
                      label: playing ? strings.cdPause : strings.cdPlay,
                      onTap: () {
                        YoinHaptics.click();
                        vm.togglePlayPause();
                      },
                    ),
                    const SizedBox(width: DesktopShellTokens.barKeyGap),
                    _PlainKey(
                      key: const ValueKey('desktop-bar-next'),
                      icon: YoinSymbols.skipNextFilled,
                      label: strings.cdSkipNext,
                      tint: colors.onSurface,
                      onTap: () {
                        YoinHaptics.tick();
                        vm.next();
                      },
                    ),
                    const Spacer(),
                    // Shuffle and repeat, two keys (owner's YOI-18 sketch, YOI-153): each steps its own axis.
                    _ModeKey(
                      key: const ValueKey('desktop-bar-shuffle'),
                      icon: YoinSymbols.shuffle,
                      label: strings.shuffle,
                      tooltip: strings.shuffle,
                      shortcut: 'Ctrl Alt S',
                      lit: mode.shuffled,
                      toggled: mode.shuffled,
                      onTap: () {
                        YoinHaptics.tick();
                        vm.setPlayMode(mode.withShuffle(!mode.shuffled));
                      },
                    ),
                    const SizedBox(width: DesktopShellTokens.barKeyGap),
                    _ModeKey(
                      key: const ValueKey('desktop-bar-repeat'),
                      icon: mode.isRepeatOne ? YoinSymbols.repeatOne : YoinSymbols.repeat,
                      label: strings.repeat,
                      tooltip: repeatState,
                      value: repeatState,
                      lit: !mode.isRepeatOff,
                      struck: mode.isRepeatOff,
                      // off → all → one → off, shuffle kept.
                      onTap: () {
                        YoinHaptics.tick();
                        vm.setPlayMode(mode.nextRepeat());
                      },
                    ),
                  ],
                ),
              ),
              SizedBox(
                height: DesktopShellTokens.barRow2,
                child: Row(
                  children: [
                    _PlainKey(
                      key: const ValueKey('desktop-bar-previous'),
                      icon: YoinSymbols.skipPreviousFilled,
                      label: strings.cdSkipPrevious,
                      tint: colors.onSurface,
                      height: DesktopShellTokens.barRow2,
                      onTap: () {
                        YoinHaptics.tick();
                        vm.previous();
                      },
                    ),
                    const SizedBox(width: DesktopShellTokens.barKeyGap),
                    _ElapsedTime(clock: clock),
                    const SizedBox(width: DesktopShellTokens.barTimeStartGap),
                    Expanded(
                      child: _BarWave(
                        clock: clock,
                        isPlaying: state?.isWavePlaying ?? false,
                        durationMs: state?.durationMs,
                        onSeek: vm.seekToFraction,
                      ),
                    ),
                    const SizedBox(width: DesktopShellTokens.barTimeEndGap),
                    _TimeText(
                      formatPlaybackTime(state?.durationMs ?? 0),
                      alignEnd: true,
                      minWidth: DesktopShellTokens.barTimeEndMin,
                    ),
                    const SizedBox(width: DesktopShellTokens.barTimeTrail),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A plain glyph key (prototype .b3-i): no fill, a soft wash of the glyph's own colour under the pointer
/// and while pressed; [height] lets PREVIOUS stay as short as its row.
/// Shuffle or repeat (YOI-153, as on the Mac and Android): a bare glyph in a [DesktopShellTokens.barModeKey]
/// box, onSurfaceVariant at rest, primary with a [DesktopShellTokens.barModeDot] dot under it while [lit], struck
/// through while [struck] (repeat off).
/// Shuffle is a toggle ([toggled]); repeat, three states, reads its [value].
class _ModeKey extends StatefulWidget {
  const _ModeKey({
    super.key,
    required this.icon,
    required this.label,
    required this.tooltip,
    required this.lit,
    required this.onTap,
    this.shortcut,
    this.toggled,
    this.value,
    this.struck = false,
  });

  final IconData icon;
  final String label;
  final String tooltip;
  final String? shortcut;
  final bool lit;

  /// Struck through: repeat off, as on the phone.
  final bool struck;
  final VoidCallback onTap;
  final bool? toggled;
  final String? value;

  @override
  State<_ModeKey> createState() => _ModeKeyState();
}

class _ModeKeyState extends State<_ModeKey> with TickerProviderStateMixin {
  late final SpringValue _lit = SpringValue(
    vsync: this,
    initial: widget.lit ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  late final SpringValue _slash = SpringValue(
    vsync: this,
    initial: widget.struck ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_ModeKey oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.lit != widget.lit) _drive(_lit, widget.lit);
    if (oldWidget.struck != widget.struck) _drive(_slash, widget.struck);
  }

  void _drive(SpringValue spring, bool on) {
    final target = on ? 1.0 : 0.0;
    if (MediaQuery.disableAnimationsOf(context)) {
      spring.snapTo(target);
    } else {
      spring.animateTo(target);
    }
  }

  @override
  void dispose() {
    _slash.dispose();
    _lit.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    const box = DesktopShellTokens.barModeKey;
    const dot = DesktopShellTokens.barModeDot;
    final keyButton = Semantics(
      button: true,
      label: widget.label,
      toggled: widget.toggled,
      value: widget.value,
      excludeSemantics: true,
      child: AnimatedBuilder(
        animation: Listenable.merge([_lit.animation, _slash.animation]),
        builder: (context, _) {
          final lit = _lit.value.clamp(0.0, 1.0);
          final tint = Color.lerp(colors.onSurfaceVariant, colors.primary, lit)!;
          return Material(
            type: MaterialType.transparency,
            shape: const StadiumBorder(),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              onTap: widget.onTap,
              hoverColor: tint.withValues(alpha: DesktopShellTokens.barHoverAlpha),
              highlightColor: tint.withValues(alpha: DesktopShellTokens.barPressAlpha),
              splashFactory: NoSplash.splashFactory,
              child: SizedBox.square(
                dimension: box,
                child: Stack(
                  alignment: Alignment.center,
                  children: [
                    RepeatOffSlash(
                      progress: _slash.value.clamp(0.0, 1.0),
                      color: tint,
                      child: Icon(widget.icon, size: DesktopShellTokens.barKeyIcon, color: tint),
                    ),
                    // The lit dot, 2 under the glyph's foot.
                    Positioned(
                      top: (box + DesktopShellTokens.barKeyIcon) / 2 + 2,
                      child: Opacity(
                        key: const ValueKey('desktop-bar-mode-dot'),
                        opacity: lit,
                        child: Container(
                          width: dot,
                          height: dot,
                          decoration: BoxDecoration(color: tint, shape: BoxShape.circle),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    );
    if (widget.shortcut != null) {
      return DesktopTip(label: widget.tooltip, shortcut: widget.shortcut, above: true, child: keyButton);
    }
    return Tooltip(message: widget.tooltip, child: keyButton);
  }
}

class _PlainKey extends StatelessWidget {
  const _PlainKey({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
    required this.tint,
    this.height = DesktopShellTokens.barPlainKey,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final Color tint;
  final double height;

  @override
  Widget build(BuildContext context) => Tooltip(
    message: label,
    child: Semantics(
      button: true,
      label: label,
      excludeSemantics: true,
      child: Material(
        type: MaterialType.transparency,
        shape: const StadiumBorder(),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          hoverColor: tint.withValues(alpha: DesktopShellTokens.barHoverAlpha),
          highlightColor: tint.withValues(alpha: DesktopShellTokens.barPressAlpha),
          splashFactory: NoSplash.splashFactory,
          child: SizedBox(
            width: DesktopShellTokens.barPlainKey,
            height: height,
            child: Icon(icon, size: DesktopShellTokens.barKeyIcon, color: tint),
          ),
        ),
      ),
    ),
  );
}

/// PLAY | PAUSE (prototype .b3-play): a [DesktopShellTokens.barPlayPillWidth] pill while playing, a
/// circle while paused; the width springs between the two and the glyphs cross-fade.
class _PlayKey extends StatefulWidget {
  const _PlayKey({required this.playing, required this.label, required this.onTap});

  final bool playing;
  final String label;
  final VoidCallback onTap;

  @override
  State<_PlayKey> createState() => _PlayKeyState();
}

class _PlayKeyState extends State<_PlayKey> with TickerProviderStateMixin {
  late final SpringValue _pill = SpringValue(
    vsync: this,
    initial: widget.playing ? 1 : 0,
    spring: YoinSprings.defaultSpatial,
  );
  late final SpringValue _glyph = SpringValue(
    vsync: this,
    initial: widget.playing ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_PlayKey oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.playing == widget.playing) return;
    final target = widget.playing ? 1.0 : 0.0;
    if (MediaQuery.disableAnimationsOf(context)) {
      _pill.snapTo(target);
      _glyph.snapTo(target);
    } else {
      _pill.animateTo(target);
      _glyph.animateTo(target);
    }
  }

  @override
  void dispose() {
    _pill.dispose();
    _glyph.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final fg = colors.onPrimary;
    return Tooltip(
      message: widget.label,
      child: Semantics(
        button: true,
        label: widget.label,
        excludeSemantics: true,
        child: AnimatedBuilder(
          animation: Listenable.merge([_pill.animation, _glyph.animation]),
          builder: (context, _) {
            final g = _glyph.value.clamp(0.0, 1.0);
            const size = DesktopShellTokens.barPlaySize;
            final width = size + (DesktopShellTokens.barPlayPillWidth - size) * math.max(0.0, _pill.value);
            return Material(
              key: const ValueKey('desktop-bar-play'),
              color: colors.primary,
              shape: const StadiumBorder(),
              clipBehavior: Clip.antiAlias,
              child: InkWell(
                onTap: widget.onTap,
                hoverColor: fg.withValues(alpha: DesktopShellTokens.barHoverAlpha),
                highlightColor: fg.withValues(alpha: DesktopShellTokens.barPressAlpha),
                splashFactory: NoSplash.splashFactory,
                child: SizedBox(
                  width: width,
                  height: size,
                  child: Stack(
                    alignment: Alignment.center,
                    children: [
                      Opacity(
                        opacity: 1 - g,
                        child: Icon(YoinSymbols.playFilled, size: DesktopShellTokens.barPlayIcon, color: fg),
                      ),
                      Opacity(
                        opacity: g,
                        child: Icon(YoinSymbols.pauseFilled, size: DesktopShellTokens.barPlayIcon, color: fg),
                      ),
                    ],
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
        top: DesktopShellTokens.barRow2 / 2 - (WaveBarMetrics.touchHeight - WaveBarMetrics.indicatorHeight / 2),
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
  late String _text = formatPlaybackTime(widget.clock.shownPositionMs());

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
    final next = formatPlaybackTime(widget.clock.shownPositionMs());
    if (next != _text && mounted) setState(() => _text = next);
  }

  @override
  Widget build(BuildContext context) => _TimeText(_text, alignEnd: false, minWidth: DesktopShellTokens.barTimeStartMin);
}

/// A time beside the wave: 12, tabular, quiet.
class _TimeText extends StatelessWidget {
  const _TimeText(this.text, {required this.alignEnd, required this.minWidth});

  final String text;
  final bool alignEnd;
  final double minWidth;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ConstrainedBox(
      constraints: BoxConstraints(minWidth: minWidth),
      child: Text(
        text,
        textAlign: alignEnd ? TextAlign.end : TextAlign.start,
        maxLines: 1,
        softWrap: false,
        style: theme.textTheme.labelMedium!.copyWith(
          fontSize: DesktopShellTokens.barTimeSize,
          fontWeight: FontWeight.w400,
          color: theme.colorScheme.onSurfaceVariant,
          fontFeatures: const [FontFeature.tabularFigures()],
        ),
      ),
    );
  }
}

/// The speaker (mute / unmute) and, with room, a slim slider (prototype .b3-vol; [desktopVolumeProvider]).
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
    return Padding(
      padding: const EdgeInsetsDirectional.only(start: DesktopShellTokens.barVolumeLead),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          _PlainKey(
            key: const ValueKey('desktop-bar-mute'),
            icon: muted ? YoinSymbols.volumeMute : YoinSymbols.volumeUp,
            label: muted ? strings.unmute : strings.mute,
            tint: colors.onSurface,
            onTap: volume.toggleMute,
          ),
          if (slider) ...[
            const SizedBox(width: DesktopShellTokens.barVolumeSliderGap),
            _VolumeSlider(value: level, onChanged: volume.setLevel, label: strings.volume),
          ],
        ],
      ),
    );
  }
}

/// A slim horizontal slider: a 4 track filled to [value] in onSurfaceVariant; under the pointer or while
/// dragging the fill turns primary and a knob grows at its end.
class _VolumeSlider extends StatefulWidget {
  const _VolumeSlider({required this.value, required this.onChanged, required this.label});

  final double value;
  final ValueChanged<double> onChanged;
  final String label;

  @override
  State<_VolumeSlider> createState() => _VolumeSliderState();
}

class _VolumeSliderState extends State<_VolumeSlider> with SingleTickerProviderStateMixin {
  late final SpringValue _knob = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastEffects);
  bool _hovered = false;
  bool _dragging = false;

  @override
  void dispose() {
    _knob.dispose();
    super.dispose();
  }

  void _sync() => _knob.animateTo(_hovered || _dragging ? 1 : 0);

  void _at(double dx) => widget.onChanged((dx / DesktopShellTokens.barVolumeSlider).clamp(0.0, 1.0));

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final value = widget.value.clamp(0.0, 1.0);
    return Semantics(
      key: const ValueKey('desktop-bar-volume'),
      slider: true,
      label: widget.label,
      value: '${(value * 100).round()}%',
      increasedValue: '${((value + 0.1).clamp(0.0, 1.0) * 100).round()}%',
      decreasedValue: '${((value - 0.1).clamp(0.0, 1.0) * 100).round()}%',
      onIncrease: () => widget.onChanged((value + 0.1).clamp(0.0, 1.0)),
      onDecrease: () => widget.onChanged((value - 0.1).clamp(0.0, 1.0)),
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        onEnter: (_) {
          _hovered = true;
          _sync();
        },
        onExit: (_) {
          _hovered = false;
          _sync();
        },
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapDown: (d) => _at(d.localPosition.dx),
          onHorizontalDragStart: (d) {
            _dragging = true;
            _sync();
            _at(d.localPosition.dx);
          },
          onHorizontalDragUpdate: (d) => _at(d.localPosition.dx),
          onHorizontalDragEnd: (_) {
            _dragging = false;
            _sync();
          },
          onHorizontalDragCancel: () {
            _dragging = false;
            _sync();
          },
          child: AnimatedBuilder(
            animation: _knob.animation,
            builder: (context, _) => CustomPaint(
              size: const Size(DesktopShellTokens.barVolumeSlider, DesktopShellTokens.barVolumeSliderHeight),
              painter: _VolumePainter(
                value: value,
                knob: _knob.value.clamp(0.0, 1.0),
                track: colors.onSurface.withValues(alpha: DesktopShellTokens.barVolumeTrackAlpha),
                idle: colors.onSurfaceVariant,
                active: colors.primary,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _VolumePainter extends CustomPainter {
  const _VolumePainter({
    required this.value,
    required this.knob,
    required this.track,
    required this.idle,
    required this.active,
  });

  final double value;
  final double knob;
  final Color track;
  final Color idle;
  final Color active;

  @override
  void paint(Canvas canvas, Size size) {
    const h = DesktopShellTokens.barVolumeTrack;
    final y = size.height / 2;
    const r = Radius.circular(h / 2);
    canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(0, y - h / 2, size.width, h), r), Paint()..color = track);
    final x = size.width * value;
    final fill = Color.lerp(idle, active, knob)!;
    canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(0, y - h / 2, x, h), r), Paint()..color = fill);
    if (knob > 0.01) {
      const k = DesktopShellTokens.barVolumeKnob;
      canvas.drawCircle(Offset(x.clamp(k, size.width - k), y), k * knob, Paint()..color = fill);
    }
  }

  @override
  bool shouldRepaint(_VolumePainter old) =>
      old.value != value || old.knob != knob || old.track != track || old.idle != idle || old.active != active;
}

// ─────────────────────────────────────────────────────────────────────────────────────────── right

/// The score ring stacked above the heart (prototype .b3-rate), bar v3f (owner 2026-12-05, YOI-43). The
/// ring holds to rate: held [DesktopShellTokens.rateHoldMs] (touch or mouse) the rating bar rises above it
/// and the pointer drives it until release (see [DesktopRateHold]); a click on it says how. The heart likes
/// on a click and, held as long, adds the song to a playlist. Neither moves. The hold is the song's own: a
/// new song ends it without a release.
class DesktopRateStack extends StatefulWidget {
  const DesktopRateStack({
    super.key,
    required this.songKey,
    required this.score,
    required this.liked,
    required this.onToggleLike,
    required this.onRelease,
    this.canLike = true,
    this.canRate = true,
    this.onRingTap,
    this.onAddToPlaylist,
  });

  final String songKey;
  final double? score;
  final bool liked;
  final bool canLike;
  final bool canRate;
  final VoidCallback onToggleLike;

  /// What a hold's release did.
  final ValueChanged<DesktopRateOutcome> onRelease;

  /// A click on the ring (let go before the hold opened): how to rate.
  final VoidCallback? onRingTap;

  /// The heart held: Add to playlist for the song (null: the account can't, and the hold does nothing).
  final VoidCallback? onAddToPlaylist;

  @override
  State<DesktopRateStack> createState() => _DesktopRateStackState();
}

class _DesktopRateStackState extends State<DesktopRateStack> with TickerProviderStateMixin {
  final DesktopRateHold _hold = DesktopRateHold();
  final OverlayPortalController _popup = OverlayPortalController();
  final LayerLink _link = LayerLink();

  /// The ring as the clear button (a rated song's hold), the pointer on it, the rising bar shown.
  late final SpringValue _armed = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _over = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  late final SpringValue _shown = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  bool _ringHovered = false;

  // The ring's press: the pointer, the hold's timer, whether it opened, the pointer's last place in the
  // ring's own (unscaled) box.
  int? _pointer;
  Timer? _timer;
  bool _opened = false;
  Offset _last = Offset.zero;

  bool get _rated => widget.score != null;

  @override
  void initState() {
    super.initState();
    _hold.addListener(_onHold);
    _shown.animation.addListener(_onShown);
  }

  @override
  void didUpdateWidget(DesktopRateStack oldWidget) {
    super.didUpdateWidget(oldWidget);
    // A new song cancels a hold without a release.
    if (oldWidget.songKey != widget.songKey) _hold.cancel();
  }

  @override
  void dispose() {
    _timer?.cancel();
    _hold
      ..removeListener(_onHold)
      ..dispose();
    _armed.dispose();
    _over.dispose();
    _shown.dispose();
    super.dispose();
  }

  void _onHold() {
    if (!mounted) return;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final open = _hold.open;
    // The song changed under the hold (it was cancelled): the pointer no longer drives it, and its release
    // is no click.
    if (!open && _opened) {
      _opened = false;
      _pointer = null;
      _timer?.cancel();
    }
    if (open && !_popup.isShowing) _popup.show();
    _armed
      ..spring = reduced ? YoinSprings.defaultEffects : YoinSprings.defaultSpatial
      ..animateTo(open && _rated ? 1 : 0);
    _over
      ..spring = reduced ? YoinSprings.fastEffects : YoinSprings.fastSpatial
      ..animateTo(open && _hold.hit.clear ? 1 : 0);
    if (reduced) {
      _shown.snapTo(open ? 1 : 0);
    } else {
      _shown.animateTo(open ? 1 : 0);
    }
    setState(() {});
  }

  void _onShown() {
    if (!_hold.open && _shown.value <= 0.01 && _popup.isShowing) _popup.hide();
  }

  void _onRingDown(PointerDownEvent e) {
    if (_pointer != null) return;
    // A mouse's right or middle button is not a hold. A press with no button reported (injected input)
    // counts as primary.
    if (e.kind == PointerDeviceKind.mouse && e.buttons != 0 && e.buttons & kPrimaryButton == 0) return;
    _pointer = e.pointer;
    _last = e.localPosition;
    _opened = false;
    _timer?.cancel();
    _timer = Timer(const Duration(milliseconds: DesktopShellTokens.rateHoldMs), () {
      if (!mounted || _pointer == null || !widget.canRate) return;
      _opened = true;
      YoinHaptics.longPress();
      _hold.start(_last.dx, _last.dy, rated: _rated);
    });
  }

  void _onRingMove(PointerMoveEvent e) {
    if (e.pointer != _pointer) return;
    _last = e.localPosition;
    if (!_opened) return;
    final before = _hold.hit;
    _hold.move(_last.dx, _last.dy, rated: _rated);
    final now = _hold.hit;
    if (now.clear && !before.clear) {
      YoinHaptics.threshold();
    } else if (!now.clear && before.clear) {
      YoinHaptics.lightTick();
    } else if (now.draft != null && now.draft != before.draft) {
      YoinHaptics.segmentTick();
    }
  }

  void _onRingUp(PointerUpEvent e) {
    if (e.pointer != _pointer) return;
    _pointer = null;
    _timer?.cancel();
    _last = e.localPosition;
    if (_opened) {
      _opened = false;
      final outcome = _hold.release();
      if (outcome is DesktopRateCleared) YoinHaptics.confirm();
      widget.onRelease(outcome);
      return;
    }
    // A click: let go on the ring before the hold opened.
    if (desktopOnRing(_last.dx, _last.dy)) widget.onRingTap?.call();
  }

  void _onRingCancel(PointerCancelEvent e) {
    if (e.pointer != _pointer) return;
    _pointer = null;
    _timer?.cancel();
    // Taken away mid-hold: no release.
    if (_opened) {
      _opened = false;
      _hold.cancel();
    }
  }

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    final score = widget.score;
    final morphs = !MediaQuery.disableAnimationsOf(context);
    final ring = _ScoreRing(
      score: score,
      armed: _armed,
      over: _over,
      morphs: morphs,
      hovered: _ringHovered && !_hold.open,
    );
    return OverlayPortal(
      controller: _popup,
      overlayChildBuilder: (context) => CompositedTransformFollower(
        link: _link,
        targetAnchor: Alignment.topCenter,
        followerAnchor: Alignment.bottomCenter,
        offset: const Offset(0, -DesktopShellTokens.rateBarGap),
        child: Align(
          alignment: Alignment.bottomCenter,
          widthFactor: 1,
          heightFactor: 1,
          child: IgnorePointer(
            child: ListenableBuilder(
              listenable: Listenable.merge([_hold, _shown.animation]),
              builder: (context, _) => _RisingBar(hold: _hold, score: score, shown: _shown.value.clamp(0.0, 1.0)),
            ),
          ),
        ),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          CompositedTransformTarget(
            link: _link,
            child: Semantics(
              button: true,
              label: score == null ? strings.unrated : strings.rated(formatRating(score)),
              hint: (score == null ? strings.barNotRated : strings.barScore(formatRating(score))).replaceAll('\n', ' '),
              onTap: widget.onRingTap,
              // The hold is a drag: screen readers get the clear as an action.
              customSemanticsActions: score != null && widget.canRate
                  ? {CustomSemanticsAction(label: strings.clearRating): () => widget.onRelease(const DesktopRateCleared())}
                  : null,
              excludeSemantics: true,
              child: MouseRegion(
                cursor: SystemMouseCursors.click,
                onEnter: (_) => setState(() => _ringHovered = true),
                onExit: (_) => setState(() => _ringHovered = false),
                // The pointer's box: the ring's own, laid out, unscaled. Only what's inside it changes while
                // held (no tooltip mid-gesture).
                child: Listener(
                  key: const ValueKey('desktop-bar-ring'),
                  behavior: HitTestBehavior.opaque,
                  onPointerDown: _onRingDown,
                  onPointerMove: _onRingMove,
                  onPointerUp: _onRingUp,
                  onPointerCancel: _onRingCancel,
                  child: _hold.open
                      ? ring
                      : Tooltip(
                          message: score == null ? strings.barNotRated : strings.barScore(formatRating(score)),
                          excludeFromSemantics: true,
                          child: ring,
                        ),
                ),
              ),
            ),
          ),
          const SizedBox(height: DesktopShellTokens.ringGap),
          _Heart(
            liked: widget.liked,
            canLike: widget.canLike,
            onToggle: widget.onToggleLike,
            onAddToPlaylist: widget.onAddToPlaylist,
          ),
        ],
      ),
    );
  }
}

/// The bar that rises while the ring is held, with its label above: Now Playing's column bar (track,
/// capsule fill, two-tone number), 48 × 168, read-only — the held pointer sets it. The number rides the
/// fill's top once the score passes 8. Light: primaryContainer's track; dark: the classic T30 wash.
class _RisingBar extends StatefulWidget {
  const _RisingBar({required this.hold, required this.score, required this.shown});

  final DesktopRateHold hold;
  final double? score;
  final double shown;

  @override
  State<_RisingBar> createState() => _RisingBarState();
}

class _RisingBarState extends State<_RisingBar> with TickerProviderStateMixin {
  late final SpringValue _fill = SpringValue(vsync: this, initial: _target / 10, spring: YoinSprings.defaultSpatial);
  late final SpringValue _label = SpringValue(
    vsync: this,
    initial: _value == null ? 0 : 1,
    spring: YoinSprings.defaultEffects,
  );
  String _lastLabel = '';

  double? get _value {
    final hit = widget.hold.hit;
    if (hit.clear) return null;
    if (hit.inBar) return hit.draft;
    return widget.score;
  }

  double get _target => _value ?? 0;

  @override
  void didUpdateWidget(_RisingBar oldWidget) {
    super.didUpdateWidget(oldWidget);
    final reduced = MediaQuery.disableAnimationsOf(context);
    if (reduced) {
      _fill.snapTo(_target / 10);
      _label.snapTo(_value == null ? 0 : 1);
    } else {
      _fill.animateTo(_target / 10);
      _label.animateTo(_value == null ? 0 : 1);
    }
  }

  @override
  void dispose() {
    _fill.dispose();
    _label.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final strings = DesktopStrings.of(context);
    final hit = widget.hold.hit;
    final value = _value;
    if (value != null) _lastLabel = formatRating(value);
    final dark = colors.brightness == Brightness.dark;
    final track = dark ? Color.lerp(colors.onPrimary, colors.surfaceContainerLowest, 0.38)! : colors.primaryContainer;
    final caption = hit.clear ? strings.rateReleaseClear : (hit.inBar ? strings.rateRelease : strings.rateDragUp);
    final shown = widget.shown;
    return Opacity(
      opacity: shown,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Semantics(
            key: const ValueKey('desktop-rate-label'),
            liveRegion: true,
            label: caption,
            excludeSemantics: true,
            child: DecoratedBox(
              decoration: BoxDecoration(
                color: colors.inverseSurface,
                borderRadius: BorderRadius.circular(DesktopShellTokens.rateLabelRadius),
              ),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: DesktopShellTokens.rateLabelPaddingH,
                  vertical: DesktopShellTokens.rateLabelPaddingV,
                ),
                child: Text(
                  caption,
                  maxLines: 1,
                  softWrap: false,
                  style: theme.textTheme.labelMedium!.copyWith(
                    fontSize: DesktopShellTokens.barTimeSize,
                    fontWeight: FontWeight.w600,
                    color: colors.onInverseSurface,
                  ),
                ),
              ),
            ),
          ),
          const SizedBox(height: DesktopShellTokens.rateLabelGap),
          Transform(
            alignment: Alignment.bottomCenter,
            transform: Matrix4.diagonal3Values(
              1,
              DesktopShellTokens.rateBarFromScale + (1 - DesktopShellTokens.rateBarFromScale) * shown,
              1,
            ),
            child: Semantics(
              label: value == null ? strings.unrated : strings.rated(_lastLabel),
              excludeSemantics: true,
              child: DecoratedBox(
                key: const ValueKey('desktop-held-rating'),
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(DesktopShellTokens.rateBarWidth / 2),
                  boxShadow: [
                    BoxShadow(
                      color: Colors.black.withValues(alpha: DesktopShellTokens.rateBarShadowAlpha),
                      blurRadius: DesktopShellTokens.rateBarShadowBlur,
                      offset: const Offset(0, DesktopShellTokens.rateBarShadowY),
                    ),
                  ],
                ),
                child: AnimatedBuilder(
                  animation: Listenable.merge([_fill.animation, _label.animation]),
                  builder: (context, _) => CustomPaint(
                    size: const Size(DesktopShellTokens.rateBarWidth, DesktopShellTokens.rateBarHeight),
                    painter: _RisingBarPainter(
                      fraction: _fill.value.clamp(0.0, 1.0),
                      track: track,
                      fill: colors.primary,
                      label: _lastLabel,
                      labelAlpha: _label.value.clamp(0.0, 1.0),
                      labelStyle: theme.textTheme.titleLarge!.copyWith(
                        fontWeight: FontWeight.w700,
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                      trackLabel: colors.onSurfaceVariant,
                      fillLabel: colors.onPrimary,
                      textDirection: Directionality.of(context),
                      textScaler: MediaQuery.textScalerOf(context),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _RisingBarPainter extends CustomPainter {
  const _RisingBarPainter({
    required this.fraction,
    required this.track,
    required this.fill,
    required this.label,
    required this.labelAlpha,
    required this.labelStyle,
    required this.trackLabel,
    required this.fillLabel,
    required this.textDirection,
    required this.textScaler,
  });

  final double fraction;
  final Color track;
  final Color fill;
  final String label;
  final double labelAlpha;
  final TextStyle labelStyle;
  final Color trackLabel;
  final Color fillLabel;
  final TextDirection textDirection;
  final TextScaler textScaler;

  @override
  void paint(Canvas canvas, Size size) {
    final trackRRect = RRect.fromRectAndRadius(Offset.zero & size, Radius.circular(size.width / 2));
    canvas.drawRRect(trackRRect, Paint()..color = track);
    final fillPath = ratingVerticalFillPath(size, fraction);
    if (fraction > 0) canvas.drawPath(fillPath, Paint()..color = fill);
    if (labelAlpha <= 0.001 || label.isEmpty) return;
    TextPainter make(Color color) => TextPainter(
      text: TextSpan(
        text: label,
        style: labelStyle.copyWith(color: color.withValues(alpha: labelAlpha)),
      ),
      textAlign: TextAlign.center,
      textDirection: textDirection,
      textScaler: textScaler,
      maxLines: 1,
    )..layout();
    // 12 from the top until the fill reaches 80 %, then just inside the fill's top (a high score is never
    // cut by the fill's edge).
    final top = fraction >= DesktopShellTokens.rateRideFrom
        ? (1 - fraction) * size.height + DesktopShellTokens.rateNumberRideInset
        : DesktopShellTokens.rateNumberTop;
    final onTrack = make(trackLabel);
    final offset = Offset((size.width - onTrack.width) / 2, top);
    canvas.save();
    canvas.clipRRect(trackRRect);
    onTrack.paint(canvas, offset);
    if (fraction > 0) {
      canvas.clipPath(fillPath);
      make(fillLabel).paint(canvas, offset);
    }
    canvas.restore();
  }

  @override
  bool shouldRepaint(_RisingBarPainter old) =>
      old.fraction != fraction ||
      old.track != track ||
      old.fill != fill ||
      old.label != label ||
      old.labelAlpha != labelAlpha ||
      old.labelStyle != labelStyle ||
      old.trackLabel != trackLabel ||
      old.fillLabel != fillLabel ||
      old.textDirection != textDirection ||
      old.textScaler != textScaler;
}

/// The score ring (prototype .b3-ring): a 28 track with the score's arc in primary and the number inside;
/// unrated, a dashed ring. While a rated song's ring is held ([armed]) it becomes Now Playing's clear button
/// in place — circle → rounded square in an error tint with a bin; with the pointer or finger back on it
/// ([over]) it swells 14 %, fills with error and morphs on into a 9-sided cookie. Drawn only: the stack
/// takes the presses in the ring's laid-out box, so the swell never scales them.
class _ScoreRing extends StatelessWidget {
  const _ScoreRing({
    required this.score,
    required this.armed,
    required this.over,
    required this.morphs,
    required this.hovered,
  });

  static final Morph _toSquare = Morph(MaterialShapes.circle, MaterialShapes.square);
  static final Morph _toCookie = Morph(MaterialShapes.square, MaterialShapes.cookie9Sided);

  final double? score;
  final SpringValue armed;
  final SpringValue over;
  final bool morphs;
  final bool hovered;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final score = this.score;
    final square = Color.lerp(colors.surfaceContainerHigh, colors.error, DesktopShellTokens.ringClearTint)!;
    return AnimatedBuilder(
      animation: Listenable.merge([armed.animation, over.animation]),
      builder: (context, _) {
        final a = armed.value.clamp(0.0, 1.0);
        final o = over.value.clamp(0.0, 1.0);
        final swell = morphs ? 1 + DesktopShellTokens.ringClearSwell * over.value : 1.0;
        final clearScale = morphs
            ? DesktopShellTokens.ringClearFromScale + (1 - DesktopShellTokens.ringClearFromScale) * a
            : 1.0;
        return Transform.scale(
          scale: swell,
          child: SizedBox.square(
            dimension: DesktopShellTokens.ring,
            child: Stack(
              alignment: Alignment.center,
              children: [
                // The ring face.
                Opacity(
                  opacity: 1 - a,
                  child: CustomPaint(
                    size: const Size.square(DesktopShellTokens.ring),
                    painter: _RingPainter(
                      score: score,
                      hovered: hovered,
                      hover: colors.onSurface.withValues(alpha: DesktopShellTokens.barHoverAlpha),
                      track: colors.onSurface.withValues(alpha: DesktopShellTokens.ringTrackAlpha),
                      arc: colors.primary,
                      dashed: colors.onSurfaceVariant,
                    ),
                  ),
                ),
                if (score != null)
                  Opacity(
                    opacity: 1 - a,
                    child: Text(
                      formatRating(score),
                      maxLines: 1,
                      softWrap: false,
                      style: theme.textTheme.labelSmall!.copyWith(
                        fontSize: DesktopShellTokens.ringNumberSize,
                        fontWeight: FontWeight.w700,
                        letterSpacing: DesktopShellTokens.ringNumberTracking,
                        height: 1,
                        color: colors.onSurface,
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ),
                // The clear face.
                if (score != null && a > 0.002)
                  Opacity(
                    opacity: a,
                    child: Transform.rotate(
                      angle: morphs ? DesktopShellTokens.ringClearFromTurn * (1 - a) * math.pi / 180 : 0,
                      child: Transform.scale(
                        scale: clearScale,
                        child: CustomPaint(
                          key: const ValueKey('desktop-ring-clear'),
                          size: const Size.square(DesktopShellTokens.ring),
                          painter: _ClearPainter(
                            toSquare: _toSquare,
                            toCookie: _toCookie,
                            armed: morphs ? a : 1,
                            over: morphs ? o : 0,
                            color: Color.lerp(square, colors.error, o)!,
                          ),
                          child: SizedBox.square(
                            dimension: DesktopShellTokens.ring,
                            child: Stack(
                              alignment: Alignment.center,
                              children: [
                                Icon(YoinSymbols.delete, size: DesktopShellTokens.ringClearIcon, color: colors.error),
                                Opacity(
                                  opacity: o,
                                  child: Icon(
                                    YoinSymbols.delete,
                                    size: DesktopShellTokens.ringClearIcon,
                                    color: colors.onError,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }
}

class _RingPainter extends CustomPainter {
  const _RingPainter({
    required this.score,
    required this.hovered,
    required this.hover,
    required this.track,
    required this.arc,
    required this.dashed,
  });

  final double? score;
  final bool hovered;
  final Color hover;
  final Color track;
  final Color arc;
  final Color dashed;

  @override
  void paint(Canvas canvas, Size size) {
    final side = size.shortestSide;
    final stroke = side * DesktopShellTokens.ringStrokeFraction;
    final inset = side * DesktopShellTokens.ringInsetFraction;
    final center = size.center(Offset.zero);
    final radius = (side - 2 * inset) / 2;
    if (hovered) canvas.drawCircle(center, side / 2, Paint()..color = hover);
    final score = this.score;
    if (score == null) {
      // A dashed ring: [ringDash] on, [ringDash] off, round the circle.
      final paint = Paint()
        ..color = dashed
        ..style = PaintingStyle.stroke
        ..strokeWidth = DesktopShellTokens.ringDashStroke;
      final circumference = 2 * math.pi * radius;
      final dashes = (circumference / (DesktopShellTokens.ringDash * 2)).floor();
      final sweep = 2 * math.pi / dashes;
      final rect = Rect.fromCircle(center: center, radius: radius);
      for (var i = 0; i < dashes; i++) {
        canvas.drawArc(rect, -math.pi / 2 + i * sweep, sweep / 2, false, paint);
      }
      return;
    }
    canvas.drawCircle(
      center,
      radius,
      Paint()
        ..color = track
        ..style = PaintingStyle.stroke
        ..strokeWidth = stroke,
    );
    canvas.drawArc(
      Rect.fromCircle(center: center, radius: radius),
      -math.pi / 2,
      2 * math.pi * (score / 10).clamp(0.0, 1.0),
      false,
      Paint()
        ..color = arc
        ..style = PaintingStyle.stroke
        ..strokeWidth = stroke
        ..strokeCap = StrokeCap.round,
    );
  }

  @override
  bool shouldRepaint(_RingPainter old) =>
      old.score != score ||
      old.hovered != hovered ||
      old.hover != hover ||
      old.track != track ||
      old.arc != arc ||
      old.dashed != dashed;
}

/// Circle → rounded square (armed) → 9-sided cookie (pointer on it), Now Playing's RatingClearSlot morph.
class _ClearPainter extends CustomPainter {
  const _ClearPainter({
    required this.toSquare,
    required this.toCookie,
    required this.armed,
    required this.over,
    required this.color,
  });

  final Morph toSquare;
  final Morph toCookie;
  final double armed;
  final double over;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Offset.zero & size;
    final path = over > 0.001 ? morphOutline(toCookie, over, rect) : morphOutline(toSquare, armed, rect);
    canvas.drawPath(path, Paint()..color = color);
  }

  @override
  bool shouldRepaint(_ClearPainter old) => old.armed != armed || old.over != over || old.color != color;
}

/// The heart (prototype .b3-heart): 28 on a round back, filled in the vivid tertiary when liked. A click
/// likes; held [DesktopShellTokens.rateHoldMs] (touch or mouse) it adds the song to a playlist — Now
/// Playing's heart long-press on Android (FavoriteButton onLongClick), the sheet the phone's song menu opens.
/// It never moves: only the face inside shrinks a little and gains a ring once the hold takes.
class _Heart extends StatefulWidget {
  const _Heart({required this.liked, required this.canLike, required this.onToggle, this.onAddToPlaylist});

  final bool liked;
  final bool canLike;
  final VoidCallback onToggle;
  final VoidCallback? onAddToPlaylist;

  @override
  State<_Heart> createState() => _HeartState();
}

class _HeartState extends State<_Heart> with TickerProviderStateMixin {
  late final SpringValue _liked = SpringValue(
    vsync: this,
    initial: widget.liked ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  late final SpringValue _held = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  bool _hovered = false;

  int? _pointer;
  Timer? _timer;
  bool _fired = false;
  Offset _down = Offset.zero;
  Offset _last = Offset.zero;

  @override
  void didUpdateWidget(_Heart oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.liked != widget.liked) _drive(_liked, widget.liked ? 1 : 0);
  }

  @override
  void dispose() {
    _timer?.cancel();
    _liked.dispose();
    _held.dispose();
    super.dispose();
  }

  void _drive(SpringValue v, double target) =>
      MediaQuery.disableAnimationsOf(context) ? v.snapTo(target) : v.animateTo(target);

  void _onDown(PointerDownEvent e) {
    if (_pointer != null) return;
    // A mouse's right or middle button is not a like or a hold. A press with no button reported (injected
    // input) counts as primary.
    if (e.kind == PointerDeviceKind.mouse && e.buttons != 0 && e.buttons & kPrimaryButton == 0) return;
    _pointer = e.pointer;
    _down = _last = e.localPosition;
    _fired = false;
    _timer?.cancel();
    _timer = Timer(const Duration(milliseconds: DesktopShellTokens.rateHoldMs), () {
      if (!mounted || _pointer == null) return;
      // Held past the long-press: no longer a click, whether or not the account can add to a playlist.
      _fired = true;
      final add = widget.onAddToPlaylist;
      if (add == null) return;
      YoinHaptics.longPress();
      _drive(_held, 1);
      add();
    });
  }

  void _onMove(PointerMoveEvent e) {
    if (e.pointer != _pointer) return;
    _last = e.localPosition;
    // A press that wanders off is not a hold.
    if (!_fired && (_last - _down).distance > kTouchSlop) _timer?.cancel();
  }

  void _onUp(PointerUpEvent e) {
    if (e.pointer != _pointer) return;
    _pointer = null;
    _timer?.cancel();
    _last = e.localPosition;
    if (_fired) {
      _fired = false;
      _drive(_held, 0);
      return;
    }
    // A click: let go on the heart before the hold took.
    final inside = (Offset.zero & const Size.square(DesktopShellTokens.heart)).contains(_last);
    if (inside && widget.canLike) {
      YoinHaptics.click();
      widget.onToggle();
    }
  }

  void _onCancel(PointerCancelEvent e) {
    if (e.pointer != _pointer) return;
    _pointer = null;
    _timer?.cancel();
    if (_fired) {
      _fired = false;
      _drive(_held, 0);
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = DesktopStrings.of(context);
    final dark = colors.brightness == Brightness.dark;
    // Liked: the vivid tertiary (prototype --vivid: tertiary in dark, the bright tertiaryContainer in light).
    final likedBg = dark ? colors.tertiary : colors.tertiaryContainer;
    final likedFg = dark ? colors.onTertiary : colors.onTertiaryContainer;
    final idleBg = colors.onSurface.withValues(alpha: DesktopShellTokens.heartGroundAlpha);
    final idleFg = colors.onSurfaceVariant;
    final canAdd = widget.onAddToPlaylist != null;
    final heartTip = switch ((widget.liked, canAdd)) {
      (true, true) => strings.unlikeHold,
      (false, true) => strings.likeHold,
      (true, false) => NowPlayingStrings.of(context).cdRemoveFavorite,
      (false, false) => NowPlayingStrings.of(context).cdAddFavorite,
    };
    final heartFace = SizedBox.square(
      dimension: DesktopShellTokens.heart,
      child: AnimatedBuilder(
        animation: Listenable.merge([_liked.animation, _held.animation]),
        builder: (context, _) {
          final l = _liked.value.clamp(0.0, 1.0);
          final h = _held.value.clamp(0.0, 1.0);
          final bg = Color.lerp(idleBg, likedBg, l)!;
          final fg = Color.lerp(idleFg, likedFg, l)!;
          return Transform.scale(
            scale: 1 - (1 - DesktopShellTokens.heartHeldScale) * h,
            child: DecoratedBox(
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: bg,
                border: h > 0.01
                    ? Border.all(
                        width: DesktopShellTokens.heartHeldRing * h,
                        color: colors.tertiary.withValues(alpha: DesktopShellTokens.heartHeldRingAlpha),
                        strokeAlign: BorderSide.strokeAlignOutside,
                      )
                    : null,
              ),
              child: DecoratedBox(
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: _hovered ? fg.withValues(alpha: DesktopShellTokens.barHoverAlpha) : Colors.transparent,
                ),
                child: Center(
                  child: Icon(
                    widget.liked ? YoinSymbols.favoriteFilled : YoinSymbols.favorite,
                    size: DesktopShellTokens.heartIcon,
                    color: fg,
                  ),
                ),
              ),
            ),
          );
        },
      ),
    );
    return Semantics(
      button: true,
      label: heartTip.replaceAll('\n', ' '),
      toggled: widget.canLike ? widget.liked : null,
      onTap: widget.canLike ? widget.onToggle : null,
      onLongPress: widget.onAddToPlaylist,
      excludeSemantics: true,
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        onEnter: (_) => setState(() => _hovered = true),
        onExit: (_) => setState(() => _hovered = false),
        child: Listener(
          key: const ValueKey('desktop-heart'),
          behavior: HitTestBehavior.opaque,
          onPointerDown: _onDown,
          onPointerMove: _onMove,
          onPointerUp: _onUp,
          onPointerCancel: _onCancel,
          child: _fired
              ? heartFace
              : Tooltip(
                  message: heartTip,
                  excludeFromSemantics: true,
                  child: heartFace,
                ),
        ),
      ),
    );
  }
}

/// Title and artist, right-aligned (prototype .b3-id); a click opens the song's album.
class _Title extends StatelessWidget {
  const _Title({required this.state, required this.maxWidth, required this.onOpenAlbum});

  final NowPlayingContent? state;
  final double maxWidth;
  final VoidCallback? onOpenAlbum;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final strings = DesktopStrings.of(context);
    final state = this.state;
    final Widget body;
    if (state == null) {
      body = Text(
        strings.nothingPlaying,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: theme.textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
      );
    } else {
      final track = state.track;
      body = Column(
        key: const ValueKey('desktop-bar-title'),
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          SpringCrossFade(
            childKey: state.songKey,
            fit: StackFit.loose,
            alignment: AlignmentDirectional.centerEnd,
            child: Text(
              track.title ?? '',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              textAlign: TextAlign.end,
              style: theme.textTheme.titleSmall!.copyWith(
                fontSize: DesktopShellTokens.barTitleSize,
                height: DesktopShellTokens.barTitleLine / DesktopShellTokens.barTitleSize,
                fontWeight: FontWeight.w600,
                color: colors.onSurface,
              ),
            ),
          ),
          Text(
            track.artist ?? '',
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            textAlign: TextAlign.end,
            style: theme.textTheme.bodyMedium!.copyWith(
              fontSize: DesktopShellTokens.barArtistSize,
              height: DesktopShellTokens.barArtistLine / DesktopShellTokens.barArtistSize,
              color: colors.onSurfaceVariant,
            ),
          ),
        ],
      );
    }
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: DesktopShellTokens.barTitleMargin),
      child: ConstrainedBox(
        constraints: BoxConstraints(maxWidth: maxWidth),
        child: onOpenAlbum == null
            ? body
            : Material(
                type: MaterialType.transparency,
                child: InkWell(
                  onTap: onOpenAlbum,
                  borderRadius: BorderRadius.circular(DesktopShellTokens.barTitleRadius),
                  child: body,
                ),
              ),
      ),
    );
  }
}

/// The cover and the arrow at the bar's far right (prototype .b3-cvb): a click opens or closes the Now
/// Playing panel; the arrow points left while it is closed and turns to point right once it is open.
class _CoverKey extends StatefulWidget {
  const _CoverKey({required this.state, required this.panelOpen, required this.onTap});

  final NowPlayingContent? state;
  final bool panelOpen;
  final VoidCallback onTap;

  @override
  State<_CoverKey> createState() => _CoverKeyState();
}

class _CoverKeyState extends State<_CoverKey> with TickerProviderStateMixin {
  late final SpringValue _hover = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _turn = SpringValue(
    vsync: this,
    initial: widget.panelOpen ? 1 : 0,
    spring: YoinSprings.standardDefaultSpatial,
  );
  late final SpringValue _open = SpringValue(
    vsync: this,
    initial: widget.panelOpen ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_CoverKey oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.panelOpen != widget.panelOpen) {
      _drive(_turn, widget.panelOpen ? 1 : 0);
      _drive(_open, widget.panelOpen ? 1 : 0);
    }
  }

  @override
  void dispose() {
    _hover.dispose();
    _turn.dispose();
    _open.dispose();
    super.dispose();
  }

  void _drive(SpringValue v, double target) =>
      MediaQuery.disableAnimationsOf(context) ? v.snapTo(target) : v.animateTo(target);

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = DesktopStrings.of(context);
    final enabled = widget.state != null;
    final label = widget.panelOpen ? strings.panelClose : strings.panelOpen;
    return DesktopTip(
      label: label,
      shortcut: 'Ctrl ⇧ P',
      above: true,
      child: Semantics(
        button: true,
        label: label,
        enabled: enabled,
        excludeSemantics: true,
        child: Material(
          type: MaterialType.transparency,
          borderRadius: BorderRadius.circular(DesktopShellTokens.barCoverKeyRadius),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            key: const ValueKey('desktop-bar-cover'),
            onTap: enabled ? widget.onTap : null,
            onHover: (on) => _drive(_hover, on ? 1 : 0),
            hoverColor: Colors.transparent,
            splashFactory: NoSplash.splashFactory,
            highlightColor: colors.onSurface.withValues(alpha: DesktopShellTokens.barHoverAlpha),
            child: AnimatedBuilder(
              animation: Listenable.merge([_hover.animation, _turn.animation, _open.animation]),
              builder: (context, _) {
                final hover = _hover.value;
                final open = _open.value.clamp(0.0, 1.0);
                final idle = Color.lerp(colors.onSurfaceVariant, colors.onSurface, hover.clamp(0.0, 1.0))!;
                return Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Transform.scale(
                      scale: 1 + (DesktopShellTokens.barCoverHover - 1) * hover,
                      child: CoverArt(
                        cover: widget.state?.track.coverArt,
                        size: DesktopShellTokens.barCover,
                        radius: DesktopShellTokens.barCoverRadius,
                        requestSize: DesktopShellTokens.barCoverRequest,
                      ),
                    ),
                    SizedBox(
                      width: DesktopShellTokens.barArrowWidth,
                      height: DesktopShellTokens.barCover,
                      child: Center(
                        child: Transform.translate(
                          offset: Offset(DesktopShellTokens.barArrowNudge * hover * (widget.panelOpen ? 1 : -1), 0),
                          child: Transform.rotate(
                            angle: math.pi * _turn.value,
                            child: Icon(
                              YoinSymbols.chevronLeft,
                              size: DesktopShellTokens.barArrowIcon,
                              color: Color.lerp(idle, colors.primary, open),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ],
                );
              },
            ),
          ),
        ),
      ),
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
