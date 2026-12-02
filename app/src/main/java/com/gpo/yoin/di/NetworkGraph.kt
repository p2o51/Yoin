package com.gpo.yoin.di

import android.content.Context
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.integration.neodb.NeoDBApi
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkResolver
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenProvider
import com.gpo.yoin.data.remote.applemusic.YoinTokenService
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.perf.YoinPerfHttp
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Owns process-wide HTTP clients, JSON serializers, and stateless remote API clients derived from
 * [YoinNetworkCore]. All heavy clients are constructed lazily on first use.
 */
internal class NetworkGraph(
    private val context: Context,
    private val activeSource: () -> MusicSource?,
) {
    val spotifyHttpClient: OkHttpClient by lazy {
        YoinNetworkCore.newApiBuilder()
            .cache(
                Cache(
                    directory = File(context.cacheDir, "http/spotify"),
                    maxSize = AppContainer.ProviderHttpCacheBytes,
                ),
            )
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .apply { YoinPerfHttp.interceptor()?.let(::addInterceptor) }
            .build()
    }

    val subsonicBaseHttpClient: OkHttpClient by lazy {
        YoinNetworkCore.newApiBuilder()
            .cache(
                Cache(
                    directory = File(context.cacheDir, "http/subsonic"),
                    maxSize = AppContainer.ProviderHttpCacheBytes,
                ),
            )
            .apply { YoinPerfHttp.interceptor()?.let(::addInterceptor) }
            .build()
    }

    val neoDbJson: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    val neoDbHttpClient: OkHttpClient by lazy {
        YoinNetworkCore.newApiBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val neoDbApi: NeoDBApi by lazy {
        NeoDBApi(client = neoDbHttpClient, json = neoDbJson)
    }

    val geminiService: GeminiService by lazy {
        GeminiService(
            client = YoinNetworkCore.newApiBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .build(),
            json = Json {
                ignoreUnknownKeys = true
                isLenient = true
            },
        )
    }

    val musicLinkLookup: MusicLinkLookup by lazy {
        val tokens = AppleMusicDeveloperTokenProvider(YoinTokenService.URL.toHttpUrl())
        MusicLinkResolver(
            transport = OkHttpClient(),
            appleMusicCatalog = AppleMusicApiClient(tokens::token, { null }),
            activeSpotify = activeSource,
        )
    }
}
