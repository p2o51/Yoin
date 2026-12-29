package com.gpo.yoin.data.inbox.image

import android.content.Context
import android.net.Uri
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrMerge
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.util.runSuspendCatching
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** A script the text reader has a recognizer for. Each is a Play services module of its own, fetched on its own. */
enum class OcrScript { Chinese, Japanese, Korean }

/** What a read came to: the [text], and the scripts whose recognizers weren't on the device yet ([missing]). */
data class InboxTextRead(val text: OcrText, val missing: Set<OcrScript> = emptySet()) {
    val partial: Boolean get() = missing.isNotEmpty()
}

/** No recognizer is on the device yet: Play services is still fetching them. Waiting, not a failure. */
class TextModelsMissing : Exception("The text recognizers are still downloading")

/**
 * Reads the text in a picture, on the device, with whichever recognizers are here now ([read]; [TextModelsMissing]
 * when none is). On a fresh install they are optional Play services modules fetched on first use, one after another:
 * [ready] says which are here, [fetch] asks for the rest.
 */
interface InboxTextReader {
    suspend fun read(file: File): InboxTextRead

    suspend fun ready(): Set<OcrScript> = OcrScript.entries.toSet()

    suspend fun fetch() = Unit
}

/**
 * Reads with each recognizer in [ready] ([recognize]: its lines; null when it turns out its model isn't here after
 * all) and merges what came ([OcrMerge]). Throws [TextModelsMissing] when none could read.
 */
internal suspend fun readWithReady(ready: Set<OcrScript>, recognize: suspend (OcrScript) -> List<OcrLine>?): InboxTextRead {
    val read = LinkedHashMap<OcrScript, List<OcrLine>>()
    for (script in OcrScript.entries) {
        if (script in ready) recognize(script)?.let { read[script] = it }
    }
    if (read.isEmpty()) throw TextModelsMissing()
    val lines = OcrMerge.merge(
        chinese = read[OcrScript.Chinese].orEmpty(),
        japanese = read[OcrScript.Japanese].orEmpty(),
        korean = read[OcrScript.Korean].orEmpty(),
    )
    return InboxTextRead(OcrText(lines), missing = OcrScript.entries.toSet() - read.keys)
}

/**
 * ML Kit text recognition v2 through Play services (the models are Play services', listed in the manifest's
 * `com.google.mlkit.vision.DEPENDENCIES` for the Play Store to fetch with the app; an install from elsewhere fetches
 * them on first use). The Chinese, Japanese and Korean recognizers each read the whole picture and are merged
 * ([OcrMerge]); one still downloading is left out, not the whole read. Nothing leaves the device. Runs off the main
 * thread; the recognizers are made once.
 */
class MlKitInboxTextReader(private val context: Context) : InboxTextReader {
    private val chinese: TextRecognizer by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    private val japanese: TextRecognizer by lazy { TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()) }
    private val korean: TextRecognizer by lazy { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }
    private val modules by lazy { ModuleInstall.getClient(context) }

    private fun recognizer(script: OcrScript): TextRecognizer = when (script) {
        OcrScript.Chinese -> chinese
        OcrScript.Japanese -> japanese
        OcrScript.Korean -> korean
    }

    override suspend fun read(file: File): InboxTextRead = withContext(Dispatchers.Default) {
        val image = InputImage.fromFilePath(context, Uri.fromFile(file))
        readWithReady(ready()) { script ->
            try {
                linesOf(recognizer(script).process(image).await())
            } catch (e: MlKitException) {
                // "Waiting for the text optional module to be downloaded": that one isn't here yet.
                if (e.errorCode == MlKitException.UNAVAILABLE) null else throw e
            }
        }
    }

    /** Asks Play services per recognizer; when it can't say (an old Play services), the recognizer is tried. */
    override suspend fun ready(): Set<OcrScript> = OcrScript.entries.filterTo(LinkedHashSet()) { script ->
        runSuspendCatching { modules.areModulesAvailable(recognizer(script)).await().areModulesAvailable() }.getOrDefault(true)
    }

    override suspend fun fetch() {
        val request = ModuleInstallRequest.newBuilder()
            .addApi(chinese)
            .addApi(japanese)
            .addApi(korean)
            .build()
        modules.installModules(request).await()
    }

    private fun linesOf(text: Text): List<OcrLine> = text.textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            OcrLine(line.text.trim(), box.left, box.top, box.right, box.bottom, confidence = line.confidence, angle = line.angle)
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
