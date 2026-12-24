part of 'now_playing_screen.dart';

// The two-column player's dense and hinge forms (Android NowPlayingScreen.kt TwoColumnPlayingContent,
// TwoColumnForm.Dense / Hinge; owner 2026-11-27, PR #383). One set of pieces — the cover with its
// rating column, the controls, the title, the Lyrics / About / Note tabs over an always-present page,
// and the page's own action row at its foot — arranged for a window under 480 tall (a phone on its
// side, any width: no Expanded state, no wide / narrow cliff) and for the half-folded tablet. The Wide
// dual pane ([_DualPane]) is the third arrangement of the same pieces.

/// The page's side inset in the dense form (DensePageInset).
const double _densePageInset = 16;

/// The dense form's page action row at rest (DenseActionsHeight: the 56 Ask pill).
const double _denseActionsHeight = 56;

/// Between the dense title row and the progress row (DenseTitleToProgress).
const double _denseTitleToProgress = 4;

/// The open Ask card's slot over its card (AskBarFocusedSlack): the row's air above and below it.
const double _askFocusedSlack = 24;

/// The hinge: the cover (with its rating column) takes up to this share of the width above the fold.
const double _hingeCoverShare = 0.42;

/// The hinge: the least air between the controls and the page's actions below the fold.
const double _hingeDeckGap = 12;

/// The cover in a two-column form: tap = the shared focus where [onTap] is given (never on the hinge),
/// long-press / right click = the song sheet. [request] decodes once at the larger of rest / focus.
Widget _twoColumnCover(
  BuildContext context, {
  required NowPlayingContent state,
  required NowPlayingOverlayController controller,
  required double edge,
  required double request,
  required VoidCallback? onTap,
  bool flight = true,
}) {
  final cover = SizedBox.square(
    dimension: edge,
    child: _StageCover(
      state: state,
      detail: const AlwaysStoppedAnimation(0),
      requestEdge: request,
      onTap: onTap,
      onLongPress: () => _coverMenu(context, controller, state.track),
    ),
  );
  // The hinge keeps no shared cover (a posture swap resizes the window mid-flight).
  return flight ? FlightSlot(element: FlightElement.cover, pill: false, child: cover) : cover;
}

/// The standard rating column at the cover's right (56 wide, its 12 gap before it): the bar, the heart
/// under it. [away] (focus, 0 → 1) fades it and slides it out; its slot is [side] wide.
Widget _twoColumnRating({
  required NowPlayingContent state,
  required NowPlayingViewModel vm,
  required double side,
  required double away,
  required bool interactive,
}) => SizedBox(
  width: side,
  child: ClipRect(
    child: OverflowBox(
      alignment: AlignmentDirectional.centerEnd,
      minWidth: NowPlayingChrome.dualPaneRatingSide,
      maxWidth: NowPlayingChrome.dualPaneRatingSide,
      child: IgnorePointer(
        ignoring: !interactive || away > 0.5,
        child: Opacity(
          opacity: (1 - away).clamp(0.0, 1.0),
          child: Transform.translate(
            offset: Offset(NowPlayingFocusTokens.ratingRetreatShift * away, 0),
            child: Padding(
              padding: const EdgeInsetsDirectional.only(
                start: NowPlayingChrome.dualPaneRatingSide - NowPlayingChrome.ratingColumn,
              ),
              child: Consumer(
                builder: (context, ref, _) => RatingColumn(
                  rating: state.rating,
                  songKey: state.songKey,
                  starred: state.isStarred,
                  canFavorite: state.canFavorite,
                  onCommit: vm.commitRating,
                  onClear: () => _clearRatingWithUndo(context, ref, vm),
                  onToggleFavorite: vm.toggleFavorite,
                ),
              ),
            ),
          ),
        ),
      ),
    ),
  ),
);

