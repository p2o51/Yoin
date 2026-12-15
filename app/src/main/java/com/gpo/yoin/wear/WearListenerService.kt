package com.gpo.yoin.wear

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import com.gpo.yoin.shared.wear.WearCommand
import com.gpo.yoin.shared.wear.WearCommandResult
import com.gpo.yoin.shared.wear.WearError
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLoginError
import com.gpo.yoin.shared.wear.WearLoginGrant
import com.gpo.yoin.shared.wear.WearLoginRequest
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearTracksAnswer
import com.gpo.yoin.shared.wear.WearTracksError
import com.gpo.yoin.shared.wear.WearTracksRequest
import com.gpo.yoin.widget.yoinContainer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Where the watch reaches the phone (docs/wear.md): command requests on [WearPaths.COMMAND], sign-in requests on
 * [WearPaths.LOGIN] (P2), track-list requests on [WearPaths.TRACKS] and the rating / heart / note / play inbox
 * under [WearPaths.INBOX_PREFIX]. Google Play services binds it, starting Yoin's process when it
 * isn't running. The work runs on an app-wide scope, not the service's: Play services may unbind before a
 * command (a start that waits for the song) is done.
 */
class WearListenerService : WearableListenerService() {

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path == WearPaths.LOGIN) return login(request)
        if (path == WearPaths.TRACKS) return tracks(request)
        if (path != WearPaths.COMMAND) return null
        val answer = TaskCompletionSource<ByteArray>()
        val container = applicationContext.yoinContainer
        val handler = WearCommandHandler(applicationContext, container)
        scope.launch {
            val result = runCatching {
                WearJson.decodeFromString(WearCommand.serializer(), request.decodeToString())
            }.fold(
                onSuccess = { command -> handler.handle(command) },
                onFailure = { WearCommandResult(ok = false, error = WearError.UNSUPPORTED) },
            )
            answer.setResult(WearJson.encodeToString(WearCommandResult.serializer(), result).encodeToByteArray())
        }.invokeOnCompletion { failure ->
            if (failure != null) answer.trySetException(failure as? Exception ?: RuntimeException(failure))
        }
        return answer.task
    }

    /**
     * P2: a sign-in for the watch to stream a Subsonic account itself ([WearLoginGrants]). Only Yoin with the same
     * signing key can send or read this path; the answer is never logged.
     */
    private fun login(request: ByteArray): Task<ByteArray> {
        val answer = TaskCompletionSource<ByteArray>()
        val container = applicationContext.yoinContainer
        scope.launch {
            val grant = runCatching {
                WearJson.decodeFromString(WearLoginRequest.serializer(), request.decodeToString())
            }.fold(
                onSuccess = { WearLoginGrants.answer(container, it, System.currentTimeMillis()) },
                onFailure = { WearLoginGrant(ok = false, error = WearLoginError.UNSUPPORTED) },
            )
            answer.setResult(WearJson.encodeToString(WearLoginGrant.serializer(), grant).encodeToByteArray())
        }.invokeOnCompletion { failure ->
            if (failure != null) answer.trySetException(failure as? Exception ?: RuntimeException(failure))
        }
        return answer.task
    }

    /** An album's or playlist's songs for the watch's track list ([WearTrackLists]). */
    private fun tracks(request: ByteArray): Task<ByteArray> {
        val answer = TaskCompletionSource<ByteArray>()
        val container = applicationContext.yoinContainer
        scope.launch {
            val result = runCatching {
                WearJson.decodeFromString(WearTracksRequest.serializer(), request.decodeToString())
            }.fold(
                onSuccess = { WearTrackLists.answer(container, it) },
                onFailure = { WearTracksAnswer(ok = false, error = WearTracksError.UNSUPPORTED) },
            )
            answer.setResult(WearJson.encodeToString(WearTracksAnswer.serializer(), result).encodeToByteArray())
        }.invokeOnCompletion { failure ->
            if (failure != null) answer.trySetException(failure as? Exception ?: RuntimeException(failure))
        }
        return answer.task
    }

    override fun onDataChanged(events: DataEventBuffer) {
        // Frozen before the buffer is released at the end of this call.
        val items = events
            .filter { it.type == DataEvent.TYPE_CHANGED }
            .filter { it.dataItem.uri.path.orEmpty().startsWith(WearPaths.INBOX_PREFIX) }
            .map { it.dataItem.freeze() }
        if (items.isEmpty()) return
        val container = applicationContext.yoinContainer
        scope.launch { items.forEach { WearInbox.handle(applicationContext, container, it) } }
    }

    private companion object {
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error ->
                Log.w("WearListener", "Watch request failed", error)
            },
        )
    }
}
