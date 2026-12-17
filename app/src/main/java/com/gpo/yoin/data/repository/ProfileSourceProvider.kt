package com.gpo.yoin.data.repository

import com.gpo.yoin.data.source.MusicSource

/**
 * Borrows a [MusicSource] scoped to [profileId] without switching `activeProfileId`.
 * Backed by `ProfileManager.withSourceFor` in production.
 */
interface ProfileSourceProvider {
    suspend fun <T> withSourceFor(profileId: String, block: suspend (MusicSource) -> T): T?

    companion object {
        val None: ProfileSourceProvider = object : ProfileSourceProvider {
            override suspend fun <T> withSourceFor(profileId: String, block: suspend (MusicSource) -> T): T? = null
        }
    }
}
