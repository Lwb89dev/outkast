package net.primal.android.wallet.ui

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.primal.android.user.accounts.active.ActiveAccountStore
import net.primal.android.wallet.nwc.NwcRepository
import net.primal.core.testing.CoroutinesTestRule
import org.junit.Rule
import org.junit.Test

/** An invoice can come from anyone's note, so nothing about one may move money by itself. */
@OptIn(ExperimentalCoroutinesApi::class)
class InvoicePaymentViewModelTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    private val wallet = mockk<NwcRepository>(relaxed = true) {
        coEvery { findConnection(any()) } returns mockk()
    }

    private var now = BEFORE_EXPIRY

    private fun viewModel() =
        InvoicePaymentViewModel(
            activeAccountStore = mockk<ActiveAccountStore> { every { activeUserId() } returns "user" },
            nwcRepository = wallet,
        ).also { it.currentTimeSeconds = { now } }

    @Test
    fun `showing an invoice pays nothing until the user confirms`() =
        runTest {
            val viewModel = viewModel()

            viewModel.requestPayment(INVOICE)
            advanceUntilIdle()

            val pending = viewModel.state.value.shouldNotBeNull()
            pending.amountInSats shouldBe 12_345
            pending.destination.length shouldBe 66
            coVerify(exactly = 0) { wallet.payInvoice(any(), any()) }
        }

    @Test
    fun `confirming twice pays once`() =
        runTest {
            val viewModel = viewModel()
            viewModel.requestPayment(INVOICE)
            advanceUntilIdle()

            viewModel.confirm()
            viewModel.confirm()
            advanceUntilIdle()

            coVerify(exactly = 1) { wallet.payInvoice("user", INVOICE) }
        }

    @Test
    fun `the invoice on screen cannot be swapped by one that arrives later`() =
        runTest {
            // The first lookup answers after the second, which used to let the late one replace what
            // the user was already looking at.
            var lookups = 0
            coEvery { wallet.findConnection(any()) } coAnswers {
                delay(if (lookups++ == 0) 10 else 1_000)
                mockk()
            }
            val viewModel = viewModel()

            viewModel.requestPayment(INVOICE)
            viewModel.requestPayment(OTHER_INVOICE)
            testScheduler.advanceTimeBy(100)
            testScheduler.runCurrent()
            val shown = viewModel.state.value.shouldNotBeNull().invoice
            advanceUntilIdle()

            shown shouldBe INVOICE
            viewModel.state.value?.invoice shouldBe INVOICE
        }

    @Test
    fun `an invoice that expired while the dialog was open is not paid`() =
        runTest {
            val viewModel = viewModel()
            viewModel.requestPayment(INVOICE)
            advanceUntilIdle()

            now = LONG_AFTER_EXPIRY
            viewModel.confirm()
            advanceUntilIdle()

            viewModel.state.value?.expired shouldBe true
            coVerify(exactly = 0) { wallet.payInvoice(any(), any()) }
        }

    private companion object {
        // Public test invoices; their keys are not anyone's.
        const val INVOICE =
            "lnbc123450n1pj7welppp53umfyxp6jn9uvkt463hydtq2zpfvz78hxhpfv9wqx6v4uwdw2rnqdzqg3hkuct5v56zu3n4dcsxgmmw" +
                "v96xjmmwyp6x7gzqgpc8ymmrv4h8ghmrwfuhqar0cqzpgxqrrsssp5tntqjpngx6l8y9va9tzd7fmtemtyp5vvsqphw8f8yqj" +
                "jrr26x5qs9qyyssqyyv7tqp5kpsmv6s5825kcq8fxsn4ag2h5uj2j6lnsnclyyq6844khayzqrl7yue46nwlukfr4uftqcwzx" +
                "zh8krqg9rqsg9tg6xggszcp0gyjcd"
        const val OTHER_INVOICE =
            "lnbc420n1p5wuahxpp50qwkd9hn5qdxgeh67ce9qxgdre0vw0rrtr2hnhujp8ahr7rmukuqdq2fah8wctjvscqzzsxqrrs0sp53k2" +
                "h0f33gfpdw3tnm9qr5kelgg6tkh2uknmja3djl5p2gh6kvsjs9qxpqysgqh0m7qkzc0xqm30qdm2arg9qlpkn20gnr49enmfx" +
                "djy9qzt6smlwpyt69v6zyjnheyqp8wlh7a3gn53qjzyzs6s44zjpd9sj8dp69uaspam64w2"

        const val BEFORE_EXPIRY = 1L
        const val LONG_AFTER_EXPIRY = 3_000_000_000L
    }
}
