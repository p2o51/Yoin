import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/platform/window/window_caption.dart';

void main() {
  const channel = MethodChannel('yoin/window');
  late List<String> calls;

  setUp(() => calls = []);
  tearDown(
    () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, null),
  );

  Future<double> pump(WidgetTester tester, Map<String, Object> caption) async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call.method);
      return call.method == 'caption' ? caption : null;
    });
    var top = -1.0;
    await tester.pumpWidget(
      MediaQuery(
        data: const MediaQueryData(size: Size(1000, 700)),
        child: Directionality(
          textDirection: TextDirection.ltr,
          child: YoinWindowCaption(
            child: Builder(
              builder: (context) {
                top = MediaQuery.paddingOf(context).top;
                return const SizedBox.expand();
              },
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    return top;
  }

  testWidgets('should_padTopByCaption_when_titleBarHidden', (tester) async {
    final top = await pump(tester, {'active': true, 'height': 40, 'buttonsRight': 12, 'buttonsWidth': 120});
    expect(top, 40);
  });

  testWidgets('should_leaveLayoutAlone_when_noCaption', (tester) async {
    final top = await pump(tester, {'active': false});
    expect(top, 0);
  });

  testWidgets('should_moveWindow_when_stripDragged', (tester) async {
    await pump(tester, {'active': true, 'height': 40, 'buttonsRight': 12, 'buttonsWidth': 120});
    await tester.dragFrom(const Offset(100, 20), const Offset(80, 30));
    await tester.pump(const Duration(milliseconds: 400));
    expect(calls, contains('startMoving'));
  });

  testWidgets('should_toggleMaximize_when_stripDoubleTapped', (tester) async {
    await pump(tester, {'active': true, 'height': 40, 'buttonsRight': 12, 'buttonsWidth': 120});
    await tester.tapAt(const Offset(100, 20));
    await tester.pump(const Duration(milliseconds: 50));
    await tester.tapAt(const Offset(100, 20));
    await tester.pumpAndSettle();
    expect(calls, contains('toggleMaximize'));
  });

  testWidgets('should_passTapsThrough_when_onTheButtons', (tester) async {
    await pump(tester, {'active': true, 'height': 40, 'buttonsRight': 12, 'buttonsWidth': 120});
    // The strip stops short of the system buttons (right 12 + 120 + 8).
    await tester.dragFrom(const Offset(950, 20), const Offset(-80, 30));
    await tester.pump(const Duration(milliseconds: 400));
    expect(calls, isNot(contains('startMoving')));
  });

  testWidgets('should_keepTheAppAlive_when_theCaptionComesAndGoes', (tester) async {
    final host = _CaptionHost();
    var starts = 0;
    await tester.pumpWidget(
      MediaQuery(
        data: const MediaQueryData(size: Size(1000, 700)),
        child: Directionality(
          textDirection: TextDirection.ltr,
          child: YoinWindowCaption(
            host: host,
            child: _CountsStarts(() => starts++),
          ),
        ),
      ),
    );
    expect(tester.getSize(find.byType(_CountsStarts)), tester.view.physicalSize / tester.view.devicePixelRatio);
    // Read after the first frame, gone in full screen, back when the window is restored.
    for (final caption in [_shown, WindowCaption.none, _shown]) {
      host.onChanged!(caption);
      await tester.pump();
    }
    expect(starts, 1, reason: 'the app below started over');
  });

  test('should_readButtonsCentre_when_hostReportsTheButtons', () {
    final caption = WindowCaption.fromMap({
      'active': true,
      'height': 52,
      'buttonsRight': 0,
      'buttonsWidth': 120,
      'buttonsTop': 10,
      'buttonsHeight': 32,
    });
    expect(caption.buttonsCentre, 26);
    // An older host without the buttons' rows: the strip's middle.
    expect(WindowCaption.fromMap({'active': true, 'height': 40}).buttonsCentre, 20);
  });
}

const _shown = WindowCaption(active: true, height: 40, buttonsRight: 8, buttonsWidth: 120);

class _CaptionHost implements WindowCaptionHost {
  ValueChanged<WindowCaption>? onChanged;

  @override
  Future<WindowCaption> read() async => WindowCaption.none;
  @override
  void listen(ValueChanged<WindowCaption>? onChanged) => this.onChanged = onChanged;
  @override
  Future<void> startMoving() async {}
  @override
  Future<void> toggleMaximize() async {}
}

class _CountsStarts extends StatefulWidget {
  const _CountsStarts(this.onStart);

  final VoidCallback onStart;

  @override
  State<_CountsStarts> createState() => _CountsStartsState();
}

class _CountsStartsState extends State<_CountsStarts> {
  @override
  void initState() {
    super.initState();
    widget.onStart();
  }

  @override
  Widget build(BuildContext context) => const SizedBox.expand();
}
