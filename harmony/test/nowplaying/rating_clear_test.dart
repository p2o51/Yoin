import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/sync/adapters/track_rating_sync_adapter.dart';
import 'package:yoin/nowplaying/action_glow.dart';
import 'package:yoin/nowplaying/haptics.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/rating_and_heart.dart';
import 'package:yoin/nowplaying/transport_signal.dart';
import 'package:yoin/platform/haptics/haptics_host.dart';

import '../support/nowplaying_fakes.dart';

class _RecordingHaptics implements HapticsHost {
  final List<YoinHaptic> played = [];

  @override
  void perform(YoinHaptic haptic) => played.add(haptic);

  @override
  bool get supportsPatterns => false;

  @override
  void playPattern(List<HapticPulse> pulses) {}

  @override
  void cancelPattern() {}
}

void main() {
  late _RecordingHaptics haptics;
  late HapticsHost previousHost;

  setUp(() {
    previousHost = YoinHaptics.host;
    haptics = _RecordingHaptics();
    YoinHaptics.host = haptics;
  });

  tearDown(() {
    YoinHaptics.host = previousHost;
  });

  Widget buildColumn({
    required double? rating,
    required ValueChanged<double> onCommit,
    required VoidCallback onClear,
    bool starred = true,
    bool canFavorite = true,
    NowPlayingTransportSignal? signal,
    bool disableAnimations = false,
  }) {
    Widget body = SizedBox(
      width: 56,
      height: 300,
      child: RatingColumn(
        rating: rating,
        songKey: 'song-1',
        starred: starred,
        canFavorite: canFavorite,
        onCommit: onCommit,
        onClear: onClear,
        onToggleFavorite: () {},
      ),
    );
    if (signal != null) {
      body = NowPlayingSignalScope(signal: signal, child: body);
    }
    return MaterialApp(
      home: MediaQuery(
        data: MediaQueryData(disableAnimations: disableAnimations),
        child: Scaffold(body: Center(child: body)),
      ),
    );
  }

  group('RatingClearFaces', () {
    test('should_stayNeutralWhileHeld_andTurnErrorOnlyOverTheButton', () {
      for (final brightness in Brightness.values) {
        final scheme = ColorScheme.fromSeed(seedColor: Colors.teal, brightness: brightness);
        final faces = RatingClearFaces.of(scheme, hasHeart: true, starred: false);
        // Armed (the bar only held): a neutral button, no red yet.
        expect(faces.armed, scheme.surfaceContainerHighest);
        expect(faces.armedIcon, scheme.onSurfaceVariant);
        expect(faces.armed, isNot(scheme.errorContainer));
        // Over it: error.
        expect(faces.over, scheme.error);
        expect(faces.overIcon, scheme.onError);
        // At rest it starts from the heart's own colour.
        expect(faces.heart, scheme.tertiaryContainer);
        expect(RatingClearFaces.of(scheme, hasHeart: true, starred: true).heart, scheme.tertiary);
        expect(RatingClearFaces.of(scheme, hasHeart: false, starred: false).heart.a, 0);
      }
    });
  });

  group('ratingClearHit', () {
    test('should_hitWithinSlopAndMissOutside_when_boundsSet', () {
      expect(ratingClearHit(null, const Offset(50, 50)), isFalse);
      expect(ratingClearHit(Rect.zero, const Offset(0, 0)), isFalse);
      const bounds = Rect.fromLTWH(40, 200, 44, 44);
      expect(ratingClearHit(bounds, const Offset(62, 222)), isTrue);
      // Within 12 dp slop outside the box.
      expect(ratingClearHit(bounds, const Offset(62, 254)), isTrue);
      // Beyond 12 dp slop.
      expect(ratingClearHit(bounds, const Offset(62, 260)), isFalse);
    });
  });

  group('RatingColumn drag-to-clear', () {
    testWidgets('should_notArmOnQuickTapAndCommitScore_when_tapped', (tester) async {
      double? committed;
      var cleared = false;
      await tester.pumpWidget(buildColumn(rating: 7.4, onCommit: (v) => committed = v, onClear: () => cleared = true));

      final slider = find.byType(RatingSlider);
      final rect = tester.getRect(slider);
      await tester.tapAt(rect.center);
      await tester.pump();

      expect(committed, isNotNull);
      expect(cleared, isFalse);
      expect(find.bySemanticsLabel('Release to clear rating'), findsNothing);
    });

    testWidgets('should_armAfterHoldDelay_when_fingerHoldsStill', (tester) async {
      await tester.pumpWidget(buildColumn(rating: 7.4, onCommit: (_) {}, onClear: () {}));
      final rect = tester.getRect(find.byType(RatingSlider));

      final gesture = await tester.startGesture(rect.center);
      await tester.pump(const Duration(milliseconds: 100));
      expect(find.bySemanticsLabel('Release to clear rating'), findsNothing);

      await tester.pump(const Duration(milliseconds: 150));
      expect(find.bySemanticsLabel('Release to clear rating'), findsOneWidget);

      await gesture.up();
      await tester.pumpAndSettle();
      expect(find.bySemanticsLabel('Release to clear rating'), findsNothing);
    });

    testWidgets('should_commitZeroAndNotClear_when_draggedToBarBottom', (tester) async {
      double? committed;
      var cleared = false;
      await tester.pumpWidget(buildColumn(rating: 7.4, onCommit: (v) => committed = v, onClear: () => cleared = true));
      final sliderRect = tester.getRect(find.byType(RatingSlider));

      final gesture = await tester.startGesture(sliderRect.center);
      await tester.pump(const Duration(milliseconds: 250));
      await gesture.moveTo(Offset(sliderRect.center.dx, sliderRect.bottom - 1));
      await tester.pump();
      await gesture.up();
      await tester.pumpAndSettle();

      expect(committed, 0.0);
      expect(cleared, isFalse);
    });

    testWidgets('should_clearRatingWithHapticsAndGlow_when_droppedOnClearSlot', (tester) async {
      final signal = NowPlayingTransportSignal();
      double? committed;
      var cleared = false;
      await tester.pumpWidget(
        buildColumn(
          rating: 7.4,
          onCommit: (v) => committed = v,
          onClear: () => cleared = true,
          signal: signal,
        ),
      );

      final sliderRect = tester.getRect(find.byType(RatingSlider));
      final slotRect = tester.getRect(find.byType(RatingClearSlot));

      final gesture = await tester.startGesture(sliderRect.center);
      await tester.pump(const Duration(milliseconds: 250));
      await gesture.moveTo(slotRect.center);
      await tester.pump();

      expect(haptics.played, contains(YoinHaptic.threshold));

      await gesture.up();
      await tester.pumpAndSettle();

      expect(cleared, isTrue);
      expect(committed, isNull);
      expect(haptics.played, contains(YoinHaptic.confirm));
      expect(signal.pendingGlows.last.kind, ActionGlowKind.ratingClear);
      signal.dispose();
    });

    testWidgets('should_keepScoreAndPlayLightTick_when_fingerLeavesClearSlot', (tester) async {
      double? committed;
      var cleared = false;
      await tester.pumpWidget(buildColumn(rating: 7.4, onCommit: (v) => committed = v, onClear: () => cleared = true));

      final sliderRect = tester.getRect(find.byType(RatingSlider));
      final slotRect = tester.getRect(find.byType(RatingClearSlot));

      final gesture = await tester.startGesture(sliderRect.center);
      await tester.pump(const Duration(milliseconds: 250));
      await gesture.moveTo(slotRect.center);
      await tester.pump();
      expect(haptics.played, contains(YoinHaptic.threshold));

      // Move back up onto the rating bar before lifting.
      await gesture.moveTo(sliderRect.center);
      await tester.pump();
      expect(haptics.played, contains(YoinHaptic.lightTick));

      await gesture.up();
      await tester.pumpAndSettle();

      expect(cleared, isFalse);
      expect(committed, isNotNull);
    });

    testWidgets('should_exposeClearCustomSemanticsActionOnlyWhenRated', (tester) async {
      final handle = tester.ensureSemantics();
      var cleared = false;
      await tester.pumpWidget(buildColumn(rating: null, onCommit: (_) {}, onClear: () => cleared = true));

      final sliderSemantics = find.descendant(of: find.byType(RatingSlider), matching: find.byType(Semantics)).first;
      final unratedNode = tester.getSemantics(sliderSemantics);
      expect(unratedNode.getSemanticsData().customSemanticsActionIds, anyOf(isNull, isEmpty));

      await tester.pumpWidget(buildColumn(rating: 6.5, onCommit: (_) {}, onClear: () => cleared = true));
      final ratedNode = tester.getSemantics(sliderSemantics);
      final actionIds = ratedNode.getSemanticsData().customSemanticsActionIds;
      expect(actionIds, isNotNull);
      expect(actionIds, isNotEmpty);

      final action = CustomSemanticsAction.getAction(actionIds!.first);
      expect(action?.label, 'Clear rating');

      ratedNode.owner!.performAction(ratedNode.id, SemanticsAction.customAction, actionIds.first);
      await tester.pump();
      expect(cleared, isTrue);
      handle.dispose();
    });

    testWidgets('should_keepLowScoreFillInsideTrackWithoutNestedClipPath', (tester) async {
      const size = Size(48, 240);
      final lowPath = ratingVerticalFillPath(size, 0.02);
      // Inside the bottom dome of the 48dp stadium track.
      expect(lowPath.contains(const Offset(24, 238)), isTrue);
      // Outside the stadium track's bottom corner radius (r = 24): must stay empty.
      expect(lowPath.contains(const Offset(2, 238)), isFalse);
      expect(lowPath.contains(const Offset(46, 238)), isFalse);

      await tester.pumpWidget(buildColumn(rating: 0.2, onCommit: (_) {}, onClear: () {}));
      await tester.pumpAndSettle();
      expect(find.descendant(of: find.byType(RatingSlider), matching: find.byType(ClipPath)), findsNothing);
    });
  });

  group('NowPlayingViewModel rating clear and sync semantics', () {
    test('should_clearToNullAndRestoreOnUndo_preservingSyncDistinctionFromZero', () async {
      final tracks = nowPlayingTracks(1);
      final controller = NowPlayingFakeController(playingState(tracks));
      final source = NowPlayingFakeSource();
      final container = ProviderContainer(overrides: nowPlayingOverrides(controller: controller, source: source));
      addTearDown(container.dispose);
      container.listen(nowPlayingViewModelProvider, (_, _) {});

      await container.read(activeSourceProvider.future);
      for (var i = 0; i < 5; i++) {
        await Future<void>.delayed(Duration.zero);
      }

      final vm = container.read(nowPlayingViewModelProvider.notifier);
      vm.commitRating(8.4);
      for (var i = 0; i < 5; i++) {
        await Future<void>.delayed(Duration.zero);
      }
      expect((container.read(nowPlayingViewModelProvider) as NowPlayingContent).rating, 8.4);

      final cleared = await vm.clearRating();
      expect(cleared, isNotNull);
      expect(cleared!.previous, 8.4);
      expect((container.read(nowPlayingViewModelProvider) as NowPlayingContent).rating, isNull);

      // Sync projection distinguishes cleared (null -> bare rating: 0) from an explicit 0.0 score ("zero": true).
      final clearedWire = TrackRatingSyncAdapter.projection('t0', MediaId.providerSubsonic, null);
      final zeroWire = TrackRatingSyncAdapter.projection('t0', MediaId.providerSubsonic, 0.0);
      expect(clearedWire['rating'], 0);
      expect(clearedWire.containsKey(TrackRatingSyncAdapter.zero), isFalse);
      expect(zeroWire['rating'], 0);
      expect(zeroWire[TrackRatingSyncAdapter.zero], isTrue);
      expect(TrackRatingSyncAdapter.ratingFrom(0, clearedWire), isNull);
      expect(TrackRatingSyncAdapter.ratingFrom(0, zeroWire), 0.0);

      // Undo restores the exact score.
      await vm.restoreRating(cleared.trackId, cleared.previous);
      expect((container.read(nowPlayingViewModelProvider) as NowPlayingContent).rating, 8.4);
    });
  });
}
