// The writes Add to playlist makes when its sheet closes (YOI-49). Dart port
// of Android data/playlist/PlaylistEditApplier.kt: one add request per
// playlist (in batches), one remove per playlist taking out every copy, a new
// playlist made then filled, the heart; each playlist succeeds or fails on
// its own, and Undo puts back what went through, newest first.
import '../model/model.dart';

/// The writes behind the applier (the app's playlist writes, a fake in tests).
/// Each throws what the service throws.
abstract interface class PlaylistEditGateway {
  /// Appends [tracks] to [playlistId] in one request (the applier keeps a call to its batch size).
  Future<void> addTracks(MediaId playlistId, List<MediaId> tracks);

  /// Takes every copy of each of [tracks] out of [playlistId].
  Future<void> removeTracks(MediaId playlistId, List<MediaId> tracks);

  Future<Playlist> createPlaylist(String name);

  Future<void> deletePlaylist(MediaId id);

  Future<void> setFavorite(Track track, bool favorite);
}

/// One write the sheet asked for. [name] is what the summary and errors call it.
sealed class PlaylistEdit {
  const PlaylistEdit(this.name);
  final String name;
}

final class PlaylistEditAdd extends PlaylistEdit {
  const PlaylistEditAdd(this.playlistId, super.name);
  final MediaId playlistId;

  @override
  bool operator ==(Object other) => other is PlaylistEditAdd && other.playlistId == playlistId && other.name == name;
  @override
  int get hashCode => Object.hash('add', playlistId, name);
}

final class PlaylistEditRemove extends PlaylistEdit {
  const PlaylistEditRemove(this.playlistId, super.name);
  final MediaId playlistId;

  @override
  bool operator ==(Object other) => other is PlaylistEditRemove && other.playlistId == playlistId && other.name == name;
  @override
  int get hashCode => Object.hash('remove', playlistId, name);
}

final class PlaylistEditCreate extends PlaylistEdit {
  const PlaylistEditCreate(super.name);

  @override
  bool operator ==(Object other) => other is PlaylistEditCreate && other.name == name;
  @override
  int get hashCode => Object.hash('create', name);
}

final class PlaylistEditLike extends PlaylistEdit {
  const PlaylistEditLike(this.favorite, super.name);
  final bool favorite;

  @override
  bool operator ==(Object other) => other is PlaylistEditLike && other.favorite == favorite && other.name == name;
  @override
  int get hashCode => Object.hash('like', favorite, name);
}

/// A write that went through; [createdId] is the playlist a [PlaylistEditCreate] made.
class AppliedEdit {
  const AppliedEdit(this.edit, {this.createdId});
  final PlaylistEdit edit;
  final MediaId? createdId;
}

/// A write that didn't. [createdId]: a [PlaylistEditCreate] whose playlist
/// was made but couldn't be filled (it is kept, and named in the error).
class FailedEdit {
  const FailedEdit(this.edit, this.error, {this.createdId});
  final PlaylistEdit edit;
  final Object error;
  final MediaId? createdId;
}

class PlaylistApplyResult {
  const PlaylistApplyResult(this.applied, this.failed);
  final List<AppliedEdit> applied;
  final List<FailedEdit> failed;
}

/// Runs the sheet's writes for [tracks]: one add request per playlist for up
/// to [batchSize] songs, one remove per playlist with every song, a few
/// playlists at a time ([concurrency]). A new playlist is created, then
/// filled. [undo] puts back what went through.
class PlaylistEditApplier {
  PlaylistEditApplier(this._gateway, {this.batchSize = defaultBatch, this.concurrency = defaultConcurrency});

  /// Android PLAYLIST_ADD_BATCH.
  static const defaultBatch = 100;
  static const defaultConcurrency = 3;

  final PlaylistEditGateway _gateway;
  final int batchSize;
  final int concurrency;

  Future<PlaylistApplyResult> apply(List<PlaylistEdit> edits, List<MediaId> tracks, Track? likeTrack) async {
    final outcomes = List<Object?>.filled(edits.length, null);
    var next = 0;
    Future<void> worker() async {
      while (next < edits.length) {
        final i = next++;
        outcomes[i] = await _applyOne(edits[i], tracks, likeTrack);
      }
    }

    await Future.wait([for (var i = 0; i < concurrency && i < edits.length; i++) worker()]);
    return PlaylistApplyResult(outcomes.whereType<AppliedEdit>().toList(), outcomes.whereType<FailedEdit>().toList());
  }

  /// Reverses [result]'s writes, newest first; returns the ones that couldn't be undone.
  Future<List<PlaylistEdit>> undo(PlaylistApplyResult result, List<MediaId> tracks, Track? likeTrack) async {
    final failed = <PlaylistEdit>[];
    final reversible = [
      ...result.applied,
      for (final f in result.failed)
        if (f.createdId != null) AppliedEdit(f.edit, createdId: f.createdId),
    ];
    for (final done in reversible.reversed) {
      try {
        switch (done.edit) {
          case PlaylistEditAdd(:final playlistId):
            await _gateway.removeTracks(playlistId, tracks);
          case PlaylistEditRemove(:final playlistId):
            await _addInBatches(playlistId, tracks);
          case PlaylistEditCreate():
            if (done.createdId case final id?) await _gateway.deletePlaylist(id);
          case PlaylistEditLike(:final favorite):
            if (likeTrack != null) await _gateway.setFavorite(likeTrack, !favorite);
        }
      } catch (_) {
        failed.add(done.edit);
      }
    }
    return failed;
  }

  Future<Object> _applyOne(PlaylistEdit edit, List<MediaId> tracks, Track? likeTrack) async {
    try {
      switch (edit) {
        case PlaylistEditAdd(:final playlistId):
          await _addInBatches(playlistId, tracks);
        case PlaylistEditRemove(:final playlistId):
          await _gateway.removeTracks(playlistId, tracks);
        case PlaylistEditCreate(:final name):
          final Playlist created;
          try {
            created = await _gateway.createPlaylist(name);
          } catch (error) {
            return FailedEdit(edit, error);
          }
          try {
            await _addInBatches(created.id, tracks);
          } catch (error) {
            return FailedEdit(edit, error, createdId: created.id);
          }
          return AppliedEdit(edit, createdId: created.id);
        case PlaylistEditLike(:final favorite):
          if (likeTrack == null) throw StateError('No song to like');
          await _gateway.setFavorite(likeTrack, favorite);
      }
      return AppliedEdit(edit);
    } catch (error) {
      return FailedEdit(edit, error);
    }
  }

  Future<void> _addInBatches(MediaId playlistId, List<MediaId> tracks) async {
    for (var i = 0; i < tracks.length; i += batchSize) {
      await _gateway.addTracks(playlistId, tracks.sublist(i, i + batchSize > tracks.length ? tracks.length : i + batchSize));
    }
  }
}
