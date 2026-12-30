package com.gpo.yoin.ui.component

import androidx.annotation.StringRes
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.ui.common.UiText

/** What the person reads when something with ChatGPT didn't work. Never the server's own text. */
fun ChatGptProblem.text(): UiText = UiText.Res(
    when (this) {
        ChatGptProblem.NotSignedIn -> R.string.chatgpt_problem_not_signed_in
        ChatGptProblem.LoginEnded -> R.string.chatgpt_problem_login_ended
        ChatGptProblem.NotEligible -> R.string.chatgpt_problem_not_eligible
        ChatGptProblem.UsageLimit -> R.string.chatgpt_problem_limit
        ChatGptProblem.NoPlanPermission -> R.string.chatgpt_problem_no_permission
        ChatGptProblem.Cancelled -> R.string.chatgpt_problem_cancelled
        ChatGptProblem.Declined -> R.string.chatgpt_problem_declined
        ChatGptProblem.TimedOut -> R.string.chatgpt_problem_timed_out
        ChatGptProblem.Interrupted -> R.string.chatgpt_problem_interrupted
        ChatGptProblem.NoBrowser -> R.string.chatgpt_problem_no_browser
        ChatGptProblem.OtherAccount -> R.string.chatgpt_problem_other_account
        ChatGptProblem.NotVerified -> R.string.chatgpt_problem_not_verified
        ChatGptProblem.NotSaved -> R.string.chatgpt_problem_not_saved
        ChatGptProblem.AlreadySigningIn -> R.string.chatgpt_problem_already
        ChatGptProblem.SignOutUnconfirmed -> R.string.chatgpt_problem_sign_out
        ChatGptProblem.Offline -> R.string.chatgpt_problem_offline
        ChatGptProblem.Unavailable -> R.string.chatgpt_problem_unavailable
        ChatGptProblem.Restricted -> R.string.chatgpt_problem_restricted
        ChatGptProblem.Unsupported, ChatGptProblem.NoSearch -> R.string.chatgpt_problem_unsupported
        ChatGptProblem.CutOff -> R.string.chatgpt_problem_cut_off
        ChatGptProblem.NoModels -> R.string.chatgpt_problem_no_models
        ChatGptProblem.Unknown -> R.string.chatgpt_problem_unknown
    },
)

/** The account's state in a word or two, for a settings row. */
@StringRes
fun chatGptStateRes(state: ChatGptState): Int = when (state) {
    ChatGptState.SignedOut -> R.string.chatgpt_state_signed_out
    ChatGptState.SignedIn -> R.string.chatgpt_state_signed_in
    ChatGptState.LoginEnded -> R.string.chatgpt_state_login_ended
    ChatGptState.NotEligible -> R.string.chatgpt_state_not_eligible
    ChatGptState.LimitReached -> R.string.chatgpt_state_limit
    ChatGptState.NoPlanPermission -> R.string.chatgpt_state_no_permission
}

/** What the person can do about a request that failed, shown as the one button beside the text. */
enum class ChatGptRemedy { Settings, ManageUsage, Retry }

val ChatGptProblem?.remedy: ChatGptRemedy
    get() = when (this) {
        ChatGptProblem.NotSignedIn,
        ChatGptProblem.LoginEnded,
        ChatGptProblem.NotEligible,
        ChatGptProblem.NoPlanPermission,
        ChatGptProblem.NoModels,
        ChatGptProblem.Unsupported,
        -> ChatGptRemedy.Settings

        ChatGptProblem.UsageLimit -> ChatGptRemedy.ManageUsage

        else -> ChatGptRemedy.Retry
    }
