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
