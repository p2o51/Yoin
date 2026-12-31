/// An Inbox picture, opened (YOI-226; Android InboxImageScreen.kt): the
/// picture, right under it what can be done with its words, one list of the
/// songs on it, and under the thumb listening to them. Choosing words, putting
/// one right and the playlists only change what is in the same places; nothing leaves the page.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../platform/openin/open_in_host.dart' show InboxPaste;
import '../../ui/adaptive/yoin_window_info.dart';
import 'inbox_image_bar.dart';
import 'inbox_image_copied.dart';
import 'inbox_image_live.dart';
import 'inbox_image_model.dart';
import 'inbox_image_panels.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_pictures.dart';
import 'inbox_image_plan.dart';
import 'inbox_image_prints.dart';
import 'inbox_image_rows.dart';
import 'inbox_image_state.dart';
import 'inbox_image_tools.dart';

/// [onSongMenu]: a found song was held. [onLink]: a link was tapped; [onCopiedMenu]: it or a text was held. [paste]:
/// something was copied outside since the page was left; its key stands with them.
class InboxImageScreen extends StatefulWidget {
  const InboxImageScreen({
    super.key,
    required this.model,
    required this.does,
    required this.onBack,
    this.onHolds,
    required this.onElsewhere,
    required this.onSongMenu,
    required this.onLink,
    required this.onCopiedMenu,
    this.paste = false,
    required this.onPasted,
  });

  final InboxImageModel model;
  final ImageMenuDoes does;
  final VoidCallback onBack;

  /// A back is this page's now, or no longer ([InboxImageScreenPageState.takeBack]).
  final ValueChanged<bool>? onHolds;
  final VoidCallback onElsewhere;
  final ValueChanged<String> onSongMenu;
  final ValueChanged<ImageCopiedUi> onLink;
  final ValueChanged<ImageCopiedUi> onCopiedMenu;
  final bool paste;
  final ValueChanged<InboxPaste> onPasted;

  @override
  State<InboxImageScreen> createState() => InboxImageScreenPageState();
}

class InboxImageScreenPageState extends State<InboxImageScreen> with TickerProviderStateMixin {
  final _rows = ImageRowList();
  final _keys = ImageBarKeys();
  late final _dropping = ImageDropping(this, _state);
  LivePlan? _live;
  ImagePanel? _panel;
  bool _big = false;
  bool _held = false;

  /// Where the picture was tapped to be enlarged, a share of its height.
  double? _looked;
  double _landedFrom = 0;

  /// Read as something falls, not as it is drawn: how wide the field under the picture is.
  double _field = 0;
  late ImageMode _mode = _state.mode;
  late bool _busy = _state.busy;

  InboxImageModel get _model => widget.model;
  InboxImageScreenState get _state => _model.state;

  /// A back is this page's: a panel, or anything but its songs.
  bool get holdsBack => _panel != null || _state.mode != ImageMode.songs;

  void takeBack() => _panel != null ? setState(() => _panel = null) : _model.showSongs();

  @override
  void initState() {
    super.initState();
    _model.addListener(_changed);
  }

  @override
  void didUpdateWidget(InboxImageScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (identical(oldWidget.model, widget.model)) return;
    oldWidget.model.removeListener(_changed);
    _model.addListener(_changed);
  }

  void _changed() {
    if (!mounted) return;
    setState(() {
      final s = _state;
      if (s.mode != _mode || s.busy != _busy) _panel = null;
      if (s.mode != ImageMode.songs) _big = false;
      _mode = s.mode;
      _busy = s.busy;
    });
  }

  @override
  void dispose() {
    _model.removeListener(_changed);
    _live?.dispose();
    _dropping.dispose();
    _rows.dispose();
    super.dispose();
  }

  void _leave() => _state.mode != ImageMode.songs ? _model.showSongs() : widget.onBack();

  ImageSpace _space(BuildContext context, BoxConstraints size) {
    final media = MediaQuery.of(context);
    final window = YoinWindowInfo.of(context);
    final hinge = window.isTabletop ? window.hingeBounds : null;
    return ImageSpace(
      size.maxWidth,
      size.maxHeight,
      top: media.viewPadding.top,
      bottom: math.max(media.viewPadding.bottom, media.viewInsets.bottom),
      left: media.viewPadding.left,
      right: media.viewPadding.right,
      low: window.isCompactHeight,
      hinge: hinge == null ? null : (hinge.top, hinge.bottom),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_held != holdsBack) widget.onHolds?.call(_held = holdsBack);
    final scheme = Theme.of(context).colorScheme;
    return Material(
      color: scheme.surfaceContainerLow,
      child: LayoutBuilder(
        builder: (context, size) {
          final space = _space(context, size);
          final s = _model.wording.image;
          final up = _state.loaded && !_state.gone;
          return Stack(
            fit: StackFit.expand,
            children: [
              if (up)
                ..._page(context, space)
              else if (_state.gone)
                Center(
                  child: Padding(
                    padding: const EdgeInsets.all(32),
                    child: Text(
                      s.gone,
                      textAlign: TextAlign.center,
                      style: Theme.of(context).textTheme.bodyLarge?.copyWith(color: scheme.onSurfaceVariant),
                    ),
                  ),
                ),
              if (!up) ..._pageKeys(context, space),
            ],
          );
        },
      ),
    );
  }

