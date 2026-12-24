/// The window caption on 2in1 / free windows (`yoin/window`, ArkTS
/// `YoinWindowHost`): the system title bar is hidden, so every page's own
/// ground runs to the window's top edge and only the system's three buttons
/// float at the top right. The caption's height becomes a top inset like a
/// phone's status bar (headers, the Memories bar and the Home bubble sit under
/// it, clear of the buttons), and that strip is the window's drag handle: drag
/// to move the window, double-tap to maximize or restore.
library;

import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

const _windowChannel = MethodChannel('yoin/window');

@immutable
final class WindowCaption {
  const WindowCaption({
    this.active = false,
    this.height = 0,
    this.buttonsRight = 0,
    this.buttonsWidth = 0,
    this.buttonsTop = 0,
    this.buttonsHeight = 0,
    this.pending = false,
  });

  static const none = WindowCaption();

  /// The title bar is hidden and the app draws under the buttons.
  final bool active;

  /// The caption strip's height (vp): the top inset.
  final double height;

  /// The three buttons: their right margin and width (vp, from the window's right edge).
  final double buttonsRight;
  final double buttonsWidth;

  /// The three buttons' top and height (vp, from the window's top edge); 0 when the host doesn't say.
  final double buttonsTop;
  final double buttonsHeight;

  /// The title bar is still to be hidden (a PC window only just shown): the window has not its form yet.
  final bool pending;

  /// The buttons' centre line from the window's top (vp): the line the desktop shell's title row
  /// centres on. The strip's middle when the host doesn't report the buttons.
  double get buttonsCentre => buttonsHeight > 0 ? buttonsTop + buttonsHeight / 2 : height / 2;

