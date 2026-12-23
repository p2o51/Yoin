package com.gpo.yoin.data.integration.neodb

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Where the browser lands after a NeoDB sign-in, the only part of it other apps can reach. It starts nothing: a
 * redirect that answers the sign-in in progress goes back to the waiting [NeoDBOAuthActivity] (closing the browser
 * tab above it); any other intent, a stray or repeated one included, is dropped and the sign-in keeps waiting.
 */
class NeoDBOAuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val redirect = intent?.data
        if (NeoDBPendingSignIn(this).answeredBy(redirect)) {
            startActivity(
                Intent(this, NeoDBOAuthActivity::class.java)
                    .setData(redirect)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }
}
