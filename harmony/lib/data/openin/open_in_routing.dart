/// Where a music link goes (docs/open-in-yoin.md; Android OpenInRouting): by
/// default it stays on the account in use (or the oldest one when none is).
/// An account on the link's service is a [OpenInHit] (opened directly); any
/// other is [OpenInFound] (its title searched there). HarmonyOS has Apple
/// Music accounts but no Spotify, so a Spotify link is always found.
library;

import '../model/model.dart';
import '../profile/profile.dart';
import 'music_link.dart';

sealed class OpenInTarget {
  const OpenInTarget(this.profileId, this.profileName, this.provider);

  final String profileId;
  final String profileName;
  final String provider;
}

/// [profileId] is on the link's service: open the item itself there.
final class OpenInHit extends OpenInTarget {
  const OpenInHit(super.profileId, super.profileName, super.provider);

  @override
  bool operator ==(Object other) =>
      other is OpenInHit && other.profileId == profileId && other.profileName == profileName && other.provider == provider;

  @override
  int get hashCode => Object.hash('hit', profileId, profileName, provider);
}

/// [profileId] is on another service: search it there.
final class OpenInFound extends OpenInTarget {
  const OpenInFound(super.profileId, super.profileName, super.provider);

  @override
  bool operator ==(Object other) =>
      other is OpenInFound &&
      other.profileId == profileId &&
      other.profileName == profileName &&
      other.provider == provider;

  @override
  int get hashCode => Object.hash('found', profileId, profileName, provider);
}

/// What a hit does with the item, by [id] on the link's own service.
enum OpenInHitKind { track, album, artist, playlist }

final class OpenInHitAction {
  const OpenInHitAction(this.kind, this.id);

  final OpenInHitKind kind;
  final MediaId id;

  @override
  bool operator ==(Object other) => other is OpenInHitAction && other.kind == kind && other.id == id;

  @override
  int get hashCode => Object.hash(kind, id);
}

abstract final class OpenInRouting {
  /// The Yoin provider token of [service], or null for a service Yoin only searches.
  static String? providerOf(MusicLinkService service) => switch (service) {
    MusicLinkService.spotify => MediaId.providerSpotify,
    MusicLinkService.appleMusic => MediaId.providerAppleMusic,
    _ => null,
  };

  /// The default target for [link] among [profiles]: the account in use when present, else the oldest.
  static OpenInTarget? route(MusicLink link, List<Profile> profiles, String? activeProfileId) {
    final target = defaultProfile(profiles, activeProfileId);
    return target == null ? null : routeToProfile(link, target);
  }

  /// [link] on one [profile]: a hit on the link's service, found anywhere else.
  static OpenInTarget routeToProfile(MusicLink link, Profile profile) => providerOf(link.service) == profile.provider
      ? OpenInHit(profile.id, profile.displayName, profile.provider)
      : OpenInFound(profile.id, profile.displayName, profile.provider);

  /// The account in use when present, else the oldest added (then by id).
  static Profile? defaultProfile(List<Profile> profiles, String? activeProfileId) {
    for (final p in profiles) {
      if (p.id == activeProfileId) return p;
    }
    Profile? oldest;
    for (final p in profiles) {
      if (oldest == null ||
          p.createdAt < oldest.createdAt ||
          (p.createdAt == oldest.createdAt && p.id.compareTo(oldest.id) < 0)) {
        oldest = p;
      }
    }
    return oldest;
  }

  /// What opening [link] on its own service does; null for a short link or a search-only service.
  static OpenInHitAction? hitAction(MusicLink link) {
    final provider = providerOf(link.service);
    if (provider == null) return null;
    final id = MediaId(provider, link.id);
    return switch (link.kind) {
      MusicLinkKind.track => OpenInHitAction(OpenInHitKind.track, id),
      MusicLinkKind.album => OpenInHitAction(OpenInHitKind.album, id),
      MusicLinkKind.artist => OpenInHitAction(OpenInHitKind.artist, id),
      MusicLinkKind.playlist => OpenInHitAction(OpenInHitKind.playlist, id),
      MusicLinkKind.shortLink => null,
    };
  }
}
