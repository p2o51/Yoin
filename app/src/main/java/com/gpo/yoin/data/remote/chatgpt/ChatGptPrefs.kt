package com.gpo.yoin.data.remote.chatgpt

/** Where the person's ChatGPT account stands, as its settings page shows it. */
enum class ChatGptState { SignedOut, SignedIn, LoginEnded, NotEligible, LimitReached, NoPlanPermission }

/**
 * What the app may know about the ChatGPT account without opening the encrypted file: no token, no code, no
 * registration. Saved with the other AI settings (`ai_provider.json`, out of every backup and sync).
 */
data class ChatGptPrefs(
    val state: ChatGptState = ChatGptState.SignedOut,
    /** Shown on the account's page and nowhere sent. Gone with a sign-out. */
    val email: String = "",
    /** The model the person picked; [modelInUse] when they didn't or it is gone. */
    val model: String = "",
    /** The account's own list, in the server's order. */
    val models: List<ChatGptModel> = emptyList(),
    /** Yoin asks nothing by itself until then (epoch ms); 0 when it may. What the person starts always goes out. */
    val pausedUntil: Long = 0,
    /** Models of this account that refused web search: they answer from what they know. */
    val noSearch: Set<String> = emptySet(),
    /** The one "you're using your ChatGPT plan" message has been read. */
    val welcomed: Boolean = false
) {
    val modelInUse: ChatGptModel?
        get() = models.firstOrNull { it.slug == model } ?: models.firstOrNull { it.slug.endsWith(LIGHT) }
            ?: models.firstOrNull { it.slug == DOCS_MODEL } ?: models.firstOrNull()

    /** Requests can go out. A reached limit doesn't stop the person: only the server knows when it is over. */
    val usable: Boolean get() = state == ChatGptState.SignedIn || state == ChatGptState.LimitReached

    fun pausedAt(now: Long): Boolean = now < pausedUntil

    /** What keeps requests from going out, in the words for a request that failed. */
    val problem: ChatGptProblem
        get() = when (state) {
            ChatGptState.SignedOut -> ChatGptProblem.NotSignedIn
            ChatGptState.LoginEnded -> ChatGptProblem.LoginEnded
            ChatGptState.NotEligible -> ChatGptProblem.NotEligible
            ChatGptState.NoPlanPermission -> ChatGptProblem.NoPlanPermission
            ChatGptState.LimitReached -> ChatGptProblem.UsageLimit
            // Paused after an outage: only a request nobody asked for waits then.
            ChatGptState.SignedIn -> ChatGptProblem.Unavailable
        }

    companion object {
        /**
         * The light models, taken while the person hasn't picked one: much of what Yoin asks it asks by itself, and
         * the plan is the person's.
         */
        const val LIGHT = "-luna"

        /** The model of the docs' examples, for an account without a light one. */
        const val DOCS_MODEL = "gpt-6.2-sol"
    }
}

/** Why something with ChatGPT didn't work, in the words the person gets (`ui/component/ChatGptTexts`). */
enum class ChatGptProblem {
    NotSignedIn,
    LoginEnded,
    NotEligible,
    UsageLimit,
    NoPlanPermission,

    // Sign-in
    Cancelled,
    Declined,
    TimedOut,
    Interrupted,
    NoBrowser,
    OtherAccount,
    NotVerified,
    NotSaved,
    AlreadySigningIn,
    SignOutUnconfirmed,

    // Requests
    Offline,
    Unavailable,
    Restricted,
    Unsupported,

    /** The model or the workspace has no web search; asked again without ([ChatGptPrefs.noSearch]). */
    NoSearch,
    CutOff,
    NoModels,
    Unknown;

    companion object {
        fun of(e: SiwcException): ChatGptProblem = when {
            e.code == "not_signed_in" -> NotSignedIn
            e.loginRequired -> LoginEnded
            e.code.startsWith("id_token_") -> NotVerified
            e.code.startsWith("network_") -> Offline
            e.code.startsWith("incomplete_") -> CutOff
            else -> BY_CODE[e.code] ?: when (e.http) {
                401 -> LoginEnded
                403 -> Restricted
                429 -> Unavailable
                in 500..599 -> Unavailable
                400, 404 -> Unsupported
                else -> Unknown
            }
        }

        private val BY_CODE = mapOf(
            "subscription_sharing_user_not_eligible" to NotEligible,
            "subscription_sharing_usage_limit_exceeded" to UsageLimit,
            "subscription_sharing_usage_unavailable" to Unavailable,
            "subscription_sharing_user_unavailable" to Unavailable,
            "subscription_sharing_invalid_user" to LoginEnded,
            "subscription_sharing_unsupported_capability" to Unsupported,
            "plan_not_enabled" to NoPlanPermission,
            "chatpass_v2_scope_not_authorized" to NoPlanPermission,
            "chatpass_v2_invalid_authorization_context" to NoPlanPermission,
            "server_error" to Unavailable,
            "stream_interrupted" to CutOff,
            "empty_answer" to CutOff,
            "no_models" to NoModels,
            "signed_out" to NotSignedIn,
            "access_denied" to Declined,
            "sign_in_timeout" to TimedOut,
            "sign_in_in_progress" to AlreadySigningIn,
            "browser_missing" to NoBrowser,
            // The registration belongs to somebody else, or OpenAI no longer has it: another account registers anew.
            "account_mismatch" to OtherAccount,
            "invalid_client" to OtherAccount,
            "state_mismatch" to NotVerified,
            "issuer_mismatch" to NotVerified,
            "client_id_mismatch" to NotVerified,
            "callback_malformed" to NotVerified,
            "storage_unreadable" to LoginEnded,
            "storage_write_failed" to NotSaved
        )
    }
}
