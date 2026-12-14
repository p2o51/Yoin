/// Reads a Navidrome public share's page (no login) and turns it into an
/// Inbox entry (Android data/inbox/NavidromeShares.kt).
library;

import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import 'inbox_models.dart';
import 'navidrome_share.dart';

sealed class NavidromeShareRead {
  const NavidromeShareRead();
}

final class NavidromeShareOk extends NavidromeShareRead {
  const NavidromeShareOk(this.info);
  final NavidromeShareInfo info;
}

/// The share is gone: deleted, expired, or holding nothing any more.
final class NavidromeShareGone extends NavidromeShareRead {
  const NavidromeShareGone();
}

/// The page isn't a Navidrome share (another site's /share/ page).
final class NavidromeShareNotAShare extends NavidromeShareRead {
  const NavidromeShareNotAShare();
}

/// No answer now (offline, the server down): try again later.
final class NavidromeShareUnreachable extends NavidromeShareRead {
  const NavidromeShareUnreachable();
}

/// One GET of a page: its status and (at most a few MB of) its body. Throws when unreachable.
typedef NavidromePageFetch = Future<({int code, String body})> Function(String url);

/// An unknown share answers 404 and an expired one 410 ("Share not found",
/// "Share not available anymore"); either reads as [NavidromeShareGone], for
/// any link of a share's shape, so a new link that's already dead says the
/// share has expired rather than that it isn't music (device QA 2026-12-12).
class NavidromeShareReader {
  NavidromeShareReader(this._fetch);

  /// Over [client] (no cookies, no credentials: a share is public).
  factory NavidromeShareReader.over(http.Client client, {Duration timeout = const Duration(seconds: 12)}) =>
      NavidromeShareReader((url) async {
        final response = await client.get(Uri.parse(url), headers: const {'Accept': 'text/html'}).timeout(timeout);
        final bytes = response.bodyBytes.length > _maxPageBytes
            ? response.bodyBytes.sublist(0, _maxPageBytes)
            : response.bodyBytes;
        return (code: response.statusCode, body: utf8.decode(bytes, allowMalformed: true));
      });

  final NavidromePageFetch _fetch;
  static const _maxPageBytes = 2 * 1024 * 1024;

  Future<NavidromeShareRead> read(NavidromeShareLink link) async {
    final ({int code, String body}) page;
    try {
      page = await _fetch(link.pageUrl);
    } catch (_) {
      return const NavidromeShareUnreachable();
    }
    // The link has a share's shape: "not found" or "gone" is a share that's gone, whatever the page says.
    if (page.code == 404 || page.code == 410) return const NavidromeShareGone();
    if (page.code >= 500) return const NavidromeShareUnreachable();
    if (page.code < 200 || page.code > 299) return const NavidromeShareNotAShare();
    final info = NavidromeSharePage.decode(page.body, link: link);
    if (info == null) return const NavidromeShareNotAShare();
    return info.tracks.isEmpty ? const NavidromeShareGone() : NavidromeShareOk(info);
  }
}

/// What a share becomes in the Inbox: the entry's draft, its own audio, and (several tracks) its songs.
@immutable
final class NavidromeShareKeep {
  const NavidromeShareKeep({required this.draft, required this.original, this.songs});
  final InboxDraft draft;
  final InboxOriginal Function(String entryId, int now) original;
  final List<InboxPlaylistTrack>? songs;
}

abstract final class NavidromeShares {
  /// [info] read from [link] as an entry: one track is a song; tracks all on
  /// one album are that album; anything else is a playlist named by the
  /// share's description (else its page title), [artistLine] its second line.
  static NavidromeShareKeep keepOf(
    NavidromeShareLink link,
    NavidromeShareInfo info,
    String Function(List<String> artists) artistLine,
  ) {
    final tracks = info.tracks;
    final first = tracks.first;
    final artists = [
      for (final t in tracks)
        if (t.artist.trim().isNotEmpty) t.artist,
    ];
    final kind = tracks.length == 1
        ? InboxKind.song
        : info.oneAlbum
        ? InboxKind.album
        : InboxKind.playlist;
    final cover = info.imageUrl ?? link.coverUrl(first.token);
    final distinct = artists.toSet();
    final draft = switch (kind) {
      InboxKind.song => InboxDraft(
        kind: InboxKind.song,
        title: first.title,
        artist: first.artist,
        album: first.album,
        artworkUrl: link.coverUrl(first.token),
        durationSec: first.durationSec,
        origin: InboxOrigin.shared,
        originService: navidromeService,
        linkUrl: link.pageUrl,
      ),
      InboxKind.album => InboxDraft(
        kind: InboxKind.album,
        title: first.album ?? '',
        artist: distinct.length == 1 ? distinct.single : artistLine(artists),
        artworkUrl: cover,
        origin: InboxOrigin.shared,
        originService: navidromeService,
        linkUrl: link.pageUrl,
      ),
      _ => InboxDraft(
        kind: InboxKind.playlist,
        title: info.description ?? info.title ?? link.shareId,
        artist: artistLine(artists),
        artworkUrl: cover,
        origin: InboxOrigin.shared,
        originService: navidromeService,
        linkUrl: link.pageUrl,
      ),
    };
    return NavidromeShareKeep(
      draft: draft,
      original: (entryId, now) => originalOf(entryId, link, info, now),
      songs: tracks.length > 1
          ? [
              for (final t in tracks)
                InboxPlaylistTrack(
                  title: t.title,
                  artists: [if (t.artist.trim().isNotEmpty) t.artist],
                  album: t.album,
                  durationSec: t.durationSec,
                ),
            ]
          : null,
    );
  }

  static InboxOriginal originalOf(String entryId, NavidromeShareLink link, NavidromeShareInfo info, int now) =>
      InboxOriginal(
        entryId: entryId,
        type: InboxOriginalType.navidromeShare,
        pageUrl: link.pageUrl,
        tracks: [
          for (final t in info.tracks)
            InboxOriginalTrack(
              title: t.title,
              artist: t.artist,
              album: t.album,
              durationSec: t.durationSec,
              source: t.token,
            ),
        ],
        coverUrl: info.imageUrl,
        downloadable: info.downloadable,
        readAt: now,
      );
}
