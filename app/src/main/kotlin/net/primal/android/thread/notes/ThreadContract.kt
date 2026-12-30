package net.primal.android.thread.notes

import net.primal.android.articles.feed.ui.FeedArticleUi
import net.primal.android.core.errors.UiError
import net.primal.android.editor.domain.NoteEditorArgs
import net.primal.android.notes.feed.model.FeedPostUi

interface ThreadContract {

    data class UiState(
        val highlightPostId: String,
        val highlightNote: FeedPostUi? = null,
        val highlightPostIndex: Int = 0,
        val conversation: List<FeedPostUi> = emptyList(),
        val fetching: Boolean = false,
        /** Replies the stranger filter is keeping out of sight. */
        val hiddenReplies: Int = 0,
        /** Once hidden replies are shown: whose were hidden as likely spam, and can be corrected. */
        val likelySpammers: Set<String> = emptySet(),
        val replyToArticle: FeedArticleUi? = null,
        val error: UiError? = null,
    )

    sealed class UiEvent {
        /** Pull-to-refresh and the no-content retry button: always forces a real fetch. */
        data object UpdateConversation : UiEvent()

        /** The screen becoming visible (`ON_START`): skippable when already fetched recently. */
        data object ScreenStarted : UiEvent()
        data object DismissError : UiEvent()
        data object ShowHiddenReplies : UiEvent()
        data class MarkNotSpam(val authorId: String) : UiEvent()
    }

    data class ScreenCallbacks(
        val onClose: () -> Unit,
        val onExpandReply: (args: NoteEditorArgs) -> Unit,
        val onGifReply: (args: NoteEditorArgs) -> Unit = {},
    )
}
