package com.gpo.yoin.di

import android.content.Context
import com.gpo.yoin.AppContainer
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.data.integration.neodb.NeoDBApi
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkResolver
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenProvider
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenStore
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokens
import com.gpo.yoin.data.remote.applemusic.YoinTokenService
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.shareelsewhere.AggregateLinkClient
import com.gpo.yoin.data.shareelsewhere.NetworkShareElsewhereSearcher
import com.gpo.yoin.data.shareelsewhere.OdesliHttpClient
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereSearcher
import com.gpo.yoin.data.shareelsewhere.shareRegionStorefront
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.applemusic.AppleMusicPublicPlaylists
import com.gpo.yoin.data.source.plex.PlexHttpClients
import com.gpo.yoin.data.source.plex.plexIdentity
import com.gpo.yoin.data.tidecode.TideCodeLinks
import com.gpo.yoin.perf.YoinPerfHttp
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * Owns process-wide HTTP clients, JSON serializers, and stateless remote API clients derived from
 * [YoinNetworkCore]. All heavy clients are constructed lazily on first use.
 */
internal class NetworkGraph(
    private val context: Context,
    private val activeSource: () -> MusicSource?,
    private val appleMusicDeveloperTokenStore: () -> AppleMusicDeveloperTokenStore,
    private val chatGpt: () -> ChatGptConnection,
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

    /** Plex's clients, each on the app's transport for its kind of traffic ([PlexHttpClients]). */
    val plexHttpClients: PlexHttpClients by lazy {
        PlexHttpClients(
            identity = plexIdentity(context),
            api = YoinNetworkCore.apiClient,
            media = YoinNetworkCore.mediaClient,
            images = YoinNetworkCore.imageClient,
            plexTv = BuildConfig.PLEX_TV.toHttpUrlOrNull(),
        )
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
            chatGpt = chatGpt,
        )
    }

    val appleMusicDeveloperTokens: AppleMusicDeveloperTokens by lazy {
        AppleMusicDeveloperTokens(appleMusicDeveloperTokenStore())
    }

    /**
     * Yoin's own developer JWT ([YoinTokenService]), one cache for every use: accounts that use the service, Apple
     * Music's public catalogue and ShazamKit (the key behind it has both MusicKit and ShazamKit enabled).
     */
    val yoinDeveloperTokens: AppleMusicDeveloperTokenProvider get() = appleMusicDeveloperTokens.yoin

    // Yoin's developer token only, never a Music User Token: Apple Music's public catalogue, read with no account.
    private val publicAppleMusicCatalog: AppleMusicApiClient by lazy {
        AppleMusicApiClient(
            yoinDeveloperTokens::token,
            { null },
            rejectDeveloperToken = yoinDeveloperTokens::reject,
        )
    }

    // No cookies, no provider interceptors: the link reader and Share elsewhere's public searches share it.
    private val publicLinkTransport: OkHttpClient by lazy { OkHttpClient() }

    val musicLinkLookup: MusicLinkLookup by lazy {
        MusicLinkResolver(
            transport = publicLinkTransport,
            appleMusicCatalog = publicAppleMusicCatalog,
            activeSpotify = activeSource,
        )
    }

    /** Apple Music playlists read whole with no account, for the Inbox. */
    val appleMusicPublicPlaylists: AppleMusicPublicPlaylists by lazy { AppleMusicPublicPlaylists(publicAppleMusicCatalog) }

    /** Share elsewhere's searches (docs/share-elsewhere.md); Apple Music in the device's region. */
    val shareElsewhereSearcher: ShareElsewhereSearcher by lazy {
        NetworkShareElsewhereSearcher(
            transport = publicLinkTransport,
            appleMusic = publicAppleMusicCatalog,
            lookup = musicLinkLookup,
            activeSource = activeSource,
            storefront = ::shareRegionStorefront,
        )
    }

    /** The code a share card prints; [track]: the song as its service has it. */
    fun shareTideCodes(enabled: () -> Boolean, track: suspend (MediaId) -> Track?): com.gpo.yoin.shared.tidecode.SongTideCodes =
        com.gpo.yoin.data.tidecode.shareTideCodes(publicAppleMusicCatalog, ::shareRegionStorefront, enabled, track)

    /** What a read tide code opens. */
    fun tideCodeLinks(enabled: () -> Boolean): TideCodeLinks = TideCodeLinks(publicAppleMusicCatalog, ::shareRegionStorefront, enabled)

    val aggregateLinkClient: AggregateLinkClient by lazy { OdesliHttpClient(publicLinkTransport) }
}
