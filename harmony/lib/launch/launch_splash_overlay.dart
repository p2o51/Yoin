import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/scheduler.dart';

import '../platform/window/start_window.dart';
import '../platform/window/window_caption.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/yoin_mark.dart';
import 'launch_splash.dart';
import 'launch_tokens.dart';

/// The launch splash as Flutter draws it, over everything (main.dart): the start window's surface and mark, pixel
/// for pixel, from the first frame. It holds while the window's form settles (a PC window hides its title bar just
/// after it shows, and only then is the desktop shell known) and Home fills, [LaunchTokens.holdLimit] at most, and
/// leaves: the mark flies into Home's header, or, with none to land on, its arms spring open as it all fades.
/// Reduced motion: a plain fade.
class LaunchSplashOverlay extends StatefulWidget {
  const LaunchSplashOverlay({super.key, this.startWindow = const NoStartWindowHost()});

  final StartWindowHost startWindow;

  @override
  State<LaunchSplashOverlay> createState() => _LaunchSplashOverlayState();
}

/// The splash's frame on its way out, of [state] (a [LaunchSplashOverlay]'s); null while it holds.
@visibleForTesting
LaunchPicture? debugLaunchPicture(State state) => (state as _LaunchSplashOverlayState)._picture.value;

enum _Exit { flight, open, fade }

class _LaunchSplashOverlayState extends State<LaunchSplashOverlay> with SingleTickerProviderStateMixin {
  late final Ticker _ticker;
  final ValueNotifier<LaunchPicture?> _picture = ValueNotifier(null);

  bool _reduced = false;
  bool _captionPending = false;
  Size _size = Size.zero;
  double _dpr = 1;

  int _settledFrames = 0;
  Duration? _releasedAt;
  int _changes = -1;
  Duration _quietSince = Duration.zero;
  Duration? _readyAt;
  Duration? _emptySince;

  _Exit? _exit;
  Duration _exitAt = Duration.zero;
  Rect _from = Rect.zero;
  LaunchMarkTarget? _target;
  int _lingered = 0;
  late bool _gone = !LaunchSplash.covers;

  @override
  void initState() {
    super.initState();
    _ticker = createTicker(_tick);
    if (!_gone) _ticker.start();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _reduced = MediaQuery.disableAnimationsOf(context);
    _size = MediaQuery.sizeOf(context);
    _dpr = MediaQuery.devicePixelRatioOf(context);
    _captionPending = WindowCaptionScope.maybeOf(context)?.caption.pending ?? false;
    LaunchSplash.onLayoutChanged();
  }

  @override
  void dispose() {
    _ticker.dispose();
    _picture.dispose();
    // The app's tree went before the splash did (tests): nobody waits for it any more.
    LaunchSplash.skip();
    super.dispose();
  }

  void _tick(Duration now) {
    if (_exit == null) {
      _hold(now);
    } else {
      _leave(now);
    }
  }

  void _hold(Duration now) {
    final late = now >= LaunchTokens.holdLimit;
    // In time for the start window to be gone by the limit.
    final lastCall = now >= LaunchTokens.holdLimit - LaunchTokens.startWindowFade;
    if (_captionPending && !lastCall) {
      _settledFrames = 0;
      return;
    }
    // The window has its form; two frames on, what it shows now is drawn in it.
    _settledFrames++;
    if (_releasedAt == null && (_settledFrames > 2 || lastCall)) {
      _releasedAt = now;
      unawaited(widget.startWindow.release());
    }
    if (LaunchSplash.homeEmpty) _emptySince ??= now;
    final empty = _emptySince;
    if (LaunchSplash.homeReady || (empty != null && now - empty >= LaunchTokens.emptyGrace)) _readyAt ??= now;
    final loadingCovers = PaintingBinding.instance.imageCache.pendingImageCount > 0;
    final ready = _readyAt;
    if (_changes != LaunchSplash.changes ||
        (loadingCovers && ready != null && now - ready < LaunchTokens.coverGrace)) {
      _changes = LaunchSplash.changes;
      _quietSince = now;
    }
    final released = _releasedAt;
    // While the start window may still be fading over ours, ours stands still: moving, it would show double.
    if (released == null || now - released < LaunchTokens.startWindowFade) return;
    if (!late) {
      if (_captionPending || LaunchSplash.undecided) return;
      final built = ready != null && now - _quietSince >= LaunchTokens.quiet;
      if (!built && !LaunchSplash.covered) return;
    }
    _begin(now);
  }

  void _begin(Duration now) {
    _exitAt = now;
    _from = launchMarkBox(_size, _dpr);
    final target = LaunchSplash.covered || _reduced ? null : _targetNow();
    _target = target;
    _exit = _reduced ? _Exit.fade : (target == null ? _Exit.open : _Exit.flight);
    if (target == null) LaunchSplash.skip();
    // From here the app beneath takes the pointer.
    setState(() {});
    _leave(now);
  }

  /// Home's mark in this overlay's coordinates; null when there is none on screen.
  LaunchMarkTarget? _targetNow() {
    final target = LaunchSplash.mark;
    final here = context.findRenderObject();
    if (target == null || here is! RenderBox || !here.hasSize) return null;
    final box = target.box.shift(-here.localToGlobal(Offset.zero));
    if (box.isEmpty || !box.overlaps(Offset.zero & here.size)) return null;
    return LaunchMarkTarget(box: box, arms: target.arms, line: target.line);
  }

  void _leave(Duration now) {
    final t = now - _exitAt;
    switch (_exit!) {
      case _Exit.flight:
        _fly(t);
      case _Exit.open:
        final picture = openPicture(t);
        picture.gone ? _finish() : _picture.value = picture;
      case _Exit.fade:
        final alpha = 1 - _spring(LaunchTokens.plainFade, t);
        alpha <= 0.002
            ? _finish()
            : _picture.value = LaunchPicture(box: _from, surface: alpha, mark: alpha);
    }
  }

