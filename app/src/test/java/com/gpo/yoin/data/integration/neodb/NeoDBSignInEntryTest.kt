package com.gpo.yoin.data.integration.neodb

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * What another app can do to the NeoDB sign-in: open the browser's callback address, and nothing else. The callback
 * only carries the redirect of the sign-in in progress on to it, once.
 */
@RunWith(RobolectricTestRunner::class)
class NeoDBSignInEntryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pending = NeoDBPendingSignIn(context)
    private val registration = NeoDBPendingSignIn.Registration("https://neodb.example", "id", "secret")

    @After
    fun tearDown() = pending.clear()

    @Test
    fun should_letOnlyYoinStartASignIn_when_manifestIsRead() {
        val packages = context.packageManager
        val signIn = packages.getActivityInfo(ComponentName(context, NeoDBOAuthActivity::class.java), 0)
        assertFalse("NeoDBOAuthActivity must stay unexported", signIn.exported)
        val fromBrowser = Intent(Intent.ACTION_VIEW, redirect("s", "code=c"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addCategory(Intent.CATEGORY_DEFAULT)
        val opened = packages.queryIntentActivities(fromBrowser, 0).map { it.activityInfo }.filter { it.packageName == context.packageName }
        assertEquals(listOf(NeoDBOAuthCallbackActivity::class.java.name), opened.map { it.name })
        assertTrue(opened.single().exported)
    }

    @Test
    fun should_passRedirectOnWithoutExtras_when_itAnswersTheSignInInProgress() {
        pending.start(registration, "s1")
        val redirect = redirect("s1", "code=c")
        val forwarded = open(Intent(Intent.ACTION_VIEW, redirect).putExtra(NeoDBOAuthContract.EXTRA_INSTANCE, "https://evil.example"))
        assertEquals(NeoDBOAuthActivity::class.java.name, forwarded?.component?.className)
        assertEquals(redirect, forwarded?.data)
        assertNull(forwarded?.extras)
        assertEquals(
            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            (forwarded?.flags ?: 0) and (Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    @Test
    fun should_doNothing_when_noSignInIsInProgress() {
        assertNull(open(Intent(Intent.ACTION_VIEW, redirect("s1", "code=c"))))
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("yoin://auth/neodb/callback?code=c"))))
        assertNull(open(Intent().putExtra(NeoDBOAuthContract.EXTRA_INSTANCE, "https://evil.example")))
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("yoin:opaque"))))
    }

    @Test
    fun should_keepWaiting_when_redirectIsNotForThisSignIn() {
        pending.start(registration, "s1")
        assertNull(open(Intent(Intent.ACTION_VIEW, redirect("other", "code=c"))))
        // Nor can another app cancel it with an error.
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("yoin://auth/neodb/callback?error=access_denied"))))
        assertNull(open(Intent(Intent.ACTION_VIEW, Uri.parse("https://neodb.example/neodb/callback?state=s1&code=c"))))
        assertEquals(registration, pending.take(redirect("s1", "code=c")))
    }

    @Test
    fun should_useStateOnce_when_redirectRepeats() {
        pending.start(registration, "s1")
        assertEquals(registration, pending.take(redirect("s1", "code=c")))
        assertNull(pending.take(redirect("s1", "code=c")))
        assertNull(open(Intent(Intent.ACTION_VIEW, redirect("s1", "code=c"))))
    }

    @Test
    fun should_returnFailureOnce_when_instanceDeclines() {
        pending.start(registration, "s1")
        val waiting = waitingInBrowser()
        waiting.newIntent(Intent().setData(redirect("s1", "error=access_denied")))
        val activity = waiting.get()
        assertTrue(activity.isFinishing)
        val result = shadowOf(activity).resultIntent
        assertEquals("NeoDB auth error: access_denied", result.getStringExtra(NeoDBOAuthContract.EXTRA_FAILURE_MESSAGE))
        assertFalse(pending.answeredBy(redirect("s1", "code=c")))
    }

    @Test
    fun should_waitForTheRedirectAndCancelWithoutOne_when_recreatedBehindTheBrowser() {
        pending.start(registration, "s1")
        val waiting = waitingInBrowser()
        // Nothing new is registered or opened, and the sign-in still waits.
        assertNull(shadowOf(waiting.get()).nextStartedActivity)
        assertFalse(waiting.get().isFinishing)
        assertTrue(pending.answeredBy(redirect("s1", "code=c")))
        waiting.resume()
        assertTrue(waiting.get().isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(waiting.get()).resultCode)
        assertFalse(pending.answeredBy(redirect("s1", "code=c")))
    }

    @Test
    fun should_refuseAnythingButHttps_when_instanceIsRead() {
        assertEquals("https://neodb.social", neoDbSignInInstance(" neodb.social/ "))
        assertEquals("https://books.example.org:8443", neoDbSignInInstance("https://books.example.org:8443/users/me"))
        listOf(null, "", "http://neodb.social", "http://192.168.1.4:8000", "ftp://neodb.social", "https://not a host", "://x")
            .forEach { assertNull(it, neoDbSignInInstance(it)) }
        val refused = Robolectric.buildActivity(
            NeoDBOAuthActivity::class.java,
            NeoDBOAuthContract().createIntent(context, "http://neodb.example"),
        ).create().get()
        assertTrue(refused.isFinishing)
        assertNotNull(shadowOf(refused).resultIntent.getStringExtra(NeoDBOAuthContract.EXTRA_FAILURE_MESSAGE))
    }

    private fun redirect(state: String, answer: String): Uri = Uri.parse("yoin://auth/neodb/callback?$answer&state=$state")

    /** What the callback activity starts for [intent]; it always closes itself. */
    private fun open(intent: Intent): Intent? {
        val callback = Robolectric.buildActivity(NeoDBOAuthCallbackActivity::class.java, intent).create().get()
        assertTrue(callback.isFinishing)
        return shadowOf(callback).nextStartedActivity
    }

    /** The sign-in after its process was killed behind the browser. */
    private fun waitingInBrowser() = Robolectric.buildActivity(
        NeoDBOAuthActivity::class.java,
        NeoDBOAuthContract().createIntent(context, registration.instance),
    ).create(Bundle().apply { putBoolean("yoin.neodb.launched", true) }).start()
}
