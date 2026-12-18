package com.gpo.yoin.player.sing

import com.gpo.yoin.shared.sing.SingCache
import com.gpo.yoin.shared.sing.SingPlayheads

/*
 * :shared's Sing core (com.gpo.yoin.shared.sing) keys songs by a plain string; the app's requests carry
 * theirs as [SingRequest.key]. These keep the app's calls as they were.
 */

fun SingPlayheads.begin(request: SingRequest) = begin(request.key, request.positionMs, request.playing)

fun SingPlayheads.report(request: SingRequest, positionMs: Long, playing: Boolean): Boolean =
    report(request.key, positionMs, playing)

fun SingPlayheads.at(request: SingRequest): SingPlayheads.Playhead = at(request.key, request.positionMs, request.playing)

fun SingPlayheads.seekGeneration(request: SingRequest): Int = seekGeneration(request.key)

fun SingPlayheads.forget(request: SingRequest) = forget(request.key)

/** A stream's key: the request (profile, provider, song) and the model that made it. */
fun SingCache.Companion.keyFor(request: SingRequest, modelSha256: String): String = keyFor(request.key, modelSha256)
