package net.primal.core.lightning

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.takeFrom
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import net.primal.core.lightning.model.LightningPayRequest
import net.primal.core.lightning.model.LightningPayResponse
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.security.UriPolicy
import net.primal.core.utils.serialization.decodeFromJsonStringOrNull
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.serialization.toNostrJsonObject
import net.primal.domain.nostr.utils.LnInvoiceUtils
import net.primal.domain.nostr.utils.decodeLNUrlOrNull

private const val REQUEST_TIMEOUT_MS = 30_000L
private const val MAX_REDIRECTS = 3

/** A pay request or an invoice is a few kilobytes of JSON. */
private const val MAX_RESPONSE_BYTES = 64 * 1024

private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)

/**
 * Talks LNURL-pay. The address comes from the recipient's profile and everything else from whoever
 * runs it, so every request, redirects and callback included, has to go to a public server, and
 * answers are read only up to a size.
 */
class LightningPayHelper(
    private val dispatcherProvider: DispatcherProvider,
    httpClient: HttpClient = LightningHttpClient.defaultHttpClient,
) {
    // Redirects are followed here, one at a time, so that every address is checked and not just the first.
    private val httpClient = httpClient.config { followRedirects = false }

    suspend fun fetchPayRequest(lnUrl: String): LightningPayRequest {
        val decodedLnUrl = if (lnUrl.startsWith("http://") || lnUrl.startsWith("https://")) {
            lnUrl
        } else {
            lnUrl.decodeLNUrlOrNull()
        } ?: throw IllegalArgumentException("Couldn't decode '$lnUrl'.")

        val bodyString = fetchText(decodedLnUrl) {
            header(HttpHeaders.ContentType, ContentType.Application.Json)
        }

        if (bodyString.isBlank()) {
            throw IOException("Empty response body.")
        }

        return bodyString.decodeFromJsonStringOrNull<LightningPayRequest>()
            ?: throw IOException("Invalid body content.")
    }

    @Suppress("ThrowsCount")
    suspend fun fetchInvoice(
        payRequest: LightningPayRequest,
        amountInMilliSats: ULong,
        comment: String = "",
        zapEvent: NostrEvent? = null,
    ): LightningPayResponse {
        if (zapEvent != null) require(payRequest.allowsNostr == true)

        val nostrQueryValue = zapEvent?.toNostrJsonObject()?.toString()

        val rawUrl = URLBuilder(payRequest.callback).apply {
            nostrQueryValue?.let { parameters.append("nostr", it) }
            parameters.append("amount", amountInMilliSats.toString())

            val maxComment = payRequest.commentAllowed
            if (maxComment > 0 && comment.isNotBlank()) {
                parameters.append("comment", comment.take(maxComment))
            }
        }.buildString()

        // Checked before URLBuilder has had a chance to fill in whatever the callback left out.
        if (!UriPolicy.isPublicWebEndpoint(payRequest.callback)) {
            throw IOException("The payment callback is not a public server address.")
        }

        val decoded = fetchText(rawUrl).decodeFromJsonStringOrNull<LightningPayResponse>()
            ?: throw IOException("Invalid invoice response (bad JSON).")

        // Compared as exact decimals: rounding or overflowing here would let a different amount through.
        val invoiceMilliSats = LnInvoiceUtils.getAmountInSatsOrNull(decoded.invoice)?.multiply(thousandAsBigDecimal)
        if (invoiceMilliSats == null || invoiceMilliSats.compareTo(BigDecimal.fromULong(amountInMilliSats)) != 0) {
            throw IOException("Invoice amount mismatch ($invoiceMilliSats ≠ $amountInMilliSats).")
        }

        return decoded
    }

    private suspend fun fetchText(url: String, configure: HttpRequestBuilder.() -> Unit = {}): String =
        withContext(dispatcherProvider.io()) {
            var target = url
            repeat(MAX_REDIRECTS + 1) {
                if (!UriPolicy.isPublicWebEndpoint(target)) {
                    throw IOException("Not a public Lightning server address.")
                }
                val answer = httpClient.prepareGet(target) {
                    configure()
                    timeout { requestTimeoutMillis = REQUEST_TIMEOUT_MS }
                }.execute { response ->
                    val location = response.headers[HttpHeaders.Location]
                    if (response.status.value in REDIRECT_STATUSES && location != null) {
                        Answer.Redirect(URLBuilder(target).takeFrom(location).buildString())
                    } else {
                        Answer.Body(response.readTextUpToLimit())
                    }
                }
                when (answer) {
                    is Answer.Body -> return@withContext answer.text
                    is Answer.Redirect -> target = answer.url
                }
            }
            throw IOException("Too many redirects.")
        }

    private suspend fun HttpResponse.readTextUpToLimit(): String {
        val bytes = bodyAsChannel().readRemaining(MAX_RESPONSE_BYTES + 1L).readByteArray()
        if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("Response too large.")
        return bytes.decodeToString()
    }

    private val thousandAsBigDecimal = BigDecimal.fromInt(1_000)

    private sealed interface Answer {
        data class Body(val text: String) : Answer
        data class Redirect(val url: String) : Answer
    }
}
