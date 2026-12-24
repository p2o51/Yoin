/// The background's own clock: the base (ink, paper) and a settled cover are redrawn at most every
/// 33 ms of frame time, on a 60, 90 or 120 Hz panel alike, while the lines take every frame.
class FocusInkBackgroundClock {
  FocusInkBackgroundClock({this.periodNs = focusBackgroundFrameNs});

  final int periodNs;
  int _lastNs = 0;
  bool _owed = false;

  /// A frame left the background behind: the next due frame draws even if nothing else changed.
  bool get owed => _owed;

  /// The background may be redrawn on the frame at [nowNs].
  bool due(int nowNs) => focusBackgroundDue(nowNs, _lastNs, periodNs: periodNs);

  /// A frame was drawn at [nowNs]; [background]: the base and the cover took it too.
  void drew(int nowNs, {required bool background}) {
    if (background) _lastNs = nowNs;
    _owed = !background;
  }

  /// The stage stopped drawing: the next frame it draws takes the background at once.
  void reset() {
    _lastNs = 0;
    _owed = false;
  }
}

/// Time-based, not frame-counted: due once [periodNs] has passed since [lastNs], less a slack so a
/// vsync landing a hair early isn't pushed to the next one. [lastNs] 0: never drawn, due now.
bool focusBackgroundDue(int nowNs, int lastNs, {int periodNs = focusBackgroundFrameNs}) =>
    lastNs == 0 || nowNs - lastNs >= periodNs - focusBackgroundSlackNs;

/// The background's frame: 30 Hz.
const int focusBackgroundFrameNs = 33333333;

/// How early a vsync may land and still take the background's frame.
const int focusBackgroundSlackNs = 4000000;
