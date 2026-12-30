package com.gpo.yoin.data.openin

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService

/**
 * Where a music link goes (docs/open-in-yoin.md): by default it stays on the user's current account (or their
 * sole account when only one is configured). An account on the link's service is a [Hit] (opened directly);
 * any other account is [Found] (its title is searched there for the user to choose). Switching to another
 * account from the prompt's Play menu uses [OpenInRouting.routeToProfile] for that account.
 */
sealed interface OpenInTarget {
    val profileId: String
    val profileName: String
    val provider: String

    /** [profileId] is on the link's service: open the item itself there. */
    data class Hit(
        override val profileId: String,
        override val profileName: String,
        override val provider: String = "",
    ) : OpenInTarget

    /** [profileId] is on another service: search it there. */
    data class Found(
        override val profileId: String,
        override val profileName: String,
        override val provider: String = "",
    ) : OpenInTarget
}

/** What a [OpenInTarget.Hit] does with the item, by [MediaId] on the link's own service. */
sealed interface OpenInHitAction {
    val id: MediaId

    data class OpenTrack(override val id: MediaId) : OpenInHitAction
    data class OpenAlbum(override val id: MediaId) : OpenInHitAction
    data class OpenArtist(override val id: MediaId) : OpenInHitAction
    data class OpenPlaylist(override val id: MediaId) : OpenInHitAction
}

/**
 * What Open in Yoin does with a link ([OpenInRouting.way]): the clipboard card's Open, the share sheet's and the "+"
 * sheet's receipts, an Inbox row's button. Owner 2026-12-08: a playlist's title is never searched.
 */
sealed interface OpenInWay {
    /** A playlist or artist, on an account on its own service ([target]: switched to first when not in use). */
    data class Hit(val target: OpenInTarget.Hit) : OpenInWay

    /** A song or album (or a short link that couldn't be followed): the account in use's, else searched there. */
    data object Routed : OpenInWay

    /** A NetEase / QQ Music playlist or NetEase radio program no account opens: the Inbox's page of its songs. */
    data object SharedPlaylist : OpenInWay

    /** A playlist or artist nothing in Yoin opens: [url] itself, in its service's app or else the browser. */
    data class External(val url: String) : OpenInWay
}

/** What the clipboard card's button does, in the one word it says ([OpenInPrompt.action]). */
enum class OpenInAction {
    /** Opens in Yoin: on an account on the link's service, or as the Inbox's page of songs. */
    Open,

    /** Searches for it on the account in use, which is on another service. */
    Search,

    /** Leaves Yoin: the link in its service's app, or else the browser. */
    Outside,
}

object OpenInRouting {

    /** The Yoin provider token ([MediaId.provider]) of [service], or null for cross-service-only link sources. */
    fun providerOf(service: YoinMusicLinkService): String? = when (service) {
        YoinMusicLinkService.Spotify -> MediaId.PROVIDER_SPOTIFY
        YoinMusicLinkService.AppleMusic -> MediaId.PROVIDER_APPLE_MUSIC
        YoinMusicLinkService.Tidal,
        YoinMusicLinkService.Qobuz,
        YoinMusicLinkService.QQMusic,
        YoinMusicLinkService.NetEaseMusic,
        YoinMusicLinkService.AmazonMusic,
        YoinMusicLinkService.LineMusic,
        YoinMusicLinkService.Deezer -> null
    }

    /**
     * Default target for [link] among [profiles]: the account in use ([activeProfileId]) when present, else
     * the oldest configured profile (or null when no profile is configured). When that profile is on the
     * link's service it is a [OpenInTarget.Hit]; otherwise it is [OpenInTarget.Found] on that profile.
     */
    fun route(link: YoinMusicLink, profiles: List<Profile>, activeProfileId: String?): OpenInTarget? {
        val target = defaultProfile(profiles, activeProfileId) ?: return null
        return routeToProfile(link, target)
    }

    /** Route [link] to one explicit [profile]: direct [OpenInTarget.Hit] on matching service, else [OpenInTarget.Found]. */
    fun routeToProfile(link: YoinMusicLink, profile: Profile): OpenInTarget =
        if (providerOf(link.service) == profile.provider) {
            OpenInTarget.Hit(profile.id, profile.displayName, profile.provider)
        } else {
            OpenInTarget.Found(profile.id, profile.displayName, profile.provider)
        }

    /**
     * Where Open in Yoin takes [link] ([OpenInWay]): the one decision of the clipboard card's Open and the Inbox's
     * (its receipts, its rows). A song or album goes by [route] (its service's account in use, else matched by a
     * search there). A playlist or an artist opens on an account on its own service (the one in use, else the
     * oldest); with none, a playlist Yoin reads whole ([readsSongs]) opens as the Inbox's page of its songs, and
     * anything else outside Yoin, by its link: searching a playlist's or artist's name finds something else.
     */
    fun way(
        link: YoinMusicLink,
        profiles: List<Profile>,
        activeProfileId: String?,
        readsSongs: Boolean,
    ): OpenInWay = when (link.kind) {
        YoinMusicLinkKind.Track, YoinMusicLinkKind.Album, YoinMusicLinkKind.ShortLink -> OpenInWay.Routed
        YoinMusicLinkKind.Playlist, YoinMusicLinkKind.Artist -> {
            val own = accountOn(link.service, profiles, activeProfileId)
            when {
                own != null -> OpenInWay.Hit(OpenInTarget.Hit(own.id, own.displayName, own.provider))
                link.kind == YoinMusicLinkKind.Playlist && readsSongs -> OpenInWay.SharedPlaylist
                else -> OpenInWay.External(link.canonicalUrl)
            }
        }
    }

    /** Whether [profile] can be asked for [link]: any account for a song or album, only its own service's otherwise ([way]). */
    fun takes(link: YoinMusicLink, profile: Profile): Boolean = when (link.kind) {
        YoinMusicLinkKind.Playlist, YoinMusicLinkKind.Artist -> providerOf(link.service) == profile.provider
        YoinMusicLinkKind.Track, YoinMusicLinkKind.Album, YoinMusicLinkKind.ShortLink -> true
    }

    /** The account on [service] that opens its links: [activeProfileId] when it is one, else the oldest added. */
    fun accountOn(service: YoinMusicLinkService, profiles: List<Profile>, activeProfileId: String?): Profile? {
        val provider = providerOf(service) ?: return null
        val on = profiles.filter { it.provider == provider }
        return on.firstOrNull { it.id == activeProfileId } ?: on.minWithOrNull(compareBy<Profile> { it.createdAt }.thenBy { it.id })
    }

    /** The default account among [profiles]: [activeProfileId] when present, else the oldest added. */
    fun defaultProfile(profiles: List<Profile>, activeProfileId: String?): Profile? =
        profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.minWithOrNull(compareBy<Profile> { it.createdAt }.thenBy { it.id })

    /** What opening [link] on its own service does; null for short links or search-only services. */
    fun hitAction(link: YoinMusicLink): OpenInHitAction? {
        val provider = providerOf(link.service) ?: return null
        val id = MediaId(provider, link.id)
        return when (link.kind) {
            YoinMusicLinkKind.Track -> OpenInHitAction.OpenTrack(id)
            YoinMusicLinkKind.Album -> OpenInHitAction.OpenAlbum(id)
            YoinMusicLinkKind.Artist -> OpenInHitAction.OpenArtist(id)
            YoinMusicLinkKind.Playlist -> OpenInHitAction.OpenPlaylist(id)
            YoinMusicLinkKind.ShortLink -> null
        }
    }
}
