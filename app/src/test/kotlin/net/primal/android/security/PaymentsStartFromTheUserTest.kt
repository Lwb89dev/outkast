package net.primal.android.security

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import java.io.File
import org.junit.Test

/**
 * Nothing received from the network may spend money. Paying starts in two places, both from a tap:
 * the zap button and the confirmation dialog for an invoice. A new caller has to be added here, which
 * is the moment to check that a person is behind it too.
 */
class PaymentsStartFromTheUserTest {

    @Test
    fun `only the zap button and the invoice dialog can pay`() {
        File("src/main/kotlin").walk()
            .filter { it.extension == "kt" && "nwcRepository.payInvoice(" in it.readText() }
            .map { it.name }
            .toList()
            .shouldContainExactlyInAnyOrder("ZapHandler.kt", "InvoicePaymentViewModel.kt")
    }

    @Test
    fun `the wallet connection is only asked to pay by the repository`() {
        File("src/main/kotlin").walk()
            .filter { it.extension == "kt" && "client.payInvoice(" in it.readText() }
            .map { it.name }
            .toList()
            .shouldContainExactlyInAnyOrder("NwcRepository.kt")
    }
}
