package com.gpo.yoin.data.source.plex

import android.content.Context
import android.os.Build
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.shared.data.plex.PlexClients
import com.gpo.yoin.shared.data.plex.PlexDirectDns
import com.gpo.yoin.shared.data.plex.PlexIdentity
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * Every client that talks to Plex, each made from the app's client for that kind of traffic. They all read a home
 * server's address out of its name ([PlexDirectDns]) and never follow a redirect, which would carry the token along:
 * OkHttp only drops `Authorization` and cookies on the way to another host.
 *
 * [plexTv]: where to find plex.tv instead, for tests and debug builds against a made-up server.
 */
class PlexHttpClients(
    identity: PlexIdentity,
    api: OkHttpClient,
    media: OkHttpClient,
    images: OkHttpClient,
    plexTv: HttpUrl? = null,
) {
    val clients: PlexClients = PlexClients(
        identity,
        api.forPlex().apply { plexTv?.let { addInterceptor(PlexTvElsewhere(it)) } }.build(),
    )

    /** The player's. A converted song's first bytes wait for the server's encoder. */
    val media: OkHttpClient = media.forPlex()
        .readTimeout(MEDIA_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .addInterceptor(::songsOnly)
        .build()

    /** The picture loader's, without [PlexCoverInterceptor], which needs the accounts. */
    val images: OkHttpClient = images.forPlex().build()

    private fun OkHttpClient.forPlex(): OkHttpClient.Builder = newBuilder()
        .dns(PlexDirectDns(dns))
        .followRedirects(false)
        .followSslRedirects(false)

    /** A proxy's or hotel's page with a good status must not be kept as the song. */
    private fun songsOnly(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val type = response.body.contentType()
        if (response.isSuccessful && (type?.type == "text" || type?.subtype in setOf("json", "xml"))) {
            response.close()
            throw IOException("$type came instead of a song")
        }
        return response
    }

    private companion object {
        const val MEDIA_READ_TIMEOUT_SEC = 30L
    }
}

private class PlexTvElsewhere(private val base: HttpUrl) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != "plex.tv") return chain.proceed(request)
        val url = request.url.newBuilder().scheme(base.scheme).host(base.host).port(base.port).build()
        return chain.proceed(request.newBuilder().url(url).build())
    }
}

/**
 * Who asks, for plex.tv's list of authorized devices. The identifier is made once per install and stays out of
 * backups: a second device that restored it would share this one's sign-in.
 */
internal fun plexIdentity(context: Context): PlexIdentity {
    val file = File(context.noBackupFilesDir, "plex_client_id")
    val id = runCatching { file.readText().trim() }.getOrNull()?.takeIf(String::isNotEmpty)
        ?: UUID.randomUUID().toString().also { made -> runCatching { file.writeText(made) } }
    return PlexIdentity(
        clientIdentifier = id,
        version = BuildConfig.VERSION_NAME,
        platform = "Android",
        platformVersion = Build.VERSION.RELEASE,
        device = Build.MODEL,
        deviceName = Build.MODEL,
    )
}
