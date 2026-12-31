/// The player, as an opened Inbox picture's page uses it (Android
/// ui/inbox/image/ImagePlayer.kt): its songs are one list, started from here
/// and put right while it plays.
library;

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../data/model/model.dart';
import '../../playback/now_playing_state.dart';
import '../../playback/playback_context.dart';
import '../../playback/playback_controller.dart';

/// The song in the player, playing or paused.
typedef ImageNow = ({MediaId id, bool playing});

/// Tells its listeners when [now] is another.
abstract class ImagePlayer extends ChangeNotifier {
  ImageNow? get now;

  /// What the player has was started as this picture's list.
  bool get hasList;

  int get positionMs;

  /// This picture's list, [tracks] of [profileId]'s account (put in use first),
  /// from [start], [positionMs] into it. False: that account didn't come up.
  Future<bool> playList(String profileId, List<Track> tracks, int start, {int positionMs = 0, bool paused = false});

  /// One song to hear whether it is the right one; not the list.
  Future<bool> hear(String profileId, Track track);

  /// [track] in [old]'s place in the list, if that is what the player has.
  void replace(MediaId old, Track track);

  void togglePause();
}

/// The app's player; the list is known by the picture it came from.
class AppImagePlayer extends ImagePlayer {
  AppImagePlayer(this._container, String entryId, {required this.useAccount})
    : _origin = PicturePlaybackContext(entryId) {
    _now = _read();
    _watch = _container.listen(playbackControllerProvider, (_, _) {
      final next = _read();
      final list = _state?.context == _origin;
      if (next == _now && list == _hadList) return;
      _now = next;
      _hadList = list;
      notifyListeners();
    });
  }

  final ProviderContainer _container;
  final PicturePlaybackContext _origin;

  /// Puts an account in use; false: it didn't come up.
  final Future<bool> Function(String profileId) useAccount;

  late final ProviderSubscription<NowPlayingState> _watch;
  ImageNow? _now;
  bool _hadList = false;

  NowPlayingState? get _state => _container.read(playbackControllerProvider);
  PlaybackController get _controller => _container.read(playbackControllerProvider.notifier);

  ImageNow? _read() {
    final state = _state;
    final track = state?.current;
    return state == null || track == null ? null : (id: track.id, playing: state.playWhenReady);
  }

  @override
  ImageNow? get now => _now;

  @override
  bool get hasList => _state?.context == _origin;

  @override
  int get positionMs => _state?.positionAt(DateTime.now().millisecondsSinceEpoch) ?? 0;

  Future<bool> _play(String profileId, List<Track> tracks, int start, PlaybackContext from, int at, bool paused) async {
    if (tracks.isEmpty || !await useAccount(profileId)) return false;
    await _controller.playTracks(tracks, startIndex: start, context: from, startPositionMs: at, startPaused: paused);
    return true;
  }

  @override
  Future<bool> playList(String profileId, List<Track> tracks, int start, {int positionMs = 0, bool paused = false}) =>
      _play(profileId, tracks, start, _origin, positionMs, paused);

  @override
  Future<bool> hear(String profileId, Track track) => _play(profileId, [track], 0, const NoPlaybackContext(), 0, false);

  @override
  void replace(MediaId old, Track track) => _controller.replaceInQueue(_origin, old, track).ignore();

  @override
  void togglePause() => _controller.togglePlayPause().ignore();

  @override
  void dispose() {
    _watch.close();
    super.dispose();
  }
}
