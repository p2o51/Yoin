import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/foundation.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart' show SystemUiOverlayStyle;
import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../data/model/model.dart';
import '../../data/source/music_source.dart' show MusicSource;
import '../../app/providers.dart';
import '../../platform/window/window_caption.dart' show WindowButtons;
import '../../theme/system_bars.dart';
import '../../ui/component/artwork_image.dart' show DemoArtwork, artworkCoverOf;
import '../lyrics_logic.dart';
import '../now_playing_view_model.dart';
import '../playhead_clock.dart';
import '../transport_pulse.dart';
import '../transport_signal.dart';
import 'background_clock.dart';
import 'cover_art.dart';
import 'cover_cut.dart';
import 'cover_ink.dart';
import 'ink_color.dart';
import 'cover_matte.dart';
import 'entry.dart';
import 'focus_ink_drive.dart';
import 'focus_ink_host.dart';
import 'focus_ink_overlay.dart';
import 'ink_atlas.dart';
import 'ink_idle.dart';
import 'ink_images.dart';
import 'ink_math.dart';
import 'ink_motion.dart';
import 'ink_params.dart';
import 'ink_renderer.dart';
import 'ink_shaders.dart';
import 'ink_text.dart';
import 'ink_tiles.dart';
import 'ink_uniforms.dart';
import 'interact.dart';
import 'key_inks.dart';
import 'lyric_scroll.dart';
import 'pull_back.dart';
import 'song_clock.dart';
import 'stage_geometry.dart';
import 'text_ground.dart';
import 'tiers.dart';
import 'track_change.dart';

/// Families the lyrics' glyphs may fall back to where the host finds none by itself (screenshot tests).
@visibleForTesting
List<String> focusInkFontFallback = const [];

/// Focus's ink pool under the player (Android FocusInkStage.kt): it takes the cover and the timed lyrics over as
/// Focus opens, on one progress, and hands them back as it closes.
///
/// It runs only while Focus is open, opening or closing, in the foreground: each step asks for the next one, at once
/// while something moves and after the pool's own pause once all is quiet. At rest there is no step at all.
class FocusInkStage extends ConsumerStatefulWidget {
  const FocusInkStage({
    super.key,
    required this.host,
    required this.signal,
    required this.state,
    required this.clock,
    required this.direction,
    required this.atEase,
    required this.linePresence,
  });

  final FocusInkHost host;
  final NowPlayingTransportSignal signal;
  final NowPlayingContent? state;
  final PlayheadClock clock;

  /// The way the queue last moved: 1 on, -1 back.
  final int direction;

  /// How far the controls have stepped away.
  final Animation<double> atEase;

  /// 1 while the song has timed lines (or they load), 0 without; sprung.
  final Animation<double> linePresence;

  @override
  ConsumerState<FocusInkStage> createState() => FocusInkStageState();
}

/// The colours in the pool, on their way to the cover's.
class _ShownInks {
  _ShownInks(FocusInkPalette p) : current = p.lyricActive, rest = p.lyricRest, inverse = p.inverse {
    _jump(p);
  }

  late List<List<double>> area;
  late List<double> cum;
  late List<double> accent;
  late double solid;
  late Rgb water;
  Rgb current;
  Rgb rest;
  Rgb inverse;

  FocusPoolInks get pool => (area: area, shares: cum, accent: accent);

  void _jump(FocusInkPalette p) {
    area = p.area;
    cum = p.cum;
    accent = p.accent;
    solid = p.solid;
    water = p.water;
  }

  void chase(FocusInkPalette p, double k, double type) {
    _jump(p);
    inverse = _mix(inverse, p.inverse, k);
    current = _mix(current, p.lyricActive, type);
    rest = _mix(rest, p.lyricRest, type);
  }
}

Rgb _mix(Rgb a, Rgb b, double t) => [for (var i = 0; i < 3; i++) a[i] + (b[i] - a[i]) * t];

Rect _rect(List<double> r) => Rect.fromLTWH(r[0], r[1], r[2], r[3]);
List<double> _list(Rect r) => [r.left, r.top, r.width, r.height];

@visibleForTesting
class FocusInkStageState extends ConsumerState<FocusInkStage> with WidgetsBindingObserver {
  FocusInkHost get _host => widget.host;
  FocusInkDrive get _drive => widget.host.drive;

  FocusInkRenderer? _renderer;
  bool _tilesAsked = false;
  FocusCoverArtFeed? _feed;

  // ---- frames ----
  Timer? _pause;
  int? _callback;
  bool _foreground = true;
  bool _muted = false;
  int? _lastNs;
  Size _size = Size.zero;
  double _dpr = 1;
  bool _reduced = false;

  // ---- the stage's own state (Android FocusInkStage.kt, under its names) ----
  FocusInkHandoff _handoff = FocusInkHandoff();
  final FocusTrackChange _change = FocusTrackChange();
  final FocusLyricSwap _swap = FocusLyricSwap();
  final FocusStageClock _clock = FocusStageClock();
  final FocusLyricScroll _scroll = FocusLyricScroll();
  final FocusInkInteractions _ix = FocusInkInteractions();
  final FocusInkGovernor _governor = FocusInkGovernor(FocusInkTier.normal);
  final FocusInkBackgroundClock _background = FocusInkBackgroundClock();
  final math.Random _random = math.Random();
  FocusEntryArrival _arrival = FocusEntryArrival();

  FocusCoverArt? _art;
  FocusCoverArt? _oldArt;
  FocusCoverArt? _incoming;
  FocusCoverArt? _pendingArt;
  final List<VoidCallback> _trash = [];

  /// The songs [_art] and [_pendingArt] are of: covers are told apart by their picture, songs of one album share it.
  String? _artSong;
  String? _pendingSong;

  _ShownInks? _shown;
  FocusInkPalette? _keysOf;
  FocusKeyInks? _keysTo;
  FocusKeyInks? _keys;
  FocusPoolInks? _lingering;
  double _paletteSeed = 0;
  double _trackSeed = 0;
  (Rgb, Rgb)? _turnsFrom;
  (double, double)? _poolSeed;

  FocusTrackLyrics? _lyrics;
  FocusTrackLyrics? _pendingLyrics;
  FocusTrackLyrics? _scrollFor;
  Object? _laidFor;

  /// The same lines laid out for a new width: they take the old ones' place once their glyphs are here.
  FocusTrackLyrics? _relaid;
  InkLyricType? _relaidType;
  Timer? _relay;
  Size _laidSize = Size.zero;
  bool _resized = false;

  /// How far each line the mouse is (or was) on stands out, 0..1.
  final Map<int, double> _lift = {};
  double _lastList = double.nan;
  int? _lineNow;
  InkAtlasBuilder? _builder;
  Object? _builderFor;
  bool _building = false;
  bool _glyphsFailed = false;
  InkAtlas? _atlas;
  FocusTrackLyrics? _atlasLyrics;
  FocusLineRange _atlasRegular = FocusLineRange.empty;
  InkAtlas? _oldAtlas;
  InkLyricType? _type;

  double _chrome = 0;
  double _poolIn = 0;
  double _fieldTime = 14;
  List<double>? _bars;
  double _cutK = double.nan;
  double _cutF = double.nan;
  FocusLineRoom _roomEase = FocusLineRoom.none;
  FocusLineRoom _roomOver = FocusLineRoom.none;
  int _linesBelow = 4;
  int? _tapSeen;
  Offset _likeAt = Offset.zero;
  double _likeT = double.nan;
  bool _likeStill = false;
  double _lastInset = double.nan;
  double _lastControls = double.nan;
  int _lastDraw = 0;
  int _lastPool = 0;

  // ---- what a tap reads ----
  List<FocusLineState> _lastLines = const [];
  FocusLyricFrame? _frame;
  Rect _coverNow = Rect.zero;

  /// Where a tap is the cover's: the app's own cover, unseen under the ink (Android reportFocusCover), not the bigger
  /// picture drawn over it, whose foot runs down to the lyrics: a tap just over them would leave Focus.
  Rect _coverTap = Rect.zero;
  final ValueNotifier<List<double>?> _spine = ValueNotifier(null);
  final ValueNotifier<List<double>?> _aboutAt = ValueNotifier(null);
  List<double>? _about;

