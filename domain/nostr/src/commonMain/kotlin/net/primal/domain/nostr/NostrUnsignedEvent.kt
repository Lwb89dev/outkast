package net.primal.domain.nostr

import kotlin.time.Clock
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class NostrUnsignedEvent(
    @SerialName("pubkey") val pubKey: String,
    // Always written out: a signer asked to sign without them picks its own, and then what it signed is
    // not what was asked. By default a value equal to its default is left out, which for a timestamp
    // taken "now" is whenever the event is serialized within the same second.
    @EncodeDefault @SerialName("created_at") val createdAt: Long = Clock.System.now().epochSeconds,
    @EncodeDefault val tags: List<JsonArray> = emptyList(),
    val kind: Int,
    val content: String,
)
