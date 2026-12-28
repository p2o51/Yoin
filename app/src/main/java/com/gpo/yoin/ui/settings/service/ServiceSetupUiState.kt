package com.gpo.yoin.ui.settings.service

import com.gpo.yoin.data.source.plex.PlexSignIn
import com.gpo.yoin.ui.common.UiText

data class ServiceSetupUiState(
    val service: SetupService,
    /** Adding a new account vs. managing (edit / reconnect) an existing one. */
    val isManaging: Boolean,
    val existingProfileName: String? = null,
    /** Manage mode: the account's face, matching its Settings card. Null while adding. */
    val account: AccountFace? = null,
    val canAddProfile: Boolean = true,
    val subsonic: SubsonicFormState = SubsonicFormState(),
    val spotify: SpotifySetupState = SpotifySetupState(),
    val plex: PlexSetupState = PlexSetupState(),
)

/** How an account presents itself: the card title, where it lives, its avatar shape. */
data class AccountFace(
    val title: String,
    val detail: String? = null,
    val avatarShape: Int = 0,
    /** The account's picture on its service (Spotify profile photo), when known. */
    val photoUrl: String? = null,
)

data class PlexSetupState(
    val step: PlexSignIn.State = PlexSignIn.State.Idle,
    /** The stored sign-in is over or can't be read. */
    val needsReconnect: Boolean = false,
)

data class SubsonicFormState(
    val initialUrl: String = "",
    val initialUsername: String = "",
    val initialPassword: String = "",
    /** Profile row exists but its encrypted credentials file doesn't (e.g. after a restore). */
    val credentialsMissing: Boolean = false,
    /** False while an edit form is still reading the stored credentials. */
    val loaded: Boolean = true,
    val isBusy: Boolean = false,
    val status: SubsonicStatus = SubsonicStatus.Idle,
    /** What is wrong with the server address, said under that field; cleared as the address is edited. */
    val addressError: UiText? = null,
)

sealed interface SubsonicStatus {
    data object Idle : SubsonicStatus
    data object Testing : SubsonicStatus
    data object Saving : SubsonicStatus

    /** The server answered the test. [server]: what it calls itself ("Navidrome 0.64.2"); null when it doesn't say. */
    data class Reachable(val server: String? = null) : SubsonicStatus
    data class Failed(val message: UiText) : SubsonicStatus
}

data class SpotifySetupState(
    val clientId: String = "",
    val usesBuildFallback: Boolean = false,
    /** Runtime blocker worth one line (Premium / app missing / auth). Null = nothing to say. */
    val accountIssue: UiText? = null,
    val needsReconnect: Boolean = false,
)

sealed interface ServiceSetupEvent {
    data class LaunchSpotifyOAuth(val targetProfileId: String?) : ServiceSetupEvent
    /** Show Plex's sign-in page. */
    data class OpenPlexPage(val url: String) : ServiceSetupEvent

    /** Signed in there: bring this page back in front of it. */
    data object PlexPageDone : ServiceSetupEvent
    data class ShowError(val message: UiText) : ServiceSetupEvent
    data class Done(val activateProfileId: String?) : ServiceSetupEvent
}
