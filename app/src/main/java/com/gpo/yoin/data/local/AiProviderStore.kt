package com.gpo.yoin.data.local

import android.content.Context
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.remote.chatgpt.ChatGptModel
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * The AI settings v2 choices (service, tier, every key, Custom). The Gemini
 * key joined them in v46: until then it sat in Room's `gemini_config`, and so
 * in Auto Backup ([geminiKeyOutMigration] moved it here once).
 *
 * Kept as one small file in `noBackupFilesDir`: out of Room (not in the cloud
 * sync) and out of every backup, because it holds API keys.
 * ChatGPT's tokens are not here: they have an encrypted file of their own (`ChatGptConnection`).
 */
interface AiProviderStore {
    val prefs: StateFlow<AiProviderPrefs>

    fun update(transform: (AiProviderPrefs) -> AiProviderPrefs)

    /** Process-local, for previews and tests. */
    class InMemory(initial: AiProviderPrefs = AiProviderPrefs()) : AiProviderStore {
        private val state = MutableStateFlow(initial)
        override val prefs: StateFlow<AiProviderPrefs> = state.asStateFlow()
        override fun update(transform: (AiProviderPrefs) -> AiProviderPrefs) = state.update(transform)
    }
}

class FileAiProviderStore(context: Context) : AiProviderStore {
    private val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
    private val state = MutableStateFlow(read())
    override val prefs: StateFlow<AiProviderPrefs> = state.asStateFlow()

    @Synchronized
    override fun update(transform: (AiProviderPrefs) -> AiProviderPrefs) {
        val next = transform(state.value)
        if (next == state.value) return
        state.value = next
        runCatching { file.writeText(encode(next).toString()) }
    }

    private fun read(): AiProviderPrefs =
        runCatching { decode(JSONObject(file.readText())) }.getOrDefault(AiProviderPrefs())

    companion object {
        private const val FILE_NAME = "ai_provider.json"
        private const val LEGACY_SEARCH_KEY = "searchKey"

        internal fun encode(p: AiProviderPrefs): JSONObject = JSONObject()
            .put("provider", p.provider.name)
            .put("tier", p.tier.name)
            .put("geminiKey", p.geminiKey)
            .put("deepSeekKey", p.deepSeekKey)
            .put("qwenKey", p.qwenKey)
            .put("customFormat", p.customFormat.name)
            .put("customBaseUrl", p.customBaseUrl)
            .put("customKey", p.customKey)
            .put("customModel", p.customModel)
            .put("customThinking", p.customThinking.name)
            .put("searchService", p.searchService.name)
            .put("searchKeyDeepSeek", p.searchKeyDeepSeek)
            .put("searchKeyExa", p.searchKeyExa)
            .put("searchKeyTavily", p.searchKeyTavily)
            .put("searchKeyBrave", p.searchKeyBrave)
            .put("searchKeyDoubao", p.searchKeyDoubao)
            .put("aboutAutoGenerate", p.aboutAutoGenerate)
            .put("chatGpt", encode(p.chatGpt))

        private fun encode(c: ChatGptPrefs): JSONObject = JSONObject()
            .put("state", c.state.name)
            .put("email", c.email)
            .put("model", c.model)
            .put("models", JSONArray(c.models.map { JSONObject().put("slug", it.slug).put("name", it.name) }))
            .put("pausedUntil", c.pausedUntil)
            .put("noSearch", JSONArray(c.noSearch))
            .put("welcomed", c.welcomed)

        private fun decodeChatGpt(o: JSONObject?): ChatGptPrefs {
            val d = ChatGptPrefs()
            if (o == null) return d
            return ChatGptPrefs(
                state = enumOr(o.optString("state"), d.state),
                email = o.optString("email", d.email),
                model = o.optString("model", d.model),
                models = o.optJSONArray("models").items { array, i ->
                    array.optJSONObject(i)?.let { ChatGptModel(it.optString("slug"), it.optString("name")) }
                }.filter { it.slug.isNotEmpty() },
                pausedUntil = o.optLong("pausedUntil", d.pausedUntil),
                noSearch = o.optJSONArray("noSearch").items { array, i -> array.optString(i) }.toSet(),
                welcomed = o.optBoolean("welcomed", d.welcomed),
            )
        }

        private fun <T : Any> JSONArray?.items(read: (JSONArray, Int) -> T?): List<T> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { read(this, it) }

        internal fun decode(o: JSONObject): AiProviderPrefs {
            val d = AiProviderPrefs()
            val prefs = AiProviderPrefs(
                provider = enumOr(o.optString("provider"), d.provider),
                tier = enumOr(o.optString("tier"), d.tier),
                geminiKey = o.optString("geminiKey", d.geminiKey),
                deepSeekKey = o.optString("deepSeekKey", d.deepSeekKey),
                qwenKey = o.optString("qwenKey", d.qwenKey),
                customFormat = enumOr(o.optString("customFormat"), d.customFormat),
                customBaseUrl = o.optString("customBaseUrl", d.customBaseUrl),
                customKey = o.optString("customKey", d.customKey),
                customModel = o.optString("customModel", d.customModel),
                customThinking = enumOr(o.optString("customThinking"), d.customThinking),
                searchService = enumOr(o.optString("searchService"), d.searchService),
                searchKeyDeepSeek = o.optString("searchKeyDeepSeek", d.searchKeyDeepSeek),
                searchKeyExa = o.optString("searchKeyExa", d.searchKeyExa),
                searchKeyTavily = o.optString("searchKeyTavily", d.searchKeyTavily),
                searchKeyBrave = o.optString("searchKeyBrave", d.searchKeyBrave),
                searchKeyDoubao = o.optString("searchKeyDoubao", d.searchKeyDoubao),
                aboutAutoGenerate = o.optBoolean("aboutAutoGenerate", d.aboutAutoGenerate),
                chatGpt = decodeChatGpt(o.optJSONObject("chatGpt")),
            )
            // Files written while the search services shared one key: it was typed for the
            // service chosen then, so that service keeps it and the others start empty.
            val shared = o.optString(LEGACY_SEARCH_KEY)
            return if (shared.isNotEmpty() && prefs.searchKeyFor(prefs.searchService).isEmpty()) {
                prefs.withSearchKey(prefs.searchService, shared)
            } else {
                prefs
            }
        }

        private inline fun <reified E : Enum<E>> enumOr(name: String, fallback: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}

/** The settings for one AI call: the stored choices and keys (none without a store). */
fun AiProviderStore?.aiSettings(): AiSettings = AiSettings(this?.prefs?.value ?: AiProviderPrefs())