  List<Widget> _page(BuildContext context, ImageSpace space) {
    final state = _state;
    final s = _model.wording.image;
    final rtl = Directionality.of(context) == TextDirection.rtl;
    final reduced = ImageSprings.reducedIn(context);
    final songs = state.mode == ImageMode.songs;
    final folds = state.mode == ImageMode.words;
    final rowHeight = imageRowHeight(context);
    final tools = ImageToolsLook.of(context, narrow: !space.wide);
    final printsHeight = imagePrintsHeight(context);
    final listed = rowsOf(state);
    final hung = songs || folds ? state.hanging : const <ImageSongUi>[];
    final paste = widget.paste && !state.busy;
    final plan = placeImage(
      space,
      [for (final p in state.pictures) p.ratio],
      ImageWants(
        listed.length,
        rowHeight,
        extra: hung.isEmpty ? 0 : printsHeight,
        tools: state.busy || state.mode == ImageMode.playlists ? 0 : tools.height,
        bar: state.mode != ImageMode.fix,
        big: _big && songs,
        words: folds,
        dots: state.pictures.length > 1,
        copied: songs && (state.copied.isNotEmpty || paste) ? imageCopiedHeight(context) : 0,
      ),
    );
    final live = _live ??= LivePlan(this, plan, space);
    live.go(plan, space, reduced: reduced);
    _dropping.go(state, folds: plan.folds, reduced: reduced);
    // Folded away the list goes, and comes back with what was put on it.
    final rows = plan.folds ? const <ImageRow>[] : listed;
    final prints = plan.folds ? const <ImageSongUi>[] : hung;
    double fieldLeft() => live.toolsLeft + (rtl ? live.toolsWidth - _field : 0);
    double fieldWidth() => _field;

    Widget content(BuildContext context, ImageRow row, Animation<double> shown) => switch (row) {
      final SongRow r => ImageSongRow(r, shown: shown, model: _model, onMenu: widget.onSongMenu),
      TroubleRow(:final trouble) => switch (trouble) {
        ImageLookupTrouble.noAccount => ImageWayOnRow(
          text: s.unlooked,
          label: s.addAccount,
          shown: shown,
          onTap: _model.addAccount,
        ),
        ImageLookupTrouble.reconnect => ImageWayOnRow(
          text: s.unlooked,
          label: s.reconnect,
          shown: shown,
          onTap: () => unawaited(_model.reconnect()),
        ),
        ImageLookupTrouble.unreachable => ImageWayOnRow(
          text: s.unlooked,
          label: s.lookAgain,
          shown: shown,
          onTap: () => unawaited(_model.lookAgain()),
        ),
      },
      UnreadRow() => ImageWayOnRow(
        text: s.unread,
        label: s.reread,
        shown: shown,
        onTap: () => unawaited(_model.readUnread()),
      ),
      HitRow(:final hit) => ImageHitRow(
        hit,
        shown: shown,
        model: _model,
        onTap: () {
          _landedFrom = math.max(0, rows.indexWhere((r) => r.key == row.key)).toDouble();
          unawaited(_model.pickHit(hit));
        },
      ),
      ListRow(:final list) => ImageListRow(list, shown: shown, model: _model),
      SaidRow(:final saying, :final n) => ImageSaidRow(switch (saying) {
        ImageSaying.notFound => s.notFound,
        ImageSaying.listsFailed => _model.wording.component.playlistLoadFailed,
        ImageSaying.leftOut => s.addAllLeftOut(n),
      }),
      SeekingRow() => RowLoader(shown: shown),
    };

    return [
      ImagePictures(
        state: state,
        plan: plan,
        live: live,
        space: space,
        big: _big,
        looked: _looked,
        onTurn: _model.turnTo,
        onSwap: _model.openWords,
        onBig: (at) => setState(() {
          _looked = at;
          _big = !_big;
        }),
        onPick: _model.pickWords,
      ),
      ImageRows(
        list: _rows,
        rows: rows,
        live: live,
        rowHeight: rowHeight,
        extra: prints.isEmpty ? 0 : printsHeight,
        underHeight: printsHeight,
        landed: state.landed,
        landedFrom: () => _landedFrom,
        added: state.added,
        dropped: state.dropped,
        nudged: state.nudged,
        under: ImagePrints(songs: prints, nudged: state.nudged, model: _model),
        content: content,
      ),
      ImageCopiedRow(
        things: songs ? state.copied : const [],
        live: live,
        nudged: state.nudged,
        paste: songs && paste,
        onPasted: widget.onPasted,
        onOpen: (thing) => thing.kind == ImageCopiedKind.text ? _model.openText(thing.id) : widget.onLink(thing),
        onMenu: widget.onCopiedMenu,
      ),
      ImageFalling(
        list: _rows,
        live: live,
        rowHeight: rowHeight,
        fieldLeft: fieldLeft,
        fieldWidth: fieldWidth,
        content: content,
      ),
      ImageTools(
        state: state,
        live: live,
        look: tools,
        beside: space.sideBySide,
        more: _panel == ImagePanel.more,
        model: _model,
        onElsewhere: widget.onElsewhere,
        onMore: () => setState(() => _panel = ImagePanel.more),
        fieldWidth: (w) => _field = w,
      ),
      ImageDrops(dropping: _dropping, live: live, fieldLeft: fieldLeft, fieldWidth: fieldWidth),
      ImageBar(
        state: state,
        live: live,
        keys: _keys,
        dropping: _dropping,
        sourcesOpen: _panel == ImagePanel.sources,
        model: _model,
        onSources: () {
          _model.openSources();
          setState(() => _panel = ImagePanel.sources);
        },
      ),
      _Announced(state, model: _model),
      ..._pageKeys(context, space),
      ImageMenu(
        open: _panel == ImagePanel.more,
        from: () => Rect.fromLTWH(
          live.toolsLeft + (rtl ? 0 : live.toolsWidth - tools.key),
          live.toolsTop,
          tools.key,
          tools.key,
        ),
        space: space,
        state: state,
        model: _model,
        does: widget.does,
        onClose: _close,
      ),
      ImageSources(
        open: _panel == ImagePanel.sources,
        from: () => _keys.sourceRect(live, rtl: rtl),
        space: space,
        state: state,
        model: _model,
        onClose: _close,
      ),
    ];
  }