  void _fly(Duration elapsed) {
    if (LaunchSplash.covers) _target = _targetNow() ?? _target;
    final target = _target!;
    final t = (elapsed.inMicroseconds / LaunchTokens.flight.inMicroseconds).clamp(0.0, 1.0);
    final color = _smooth(LaunchTokens.recolorFrom, LaunchTokens.recolorTo, t);
    _picture.value = LaunchPicture(
      box: Rect.lerp(_from, target.box, _emphasized.transform(t))!,
      surface: 1 - _smooth(0, LaunchTokens.flightFade, t),
      mark: 1,
      arms: [for (var i = 0; i < 3; i++) Color.lerp(LaunchTokens.brand[i], target.arms[i], color)!],
      line: Color.lerp(LaunchTokens.line, target.line, color)!,
    );
    if (t < 1) return;
    // Home's own mark shows from the next frame, under this one's twin, which goes a few frames later.
    LaunchSplash.land();
    if (_lingered++ >= LaunchTokens.lingerFrames) _finish();
  }

  void _finish() {
    _ticker.stop();
    setState(() => _gone = true);
  }

  @override
  Widget build(BuildContext context) {
    if (_gone) return const SizedBox.shrink();
    return ExcludeSemantics(
      child: IgnorePointer(
        ignoring: _exit != null,
        child: AbsorbPointer(
          child: RepaintBoundary(
            child: CustomPaint(
              size: Size.infinite,
              painter: _LaunchPainter(
                picture: _picture,
                color: LaunchTokens.surface(Theme.of(context).brightness),
                devicePixelRatio: _dpr,
              ),
            ),
          ),
        ),
      ),
    );
  }

  /// The exit with no mark to land on, [t] in.
  LaunchPicture openPicture(Duration t) {
    final open = [
      for (var i = 0; i < 3; i++) _spring(LaunchTokens.open, t - LaunchTokens.openStagger * i),
    ];
    return LaunchPicture(
      box: _from,
      surface: 1 - _spring(LaunchTokens.surfaceFade, t - LaunchTokens.surfaceDelay),
      mark: 1 - _spring(LaunchTokens.markFade, t - LaunchTokens.markDelay),
      pose: [
        for (var i = 0; i < 3; i++)
          YoinArmTransform(
            scale: 1 + LaunchTokens.openScale * open[i],
            rotationDeg: LaunchTokens.openTurn * open[i],
            offsetX: _outward[i].dx * LaunchTokens.openDistance * open[i],
            offsetY: _outward[i].dy * LaunchTokens.openDistance * open[i],
          ),
      ],
    );
  }
}

/// Material 3's emphasized easing as one cubic (Android PathInterpolator(0.2, 0, 0, 1)).
const Cubic _emphasized = Cubic(0.2, 0, 0, 1);

/// Each arm's way out from the hub, arm order: lower left, up, lower right.
final List<Offset> _outward = [
  for (final degrees in const [158.0, -90.0, 22.0])
    Offset(math.cos(degrees * math.pi / 180), math.sin(degrees * math.pi / 180)),
];

double _spring(SpringToken token, Duration t) =>
    t <= Duration.zero ? 0 : SpringSimulation(YoinSprings.of(token), 0, 1, 0).x(t.inMicroseconds / 1e6);

double _smooth(double from, double to, double t) {
  final x = ((t - from) / (to - from)).clamp(0.0, 1.0);
  return x * x * (3 - 2 * x);
}

/// One frame of the splash.
@immutable
final class LaunchPicture {
  const LaunchPicture({
    required this.box,
    required this.surface,
    required this.mark,
    this.arms = LaunchTokens.brand,
    this.line = LaunchTokens.line,
    this.pose = const [YoinArmTransform(), YoinArmTransform(), YoinArmTransform()],
  });

  /// The mark's 1024 box.
  final Rect box;

  /// The surface's and the mark's opacity.
  final double surface;
  final double mark;
  final List<Color> arms;
  final Color line;
  final List<YoinArmTransform> pose;

  bool get gone => surface <= 0.002 && mark <= 0.002;
}

class _LaunchPainter extends CustomPainter {
  _LaunchPainter({required this.picture, required this.color, required this.devicePixelRatio}) : super(repaint: picture);

  /// Null while it holds: the start window's own picture.
  final ValueNotifier<LaunchPicture?> picture;
  final Color color;
  final double devicePixelRatio;

  @override
  void paint(Canvas canvas, Size size) {
    final p = picture.value ?? LaunchPicture(box: launchMarkBox(size, devicePixelRatio), surface: 1, mark: 1);
    final surface = p.surface.clamp(0.0, 1.0);
    final alpha = p.mark.clamp(0.0, 1.0);
    if (surface > 0) canvas.drawRect(Offset.zero & size, Paint()..color = color.withValues(alpha: surface));
    if (alpha <= 0) return;
    // As one picture: the arms cross, and faded one by one they would show through each other.
    if (alpha < 1) {
      canvas.saveLayer(p.box.inflate(p.box.width / 2), Paint()..color = Color.fromRGBO(0, 0, 0, alpha));
    } else {
      canvas.save();
    }
    canvas.translate(p.box.left, p.box.top);
    YoinMarkPainter(transforms: p.pose, colors: p.arms, lineColor: p.line).paint(canvas, p.box.size);
    canvas.restore();
  }

  @override
  bool shouldRepaint(_LaunchPainter old) =>
      old.picture != picture || old.color != color || old.devicePixelRatio != devicePixelRatio;
}