/// The controls at [width] (the transport pads itself by the column padding: it overhangs so its keys
/// span exactly [width]). Two columns set the times beside the wave.
Widget _twoColumnTransport(
  BuildContext context,
  WidgetRef ref, {
  required NowPlayingContent state,
  required NowPlayingViewModel vm,
  required NowPlayingNotes notes,
  required PlayheadClock clock,
  required ValueNotifier<TransportKey> pressed,
  required double width,
  required double controlSize,
  bool dense = false,
  Animation<double> atEase = const AlwaysStoppedAnimation(0),
}) => SizedBox(
  width: width,
  child: OverflowBox(
    alignment: Alignment.topCenter,
    minWidth: width + 2 * NowPlayingTokens.columnPadding,
    maxWidth: width + 2 * NowPlayingTokens.columnPadding,
    fit: OverflowBoxFit.deferToChild,
    child: FocusInkControls(
      away: atEase,
      child: ListenableBuilder(
      listenable: notes,
      builder: (context, _) => TransportControls(
        noteAnchorsMs: [for (final n in notes.notes) ?n.positionMs],
        isPlaying: state.isPlaying,
        isWavePlaying: state.isWavePlaying,
        playMode: state.playMode,
        clock: clock,
        durationMs: state.durationMs,
        labelsUnder: !NowPlayingChrome.timeLabelsBeside(twoColumns: true),
        waveVisible: true,
        controlSize: controlSize,
        progressFirst: dense,
        onPlayPause: vm.togglePlayPause,
        onNext: vm.next,
        onPrevious: vm.previous,
        onSetPlayMode: vm.setPlayMode,
        showPlayModeSplitOnFullCycle: ref.watch(playModeSplitHintProvider),
        onShowedPlayModeSplit: ref.read(playModeSplitHintProvider.notifier).markShown,
        onSeek: _barSeek(context, vm),
        pressed: pressed,
      ),
    ),
    ),
  ),
);

/// The always-present page (Lyrics | About | Note) of a two-column form, inset by [inset]; the lyrics
/// print through focus's dots beside a focused cover ([focus]).
Widget _twoColumnPager(
  BuildContext context, {
  required NowPlayingContent state,
  required NowPlayingViewModel vm,
  required NowPlayingOverlayController controller,
  required NowPlayingNotes notes,
  required PlayheadClock clock,
  required ValueNotifier<bool> autoFollow,
  required Animation<double> page,
  required NowPlayingDetailPage pageTarget,
  required void Function(double dx, double width) onPageDrag,
  required void Function(double velocity, double width) onPageDragEnd,
  required double windowTop,
  required Animation<double> focus,
  required bool swipe,
  required double inset,
}) {
  final track = state.track;
  return FocusInkOwned(
    of: FocusInkOwned.lyrics,
    child: _PagerSurface(
    page: page,
    swipe: swipe,
    onDrag: onPageDrag,
    onDragEnd: onPageDragEnd,
    lyrics: Padding(
      padding: EdgeInsets.symmetric(horizontal: inset),
      child: LyricsSurfaceReporter(
        primary: pageTarget == NowPlayingDetailPage.lyrics,
        landingFromTop: NowPlayingEffectTokens.lyricsPageLandingFromTop,
        clipLight: true,
        child: LyricHalftoneScope(
          focus: focus,
          child: LyricsView(
            mode: LyricsListMode.full,
            showTranslation: state.showTranslation,
            followScrub: controller.stage != NowPlayingStage.immersive,
            lyrics: state.lyrics,
            songKey: state.songKey,
            clock: clock,
            onSeek: _lineSeek(context, vm),
            title: state.track.title,
            artist: state.track.artist,
            autoFollow: autoFollow,
            upNext: state.upNext,
            durationMs: state.durationMs,
            windowTop: windowTop,
          ),
        ),
      ),
    ),
    about: _AboutFullPage(controller: controller, track: track, inset: inset),
    note: NotePage(notes: notes, clock: clock),
  ),
  );
}

/// The dense right column's top row (DenseTopRow): [back], the album / playlist name ([label], given
/// what is left), the tabs and the [icons]. Where one line can't hold back + tabs + icons (a 568 phone
/// with side navigation) the tabs drop to a line of their own under it — nothing is squeezed or dropped;
/// the name shows only with at least 56 to itself (NowPlayingChrome.denseTopRowOneLine / LabelWidth).
class _DenseTopRow extends MultiChildRenderObjectWidget {
  _DenseTopRow({required Widget back, required Widget label, required Widget tabs, required Widget icons})
    : super(children: [back, label, tabs, icons]);

  @override
  RenderObject createRenderObject(BuildContext context) =>
      _RenderDenseTopRow(textDirection: Directionality.of(context));

  @override
  void updateRenderObject(BuildContext context, _RenderDenseTopRow renderObject) =>
      renderObject.textDirection = Directionality.of(context);
}

class _DenseTopRowParentData extends ContainerBoxParentData<RenderBox> {
  bool shown = true;
}

