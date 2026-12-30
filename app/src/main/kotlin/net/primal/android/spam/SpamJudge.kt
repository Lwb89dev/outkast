package net.primal.android.spam

import android.content.Context
import com.wisp.app.ml.NSpamClassifier
import com.wisp.app.ml.NSpamFeatures
import com.wisp.app.ml.NSpamWeights
import com.wisp.app.ml.NoteInput
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aakira.napier.Napier
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.onFailure
import net.primal.core.utils.runCatching
import net.primal.domain.posts.AuthoredReply
import net.primal.domain.posts.FeedRepository

fun interface SpamJudge {
    suspend fun isSpammer(authorId: String): Boolean
}

/**
 * Judges an author by the replies already on the device, with the nspam model shipped in the app
 * (see `third_party/nspam`). Nothing is fetched and nothing leaves the phone.
 *
 * It is a guess, so when it cannot be made (no replies, no model) the answer is that they are not.
 */
@Singleton
class ReplySpamJudge @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcherProvider: DispatcherProvider,
    private val feedRepository: FeedRepository,
) : SpamJudge {
    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io())

    /** Read on first use: whoever leaves the filter off never pays for it. */
    private val classifier = scope.async(start = CoroutineStart.LAZY) {
        runCatching { NSpamClassifier(NSpamWeights.loadFromAssets(context)) }
            .onFailure { Napier.e(throwable = it) { "The spam model could not be read." } }
            .getOrNull()
    }

    /**
     * Whether the classifier runs on this phone at all. It looks for emoji with a regular expression
     * that the oldest Android versions we support cannot compile, so it is tried rather than assumed.
     */
    val isSupported: Boolean by lazy {
        runCatching { NSpamFeatures.extractFeatures(listOf(NoteInput(content = "", tags = emptyList(), createdAt = 0))) }
            .onFailure { Napier.w(throwable = it) { "The spam filter cannot run on this Android version." } }
            .isSuccess
    }

    /** Keyed by the replies judged, so an author is judged again as soon as there is a new one. */
    private val verdicts = ConcurrentHashMap<List<String>, Boolean>()

    override suspend fun isSpammer(authorId: String): Boolean {
        val replies = feedRepository.findRecentReplies(authorId = authorId, limit = MAX_REPLIES)
        if (replies.isEmpty()) return false
        val key = replies.map { it.postId }
        return verdicts[key] ?: judge(replies).also {
            if (verdicts.size >= MAX_VERDICTS) verdicts.clear()
            verdicts[key] = it
        }
    }

    private suspend fun judge(replies: List<AuthoredReply>): Boolean {
        val classifier = classifier.await() ?: return false
        return withContext(dispatcherProvider.io()) {
            runCatching { classifier.score(replies.map { it.asNoteInput() }) }
                .onFailure { Napier.e(throwable = it) { "An author could not be judged." } }
                .getOrNull()
                ?.let { it >= SPAM_SCORE } == true
        }
    }

    private fun AuthoredReply.asNoteInput() =
        NoteInput(
            content = content,
            tags = tags.map { tag -> tag.map { it.jsonPrimitive.contentOrNull.orEmpty() } },
            createdAt = createdAt,
        )

    private companion object {
        /** The most the model was trained to look at together. */
        const val MAX_REPLIES = 10
        const val MAX_VERDICTS = 2_000

        /** The one wisp uses. The calibrated score is nearly all or nothing, so it hardly matters. */
        const val SPAM_SCORE = 0.7f
    }
}