  void _close() {
    if (mounted && _panel != null) setState(() => _panel = null);
  }

  /// The two round keys over the picture: back, and into the archive.
  List<Widget> _pageKeys(BuildContext context, ImageSpace space) {
    final top = space.top + (space.wide ? 8 : 6);
    final rtl = Directionality.of(context) == TextDirection.rtl;
    final left = space.left + space.edge, right = space.right + space.edge;
    final shown = _state.loaded && !_state.gone && _state.mode == ImageMode.songs;
    return [
      Positioned(
        key: const ValueKey('inbox-image-back'),
        top: top,
        left: rtl ? null : left,
        right: rtl ? right : null,
        width: 48,
        height: 48,
        child: ImageRoundButton(icon: YoinSymbols.back, label: _model.wording.image.back, onTap: _leave),
      ),
      Positioned(
        key: const ValueKey('inbox-image-archive'),
        top: top,
        left: rtl ? left : null,
        right: rtl ? null : right,
        width: 48,
        height: 48,
        child: ImageRoundButton(
          icon: YoinSymbols.folder,
          label: _model.wording.inbox.archive,
          shown: shown,
          onTap: () => unawaited(_model.archive()),
        ),
      ),
    ];
  }
}

/// What a song looked for came to, said once as it is known: whoever can't see the row change hears it.
class _Announced extends StatefulWidget {
  const _Announced(this.state, {required this.model});

  final InboxImageScreenState state;
  final InboxImageModel model;

  @override
  State<_Announced> createState() => _AnnouncedState();
}

class _AnnouncedState extends State<_Announced> {
  static const _for = Duration(seconds: 3);

  String _said = '';
  Timer? _timer;
  late Map<String, ImageSongState> _before = _now;
  late int _nudged = widget.state.nudged?.n ?? 0;

  Map<String, ImageSongState> get _now => {for (final s in widget.state.songs) s.key: s.state};

  @override
  void didUpdateWidget(_Announced oldWidget) {
    super.didUpdateWidget(oldWidget);
    final s = widget.model.wording.image;
    // Sent to the list again while that is out of sight.
    if (widget.state.nudged case final beat? when beat.n > _nudged) {
      _nudged = beat.n;
      final song = widget.state.songs.where((x) => x.key == beat.key).firstOrNull;
      if (song != null && widget.state.mode == ImageMode.words) _say('${song.words}, ${s.there}');
    }
    final known = [
      for (final song in widget.state.songs)
        if (_before[song.key] == ImageSongState.looking)
          ?switch (song.state) {
            ImageSongState.found => [song.title, ?song.artist].join(', '),
            ImageSongState.review => '${song.words}, ${s.unsureState}',
            ImageSongState.notFound => '${song.words}, ${s.notFound}',
            _ => null,
          },
    ];
    _before = _now;
    if (known.isNotEmpty) _say(known.join(', '));
  }

  void _say(String text) {
    _said = text;
    _timer?.cancel();
    // Said, not left standing: nobody should come upon it once the song has gone.
    _timer = Timer(_for, () => setState(() => _said = ''));
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => _said.isEmpty
      ? const SizedBox.shrink()
      : Align(
          alignment: Alignment.topLeft,
          child: Semantics(container: true, liveRegion: true, label: _said, child: const SizedBox.square(dimension: 1)),
        );
}
