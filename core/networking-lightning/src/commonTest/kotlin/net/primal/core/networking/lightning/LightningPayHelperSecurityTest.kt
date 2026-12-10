package net.primal.core.networking.lightning

import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertFails
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import net.primal.core.lightning.LightningPayHelper
import net.primal.core.lightning.model.LightningPayRequest
import net.primal.core.utils.coroutines.DispatcherProvider

/** The address of a Lightning server comes from someone else's profile, and so does everything it answers. */
class LightningPayHelperSecurityTest {

    private val requested = mutableListOf<String>()

    private val dispatchers = object : DispatcherProvider {
        override fun io(): CoroutineDispatcher = Dispatchers.Default
        override fun main(): CoroutineDispatcher = Dispatchers.Default
    }

    private fun payRequest(callback: String) =
        """{"callback":"$callback","metadata":"[]","minSendable":1000,"maxSendable":1000000,"tag":"payRequest"}"""

    private fun helper(
        redirects: Map<String, String> = emptyMap(),
        body: String = payRequest("https://pay.example.com/cb"),
    ) = LightningPayHelper(
            dispatcherProvider = dispatchers,
            httpClient = HttpClient(MockEngine) {
                engine {
                    addHandler { request ->
                        val url = request.url.toString()
                        requested += url
                        val location = redirects[url]
                        if (location != null) {
                            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, location))
                        } else {
                            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                    }
                }
            },
        )

    @Test
    fun anOrdinaryLightningAddressIsFetched() =
        runTest {
            val result = helper().fetchPayRequest("https://example.com/.well-known/lnurlp/alice")

            result.callback shouldBe "https://pay.example.com/cb"
        }

    @Test
    fun aRedirectToAnotherPublicServerIsFollowed() =
        runTest {
            val start = "https://example.com/.well-known/lnurlp/alice"
            val provider = "https://provider.example.net/lnurlp/alice"

            helper(redirects = mapOf(start to provider)).fetchPayRequest(start)

            requested shouldBe listOf(start, provider)
        }

    @Test
    fun theLocalNetworkAndCleartextAreNeverRequested() =
        runTest {
            val targets = listOf(
                "https://192.168.1.1/lnurlp/alice",
                "https://127.0.0.1:8080/lnurlp/alice",
                "https://router.local/lnurlp/alice",
                "http://example.com/.well-known/lnurlp/alice",
            )

            targets.forEach { assertFails { helper().fetchPayRequest(it) } }

            requested shouldBe emptyList()
        }

    @Test
    fun aRedirectCannotLeadIntoTheLocalNetwork() =
        runTest {
            val start = "https://example.com/.well-known/lnurlp/alice"

            assertFails {
                helper(redirects = mapOf(start to "https://192.168.1.1/admin")).fetchPayRequest(start)
            }

            requested shouldBe listOf(start)
        }

    @Test
    fun redirectsAreNotFollowedForever() =
        runTest {
            val start = "https://example.com/loop"

            assertFails { helper(redirects = mapOf(start to start)).fetchPayRequest(start) }

            requested.size shouldBe 4
        }

    @Test
    fun theCallbackNamedByTheServerIsHeldToTheSameRule() =
        runTest {
            val helper = helper(body = payRequest("https://192.168.1.1/cb"))
            val request = helper.fetchPayRequest("https://example.com/.well-known/lnurlp/alice")
            requested.clear()

            assertFails { helper.fetchInvoice(payRequest = request, amountInMilliSats = 1000uL) }

            requested shouldBe emptyList()
        }

    @Test
    fun aServerCannotChangeTheAmountThatWasChosen() =
        runTest {
            // A public test invoice for 12345 sats.
            val invoice =
                "lnbc123450n1pj7welppp53umfyxp6jn9uvkt463hydtq2zpfvz78hxhpfv9wqx6v4uwdw2rnqdzqg3hkuct5v56zu3n4dcsxgmm" +
                    "wv96xjmmwyp6x7gzqgpc8ymmrv4h8ghmrwfuhqar0cqzpgxqrrsssp5tntqjpngx6l8y9va9tzd7fmtemtyp5vvsqphw8f8y" +
                    "qjjrr26x5qs9qyyssqyyv7tqp5kpsmv6s5825kcq8fxsn4ag2h5uj2j6lnsnclyyq6844khayzqrl7yue46nwlukfr4uftqc" +
                    "wzxzh8krqg9rqsg9tg6xggszcp0gyjcd"
            val request = LightningPayRequest(
                callback = "https://pay.example.com/cb",
                metadata = "[]",
                minSendable = 1000uL,
                maxSendable = 100_000_000uL,
                tag = "payRequest",
            )
            val helper = helper(body = """{"pr":"$invoice"}""")

            assertFails { helper.fetchInvoice(payRequest = request, amountInMilliSats = 21_000uL) }
            helper.fetchInvoice(payRequest = request, amountInMilliSats = 12_345_000uL).invoice shouldBe invoice
        }

    @Test
    fun anEndlessAnswerIsCutOff() =
        runTest {
            val padding = "a".repeat(1_000_000)
            val oversized = payRequest("https://pay.example.com/cb").replace("\"[]\"", "\"$padding\"")

            assertFails { helper(body = oversized).fetchPayRequest("https://example.com/.well-known/lnurlp/alice") }
        }
}
