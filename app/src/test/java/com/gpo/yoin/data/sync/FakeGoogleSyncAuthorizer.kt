package com.gpo.yoin.data.sync

import android.content.Intent

internal class FakeGoogleSyncAuthorizer(
    private val silent: GoogleAuthResult = DEFAULT_TOKEN,
    private val interactive: GoogleAuthResult = silent,
    private val intentResult: GoogleAuthResult = silent,
    private val availability: GoogleAuthAvailability = GoogleAuthAvailability.Available,
    private val signingCertSha1: String? = null,
) : GoogleSyncAuthorizer {
    val silentEmails: MutableList<String?> = mutableListOf()
    val cleared: MutableList<String> = mutableListOf()

    override fun availability(): GoogleAuthAvailability = availability

    override suspend fun authorizeSilently(accountEmail: String?): GoogleAuthResult {
        silentEmails += accountEmail
        return silent
    }

    override suspend fun authorizeInteractively(accountEmail: String?): GoogleAuthResult = interactive

    override fun resultFromIntent(data: Intent?): GoogleAuthResult = intentResult

    override suspend fun clearToken(accessToken: String) {
        cleared += accessToken
    }

    override suspend fun revoke(accountEmail: String?) = Unit

    override fun signingCertSha1(): String? = signingCertSha1

    companion object {
        val DEFAULT_TOKEN = GoogleAuthResult.Token("token", listOf(GoogleSyncAuthorizer.SCOPE_DRIVE_APPDATA))
    }
}