  /// The controls' alpha the frame before, and what the ink is doing: for tests.
  @visibleForTesting
  double get progress => _handoff.e;
  @visibleForTesting
  List<FocusLineState> get lines => _lastLines;
  @visibleForTesting
  Rect get cover => _coverNow;
  @visibleForTesting
  Rect get coverTap => _coverTap;
  @visibleForTesting
  bool get running => _callback != null || _pause != null;
  @visibleForTesting
  bool get prepared => _prepared;

  @visibleForTesting
  Size? get drawnSize => _renderer?.drawnSize;
  @visibleForTesting
  FocusLyricFrame? get lyricFrame => _frame;

  @override
  void debugFillProperties(DiagnosticPropertiesBuilder properties) {
    super.debugFillProperties(properties);
    properties
      ..add(DoubleProperty('progress', _handoff.e))
      ..add(DiagnosticsProperty('renderer', _renderer != null))
      ..add(DiagnosticsProperty('plan', _host.plan != null))
      ..add(DiagnosticsProperty('size', _size))
      ..add(StringProperty('song', widget.state?.songKey))
      ..add(StringProperty('art', _artSong))
      ..add(StringProperty('pending', _pendingArt == null ? null : _pendingSong))
      ..add(EnumProperty('route', _host.route));
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _foreground = _isForeground(WidgetsBinding.instance.lifecycleState);
    _host
      ..onWake = _wake
      ..lineAt = _lineAt
      ..onCover = ((at) => _coverTap.contains(at))
      ..onColumn = _onColumn
      ..keysAt = _keysAt
      ..settledLineY = _settledLineY
      ..ready = (() => _prepared);
    _drive.addListener(_wake);
    _drive.focus.addListener(_onFocus);
    _host.dismissed.addListener(_onDismiss);
    widget.atEase.addListener(_wake);
    widget.linePresence.addListener(_wake);
    widget.clock.addListener(_onClock);
    InkPrograms.instance.state.addListener(_onPrograms);
    InkPrograms.instance.load();
    _onPrograms();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _dpr = MediaQuery.devicePixelRatioOf(context);
    _reduced = MediaQuery.disableAnimationsOf(context);
    final muted = !TickerMode.valuesOf(context).enabled;
    if (muted && !_muted) {
      _sleep();
      if (!_asked && _active) {
        // (left while out of sight: there is nobody to play it to)
        _handoff = FocusInkHandoff();
        scheduleMicrotask(_leaveNow);
      }
    }
    _muted = muted;
    _wakeSoon();
  }

  /// A stage that fills its window learns of the new size before the frame that shows it, and draws for it at once: the
  /// picture is never stretched, nor short of the window's edge.
  @override
  void didChangeMetrics() {
    final planFor = _host.planFor;
    if (planFor == null || !mounted || !_active || _size.isEmpty) return;
    final view = View.of(context);
    final size = view.physicalSize / view.devicePixelRatio;
    if (size.isEmpty || (size == _size && view.devicePixelRatio == _dpr)) return;
    final plan = planFor(size);
    if (plan == null) return;
    _dpr = view.devicePixelRatio;
    _host.plan = plan;
    _resizeTo(size);
    _wake();
  }

  void _resizeTo(Size size) {
    if (size == _size) return;
    _size = size;
    _resized = true;
    _handoff.relayout();
  }

