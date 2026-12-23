// The title row's Back beside an open panel, and the bar's volume reaching the player.
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/desktop/desktop_history.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/shell/shell_state.dart';

import '../support/playback_fakes.dart';
import 'desktop_harness.dart';

class _VolumeEngine extends PlaybackFakeQueueEngine implements OutputVolume {
  final volumes = <double>[];
  @override
  Future<void> setOutputVolume(double volume) async => volumes.add(volume);
}

void main() {
  testWidgets('should_leaveThePageAndKeepThePanel_when_theTitleRowsBackIsPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 60);
    final history = DesktopHistory.instance;
    final controls = tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;
    controls.panelOpen = true;
    await desktopFrames(tester, 40);
    expect(history.pageDepth, 1);
    expect(history.canGoForward, isFalse);

    fire(history.back(appNavigatorKey.currentState!));
    await desktopFrames(tester, 60);
    expect(history.pageDepth, 0);
    expect(controls.panelOpen, isTrue);
    expect(history.canGoForward, isTrue);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_gainNoForward_when_thePageKeepsTheBack', (tester) async {
    final app = await pumpDesktopApp(tester);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 60);
    final history = DesktopHistory.instance;
    final keeper = _Keeper();
    final route = ModalRoute.of(tester.element(find.byType(Scaffold).last))!;
    route.registerPopEntry(keeper);
    fire(history.back(appNavigatorKey.currentState!));
    await desktopFrames(tester, 40);
    expect(keeper.asked, 1);
    expect(history.pageDepth, 1);
    expect(history.canGoForward, isFalse);
    route.unregisterPopEntry(keeper);
    await finishDesktopApp(tester, app);
  });

  test('should_turnThePlayer_when_theSliderOrMuteMoves', () {
    final engine = _VolumeEngine();
    final container = ProviderContainer(overrides: [playbackEngineProvider.overrideWithValue(engine)]);
    addTearDown(container.dispose);
    final volume = container.read(desktopVolumeProvider.notifier);
    volume.setLevel(0.4);
    volume.toggleMute();
    volume.toggleMute();
    volume.setLevel(0.4);
    expect(engine.volumes, [0.4, 0, 0.4], reason: 'an unchanged level is not sent again');
  });

  testWidgets('should_playAtFullVolume_when_aMutedWindowLeavesTheDesktopShell', (tester) async {
    final engine = _VolumeEngine();
    final app = await pumpDesktopApp(tester, engine: engine);
    app.container.read(desktopVolumeProvider.notifier).toggleMute();
    expect(engine.volumes, [0]);
    // Under 960 x 600: the touch shell, which has no volume key.
    tester.view.physicalSize = const Size(950, 800) * 2;
    await desktopFrames(tester, 40);
    expect(find.byType(DesktopPlayerBar), findsNothing);
    expect(engine.volumes, [0, 1]);
    tester.view.physicalSize = const Size(1280, 800) * 2;
    await desktopFrames(tester, 40);
    expect(engine.volumes, [0, 1, 0], reason: 'the bar is back and still shows muted');
    await finishDesktopApp(tester, app);
  });
}

class _Keeper extends PopEntry<Object?> {
  int asked = 0;
  final _canPop = ValueNotifier(false);
  @override
  ValueNotifier<bool> get canPopNotifier => _canPop;
  @override
  void onPopInvoked(bool didPop) {}
  @override
  void onPopInvokedWithResult(bool didPop, Object? result) {
    if (!didPop) asked++;
  }
}
