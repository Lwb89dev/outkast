package net.primal.android.spam

import android.content.Context
import com.wisp.app.ml.NSpamClassifier
import com.wisp.app.ml.NSpamWeights
import com.wisp.app.ml.NoteInput
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.abs
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import net.primal.core.testing.CoroutinesTestRule
import net.primal.domain.posts.AuthoredReply
import net.primal.domain.posts.FeedRepository
import org.junit.Rule
import org.junit.Test

/** The vendored model and the vendored code come from two places: this is where they must agree. */
class NSpamParityTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    @Serializable
    private data class Note(
        val id: String,
        val content: String,
        val tags: List<List<String>>,
        @SerialName("created_at") val createdAt: Long,
    )

    @Serializable
    private data class Fixture(
        val pubkey: String,
        val notes: List<Note>,
        @SerialName("expected_calibrated_score") val expectedScore: Float,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val fixtures = File("$VENDORED/fixtures/parity_fixtures.jsonl").readLines()
        .filter { it.isNotBlank() }
        .map { json.decodeFromString<Fixture>(it) }

    private val context = mockk<Context> {
        every { assets.open(any()) } answers { File("$VENDORED/assets/${firstArg<String>()}").inputStream() }
    }

    @Test
    fun scoresAreTheOnesTheAuthorPublished() {
        val classifier = NSpamClassifier(NSpamWeights.loadFromAssets(context))

        val wrong = fixtures.mapNotNull { fixture ->
            val score = classifier.score(fixture.notes.map { NoteInput(it.content, it.tags, it.createdAt) })
            val expected = fixture.expectedScore
            "${fixture.pubkey}: $score, not $expected".takeIf { score == null || abs(score - expected) > TOLERANCE }
        }

        (fixtures.size >= MIN_FIXTURES) shouldBe true
        wrong.shouldBeEmpty()
    }

    @Test
    fun theJudgeAgreesWithTheModel() =
        runTest {
            val feedRepository = mockk<FeedRepository> {
                coEvery { findRecentReplies(any(), any()) } answers {
                    fixtures.first { it.pubkey == firstArg<String>() }.notes.map { it.asReply() }
                }
            }
            val judge = ReplySpamJudge(context, coroutinesTestRule.dispatcherProvider, feedRepository)
            judge.isSupported shouldBe true

            fixtures.distinctBy { it.pubkey }.forEach {
                judge.isSpammer(it.pubkey) shouldBe (it.expectedScore >= 0.7f)
            }
        }

    @Test
    fun whoeverCannotBeJudgedIsNotASpammer() =
        runTest {
            val spam = fixtures.first { it.expectedScore >= 0.7f }
            val silent = mockk<FeedRepository> { coEvery { findRecentReplies(any(), any()) } returns emptyList() }
            val talkative = mockk<FeedRepository> {
                coEvery { findRecentReplies(any(), any()) } returns spam.notes.map { it.asReply() }
            }
            val noModel = mockk<Context> { every { assets.open(any()) } throws FileNotFoundException() }
            val dispatchers = coroutinesTestRule.dispatcherProvider

            ReplySpamJudge(context, dispatchers, silent).isSpammer(spam.pubkey) shouldBe false
            ReplySpamJudge(noModel, dispatchers, talkative).isSpammer(spam.pubkey) shouldBe false
            ReplySpamJudge(context, dispatchers, talkative).isSpammer(spam.pubkey) shouldBe true
        }

    private fun Note.asReply() =
        AuthoredReply(
            postId = id,
            content = content,
            tags = tags.map { tag -> JsonArray(tag.map(::JsonPrimitive)) },
            createdAt = createdAt,
        )

    private companion object {
        const val VENDORED = "../third_party/nspam"
        const val TOLERANCE = 0.001f
        const val MIN_FIXTURES = 20
    }
}
