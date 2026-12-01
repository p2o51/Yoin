package com.gpo.yoin.data.repository

/**
 * What one profile has done with an album in Yoin ([YoinRepository.getAlbumEngagement]): [plays] of its
 * songs, and whether one of them is [rated].
 */
data class AlbumEngagement(
    val plays: Int,
    val rated: Boolean,
)
