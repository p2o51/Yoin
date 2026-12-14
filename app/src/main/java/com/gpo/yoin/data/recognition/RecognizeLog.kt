package com.gpo.yoin.data.recognition

import android.util.Log
import com.gpo.yoin.BuildConfig

/**
 * 听歌识曲's debug log (tag `YoinRecognize`): the raw recognizer answers and each step of resolving one to the
 * account in use. Debug builds only; release builds log nothing (the messages aren't even built).
 */
internal object RecognizeLog {
    const val TAG = "YoinRecognize"

    inline fun d(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message())
    }
}
