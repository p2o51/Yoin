package com.gpo.yoin.data.remote.chatgpt

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What keeps the process running while the browser is in front. */
interface KeepAlive {
    /** Nothing happens when the system won't start it; the sign-in then goes on without. */
    fun start()

    fun stop()
}

/** The three ways into the browser. */
enum class ChatGptSignIn {
    /** The first sign-in, or the same account again. */
    Account,

    /** Signed in without the plan's permission: asked for once more, on purpose. */
    PlanPermission,

    /** Another ChatGPT account: a registration of its own. The one signed in stays until the new one is checked. */
    AnotherAccount
}

/** What is going on right now; gone with the process. What lasts is in [ChatGptPrefs]. */
data class ChatGptActivity(
    val phase: Phase = Phase.Idle,
    /** The person came back without a result; the sign-in ends by itself unless they return to the browser. */
    val leaving: Boolean = false,
    val listing: Boolean = false,
    /** The last thing that went wrong. */
    val problem: ChatGptProblem? = null
) {
    enum class Phase { Idle, WaitingBrowser, Finishing, SigningOut }

    val signingIn: Boolean get() = phase == Phase.WaitingBrowser || phase == Phase.Finishing
}

/** The page the browser shows at the end, in the app's language. */
class BrowserPage(val title: String, val text: String, val back: String)

/**
 * The person's ChatGPT account in Yoin: signing in and out, the model list, and every request that uses the plan.
 * One per process. Free of Android; what it needs of the system is passed in.
 */
