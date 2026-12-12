package net.primal.core.networking.nwc

/** Contains no preimage, spending credential or invoice. */
data class NwcPaymentNotification(
    val id: String,
    val createdAt: Long,
    val incoming: Boolean,
    val amountSats: Long,
)
