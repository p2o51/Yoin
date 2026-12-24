package com.gpo.yoin.data.source.spotify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * What another app can do to the Spotify sign-in: open the browser's callback address, and nothing else. The callback
 * only carries the redirect of the sign-in in progress on to it.
 */
@RunWith(RobolectricTestRunner::class)
class SpotifySignInEntryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pending = SpotifyPendingSignIn(context)
    private val request = SpotifyPendingSignIn.Request("verifier", "client", "profile")

    @After
    fun tearDown() = pending.clear()

    @Test
    fun should_letOnlyYoinStartASignIn_when_manifestIsRead() {
        val packages = context.packageManager
        val signIn = packages.getActivityInfo(ComponentName(context, SpotifyOAuthActivity::class.java), 0)
        assertFalse("SpotifyOAuthActivity must stay unexported", signIn.exported)
        val fromBrowser = Intent(Intent.ACTION_VIEW, redirect("s", "code=c"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addCategory(Intent.CATEGORY_DEFAULT)
        val opened = packages.queryIntentActivities(fromBrowser, 0).map { it.activityInfo }.filter { it.packageName == context.packageName }
        assertEquals(listOf(SpotifyOAuthCallbackActivity::class.java.name), opened.map { it.name })
        assertTrue(opened.single().exported)
    }

    @Test
    fun should_passRedirectOnWithoutExtras_when_itAnswersTheSignInInProgress() {
        pending.start(request, "s1")
        val redirect = redirect("s1", "code=c")
        val forwarded = open(Intent(Intent.ACTION_VIEW, redirect).putExtra(SpotifyOAuthContract.EXTRA_TARGET_PROFILE_ID, "evil"))
        assertEquals(SpotifyOAuthActivity::class.java.name, forwarded?.component?.className)
        assertEquals(redirect, forwarded?.data)
        assertNull(forwarded?.extras)
        val clear = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(clear, (forwarded?.flags ?: 0) and clear)
        assertEquals(request, pending.request(redirect))
    }

    @Test
    fun should_doNothing_when_noSignInIsInProgress() {
        assertNull(open(Intent()))
        assertNull(open(Intent().putExtra(SpotifyOAuthContract.EXTRA_TARGET_PROFILE_ID, "evil")))
        assertNull(open(Intent(Intent.ACTION_VIEW, redirect("s1", "code=c"))))
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("yoin:opaque"))))
    }

    @Test
    fun should_keepWaiting_when_redirectIsNotForThisSignIn() {
        pending.start(request, "s1")
        assertNull(open(Intent(Intent.ACTION_VIEW, redirect("other", "code=c"))))
        // Nor can another app cancel it with an error.
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("yoin://auth/spotify/callback?error=access_denied"))))
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("yoin://auth/spotify/app-remote?code=c&state=s1"))))
        assertEquals(request, pending.request(redirect("s1", "code=c")))
    }

    @Test
    fun should_returnFailureOnce_when_theListenerDeclines() {
        pending.start(request, "s1")
        val waiting = waitingInBrowser()
        waiting.newIntent(Intent().setData(redirect("s1", "error=access_denied")))
        val activity = waiting.get()
        assertTrue(activity.isFinishing)
        val result = SpotifyOAuthContract().parseResult(shadowOf(activity).resultCode, shadowOf(activity).resultIntent)
        assertEquals(SpotifyOAuthResult.Failure("Spotify auth error: access_denied", "profile"), result)
        assertFalse(pending.answeredBy(redirect("s1", "code=c")))
    }

    private fun redirect(state: String, answer: String): Uri = Uri.parse("yoin://auth/spotify/callback?$answer&state=$state")

    /** What the callback activity starts for [intent]; it always closes itself. */
    private fun open(intent: Intent): Intent? {
        val callback = Robolectric.buildActivity(SpotifyOAuthCallbackActivity::class.java, intent).create().get()
        assertTrue(callback.isFinishing)
        return shadowOf(callback).nextStartedActivity
    }

    /** The sign-in behind the browser, its page recreated since. */
    private fun waitingInBrowser() = Robolectric.buildActivity(
        SpotifyOAuthActivity::class.java,
        SpotifyOAuthContract().createIntent(context, "profile"),
    ).create(Bundle()).start()
}
