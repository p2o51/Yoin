package com.gpo.yoin.data.inbox.image

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Reads the text in a picture, on the device. Throws when it can't now (the models not downloaded yet). */
fun interface InboxTextReader {
    suspend fun read(file: File): OcrText
}

/**
 * ML Kit text recognition v2 through Play services (the models are Play services', fetched with the app: the
 * manifest's `com.google.mlkit.vision.DEPENDENCIES`), the Chinese, Japanese and Korean recognizers each over the
 * whole picture, merged ([OcrMerge]). Nothing leaves the device. Runs off the main thread; the recognizers are made once.
 */
class MlKitInboxTextReader(private val context: Context) : InboxTextReader {
    private val chinese: TextRecognizer by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    private val japanese: TextRecognizer by lazy { TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()) }
    private val korean: TextRecognizer by lazy { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }

    override suspend fun read(file: File): OcrText = withContext(Dispatchers.Default) {
        val image = InputImage.fromFilePath(context, Uri.fromFile(file))
        val zh = chinese.process(image).await()
        val ja = japanese.process(image).await()
        val ko = korean.process(image).await()
        OcrText(OcrMerge.merge(linesOf(zh), linesOf(ja), linesOf(ko)))
    }

    private fun linesOf(text: Text): List<OcrLine> = text.textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            OcrLine(line.text.trim(), box.left, box.top, box.right, box.bottom, confidence = line.confidence)
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
