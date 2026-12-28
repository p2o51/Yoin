package com.gpo.yoin.data.source.plex

import android.app.Activity
import android.os.Bundle
import com.gpo.yoin.YoinApplication

/**
 * Where the browser lands after Plex's page, the only part of the sign-in other apps can reach. It opens nothing and
 * believes nothing: it only tells a sign-in in progress to come back over the browser tab. The token is plex.tv's to give.
 */
class PlexCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as YoinApplication).container.plexPendingSignIn.pageReturned()
        finish()
    }
}