class _RenderDenseTopRow extends RenderBox
    with
        ContainerRenderObjectMixin<RenderBox, _DenseTopRowParentData>,
        RenderBoxContainerDefaultsMixin<RenderBox, _DenseTopRowParentData> {
  _RenderDenseTopRow({required TextDirection textDirection}) : _textDirection = textDirection;

  TextDirection _textDirection;
  set textDirection(TextDirection value) {
    if (value == _textDirection) return;
    _textDirection = value;
    markNeedsLayout();
  }

  @override
  void setupParentData(RenderBox child) {
    if (child.parentData is! _DenseTopRowParentData) child.parentData = _DenseTopRowParentData();
  }

  List<RenderBox> get _children {
    final list = <RenderBox>[];
    var child = firstChild;
    while (child != null) {
      list.add(child);
      child = childAfter(child);
    }
    return list;
  }

  @override
  void performLayout() {
    final [back, label, tabs, icons] = _children;
    final width = constraints.maxWidth;
    const rowHeight = NowPlayingChrome.denseTopRowHeight;
    const gap = NowPlayingChrome.denseTopRowGap;
    final loose = BoxConstraints(maxWidth: width, maxHeight: double.infinity);
    back.layout(loose, parentUsesSize: true);
    tabs.layout(loose, parentUsesSize: true);
    icons.layout(loose, parentUsesSize: true);
    final oneLine = NowPlayingChrome.denseTopRowOneLine(
      width,
      back: back.size.width,
      tabs: tabs.size.width,
      icons: icons.size.width,
    );
    final labelWidth = NowPlayingChrome.denseTopRowLabelWidth(
      width,
      back: back.size.width,
      tabs: tabs.size.width,
      icons: icons.size.width,
    );
    label.layout(BoxConstraints(maxWidth: labelWidth ?? 0, maxHeight: rowHeight), parentUsesSize: true);
    (label.parentData! as _DenseTopRowParentData).shown = labelWidth != null;
    final tabsRow = oneLine ? 0.0 : tabs.size.height + gap;
    size = constraints.constrain(Size(width, rowHeight + tabsRow));
    final rtl = _textDirection == TextDirection.rtl;
    double x(double start, double w) => rtl ? width - start - w : start;
    double centred(RenderBox b) => (rowHeight - b.size.height) / 2;
    void place(RenderBox b, double start, double y) =>
        (b.parentData! as _DenseTopRowParentData).offset = Offset(x(start, b.size.width), y);
    place(back, 0, centred(back));
    place(label, back.size.width + gap, centred(label));
    place(icons, width - icons.size.width, centred(icons));
    if (oneLine) {
      place(tabs, width - icons.size.width - gap - tabs.size.width, centred(tabs));
    } else {
      place(tabs, back.size.width + gap, rowHeight);
    }
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    for (final child in _children) {
      final data = child.parentData! as _DenseTopRowParentData;
      if (data.shown) context.paintChild(child, data.offset + offset);
    }
  }

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) {
    for (final child in _children.reversed) {
      final data = child.parentData! as _DenseTopRowParentData;
      if (!data.shown) continue;
      final hit = result.addWithPaintOffset(
        offset: data.offset,
        position: position,
        hitTest: (result, transformed) => child.hitTest(result, position: transformed),
      );
      if (hit) return true;
    }
    return false;
  }

  @override
  double computeMinIntrinsicHeight(double width) => NowPlayingChrome.denseTopRowHeight;

  @override
  double computeMaxIntrinsicHeight(double width) => NowPlayingChrome.denseTopRowHeight;
}

/// The album / playlist name on the dense top row (PlayingFromLabel nameOnly): the place the play
/// started from, else the song's album; a tap goes there.
class _DensePlaceLabel extends StatelessWidget {
  const _DensePlaceLabel({required this.state, required this.controller});

  final NowPlayingContent state;
  final NowPlayingOverlayController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final track = state.track;
    final (name, onTap) = switch (state.context) {
      AlbumPlaybackContext(:final name) ||
      PlaylistPlaybackContext(:final name) ||
      ArtistPlaybackContext(:final name) => (name, _contextTarget(state.context, controller)),
      NoPlaybackContext() || FavoritesPlaybackContext() => (
        track.album ?? '',
        switch (track.albumId) {
          final id? => () => _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, id)),
          null => null,
        },
      ),
    };
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Text(
        name,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: text.labelLarge!.copyWith(color: colors.onSurfaceVariant),
      ),
    );
  }
}

/// The dense left column's title row (DenseTitleRow): the title on a marquee line (to the album), the
/// artist (to the artist page) and the quality tags, all on one line.
class _DenseTitleRow extends StatelessWidget {
  const _DenseTitleRow({required this.track, required this.controller, required this.titleScale});

  /// Of the title's own size, as Focus sets it over a short window's lyrics.
  final double titleScale;

