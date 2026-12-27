package com.gpo.yoin.ui.settings.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent

/** Plex's page in a tab over Yoin. False when the device has no browser. */
internal fun Context.openPlexPage(url: String): Boolean =
    runCatching { CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url)) }.isSuccess

/** The tab gives way to the page under it; where Android won't let Yoin come forward, the user closes it. */
internal fun Activity.returnFromPlexPage() {
    runCatching {
        startActivity(
            Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }
}
