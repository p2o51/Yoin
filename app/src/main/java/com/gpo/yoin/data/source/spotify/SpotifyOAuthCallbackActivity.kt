package com.gpo.yoin.data.source.spotify

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Where the browser lands after a Spotify sign-in, the only part of it other apps can reach. It starts nothing: a
 * redirect that answers the sign-in in progress goes back to the waiting [SpotifyOAuthActivity] (closing the browser
 * tab above it); any other intent, a stray or repeated one included, is dropped and the sign-in keeps waiting.
 */
class SpotifyOAuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val redirect = intent?.data
        if (SpotifyPendingSignIn(this).answeredBy(redirect)) {
            startActivity(
                Intent(this, SpotifyOAuthActivity::class.java)
                    .setData(redirect)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }
}