class ChatGptConnection(
    private val scope: CoroutineScope,
    /** Holds the encrypted account, the host id and an empty marker file. Never backed up. */
    directory: File,
    box: SecretBox,
    private val prefs: () -> ChatGptPrefs,
    private val updatePrefs: ((ChatGptPrefs) -> ChatGptPrefs) -> Unit,
    private val keepAlive: KeepAlive,
    private val bringToFront: () -> Unit,
    private val page: (accepted: Boolean) -> BrowserPage,
    /** A sign-in that starts from no account at all, with the plan allowed. */
    private val onFirstSignIn: () -> Unit = {},
    private val config: SiwcConfig = SiwcConfig(appName = "Yoin"),
    private val now: () -> Long = System::currentTimeMillis,
    private val abandonAfterMs: Long = 15_000,
    log: (String) -> Unit = {}
) {
    private val unfinished = File(directory, "sign_in_unfinished")
    private val session = run {
        directory.mkdirs()
        SiwcSession(
            config = config,
            http = HTTP,
            store = AccountStore(File(directory, ACCOUNT_FILE), box),
            hostId = HostId(File(directory, "host_id")),
            now = now,
            log = log
        )
    }
    private val responses = ResponsesApi(config, HTTP, session)

    private val _activity = MutableStateFlow(ChatGptActivity())
    val activity: StateFlow<ChatGptActivity> = _activity.asStateFlow()

    private val loading = Mutex()
    private var loaded = false

    @Volatile
    private var listedAt = 0L

    /** Goes up with every sign-out and account change; a request that sees it stops. */
    private val epoch = MutableStateFlow(0)

    private var signInJob: Job? = null
    private var abandonJob: Job? = null
    private var listJob: Job? = null

    /** The page's "back to Yoin" link has a sign-in to belong to: any site can open the link, so it is kept to. */
    @Volatile
    var returnExpected = false
        private set

    // ── the account ──────────────────────────────────────────────────

    /**
     * An AI settings page is open: reads the saved login, tells of a sign-in the system killed, and renews the model
     * list when the last one is over an hour old.
     */
    fun open() {
        scope.launch {
            load()
            if (unfinished.exists() && signInJob?.isActive != true) {
                unfinished.delete()
                if (session.account.value?.tokens == null) fail(ChatGptProblem.Interrupted)
            }
            val stale = prefs().models.isEmpty() || now() - listedAt > LIST_FRESH_MS
            if (prefs().usable && stale && _activity.value.phase == ChatGptActivity.Phase.Idle) refreshModels()
        }
    }

    /** Reads the encrypted file once, only when something needs it, and sets [ChatGptPrefs] right by it. */
    private suspend fun load() = loading.withLock {
        if (loaded) return@withLock
        try {
            session.load()
        } catch (_: SiwcException) {
            // Another device's Keystore, or a broken file. The next sign-in replaces it.
        }
        loaded = true
        val tokens = session.account.value?.tokens
        updatePrefs {
            when {
                tokens == null && it.state != ChatGptState.SignedOut -> it.copy(state = ChatGptState.LoginEnded)
                // The process ended between saving the login and noting it.
                tokens != null && it.state == ChatGptState.SignedOut -> it.signedIn()
                else -> it
            }
        }
    }

    private fun ChatGptPrefs.signedIn(): ChatGptPrefs {
        val account = session.account.value
        return copy(
            state = if (account?.tokens?.planEnabled == true) ChatGptState.SignedIn else ChatGptState.NoPlanPermission,
            email = account?.email.orEmpty(),
            pausedUntil = 0,
            noSearch = emptySet()
        )
    }

    /** [openBrowser] runs with the address to open; it throws `browser_missing` when nothing can. */
    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    @Synchronized
    fun signIn(kind: ChatGptSignIn, openBrowser: suspend (String) -> Unit) {
        // By what the page shows, not by the job: that one is still on its way out when the page is idle again.
        if (_activity.value.phase != ChatGptActivity.Phase.Idle) return
        _activity.value = ChatGptActivity(phase = ChatGptActivity.Phase.WaitingBrowser)
        returnExpected = true
        // Atomic: cancelled before it got a thread, it must still reach the `finally` that ends the waiting.
        signInJob = scope.launch(start = CoroutineStart.ATOMIC) {
            var problem: ChatGptProblem? = ChatGptProblem.Unknown
            // The list follows at once, and is told with the end of the sign-in: the page is never idle in between.
            var lists = false
            try {
                currentCoroutineContext().ensureActive()
                load()
                runCatching { unfinished.createNewFile() }
                keepAlive.start()
                val replacedRevoked = session.signIn(
                    askConsentAgain = kind == ChatGptSignIn.PlanPermission,
                    anotherAccount = kind == ChatGptSignIn.AnotherAccount,
                    openBrowser = openBrowser,
                    page = ::html,
                    onCallback = {
                        _activity.update { it.copy(phase = ChatGptActivity.Phase.Finishing, leaving = false) }
                        bringToFront()
                    }
                )
                epoch.update { it + 1 }
                val first = prefs().state == ChatGptState.SignedOut
                updatePrefs {
                    // Another account has models of its own; the choice made for the old one means nothing.
                    val base = if (kind == ChatGptSignIn.AnotherAccount) ChatGptPrefs(welcomed = it.welcomed) else it
                    base.signedIn()
                }
                if (first && prefs().usable) onFirstSignIn()
                problem = if (replacedRevoked) null else ChatGptProblem.SignOutUnconfirmed
                lists = prefs().usable
            } catch (e: SiwcException) {
                problem = ChatGptProblem.of(e)
                lists = prefs().usable
            } catch (e: CancellationException) {
                problem = ChatGptProblem.Cancelled
                throw e
            } finally {
                keepAlive.stop()
                unfinished.delete()
                _activity.value = ChatGptActivity(listing = lists, problem = problem)
            }
            if (lists) refreshModels()
        }
    }

    fun cancelSignIn() {
        // After the callback the code is spent; the exchange takes seconds and ends by itself.
        if (_activity.value.phase == ChatGptActivity.Phase.WaitingBrowser) signInJob?.cancel()
    }

    /** Yoin is visible again. Without a result by [abandonAfterMs] the browser was closed: the sign-in ends. */
    @Synchronized
    fun onVisible() {
        if (_activity.value.phase != ChatGptActivity.Phase.WaitingBrowser) return
        _activity.update { it.copy(leaving = true) }
        abandonJob?.cancel()
        abandonJob = scope.launch {
            delay(abandonAfterMs)
            cancelSignIn()
        }
    }

    /** Off again, back in the browser (for the code in a mail, say): keep waiting. */
    @Synchronized
    fun onHidden() {
        abandonJob?.cancel()
        _activity.update { it.copy(leaving = false) }
    }

    /** The browser's part is over and Yoin is in front. */
    fun returned() {
        returnExpected = false
    }

    /** Stops what is running, revokes, and deletes the tokens here whatever the server says. */
    @Synchronized
    fun signOut() {
        if (_activity.value.phase != ChatGptActivity.Phase.Idle) return
        _activity.value = ChatGptActivity(phase = ChatGptActivity.Phase.SigningOut)
        epoch.update { it + 1 }
        listJob?.cancel()
        scope.launch {
            var problem: ChatGptProblem? = ChatGptProblem.SignOutUnconfirmed
            try {
                load()
                if (session.signOut()) problem = null
            } catch (e: SiwcException) {
                problem = ChatGptProblem.of(e)
            } finally {
                updatePrefs { ChatGptPrefs(welcomed = it.welcomed) }
                _activity.value = ChatGptActivity(problem = problem)
            }
        }
    }

    fun selectModel(slug: String) = updatePrefs { it.copy(model = slug) }

    fun dismissWelcome() = updatePrefs { it.copy(welcomed = true) }

    @Synchronized
    fun refreshModels() {
        if (listJob?.isActive == true) return
        listJob = scope.launch {
            _activity.update { it.copy(listing = true) }
            try {
                listModels()
            } catch (e: SiwcException) {
                note(ChatGptProblem.of(e))
                fail(ChatGptProblem.of(e))
            } finally {
                _activity.update { it.copy(listing = false) }
            }
        }
    }

    private suspend fun listModels(): ChatGptModel {
        val models = responses.models()
        listedAt = now()
        updatePrefs { it.copy(models = models) }
        return prefs().modelInUse ?: throw SiwcException("no_models")
    }

    private fun fail(problem: ChatGptProblem) = _activity.update { it.copy(problem = problem) }

    // ── requests ─────────────────────────────────────────────────────

    /**
     * One answer from the model in use, or a [ChatGptException] with what the person can be told. Whether the
     * request may go out at all ([ChatGptPrefs.usable], [ChatGptPrefs.pausedAt]) is the caller's to ask first.
     */
    suspend fun answer(prompt: String, webSearch: Boolean, thinkHard: Boolean, timeoutSeconds: Long?): String {
        val timeout = (timeoutSeconds ?: DEFAULT_TIMEOUT_S).coerceAtLeast(MIN_TIMEOUT_S)
        val mine = epoch.value
        return try {
            load()
            stoppable(mine) {
                val model = prefs().modelInUse ?: listModels()
                ask(model.slug, prompt, webSearch, if (thinkHard) "high" else "low", timeout)
            }.also { note(null) }.withoutItalics()
        } catch (e: SiwcException) {
            val problem = ChatGptProblem.of(e)
            // Not for a login that has been replaced meanwhile.
            if (mine == epoch.value) note(problem)
            throw ChatGptException(problem, e.http)
        }
    }

    /** "Remove the unsupported input … Do not retry the same invalid body." What Yoin added goes, one at a time. */
    private suspend fun ask(model: String, prompt: String, search: Boolean, effort: String?, timeout: Long): String = try {
        responses.ask(ChatGptRequest(model, prompt, search, effort, timeout))
    } catch (e: SiwcException) {
        when {
            effort != null && e.refuses("reasoning") -> ask(model, prompt, search, effort = null, timeout)

            search && e.refuses("tool") -> {
                updatePrefs { it.copy(noSearch = it.noSearch + model) }
                // The prompt says to search: the caller writes another one (GeminiService.searched).
                throw ChatGptException(ChatGptProblem.NoSearch, e.http)
            }

            else -> throw e
        }
    }

    private fun SiwcException.refuses(field: String): Boolean = param?.let { http == 400 && field in it }
        ?: (code == "subscription_sharing_unsupported_capability")

    /** Runs [block] until a sign-out or another account ends it. */
    private suspend fun <T> stoppable(mine: Int, block: suspend () -> T): T = try {
        coroutineScope {
            val work = async { block() }
            val watch = launch {
                epoch.first { it != mine }
                work.cancel()
            }
            work.await().also { watch.cancel() }
        }
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        throw SiwcException("signed_out")
    }

    /** What an outcome means for the account, and for how long Yoin keeps from asking by itself. */
    private fun note(problem: ChatGptProblem?) = updatePrefs {
        when (problem) {
            null -> if (it.usable) it.copy(state = ChatGptState.SignedIn, pausedUntil = 0) else it

            ChatGptProblem.LoginEnded -> it.copy(state = ChatGptState.LoginEnded)

            ChatGptProblem.NotEligible -> it.copy(state = ChatGptState.NotEligible)

            ChatGptProblem.NoPlanPermission -> it.copy(state = ChatGptState.NoPlanPermission)

            ChatGptProblem.UsageLimit ->
                it.copy(state = ChatGptState.LimitReached, pausedUntil = now() + LIMIT_PAUSE_MS)

            ChatGptProblem.Restricted -> it.copy(pausedUntil = now() + LIMIT_PAUSE_MS)

            ChatGptProblem.Unavailable -> it.copy(pausedUntil = now() + OUTAGE_PAUSE_MS)

            else -> it
        }
    }

    private fun html(accepted: Boolean): String {
        val words = page(accepted)
        return """<!doctype html><html><meta charset="utf-8">
<meta name="viewport" content="width=device-width"><title>${escape(words.title)}</title>
<style>:root{color-scheme:light dark}body{font:18px sans-serif;margin:20vh auto;max-width:20em;padding:0 1em}
a{display:inline-block;margin-top:1em;font-size:20px}</style>
<h1>${escape(words.title)}</h1><p>${escape(words.text)}</p><a href="$RETURN_LINK">${escape(words.back)}</a></html>"""
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")

    companion object {
        /** The directory's one secret. */
        const val ACCOUNT_FILE = "account.bin"
        const val RETURN_LINK = "yoin://auth/chatgpt/return"
        const val USAGE_URL = "https://chatgpt.com/settings/usage"

        /**
         * How long Yoin asks nothing by itself after a reached limit. The server names no time, and the docs say not
         * to guess one: this only keeps the background quiet, and is not shown.
         */
        const val LIMIT_PAUSE_MS = 6 * 3_600_000L
        const val OUTAGE_PAUSE_MS = 10 * 60_000L
        private const val LIST_FRESH_MS = 3_600_000L

        private const val DEFAULT_TIMEOUT_S = 120L

        /** An answer given up on still counts against the plan, so none is given up on early. */
        private const val MIN_TIMEOUT_S = 45L

        private val HTTP by lazy { siwcHttpClient() }
    }
}

/** A request with the ChatGPT plan that brought no answer. Carries no text of the server's. */
class ChatGptException(val problem: ChatGptProblem, val http: Int? = null) : Exception("ChatGPT: $problem")

private val ITALICS = Regex("""(?<![*\w])\*(?![*\s])([^*\n]+?)(?<!\s)\*(?![*\w])""")

/** "from the album *First Love*" without its marks: Yoin's pages draw bold runs and links alone. */
internal fun String.withoutItalics(): String = replace(ITALICS, "$1")