  final Track track;
  final NowPlayingOverlayController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return LayoutBuilder(
      builder: (context, constraints) => Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          Flexible(
            child: GestureDetector(
              onTap: switch (track.albumId) {
                final id? => () => _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, id)),
                null => null,
              },
              child: FocusTitleScale(
                scale: titleScale,
                child: NowPlayingExplicitLine(
                  text: track.title ?? '',
                  style: text.titleLarge!,
                  explicit: track.isExplicit,
                  child: Marquee(
                    text: track.title ?? '',
                    style: text.titleLarge!.copyWith(color: colors.onSurface),
                  ),
                ),
              ),
            ),
          ),
          const SizedBox(width: NowPlayingTokens.heroOneLineGap),
          ConstrainedBox(
            constraints: BoxConstraints(maxWidth: constraints.maxWidth * NowPlayingTokens.heroOneLineArtistShare),
            child: GestureDetector(
              onTap: switch (track.artistId) {
                final id? => () => _leaveTo(controller, (nav) => DetailRoutes.openArtist(nav, id, name: track.artist)),
                null => null,
              },
              child: Text(
                track.artist ?? '',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: text.labelLarge!.copyWith(color: colors.onSurfaceVariant),
              ),
            ),
          ),
          const NowPlayingFormatTags(),
        ],
      ),
    );
  }
}

/// The top row's / top bar's icons: Queue, Devices (not for Apple Music) and — where the page has
/// no write bar of its own to reach first — Write.
List<Widget> _twoColumnIcons(BuildContext context, NowPlayingViewModel vm, {VoidCallback? onWrite}) {
  final colors = Theme.of(context).colorScheme;
  final strings = NowPlayingStrings.of(context);
  return [
    IconButton(
      key: const ValueKey('np-topbar-queue'),
      tooltip: strings.queueTitle,
      onPressed: () {
        YoinHaptics.contextClick();
        showQueueSheet(context, onSkip: vm.skipTo);
      },
      icon: Icon(YoinSymbols.queue, color: colors.onSurfaceVariant),
    ),
    const _TopBarDevices(),
    if (onWrite != null)
      IconButton(
        tooltip: strings.pillWrite,
        onPressed: () {
          YoinHaptics.contextClick();
          onWrite();
        },
        icon: Icon(YoinSymbols.editNote, color: colors.onSurfaceVariant),
      ),
  ];
}

/// The dense two columns (TwoColumnForm.Dense): any window under 480 tall. LEFT: the cover with its
/// rating column at its right, the controls always under it — one title row, one progress row with the
/// times beside the wave, one row of 48 keys; only in focus, left alone for FocusIdleMs, do the keys fold
/// away (the cover grows into their room) until a touch. Its width comes from [NowPlayingChrome
/// .resolveDenseTwoColumn] (≥ 272, ≤ 46 % of the row, the page keeps ≥ 200): no breakpoint. RIGHT: one top
/// row (back, album name, Lyrics / About / Note, queue / devices), the always-present page, and the page's
/// own action row (lyric keys at 48, Ask growing upward under the top row, the one-line write bar). The
/// right column clears the far cutout, the cover side the near one. No Expanded stage.
class _DensePane extends ConsumerWidget {
  const _DensePane({
    required this.state,
    required this.controller,
    required this.insets,
    required this.pressed,
    required this.autoFollow,
    required this.notes,
    required this.page,
    required this.pageTarget,
    required this.onSelectPage,
    required this.onPageDrag,
    required this.onPageDragEnd,
    required this.onBarHeight,
    required this.barHeight,
    required this.askSlot,
    required this.linePresence,
    required this.atEase,
    required this.onOfferFocus,
  });

  /// 1 while the song has timed lines, 0 without.
  final Animation<double> linePresence;

  final NowPlayingContent state;
  final NowPlayingOverlayController controller;

  /// The system bars and cutouts (MediaQuery padding).
  final EdgeInsets insets;
  final ValueNotifier<TransportKey> pressed;
  final ValueNotifier<bool> autoFollow;
  final NowPlayingNotes notes;
  final Animation<double> page;
  final NowPlayingDetailPage pageTarget;
  final void Function(NowPlayingDetailPage page) onSelectPage;
  final void Function(double dx, double width) onPageDrag;
  final void Function(double velocity, double width) onPageDragEnd;
  final ValueChanged<double> onBarHeight;
  final Animation<double> barHeight;
  final Animation<double> askSlot;