  static WindowCaption fromMap(Object? raw) {
    if (raw is! Map) return none;
    double d(Object? v) => v is num ? v.toDouble() : 0;
    return WindowCaption(
      active: raw['active'] == true,
      height: d(raw['height']),
      buttonsRight: d(raw['buttonsRight']),
      buttonsWidth: d(raw['buttonsWidth']),
      buttonsTop: d(raw['buttonsTop']),
      buttonsHeight: d(raw['buttonsHeight']),
      pending: raw['pending'] == true,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is WindowCaption &&
      other.active == active &&
      other.height == height &&
      other.buttonsRight == buttonsRight &&
      other.buttonsWidth == buttonsWidth &&
      other.buttonsTop == buttonsTop &&
      other.buttonsHeight == buttonsHeight &&
      other.pending == pending;

  @override
  int get hashCode => Object.hash(active, height, buttonsRight, buttonsWidth, buttonsTop, buttonsHeight, pending);
}

/// The colour of the system's three buttons over a page that isn't the theme's: light over a dark one, dark over a
/// light one; null gives them back to the system.
abstract final class WindowButtons {
  static bool? _dark;

  static void over({required bool? dark}) {
    if (dark == _dark) return;
    _dark = dark;
    unawaited(_tell(dark));
  }

  static Future<void> _tell(bool? dark) async {
    try {
      await _windowChannel.invokeMethod<void>('setButtonsOver', {'dark': dark});
    } on MissingPluginException {
      // No such window here.
    } on PlatformException {
      // (they stay as they are)
    }
  }
}

/// The window host behind the caption: reads it, hears it change, and moves /
/// maximizes the window. HarmonyOS: [ChannelWindowCaptionHost]; hosts that
/// keep a system title bar (the Windows stub today): [SystemTitleBarHost].
abstract interface class WindowCaptionHost {
  /// The caption now ([WindowCaption.none] when the system draws a title bar).
  Future<WindowCaption> read();

  /// Delivers every later change to [onChanged]; null stops.
  void listen(ValueChanged<WindowCaption>? onChanged);

  /// Starts a system window move from the current pointer.
  Future<void> startMoving();

  /// Maximize ⇄ restore.
  Future<void> toggleMaximize();
}

/// [WindowCaptionHost] over `yoin/window` (ArkTS `YoinWindowHost`).
final class ChannelWindowCaptionHost implements WindowCaptionHost {
  const ChannelWindowCaptionHost([this._channel = _windowChannel]);

  final MethodChannel _channel;

  @override
  Future<WindowCaption> read() async {
    try {
      return WindowCaption.fromMap(await _channel.invokeMethod<Object?>('caption'));
    } on MissingPluginException {
      // Tests and hosts without the plugin: no caption.
      return WindowCaption.none;
    } on PlatformException {
      return WindowCaption.none;
    }
  }

  @override
  void listen(ValueChanged<WindowCaption>? onChanged) {
    _channel.setMethodCallHandler(
      onChanged == null
          ? null
          : (call) async {
              if (call.method == 'captionChanged') onChanged(WindowCaption.fromMap(call.arguments));
            },
    );
  }

  @override
  Future<void> startMoving() => _invoke('startMoving');

  @override
  Future<void> toggleMaximize() => _invoke('toggleMaximize');

  Future<void> _invoke(String method) async {
    try {
      await _channel.invokeMethod<void>(method);
    } on MissingPluginException {
      // No window host.
    } on PlatformException {
      // The system refused (not a free window): nothing to do.
    }
  }
}

/// A host whose system draws the title bar (and its buttons): no caption,
/// nothing to move. The Windows build until it hides the title bar
/// (docs/windows.md: window_manager's TitleBarStyle.hidden + this interface).
final class SystemTitleBarHost implements WindowCaptionHost {
  const SystemTitleBarHost();

  @override
  Future<WindowCaption> read() async => WindowCaption.none;

  @override
  void listen(ValueChanged<WindowCaption>? onChanged) {}

  @override
  Future<void> startMoving() async {}

  @override
  Future<void> toggleMaximize() async {}
}

/// Wraps the app: pads the top by the caption and lays the drag handle over it.
/// On phones (no caption) it adds neither.
class YoinWindowCaption extends StatefulWidget {
  const YoinWindowCaption({
    super.key,
    this.host = const ChannelWindowCaptionHost(),
    this.initial = WindowCaption.none,
    required this.child,
  });

  /// The platform's window host (main.dart picks it with the platform bundle).
  final WindowCaptionHost host;

  /// The caption as main.dart read it before the first frame, so that frame is laid out for the right window.
  final WindowCaption initial;

  final Widget child;

  @override
  State<YoinWindowCaption> createState() => _YoinWindowCaptionState();
}

class _YoinWindowCaptionState extends State<YoinWindowCaption> {
  late WindowCaption _caption = widget.initial;

  /// The app draws its own title row into the caption (the desktop shell): no drag strip over it.
  final ValueNotifier<bool> _appOwnsStrip = ValueNotifier(false);

  @override
  void initState() {
    super.initState();
    widget.host.listen(_set);
    unawaited(_read());
  }

  Future<void> _read() async => _set(await widget.host.read());

  void _set(WindowCaption caption) {
    if (mounted && caption != _caption) setState(() => _caption = caption);
  }

  @override
  void dispose() {
    widget.host.listen(null);
    // _appOwnsStrip is not disposed: the shell below lets go of it after its own last frame.
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final caption = _caption;
    final scoped = WindowCaptionScope(
      caption: caption,
      host: widget.host,
      appOwnsStrip: _appOwnsStrip,
      child: widget.child,
    );
    final shown = caption.active && caption.height > 0;
    final media = MediaQuery.of(context);
    double top(double v) => v > caption.height ? v : caption.height;
    // One tree whether there is a caption or not: it is read after the first frame, and it goes and comes with full
    // screen. A tree that changed shape there rebuilt the whole app below (Now Playing closed, the bar and the
    // Library panel started over).
    return Stack(
      textDirection: TextDirection.ltr,
      fit: StackFit.passthrough,
      children: [
        MediaQuery(
          data: shown
              ? media.copyWith(
                  padding: media.padding.copyWith(top: top(media.padding.top)),
                  viewPadding: media.viewPadding.copyWith(top: top(media.viewPadding.top)),
                )
              : media,
          child: scoped,
        ),
        // The drag handle: the strip left of the system buttons (unless the app's own title row is there).
        if (shown)
          ValueListenableBuilder<bool>(
            valueListenable: _appOwnsStrip,
            builder: (context, owned, _) => owned
                ? const SizedBox.shrink()
                : Positioned(
                    left: 0,
                    top: 0,
                    right: caption.buttonsRight + caption.buttonsWidth + 8,
                    height: caption.height,
                    child: WindowCaptionDragArea(host: widget.host),
                  ),
          ),
      ],
    );
  }
}

/// The window's drag handle: drag to move the window, double-tap to maximize or restore. The caption
/// strip has one; the desktop shell's title row lays one under its keys.
class WindowCaptionDragArea extends StatelessWidget {
  const WindowCaptionDragArea({super.key, required this.host, this.child});

  final WindowCaptionHost host;
  final Widget? child;

  @override
  Widget build(BuildContext context) => GestureDetector(
    behavior: HitTestBehavior.opaque,
    onPanStart: (_) => unawaited(host.startMoving()),
    onDoubleTap: () => unawaited(host.toggleMaximize()),
    child: child,
  );
}

/// The window's caption as the app sees it (below [YoinWindowCaption]): its strip and buttons, the host
/// that moves the window, and [appOwnsStrip] — set while the app draws its own title row into the strip
/// (the desktop shell), which then carries the drag handle itself.
class WindowCaptionScope extends InheritedWidget {
  const WindowCaptionScope({
    super.key,
    required this.caption,
    required this.host,
    required this.appOwnsStrip,
    required super.child,
  });

  final WindowCaption caption;
  final WindowCaptionHost host;
  final ValueNotifier<bool> appOwnsStrip;

  static WindowCaptionScope? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<WindowCaptionScope>();

  @override
  bool updateShouldNotify(WindowCaptionScope oldWidget) => oldWidget.caption != caption || oldWidget.host != host;
}