  @override
  void didUpdateWidget(FocusInkStage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.clock != widget.clock) {
      oldWidget.clock.removeListener(_onClock);
      widget.clock.addListener(_onClock);
    }
    if (oldWidget.atEase != widget.atEase) {
      oldWidget.atEase.removeListener(_wake);
      widget.atEase.addListener(_wake);
    }
    if (oldWidget.linePresence != widget.linePresence) {
      oldWidget.linePresence.removeListener(_wake);
      widget.linePresence.addListener(_wake);
    }
    _wakeSoon();
  }

  @override
  void deactivate() {
    _sleep();
    super.deactivate();
  }

  @override
  void activate() {
    super.activate();
    _wakeSoon();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _host
      ..onWake = null
      ..lineAt = null
      ..onCover = null
      ..onColumn = null
      ..keysAt = null
      ..settledLineY = null
      ..ready = null;
    _drive.removeListener(_wake);
    _drive.focus.removeListener(_onFocus);
    _host.dismissed.removeListener(_onDismiss);
    widget.atEase.removeListener(_wake);
    widget.linePresence.removeListener(_wake);
    widget.clock.removeListener(_onClock);
    InkPrograms.instance.state.removeListener(_onPrograms);
    _sleep();
    _relay?.cancel();
    _feed?.dispose();
    _renderer?.dispose();
    _builder?.dispose();
    _atlas?.dispose();
    _oldAtlas?.dispose();
    for (final art in {_art, _oldArt, _incoming, _pendingArt}) {
      art?.dispose();
    }
    _emptyTrash();
    if (_everDrew) WindowButtons.over(dark: null);
    _spine.dispose();
    _aboutAt.dispose();
    super.dispose();
  }

  static bool _isForeground(AppLifecycleState? state) =>
      state == null || state == AppLifecycleState.resumed || state == AppLifecycleState.inactive;

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    final foreground = _isForeground(state);
    if (foreground == _foreground) return;
    _foreground = foreground;
    if (foreground) {
      _wake();
    } else {
      _sleep();
      _renderer?.suspend();
      _emptyTrash();
    }
  }

  // ---- what it needs ready -----------------------------------------------------------------------------------------

  void _onPrograms() {
    final programs = InkPrograms.instance.programs;
    if (programs == null || _renderer != null || _tilesAsked) return;
    _tilesAsked = true;
    unawaited(_loadTiles(programs));
  }

  Future<void> _loadTiles(InkProgramSet programs) async {
    final InkTiles tiles;
    try {
      tiles = await InkTiles.load();
    } on Object catch (e) {
      debugPrint('Focus ink: no paper tiles ($e)');
      return;
    }
    if (!mounted) return;
    setState(() => _renderer = FocusInkRenderer(programs, tiles));
    _wake();
  }

  void _onArt(FocusCoverArt art) {
    if (!mounted) {
      art.dispose();
      return;
    }
    if (_pendingArt != null && !_inUse(_pendingArt!)) _pendingArt!.dispose();
    _pendingArt = art;
    _pendingSong = widget.state?.songKey;
    _wake();
    // (at rest no step runs: the art for the next opening is simply taken)
    if (!_active) _takeArt();
  }

  bool _inUse(FocusCoverArt art) => identical(art, _art) || identical(art, _oldArt) || identical(art, _incoming);

  /// [_pendingArt] at once, no crossing.
  void _takeArt() {
    final next = _pendingArt;
    if (next == null) return;
    _pendingArt = null;
    if (identical(next, _art)) return;
    _change.settle();
    for (final art in {_art, _oldArt, _incoming}) {
      if (art != null) _trash.add(art.dispose);
    }
    _oldArt = _incoming = null;
    _lingering = null;
    _turnsFrom = null;
    _art = next;
    _artSong = _pendingSong;
    if (!_active) {
      _shown = null;
      _bars = null;
      _cutK = _cutF = double.nan;
      _emptyTrash();
    }
  }

  void _emptyTrash() {
    for (final drop in _trash) {
      drop();
    }
    _trash.clear();
  }

  void _wantCover() {
    final state = widget.state;
    final plan = _host.plan;
    if (state == null || plan == null || _size.isEmpty) return;
    if (!_drive.offered || InkPrograms.instance.state.value == InkProgramsState.unavailable) return;
    final source = ref.read(activeSourceProvider).value;
    final wide = math.max(plan.focusCover.width, math.min(_size.shortestSide, _size.height * .62));
    final px = focusCoverDecodeWidth(wide, _dpr);
    final cover = state.track.coverArt;
    // (asked every frame: the url is worked out only when something it comes from is new)
    final asked = (state.songKey, cover, source, px);
    if (asked != _coverAsked) {
      _coverAsked = asked;
      _wantUrl(cover, source, px);
    }
    // (songs of one album: nothing new comes, the cover is this song's already)
    if (_pendingArt == null && _art?.coverKey == _coverKey) _artSong = state.songKey;
  }

  /// What the cover was last asked for by, and which one that was ([FocusCoverArt.coverKey]).
  (String, CoverRef?, MusicSource?, int)? _coverAsked;
  String _coverKey = '';

  void _wantUrl(CoverRef? cover, MusicSource? source, int px) {
    final url = switch (cover) {
      null => null,
      CoverUrl(:final url) when DemoArtwork.parse(url) != null => url,
      _ => source?.resolveCoverUrl(cover, size: px),
    };
    _coverKey = url == null ? '' : artworkCoverOf(url);
    (_feed ??= FocusCoverArtFeed(ref.read(focusCoverArtLoaderProvider), onArt: _onArt)).want(url, width: px);
  }

  /// The lines on stage: the timed ones, laid out for the column.
  void _layLyrics() {
    final state = widget.state;
    final plan = _host.plan;
    if (state == null || plan == null || _size.isEmpty) return;
    final sheet = switch (state.lyrics) {
      LyricsReady(:final sheet) => sheet,
      LyricsLoading() => null,
    };
    final width = math.max(plan.lyricWidth, 120.0);
    final scale = MediaQuery.textScalerOf(context).scale(1);
    final portraitPhone = !plan.twoColumn && _size.height > _size.width && _size.width < focusSpineMinWindow;
    final column = plan.typeColumn.isNaN ? width : plan.typeColumn;
    final size =
        focusActiveSize(
          column,
          portraitPhone: portraitPhone,
          twoColumnHeightDp: plan.twoColumn ? _size.height : double.nan,
        ) *
        scale;
    final key = (state.songKey, sheet, width, size);
    if (key == _laidFor) return;
    final before = _laidFor;
    if (_active &&
        before is (String, LyricSheet?, double, double) &&
        before.$1 == state.songKey &&
        before.$2 == sheet) {
      // (the window is being resized: the lines keep their rows until it holds still)
      if (_size != _laidSize) {
        _laidSize = _size;
        _relay?.cancel();
        _relay = Timer(_relayAfter, _wake);
        return;
      }
      if (_relay?.isActive ?? false) return;
    }
    _laidSize = _size;
    _laidFor = key;
    final rows = sheet == null || !sheet.isSynced
        ? const <LyricRow>[]
        : [
            for (final r in sheet.rows)
              if (r.startMs != null && r.text.trim().isNotEmpty) r,
          ];
    final type = _relaidType = InkLyricType(size, fallback: focusInkFontFallback);
    if (rows.isEmpty) {
      // (while they load, the song before keeps its lines leaving; nothing takes their place yet)
      _pendingLyrics = null;
      if (_lyrics?.key == state.songKey) _lyrics = null;
      return;
    }
    _pendingLyrics = FocusTrackLyrics.laidOut(
      key: state.songKey,
      starts: [for (final r in rows) r.startMs! / 1000],
      texts: [for (final r in rows) r.text.trim()],
      columnWidthDp: width,
      activeSizeDp: size,
      measure: FocusTextPainterMeasure(type.current).call,
    );
  }

  void _askGlyphs(FocusTrackLyrics lyrics, FocusLineRange regular, FocusLineRange bold, {InkLyricType? type}) {
    if (_building || lyrics.lineCount == 0) return;
    final light = (_incoming ?? _art)!.reading.palette.dark;
    final key = (identityHashCode(lyrics), light, _dpr);
    if (key != _builderFor) {
      _builder?.dispose();
      _builderFor = key;
      _glyphsFailed = false;
      _builder = InkAtlasBuilder(
        lines: [for (final l in lyrics.layouts) InkAtlasLine(l.rows, l.metric.heightDp)],
        type: type ?? _type!,
        width: lyrics.columnWidthDp,
        devicePixelRatio: _dpr,
        lightType: light,
      );
    }
    _building = true;
    unawaited(_buildGlyphs(lyrics, key, regular, bold));
  }

  Future<void> _buildGlyphs(FocusTrackLyrics lyrics, Object key, FocusLineRange regular, FocusLineRange bold) async {
    InkAtlas? made;
    try {
      made = await _builder!.build(
        regular: (first: regular.first, last: regular.last),
        bold: (first: bold.first, last: bold.last),
      );
    } on Object catch (e) {
      debugPrint('Focus ink: no glyphs ($e)');
      if (key == _builderFor) _glyphsFailed = true;
    }
    _building = false;
    final relaid = mounted && key == _builderFor && identical(lyrics, _relaid);
    if (relaid) {
      _relaid = null;
      _lyrics = lyrics;
      _type = _relaidType;
    }
    if (made == null || !mounted || key != _builderFor) {
      made?.dispose();
      if (mounted) _wake();
      return;
    }
    _setAtlas(made, lyrics, regular);
    _wake();
  }

  void _setAtlas(InkAtlas? atlas, FocusTrackLyrics? lyrics, FocusLineRange regular) {
    final before = _atlas;
    if (before != null && !identical(before, _oldAtlas)) _trash.add(before.dispose);
    _atlas = atlas;
    _atlasLyrics = lyrics;
    _atlasRegular = regular;
  }

  bool get _asked => _drive.asked;

  bool get _active => _handoff.e > 0 || _handoff.active;

  bool get _hasLines =>
      (_pendingLyrics ?? _lyrics)?.key == widget.state?.songKey && (_pendingLyrics ?? _lyrics) != null;

  /// Everything the entry needs is here: it can start with this frame.
  bool get _prepared {
    final song = widget.state?.songKey;
    if (_renderer == null || song == null || _host.plan == null || _size.isEmpty) return false;
    if (_pendingArt == null ? (_art == null || _artSong != song) : _pendingSong != song) return false;
    return true;
  }

  // ---- frames ------------------------------------------------------------------------------------------------------

  void _onClock() {
    // (the playhead ticks while the song plays; the stage has its own clock: only a seek or a scrub wakes it)
    if (!_active) return;
    final shown = widget.clock.shownPositionMs() / 1000;
    if (_scrubbing || (shown - _clock.songSec).abs() > 0.35) _wake();
  }

  static List<double>? _spineOver(List<double>? strip, double give) =>
      strip == null || give <= 0 ? strip : [strip[0], strip[1], strip[2], math.max(strip[3] - give, 0)];

  bool get _scrubbing => widget.signal.scrubMark.value != null;

  /// From a build: what a wake does may tell other widgets.
  void _wakeSoon() => scheduleMicrotask(() {
    if (mounted) _wake();
  });

  void _leaveNow() {
    if (mounted && !_asked) _settleAtRest();
  }

  /// The app opened Focus by itself, on its old field: the ink comes in over it once it stands.
  void _onFocus() {
    if (_asked && !_active && _drive.focus.value >= 0.999) _wake();
  }

  void _onDismiss() {
    if (_active) _wake();
  }

  void _wake() {
    if (!mounted || !_foreground || _muted) return;
    if (!_asked && !_active) {
      _settleAtRest();
      return;
    }
    _pause?.cancel();
    _pause = null;
    _callback ??= SchedulerBinding.instance.scheduleFrameCallback(_onFrame);
  }

  void _sleep() {
    _pause?.cancel();
    _pause = null;
    final callback = _callback;
    if (callback != null) SchedulerBinding.instance.cancelFrameCallbackWithId(callback);
    _callback = null;
    _lastNs = null;
  }

  void _onFrame(Duration stamp) {
    _callback = null;
    if (!mounted || !_foreground || _muted) return;
    final now = stamp.inMicroseconds * 1000;
    final last = _lastNs;
    _lastNs = now;
    final dt = last == null ? 0.0 : ((now - last) / 1e9).clamp(0.0, 0.1);
    final wait = _step(now, dt);
    if (wait == null) {
      if (!_active && !_asked) _settleAtRest();
      if (_callback == null) _lastNs = null;
      return;
    }
    if (_callback != null) return;
    if (wait <= const Duration(milliseconds: 12)) {
      _callback = SchedulerBinding.instance.scheduleFrameCallback(_onFrame);
    } else {
      _governor.skippedTo(now + wait.inMicroseconds * 1000);
      _pause?.cancel();
      _pause = Timer(wait - const Duration(milliseconds: 6), _wake);
    }
  }

  /// Out of Focus: the app's own player stands alone, and nothing of the stage's costs anything.
  void _settleAtRest() {
    if (_everDrew) WindowButtons.over(dark: null);
    _askSeen = false;
    _wantCover();
    if (!_everDrew) return;
    _everDrew = false;
    _renderer?.suspend(wipe: true);
    _background.reset();
    _ix.clear();
    _swap.clear();
    _scroll.reset();
    _change.settle();
    if (_pendingArt != null) _takeArt();
    if (_oldArt != null) _trash.add(_oldArt!.dispose);
    if (_incoming != null && !identical(_incoming, _art)) _trash.add(_incoming!.dispose);
    _oldArt = _incoming = null;
    _lingering = null;
    _turnsFrom = null;
    _shown = null;
    _bars = null;
    _cutK = _cutF = double.nan;
    _roomEase = _roomOver = FocusLineRoom.none;
    _likeT = double.nan;
    _arrival = FocusEntryArrival();
    _poolIn = 0;
    _chrome = 0;
    _lastLines = const [];
    _lift.clear();
    _lineNow = null;
    _lastList = double.nan;
    _relay?.cancel();
    _relaid = null;
    _frame = null;
    _coverNow = Rect.zero;
    _coverTap = Rect.zero;
    _setAtlas(null, null, FocusLineRange.empty);
    if (_oldAtlas != null) _trash.add(_oldAtlas!.dispose);
    _oldAtlas = null;
    _builder?.dispose();
    _builder = null;
    _builderFor = null;
    _emptyTrash();
    _host
      ..rest()
      ..leave();
  }

  /// The stage has been up since it last rested.
  bool _everDrew = false;

  /// The request to open Focus has been seen (the first step of it may start the ink from the resting player).
  bool _askSeen = false;

  /// One frame. Returns how long until the next is due, null when there is nothing left to do.
  Duration? _step(int now, double dt) {
    final host = _host;
    final settledPlan = host.plan;
    final state = widget.state;
    if (settledPlan == null || _size.isEmpty) return null;
    final plan = settledPlan.eased(widget.atEase.value.clamp(0.0, 1.0));
    _wantCover();
    _layLyrics();
    final asked = _asked;
    // The song before keeps its place on the stage until this one's cover is here.
    if (!_active) {
      if (!asked) return null;
      final first = !_askSeen;
      _askSeen = true;
      if (!_prepared) {
        // The app opens Focus by itself, on the old field; the ink comes in once it can. (An art or a program that
        // lands wakes the stage.)
        host.route = FocusInkRoute.app;
        return null;
      }
      // At once from the resting player; once the app's own Focus has opened, not before that stands.
      if (!first && host.route == FocusInkRoute.app && _drive.focus.value < 0.999) return null;
      if (_pendingArt != null) _takeArt();
      host.route = first || host.route == FocusInkRoute.ink ? FocusInkRoute.ink : FocusInkRoute.app;
      _everDrew = true;
    }
    if (_renderer == null) return null;
    final song = state?.songKey;
    final reduced = _reduced;
    final nowSec = now / 1e9;

    // ---- the one progress ----
    final e = _handoff.step(asked ? 1 : 0, dt, reduced: reduced);
    final en = _handoff.entry(reduced: reduced);
    _chrome = plan.twoColumn
        ? en.chrome
        : focusChromeStep(_chrome, dt, e: e, inward: _handoff.inward, reduced: reduced);
    if (host.route == FocusInkRoute.app && e >= 0.999 && _drive.focus.value >= 0.999) {
      host.route = FocusInkRoute.ink;
    }
    if (_host.route == FocusInkRoute.ink) {
      host.pose.value = reduced ? e : en.geo;
      host.chrome.value = math.max(_chrome, reduced ? e : en.geo);
    }
    if (e <= 0 && !asked) return null;
    final moved = _governor.step(now, active: true);
    if (moved) _wake();

    // ---- the covers ----
    var swapped = false;
    final pending = _pendingArt;
    if (pending != null) {
      final newest = _incoming ?? _art;
      if (_art == null || reduced || e < 0.3) {
        _takeArt();
        _clock.newSong();
      } else if (_change.on) {
        _change.begin(reducedMotion: false);
      } else if (newest != null && newest.coverKey == pending.coverKey && newest.hasCover == pending.hasCover) {
        _trash.add(_art!.dispose);
        _art = pending;
        _artSong = _pendingSong;
        _pendingArt = null;
      } else {
        _change
          ..request(widget.direction)
          ..begin(reducedMotion: false);
        _oldArt = _art;
        _incoming = pending;
        _pendingArt = null;
        _trackSeed = _random.nextDouble() * 40;
      }
    }
    final spreadBefore = _change.paletteSpread;
    if (_change.step(dt)) {
      swapped = true;
      final from = _shown?.pool;
      if (from != null) {
        final lingering = _lingering;
        _lingering = lingering == null
            ? from
            : focusInksInPool(lingering, (area: from.area, shares: from.shares, accent: from.accent), spreadBefore);
      }
      _paletteSeed = _random.nextDouble() * 20;
      final was = _art!.reading.palette;
      _turnsFrom =
          _turnsFrom == null &&
              was.dark == _incoming!.reading.palette.dark &&
              listEquals(was.title, _incoming!.reading.palette.title)
          ? null
          : (host.look.value?.title ?? was.title, host.look.value?.dim ?? was.dim);
      _art = _incoming;
      _artSong = _pendingSong;
    }
    if (!_change.on && _incoming != null) {
      if (_oldArt != null && !identical(_oldArt, _art)) _trash.add(_oldArt!.dispose);
      _incoming = _oldArt = null;
    }
    final art = _art;
    if (art == null) return null;

    // ---- the lyrics ----
    _takeLyrics(song, e, reduced);
    if (!_change.lingerOn) _lingering = null;
    if (_change.typeTurn >= 1) _turnsFrom = null;
    final target = art.reading.palette;
    // (without lyrics the cover runs to the window's top right, under the buttons)
    final overCover = plan.solo != null && widget.linePresence.value < 0.5;
    WindowButtons.over(
      dark: e < 0.5 || _host.dismissed.value >= 0.3
          ? null
          : overCover && art.hasCover
          ? art.reading.topLuminance < _darkCoverTop
          : target.dark,
    );
    host.statusIcons.value = !host.statusBar || e < 0.5 || host.dismissed.value >= 0.3
        ? null
        : art.reading.topLuminance >= _lightCoverTop
        ? Brightness.light
        : Brightness.dark;
    final turn = _turnsFrom == null ? 1.0 : _change.typeTurn;
    final title = _turnsFrom == null ? target.title : _mix(_turnsFrom!.$1, target.title, turn);
    final dim = _turnsFrom == null ? target.dim : _mix(_turnsFrom!.$2, target.dim, turn);
    final shown = _shown;
    if (shown == null) {
      _shown = _ShownInks(target);
    } else {
      final k = reduced ? 1.0 : chase(dt, _paletteGlide);
      shown.chase(target, k, _turnsFrom == null ? k : k * _change.lineTurn);
    }

    // ---- where things are ----
    final w = _size.width;
    final h = _size.height;
    // (upright, the column keeps its shape without lyrics: only the cover sinks)
    final upright = !plan.twoColumn && h > w;
    final presence = widget.linePresence.value.clamp(0.0, 1.0);
    final laid = upright ? 1.0 : presence;
    final inset = upright ? focusPortraitInset(presence) * h : 0.0;
    final insetFraction = inset / h;
    final lyrics = _lyrics;
    final geo = focusStageGeometry(
      widthDp: w,
      heightDp: h,
      twoColumn: plan.twoColumn,
      lyricLeftDp: plan.lyricLeft,
      lyricWidthDp: lyrics != null && !lyrics.columnWidthDp.isNaN ? lyrics.columnWidthDp : plan.lyricWidth,
      controlsTopDp: plan.controls.top,
      titleTopDp: plan.title.top,
      lyricsTopDp: plan.lyricsTop,
      lyricsBottomDp: plan.lyricsBottom,
      appCoverRightDp: plan.focusCover.right,
      appCoverBottomDp: plan.focusCover.bottom,
      coverInsetDp: inset,
    );
    final controlsShown = host.controlsShown();
    _about = _aboutPlace(geo, plan, laid);
    if (!listEquals(_aboutAt.value, _about)) _aboutAt.value = _about;

    // ---- clocks ----
    if (!reduced) _fieldTime += dt * _ix.flowK;
    final playing = state?.isWavePlaying ?? false;
    _ix.step(dt, playing: playing);
    final settledIn = e >= 0.999;
    _takeRequests(settledIn, reduced, geo.frame, playing, song, nowSec, controlsShown, e);
    if (!_likeT.isNaN) {
      _likeT += dt;
      if (_likeT > (_likeStill ? focusLikeStillSec : focusLikeSec)) _likeT = double.nan;
    }
    final scrubbing = _scrubbing;
    final songRaw = lyrics?.key == song || lyrics == null
        ? _clock.step(
            dt: dt,
            reportedMs: widget.clock.shownPositionMs(),
            playing: playing,
            nowSec: nowSec,
            lyrics: lyrics,
            scrubbing: scrubbing,
          )
        : _clock.songSec;
    if (!identical(lyrics, _scrollFor)) {
      if (lyrics?.key != _scrollFor?.key) _scroll.reset();
      _scrollFor = lyrics;
    }
    if (scrubbing) _ix.dropSeek();
    if (scrubbing || _clock.jumped) _scroll.hold();
    final songAt = lyrics == null ? songRaw : _clock.motion(lyrics, songRaw, dt, playing: playing, carried: _scroll.on);

    // ---- the lines' room, the cover's place ----
    final returning = plan.twoColumn && e > 0 ? en.lyricReturnProgress : 0.0;
    final column = _listColumn();
    var frame = geo.frame;
    if (returning > 0 && column != null) {
      frame = frame.copyWith(lyricX: frame.lyricX + (column.left - frame.lyricX) * returning);
    }
    final glide = reduced || e <= 0.001 ? 1.0 : focusCutGlide(dt);
    final easeTarget = lyrics == null ? FocusLineRoom.none : focusLineRoom(lyrics, lyrics.metrics, frame, songRaw, 0);
    final overTarget = lyrics == null ? FocusLineRoom.none : focusLineRoom(lyrics, lyrics.metrics, frame, songRaw, 1);
    _roomEase = _roomEase.glide(easeTarget, glide);
    _roomOver = _roomOver.glide(overTarget, glide);
    final room = _roomEase.toward(_roomOver, focusRoomShare(controlsShown));
    final drawFrame = frame.withRoom(room);
    // (the lines come up into the cover's foot while the controls show: the spine beside it ends above them)
    final spine = _spineOver(geo.spine, room.coverGive);
    if (!listEquals(_spine.value, spine)) _spine.value = spine;

    final absent = 1 - laid;
    final inApp = host.route == FocusInkRoute.app;
    final rest = _list(inApp ? plan.appCover ?? plan.focusCover : plan.restCover);
    final solo = plan.solo;
    final floatAt = absent <= 0.001 ? null : (solo?.cover ?? _list(plan.focusCover));
    final full = floatAt != null
        ? lerpRect(geo.coverFull, floatAt, absent)
        : inset > 0 || room.coverGive > 0
        ? focusCoverGiving(geo.coverFull, inset, room.coverGive)
        : geo.coverFull;
    final plain = floatAt != null
        ? focusFloatingLayout(
            geo.layout,
            absent,
            edges: solo == null ? const [1, 1, 1, 1] : focusSoloEdges(solo.side, short: floatAt[3] < h - 0.5),
          )
        : inset > 0
        ? geo.layout.copyWith(
            edges: [
              geo.layout.edges[0],
              0.55 * insetFraction / focusPortraitInsetFraction,
              geo.layout.edges[2],
              geo.layout.edges[3],
            ],
            far: [geo.layout.far[0], 0, geo.layout.far[2], geo.layout.far[3]],
          )
        : geo.layout;
    final cover = focusEntryRect(rest, full, en);
    final melt = reduced ? e : en.melt;
    final barsOff = reduced ? melt : sstep(0, 0.45, melt);
    final barsTarget = art.reading.matte.inset;
    final barsBefore = _bars;
    final bars = _bars = [
      for (var i = 0; i < 4; i++)
        () {
          final from = barsBefore?[i] ?? barsTarget[i];
          final to = from + (barsTarget[i] - from) * glide;
          return (to - barsTarget[i]).abs() < 5e-4 ? barsTarget[i] : to;
        }(),
    ];
    final barsMoving = !listEquals(bars, barsTarget);
    final edge = FocusEdgeShape.of(art.coverKey);
    double fade(FocusInkLayout l) => InkParams.coverFadeBottom * edge.depth * l.bottomFeather;
    final picture = focusMatteRect(cover, bars, barsOff);
    final pictureFull = focusMatteRect(full, bars, 1);
    var layout = plain;
    if (bars.any((b) => b != 0)) {
      final depth = fade(plain) * pictureFull[3] * plain.sideFeather;
      final share = math.min(1.0, focusMatteFeather * math.min(pictureFull[2], pictureFull[3]) / math.max(depth, 1));
      final m = focusMatteEdges(plain.edges, plain.far, bars, barsOff, share);
      layout = plain.copyWith(edges: m.edges, far: m.far);
    }
    final cutsRight = plain.general && plain.edges[2] >= .5 && plain.edges[0] <= .5;
    final cutTarget = absent > 0.5 || !cutsRight
        ? FocusCoverCut.full
        : focusWideCoverCut(
            art.reading.subjects,
            art.reading.cut,
            width: pictureFull[2],
            height: pictureFull[3],
            lyricLeft: plan.twoColumn ? frame.lyricX - pictureFull[0] : double.nan,
            sideFeather: plain.sideFeather,
          );
    final cutGlide = reduced || _cutK.isNaN ? 1.0 : focusCutGlide(dt);
    _cutK = _cutK.isNaN ? cutTarget.k : _cutK + (cutTarget.k - _cutK) * cutGlide;
    _cutF = _cutF.isNaN ? cutTarget.f : _cutF + (cutTarget.f - _cutF) * cutGlide;
    if ((_cutK - cutTarget.k).abs() < 1e-3 && (_cutF - cutTarget.f).abs() < 1e-3) {
      _cutK = cutTarget.k;
      _cutF = cutTarget.f;
    }
    final cutMoving = _cutK != cutTarget.k || _cutF != cutTarget.f;
    final cutOn = melt * (1 - absent);
    final cutBottom = cutTarget.bottom;
    final cut = InkCoverCut(
      right: 1 - (1 - _cutK) * cutOn,
      band: 1 - (1 - _cutF) * cutOn,
      bottom: cutBottom == null || cutBottom.isNaN ? null : fade(layout) * (1 - cutOn) + cutBottom * cutOn,
    );
    _coverNow = _rect(picture);
    // (without lines beside it the art crosses to the solo cover, and its tap target with it)
    _coverTap = solo == null ? plan.focusCover : Rect.lerp(plan.focusCover, _rect(solo.cover), absent)!;

    // ---- the pool comes in with its first texture ----
    final renderer = _renderer!;
    final poolReady = renderer.poolReady;
    _poolIn = !poolReady
        ? 0
        : reduced || e <= 0.001
        ? 1
        : math.min(1, _poolIn + dt / 0.3);
    final fronts = focusEntryFronts(en, cover, w, h, poolIn: _poolIn);

    // ---- the lines ----
    final atlas = _atlas != null && identical(_atlasLyrics, lyrics) ? _atlas : null;
    _swap.step(dt, inReady: atlas != null && lyrics != null && lyrics.key == _swap.inKey);
    if (!_swap.leaving && _oldAtlas != null) {
      _trash.add(_oldAtlas!.dispose);
      _oldAtlas = null;
    }
    final swapIn = lyrics != null && _swap.entering(lyrics.key);
    final enLines = _arrival.step(lyrics, en, dt, ready: atlas != null, plain: reduced || swapIn);
    final travel = frame.winBottom - frame.winTop;
    var own = const <FocusLineState>[];
    if (lyrics != null && lyrics.lineCount > 0) {
      final at = _scroll.step(
        dt,
        lyrics,
        songAt,
        scrubbing: scrubbing,
        jumped: _clock.jumped,
        reduced: reduced,
        held: atlas == null ? null : _atlasRegular,
        above: frame.history + 1,
        below: _linesBelow,
      );
      final live = focusLineStates(
        lyrics,
        lyrics.metrics,
        frame,
        songAt,
        reducedMotion: reduced,
        controlsShown: controlsShown,
        scroll: at,
        calmBefore: _scroll.calmBefore,
        whole: false,
      );
      _linesBelow = math.max(live.isEmpty ? 0 : live.last.rel, 0) + 1;
      final centre = _listCentre();
      final placed = returning > 0 && centre != null
          ? focusReturnLines(live, returning, (rel) => rel == 0 ? centre : double.nan)
          : focusEntryLines(live, enLines, cover, inkFront: fronts[1], dir: frame.dir);
      own = focusSeekLines(placed, _ix.seek);
      if (_ix.reducedFade < 1) own = [for (final l in own) l.copyWith(entryOp: l.entryOp * _ix.reducedFade)];
      if (swapIn) own = _swap.inLines(own, travel);
      own = focusWholeLines(own, lyrics.metrics, drawFrame, controlsShown);
      // (in a single column the page's transport comes up under them on the way out: left in place, it ran into them)
      if (en.outward && !reduced && plan.controlsRise > 0) own = focusRisenLines(own, plan.controlsRise * (1 - en.geo));
      final line = lyrics.lineAt(songAt);
      if (line != _lineNow) {
        _lineNow = line;
        host.onLine?.call();
      }
    }
    var lifting = false;
    final hover = host.hoverLine;
    if (hover != null) _lift.putIfAbsent(hover, () => 0);
    for (final at in [..._lift.keys]) {
      final to = at == hover ? 1.0 : 0.0;
      final k = _lift[at]! + (to - _lift[at]!) * (reduced ? 1 : chase(dt, _hoverGlide));
      final settled = (to - k).abs() < 0.01;
      lifting |= !settled;
      if (settled && to == 0) {
        _lift.remove(at);
      } else {
        _lift[at] = settled ? to : k;
      }
    }
    if (_lift.isNotEmpty) {
      // (away from the pool's colour, not into it)
      own = [
        for (final l in own)
          if (_lift[l.index] case final k? when l.rel != 0)
            l.copyWith(tone: l.tone + (_hoverTone - l.tone) * k)
          else
            l,
      ];
    }
    final listShown = host.listShown.value;
    final listMoving = listShown != _lastList;
    _lastList = listShown;
    final old = _swap.old;
    final sameColumn = old != null && (old.columnWidthDp.isNaN || (old.columnWidthDp - frame.lyricWidth).abs() < 0.5);
    final leaving = old != null && sameColumn && _swap.leaving && _oldAtlas != null
        ? focusWholeLines(
            _swap.outLines(
              focusLineStates(
                old,
                old.metrics,
                frame,
                _swap.oldSec,
                reducedMotion: reduced,
                controlsShown: controlsShown,
                whole: false,
              ),
              travel,
            ),
            old.metrics,
            frame,
            controlsShown,
          )
        : const <FocusLineState>[];
    final lines = focusSwapLines(own, leaving, InkParams.maxLines);
    _lastLines = own;
    _frame = settledIn ? frame : null;
    if (lyrics != null && lyrics.lineCount > 0) {
      final count = lyrics.lineCount;
      final window = _scroll.on || own.isEmpty
          ? focusCarriedWindow(
              math.max(lyrics.lineAt(songAt), 0),
              above: frame.history + 1,
              below: _linesBelow,
              lineCount: count,
            )
          : focusAtlasWindow(own, count);
      final win = FocusLineRange(window.first, math.min(count - 1, window.last + 1));
      final bold = focusBoldWindow(math.max(lyrics.lineAt(songAt), 0), count);
      final light = (_incoming ?? art).reading.palette.dark;
      final holds =
          atlas != null &&
          (identityHashCode(lyrics), light, _dpr) == _builderFor &&
          atlas.holds((first: win.first, last: win.last), (first: bold.first, last: bold.last));
      final relaid = _relaid;
      if (relaid != null) {
        final at = math.max(relaid.lineAt(songAt), 0);
        final last = relaid.lineCount - 1;
        _askGlyphs(
          relaid,
          FocusLineRange(math.max(at - frame.history - 2, 0), math.min(at + _linesBelow + 8, last)),
          FocusLineRange(math.max(at - 1, 0), math.min(at + 3, last)),
          type: _relaidType,
        );
      } else if (!holds && !_glyphsFailed) {
        _askGlyphs(
          lyrics,
          FocusLineRange(math.max(win.first - 2, 0), math.min(win.last + 8, count - 1)),
          FocusLineRange(bold.first, math.min(bold.last + 3, count - 1)),
        );
      }
    }

    // ---- who paints what ----
    final handover = focusHandover(
      e,
      artReady: true,
      hasLyrics: true,
      glyphsFailed: _glyphsFailed && lyrics != null,
      poolReady: poolReady,
      reduced: reduced,
      outward: en.outward,
    );
    final dismissed = focusDismissFade(host.dismissed.value);

    // ---- what is due ----
    final level = _governor.level;
    final pace = focusInkPace(_ix.flowK);
    final stageMoving =
        (e > 1e-5 && e < 0.999) || (insetFraction - _lastInset).abs() > 1e-6 || (absent > 0.001 && absent < 0.999);
    _lastInset = insetFraction;
    final controlsMoving = controlsShown != _lastControls;
    _lastControls = controlsShown;
    final moving =
        stageMoving ||
        _change.on ||
        lifting ||
        _poolIn < 1 ||
        _ix.active ||
        _ix.seek != null ||
        _scroll.on ||
        _ix.reducedFade < 1 ||
        _arrival.running ||
        !_likeT.isNaN ||
        _swap.leaving ||
        swapIn ||
        cutMoving ||
        barsMoving ||
        _roomEase != easeTarget ||
        _roomOver != overTarget ||
        own.any((l) => l.entry > 0 || (l.rel == 0 && l.cur < 0.999) || (l.exitOn && l.soak < 0.5));
    final gap = moving || controlsMoving || listMoving ? 0 : focusDrawGapNs(level, pace, moving: false);
    final period = focusPoolPeriodNs(level, pace);
    final poolDue = now - _lastPool >= period || !poolReady;
    final backgroundDue = _background.due(now);
    final owed = renderer.owesBackground && backgroundDue;
    final due = now - _lastDraw >= gap || owed || swapped || _resized;
    if (due) {
      _lastDraw = now;
      _resized = false;
      if (poolDue) _lastPool = now;
      final (sx, sy) = _poolSeed ??= focusPoolSeed(art.coverKey);
      var a = _change.on ? (_oldArt ?? art) : art;
      var b = _change.on ? (_incoming ?? art) : art;
      // (nothing to dissolve into, or out of, where one of the songs has no picture: the other's fades on its own)
      var coverShown = 1.0;
      if (a.hasCover != b.hasCover) {
        coverShown = a.hasCover ? 1 - sstep(0, 1, _change.m) : sstep(0, 1, _change.m);
        a.hasCover ? b = a : a = b;
      }
      final inks = _shown!;
      final ground = _textGround(plan, geo, target.dim, laid, controlsShown, turn, listShown);
      final impulses = InkImpulses(places: Float32List(24), speeds: Float32List(24), carry: Float32List(24));
      if (!reduced) _ix.fill(impulses.places, impulses.speeds, impulses.carry);
      InkCoverSampling sampling(FocusCoverArt of) {
        final s = focusMatteSampling(of.reading.matte, bars, barsOff);
        return InkCoverSampling(
          map: Rect.fromLTWH(s[0], s[1], s[2], s[3]),
          clip: Rect.fromLTRB(s[4], s[5], s[6], s[7]),
        );
      }

      final inkFrame = InkFrame(
        size: _size,
        devicePixelRatio: _dpr,
        poolPx: inkPoolPx(_size, level.poolPx),
        inks: InkInks(
          area: inks.area,
          shares: inks.cum,
          accent: inks.accent,
          paper: target.paper,
          current: inks.current,
          rest: inks.rest,
          inverse: inks.inverse,
          dark: target.dark,
          solid: inks.solid,
        ),
        fieldTime: reduced ? 14 : _fieldTime,
        spin: _change.spin + (en.on && !reduced ? en.spin : 0),
        flow: _ix.flowK,
        poolSeed: Offset(sx, sy),
        quality: level.quality,
        lingering: _lingering == null
            ? null
            : InkLingering(
                area: _lingering!.area,
                shares: _lingering!.shares,
                accent: _lingering!.accent,
                spread: _change.paletteSpread,
                seed: _paletteSeed,
              ),
        cover: _rect(picture),
        coverOn: a.hasCover,
        coverShown: coverShown,
        layout: InkStageLayout(
          edges: layout.edges,
          far: layout.far,
          pivot: Offset(layout.pivotDp[0], layout.pivotDp[1]),
          direction: layout.dir,
          patternScale: layout.patternScale,
          sideFeather: layout.sideFeather,
          bottomFeather: layout.bottomFeather,
          bleedWobble: layout.bleedWobble,
          bleedReach: layout.bleedReach,
          bleedSwirl: layout.bleedSwirl,
          flowTear: layout.flowTear,
          inkEnd: layout.inkEnd,
        ),
        edge: InkEdgeShape(
          seedX: edge.seedX,
          seedY: edge.seedY,
          undulation: edge.undulation,
          tendrils: edge.tendrils,
          depth: edge.depth,
        ),
        cut: cut,
        samplingA: sampling(a),
        samplingB: sampling(b),
        track: _change.on
            ? InkTrackChange(m: _change.m, swapped: _change.swapped, seed: _trackSeed, wave: _change.waveAmp)
            : null,
        coverCorner: 16 * (1 - (reduced ? e : en.geo)),
        melt: melt,
        lines: [
          for (final l in lines)
            if (l.set == 1 || atlas != null) _inkLine(l, (l.set == 1 ? old! : lyrics!).metrics),
        ],
        window: InkLyricWindow(
          left: drawFrame.lyricX,
          width: drawFrame.lyricWidth,
          top: drawFrame.winTop,
          bottom: drawFrame.winBottom,
          controlsTop: drawFrame.row1,
          edgeFade: drawFrame.edgeFade,
          wholePhrases: drawFrame.wholePhraseEntry,
          topGone: drawFrame.topGone.isNaN ? null : drawFrame.topGone,
        ),
        lyricsAlpha: (!en.outward ? 1 : handover.lyricsOwned * (_host.lyricsReturn ? 1 : sstep(0.5, 1, e))) * (1 - listShown),
        stirs: [
          for (final s in focusEntryStirs(
            lyrics != null && !reduced
                ? focusStirs(own, lyrics.metrics, frame, trackOn: _change.on)
                : const <FocusStir>[],
            en,
            cover,
            trackOn: _change.on,
          ))
            InkStir(centre: Offset(s.cx, s.cy), radii: Size(s.rx, s.ry), amount: s.amp, soak: s.soak, seed: s.seed),
        ],
        impulses: reduced ? null : impulses,
        entry: en.on && e > 1e-5
            ? InkEntry(
                e: e,
                placed: reduced ? 1 : en.geo,
                fray: en.fray,
                soak: en.soak,
                dampFront: fronts[0],
                inkFront: fronts[1],
                outward: en.outward,
                reduced: reduced,
                focusCover: _rect(pictureFull),
              )
            : null,
        text: ground,
        like: _likeT.isNaN ? null : InkLike(at: _likeAt, seconds: _likeT, still: _likeStill),
        statusBar: _host.statusBar && MediaQuery.paddingOf(context).top > 0,
        coverTopLuminance: art.reading.topLuminance,
      );
      final drew = renderer.prepare(
        inkFrame,
        InkTextures(
          cover: _textures(art),
          sinking: _change.on ? _textures(a) : null,
          rising: _change.on ? _textures(b) : null,
          atlas: atlas,
          oldAtlas: _swap.leaving ? _oldAtlas : null,
        ),
        InkSchedule(
          now: nowSec,
          poolPeriod: period / 1e9,
          poolDue: poolDue,
          backgroundDue: backgroundDue,
          coverMoving: stageMoving || _change.on || !_likeT.isNaN || cutMoving || barsMoving,
          drawing: handover.drawing,
        ),
      );
      if (backgroundDue || drew) _background.drew(now, background: backgroundDue);
      // (last frame's textures: nothing prepared refers to them any more)
      if (_trash.isNotEmpty) {
        final gone = [..._trash];
        _trash.clear();
        SchedulerBinding.instance.addPostFrameCallback((_) {
          for (final drop in gone) {
            drop();
          }
        });
      }
    }
    host.stage.value = e;
    host.coverOwned.value = handover.drawing ? handover.coverOwned * (1 - dismissed) : 0;
    host.lyricsOwned.value = handover.lyricsOwned;
    host.linesFailed.value = _glyphsFailed && lyrics != null;
    host.poolActive.value = handover.drawing && renderer.poolReady;
    // (another cover's keys come in over the effects spring's time)
    if (!identical(_keysOf, target)) {
      _keysOf = target;
      _keysTo = focusKeyInks(target);
    }
    final before = _keys;
    final keys = _keys = before == null || reduced || !host.poolActive.value
        ? _keysTo!
        : focusKeysToward(before, _keysTo!, chase(dt, _keysGlide));
    final look = host.look.value;
    final textShown = host.poolActive.value ? focusTextShown(e) : 0.0;
    if (look == null ||
        look.shown != textShown ||
        !listEquals(look.title, title) ||
        !listEquals(look.dim, dim) ||
        !listEquals(look.keys.strong.fill, keys.strong.fill) ||
        !listEquals(look.keys.quiet.fill, keys.quiet.fill)) {
      host.look.value = FocusInkLook(shown: textShown, title: title, dim: dim, keys: keys);
    }

    if (e <= 0 && !asked) return null;
    // (the governor's frames, and anything on the move, take every frame the display has)
    if (gap == 0 || e < 0.999 || !renderer.poolReady) return Duration.zero;
    final next = math.max(math.min(_lastDraw + gap, _lastPool + period) - now, 0);
    return Duration(microseconds: next ~/ 1000);
  }

  // ---- the step's parts --------------------------------------------------------------------------------------------

  void _takeLyrics(String? song, double e, bool reduced) {
    void leave(FocusTrackLyrics? from, String? to) {
      if (e > 1e-3 && !reduced && from != null && from.key != to && _swap.inKey != to) {
        final ready = _atlas != null && identical(_atlasLyrics, from);
        _swap.start(from: from, fromReady: ready, fromSec: _clock.songSec, toKey: to, direction: widget.direction);
        if (_oldAtlas != null) _trash.add(_oldAtlas!.dispose);
        _oldAtlas = ready ? _atlas : null;
        if (ready) {
          _atlas = null;
          _atlasLyrics = null;
          _atlasRegular = FocusLineRange.empty;
        }
      }
      _clock.newSong();
    }

    final next = _pendingLyrics;
    final now = _lyrics;
    if (next != null && next.key == song) {
      if (identical(next, now)) return;
      if (now?.key != next.key) {
        leave(now, next.key);
      } else if (e > 1e-3 && _atlas != null && identical(_atlasLyrics, now)) {
        _relaid = next;
        return;
      }
      _relaid = null;
      _type = _relaidType;
      _lyrics = next;
    } else if (now != null && now.key != song) {
      leave(now, song);
      _lyrics = null;
      _relaid = null;
    }
  }

  void _takeRequests(
    bool settled,
    bool reduced,
    FocusLyricFrame frame,
    bool playing,
    String? song,
    double nowSec,
    double controlsShown,
    double e,
  ) {
    final host = _host;
    final tap = widget.signal.lastTap;
    if (tap != null && tap.uptimeMs != _tapSeen) {
      final first = _tapSeen == null;
      _tapSeen = tap.uptimeMs;
      final fresh = !first || widget.signal.nowMs - tap.uptimeMs < 200;
      if (fresh && settled && !reduced && tap.kind == TransportTapKind.playPause) {
        final at = _toStage(tap.centerRoot);
        if (at != null) _ix.ripple(at.dx, at.dy, playing ? FocusRipple.pause : FocusRipple.play);
      }
    }
    final summon = host.summonRequest;
    host.summonRequest = null;
    if (summon != null && settled && !reduced) _ix.summon(summon.dx, summon.dy, frame);
    final like = host.likeRequest;
    host.likeRequest = null;
    if (like != null && e > 0.5) {
      _likeAt = like;
      _likeT = 0;
      _likeStill = reduced;
      if (!reduced) _ix.ripple(like.dx, like.dy, FocusRipple.play);
    }
    final stir = host.stirRequest;
    host.stirRequest = null;
    if (stir != null && settled && !reduced) _ix.stir(stir.dx, stir.dy);
    final seek = host.seekRequest;
    host.seekRequest = null;
    final lyrics = _lyrics;
    if (seek != null && settled && lyrics != null && lyrics.key == song) {
      final current = lyrics.lineAt(_clock.songSec);
      if (seek.line == current || _lastLines.isEmpty) {
        if (!reduced) _ix.stir(seek.xDp, seek.yDp);
        _scroll.hold();
      } else {
        final settled = focusSeekSettled(lyrics, lyrics.metrics, frame, seek.line, controlsShown: controlsShown);
        _ix.seekLine(
          _lastLines,
          lyrics.metrics,
          frame,
          fromIdx: math.max(current, 0),
          toIdx: seek.line,
          settledY: (i) => settled[i],
          reduced: reduced,
        );
        _scroll.release(seek.startSec);
      }
      _clock.seekTo(seek.startSec, nowSec);
    }
  }

  InkLine _inkLine(FocusLineState l, List<FocusLineMetric> metrics) {
    final m = metrics[l.index];
    return InkLine(
      index: l.index,
      leaving: l.set == 1,
      y: l.y,
      height: m.heightDp,
      width: m.widthDp,
      current: l.cur,
      scale: l.scale,
      tone: l.tone,
      shown: l.shown,
      shownButIn: l.entryOp * l.edge,
      entry: l.entry,
      exit: l.exitOn,
      start: l.start,
      soak: l.soak,
      drift: Offset(l.advX, l.advY),
      moving: l.moving,
    );
  }

  InkCoverTextures _textures(FocusCoverArt art) =>
      InkCoverTextures(full: art.cover, at128: art.cover128, at32: art.cover32, small: art.small, band: art.band);

  List<double>? _aboutPlace(FocusStageGeometry geo, FocusInkPlan plan, double laid) {
    if (!plan.about) return null;
    final title = plan.title;
    if (!plan.twoColumn) {
      return _size.height > _size.width && geo.spine == null
          ? focusPortraitAbout(title.left, title.top, _size.width)
          : null;
    }
    final t = geo.about;
    if (t == null) return null;
    final end = title.top - 8;
    final solo = plan.solo;
    final x = solo == null ? title.left : title.left + (solo.columnX - title.left) * solo.moved(1 - laid);
    if (laid < .5) return [x, end - focusSoloAboutHeight, solo?.columnWidth ?? title.width, end];
    return end - t[1] < 24 ? null : [x, t[1], t[2], end];
  }

  InkTextGround? _textGround(
    FocusInkPlan plan,
    FocusStageGeometry geo,
    Rgb ink,
    double laid,
    double controlsShown,
    double turned,
    double listShown,
  ) {
    final solo = plan.solo;
    final absent = 1 - laid;
    final left = solo == null
        ? plan.title.left
        : plan.title.left + (solo.columnX - plan.title.left) * solo.moved(absent);
    final about = _about;
    final facts = _host.aboutInk.value;
    final spine = _spine.value;
    // The app's list over the ink: the paper comes up under the whole of it, beside the cover by its own block, over the
    // title in the one column.
    final list = listShown <= 0 ? null : _host.listAt;
    final beside = plan.twoColumn;
    final g = focusTextGround(
      left: left,
      top: list == null || beside ? plan.title.top : plan.title.top + (list.top - plan.title.top) * listShown,
      bottom: plan.title.bottom,
      width: lerpDouble(
        math.min(plan.titleInk, plan.title.width),
        plan.lyricWidth,
        list == null || beside ? 0 : listShown,
      )!,
      about: about == null || facts == null ? null : (top: about[3] - facts.height, width: facts.width),
      aboutShown: facts == null ? 0 : _host.aboutShown.value,
      windowWidth: _size.width,
      shown: (solo?.shown(absent) ?? 1) * turned,
      ink: ink,
      aside: list != null && beside
          ? [list.left, list.top, list.right, list.bottom]
          : spine == null
          ? null
          : focusSpineInk(spine, _host.spineInk.value),
      asideShown: list != null && beside
          ? listShown
          : spine == null || _host.spineInk.value <= 0
          ? 0
          : laid * turned * (1 - listShown),
      // (no room for controls: they are elsewhere, their times too)
      times: plan.controls.height <= 0 ? null : (top: plan.controls.top, width: plan.title.width),
      timesShown: controlsShown,
      beside: solo == null ? 0 : absent,
    );
    if (g == null) return null;
    final aside = g.aside;
    return InkTextGround(
      block: Rect.fromLTRB(g.left, g.top, g.right, g.bottom),
      ink: g.ink,
      shown: g.shown,
      thinning: g.thinning,
      aside: aside == null ? null : Rect.fromLTRB(aside[0], aside[1], aside[2], aside[3]),
      asideShown: g.asideShown,
    );
  }

  // ---- the app's own list, for the way back ------------------------------------------------------------------------

  Offset? _toStage(Offset global) {
    final box = context.findRenderObject();
    return box is RenderBox && box.hasSize && box.attached ? box.globalToLocal(global) : null;
  }

  Rect? _listColumn() {
    final r = widget.signal.lyricsAreaRoot;
    final at = r == null ? null : _toStage(r.topLeft);
    return at == null ? null : at & r!.size;
  }

  double? _listCentre() {
    final y = widget.signal.currentLineRootY;
    return y == null ? null : _toStage(Offset(0, y))?.dy;
  }

  double? _settledLineY() {
    final frame = _frame;
    final lyrics = _lyrics;
    if (frame == null || lyrics == null || lyrics.lineCount == 0) return null;
    final at = lyrics.lineAt(_clock.songSec);
    if (at < 0) return null;
    final y = focusSeekSettled(lyrics, lyrics.metrics, frame, at, controlsShown: _host.controlsShown())[at];
    return y == null || !y.isFinite ? null : y + lyrics.metrics[at].heightDp / 2;
  }

  // ---- taps --------------------------------------------------------------------------------------------------------

  FocusLyricTap? _lineAt(Offset at) {
    final frame = _frame;
    final lyrics = _lyrics;
    if (frame == null || lyrics == null || _lastLines.isEmpty) return null;
    return focusLyricTap(_lastLines, lyrics.metrics, frame, at.dx, at.dy, lyrics);
  }

  /// (without lyrics the title and the keys stand together in the one column; where the keys are is where the title
  /// is, less their height)
  bool _keysAt(Offset at, {bool near = false}) {
    final margin = near ? focusControlsTapMargin : 0.0;
    final plan = _host.plan?.eased(widget.atEase.value.clamp(0.0, 1.0));
    if (plan == null) return false;
    final solo = plan.solo;
    final absent = 1 - widget.linePresence.value.clamp(0.0, 1.0);
    if (solo != null && absent > 0.5) {
      final top = plan.title.top - focusSoloAboutHeight - plan.controls.height - 16;
      return Rect.fromLTRB(
        solo.columnX,
        top,
        solo.columnX + solo.columnWidth,
        plan.title.bottom,
      ).inflate(margin).contains(at);
    }
    return plan.controls.inflate(margin).contains(at) || plan.title.contains(at);
  }

  bool _onColumn(Offset at) {
    final frame = _frame;
    if (frame == null || !_hasLines) return false;
    return at.dx >= frame.lyricX - focusLyricMargin &&
        at.dx <= frame.lyricX + frame.lyricWidth + focusLyricMargin &&
        at.dy >= frame.winTop - 24 &&
        at.dy <= frame.winBottom;
  }

  @override
  Widget build(BuildContext context) {
    ref.watch(activeSourceProvider);
    return LayoutBuilder(
      builder: (context, constraints) {
        final size = constraints.biggest;
        if (size != _size) {
          _resizeTo(size);
          WidgetsBinding.instance.addPostFrameCallback((_) => _wake());
        }
        final renderer = _renderer;
        if (renderer == null) return const SizedBox.expand();
        return IgnorePointer(
          child: AnimatedBuilder(
            animation: _host.dismissed,
            builder: (context, child) => Opacity(opacity: 1 - focusDismissFade(_host.dismissed.value), child: child),
            child: Stack(
              fit: StackFit.expand,
              children: [
                RepaintBoundary(
                  child: CustomPaint(painter: FocusInkPainter(renderer), size: Size.infinite),
                ),
                ValueListenableBuilder(
                  valueListenable: _host.statusIcons,
                  builder: (context, over, _) => over == null
                      ? const SizedBox.expand()
                      : AnnotatedRegion<SystemUiOverlayStyle>(
                          key: const ValueKey('np-ink-status-bar'),
                          value: yoinStatusBarStyle(over),
                          child: const SizedBox.expand(),
                        ),
                ),
                FocusInkOverlay(
                  host: _host,
                  state: widget.state,
                  spine: _spine,
                  about: _aboutAt,
                  atEase: widget.atEase,
                  linePresence: widget.linePresence,
                  upright: !(_host.plan?.twoColumn ?? false) && _size.height > _size.width,
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

/// A track change's colour glide (s).
const double _paletteGlide = FocusInkParams.trPal;
const double _keysGlide = 0.05;

/// A line under the mouse: how fast it stands out (s), and its tone there, past the ink's own.
const double _hoverGlide = 0.06;
const double _hoverTone = -0.35;

/// A cover this dark at its top takes light window buttons.
const double _darkCoverTop = 0.18;

/// A cover at least this light at its top takes dark status bar icons (Android's own bound).
const double _lightCoverTop = 0.42;

/// The lines are laid out anew once the window has held its size this long.
const Duration _relayAfter = Duration(milliseconds: 160);
