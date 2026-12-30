package com.gpo.yoin.debug

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.gpo.yoin.data.highlight.GeminiNanoLyricModel
import com.gpo.yoin.data.highlight.HomeGreetingSchema
import com.gpo.yoin.data.highlight.NanoAnswer
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.highlight.NanoTypedAnswer
import com.gpo.yoin.shared.ondevice.HomeGreetingCalendar
import com.gpo.yoin.shared.ondevice.HomeGreetingPrompt
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gemini Nano's own lines for the greetings' special days (YOI-227), debug builds only: a blank screen that keeps Yoin
 * in front (AICore answers nobody else) and logs every answer with how many of its lines Home would show.
 *
 * `adb shell am start -n com.gpo.yoin/com.gpo.yoin.debug.GreetingDaysActivity --es days 2026-12-31,2027-01-01 --ei times 5`,
 * then `adb logcat -s GreetingDays`. It asks straight past Yoin's own budget; AICore's quota holds. The artists are
 * well-known ones, not the account's.
 */
class GreetingDaysActivity : ComponentActivity() {

    private val model = GeminiNanoLyricModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val days = (intent.getStringExtra("days") ?: "2026-12-31,2027-01-01").split(',')
        val times = intent.getIntExtra("times", 5)
        lifecycleScope.launch {
            lifecycle.withResumed { }
            if (model.status() != NanoStatus.AVAILABLE) {
                Log.i(TAG, "Gemini Nano is not ready: ${model.unavailableReason}")
                return@launch
            }
            for (day in days) for (lang in listOf("zh", "en")) repeat(times) { run ->
                Log.i(TAG, "$day $lang ${run + 1}: ${ask(day, lang)}")
                delay(GAP_MS)
            }
            Log.i(TAG, "done")
            finish()
        }
    }

    override fun onDestroy() {
        model.close()
        super.onDestroy()
    }

    private suspend fun ask(date: String, lang: String): String {
        val cues = HomeGreetingPrompt.SlotCues(
            HomeGreetingPrompt.RecentPlay("Daft Punk", "Discovery"),
            HomeGreetingPrompt.RecentPlay("Sade", "Love Deluxe"),
            HomeGreetingPrompt.RecentPlay("Björk", "Homogenic"),
        ).on(HomeGreetingCalendar.on(LocalDate.parse(date).toEpochDay(), lang, "Asia/Tokyo"))
        val answer = model.answerTyped(
            schema = HomeGreetingSchema::class,
            userPrompt = HomeGreetingPrompt.userPrompt(cues, lang),
            systemInstruction = HomeGreetingPrompt.systemInstruction(cues.hasAny(), lang),
            maxOutputTokens = HomeGreetingPrompt.MAX_OUTPUT_TOKENS,
            temperature = HomeGreetingPrompt.TEMPERATURE,
            topK = HomeGreetingPrompt.TOP_K,
        )
        val slots = when (answer) {
            is NanoTypedAnswer.Value -> answer.value.let { listOf(it.morning, it.afternoon, it.evening) }
            NanoTypedAnswer.Unsupported -> {
                val text = model.answer(
                    prompt = HomeGreetingPrompt.buildPrompt(cues, lang),
                    maxOutputTokens = HomeGreetingPrompt.MAX_OUTPUT_TOKENS,
                    temperature = HomeGreetingPrompt.TEMPERATURE,
                    topK = HomeGreetingPrompt.TOP_K,
                )
                (text as? NanoAnswer.Text)?.let { HomeGreetingPrompt.slotsIn(it.text) } ?: return "no answer: $text"
            }
            else -> return "no answer: $answer"
        }
        return "${HomeGreetingPrompt.passed(slots, lang, cues)} of 3 passed · ${slots.joinToString(" | ")}"
    }

    private companion object {
        const val TAG = "GreetingDays"
        const val GAP_MS = 3_000L
    }
}