  /// Focus at ease as shown (the keys fold away).
  final Animation<double> atEase;
  final ValueChanged<bool> onOfferFocus;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final scaler = MediaQuery.textScalerOf(context);
    // Dense always offers focus: it is also what lets its keys step away.
    onOfferFocus(true);
    final inFocus = controller.stage == NowPlayingStage.immersive;
    final restStage = !inFocus;
    final ink = FocusInkScope.maybeOf(context)!;
    final focus = ink.poseOf;
    final titleRow = scaler.scale(text.titleLarge!.fontSize!) * (text.titleLarge!.height ?? 1.27);
    final controlsFull = titleRow + _denseTitleToProgress + denseTransportHeight(NowPlayingChrome.denseControlSize);
    // At ease the whole transport goes and the title sinks to its foot: the cover takes the room.
    final controlsAtEase = titleRow;
    void back() => inFocus ? controller.toggleFocus() : controller.close();
    void toggleFocus() {
      // Focus shows the lyrics, as in the single column.
      if (!inFocus) onSelectPage(NowPlayingDetailPage.lyrics);
      controller.toggleFocus();
    }

    return Padding(
      // The cover side also clears the camera cutout; the far edge clears it in the right column.
      padding: EdgeInsets.fromLTRB(
        insets.left + NowPlayingChrome.denseFramePadding,
        insets.top + NowPlayingChrome.denseFrameVertical,
        NowPlayingChrome.denseFramePadding,
        insets.bottom + NowPlayingChrome.denseFrameVertical,
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final geometry = NowPlayingChrome.resolveDenseTwoColumn(
            constraints.maxWidth - insets.right,
            constraints.maxHeight,
            controls: controlsFull,
            controlsAtEase: controlsAtEase,
          );
          final window = Size(
            constraints.maxWidth + insets.left + 2 * NowPlayingChrome.denseFramePadding,
            constraints.maxHeight + insets.vertical + 2 * NowPlayingChrome.denseFrameVertical,
          );
          // Over a short window's lyrics the title steps down with them, a touch under the line being sung.
          double titleScale(double lyricWidth, double share) => focusShortTitleScale(
            scaler.scale(text.titleLarge!.fontSize!),
            focusActiveSize(math.max(lyricWidth, 120), twoColumnHeightDp: window.height) * scaler.scale(1),
            window.height,
            share,
          );
          final timed = switch (state.lyrics) {
            LyricsReady(:final sheet) => sheet.isSynced,
            LyricsLoading() => false,
          };
          final plan = focusDensePlan(
            window: window,
            insets: insets,
            columns: geometry,
            titleRow: titleRow,
            gap: _denseTitleToProgress,
            pageInset: _densePageInset,
            titleInk: (lyricWidth) => measureFocusTitleInk(
              context,
              titleScale: titleScale(lyricWidth, timed ? 1 : 0),
              title: state.track.title ?? '',
              titleStyle: text.titleLarge!,
              artist: state.track.artist ?? '',
              artistStyle: text.labelLarge!,
              beside: true,
              gap: NowPlayingTokens.heroOneLineGap,
            ),
          );
          ink.plan = plan;
          final solo = plan.solo!;
          final spineRoom = geometry.leftWidth - geometry.restCover - NowPlayingChrome.ratingColumn;
          final spine = _BesideCoverSpine.of(state: state, length: geometry.restCover, room: spineRoom);
          final left = AnimatedBuilder(
            animation: Listenable.merge([ink.pose, ink.stage, atEase, linePresence]),
            builder: (context, _) {
              final f = focus.value.clamp(0.0, 1.0);
              final e = atEase.value.clamp(0.0, 1.0);
              final cover = lerpDouble(lerpDouble(geometry.restCover, geometry.focusCover, f)!, geometry.easeCover, e)!;
              final transportHeight = denseTransportHeight(NowPlayingChrome.denseControlSize);
              // Without lyrics the title and the keys stand in one column beside the cover, the keys over the title:
              // they never cross it, but go and come up in their other place.
              final centred = (1 - linePresence.value.clamp(0.0, 1.0)) * ink.inkPose;
              final moved = solo.moved(centred);
              final sink = (transportHeight + _denseTitleToProgress) * (1 - e) * (1 - moved);
              final room = math.max(
                geometry.leftWidth,
                math.min(solo.columnWidth, constraints.maxWidth - NowPlayingChrome.denseColumnGap - 200),
              );
              return SizedBox(
                width: lerpDouble(geometry.leftWidth, room, centred),
                child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  SizedBox(
                    height: cover,
                    child: Row(
                      children: [
                        _twoColumnCover(
                          context,
                          state: state,
                          controller: controller,
                          edge: cover,
                          request: math.max(geometry.easeCover, geometry.restCover),
                          onTap: toggleFocus,
                        ),
                        _BesideCoverSpine(
                          length: geometry.restCover,
                          room: spineRoom,
                          away: f,
                          spine: spine,
                        ),
                        _twoColumnRating(
                          state: state,
                          vm: vm,
                          side: NowPlayingChrome.dualPaneRatingSide * (1 - f),
                          away: f,
                          interactive: restStage,
                        ),
                      ],
                    ),
                  ),
                  Expanded(
                    child: Stack(
                      clipBehavior: Clip.none,
                      children: [
                        Positioned(
                          left: 0,
                          bottom: centred >= 0.5 ? titleRow + focusSoloAboutHeight + _denseTitleToProgress + 8 : 0,
                          child: _InSolo(
                            solo: solo,
                            centred: centred,
                            width: geometry.leftWidth,
                            child: Opacity(
                              opacity: (2 * centred - 1).abs().clamp(0.0, 1.0),
                              child: SizedBox(
                                height: transportHeight,
                                child: LayoutBuilder(
                                  builder: (context, stack) => _twoColumnTransport(
                                    context,
                                    ref,
                                    state: state,
                                    vm: vm,
                                    notes: notes,
                                    clock: clock,
                                    pressed: pressed,
                                    width: stack.maxWidth,
                                    controlSize: NowPlayingChrome.denseControlSize,
                                    dense: true,
                                    atEase: atEase,
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                        Positioned(
                          left: 0,
                          bottom: sink,
                          child: _InSolo(
                            solo: solo,
                            centred: centred,
                            width: geometry.leftWidth,
                            child: SizedBox(
                              height: titleRow,
                              child: FocusInkTint(
                                child: _DenseTitleRow(
                                  track: state.track,
                                  controller: controller,
                                  titleScale: titleScale(plan.lyricWidth, linePresence.value * ink.inkPose),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              );
            },
          );
          final topRow = _DenseTopRow(
            back: SizedBox.square(
              dimension: NowPlayingChrome.denseTopRowHeight,
              child: IconButton(
                key: const ValueKey('np-dense-back'),
                padding: EdgeInsets.zero,
                tooltip: NowPlayingStrings.of(context).cdCloseNowPlaying,
                onPressed: back,
                icon: AnimatedBuilder(
                  animation: controller.dragDy.animation,
                  builder: (context, child) =>
                      Transform.rotate(angle: math.pi * controller.dismissFraction, child: child),
                  child: Icon(
                    YoinSymbols.chevronDown,
                    size: NowPlayingTokens.chevronGlyph,
                    color: colors.onSurfaceVariant,
                  ),
                ),
              ),
            ),
            label: _DensePlaceLabel(state: state, controller: controller),
            tabs: NowPlayingTextTabs(
              key: const ValueKey('np-dense-tabs'),
              selected: pageTarget,
              onSelect: onSelectPage,
            ),
            icons: Row(mainAxisSize: MainAxisSize.min, children: _twoColumnIcons(context, vm)),
          );
          final right = Padding(
            padding: EdgeInsets.only(right: insets.right),
            child: LyricToolsWakeGuard(
              enabled: pageTarget == NowPlayingDetailPage.lyrics && !inFocus,
              band: _denseActionsHeight,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  _Retreat(progress: ink.chromeOf, child: topRow),
                  const SizedBox(height: NowPlayingChrome.denseRowGap),
                  Expanded(
                    // The open Ask card takes what the column leaves under its top row.
                    child: LayoutBuilder(
                      builder: (context, below) {
                        final askCap = (below.maxHeight - NowPlayingChrome.denseRowGap - _askFocusedSlack).clamp(
                          0.0,
                          NowPlayingAboutTokens.askFocusedHeight,
                        );
                        return Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            Expanded(
                              child: _twoColumnPager(
                                context,
                                state: state,
                                vm: vm,
                                controller: controller,
                                notes: notes,
                                clock: clock,
                                autoFollow: autoFollow,
                                page: page,
                                pageTarget: pageTarget,
                                onPageDrag: onPageDrag,
                                onPageDragEnd: onPageDragEnd,
                                windowTop: insets.top + NowPlayingChrome.denseTopRowHeight,
                                focus: ink.fieldOf,
                                swipe: !inFocus,
                                inset: _densePageInset,
                              ),
                            ),
                            const SizedBox(height: NowPlayingChrome.denseRowGap),
                            _DualTools(
                              page: page,
                              notes: notes,
                              clock: clock,
                              onBarHeight: onBarHeight,
                              barHeight: barHeight,
                              askSlot: askSlot,
                              bottom: 0,
                              slot: _denseActionsHeight,
                              keySize: LyricToolsMetrics.denseKeySize,
                              inset: _densePageInset,
                              askCap: askCap,
                              focus: focus,
                              inlineWrite: true,
                            ),
                          ],
                        );
                      },
                    ),
                  ),
                ],
              ),
            ),
          );
          return Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              left,
              const SizedBox(width: NowPlayingChrome.denseColumnGap),
              Expanded(child: right),
            ],
          );
        },
      ),
    );
  }
}

/// The half-folded tablet (TwoColumnForm.Hinge), built from the same pieces. ABOVE the hinge, upright:
/// the top bar (back top-left, Playing from, queue / devices / write note), the cover with its rating
/// column (heart), and beside them the title, artist and quality tags over the Lyrics / About / Note tabs
/// and the always-present page. BELOW it, flat: the standard 56 controls with the times beside the wave,
/// and the page's action row. The hinge is read in window coordinates and moved into this page's; the
/// fold itself stays empty. No focus, no Expanded stage.
class _HingePane extends ConsumerStatefulWidget {
  const _HingePane({
    required this.state,
    required this.controller,
    required this.insets,
    required this.pressed,
    required this.autoFollow,
    required this.notes,
    required this.page,
    required this.pageTarget,
    required this.onSelectPage,
    required this.onPageDrag,
    required this.onPageDragEnd,
    required this.onWrite,
    required this.onBarHeight,
    required this.barHeight,
    required this.askSlot,
    required this.onOfferFocus,
  });

  final NowPlayingContent state;
  final NowPlayingOverlayController controller;
  final EdgeInsets insets;
  final ValueNotifier<TransportKey> pressed;
  final ValueNotifier<bool> autoFollow;
  final NowPlayingNotes notes;
  final Animation<double> page;
  final NowPlayingDetailPage pageTarget;
  final void Function(NowPlayingDetailPage page) onSelectPage;
  final void Function(double dx, double width) onPageDrag;
  final void Function(double velocity, double width) onPageDragEnd;
  final VoidCallback onWrite;
  final ValueChanged<double> onBarHeight;
  final Animation<double> barHeight;
  final Animation<double> askSlot;
  final ValueChanged<bool> onOfferFocus;

  @override
  ConsumerState<_HingePane> createState() => _HingePaneState();
}

class _HingePaneState extends ConsumerState<_HingePane> {
  @override
  Widget build(BuildContext context) {
    final state = widget.state;
    final controller = widget.controller;
    final insets = widget.insets;
    // The hinge layout has no focus: the cover takes no tap.
    widget.onOfferFocus(false);
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    final hinge = YoinWindowInfo.of(context).hingeBounds;
    const pageInset = DualPaneTokens.framePadding;
    return LayoutBuilder(
      builder: (context, constraints) {
        // The hinge arrives in window coordinates. The half-folded player always covers the whole window
        // (never a panel), so its page starts at the window's top: window and page coordinates agree. (A
        // measured offset would read the opening slide's paint transform and split mid-flight.)
        final split = tabletopSplit(constraints.maxHeight, hinge);
        final upper = Padding(
          padding: EdgeInsets.fromLTRB(
            insets.left + DualPaneTokens.framePadding,
            insets.top + 8,
            insets.right + DualPaneTokens.framePadding,
            12,
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              SizedBox(
                height: DualPaneTokens.topBarHeight,
                child: _TopBar(
                  controller: controller,
                  context0: state.context,
                  onContextTap: _contextTarget(state.context, controller),
                  onClose: controller.close,
                  trailing: _twoColumnIcons(context, vm, onWrite: widget.onWrite),
                ),
              ),
              const SizedBox(height: 8),
              Expanded(
                child: LayoutBuilder(
                  builder: (context, box) {
                    final coverSide = math.max(
                      0.0,
                      math.min(box.maxHeight, box.maxWidth * _hingeCoverShare - NowPlayingChrome.dualPaneRatingSide),
                    );
                    return Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        SizedBox(
                          height: coverSide,
                          child: Row(
                            children: [
                              _twoColumnCover(
                                context,
                                state: state,
                                controller: controller,
                                edge: coverSide,
                                request: coverSide,
                                onTap: null,
                                flight: false,
                              ),
                              _twoColumnRating(
                                state: state,
                                vm: vm,
                                side: NowPlayingChrome.dualPaneRatingSide,
                                away: 0,
                                interactive: true,
                              ),
                            ],
                          ),
                        ),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              Padding(
                                padding: const EdgeInsets.symmetric(horizontal: pageInset),
                                child: _HingeTitleBlock(track: state.track, controller: controller),
                              ),
                              const SizedBox(height: 8),
                              Padding(
                                padding: const EdgeInsetsDirectional.only(start: pageInset),
                                child: SizedBox(
                                  height: NowPlayingTokens.tabRowNominal,
                                  child: Align(
                                    alignment: AlignmentDirectional.centerStart,
                                    // A flip phone's narrow page column: the labels give a little rather than spill.
                                    child: FittedBox(
                                      fit: BoxFit.scaleDown,
                                      alignment: AlignmentDirectional.centerStart,
                                      child: NowPlayingTextTabs(
                                        selected: widget.pageTarget,
                                        onSelect: widget.onSelectPage,
                                      ),
                                    ),
                                  ),
                                ),
                              ),
                              const SizedBox(height: 4),
                              Expanded(
                                child: _twoColumnPager(
                                  context,
                                  state: state,
                                  vm: vm,
                                  controller: controller,
                                  notes: widget.notes,
                                  clock: clock,
                                  autoFollow: widget.autoFollow,
                                  page: widget.page,
                                  pageTarget: widget.pageTarget,
                                  onPageDrag: widget.onPageDrag,
                                  onPageDragEnd: widget.onPageDragEnd,
                                  windowTop: insets.top + DualPaneTokens.topBarHeight + 16,
                                  focus: const AlwaysStoppedAnimation(0),
                                  swipe: true,
                                  inset: pageInset,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ],
                    );
                  },
                ),
              ),
            ],
          ),
        );
        final lower = Padding(
          padding: EdgeInsets.fromLTRB(
            insets.left + DualPaneTokens.framePadding,
            16,
            insets.right + DualPaneTokens.framePadding,
            insets.bottom + 16,
          ),
          child: LayoutBuilder(
            builder: (context, box) {
              const transportHeight = NowPlayingTokens.controlSize * 2 + NowPlayingTokens.controlRowGap;
              final askCap = (box.maxHeight - transportHeight - _hingeDeckGap - _askFocusedSlack).clamp(
                0.0,
                NowPlayingAboutTokens.askFocusedHeight,
              );
              return LyricToolsWakeGuard(
                enabled: widget.pageTarget == NowPlayingDetailPage.lyrics,
                band: DualPaneTokens.accessoryHeight,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    SizedBox(
                      height: transportHeight,
                      child: _twoColumnTransport(
                        context,
                        ref,
                        state: state,
                        vm: vm,
                        notes: widget.notes,
                        clock: clock,
                        pressed: widget.pressed,
                        width: box.maxWidth,
                        controlSize: NowPlayingTokens.controlSize,
                      ),
                    ),
                    const Spacer(),
                    const SizedBox(height: _hingeDeckGap),
                    _DualTools(
                      page: widget.page,
                      notes: widget.notes,
                      clock: clock,
                      onBarHeight: widget.onBarHeight,
                      barHeight: widget.barHeight,
                      askSlot: widget.askSlot,
                      bottom: 0,
                      inset: 0,
                      askCap: askCap,
                    ),
                  ],
                ),
              );
            },
          ),
        );
        return Column(
          key: const ValueKey('np-hinge'),
          children: [
            SizedBox(height: split.display, child: upper),
            SizedBox(height: split.gap),
            Expanded(child: lower),
          ],
        );
      },
    );
  }
}

/// The hinge's title over the tabs (HingeTitleBlock): the title on one marquee line, the artist and the
/// quality tags under it.
class _HingeTitleBlock extends StatelessWidget {
  const _HingeTitleBlock({required this.track, required this.controller});

  final Track track;
  final NowPlayingOverlayController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        GestureDetector(
          onTap: switch (track.albumId) {
            final id? => () => _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, id)),
            null => null,
          },
          child: NowPlayingExplicitLine(
            text: track.title ?? '',
            style: text.headlineSmall!,
            explicit: track.isExplicit,
            child: Marquee(
              text: track.title ?? '',
              style: text.headlineSmall!.copyWith(color: colors.onSurface),
            ),
          ),
        ),
        const SizedBox(height: DualPaneTokens.titleLineGap),
        Row(
          children: [
            Flexible(
              child: GestureDetector(
                onTap: switch (track.artistId) {
                  final id? => () => _leaveTo(
                    controller,
                    (nav) => DetailRoutes.openArtist(nav, id, name: track.artist),
                  ),
                  null => null,
                },
                child: Text(
                  track.artist ?? '',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: text.titleMedium!.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
            ),
            const NowPlayingFormatTags(),
          ],
        ),
      ],
    );
  }
}
